package com.example.core

import com.example.data.local.MacroBriefingEntity
import com.example.data.local.PaperTradeEntity
import com.example.data.local.PredictionEntity

/**
 * Pure RFC 4180 CSV builders for exporting trades, AI prediction ledger, and macro briefing history.
 */
object CsvExporter {
    private fun escape(value: String?): String {
        val raw = value.orEmpty()
        return if (raw.contains(',') || raw.contains('"') || raw.contains('\n') || raw.contains('\r')) {
            "\"" + raw.replace("\"", "\"\"") + "\""
        } else raw
    }

    fun paperTradesToCsv(trades: List<PaperTradeEntity>): String = buildString {
        appendLine("id,symbol,side,quantity,entry_price,exit_price,fees,net_pnl,return_pct,exit_reason,opened_ist,closed_ist")
        for (t in trades) {
            appendLine(
                listOf(
                    t.id,
                    t.symbol,
                    t.side,
                    t.quantity.toString(),
                    String.format("%.2f", t.entryPrice),
                    String.format("%.2f", t.exitPrice),
                    String.format("%.2f", t.fees),
                    String.format("%.2f", t.netPnl),
                    String.format("%.2f", t.returnPct),
                    t.exitReason,
                    MarketTime.formatIstFull(t.openedAtUtc),
                    MarketTime.formatIstFull(t.closedAtUtc)
                ).joinToString(",") { escape(it) }
            )
        }
    }

    fun predictionsToCsv(predictions: List<PredictionEntity>): String = buildString {
        appendLine("id,symbol,interval,horizon,predicted_class,probability,expected_return_pct,agreement,regime,reference_price,evaluated,actual_price,actual_class,is_correct,is_synthetic,generated_ist")
        for (p in predictions) {
            appendLine(
                listOf(
                    p.id,
                    p.symbol,
                    p.intervalKey,
                    p.horizonKey,
                    p.predictedClass,
                    String.format("%.4f", p.predictedProbability),
                    String.format("%.3f", p.expectedReturnPct),
                    String.format("%.3f", p.modelAgreement),
                    p.regimeKey,
                    String.format("%.2f", p.referencePrice),
                    p.evaluated.toString(),
                    p.actualPrice?.let { String.format("%.2f", it) }.orEmpty(),
                    p.actualClass.orEmpty(),
                    p.isCorrect?.toString().orEmpty(),
                    p.isSynthetic.toString(),
                    MarketTime.formatIstFull(p.generatedAtUtc)
                ).joinToString(",") { escape(it) }
            )
        }
    }

    fun macroBriefingsToCsv(briefings: List<MacroBriefingEntity>): String = buildString {
        appendLine("id,generated_ist,global_bias,macro_score,nifty_tilt,headlines_count,summary,guidance")
        for (b in briefings) {
            appendLine(
                listOf(
                    b.id.toString(),
                    MarketTime.formatIstFull(b.generatedAtUtc),
                    b.globalBias,
                    b.macroImpactScore.toString(),
                    b.niftyShortTermTilt,
                    b.sourceHeadlinesCount.toString(),
                    b.executiveSummary,
                    b.combinedSignalGuidance
                ).joinToString(",") { escape(it) }
            )
        }
    }
}
