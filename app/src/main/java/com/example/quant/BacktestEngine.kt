package com.example.quant

import com.example.domain.BacktestConfig
import com.example.domain.BacktestResult
import com.example.domain.BacktestStrategy
import com.example.domain.BacktestTrade
import com.example.domain.Candle
import com.example.domain.CandleInterval
import com.example.domain.EquityPoint
import com.example.domain.OrderSide
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Strictly causal historical backtesting framework.
 * Evaluates strategies bar-by-bar using ONLY prices and indicators known up to bar t,
 * applying realistic Indian transaction costs (brokerage+STT+GST+stamp) and slippage.
 */
object BacktestEngine {

    fun run(
        candles: List<Candle>,
        config: BacktestConfig,
        oosEnsembleProbs: Array<DoubleArray>? = null
    ): BacktestResult {
        require(candles.size >= 60) { "At least 60 candles required for backtesting" }

        val n = candles.size
        val closes = DoubleArray(n) { candles[it].close }
        val highs = DoubleArray(n) { candles[it].high }
        val lows = DoubleArray(n) { candles[it].low }
        val volumes = DoubleArray(n) { candles[it].volume.toDouble() }
        val atr14 = TechnicalAnalysisEngine.atr(highs, lows, closes, 14)

        val ema9 = computeEma(closes, 9)
        val ema21 = computeEma(closes, 21)
        val sma50 = computeSma(closes, 50)
        val rsi14 = computeRsi(closes, 14)
        val volMa20 = computeSma(volumes, 20)
        val (bbUpper, bbMid, bbLower) = computeBollinger(closes, 20, 2.0)

        val startIdx = if (config.strategy == BacktestStrategy.AI_ENSEMBLE && oosEnsembleProbs != null) {
            max(50, (n * 0.62).toInt()).coerceAtMost(n - 10)
        } else {
            50
        }

        val oneWayFeeRate = config.feeBps / 10_000.0
        val slippageRate = config.slippageBps / 10_000.0

        var cash = config.initialCapital
        var posQty = 0
        var posEntryPrice = 0.0
        var posEntryFees = 0.0
        var posEntryIdx = 0
        var posStopLoss = 0.0
        var posTakeProfit = 0.0

        val benchStartPrice = closes[startIdx]
        val trades = mutableListOf<BacktestTrade>()
        val equityCurve = mutableListOf<EquityPoint>()
        val barReturns = mutableListOf<Double>()
        var prevEquity = config.initialCapital
        var peakEquity = config.initialCapital
        var maxDrawdownPct = 0.0

        for (i in startIdx until n) {
            val c = candles[i]
            val atr = max(c.close * 0.005, atr14[i])

            // 1. Check stop-loss / take-profit intraday exits if in position
            if (posQty > 0) {
                var exitRaw: Double? = null
                var exitReason: String? = null
                if (c.low <= posStopLoss) {
                    exitRaw = posStopLoss
                    exitReason = "Stop Loss"
                } else if (c.high >= posTakeProfit) {
                    exitRaw = posTakeProfit
                    exitReason = "Take Profit"
                } else if (shouldExit(config.strategy, i, closes, ema9, ema21, rsi14, bbMid, oosEnsembleProbs)) {
                    exitRaw = c.close
                    exitReason = "Signal Exit"
                }

                if (exitRaw != null && exitReason != null) {
                    val execPrice = max(0.5, exitRaw * (1.0 - slippageRate))
                    val grossProceeds = posQty * execPrice
                    val exitFees = grossProceeds * oneWayFeeRate
                    val netProceeds = grossProceeds - exitFees
                    cash += netProceeds
                    val totalFees = posEntryFees + exitFees
                    val netPnl = (execPrice - posEntryPrice) * posQty - totalFees
                    val costBasis = posEntryPrice * posQty
                    val retPct = if (costBasis > 0) (netPnl / costBasis) * 100.0 else 0.0
                    trades.add(
                        BacktestTrade(
                            entryTimeUtc = candles[posEntryIdx].timestampUtc,
                            exitTimeUtc = c.timestampUtc,
                            side = OrderSide.BUY,
                            entryPrice = posEntryPrice,
                            exitPrice = execPrice,
                            quantity = posQty,
                            netPnl = netPnl,
                            returnPct = retPct,
                            holdingBars = i - posEntryIdx,
                            exitReason = exitReason
                        )
                    )
                    posQty = 0
                }
            }

            // 2. Entry check (strictly causal at close of bar i)
            if (posQty == 0 && i < n - 1) {
                val enter = shouldEnter(
                    strategy = config.strategy,
                    i = i,
                    closes = closes,
                    highs = highs,
                    ema9 = ema9,
                    ema21 = ema21,
                    sma50 = sma50,
                    rsi14 = rsi14,
                    bbLower = bbLower,
                    volumes = volumes,
                    volMa20 = volMa20,
                    oosProbs = oosEnsembleProbs
                )
                if (enter) {
                    val execPrice = c.close * (1.0 + slippageRate)
                    val budget = cash * config.positionSizePct.coerceIn(0.05, 0.95)
                    val maxQty = (budget / (execPrice * (1.0 + oneWayFeeRate))).toInt()
                    if (maxQty >= 1) {
                        val grossCost = maxQty * execPrice
                        val fees = grossCost * oneWayFeeRate
                        if (grossCost + fees <= cash) {
                            cash -= (grossCost + fees)
                            posQty = maxQty
                            posEntryPrice = execPrice
                            posEntryFees = fees
                            posEntryIdx = i
                            posStopLoss = max(0.5, execPrice - atr * config.stopLossAtrMult)
                            posTakeProfit = execPrice + atr * config.takeProfitAtrMult
                        }
                    }
                }
            }

            // 3. Mark-to-market equity
            val equity = cash + posQty * c.close
            val benchEquity = config.initialCapital * (c.close / max(1e-6, benchStartPrice))
            equityCurve.add(EquityPoint(c.timestampUtc, equity, benchEquity))

            if (prevEquity > 0) {
                barReturns.add((equity - prevEquity) / prevEquity)
            }
            prevEquity = equity
            if (equity > peakEquity) peakEquity = equity
            val dd = if (peakEquity > 0) ((peakEquity - equity) / peakEquity) * 100.0 else 0.0
            if (dd > maxDrawdownPct) maxDrawdownPct = dd
        }

        // Liquidate open position at final close for reporting
        if (posQty > 0) {
            val last = candles.last()
            val execPrice = max(0.5, last.close * (1.0 - slippageRate))
            val gross = posQty * execPrice
            val exitFees = gross * oneWayFeeRate
            cash += gross - exitFees
            val netPnl = (execPrice - posEntryPrice) * posQty - (posEntryFees + exitFees)
            trades.add(
                BacktestTrade(
                    entryTimeUtc = candles[posEntryIdx].timestampUtc,
                    exitTimeUtc = last.timestampUtc,
                    side = OrderSide.BUY,
                    entryPrice = posEntryPrice,
                    exitPrice = execPrice,
                    quantity = posQty,
                    netPnl = netPnl,
                    returnPct = (netPnl / max(1e-6, posEntryPrice * posQty)) * 100.0,
                    holdingBars = (n - 1) - posEntryIdx,
                    exitReason = "End of Window"
                )
            )
            posQty = 0
        }

        val finalEquity = cash
        val totalReturnPct = ((finalEquity - config.initialCapital) / config.initialCapital) * 100.0
        val benchReturnPct = ((closes.last() - benchStartPrice) / max(1e-6, benchStartPrice)) * 100.0

        val barsPerYear = when (config.interval) {
            CandleInterval.M5 -> 252.0 * 75.0
            CandleInterval.M15 -> 252.0 * 25.0
            CandleInterval.M30 -> 252.0 * 12.5
            CandleInterval.H1 -> 252.0 * 6.25
            CandleInterval.D1 -> 252.0
        }
        val windowYears = max(0.02, (n - startIdx) / barsPerYear)
        val growthFactor = (finalEquity / config.initialCapital).coerceAtLeast(0.05)
        val annualizedReturnPct = ((growthFactor.pow(1.0 / windowYears)) - 1.0).coerceIn(-0.99, 10.0) * 100.0

        val wins = trades.filter { it.netPnl > 0 }
        val losses = trades.filter { it.netPnl <= 0 }
        val winRatePct = if (trades.isNotEmpty()) (wins.size.toDouble() / trades.size) * 100.0 else 0.0
        val lossRatePct = if (trades.isNotEmpty()) (losses.size.toDouble() / trades.size) * 100.0 else 0.0
        val grossWin = wins.sumOf { it.netPnl }
        val grossLoss = abs(losses.sumOf { it.netPnl })
        val profitFactor = when {
            grossLoss > 1e-6 -> (grossWin / grossLoss).coerceAtMost(99.0)
            grossWin > 0 -> 9.99
            else -> 0.0
        }
        val avgWin = if (wins.isNotEmpty()) grossWin / wins.size else 0.0
        val avgLoss = if (losses.isNotEmpty()) grossLoss / losses.size else 0.0
        val avgHold = if (trades.isNotEmpty()) trades.map { it.holdingBars }.average() else 0.0

        val meanRet = if (barReturns.isNotEmpty()) barReturns.average() else 0.0
        val stdRet = if (barReturns.size > 1) {
            sqrt(barReturns.sumOf { (it - meanRet) * (it - meanRet) } / (barReturns.size - 1))
        } else 0.0
        val downStd = if (barReturns.size > 1) {
            sqrt(barReturns.sumOf { val d = min(0.0, it); d * d } / barReturns.size)
        } else 0.0
        val sharpe = if (stdRet > 1e-9) (meanRet / stdRet) * sqrt(barsPerYear) else 0.0
        val sortino = if (downStd > 1e-9) (meanRet / downStd) * sqrt(barsPerYear) else 0.0

        return BacktestResult(
            runId = "bt_${UUID.randomUUID().toString().take(8)}",
            config = config,
            executedAtUtc = System.currentTimeMillis(),
            totalReturnPct = totalReturnPct,
            annualizedReturnPct = annualizedReturnPct,
            benchmarkReturnPct = benchReturnPct,
            winRatePct = winRatePct,
            lossRatePct = lossRatePct,
            profitFactor = profitFactor,
            maxDrawdownPct = maxDrawdownPct,
            sharpeRatio = sharpe.coerceIn(-10.0, 15.0),
            sortinoRatio = sortino.coerceIn(-10.0, 20.0),
            avgWinInr = avgWin,
            avgLossInr = avgLoss,
            tradeCount = trades.size,
            avgHoldingBars = avgHold,
            trades = trades.reversed(),
            equityCurve = equityCurve,
            isSynthetic = candles.last().isSynthetic
        )
    }

    private fun shouldEnter(
        strategy: BacktestStrategy,
        i: Int,
        closes: DoubleArray,
        highs: DoubleArray,
        ema9: DoubleArray,
        ema21: DoubleArray,
        sma50: DoubleArray,
        rsi14: DoubleArray,
        bbLower: DoubleArray,
        volumes: DoubleArray,
        volMa20: DoubleArray,
        oosProbs: Array<DoubleArray>?
    ): Boolean {
        return when (strategy) {
            BacktestStrategy.AI_ENSEMBLE -> {
                val p = oosProbs?.getOrNull(i) ?: return false
                val bullProb = p[3] + p[4]
                val bearProb = p[0] + p[1]
                bullProb > 0.45 && bullProb > bearProb * 1.25 && closes[i] >= ema21[i] * 0.995
            }
            BacktestStrategy.EMA_TREND -> {
                i > 1 && ema9[i - 1] <= ema21[i - 1] && ema9[i] > ema21[i] && closes[i] > sma50[i]
            }
            BacktestStrategy.RSI_BB_MEAN_REV -> {
                rsi14[i] < 36.0 && closes[i] <= bbLower[i] * 1.005
            }
            BacktestStrategy.BREAKOUT_ATR -> {
                if (i < 21) return false
                var hi = -Double.MAX_VALUE
                for (j in (i - 20) until i) hi = max(hi, highs[j])
                closes[i] > hi && (volMa20[i] <= 0 || volumes[i] >= volMa20[i] * 1.1)
            }
        }
    }

    private fun shouldExit(
        strategy: BacktestStrategy,
        i: Int,
        closes: DoubleArray,
        ema9: DoubleArray,
        ema21: DoubleArray,
        rsi14: DoubleArray,
        bbMid: DoubleArray,
        oosProbs: Array<DoubleArray>?
    ): Boolean {
        return when (strategy) {
            BacktestStrategy.AI_ENSEMBLE -> {
                val p = oosProbs?.getOrNull(i) ?: return false
                (p[0] + p[1]) > 0.48
            }
            BacktestStrategy.EMA_TREND -> ema9[i] < ema21[i]
            BacktestStrategy.RSI_BB_MEAN_REV -> closes[i] >= bbMid[i] || rsi14[i] > 66.0
            BacktestStrategy.BREAKOUT_ATR -> closes[i] < ema21[i]
        }
    }

    private fun computeSma(data: DoubleArray, period: Int): DoubleArray {
        val out = DoubleArray(data.size)
        var sum = 0.0
        for (i in data.indices) {
            sum += data[i]
            if (i >= period) sum -= data[i - period]
            out[i] = sum / min(i + 1, period)
        }
        return out
    }

    private fun computeEma(data: DoubleArray, period: Int): DoubleArray {
        val out = DoubleArray(data.size)
        val k = 2.0 / (period + 1.0)
        out[0] = data[0]
        for (i in 1 until data.size) out[i] = data[i] * k + out[i - 1] * (1.0 - k)
        return out
    }

    private fun computeRsi(closes: DoubleArray, period: Int): DoubleArray {
        val out = DoubleArray(closes.size) { 50.0 }
        var avgG = 0.0
        var avgL = 0.0
        for (i in 1 until closes.size) {
            val d = closes[i] - closes[i - 1]
            val g = max(0.0, d)
            val l = max(0.0, -d)
            if (i <= period) {
                avgG += g / period
                avgL += l / period
            } else {
                avgG = (avgG * (period - 1) + g) / period
                avgL = (avgL * (period - 1) + l) / period
            }
            out[i] = if (avgL < 1e-10) 100.0 else 100.0 - 100.0 / (1.0 + avgG / avgL)
        }
        return out
    }

    private fun computeBollinger(closes: DoubleArray, period: Int, mult: Double): Triple<DoubleArray, DoubleArray, DoubleArray> {
        val mid = computeSma(closes, period)
        val hi = DoubleArray(closes.size)
        val lo = DoubleArray(closes.size)
        for (i in closes.indices) {
            val start = max(0, i - period + 1)
            val cnt = i - start + 1
            var sumSq = 0.0
            for (j in start..i) {
                val d = closes[j] - mid[i]
                sumSq += d * d
            }
            val std = sqrt(sumSq / max(1, cnt))
            hi[i] = mid[i] + mult * std
            lo[i] = mid[i] - mult * std
        }
        return Triple(hi, mid, lo)
    }
}
