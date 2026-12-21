package com.example.quant

import com.example.core.MarketTime
import com.example.core.PriceFormatter
import com.example.domain.EnsemblePrediction
import com.example.domain.IndicatorSnapshot
import com.example.domain.MarketRegime
import com.example.domain.PredictionClass
import com.example.domain.SignalAction
import com.example.domain.TradingSignal
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max

/**
 * Signal generation & risk-gating service.
 * Never generates a trade solely from a raw directional model prediction.
 * Evaluates regime, agreement, volatility, R:R after costs, staleness, and market hours.
 */
object SignalEngine {

    private const val ESTIMATED_ROUND_TRIP_COST_PCT = 0.0032 // ~0.32% brokerage + STT + GST + slippage

    fun generateSignal(
        prediction: EnsemblePrediction,
        indicators: IndicatorSnapshot,
        confidenceThreshold: Double,
        minRiskReward: Double,
        hasOpenPosition: Boolean,
        isMarketOpen: Boolean = MarketTime.isMarketOpen()
    ): TradingSignal {
        val price = prediction.referencePrice
        val atr = max(price * 0.004, indicators.atr14)

        // Regime-adjusted volatility multipliers
        val (slMult, tp1Mult, tp2Mult) = when (indicators.regime) {
            MarketRegime.HIGH_VOLATILITY -> Triple(2.0, 2.8, 4.2)
            MarketRegime.STRONG_UPTREND, MarketRegime.STRONG_DOWNTREND -> Triple(1.5, 2.6, 4.0)
            MarketRegime.SIDEWAYS -> Triple(1.4, 2.0, 3.0)
            MarketRegime.LOW_VOLATILITY -> Triple(1.3, 2.2, 3.4)
            MarketRegime.UNCERTAIN -> Triple(1.6, 2.4, 3.6)
        }

        val effectiveThreshold = when (indicators.regime) {
            MarketRegime.UNCERTAIN -> (confidenceThreshold + 0.08).coerceAtMost(0.75)
            MarketRegime.HIGH_VOLATILITY -> (confidenceThreshold + 0.06).coerceAtMost(0.75)
            MarketRegime.SIDEWAYS -> (confidenceThreshold + 0.04).coerceAtMost(0.75)
            else -> confidenceThreshold
        }

        val bullishAlign = (price >= indicators.ema21) && (indicators.macdHist >= 0 || indicators.rsi14 in 40.0..72.0)
        val bearishAlign = (price <= indicators.ema21) && (indicators.macdHist <= 0 || indicators.rsi14 in 28.0..60.0)
        val isBullishPred = prediction.predictedClass.isBullish
        val isBearishPred = prediction.predictedClass.isBearish

        val isLongBias = isBullishPred || (!isBearishPred && indicators.ema9 >= indicators.ema21)
        val entryLow = if (isLongBias) price - atr * 0.15 else price - atr * 0.10
        val entryHigh = if (isLongBias) price + atr * 0.12 else price + atr * 0.15

        val stopLoss = if (isLongBias) max(0.5, price - atr * slMult) else price + atr * slMult
        val target1 = if (isLongBias) price + atr * tp1Mult else max(0.5, price - atr * tp1Mult)
        val target2 = if (isLongBias) price + atr * tp2Mult else max(0.5, price - atr * tp2Mult)

        val risk = max(1e-4, abs(price - stopLoss))
        val costAmount = price * ESTIMATED_ROUND_TRIP_COST_PCT
        val rewardNet = max(0.0, abs(target1 - price) - costAmount)
        val rrNet = rewardNet / risk

        val reasons = mutableListOf<String>()
        val blockers = mutableListOf<String>()

        if (prediction.isStale) blockers.add("stale price feed")
        if (prediction.calibratedConfidence < effectiveThreshold) {
            blockers.add(
                "calibrated prob ${PriceFormatter.pct(prediction.calibratedConfidence * 100)} < " +
                    "${PriceFormatter.pct(effectiveThreshold * 100)} threshold (${indicators.regime.shortLabel})"
            )
        }
        if (prediction.modelAgreement < 0.5) {
            blockers.add("low model agreement (${PriceFormatter.pct(prediction.modelAgreement * 100)})")
        }
        if (rrNet < minRiskReward) {
            blockers.add("net R:R ${PriceFormatter.num(rrNet)} below ${PriceFormatter.num(minRiskReward)}")
        }
        if (indicators.relativeVolume < 0.45 && !prediction.isSynthetic) {
            blockers.add("thin relative volume (${PriceFormatter.num(indicators.relativeVolume)}x)")
        }

        val action: SignalAction = when {
            prediction.isStale -> SignalAction.NO_TRADE
            hasOpenPosition && isBearishPred && prediction.calibratedConfidence >= effectiveThreshold * 0.9 -> {
                reasons.add("Open long position faces bearish shift with ${PriceFormatter.pct(prediction.modelAgreement * 100)} model consensus.")
                SignalAction.EXIT
            }
            hasOpenPosition && !isBearishPred -> {
                reasons.add("Existing position supported; trend & risk levels monitored.")
                SignalAction.HOLD
            }
            isBullishPred && blockers.isEmpty() && bullishAlign -> {
                reasons.add("Ensemble predicts ${prediction.predictedClass.label} (${PriceFormatter.pct(prediction.calibratedConfidence * 100)} cal. prob).")
                reasons.add("Technicals confirm: price vs EMA21, RSI ${PriceFormatter.num(indicators.rsi14, 1)}, MACD hist ${PriceFormatter.num(indicators.macdHist, 2)}.")
                SignalAction.BUY
            }
            isBearishPred && blockers.isEmpty() && bearishAlign -> {
                reasons.add("Ensemble predicts ${prediction.predictedClass.label} (${PriceFormatter.pct(prediction.calibratedConfidence * 100)} cal. prob).")
                reasons.add("Technicals confirm downward bias: RSI ${PriceFormatter.num(indicators.rsi14, 1)}, MACD hist ${PriceFormatter.num(indicators.macdHist, 2)}.")
                SignalAction.SELL
            }
            prediction.predictedClass == PredictionClass.NEUTRAL -> {
                blockers.add("model forecasts Neutral consolidation")
                SignalAction.NO_TRADE
            }
            else -> {
                if (isBullishPred && !bullishAlign) blockers.add("indicators not aligned with bullish forecast")
                if (isBearishPred && !bearishAlign) blockers.add("indicators not aligned with bearish forecast")
                SignalAction.NO_TRADE
            }
        }

        val techSummary = buildString {
            append("RSI ${PriceFormatter.num(indicators.rsi14, 1)} · ")
            append(if (price >= indicators.vwap) "Above VWAP" else "Below VWAP")
            append(" · ${indicators.breakoutSignal}")
            if (indicators.candlePatterns.isNotEmpty() && indicators.candlePatterns.first() != "Standard Bar") {
                append(" · ${indicators.candlePatterns.first()}")
            }
        }

        val explanation = buildString {
            if (reasons.isNotEmpty()) append(reasons.joinToString(" "))
            if (blockers.isNotEmpty()) {
                if (isNotEmpty()) append(" ")
                append("Blocked / gated: ${blockers.joinToString("; ")}.")
            }
            append(" Regime: ${indicators.regime.label} — ${indicators.regime.guidance}")
            if (!isMarketOpen && !prediction.isSynthetic) {
                append(" Note: NSE regular session is currently closed (latest available bar).")
            }
            if (prediction.isSynthetic) {
                append(" [DEMO · SYNTHETIC DATA]")
            }
        }

        val status = when {
            prediction.isStale -> "STALE"
            action == SignalAction.NO_TRADE -> "GATED"
            !isMarketOpen && !prediction.isSynthetic -> "AFTER-HOURS"
            else -> "ACTIVE"
        }

        val nowUtc = prediction.timestampUtc
        return TradingSignal(
            id = "${prediction.symbol}_${nowUtc}_${UUID.randomUUID().toString().take(6)}",
            symbol = prediction.symbol,
            action = action,
            referencePrice = price,
            predictedClass = prediction.predictedClass,
            horizon = prediction.horizon,
            entryLow = entryLow,
            entryHigh = entryHigh,
            stopLoss = stopLoss,
            target1 = target1,
            target2 = target2,
            riskRewardRatio = rrNet,
            confidence = prediction.calibratedConfidence,
            modelAgreement = prediction.modelAgreement,
            probabilities = prediction.probabilities,
            technicalSummary = techSummary,
            explanation = explanation.trim(),
            regime = indicators.regime,
            generatedAtUtc = nowUtc,
            expiresAtUtc = nowUtc + prediction.horizon.durationMillis,
            validityStatus = status,
            isStale = prediction.isStale,
            isSynthetic = prediction.isSynthetic
        )
    }

    /** Suppresses repeated duplicate signals under unchanged market conditions. */
    fun isDuplicate(latestExistingAction: String?, latestExistingTimeUtc: Long?, candidate: TradingSignal): Boolean {
        if (latestExistingAction == null || latestExistingTimeUtc == null) return false
        val sameAction = latestExistingAction == candidate.action.name
        val withinCooldown = abs(candidate.generatedAtUtc - latestExistingTimeUtc) < (candidate.horizon.durationMillis / 2).coerceAtLeast(5 * 60_000L)
        return sameAction && withinCooldown
    }
}
