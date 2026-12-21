package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.CsvExporter
import com.example.core.MarketTime
import com.example.core.PriceFormatter
import com.example.core.SymbolRegistry
import com.example.data.local.PredictionEntity
import com.example.ui.DashboardUiState
import com.example.ui.components.CalibrationChart
import com.example.ui.components.ConfusionMatrixGrid
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.MetricCell
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.TerminalCard
import com.example.ui.theme.ApexAmber
import com.example.ui.theme.ApexBear
import com.example.ui.theme.ApexBlue
import com.example.ui.theme.ApexBull
import com.example.ui.theme.ApexSurfaceHigh
import com.example.ui.theme.ApexTextMuted
import com.example.ui.theme.ApexTextPrimary
import com.example.ui.theme.ApexTextSecondary
import com.example.ui.theme.JetBrainsMonoFamily

@Composable
fun AiPerformanceScreen(
    uiState: DashboardUiState,
    predictions: List<PredictionEntity>,
    onShowBanner: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val exportLedgerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val csv = CsvExporter.predictionsToCsv(predictions)
                context.contentResolver.openOutputStream(uri)?.use { it.write(csv.toByteArray(Charsets.UTF_8)) }
            }.onSuccess {
                onShowBanner("Prediction ledger exported to CSV.")
            }.onFailure {
                onShowBanner("CSV export failed: ${it.localizedMessage}")
            }
        }
    }

    val eval = uiState.selectedAnalysis?.evaluation
    val stats = uiState.ledgerStats

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Live Prediction Ledger Overview
        item {
            TerminalCard {
                SectionHeader("Live Prediction Ledger", "Recorded BEFORE horizon elapses · never deletes misses")
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MetricCell("Recorded", stats.totalRecorded.toString())
                    MetricCell("Evaluated", stats.evaluatedCount.toString())
                    MetricCell("Pending", stats.pendingCount.toString(), valueColor = ApexAmber)
                    MetricCell(
                        "Realized Acc.",
                        if (stats.evaluatedCount > 0) PriceFormatter.pct(stats.overallAccuracyPct) else "—",
                        valueColor = ApexBlue
                    )
                }
                if (stats.byHorizon.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "By Horizon: " + stats.byHorizon.entries.joinToString(" · ") { "${it.key}: ${PriceFormatter.pct(it.value)}" },
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 10.sp,
                        color = ApexTextSecondary
                    )
                }
                if (stats.byRegime.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "By Regime: " + stats.byRegime.entries.joinToString(" · ") { "${it.key}: ${PriceFormatter.pct(it.value)}" },
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 10.sp,
                        color = ApexTextMuted
                    )
                }
            }
        }

        if (eval == null) {
            item {
                EmptyStateCard(
                    title = "No model evaluation loaded",
                    description = "Analyze any NSE symbol from Live Markets to inspect chronological out-of-sample metrics."
                )
            }
        } else {
            // Model Comparison Table
            item {
                TerminalCard {
                    SectionHeader(
                        "Out-of-Sample Model Comparison",
                        "${SymbolRegistry.shortSymbol(eval.symbol)} · Train ${eval.trainSamples} / Val ${eval.validationSamples} / Test ${eval.testSamples} (purge ${eval.purgeGapBars} bars)"
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text("Model", style = MaterialTheme.typography.labelSmall, color = ApexTextMuted, modifier = Modifier.weight(1.6f))
                        Text("Acc", style = MaterialTheme.typography.labelSmall, color = ApexTextMuted, textAlign = TextAlign.End, modifier = Modifier.weight(0.8f))
                        Text("F1", style = MaterialTheme.typography.labelSmall, color = ApexTextMuted, textAlign = TextAlign.End, modifier = Modifier.weight(0.75f))
                        Text("Brier", style = MaterialTheme.typography.labelSmall, color = ApexTextMuted, textAlign = TextAlign.End, modifier = Modifier.weight(0.75f))
                        Text("LogL", style = MaterialTheme.typography.labelSmall, color = ApexTextMuted, textAlign = TextAlign.End, modifier = Modifier.weight(0.75f))
                    }
                    Spacer(Modifier.height(4.dp))
                    eval.models.forEachIndexed { i, m ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                m.modelName,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = if (i == 0) FontWeight.Bold else FontWeight.Normal,
                                color = if (i == 0) ApexBlue else ApexTextPrimary,
                                modifier = Modifier.weight(1.6f)
                            )
                            Text(
                                PriceFormatter.num(m.accuracy * 100, 1) + "%",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp,
                                color = ApexTextPrimary,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(0.8f)
                            )
                            Text(
                                PriceFormatter.num(m.f1Macro, 2),
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp,
                                color = ApexTextSecondary,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(0.75f)
                            )
                            Text(
                                PriceFormatter.num(m.brierScore, 2),
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp,
                                color = ApexTextSecondary,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(0.75f)
                            )
                            Text(
                                PriceFormatter.num(m.logLoss, 2),
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp,
                                color = ApexTextSecondary,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(0.75f)
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                    val ens = eval.models.firstOrNull()
                    if (ens != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Ensemble Precision (macro): ${PriceFormatter.num(ens.precisionMacro, 2)} · Recall (macro): ${PriceFormatter.num(ens.recallMacro, 2)}",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 10.sp,
                            color = ApexTextMuted
                        )
                    }
                }
            }

            // Confusion Matrix
            val ensembleMetrics = eval.models.firstOrNull()
            if (ensembleMetrics != null) {
                item {
                    TerminalCard {
                        SectionHeader("5×5 Confusion Matrix (Test Set)", "Chronological out-of-sample predictions")
                        Spacer(Modifier.height(8.dp))
                        ConfusionMatrixGrid(ensembleMetrics.confusionMatrix)
                    }
                }
            }

            // Calibration Reliability
            item {
                TerminalCard {
                    SectionHeader("Probability Calibration", "Temperature-scaled on validation split")
                    Spacer(Modifier.height(8.dp))
                    CalibrationChart(eval.calibrationBuckets)
                }
            }

            // Walk-Forward Validation Folds
            if (eval.walkForwardFolds.isNotEmpty()) {
                item {
                    TerminalCard {
                        SectionHeader("Walk-Forward Validation Folds", "Expanding window with purge gap")
                        Spacer(Modifier.height(8.dp))
                        eval.walkForwardFolds.forEach { f ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "Fold ${f.foldIndex} (Tr ${f.trainSize} → Te ${f.testSize})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ApexTextPrimary
                                )
                                Text(
                                    "Acc ${PriceFormatter.num(f.accuracy * 100, 1)}% · F1 ${PriceFormatter.num(f.macroF1, 2)}",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 11.sp,
                                    color = ApexBlue
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                        }
                    }
                }
            }

            // Feature Importance
            item {
                TerminalCard {
                    SectionHeader("Top Feature Importances", "Causal indicators driving ensemble")
                    Spacer(Modifier.height(8.dp))
                    val maxW = eval.featureImportances.maxOfOrNull { it.weight }?.coerceAtLeast(1e-5) ?: 1.0
                    eval.featureImportances.forEach { fi ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                fi.featureName,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 10.sp,
                                color = ApexTextSecondary,
                                modifier = Modifier.width(108.dp)
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(ApexSurfaceHigh)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth((fi.weight / maxW).toFloat().coerceIn(0.03f, 1f))
                                        .height(8.dp)
                                        .background(ApexBlue, RoundedCornerShape(4.dp))
                                )
                            }
                            Text(
                                PriceFormatter.num(fi.weight * 100, 1) + "%",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 10.sp,
                                color = ApexTextPrimary,
                                textAlign = TextAlign.End,
                                modifier = Modifier.width(42.dp)
                            )
                        }
                        Spacer(Modifier.height(5.dp))
                    }
                }
            }
        }

        // Prediction Ledger Audit Entries
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionHeader("Prediction Ledger Entries", "Immutable out-of-sample tracking", modifier = Modifier.weight(1f))
                if (predictions.isNotEmpty()) {
                    TextButton(
                        onClick = { exportLedgerLauncher.launch("apex_prediction_ledger.csv") },
                        modifier = Modifier.testTag("export_ledger_csv_button")
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = "Export Ledger CSV", tint = ApexBlue, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("CSV", color = ApexBlue)
                    }
                }
            }
        }
        items(predictions.take(25), key = { it.id }) { p ->
            val outcomeCol = when {
                !p.evaluated -> ApexAmber
                p.isCorrect == true -> ApexBull
                else -> ApexBear
            }
            val outcomeLabel = when {
                !p.evaluated -> "PENDING"
                p.isCorrect == true -> "HIT"
                else -> "MISS"
            }
            TerminalCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${SymbolRegistry.shortSymbol(p.symbol)} · ${p.predictedClass}",
                        style = MaterialTheme.typography.titleSmall,
                        color = ApexTextPrimary
                    )
                    StatusPill(outcomeLabel, outcomeCol, outcomeCol.copy(alpha = 0.14f))
                }
                Text(
                    "Ref ${PriceFormatter.inr(p.referencePrice)} → Actual ${p.actualPrice?.let { PriceFormatter.inr(it) } ?: "Waiting"} · ${p.horizonKey} · ${PriceFormatter.pct(p.predictedProbability * 100)}",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.sp,
                    color = ApexTextSecondary
                )
                Text(
                    "${MarketTime.formatIstShort(p.generatedAtUtc)} · ${if (p.isSynthetic) "DEMO·SYNTH" else "LIVE API"}",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 9.sp,
                    color = ApexTextMuted
                )
            }
        }
        item { Spacer(Modifier.height(68.dp)) }
    }
}
