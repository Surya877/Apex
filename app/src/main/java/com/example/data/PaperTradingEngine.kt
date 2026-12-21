package com.example.data

import com.example.core.MarketTime
import com.example.core.PriceFormatter
import com.example.data.local.ApexDao
import com.example.data.local.EquitySnapshotEntity
import com.example.data.local.NotificationEntity
import com.example.data.local.PaperAccountEntity
import com.example.data.local.PaperOrderEntity
import com.example.data.local.PaperPositionEntity
import com.example.data.local.PaperTradeEntity
import com.example.data.local.SystemLogEntity
import com.example.domain.OrderSide
import com.example.domain.OrderStatus
import com.example.domain.OrderType
import java.util.UUID
import kotlin.math.max

sealed class OrderResult {
    data class Success(val message: String, val order: PaperOrderEntity) : OrderResult()
    data class Rejected(val reason: String) : OrderResult()
}

/**
 * Simulated paper trading engine with strict balance/position guards,
 * Indian equity fee estimation (brokerage + STT + GST + stamp), slippage simulation,
 * pending limit order monitoring, and automated stop-loss / take-profit execution.
 * Strictly NO real-money order routing.
 */
class PaperTradingEngine(
    private val dao: ApexDao,
    private val onAlertTriggered: (suspend (title: String, body: String) -> Unit)? = null
) {

    companion object {
        const val ONE_WAY_FEE_RATE = 0.0012 // ~12 bps combined realistic delivery/intraday buffer
    }

    suspend fun ensureAccount(defaultCapital: Double): PaperAccountEntity {
        val existing = dao.getPaperAccount()
        if (existing != null) return existing
        val now = MarketTime.nowUtcMillis()
        val created = PaperAccountEntity(
            id = 1,
            initialCapital = defaultCapital,
            cashBalance = defaultCapital,
            realizedPnl = 0.0,
            totalFeesPaid = 0.0,
            updatedAtUtc = now
        )
        dao.upsertPaperAccount(created)
        dao.insertEquitySnapshot(EquitySnapshotEntity(timestampUtc = now, totalEquity = defaultCapital, cashBalance = defaultCapital))
        dao.insertLog(SystemLogEntity(timestampUtc = now, level = "INFO", component = "PAPER", message = "Initialized paper account with ${PriceFormatter.inr(defaultCapital)}"))
        return created
    }

    suspend fun resetAccount(newCapital: Double) {
        val now = MarketTime.nowUtcMillis()
        dao.clearOrders()
        dao.clearPositions()
        dao.clearTrades()
        dao.clearEquitySnapshots()
        dao.upsertPaperAccount(
            PaperAccountEntity(
                id = 1,
                initialCapital = newCapital,
                cashBalance = newCapital,
                realizedPnl = 0.0,
                totalFeesPaid = 0.0,
                updatedAtUtc = now
            )
        )
        dao.insertEquitySnapshot(EquitySnapshotEntity(timestampUtc = now, totalEquity = newCapital, cashBalance = newCapital))
        dao.insertLog(SystemLogEntity(timestampUtc = now, level = "WARN", component = "PAPER", message = "Paper account reset to ${PriceFormatter.inr(newCapital)}"))
    }

    suspend fun placeOrder(
        symbol: String,
        side: OrderSide,
        orderType: OrderType,
        quantity: Int,
        marketPrice: Double,
        limitPrice: Double?,
        stopLoss: Double?,
        targetPrice: Double?,
        slippageBps: Double,
        notifyStopTarget: Boolean
    ): OrderResult {
        val now = MarketTime.nowUtcMillis()
        val account = dao.getPaperAccount() ?: ensureAccount(10_00_000.0)
        if (quantity <= 0) return reject(symbol, side, orderType, quantity, marketPrice, "Quantity must be at least 1", now)
        if (marketPrice <= 0.0 || !marketPrice.isFinite()) return reject(symbol, side, orderType, quantity, marketPrice, "Invalid reference market price", now)

        val targetExecPrice = if (orderType == OrderType.LIMIT) {
            limitPrice?.takeIf { it > 0 && it.isFinite() }
                ?: return reject(symbol, side, orderType, quantity, marketPrice, "Valid limit price required", now)
        } else {
            marketPrice
        }

        val shouldFillNow = when (orderType) {
            OrderType.MARKET -> true
            OrderType.LIMIT -> if (side == OrderSide.BUY) marketPrice <= targetExecPrice else marketPrice >= targetExecPrice
        }

        if (!shouldFillNow) {
            // Check basic balance/position reservation before accepting pending limit order
            if (side == OrderSide.BUY && quantity * targetExecPrice * (1 + ONE_WAY_FEE_RATE) > account.cashBalance) {
                return reject(symbol, side, orderType, quantity, targetExecPrice, "Insufficient virtual balance for limit BUY", now)
            }
            if (side == OrderSide.SELL) {
                val pos = dao.getPosition(symbol)
                if (pos == null || pos.quantity < quantity) {
                    return reject(symbol, side, orderType, quantity, targetExecPrice, "Insufficient open shares to SELL", now)
                }
            }
            val pending = PaperOrderEntity(
                id = "ORD_${UUID.randomUUID().toString().take(8)}",
                symbol = symbol,
                side = side.name,
                orderType = orderType.name,
                quantity = quantity,
                requestedPrice = targetExecPrice,
                executedPrice = null,
                stopLoss = stopLoss?.takeIf { it > 0 },
                targetPrice = targetPrice?.takeIf { it > 0 },
                fees = 0.0,
                slippageCost = 0.0,
                status = OrderStatus.PENDING.name,
                rejectionReason = null,
                createdAtUtc = now,
                executedAtUtc = null
            )
            dao.upsertOrder(pending)
            dao.insertLog(SystemLogEntity(timestampUtc = now, level = "INFO", component = "PAPER", message = "Pending LIMIT $side $quantity $symbol @ ${PriceFormatter.inr(targetExecPrice)}"))
            return OrderResult.Success("Limit order placed (pending fill @ ${PriceFormatter.inr(targetExecPrice)})", pending)
        }

        return executeFill(
            account = account,
            symbol = symbol,
            side = side,
            orderType = orderType,
            quantity = quantity,
            refPrice = targetExecPrice,
            stopLoss = stopLoss,
            targetPrice = targetPrice,
            slippageBps = slippageBps,
            existingOrderId = null,
            now = now,
            reason = if (side == OrderSide.SELL) "Manual Exit" else "Entry"
        )
    }

    suspend fun evaluateMonitors(
        latestPrices: Map<String, Double>,
        slippageBps: Double,
        notifyStopTarget: Boolean
    ) {
        if (latestPrices.isEmpty()) return
        val now = MarketTime.nowUtcMillis()

        // 1. Check pending limit orders
        val pending = dao.getPendingOrders()
        for (ord in pending) {
            val ltp = latestPrices[ord.symbol] ?: continue
            val side = OrderSide.valueOf(ord.side)
            val trigger = if (side == OrderSide.BUY) ltp <= ord.requestedPrice else ltp >= ord.requestedPrice
            if (trigger) {
                val acc = dao.getPaperAccount() ?: continue
                executeFill(
                    account = acc,
                    symbol = ord.symbol,
                    side = side,
                    orderType = OrderType.LIMIT,
                    quantity = ord.quantity,
                    refPrice = ord.requestedPrice,
                    stopLoss = ord.stopLoss,
                    targetPrice = ord.targetPrice,
                    slippageBps = 0.0,
                    existingOrderId = ord.id,
                    now = now,
                    reason = "Limit Fill"
                )
            }
        }

        // 2. Check open positions for Stop-Loss / Take-Profit triggers
        val positions = dao.getPositions()
        for (pos in positions) {
            val ltp = latestPrices[pos.symbol] ?: continue
            val sl = pos.stopLoss
            val tp = pos.targetPrice
            val hitSl = sl != null && ltp <= sl
            val hitTp = tp != null && ltp >= tp
            if (hitSl || hitTp) {
                val acc = dao.getPaperAccount() ?: continue
                val reason = if (hitSl) "Stop Loss Hit" else "Target Reached"
                executeFill(
                    account = acc,
                    symbol = pos.symbol,
                    side = OrderSide.SELL,
                    orderType = OrderType.MARKET,
                    quantity = pos.quantity,
                    refPrice = ltp,
                    stopLoss = null,
                    targetPrice = null,
                    slippageBps = slippageBps,
                    existingOrderId = null,
                    now = now,
                    reason = reason
                )
                if (notifyStopTarget) {
                    val title = "$reason: ${pos.symbol}"
                    val body = "Auto-closed ${pos.quantity} qty at ${PriceFormatter.inr(ltp)} (paper mode)."
                    dao.insertNotification(
                        NotificationEntity(
                            timestampUtc = now,
                            title = title,
                            body = body,
                            category = if (hitTp) "TARGET" else "STOP_LOSS",
                            symbol = pos.symbol
                        )
                    )
                    runCatching { onAlertTriggered?.invoke(title, body) }
                }
            }
        }

        // 3. Record equity curve snapshot
        val acc = dao.getPaperAccount() ?: return
        val mktValue = dao.getPositions().sumOf { p ->
            val ltp = latestPrices[p.symbol] ?: p.avgEntryPrice
            p.quantity * ltp
        }
        dao.insertEquitySnapshot(
            EquitySnapshotEntity(
                timestampUtc = now,
                totalEquity = acc.cashBalance + mktValue,
                cashBalance = acc.cashBalance
            )
        )
    }

    private suspend fun executeFill(
        account: PaperAccountEntity,
        symbol: String,
        side: OrderSide,
        orderType: OrderType,
        quantity: Int,
        refPrice: Double,
        stopLoss: Double?,
        targetPrice: Double?,
        slippageBps: Double,
        existingOrderId: String?,
        now: Long,
        reason: String
    ): OrderResult {
        val slipRate = slippageBps / 10_000.0
        val execPrice = if (side == OrderSide.BUY) refPrice * (1.0 + slipRate) else max(0.5, refPrice * (1.0 - slipRate))
        val slippageCost = kotlin.math.abs(execPrice - refPrice) * quantity
        val gross = execPrice * quantity
        val fees = gross * ONE_WAY_FEE_RATE

        if (side == OrderSide.BUY) {
            val totalRequired = gross + fees
            if (totalRequired > account.cashBalance) {
                return reject(
                    symbol, side, orderType, quantity, refPrice,
                    "Insufficient virtual cash. Need ${PriceFormatter.inr(totalRequired)}, have ${PriceFormatter.inr(account.cashBalance)}",
                    now
                )
            }
            val existingPos = dao.getPosition(symbol)
            val newQty = (existingPos?.quantity ?: 0) + quantity
            val newAvg = if (existingPos != null) {
                ((existingPos.avgEntryPrice * existingPos.quantity) + (execPrice * quantity)) / newQty
            } else execPrice

            dao.upsertPosition(
                PaperPositionEntity(
                    symbol = symbol,
                    quantity = newQty,
                    avgEntryPrice = newAvg,
                    stopLoss = stopLoss?.takeIf { it > 0 } ?: existingPos?.stopLoss,
                    targetPrice = targetPrice?.takeIf { it > 0 } ?: existingPos?.targetPrice,
                    openedAtUtc = existingPos?.openedAtUtc ?: now,
                    updatedAtUtc = now
                )
            )
            dao.upsertPaperAccount(
                account.copy(
                    cashBalance = (account.cashBalance - totalRequired).coerceAtLeast(0.0),
                    totalFeesPaid = account.totalFeesPaid + fees,
                    updatedAtUtc = now
                )
            )
        } else {
            val existingPos = dao.getPosition(symbol)
                ?: return reject(symbol, side, orderType, quantity, refPrice, "No open position in $symbol to sell", now)
            if (quantity > existingPos.quantity) {
                return reject(symbol, side, orderType, quantity, refPrice, "Cannot sell $quantity qty (holding ${existingPos.quantity})", now)
            }
            val proceedsNet = gross - fees
            val entryCost = existingPos.avgEntryPrice * quantity
            val netPnl = proceedsNet - entryCost
            val retPct = if (entryCost > 0) (netPnl / entryCost) * 100.0 else 0.0

            val remaining = existingPos.quantity - quantity
            if (remaining <= 0) {
                dao.deletePosition(symbol)
            } else {
                dao.upsertPosition(existingPos.copy(quantity = remaining, updatedAtUtc = now))
            }
            dao.upsertPaperAccount(
                account.copy(
                    cashBalance = account.cashBalance + proceedsNet,
                    realizedPnl = account.realizedPnl + netPnl,
                    totalFeesPaid = account.totalFeesPaid + fees,
                    updatedAtUtc = now
                )
            )
            dao.insertTrade(
                PaperTradeEntity(
                    id = "TRD_${UUID.randomUUID().toString().take(8)}",
                    symbol = symbol,
                    side = OrderSide.SELL.name,
                    quantity = quantity,
                    entryPrice = existingPos.avgEntryPrice,
                    exitPrice = execPrice,
                    fees = fees,
                    netPnl = netPnl,
                    returnPct = retPct,
                    exitReason = reason,
                    openedAtUtc = existingPos.openedAtUtc,
                    closedAtUtc = now
                )
            )
        }

        val order = PaperOrderEntity(
            id = existingOrderId ?: "ORD_${UUID.randomUUID().toString().take(8)}",
            symbol = symbol,
            side = side.name,
            orderType = orderType.name,
            quantity = quantity,
            requestedPrice = refPrice,
            executedPrice = execPrice,
            stopLoss = stopLoss,
            targetPrice = targetPrice,
            fees = fees,
            slippageCost = slippageCost,
            status = OrderStatus.FILLED.name,
            rejectionReason = null,
            createdAtUtc = now,
            executedAtUtc = now
        )
        dao.upsertOrder(order)
        dao.insertLog(
            SystemLogEntity(
                timestampUtc = now,
                level = "INFO",
                component = "PAPER",
                message = "FILLED $side $quantity $symbol @ ${PriceFormatter.inr(execPrice)} (fees ${PriceFormatter.inr(fees)})"
            )
        )
        return OrderResult.Success("Paper $side filled: $quantity $symbol @ ${PriceFormatter.inr(execPrice)}", order)
    }

    private suspend fun reject(
        symbol: String,
        side: OrderSide,
        orderType: OrderType,
        quantity: Int,
        price: Double,
        reason: String,
        now: Long
    ): OrderResult.Rejected {
        dao.upsertOrder(
            PaperOrderEntity(
                id = "ORD_${UUID.randomUUID().toString().take(8)}",
                symbol = symbol,
                side = side.name,
                orderType = orderType.name,
                quantity = quantity.coerceAtLeast(0),
                requestedPrice = price.coerceAtLeast(0.0),
                executedPrice = null,
                stopLoss = null,
                targetPrice = null,
                fees = 0.0,
                slippageCost = 0.0,
                status = OrderStatus.REJECTED.name,
                rejectionReason = reason,
                createdAtUtc = now,
                executedAtUtc = null
            )
        )
        dao.insertLog(SystemLogEntity(timestampUtc = now, level = "WARN", component = "PAPER", message = "REJECTED $side $symbol: $reason"))
        return OrderResult.Rejected(reason)
    }
}
