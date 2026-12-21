package com.example.quant

import com.example.domain.RiskSizingResult
import kotlin.math.floor

/**
 * Pure risk-based position sizing calculator for NSE paper trading.
 * Computes maximum safe share count given virtual capital, max risk %, entry price, and stop loss.
 */
object RiskCalculator {
    fun calculate(
        capital: Double,
        maxRiskPct: Double,
        entryPrice: Double,
        stopLoss: Double?,
        targetPrice: Double?
    ): RiskSizingResult? {
        if (capital <= 0.0 || maxRiskPct <= 0.0 || entryPrice <= 0.0) return null
        if (stopLoss == null || stopLoss <= 0.0 || stopLoss == entryPrice) return null
        val riskPerShare = kotlin.math.abs(entryPrice - stopLoss)
        if (riskPerShare < 0.01) return null

        val maxLossBudget = capital * (maxRiskPct / 100.0)
        val rawQtyByRisk = floor(maxLossBudget / riskPerShare).toInt()
        val maxAffordableQty = floor(capital / entryPrice).toInt()
        val recommendedQty = minOf(rawQtyByRisk, maxAffordableQty).coerceAtLeast(0)
        val notional = recommendedQty * entryPrice

        val rr = if (targetPrice != null && targetPrice > 0.0 && targetPrice != entryPrice) {
            kotlin.math.abs(targetPrice - entryPrice) / riskPerShare
        } else null

        return RiskSizingResult(
            maxLossBudgetInr = maxLossBudget,
            riskPerShareInr = riskPerShare,
            recommendedQty = recommendedQty,
            notionalValueInr = notional,
            riskRewardRatio = rr
        )
    }
}
