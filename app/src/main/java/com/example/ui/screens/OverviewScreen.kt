package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TrendingDown
import androidx.compose.material.icons.outlined.TrendingUp
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ai.MacroAiUiState
import com.example.ai.MacroWorldAnalysis
import com.example.core.CsvExporter
import com.example.core.MarketTime
import com.example.core.PriceFormatter
import com.example.core.SymbolRegistry
import com.example.data.local.MacroBriefingEntity
import com.example.data.local.PaperAccountEntity
import com.example.data.local.PaperPositionEntity
import com.example.data.local.SignalEntity
import com.example.domain.DataSourceMode
import com.example.domain.MacroIndicatorQuote
import com.example.domain.PredictionClass
import com.example.domain.QuoteSnapshot
import com.example.domain.SignalAction
import com.example.ui.DashboardUiState
import com.example.ui.components.DataIntegrityBanner
import com.example.ui.components.DisclaimerStrip
import com.example.ui.components.MetricCell
import com.example.ui.components.MiniSparkline
import com.example.ui.components.PredictionBadge
import com.example.ui.components.SectionHeader
import com.example.ui.components.SignalBadge
import com.example.ui.components.StatusPill
import com.example.ui.components.TerminalCard
import com.example.ui.theme.ApexAmber
import com.example.ui.theme.ApexBear
import com.example.ui.theme.ApexBlue
import com.example.ui.theme.ApexBlueSoft
import com.example.ui.theme.ApexBorder
import com.example.ui.theme.ApexBull
import com.example.ui.theme.ApexCyan
import com.example.ui.theme.ApexSurface
import com.example.ui.theme.ApexSurfaceHigh
import com.example.ui.theme.ApexTextMuted
import com.example.ui.theme.ApexTextPrimary
import com.example.ui.theme.ApexTextSecondary
import com.example.ui.theme.JetBrainsMonoFamily

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OverviewScreen(
    uiState: DashboardUiState,
    signals: List<SignalEntity>,
    account: PaperAccountEntity?,
    positions: List<PaperPositionEntity>,
    macroBriefings: List<MacroBriefingEntity>,
    onOpenStock: (String) -> Unit,
    onOpenSignals: () -> Unit,
    onOpenPaper: () -> Unit,
    onOpenBacktest: () -> Unit,
    onOpenAiPerf: () -> Unit,
    onOpenSettings: () -> Unit,
    onSwitchMode: (DataSourceMode) -> Unit,
    onRetryRefresh: () -> Unit,
    onAnalyzeWorldEvents: () -> Unit,
    onOpenGuide: () -> Unit,
    onShowBanner: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showMacroHistory by remember { mutableStateOf(false) }
    var showBeginnerCard by remember { mutableStateOf(true) }

    val exportBriefingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val csv = CsvExporter.macroBriefingsToCsv(macroBriefings)
                context.contentResolver.openOutputStream(uri)?.use { it.write(csv.toByteArray(Charsets.UTF_8)) }
            }.onSuccess {
                onShowBanner("Macro briefings exported to CSV.")
            }.onFailure {
                onShowBanner("CSV export failed: ${it.localizedMessage}")
            }
        }
    }

    val marketStatus = MarketTime.getMarketStatus()
    val priceMap = uiState.quotes.associate { it.symbol to it.price }
    val positionsValue = positions.sumOf { p -> (priceMap[p.symbol] ?: p.avgEntryPrice) * p.quantity }
    val cash = account?.cashBalance ?: 10_00_000.0
    val initCap = account?.initialCapital ?: 10_00_000.0
    val totalEquity = cash + positionsValue
    val totalPnl = totalEquity - initCap
    val totalPnlPct = if (initCap > 0) (totalPnl / initCap) * 100.0 else 0.0
    val activeActionable = signals.filter { it.action == "BUY" || it.action == "SELL" || it.action == "EXIT" }.take(4)

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            DataIntegrityBanner(
                connectionState = uiState.connectionState,
                mode = uiState.activeMode,
                errorMessage = uiState.errorMessage,
                onSwitchToDemo = { onSwitchMode(DataSourceMode.SYNTHETIC_DEMO) },
                onRetryLive = { onSwitchMode(DataSourceMode.LIVE_DELAYED) }
            )
        }

        // Market Status Strip
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = marketStatus.label,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (MarketTime.isMarketOpen()) ApexBull else ApexTextSecondary
                    )
                    Text(
                        text = if (uiState.lastUpdatedUtc > 0) {
                            val lat = if (uiState.feedLatencyMs > 0) " · ${uiState.feedLatencyMs}ms" else ""
                            "${uiState.quoteSourceLabel}$lat · ${MarketTime.formatIstTime(uiState.lastUpdatedUtc)}"
                        } else "Initializing market feed...",
                        style = MaterialTheme.typography.bodySmall,
                        color = ApexTextMuted
                    )
                }
                if (uiState.isRefreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = ApexBlue
                    )
                } else {
                    StatusPill(
                        text = marketStatus.shortLabel,
                        textColor = if (MarketTime.isMarketOpen()) ApexBull else ApexAmber,
                        bgColor = if (MarketTime.isMarketOpen()) ApexBull.copy(alpha = 0.14f) else ApexAmber.copy(alpha = 0.14f)
                    )
                }
            }
        }

        // Friendly dismissible Quick Start card for beginners
        if (showBeginnerCard) {
            item {
                TerminalCard(borderColor = ApexBlue.copy(alpha = 0.4f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "New to trading? Start in 3 easy steps",
                            style = MaterialTheme.typography.titleSmall,
                            color = ApexBlue
                        )
                        TextButton(onClick = { showBeginnerCard = false }) {
                            Text("Hide", color = ApexTextMuted, fontSize = 11.sp)
                        }
                    }
                    Text(
                        "1. Check today's global news below  •  2. Tap any stock for a plain-English summary  •  3. Practice safely with ₹10L virtual cash (no real money).",
                        style = MaterialTheme.typography.bodySmall,
                        color = ApexTextSecondary
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onOpenGuide, modifier = Modifier.testTag("overview_open_guide_button")) {
                            Text("Open Simple Guide", color = ApexBlue, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(onClick = onOpenPaper) {
                            Text("Try Practice Trade", color = ApexBull, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        // Indices horizontal carousel (NIFTY 50, BANK NIFTY, NIFTY IT)
        item {
            if (uiState.indices.isEmpty() && uiState.isLoading) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(110.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = ApexBlue)
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    uiState.indices.forEach { idx ->
                        IndexTickerCard(
                            quote = idx,
                            onClick = { onOpenStock(idx.symbol) }
                        )
                    }
                }
            }
        }

        // Global Macro Live Strip (USD/INR, Brent Crude, India VIX, Gold, S&P 500, Nasdaq)
        if (uiState.macroQuotes.isNotEmpty()) {
            item {
                GlobalMacroStrip(uiState.macroQuotes)
            }
        }

        // Portfolio Hero Card
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(Color(0xFF10203A), Color(0xFF0D1420), Color(0xFF0F1826))
                        )
                    )
                    .clickable(onClick = onOpenPaper)
                    .testTag("overview_portfolio_card")
                    .padding(16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "PRACTICE PORTFOLIO (NO REAL MONEY)",
                            style = MaterialTheme.typography.labelSmall,
                            color = ApexBlue
                        )
                        StatusPill("VIRTUAL CASH", ApexCyan, Color(0x1F00D4FF))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Text(
                            text = PriceFormatter.inr(totalEquity),
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 26.sp,
                            color = ApexTextPrimary
                        )
                        Text(
                            text = PriceFormatter.signedPct(totalPnlPct),
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            color = if (totalPnl >= 0) ApexBull else ApexBear
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        MetricCell("Cash", PriceFormatter.compactInr(cash))
                        MetricCell("Open Pos", positions.size.toString())
                        MetricCell(
                            "Net P&L",
                            PriceFormatter.compactInr(totalPnl),
                            valueColor = if (totalPnl >= 0) ApexBull else ApexBear
                        )
                        MetricCell(
                            "Ledger Acc.",
                            if (uiState.ledgerStats.evaluatedCount > 0) {
                                PriceFormatter.pct(uiState.ledgerStats.overallAccuracyPct)
                            } else "Pending"
                        )
                    }
                }
            }
        }

        // Market Breadth bar
        item {
            val b = uiState.marketBreadth
            val total = (b.advancing + b.declining + b.unchanged).coerceAtLeast(1)
            TerminalCard {
                SectionHeader("Market Health (Breadth)", "Rising (green) vs falling (red) tracked stocks")
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(ApexSurfaceHigh)
                ) {
                    if (b.advancing > 0) {
                        Box(
                            modifier = Modifier
                                .weight(b.advancing.toFloat())
                                .height(10.dp)
                                .background(ApexBull)
                        )
                    }
                    if (b.unchanged > 0) {
                        Box(
                            modifier = Modifier
                                .weight(b.unchanged.toFloat())
                                .height(10.dp)
                                .background(ApexTextMuted)
                        )
                    }
                    if (b.declining > 0) {
                        Box(
                            modifier = Modifier
                                .weight(b.declining.toFloat())
                                .height(10.dp)
                                .background(ApexBear)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "Adv: ${b.advancing} (${(b.advancing * 100 / total)}%)",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 11.sp,
                        color = ApexBull
                    )
                    Text(
                        "Flat: ${b.unchanged}",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 11.sp,
                        color = ApexTextMuted
                    )
                    Text(
                        "Dec: ${b.declining} (${(b.declining * 100 / total)}%)",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 11.sp,
                        color = ApexBear
                    )
                }
            }
        }

        // Daily World & Macro AI Briefing (Gemini + Live RSS)
        item {
            MacroWorldAiBriefingCard(
                state = uiState.macroAiState,
                headlinesError = uiState.globalHeadlinesError,
                historyCount = macroBriefings.size,
                onOpenHistory = { showMacroHistory = true },
                onAnalyze = onAnalyzeWorldEvents
            )
        }

        // Quick Lab Actions (Backtest, AI Perf, Settings)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                QuickActionTile(
                    icon = Icons.AutoMirrored.Outlined.ShowChart,
                    label = "Backtest",
                    tint = ApexBlue,
                    onClick = onOpenBacktest,
                    modifier = Modifier.weight(1f).testTag("quick_backtest")
                )
                QuickActionTile(
                    icon = Icons.Outlined.Assessment,
                    label = "AI Metrics",
                    tint = ApexBull,
                    onClick = onOpenAiPerf,
                    modifier = Modifier.weight(1f).testTag("quick_ai_perf")
                )
                QuickActionTile(
                    icon = Icons.Outlined.Settings,
                    label = "Settings",
                    tint = ApexAmber,
                    onClick = onOpenSettings,
                    modifier = Modifier.weight(1f).testTag("quick_settings")
                )
            }
        }

        // Active Actionable Signals
        item {
            SectionHeader(
                title = "Active AI Signals",
                subtitle = "${activeActionable.size} actionable · ${signals.size} logged total",
                actionLabel = "View All",
                onAction = onOpenSignals
            )
        }

        if (activeActionable.isEmpty()) {
            item {
                TerminalCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Outlined.Bolt, contentDescription = null, tint = ApexTextMuted)
                        Text(
                            text = "No BUY/SELL signals pass risk gates right now. Strict thresholds prevent forced low-edge trades.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ApexTextSecondary
                        )
                    }
                }
            }
        } else {
            items(activeActionable, key = { it.id }) { sig ->
                TerminalCard(
                    onClick = { onOpenStock(sig.symbol) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SignalBadge(SignalAction.entries.firstOrNull { it.name == sig.action } ?: SignalAction.NO_TRADE)
                            Text(
                                SymbolRegistry.shortSymbol(sig.symbol),
                                style = MaterialTheme.typography.titleMedium,
                                color = ApexTextPrimary
                            )
                        }
                        Text(
                            text = "R:R ${PriceFormatter.num(sig.riskRewardRatio)}",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 12.sp,
                            color = ApexBlue
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = sig.explanation,
                        style = MaterialTheme.typography.bodySmall,
                        color = ApexTextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Top Bullish & Bearish Movers
        if (uiState.topBullish.isNotEmpty()) {
            item {
                SectionHeader("Top Bullish Movers", "Strongest session gainers")
            }
            item {
                MoversRow(uiState.topBullish, isBull = true, onClick = onOpenStock)
            }
        }

        if (uiState.topBearish.isNotEmpty()) {
            item {
                SectionHeader("Top Bearish Movers", "Weakest session movers")
            }
            item {
                MoversRow(uiState.topBearish, isBull = false, onClick = onOpenStock)
            }
        }

        item {
            DisclaimerStrip()
            Spacer(Modifier.height(68.dp))
        }
    }

    if (showMacroHistory) {
        ModalBottomSheet(
            onDismissRequest = { showMacroHistory = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = ApexSurface
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Saved Macro Briefings (${macroBriefings.size})", style = MaterialTheme.typography.titleMedium, color = ApexTextPrimary)
                    if (macroBriefings.isNotEmpty()) {
                        TextButton(
                            onClick = { exportBriefingsLauncher.launch("apex_macro_briefings.csv") },
                            modifier = Modifier.testTag("export_macro_csv_button")
                        ) {
                            Icon(Icons.Outlined.Download, contentDescription = "Export CSV", tint = ApexBlue, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("CSV", color = ApexBlue)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (macroBriefings.isEmpty()) {
                    Text("No saved briefings yet. Tap Analyze World Events to generate your first briefing.", style = MaterialTheme.typography.bodySmall, color = ApexTextMuted)
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.height(340.dp)
                    ) {
                        items(macroBriefings, key = { it.id }) { b ->
                            val biasColor = when (b.globalBias) {
                                "RISK_ON" -> ApexBull
                                "RISK_OFF" -> ApexBear
                                else -> ApexAmber
                            }
                            TerminalCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        StatusPill(b.globalBias.replace('_', ' '), biasColor, biasColor.copy(alpha = 0.14f))
                                        StatusPill("SCORE ${if (b.macroImpactScore >= 0) "+" else ""}${b.macroImpactScore}", ApexBlue, ApexBlueSoft)
                                    }
                                    Text(
                                        MarketTime.formatIstShort(b.generatedAtUtc),
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 10.sp,
                                        color = ApexTextMuted
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text("NIFTY Tilt: ${b.niftyShortTermTilt} · ${b.sourceHeadlinesCount} headlines", fontFamily = JetBrainsMonoFamily, fontSize = 10.sp, color = ApexTextSecondary)
                                Spacer(Modifier.height(4.dp))
                                Text(b.executiveSummary, style = MaterialTheme.typography.bodySmall, color = ApexTextPrimary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GlobalMacroStrip(quotes: List<MacroIndicatorQuote>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "GLOBAL MACRO DRIVERS (LIVE)",
            style = MaterialTheme.typography.labelSmall,
            color = ApexTextMuted
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            quotes.forEach { m ->
                val rawPos = m.changePct >= 0.0
                val isGood = if (m.invertRiskColor) !rawPos else rawPos
                val accent = if (isGood) ApexBull else ApexBear
                val plainHint = when (m.key) {
                    "USDINR" -> if (rawPos) "Weaker ₹ hurts" else "Stronger ₹ helps"
                    "BRENT" -> if (rawPos) "Higher oil hurts" else "Lower oil helps"
                    "INDIAVIX" -> if (rawPos) "Fear rising" else "Market calmer"
                    "GOLD" -> "Safe-haven metal"
                    "SPX" -> "US market mood"
                    "IXIC" -> "US tech mood"
                    else -> "Global driver"
                }
                TerminalCard(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.width(134.dp).testTag("macro_tile_${m.key}")
                ) {
                    Text(
                        text = m.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = ApexTextSecondary,
                        maxLines = 1
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "${m.unitPrefix}${PriceFormatter.num(m.price, m.decimals)}",
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        color = ApexTextPrimary,
                        maxLines = 1
                    )
                    Text(
                        text = PriceFormatter.signedPct(m.changePct),
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 11.sp,
                        color = accent
                    )
                    Text(
                        text = plainHint,
                        fontSize = 9.sp,
                        color = ApexTextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun IndexTickerCard(
    quote: QuoteSnapshot,
    onClick: () -> Unit
) {
    val isPos = quote.changePct >= 0
    val accent = if (isPos) ApexBull else ApexBear
    TerminalCard(
        modifier = Modifier
            .width(168.dp)
            .testTag("index_card_${quote.symbol}"),
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = quote.name,
                style = MaterialTheme.typography.labelLarge,
                color = ApexTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            PredictionBadge(quote.predictedClass)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = PriceFormatter.inr(quote.price, showSymbol = false),
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp,
            color = ApexTextPrimary
        )
        Text(
            text = "${PriceFormatter.signedPrice(quote.change)} (${PriceFormatter.signedPct(quote.changePct)})",
            fontFamily = JetBrainsMonoFamily,
            fontSize = 11.sp,
            color = accent
        )
        Spacer(Modifier.height(8.dp))
        MiniSparkline(
            values = quote.sparkline,
            isPositive = isPos,
            modifier = Modifier.fillMaxWidth().height(34.dp)
        )
    }
}

@Composable
private fun QuickActionTile(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    TerminalCard(
        modifier = modifier,
        contentPadding = PaddingValues(vertical = 12.dp, horizontal = 10.dp),
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = ApexTextPrimary, maxLines = 1)
        }
    }
}

@Composable
private fun MoversRow(
    items: List<QuoteSnapshot>,
    isBull: Boolean,
    onClick: (String) -> Unit
) {
    val accent = if (isBull) ApexBull else ApexBear
    val icon = if (isBull) Icons.Outlined.TrendingUp else Icons.Outlined.TrendingDown
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items.forEach { q ->
            TerminalCard(
                modifier = Modifier.width(142.dp),
                onClick = { onClick(q.symbol) }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        SymbolRegistry.shortSymbol(q.symbol),
                        style = MaterialTheme.typography.titleSmall,
                        color = ApexTextPrimary,
                        maxLines = 1
                    )
                    Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(15.dp))
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    PriceFormatter.inr(q.price),
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    color = ApexTextPrimary
                )
                Text(
                    PriceFormatter.signedPct(q.changePct),
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 12.sp,
                    color = accent
                )
            }
        }
    }
}

@Composable
private fun MacroWorldAiBriefingCard(
    state: MacroAiUiState,
    headlinesError: String?,
    historyCount: Int,
    onOpenHistory: () -> Unit,
    onAnalyze: () -> Unit
) {
    TerminalCard(
        borderColor = ApexBlue.copy(alpha = 0.45f),
        modifier = Modifier.fillMaxWidth().testTag("macro_world_ai_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Public,
                    contentDescription = "Global Macro AI",
                    tint = ApexBlue,
                    modifier = Modifier.size(18.dp)
                )
                Column {
                    Text(
                        text = "Daily World & Macro AI",
                        style = MaterialTheme.typography.titleSmall,
                        color = ApexTextPrimary
                    )
                    Text(
                        text = "Global news RSS + live macro + ML signals",
                        style = MaterialTheme.typography.bodySmall,
                        fontSize = 11.sp,
                        color = ApexTextMuted
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (historyCount > 0) {
                    TextButton(
                        onClick = onOpenHistory,
                        modifier = Modifier.testTag("open_macro_history_button")
                    ) {
                        Icon(Icons.Outlined.History, contentDescription = "Macro History", tint = ApexBlue, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("$historyCount", color = ApexBlue, fontSize = 11.sp)
                    }
                }
                StatusPill("GEMINI", ApexBlue, ApexBlueSoft)
            }
        }

        Spacer(Modifier.height(10.dp))

        when (state) {
            MacroAiUiState.Idle -> {
                Text(
                    text = "Analyze today's RBI, Fed, crude oil, USD/INR, tariff, and geopolitical headlines to see how world events may push NIFTY 50 and NSE sectors up or down.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ApexTextSecondary
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = onAnalyze,
                    colors = ButtonDefaults.buttonColors(containerColor = ApexBlue),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("analyze_world_events_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Public,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Analyze World Events")
                }
            }

            MacroAiUiState.Loading -> {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = ApexBlue
                    )
                    Text(
                        text = "Fetching live global RSS headlines and analyzing macro impact...",
                        style = MaterialTheme.typography.bodySmall,
                        color = ApexTextSecondary
                    )
                }
            }

            is MacroAiUiState.Error -> {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.WarningAmber,
                        contentDescription = "AI Error",
                        tint = ApexBear,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = ApexBear
                    )
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = onAnalyze,
                    colors = ButtonDefaults.buttonColors(containerColor = ApexBlue),
                    modifier = Modifier.testTag("retry_world_events_button")
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Retry Analysis")
                }
            }

            is MacroAiUiState.Success -> MacroWorldSuccessContent(
                analysis = state.analysis,
                headlinesError = headlinesError,
                onRefresh = onAnalyze
            )
        }
    }
}

@Composable
private fun MacroWorldSuccessContent(
    analysis: MacroWorldAnalysis,
    headlinesError: String?,
    onRefresh: () -> Unit
) {
    val biasColor = when (analysis.globalBias) {
        "RISK_ON" -> ApexBull
        "RISK_OFF" -> ApexBear
        else -> ApexAmber
    }
    val biasLabel = when (analysis.globalBias) {
        "RISK_ON" -> "POSITIVE MOOD"
        "RISK_OFF" -> "CAUTIOUS MOOD"
        else -> "MIXED MOOD"
    }
    val tiltColor = when (analysis.niftyShortTermTilt) {
        "BULLISH" -> ApexBull
        "BEARISH" -> ApexBear
        else -> ApexAmber
    }
    val scoreText = if (analysis.macroImpactScore >= 0) "+${analysis.macroImpactScore}" else "${analysis.macroImpactScore}"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        StatusPill(biasLabel, biasColor, biasColor.copy(alpha = 0.14f))
        StatusPill("NIFTY: ${analysis.niftyShortTermTilt}", tiltColor, tiltColor.copy(alpha = 0.14f))
        StatusPill("IMPACT $scoreText/100", ApexBlue, ApexBlueSoft)
    }

    if (headlinesError != null) {
        Spacer(Modifier.height(6.dp))
        Text(
            text = headlinesError,
            style = MaterialTheme.typography.bodySmall,
            color = ApexAmber
        )
    }

    Spacer(Modifier.height(8.dp))
    Text(
        text = analysis.executiveSummary,
        style = MaterialTheme.typography.bodySmall,
        color = ApexTextPrimary
    )

    if (analysis.drivers.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = ApexBorder)
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Key World Drivers",
            style = MaterialTheme.typography.labelLarge,
            color = ApexTextSecondary
        )
        Spacer(Modifier.height(6.dp))
        analysis.drivers.forEach { d ->
            val dColor = when (d.polarity) {
                "BULLISH" -> ApexBull
                "BEARISH" -> ApexBear
                else -> ApexAmber
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = d.event,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ApexTextPrimary,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    StatusPill(d.polarity, dColor, dColor.copy(alpha = 0.14f))
                }
                if (d.sectorImpact.isNotBlank()) {
                    Text(
                        text = "Sectors: ${d.sectorImpact}",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 10.sp,
                        color = ApexBlue
                    )
                }
                if (d.whyItMatters.isNotBlank()) {
                    Text(
                        text = d.whyItMatters,
                        style = MaterialTheme.typography.bodySmall,
                        fontSize = 11.sp,
                        color = ApexTextSecondary
                    )
                }
            }
        }
    }

    if (analysis.keyRisks.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Key Risks",
            style = MaterialTheme.typography.labelLarge,
            color = ApexAmber
        )
        Spacer(Modifier.height(4.dp))
        analysis.keyRisks.forEach { r ->
            Text(
                text = "• $r",
                style = MaterialTheme.typography.bodySmall,
                fontSize = 11.sp,
                color = ApexTextSecondary
            )
        }
    }

    if (analysis.combinedSignalGuidance.isNotBlank()) {
        Spacer(Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(ApexSurfaceHigh)
                .padding(10.dp)
        ) {
            Text(
                text = analysis.combinedSignalGuidance,
                style = MaterialTheme.typography.bodySmall,
                fontSize = 11.sp,
                color = ApexTextPrimary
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
            text = "${analysis.sourceHeadlinesCount} headlines · ${MarketTime.formatIstShort(analysis.generatedAtUtc)}",
            fontFamily = JetBrainsMonoFamily,
            fontSize = 10.sp,
            color = ApexTextMuted
        )
        TextButton(
            onClick = onRefresh,
            modifier = Modifier.testTag("refresh_world_events_button")
        ) {
            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh World AI", tint = ApexBlue, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Refresh", color = ApexBlue)
        }
    }
}

