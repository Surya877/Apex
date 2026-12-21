package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Article
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ai.StockAiUiState
import com.example.ai.StockMacroVerdict
import com.example.core.MarketTime
import com.example.core.PriceFormatter
import com.example.core.SymbolRegistry
import com.example.domain.CandleInterval
import com.example.domain.NewsFeedState
import com.example.domain.PredictionHorizon
import com.example.domain.SentimentLabel
import com.example.ui.DashboardUiState
import com.example.ui.components.CandlestickChart
import com.example.ui.components.MetricCell
import com.example.ui.components.PredictionBadge
import com.example.ui.components.ProbabilityDistributionBars
import com.example.ui.components.RegimeBadge
import com.example.ui.components.SectionHeader
import com.example.ui.components.SignalBadge
import com.example.ui.components.StatusPill
import com.example.ui.components.TerminalCard
import com.example.ui.components.buildPlainEnglishSummary
import com.example.ui.components.sentimentColor
import com.example.ui.theme.ApexAmber
import com.example.ui.theme.ApexBear
import com.example.ui.theme.ApexBlue
import com.example.ui.theme.ApexBlueSoft
import com.example.ui.theme.ApexBull
import com.example.ui.theme.ApexSurfaceHigh
import com.example.ui.theme.ApexTextMuted
import com.example.ui.theme.ApexTextPrimary
import com.example.ui.theme.ApexTextSecondary
import com.example.ui.theme.JetBrainsMonoFamily

@Composable
fun StockAnalysisScreen(
    uiState: DashboardUiState,
    onBack: () -> Unit,
    onChangeInterval: (CandleInterval) -> Unit,
    onChangeHorizon: (PredictionHorizon) -> Unit,
    onRunStockAi: (String) -> Unit,
    onPaperTrade: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }

    val bundle = uiState.selectedAnalysis
    val symbol = bundle?.instrument?.symbol ?: uiState.selectedSymbol
    var showEma by remember { mutableStateOf(true) }
    var showVwap by remember { mutableStateOf(true) }
    var showBb by remember { mutableStateOf(true) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header bar
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("analysis_back_button")) {
                        Icon(
                            Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Back",
                            tint = ApexTextPrimary
                        )
                    }
                    Column {
                        Text(
                            SymbolRegistry.shortSymbol(symbol),
                            style = MaterialTheme.typography.headlineSmall,
                            color = ApexTextPrimary
                        )
                        Text(
                            bundle?.instrument?.displayName ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = ApexTextMuted
                        )
                    }
                }
                if (bundle != null && !bundle.instrument.isIndex) {
                    Button(
                        onClick = { onPaperTrade(symbol) },
                        colors = ButtonDefaults.buttonColors(containerColor = ApexBlue),
                        modifier = Modifier.testTag("analysis_trade_button")
                    ) {
                        Icon(Icons.Outlined.ShoppingCart, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Paper Trade")
                    }
                }
            }
        }

        if (uiState.isAnalyzingSymbol && bundle == null) {
            item {
                Box(modifier = Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ApexBlue)
                }
            }
            return@LazyColumn
        }

        if (uiState.analysisError != null) {
            item {
                TerminalCard(borderColor = ApexBear.copy(alpha = 0.5f)) {
                    Text(uiState.analysisError, color = ApexBear, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        if (bundle != null) {
            val ind = bundle.indicators.latest
            val pred = bundle.prediction
            val sig = bundle.signal

            // Price + Chart Card
            item {
                TerminalCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                PriceFormatter.inr(pred.referencePrice),
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 24.sp,
                                color = ApexTextPrimary
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                RegimeBadge(ind.regime)
                                if (pred.isSynthetic) {
                                    StatusPill("DEMO·SYNTH", ApexAmber, ApexAmber.copy(alpha = 0.14f))
                                }
                            }
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            SignalBadge(sig.action)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "R:R ${PriceFormatter.num(sig.riskRewardRatio)}",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp,
                                color = ApexBlue
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CandleInterval.entries.forEach { iv ->
                            FilterChip(
                                selected = uiState.selectedInterval == iv,
                                onClick = { onChangeInterval(iv) },
                                label = { Text(iv.label, fontFamily = JetBrainsMonoFamily, fontSize = 11.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ApexBlueSoft,
                                    selectedLabelColor = ApexBlue
                                )
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(selected = showEma, onClick = { showEma = !showEma }, label = { Text("EMA 9/21") })
                        FilterChip(selected = showVwap, onClick = { showVwap = !showVwap }, label = { Text("VWAP") })
                        FilterChip(selected = showBb, onClick = { showBb = !showBb }, label = { Text("Bollinger") })
                    }
                    Spacer(Modifier.height(6.dp))
                    CandlestickChart(
                        candles = bundle.candles,
                        indicators = bundle.indicators,
                        showEma = showEma,
                        showVwap = showVwap,
                        showBollinger = showBb
                    )
                }
            }

            // Plain-English Summary Card (Beginner-Friendly)
            item {
                val summaryBullets = remember(ind, pred.referencePrice) {
                    buildPlainEnglishSummary(ind, pred.referencePrice)
                }
                TerminalCard(
                    borderColor = ApexBlue.copy(alpha = 0.35f),
                    modifier = Modifier.fillMaxWidth().testTag("plain_english_summary_card")
                ) {
                    SectionHeader(
                        "Plain-English Summary",
                        "What the chart & indicators mean right now"
                    )
                    Spacer(Modifier.height(10.dp))
                    summaryBullets.forEachIndexed { idx, bullet ->
                        val pillColor = sentimentColor(bullet.sentiment)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(modifier = Modifier.width(86.dp)) {
                                Text(
                                    bullet.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ApexTextMuted
                                )
                                Spacer(Modifier.height(2.dp))
                                StatusPill(
                                    bullet.status,
                                    pillColor,
                                    pillColor.copy(alpha = 0.14f)
                                )
                            }
                            Text(
                                bullet.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = ApexTextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (idx < summaryBullets.lastIndex) {
                            Spacer(Modifier.height(2.dp))
                        }
                    }
                }
            }

            // Prediction Horizon + Ensemble Forecast
            item {
                TerminalCard {
                    SectionHeader("AI Ensemble Forecast", "${pred.modelVersion} · strictly causal features")
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PredictionHorizon.entries.forEach { h ->
                            FilterChip(
                                selected = uiState.selectedHorizon == h,
                                onClick = { onChangeHorizon(h) },
                                label = { Text(h.label, fontSize = 11.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ApexBlueSoft,
                                    selectedLabelColor = ApexBlue
                                )
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        MetricCell("Direction", pred.predictedClass.shortLabel, valueColor = if (pred.predictedClass.isBullish) ApexBull else if (pred.predictedClass.isBearish) ApexBear else ApexTextPrimary)
                        MetricCell("AI Confidence", PriceFormatter.pct(pred.calibratedConfidence * 100), valueColor = ApexBlue)
                        MetricCell("Model Agree", PriceFormatter.pct(pred.modelAgreement * 100))
                        MetricCell("Est. Move", PriceFormatter.signedPct(pred.expectedReturnPct), valueColor = if (pred.expectedReturnPct >= 0) ApexBull else ApexBear)
                    }
                    Spacer(Modifier.height(12.dp))
                    ProbabilityDistributionBars(pred.probabilities)
                    Spacer(Modifier.height(10.dp))
                    Text("Independent Model Votes", style = MaterialTheme.typography.labelLarge, color = ApexTextSecondary)
                    Spacer(Modifier.height(6.dp))
                    pred.modelOutputs.forEach { m ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(m.modelName, style = MaterialTheme.typography.bodySmall, color = ApexTextPrimary, modifier = Modifier.weight(1f))
                            PredictionBadge(m.predictedClass)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "${PriceFormatter.num(m.confidence * 100, 1)}%",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp,
                                color = ApexTextSecondary
                            )
                        }
                    }
                }
            }

            // Signal Explanation Card
            item {
                TerminalCard {
                    SectionHeader("Signal Plan & Explanation", sig.validityStatus)
                    Spacer(Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        MetricCell("Entry Low", PriceFormatter.inr(sig.entryLow))
                        MetricCell("Stop Loss", PriceFormatter.inr(sig.stopLoss), valueColor = ApexBear)
                        MetricCell("Target 1", PriceFormatter.inr(sig.target1), valueColor = ApexBull)
                        MetricCell("Target 2", PriceFormatter.inr(sig.target2), valueColor = ApexBull)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(sig.explanation, style = MaterialTheme.typography.bodySmall, color = ApexTextPrimary)
                }
            }

            // Complete Technical Indicator Matrix
            item {
                TerminalCard {
                    SectionHeader("Technical Analysis Engine", "Key numbers with quick plain hints")
                    Spacer(Modifier.height(10.dp))
                    IndicatorRow("SMA 20 / 50", "${PriceFormatter.num(ind.sma20, 1)} / ${PriceFormatter.num(ind.sma50, 1)}", hint = "Simple moving averages")
                    IndicatorRow("SMA 100 / 200", "${PriceFormatter.num(ind.sma100, 1)} / ${PriceFormatter.num(ind.sma200, 1)}", hint = "Long-term trend lines")
                    IndicatorRow("EMA 9 / 21 / 50", "${PriceFormatter.num(ind.ema9, 1)} / ${PriceFormatter.num(ind.ema21, 1)} / ${PriceFormatter.num(ind.ema50, 1)}", hint = "Fast trend averages")
                    IndicatorRow("RSI (14)", PriceFormatter.num(ind.rsi14, 1), if (ind.rsi14 > 70) ApexBear else if (ind.rsi14 < 30) ApexBull else ApexTextPrimary, hint = "<30 oversold · >70 overbought")
                    IndicatorRow("MACD / Signal / Hist", "${PriceFormatter.num(ind.macdLine, 2)} / ${PriceFormatter.num(ind.macdSignal, 2)} / ${PriceFormatter.num(ind.macdHist, 2)}", hint = "Positive histogram = rising momentum")
                    IndicatorRow("Stoch RSI %K / %D", "${PriceFormatter.num(ind.stochRsiK, 1)} / ${PriceFormatter.num(ind.stochRsiD, 1)}", hint = "Fast momentum oscillator")
                    IndicatorRow("ROC (10)", PriceFormatter.signedPct(ind.roc10), hint = "10-bar price change")
                    IndicatorRow("BB Upper / Mid / Low", "${PriceFormatter.num(ind.bbUpper, 1)} / ${PriceFormatter.num(ind.bbMiddle, 1)} / ${PriceFormatter.num(ind.bbLower, 1)}", hint = "Normal price range bands")
                    IndicatorRow("ATR (14) / HV (20)", "${PriceFormatter.num(ind.atr14, 2)} / ${PriceFormatter.pct(ind.historicalVol20 * 100)}", hint = "Typical swing per bar")
                    IndicatorRow("VWAP / RVOL", "${PriceFormatter.num(ind.vwap, 1)} / ${PriceFormatter.num(ind.relativeVolume, 2)}x", hint = "Avg traded price · volume vs normal")
                    IndicatorRow("Support / Resistance", "${PriceFormatter.num(ind.supportLevel, 1)} / ${PriceFormatter.num(ind.resistanceLevel, 1)}", hint = "Likely bounce / ceiling zones")
                    IndicatorRow("Trend Strength (ADX)", PriceFormatter.num(ind.trendStrength, 1), hint = ">25 strong trend · <20 sideways")
                    IndicatorRow("Breakout", ind.breakoutSignal, ApexBlue)
                    IndicatorRow("Patterns", ind.candlePatterns.joinToString(", "))
                }
            }
        }

        // AI News + Quant Combined Verdict (Gemini via Firebase AI Logic)
        item {
            StockAiVerdictCard(
                symbol = symbol,
                state = uiState.stockAiState,
                onRunVerdict = { onRunStockAi(symbol) }
            )
        }

        // News & Sentiment Section
        item {
            SectionHeader("News & Sentiment Intelligence", "Authorized public RSS feed · never fabricated")
        }
        when (val ns = uiState.newsState) {
            NewsFeedState.Loading -> item {
                TerminalCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = ApexBlue)
                        Text("Fetching verified RSS headlines...", style = MaterialTheme.typography.bodySmall, color = ApexTextSecondary)
                    }
                }
            }
            is NewsFeedState.Unavailable -> item {
                TerminalCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Outlined.Article, contentDescription = null, tint = ApexAmber)
                        Text(ns.reason, style = MaterialTheme.typography.bodySmall, color = ApexTextSecondary)
                    }
                }
            }
            is NewsFeedState.Loaded -> {
                items(ns.articles, key = { it.id }) { art ->
                    val (sc, sb) = when (art.sentiment) {
                        SentimentLabel.POSITIVE -> ApexBull to ApexBull.copy(alpha = 0.14f)
                        SentimentLabel.NEGATIVE -> ApexBear to ApexBear.copy(alpha = 0.14f)
                        SentimentLabel.NEUTRAL -> ApexTextSecondary to ApexSurfaceHigh
                    }
                    TerminalCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(art.source, style = MaterialTheme.typography.labelSmall, color = ApexBlue)
                            StatusPill(art.sentiment.label, sc, sb)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(art.title, style = MaterialTheme.typography.bodyMedium, color = ApexTextPrimary)
                        Spacer(Modifier.height(3.dp))
                        Text(
                            MarketTime.formatIstShort(art.publishedAtUtc),
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 10.sp,
                            color = ApexTextMuted
                        )
                    }
                }
            }
            NewsFeedState.Idle -> Unit
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun IndicatorRow(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color = ApexTextPrimary,
    hint: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = ApexTextMuted)
            if (!hint.isNullOrBlank()) {
                Text(hint, style = MaterialTheme.typography.labelSmall, fontSize = 10.sp, color = ApexTextMuted.copy(alpha = 0.72f))
            }
        }
        Text(
            value,
            fontFamily = JetBrainsMonoFamily,
            fontSize = 11.sp,
            color = valueColor
        )
    }
}

@Composable
private fun StockAiVerdictCard(
    symbol: String,
    state: StockAiUiState,
    onRunVerdict: () -> Unit
) {
    TerminalCard(
        borderColor = ApexBlue.copy(alpha = 0.45f),
        modifier = Modifier.fillMaxWidth().testTag("stock_ai_verdict_card")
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
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = "AI News + Quant Verdict",
                    tint = ApexBlue,
                    modifier = Modifier.size(18.dp)
                )
                Column {
                    Text(
                        text = "AI News + Quant Verdict",
                        style = MaterialTheme.typography.titleSmall,
                        color = ApexTextPrimary
                    )
                    Text(
                        text = "ML ensemble + technicals + world/company news",
                        style = MaterialTheme.typography.bodySmall,
                        fontSize = 11.sp,
                        color = ApexTextMuted
                    )
                }
            }
            StatusPill("GEMINI", ApexBlue, ApexBlueSoft)
        }

        Spacer(Modifier.height(10.dp))

        when (state) {
            StockAiUiState.Idle -> {
                Text(
                    text = "Fuse ${SymbolRegistry.shortSymbol(symbol)}'s 4 ML models and technical setup with live company and global macro RSS headlines.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ApexTextSecondary
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = onRunVerdict,
                    colors = ButtonDefaults.buttonColors(containerColor = ApexBlue),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("run_stock_ai_button")
                ) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Run AI Verdict")
                }
            }

            StockAiUiState.Loading -> {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = ApexBlue
                    )
                    Text(
                        text = "Synthesizing quant signals with live news...",
                        style = MaterialTheme.typography.bodySmall,
                        color = ApexTextSecondary
                    )
                }
            }

            is StockAiUiState.Error -> {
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
                    onClick = onRunVerdict,
                    colors = ButtonDefaults.buttonColors(containerColor = ApexBlue),
                    modifier = Modifier.testTag("retry_stock_ai_button")
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Retry")
                }
            }

            is StockAiUiState.Success -> StockAiVerdictSuccess(state.verdict, onRunVerdict)
        }
    }
}

@Composable
private fun StockAiVerdictSuccess(
    verdict: StockMacroVerdict,
    onRefresh: () -> Unit
) {
    val biasColor = when (verdict.combinedBias) {
        "BULLISH" -> ApexBull
        "BEARISH" -> ApexBear
        "NO_TRADE" -> ApexTextMuted
        else -> ApexAmber
    }
    val sentStr = if (verdict.headlineSentimentScore >= 0) "+${verdict.headlineSentimentScore}" else "${verdict.headlineSentimentScore}"

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        StatusPill(verdict.combinedBias.replace('_', ' '), biasColor, biasColor.copy(alpha = 0.14f))
        StatusPill("NEWS $sentStr", ApexBlue, ApexBlueSoft)
    }

    Spacer(Modifier.height(8.dp))
    Text(
        text = verdict.rationale,
        style = MaterialTheme.typography.bodySmall,
        color = ApexTextPrimary
    )

    if (verdict.worldEventImpact.isNotBlank()) {
        Spacer(Modifier.height(6.dp))
        Text(
            text = "World & Macro Impact: ${verdict.worldEventImpact}",
            style = MaterialTheme.typography.bodySmall,
            fontSize = 11.sp,
            color = ApexTextSecondary
        )
    }

    if (verdict.keyRisk.isNotBlank()) {
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Key Risk: ${verdict.keyRisk}",
            style = MaterialTheme.typography.bodySmall,
            fontSize = 11.sp,
            color = ApexAmber
        )
    }

    Spacer(Modifier.height(6.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "${verdict.sourceHeadlinesCount} headlines · ${MarketTime.formatIstShort(verdict.generatedAtUtc)}",
            fontFamily = JetBrainsMonoFamily,
            fontSize = 10.sp,
            color = ApexTextMuted
        )
        TextButton(
            onClick = onRefresh,
            modifier = Modifier.testTag("refresh_stock_ai_button")
        ) {
            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh AI Verdict", tint = ApexBlue, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Refresh", color = ApexBlue)
        }
    }
}

