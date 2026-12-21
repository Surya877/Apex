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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.MarketTime
import com.example.core.PriceFormatter
import com.example.core.SymbolRegistry
import com.example.data.local.BacktestRunEntity
import com.example.domain.BacktestStrategy
import com.example.domain.CandleInterval
import com.example.ui.DashboardUiState
import com.example.ui.components.EquityCurveChart
import com.example.ui.components.MetricCell
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.TerminalCard
import com.example.ui.theme.ApexAmber
import com.example.ui.theme.ApexBear
import com.example.ui.theme.ApexBlue
import com.example.ui.theme.ApexBlueSoft
import com.example.ui.theme.ApexBull
import com.example.ui.theme.ApexTextMuted
import com.example.ui.theme.ApexTextPrimary
import com.example.ui.theme.ApexTextSecondary
import com.example.ui.theme.JetBrainsMonoFamily

@Composable
fun BacktestScreen(
    uiState: DashboardUiState,
    history: List<BacktestRunEntity>,
    onRunBacktest: (
        symbol: String,
        strategy: BacktestStrategy,
        interval: CandleInterval,
        capital: Double,
        posSizePct: Double,
        slAtr: Double,
        tpAtr: Double
    ) -> Unit,
    modifier: Modifier = Modifier
) {
    val symbols = remember { SymbolRegistry.all.map { it.symbol } }
    var symbol by remember { mutableStateOf("RELIANCE") }
    var strategy by remember { mutableStateOf(BacktestStrategy.AI_ENSEMBLE) }
    var interval by remember { mutableStateOf(CandleInterval.M15) }
    var posSizePct by remember { mutableFloatStateOf(30f) }
    var slAtr by remember { mutableFloatStateOf(1.8f) }
    var tpAtr by remember { mutableFloatStateOf(3.0f) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            TerminalCard {
                SectionHeader("Causal Backtesting Engine", "Tests how a strategy performed on past candles (Indian fees included)")
                Spacer(Modifier.height(10.dp))

                Text("Instrument", style = MaterialTheme.typography.labelLarge, color = ApexTextSecondary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    symbols.take(10).forEach { s ->
                        FilterChip(
                            selected = symbol == s,
                            onClick = { symbol = s },
                            label = { Text(SymbolRegistry.shortSymbol(s), fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ApexBlueSoft,
                                selectedLabelColor = ApexBlue
                            )
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))

                Text("Strategy", style = MaterialTheme.typography.labelLarge, color = ApexTextSecondary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BacktestStrategy.entries.forEach { st ->
                        FilterChip(
                            selected = strategy == st,
                            onClick = { strategy = st },
                            label = { Text(st.label, fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ApexBlueSoft,
                                selectedLabelColor = ApexBlue
                            )
                        )
                    }
                }
                Text(strategy.description, style = MaterialTheme.typography.bodySmall, color = ApexTextMuted)

                Spacer(Modifier.height(6.dp))
                Text("Interval", style = MaterialTheme.typography.labelLarge, color = ApexTextSecondary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CandleInterval.entries.forEach { iv ->
                        FilterChip(
                            selected = interval == iv,
                            onClick = { interval = iv },
                            label = { Text(iv.label, fontFamily = JetBrainsMonoFamily, fontSize = 11.sp) }
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
                SliderRow("Position Size", "${posSizePct.toInt()}%", posSizePct, 10f..90f) { posSizePct = it }
                SliderRow("Stop Loss (ATR×)", PriceFormatter.num(slAtr.toDouble(), 1), slAtr, 0.8f..4.0f) { slAtr = it }
                SliderRow("Take Profit (ATR×)", PriceFormatter.num(tpAtr.toDouble(), 1), tpAtr, 1.2f..6.0f) { tpAtr = it }

                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        onRunBacktest(
                            symbol,
                            strategy,
                            interval,
                            10_00_000.0,
                            posSizePct / 100.0,
                            slAtr.toDouble(),
                            tpAtr.toDouble()
                        )
                    },
                    enabled = !uiState.isBacktesting,
                    colors = ButtonDefaults.buttonColors(containerColor = ApexBlue),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("run_backtest_button")
                ) {
                    if (uiState.isBacktesting) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = ApexTextPrimary)
                        Spacer(Modifier.width(8.dp))
                        Text("Running Walk-Forward Backtest...")
                    } else {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Run Backtest (₹10L Capital)")
                    }
                }
            }
        }

        if (uiState.backtestError != null) {
            item {
                TerminalCard(borderColor = ApexBear.copy(alpha = 0.5f)) {
                    Text(uiState.backtestError, color = ApexBear, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        val result = uiState.latestBacktest
        if (result != null) {
            item {
                TerminalCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${SymbolRegistry.shortSymbol(result.config.symbol)} · ${result.config.strategy.label}", style = MaterialTheme.typography.titleMedium, color = ApexTextPrimary)
                        if (result.isSynthetic) {
                            StatusPill("DEMO·SYNTH", ApexAmber, ApexAmber.copy(alpha = 0.14f))
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        MetricCell(
                            "Total Return",
                            PriceFormatter.signedPct(result.totalReturnPct),
                            valueColor = if (result.totalReturnPct >= 0) ApexBull else ApexBear
                        )
                        MetricCell(
                            "Buy & Hold",
                            PriceFormatter.signedPct(result.benchmarkReturnPct),
                            valueColor = if (result.benchmarkReturnPct >= 0) ApexBull else ApexBear
                        )
                        MetricCell("Max Drop", "-${PriceFormatter.pct(result.maxDrawdownPct)}", valueColor = ApexBear)
                        MetricCell("Win Rate", PriceFormatter.pct(result.winRatePct))
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        MetricCell("Risk Adj.", PriceFormatter.num(result.sharpeRatio))
                        MetricCell("Sortino", PriceFormatter.num(result.sortinoRatio))
                        MetricCell("Profit Factor", PriceFormatter.num(result.profitFactor))
                        MetricCell("Trades", result.tradeCount.toString())
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        MetricCell("Avg Win", PriceFormatter.compactInr(result.avgWinInr), valueColor = ApexBull)
                        MetricCell("Avg Loss", PriceFormatter.compactInr(result.avgLossInr), valueColor = ApexBear)
                        MetricCell("Avg Hold", "${PriceFormatter.num(result.avgHoldingBars, 1)} bars")
                        MetricCell("Annualized", PriceFormatter.signedPct(result.annualizedReturnPct))
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Max Drop = worst peak-to-low dip. Profit Factor > 1.0 = wins outweighed losses.",
                        style = MaterialTheme.typography.labelSmall,
                        color = ApexTextMuted
                    )
                    Spacer(Modifier.height(10.dp))
                    EquityCurveChart(points = result.equityCurve, showBenchmark = true)
                }
            }

            if (result.trades.isNotEmpty()) {
                item { SectionHeader("Simulated Trade Log", "${result.trades.size} trades") }
                items(result.trades.take(15)) { t ->
                    TerminalCard {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                "${t.exitReason} · ${t.quantity} qty (${t.holdingBars} bars)",
                                style = MaterialTheme.typography.titleSmall,
                                color = ApexTextPrimary
                            )
                            Text(
                                PriceFormatter.inr(t.netPnl),
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.SemiBold,
                                color = if (t.netPnl >= 0) ApexBull else ApexBear
                            )
                        }
                        Text(
                            "${MarketTime.formatIstShort(t.entryTimeUtc)}: ${PriceFormatter.inr(t.entryPrice)} → ${PriceFormatter.inr(t.exitPrice)} (${PriceFormatter.signedPct(t.returnPct)})",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 10.sp,
                            color = ApexTextSecondary
                        )
                    }
                }
            }
        }

        if (history.isNotEmpty()) {
            item { SectionHeader("Saved Backtest Runs", "Persisted in local database") }
            items(history.take(10), key = { it.id }) { run ->
                TerminalCard {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            "${SymbolRegistry.shortSymbol(run.symbol)} · ${run.strategyKey}",
                            style = MaterialTheme.typography.titleSmall,
                            color = ApexTextPrimary
                        )
                        Text(
                            PriceFormatter.signedPct(run.totalReturnPct),
                            fontFamily = JetBrainsMonoFamily,
                            color = if (run.totalReturnPct >= 0) ApexBull else ApexBear
                        )
                    }
                    Text(
                        "DD -${PriceFormatter.pct(run.maxDrawdownPct)} · Sharpe ${PriceFormatter.num(run.sharpeRatio)} · ${run.tradeCount} trades · ${MarketTime.formatIstShort(run.executedAtUtc)}",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 10.sp,
                        color = ApexTextMuted
                    )
                }
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = ApexTextSecondary)
            Text(valueText, fontFamily = JetBrainsMonoFamily, fontSize = 12.sp, color = ApexBlue)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(thumbColor = ApexBlue, activeTrackColor = ApexBlue)
        )
    }
}
