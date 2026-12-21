package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.CsvExporter
import com.example.core.MarketTime
import com.example.core.PriceFormatter
import com.example.core.SymbolRegistry
import com.example.data.local.EquitySnapshotEntity
import com.example.data.local.PaperAccountEntity
import com.example.data.local.PaperOrderEntity
import com.example.data.local.PaperPositionEntity
import com.example.data.local.PaperTradeEntity
import com.example.domain.EquityPoint
import com.example.domain.OrderSide
import com.example.domain.OrderType
import com.example.quant.RiskCalculator
import com.example.ui.DashboardUiState
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.EquityCurveChart
import com.example.ui.components.MetricCell
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.TerminalCard
import com.example.ui.theme.ApexAmber
import com.example.ui.theme.ApexBear
import com.example.ui.theme.ApexBlue
import com.example.ui.theme.ApexBlueSoft
import com.example.ui.theme.ApexBorder
import com.example.ui.theme.ApexBull
import com.example.ui.theme.ApexSurface
import com.example.ui.theme.ApexTextMuted
import com.example.ui.theme.ApexTextPrimary
import com.example.ui.theme.ApexTextSecondary
import com.example.ui.theme.JetBrainsMonoFamily

@Composable
fun PaperTradingScreen(
    uiState: DashboardUiState,
    account: PaperAccountEntity?,
    positions: List<PaperPositionEntity>,
    orders: List<PaperOrderEntity>,
    trades: List<PaperTradeEntity>,
    snapshots: List<EquitySnapshotEntity>,
    initialCapitalSetting: Double,
    maxRiskPerTradePct: Double,
    slippageBps: Double,
    preselectedSymbol: String?,
    onPlaceOrder: (symbol: String, side: OrderSide, type: OrderType, qty: Int, limitPrice: Double?, sl: Double?, tp: Double?) -> Unit,
    onResetAccount: (Double) -> Unit,
    onShowBanner: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val exportTradesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val csv = CsvExporter.paperTradesToCsv(trades)
                context.contentResolver.openOutputStream(uri)?.use { it.write(csv.toByteArray(Charsets.UTF_8)) }
            }.onSuccess {
                onShowBanner("Paper trades exported to CSV.")
            }.onFailure {
                onShowBanner("CSV export failed: ${it.localizedMessage}")
            }
        }
    }

    val tradable = remember(uiState.quotes) {
        SymbolRegistry.allEquities.filter { !it.isIndex }.map { it.symbol }.distinct()
    }
    var symbol by remember(preselectedSymbol) {
        mutableStateOf(
            if (preselectedSymbol != null && preselectedSymbol in tradable) preselectedSymbol else "RELIANCE"
        )
    }
    var side by remember { mutableStateOf(OrderSide.BUY) }
    var orderType by remember { mutableStateOf(OrderType.MARKET) }
    var qtyText by remember { mutableStateOf("10") }
    var limitText by remember { mutableStateOf("") }
    var slText by remember { mutableStateOf("") }
    var tpText by remember { mutableStateOf("") }
    var historyTab by remember { mutableStateOf("POSITIONS") }

    val priceMap = uiState.quotes.associate { it.symbol to it.price }
    val ltp = priceMap[symbol] ?: SymbolRegistry.find(symbol)?.seedPrice ?: 0.0
    val cash = account?.cashBalance ?: initialCapitalSetting
    val initCap = account?.initialCapital ?: initialCapitalSetting
    val realized = account?.realizedPnl ?: 0.0
    val feesPaid = account?.totalFeesPaid ?: 0.0
    val unrealized = positions.sumOf { p ->
        val cur = priceMap[p.symbol] ?: p.avgEntryPrice
        (cur - p.avgEntryPrice) * p.quantity
    }
    val holdingsValue = positions.sumOf { p -> (priceMap[p.symbol] ?: p.avgEntryPrice) * p.quantity }
    val totalEquity = cash + holdingsValue

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Portfolio Summary
        item {
            TerminalCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("PAPER PORTFOLIO VALUE", style = MaterialTheme.typography.labelSmall, color = ApexBlue)
                        Text(
                            PriceFormatter.inr(totalEquity),
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 24.sp,
                            color = ApexTextPrimary
                        )
                    }
                    OutlinedButton(
                        onClick = { onResetAccount(initialCapitalSetting) },
                        modifier = Modifier.testTag("paper_reset_button")
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                        Text("Reset")
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MetricCell("Virtual Cash", PriceFormatter.compactInr(cash))
                    MetricCell("Unrealized", PriceFormatter.compactInr(unrealized), valueColor = if (unrealized >= 0) ApexBull else ApexBear)
                    MetricCell("Realized", PriceFormatter.compactInr(realized), valueColor = if (realized >= 0) ApexBull else ApexBear)
                    MetricCell("Fees", PriceFormatter.compactInr(feesPaid))
                }
                Spacer(Modifier.height(12.dp))
                val curve = snapshots.map {
                    EquityPoint(it.timestampUtc, it.totalEquity, initCap)
                }
                EquityCurveChart(points = curve, showBenchmark = false)
            }
        }

        // Order Ticket
        item {
            TerminalCard {
                SectionHeader("Simulated Order Ticket", "Practice mode (no real money) · Fee 12 bps + slip ${PriceFormatter.num(slippageBps, 0)} bps")
                Spacer(Modifier.height(8.dp))

                // Symbol chips
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    tradable.take(10).forEach { s ->
                        FilterChip(
                            selected = symbol == s,
                            onClick = { symbol = s },
                            label = { Text(s, fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ApexBlueSoft,
                                selectedLabelColor = ApexBlue
                            )
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "LTP $symbol: ${PriceFormatter.inr(ltp)}",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 12.sp,
                    color = ApexTextSecondary
                )
                Spacer(Modifier.height(8.dp))

                // Buy/Sell & Market/Limit toggles
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { side = OrderSide.BUY },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (side == OrderSide.BUY) ApexBull else ApexSurface
                        ),
                        modifier = Modifier.weight(1f).testTag("order_side_buy")
                    ) {
                        Text("BUY", color = if (side == OrderSide.BUY) androidx.compose.ui.graphics.Color.Black else ApexTextSecondary)
                    }
                    Button(
                        onClick = { side = OrderSide.SELL },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (side == OrderSide.SELL) ApexBear else ApexSurface
                        ),
                        modifier = Modifier.weight(1f).testTag("order_side_sell")
                    ) {
                        Text("SELL", color = ApexTextPrimary)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = orderType == OrderType.MARKET, onClick = { orderType = OrderType.MARKET }, label = { Text("MARKET (Instant)") })
                    FilterChip(selected = orderType == OrderType.LIMIT, onClick = { orderType = OrderType.LIMIT }, label = { Text("LIMIT (At my price)") })
                }
                Spacer(Modifier.height(6.dp))

                val tfColors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = ApexSurface,
                    unfocusedContainerColor = ApexSurface,
                    focusedBorderColor = ApexBlue,
                    unfocusedBorderColor = ApexBorder
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = { qtyText = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Quantity") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        colors = tfColors,
                        modifier = Modifier.weight(1f).testTag("order_qty_input")
                    )
                    if (orderType == OrderType.LIMIT) {
                        OutlinedTextField(
                            value = limitText,
                            onValueChange = { limitText = it },
                            label = { Text("Limit ₹") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            colors = tfColors,
                            modifier = Modifier.weight(1f).testTag("order_limit_input")
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                if (side == OrderSide.BUY) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = slText,
                            onValueChange = { slText = it },
                            label = { Text("Stop Loss ₹ (opt)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            colors = tfColors,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = tpText,
                            onValueChange = { tpText = it },
                            label = { Text("Target ₹ (opt)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            colors = tfColors,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Stop Loss auto-sells to limit loss. Target auto-sells to lock in profit.",
                        style = MaterialTheme.typography.labelSmall,
                        color = ApexTextMuted
                    )
                    Spacer(Modifier.height(8.dp))
                }

                val qtyInt = qtyText.toIntOrNull() ?: 0
                val entryRef = if (orderType == OrderType.LIMIT) (limitText.toDoubleOrNull() ?: ltp) else ltp
                val estGross = qtyInt * entryRef
                val sizing = if (side == OrderSide.BUY) {
                    RiskCalculator.calculate(
                        capital = totalEquity,
                        maxRiskPct = maxRiskPerTradePct,
                        entryPrice = entryRef,
                        stopLoss = slText.toDoubleOrNull(),
                        targetPrice = tpText.toDoubleOrNull()
                    )
                } else null

                if (sizing != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(ApexBlueSoft)
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .testTag("risk_calculator_box")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Icon(Icons.Outlined.Calculate, contentDescription = null, tint = ApexBlue, modifier = Modifier.size(14.dp))
                                    Text(
                                        "Safe Qty: ${sizing.recommendedQty} (max risk ${PriceFormatter.num(maxRiskPerTradePct, 1)}%)",
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = ApexBlue
                                    )
                                }
                                Text(
                                    "Budget ${PriceFormatter.compactInr(sizing.maxLossBudgetInr)} · Risk/sh ${PriceFormatter.inr(sizing.riskPerShareInr)}" +
                                        (sizing.riskRewardRatio?.let { " · R:R ${PriceFormatter.num(it, 2)}" } ?: ""),
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 10.sp,
                                    color = ApexTextSecondary
                                )
                            }
                            TextButton(
                                onClick = { qtyText = sizing.recommendedQty.toString() },
                                modifier = Modifier.testTag("use_safe_qty_button")
                            ) {
                                Text("Use Qty", color = ApexBlue, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Total Order Cost", style = MaterialTheme.typography.bodySmall, color = ApexTextMuted)
                    Text(PriceFormatter.inr(estGross), fontFamily = JetBrainsMonoFamily, fontSize = 12.sp, color = ApexTextPrimary)
                }
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        onPlaceOrder(
                            symbol,
                            side,
                            orderType,
                            qtyInt,
                            limitText.toDoubleOrNull(),
                            slText.toDoubleOrNull(),
                            tpText.toDoubleOrNull()
                        )
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (side == OrderSide.BUY) ApexBull else ApexBear
                    ),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("paper_submit_order")
                ) {
                    Text(
                        text = "Submit Paper $side · $qtyInt $symbol",
                        color = if (side == OrderSide.BUY) androidx.compose.ui.graphics.Color.Black else ApexTextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Sub-tabs: Open Positions / Orders / Closed Trades
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("POSITIONS" to "Open (${positions.size})", "ORDERS" to "Orders (${orders.size})", "TRADES" to "Closed (${trades.size})").forEach { (k, l) ->
                        FilterChip(
                            selected = historyTab == k,
                            onClick = { historyTab = k },
                            label = { Text(l) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ApexBlueSoft,
                                selectedLabelColor = ApexBlue
                            )
                        )
                    }
                }
                if (trades.isNotEmpty()) {
                    TextButton(
                        onClick = { exportTradesLauncher.launch("apex_paper_trades.csv") },
                        modifier = Modifier.testTag("export_trades_csv_button")
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = "Export Trades CSV", tint = ApexBlue, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("CSV", color = ApexBlue)
                    }
                }
            }
        }

        when (historyTab) {
            "POSITIONS" -> {
                if (positions.isEmpty()) {
                    item {
                        EmptyStateCard(
                            icon = Icons.Outlined.AccountBalanceWallet,
                            title = "No open paper positions",
                            description = "Place a simulated BUY order above to track live unrealized P&L and SL/TP triggers."
                        )
                    }
                } else {
                    items(positions, key = { it.symbol }) { p ->
                        val cur = priceMap[p.symbol] ?: p.avgEntryPrice
                        val uPnl = (cur - p.avgEntryPrice) * p.quantity
                        val uPct = ((cur - p.avgEntryPrice) / p.avgEntryPrice) * 100.0
                        TerminalCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(p.symbol, style = MaterialTheme.typography.titleMedium, color = ApexTextPrimary)
                                    Text(
                                        "${p.quantity} qty · Avg ${PriceFormatter.inr(p.avgEntryPrice)}",
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 11.sp,
                                        color = ApexTextSecondary
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        PriceFormatter.inr(uPnl),
                                        fontFamily = JetBrainsMonoFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (uPnl >= 0) ApexBull else ApexBear
                                    )
                                    Text(
                                        PriceFormatter.signedPct(uPct),
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 11.sp,
                                        color = if (uPnl >= 0) ApexBull else ApexBear
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "SL: ${p.stopLoss?.let { PriceFormatter.inr(it) } ?: "—"} · TP: ${p.targetPrice?.let { PriceFormatter.inr(it) } ?: "—"}",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 10.sp,
                                    color = ApexTextMuted
                                )
                                OutlinedButton(
                                    onClick = { onPlaceOrder(p.symbol, OrderSide.SELL, OrderType.MARKET, p.quantity, null, null, null) }
                                ) {
                                    Text("Close Position", color = ApexBear)
                                }
                            }
                        }
                    }
                }
            }
            "ORDERS" -> {
                if (orders.isEmpty()) {
                    item {
                        EmptyStateCard(title = "No orders yet", description = "All simulated fills, pending limits, and rejections are logged here.")
                    }
                } else {
                    items(orders, key = { it.id }) { o ->
                        val sc = when (o.status) {
                            "FILLED" -> ApexBull
                            "PENDING" -> ApexAmber
                            "REJECTED" -> ApexBear
                            else -> ApexTextMuted
                        }
                        TerminalCard {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${o.side} ${o.quantity} ${o.symbol} (${o.orderType})", style = MaterialTheme.typography.titleSmall, color = ApexTextPrimary)
                                StatusPill(o.status, sc, sc.copy(alpha = 0.14f))
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Req: ${PriceFormatter.inr(o.requestedPrice)} · Exec: ${o.executedPrice?.let { PriceFormatter.inr(it) } ?: "—"} · ${MarketTime.formatIstShort(o.createdAtUtc)}",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 10.sp,
                                color = ApexTextSecondary
                            )
                            if (o.rejectionReason != null) {
                                Text(o.rejectionReason, style = MaterialTheme.typography.bodySmall, color = ApexBear)
                            }
                        }
                    }
                }
            }
            "TRADES" -> {
                if (trades.isEmpty()) {
                    item {
                        EmptyStateCard(title = "No closed trades yet", description = "Close an open position to see realized P&L and fees.")
                    }
                } else {
                    items(trades, key = { it.id }) { t ->
                        TerminalCard {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${t.symbol} · ${t.quantity} qty (${t.exitReason})", style = MaterialTheme.typography.titleSmall, color = ApexTextPrimary)
                                Text(
                                    PriceFormatter.inr(t.netPnl),
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (t.netPnl >= 0) ApexBull else ApexBear
                                )
                            }
                            Text(
                                "Entry ${PriceFormatter.inr(t.entryPrice)} → Exit ${PriceFormatter.inr(t.exitPrice)} (${PriceFormatter.signedPct(t.returnPct)})",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 10.sp,
                                color = ApexTextSecondary
                            )
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(68.dp)) }
    }
}
