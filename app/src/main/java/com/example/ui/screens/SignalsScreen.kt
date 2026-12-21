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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import com.example.data.local.SignalEntity
import com.example.domain.MarketRegime
import com.example.domain.PredictionClass
import com.example.domain.SignalAction
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.MetricCell
import com.example.ui.components.PredictionBadge
import com.example.ui.components.RegimeBadge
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
import com.example.ui.theme.ApexSurface
import com.example.ui.theme.ApexTextMuted
import com.example.ui.theme.ApexTextPrimary
import com.example.ui.theme.ApexTextSecondary
import com.example.ui.theme.JetBrainsMonoFamily

@Composable
fun SignalsScreen(
    signals: List<SignalEntity>,
    onOpenStock: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedAction by remember { mutableStateOf("ALL") }
    var symbolQuery by remember { mutableStateOf("") }
    var minConfPct by remember { mutableFloatStateOf(0f) }

    val filtered = remember(signals, selectedAction, symbolQuery, minConfPct) {
        signals.filter { s ->
            val matchAction = selectedAction == "ALL" || s.action == selectedAction
            val matchSym = symbolQuery.isBlank() || s.symbol.contains(symbolQuery, ignoreCase = true)
            val matchConf = (s.confidence * 100.0) >= minConfPct
            matchAction && matchSym && matchConf
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            TerminalCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Outlined.FilterList, contentDescription = null, tint = ApexBlue)
                    Text("Signal Filters", style = MaterialTheme.typography.titleSmall, color = ApexTextPrimary)
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = symbolQuery,
                    onValueChange = { symbolQuery = it },
                    placeholder = { Text("Filter by symbol (e.g. RELIANCE, NIFTY)...", color = ApexTextMuted) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = ApexSurface,
                        unfocusedContainerColor = ApexSurface,
                        focusedBorderColor = ApexBlue,
                        unfocusedBorderColor = ApexBorder
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("signals_filter_input")
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("ALL", "BUY", "SELL", "HOLD", "EXIT", "NO_TRADE").forEach { act ->
                        FilterChip(
                            selected = selectedAction == act,
                            onClick = { selectedAction = act },
                            label = { Text(act.replace('_', ' ')) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ApexBlueSoft,
                                selectedLabelColor = ApexBlue
                            )
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "BUY = Up setup · SELL = Down setup · HOLD = Keep · NO TRADE = Wait safely",
                    style = MaterialTheme.typography.labelSmall,
                    color = ApexTextMuted
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Minimum AI Confidence", style = MaterialTheme.typography.bodySmall, color = ApexTextSecondary)
                    Text(
                        "${minConfPct.toInt()}%",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 12.sp,
                        color = ApexBlue
                    )
                }
                Slider(
                    value = minConfPct,
                    onValueChange = { minConfPct = it },
                    valueRange = 0f..75f,
                    colors = SliderDefaults.colors(thumbColor = ApexBlue, activeTrackColor = ApexBlue)
                )
            }
        }

        item {
            SectionHeader(
                title = "AI Signal Feed & History",
                subtitle = "${filtered.size} signals shown (all historical signals preserved)"
            )
        }

        if (filtered.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Outlined.Bolt,
                    title = "No matching signals",
                    description = "Adjust your filter or refresh market data to generate new risk-gated predictions."
                )
            }
        } else {
            items(filtered, key = { it.id }) { sig ->
                SignalDetailCard(sig = sig, onClick = { onOpenStock(sig.symbol) })
            }
        }
        item { Spacer(Modifier.height(10.dp)) }
    }
}

@Composable
private fun SignalDetailCard(sig: SignalEntity, onClick: () -> Unit) {
    val action = SignalAction.entries.firstOrNull { it.name == sig.action } ?: SignalAction.NO_TRADE
    val pred = PredictionClass.entries.firstOrNull { it.name == sig.predictedClass } ?: PredictionClass.NEUTRAL
    val regime = MarketRegime.entries.firstOrNull { it.name == sig.regimeKey } ?: MarketRegime.UNCERTAIN

    TerminalCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("signal_card_${sig.symbol}"),
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                SignalBadge(action)
                Text(
                    SymbolRegistry.shortSymbol(sig.symbol),
                    style = MaterialTheme.typography.titleMedium,
                    color = ApexTextPrimary
                )
                PredictionBadge(pred)
            }
            StatusPill(
                text = if (sig.isSynthetic) "DEMO" else sig.validityStatus,
                textColor = if (sig.isSynthetic || sig.isStale) ApexAmber else ApexTextSecondary,
                bgColor = if (sig.isSynthetic || sig.isStale) ApexAmber.copy(alpha = 0.14f) else ApexSurface
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            RegimeBadge(regime)
            Text(
                text = "H: ${sig.horizonKey} · ${MarketTime.formatIstShort(sig.generatedAtUtc)}",
                fontFamily = JetBrainsMonoFamily,
                fontSize = 10.sp,
                color = ApexTextMuted
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            MetricCell("Ref Price", PriceFormatter.inr(sig.referencePrice))
            MetricCell("Stop Loss", PriceFormatter.inr(sig.stopLoss), valueColor = ApexBear)
            MetricCell("Target 1", PriceFormatter.inr(sig.target1), valueColor = ApexBull)
            MetricCell("Target 2", PriceFormatter.inr(sig.target2), valueColor = ApexBull)
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Entry: ${PriceFormatter.inr(sig.entryLow)} – ${PriceFormatter.inr(sig.entryHigh)}",
                fontFamily = JetBrainsMonoFamily,
                fontSize = 10.sp,
                color = ApexTextSecondary
            )
            Text(
                text = "Confidence ${PriceFormatter.pct(sig.confidence * 100)} · Agree ${PriceFormatter.pct(sig.modelAgreement * 100)} · R:R ${PriceFormatter.num(sig.riskRewardRatio)}",
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 10.sp,
                color = ApexBlue
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = sig.technicalSummary,
            style = MaterialTheme.typography.labelSmall,
            color = ApexTextSecondary
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = sig.explanation,
            style = MaterialTheme.typography.bodySmall,
            color = ApexTextPrimary
        )
    }
}
