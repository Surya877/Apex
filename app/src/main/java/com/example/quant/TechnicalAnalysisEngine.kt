package com.example.quant

import com.example.domain.Candle
import com.example.domain.IndicatorSeries
import com.example.domain.IndicatorSnapshot
import com.example.domain.MarketRegime
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Strictly causal technical analysis and feature extraction engine.
 * Every value at index t depends ONLY on candles[0..t] — zero future look-ahead.
 */
object TechnicalAnalysisEngine {

    val FEATURE_NAMES: List<String> = listOf(
        "ret_1",
        "ret_3",
        "ret_5",
        "ret_10",
        "ema9_vs_21",
        "ema21_vs_50",
        "price_vs_sma20",
        "price_vs_vwap",
        "rsi14_norm",
        "macd_hist_norm",
        "stoch_rsi_k",
        "bb_percent_b",
        "bb_bandwidth",
        "atr_pct",
        "hist_vol20",
        "rel_volume",
        "obv_slope",
        "trend_strength"
    )

    fun computeSeries(candles: List<Candle>): IndicatorSeries {
        require(candles.isNotEmpty()) { "Candle series must not be empty" }
        val n = candles.size
        val closes = DoubleArray(n) { candles[it].close }
        val highs = DoubleArray(n) { candles[it].high }
        val lows = DoubleArray(n) { candles[it].low }
        val volumes = DoubleArray(n) { candles[it].volume.toDouble() }

        val sma20 = sma(closes, 20)
        val sma50 = sma(closes, 50)
        val sma100 = sma(closes, 100)
        val sma200 = sma(closes, 200)
        val ema9 = ema(closes, 9)
        val ema21 = ema(closes, 21)
        val ema50 = ema(closes, 50)
        val ema12 = ema(closes, 12)
        val ema26 = ema(closes, 26)

        val macdLine = DoubleArray(n) { ema12[it] - ema26[it] }
        val macdSignal = ema(macdLine, 9)
        val macdHist = DoubleArray(n) { macdLine[it] - macdSignal[it] }

        val rsi14 = rsi(closes, 14)
        val (stochK, stochD) = stochRsi(rsi14, 14, 3, 3)
        val roc10 = roc(closes, 10)
        val (bbUpper, bbMid, bbLower, bbPctB, bbWidth) = bollingerBands(closes, 20, 2.0)
        val atr14 = atr(highs, lows, closes, 14)
        val hv20 = historicalVolatility(closes, 20)
        val vwap = rollingVwap(highs, lows, closes, volumes, 26)
        val obv = computeObv(closes, volumes)
        val volMa20 = sma(volumes, 20)
        val trendStr = trendStrength(highs, lows, closes, 14)

        val last = n - 1
        val relVol = if (volMa20[last] > 0) volumes[last] / volMa20[last] else 1.0
        val (support, resistance) = supportResistance(highs, lows, last, 24)
        val breakout = detectBreakout(closes, highs, lows, last, 20, relVol)
        val patterns = detectCandlePatterns(candles, last)
        val regime = detectRegime(
            close = closes[last],
            ema9 = ema9[last],
            ema21 = ema21[last],
            ema50 = ema50[last],
            sma20 = sma20[last],
            hvSeries = hv20,
            trendStrengthVal = trendStr[last],
            index = last
        )

        val latest = IndicatorSnapshot(
            timestampUtc = candles[last].timestampUtc,
            sma20 = sma20[last],
            sma50 = sma50[last],
            sma100 = sma100[last],
            sma200 = sma200[last],
            ema9 = ema9[last],
            ema21 = ema21[last],
            ema50 = ema50[last],
            rsi14 = rsi14[last],
            macdLine = macdLine[last],
            macdSignal = macdSignal[last],
            macdHist = macdHist[last],
            stochRsiK = stochK[last],
            stochRsiD = stochD[last],
            roc10 = roc10[last],
            bbUpper = bbUpper[last],
            bbMiddle = bbMid[last],
            bbLower = bbLower[last],
            bbPercentB = bbPctB[last],
            bbBandwidth = bbWidth[last],
            atr14 = atr14[last],
            historicalVol20 = hv20[last],
            vwap = vwap[last],
            obv = obv[last],
            volumeMa20 = volMa20[last],
            relativeVolume = relVol,
            supportLevel = support,
            resistanceLevel = resistance,
            trendStrength = trendStr[last],
            breakoutSignal = breakout,
            candlePatterns = patterns,
            regime = regime
        )

        return IndicatorSeries(
            timestamps = candles.map { it.timestampUtc },
            ema9 = ema9.toList(),
            ema21 = ema21.toList(),
            sma50 = sma50.toList(),
            bbUpper = bbUpper.toList(),
            bbLower = bbLower.toList(),
            vwap = vwap.toList(),
            latest = latest
        )
    }

    /**
     * Extracts causal feature matrix of shape [n][FEATURE_NAMES.size]
     * plus detected MarketRegime at each bar.
     */
    fun extractFeatureMatrix(candles: List<Candle>): Pair<Array<DoubleArray>, List<MarketRegime>> {
        val n = candles.size
        val closes = DoubleArray(n) { candles[it].close }
        val highs = DoubleArray(n) { candles[it].high }
        val lows = DoubleArray(n) { candles[it].low }
        val volumes = DoubleArray(n) { candles[it].volume.toDouble() }

        val sma20 = sma(closes, 20)
        val ema9 = ema(closes, 9)
        val ema21 = ema(closes, 21)
        val ema50 = ema(closes, 50)
        val ema12 = ema(closes, 12)
        val ema26 = ema(closes, 26)
        val macdLine = DoubleArray(n) { ema12[it] - ema26[it] }
        val macdSignal = ema(macdLine, 9)
        val macdHist = DoubleArray(n) { macdLine[it] - macdSignal[it] }
        val rsi14 = rsi(closes, 14)
        val (stochK, _) = stochRsi(rsi14, 14, 3, 3)
        val (_, _, _, bbPctB, bbWidth) = bollingerBands(closes, 20, 2.0)
        val atr14 = atr(highs, lows, closes, 14)
        val hv20 = historicalVolatility(closes, 20)
        val vwap = rollingVwap(highs, lows, closes, volumes, 26)
        val obv = computeObv(closes, volumes)
        val volMa20 = sma(volumes, 20)
        val trendStr = trendStrength(highs, lows, closes, 14)

        val matrix = Array(n) { DoubleArray(FEATURE_NAMES.size) }
        val regimes = ArrayList<MarketRegime>(n)

        for (i in 0 until n) {
            val c = max(1e-6, closes[i])
            val r1 = if (i >= 1) (c - closes[i - 1]) / max(1e-6, closes[i - 1]) else 0.0
            val r3 = if (i >= 3) (c - closes[i - 3]) / max(1e-6, closes[i - 3]) else 0.0
            val r5 = if (i >= 5) (c - closes[i - 5]) / max(1e-6, closes[i - 5]) else 0.0
            val r10 = if (i >= 10) (c - closes[i - 10]) / max(1e-6, closes[i - 10]) else 0.0
            val relVol = if (volMa20[i] > 0) (volumes[i] / volMa20[i]).coerceIn(0.0, 5.0) else 1.0
            val obvPrev = if (i >= 5) obv[i - 5] else obv[0]
            val avgV = max(1.0, volMa20[i] * 5.0)
            val obvSlope = ((obv[i] - obvPrev) / avgV).coerceIn(-3.0, 3.0)

            matrix[i][0] = r1.coerceIn(-0.15, 0.15) * 20.0
            matrix[i][1] = r3.coerceIn(-0.20, 0.20) * 15.0
            matrix[i][2] = r5.coerceIn(-0.25, 0.25) * 10.0
            matrix[i][3] = r10.coerceIn(-0.35, 0.35) * 6.0
            matrix[i][4] = ((ema9[i] - ema21[i]) / c).coerceIn(-0.1, 0.1) * 40.0
            matrix[i][5] = ((ema21[i] - ema50[i]) / c).coerceIn(-0.15, 0.15) * 30.0
            matrix[i][6] = ((c - sma20[i]) / c).coerceIn(-0.15, 0.15) * 25.0
            matrix[i][7] = ((c - max(1e-6, vwap[i])) / c).coerceIn(-0.15, 0.15) * 25.0
            matrix[i][8] = (rsi14[i] - 50.0) / 25.0
            matrix[i][9] = (macdHist[i] / max(1e-6, atr14[i])).coerceIn(-3.0, 3.0)
            matrix[i][10] = (stochK[i] - 50.0) / 25.0
            matrix[i][11] = (bbPctB[i] - 0.5) * 2.0
            matrix[i][12] = bbWidth[i].coerceIn(0.0, 0.5) * 10.0
            matrix[i][13] = (atr14[i] / c).coerceIn(0.0, 0.1) * 50.0
            matrix[i][14] = hv20[i].coerceIn(0.0, 1.5)
            matrix[i][15] = (relVol - 1.0).coerceIn(-1.0, 4.0)
            matrix[i][16] = obvSlope
            matrix[i][17] = (trendStr[i] / 50.0).coerceIn(0.0, 2.0)

            regimes.add(
                detectRegime(
                    close = closes[i],
                    ema9 = ema9[i],
                    ema21 = ema21[i],
                    ema50 = ema50[i],
                    sma20 = sma20[i],
                    hvSeries = hv20,
                    trendStrengthVal = trendStr[i],
                    index = i
                )
            )
        }
        return matrix to regimes
    }

    fun detectRegime(
        close: Double,
        ema9: Double,
        ema21: Double,
        ema50: Double,
        sma20: Double,
        hvSeries: DoubleArray,
        trendStrengthVal: Double,
        index: Int
    ): MarketRegime {
        val currentHv = hvSeries[index]
        val windowStart = max(0, index - 60)
        var sum = 0.0
        var count = 0
        for (j in windowStart..index) {
            sum += hvSeries[j]
            count++
        }
        val avgHv = if (count > 0) sum / count else currentHv
        val volRatio = if (avgHv > 1e-6) currentHv / avgHv else 1.0

        val bullStack = close > ema9 && ema9 > ema21 && ema21 > ema50
        val bearStack = close < ema9 && ema9 < ema21 && ema21 < ema50
        val spreadPct = abs(ema9 - ema50) / max(1e-6, close)

        return when {
            volRatio > 1.55 && currentHv > 0.25 -> MarketRegime.HIGH_VOLATILITY
            bullStack && trendStrengthVal > 26.0 -> MarketRegime.STRONG_UPTREND
            bearStack && trendStrengthVal > 26.0 -> MarketRegime.STRONG_DOWNTREND
            volRatio < 0.65 && spreadPct < 0.008 -> MarketRegime.LOW_VOLATILITY
            trendStrengthVal < 18.0 && abs(close - sma20) / max(1e-6, close) < 0.015 -> MarketRegime.SIDEWAYS
            else -> MarketRegime.UNCERTAIN
        }
    }

    private fun sma(data: DoubleArray, period: Int): DoubleArray {
        val out = DoubleArray(data.size)
        var sum = 0.0
        for (i in data.indices) {
            sum += data[i]
            if (i >= period) sum -= data[i - period]
            val denom = min(i + 1, period)
            out[i] = sum / denom
        }
        return out
    }

    private fun ema(data: DoubleArray, period: Int): DoubleArray {
        val out = DoubleArray(data.size)
        if (data.isEmpty()) return out
        val k = 2.0 / (period + 1.0)
        out[0] = data[0]
        for (i in 1 until data.size) {
            out[i] = data[i] * k + out[i - 1] * (1.0 - k)
        }
        return out
    }

    private fun rsi(closes: DoubleArray, period: Int): DoubleArray {
        val out = DoubleArray(closes.size) { 50.0 }
        if (closes.size <= 1) return out
        var avgGain = 0.0
        var avgLoss = 0.0
        for (i in 1 until closes.size) {
            val delta = closes[i] - closes[i - 1]
            val gain = max(0.0, delta)
            val loss = max(0.0, -delta)
            if (i <= period) {
                avgGain += gain / period
                avgLoss += loss / period
            } else {
                avgGain = (avgGain * (period - 1) + gain) / period
                avgLoss = (avgLoss * (period - 1) + loss) / period
            }
            val rs = if (avgLoss < 1e-10) 100.0 else avgGain / avgLoss
            out[i] = if (avgLoss < 1e-10) 100.0 else (100.0 - 100.0 / (1.0 + rs))
        }
        return out
    }

    private fun stochRsi(
        rsiValues: DoubleArray,
        rsiPeriod: Int,
        kSmooth: Int,
        dSmooth: Int
    ): Pair<DoubleArray, DoubleArray> {
        val n = rsiValues.size
        val raw = DoubleArray(n) { 50.0 }
        for (i in 0 until n) {
            val start = max(0, i - rsiPeriod + 1)
            var lo = Double.MAX_VALUE
            var hi = -Double.MAX_VALUE
            for (j in start..i) {
                lo = min(lo, rsiValues[j])
                hi = max(hi, rsiValues[j])
            }
            val range = hi - lo
            raw[i] = if (range > 1e-6) ((rsiValues[i] - lo) / range) * 100.0 else 50.0
        }
        val k = sma(raw, kSmooth)
        val d = sma(k, dSmooth)
        return k to d
    }

    private fun roc(closes: DoubleArray, period: Int): DoubleArray {
        val out = DoubleArray(closes.size)
        for (i in closes.indices) {
            if (i >= period && closes[i - period] > 0) {
                out[i] = ((closes[i] - closes[i - period]) / closes[i - period]) * 100.0
            }
        }
        return out
    }

    private data class BollingerOutput(
        val upper: DoubleArray,
        val mid: DoubleArray,
        val lower: DoubleArray,
        val percentB: DoubleArray,
        val bandwidth: DoubleArray
    )

    private fun bollingerBands(closes: DoubleArray, period: Int, mult: Double): BollingerOutput {
        val n = closes.size
        val mid = sma(closes, period)
        val upper = DoubleArray(n)
        val lower = DoubleArray(n)
        val pctB = DoubleArray(n) { 0.5 }
        val width = DoubleArray(n)
        for (i in 0 until n) {
            val start = max(0, i - period + 1)
            var sumSq = 0.0
            val count = i - start + 1
            for (j in start..i) {
                val d = closes[j] - mid[i]
                sumSq += d * d
            }
            val std = sqrt(sumSq / max(1, count))
            upper[i] = mid[i] + mult * std
            lower[i] = mid[i] - mult * std
            val band = upper[i] - lower[i]
            pctB[i] = if (band > 1e-6) (closes[i] - lower[i]) / band else 0.5
            width[i] = if (mid[i] > 1e-6) band / mid[i] else 0.0
        }
        return BollingerOutput(upper, mid, lower, pctB, width)
    }

    fun atr(highs: DoubleArray, lows: DoubleArray, closes: DoubleArray, period: Int): DoubleArray {
        val n = closes.size
        val tr = DoubleArray(n)
        tr[0] = highs[0] - lows[0]
        for (i in 1 until n) {
            val hl = highs[i] - lows[i]
            val hc = abs(highs[i] - closes[i - 1])
            val lc = abs(lows[i] - closes[i - 1])
            tr[i] = max(hl, max(hc, lc))
        }
        return ema(tr, period)
    }

    private fun historicalVolatility(closes: DoubleArray, period: Int): DoubleArray {
        val n = closes.size
        val rets = DoubleArray(n)
        for (i in 1 until n) {
            if (closes[i - 1] > 0 && closes[i] > 0) {
                rets[i] = ln(closes[i] / closes[i - 1])
            }
        }
        val out = DoubleArray(n)
        for (i in 1 until n) {
            val start = max(1, i - period + 1)
            val count = i - start + 1
            var sum = 0.0
            for (j in start..i) sum += rets[j]
            val mean = sum / count
            var sumSq = 0.0
            for (j in start..i) {
                val d = rets[j] - mean
                sumSq += d * d
            }
            val std = sqrt(sumSq / max(1, count))
            out[i] = std * sqrt(252.0)
        }
        return out
    }

    private fun rollingVwap(
        highs: DoubleArray,
        lows: DoubleArray,
        closes: DoubleArray,
        volumes: DoubleArray,
        window: Int
    ): DoubleArray {
        val n = closes.size
        val out = DoubleArray(n)
        for (i in 0 until n) {
            val start = max(0, i - window + 1)
            var pv = 0.0
            var vol = 0.0
            for (j in start..i) {
                val tp = (highs[j] + lows[j] + closes[j]) / 3.0
                val v = max(1.0, volumes[j])
                pv += tp * v
                vol += v
            }
            out[i] = if (vol > 0) pv / vol else closes[i]
        }
        return out
    }

    private fun computeObv(closes: DoubleArray, volumes: DoubleArray): DoubleArray {
        val out = DoubleArray(closes.size)
        for (i in 1 until closes.size) {
            out[i] = when {
                closes[i] > closes[i - 1] -> out[i - 1] + volumes[i]
                closes[i] < closes[i - 1] -> out[i - 1] - volumes[i]
                else -> out[i - 1]
            }
        }
        return out
    }

    private fun trendStrength(
        highs: DoubleArray,
        lows: DoubleArray,
        closes: DoubleArray,
        period: Int
    ): DoubleArray {
        // Wilder-inspired directional movement index (ADX approximation)
        val n = closes.size
        val plusDm = DoubleArray(n)
        val minusDm = DoubleArray(n)
        val tr = DoubleArray(n)
        for (i in 1 until n) {
            val upMove = highs[i] - highs[i - 1]
            val downMove = lows[i - 1] - lows[i]
            plusDm[i] = if (upMove > downMove && upMove > 0) upMove else 0.0
            minusDm[i] = if (downMove > upMove && downMove > 0) downMove else 0.0
            tr[i] = max(
                highs[i] - lows[i],
                max(abs(highs[i] - closes[i - 1]), abs(lows[i] - closes[i - 1]))
            )
        }
        val sTr = ema(tr, period)
        val sPlus = ema(plusDm, period)
        val sMinus = ema(minusDm, period)
        val dx = DoubleArray(n)
        for (i in 0 until n) {
            val pDi = if (sTr[i] > 1e-6) 100.0 * sPlus[i] / sTr[i] else 0.0
            val mDi = if (sTr[i] > 1e-6) 100.0 * sMinus[i] / sTr[i] else 0.0
            val sum = pDi + mDi
            dx[i] = if (sum > 1e-6) 100.0 * abs(pDi - mDi) / sum else 0.0
        }
        return ema(dx, period)
    }

    private fun supportResistance(
        highs: DoubleArray,
        lows: DoubleArray,
        lastIndex: Int,
        lookback: Int
    ): Pair<Double, Double> {
        val start = max(0, lastIndex - lookback)
        var lo = Double.MAX_VALUE
        var hi = -Double.MAX_VALUE
        for (i in start..lastIndex) {
            lo = min(lo, lows[i])
            hi = max(hi, highs[i])
        }
        return lo to hi
    }

    private fun detectBreakout(
        closes: DoubleArray,
        highs: DoubleArray,
        lows: DoubleArray,
        lastIndex: Int,
        lookback: Int,
        relVol: Double
    ): String {
        if (lastIndex < lookback + 1) return "None"
        var prevHi = -Double.MAX_VALUE
        var prevLo = Double.MAX_VALUE
        for (i in (lastIndex - lookback) until lastIndex) {
            prevHi = max(prevHi, highs[i])
            prevLo = min(prevLo, lows[i])
        }
        return when {
            closes[lastIndex] > prevHi && relVol >= 1.2 -> "Bullish Breakout (Vol ${String.format("%.1f", relVol)}x)"
            closes[lastIndex] > prevHi -> "Resistance Break (Low Vol)"
            closes[lastIndex] < prevLo && relVol >= 1.2 -> "Bearish Breakdown (Vol ${String.format("%.1f", relVol)}x)"
            closes[lastIndex] < prevLo -> "Support Break (Low Vol)"
            else -> "Inside Range"
        }
    }

    private fun detectCandlePatterns(candles: List<Candle>, i: Int): List<String> {
        val patterns = mutableListOf<String>()
        val cur = candles[i]
        val body = abs(cur.close - cur.open)
        val range = max(1e-6, cur.high - cur.low)
        val upperWick = cur.high - max(cur.open, cur.close)
        val lowerWick = min(cur.open, cur.close) - cur.low

        if (body / range < 0.12) patterns.add("Doji")
        if (lowerWick > body * 2.0 && upperWick < body * 0.8 && range > 0) patterns.add("Hammer")
        if (upperWick > body * 2.0 && lowerWick < body * 0.8 && range > 0) patterns.add("Shooting Star")

        if (i >= 1) {
            val prev = candles[i - 1]
            val prevBull = prev.close > prev.open
            val curBull = cur.close > cur.open
            if (!prevBull && curBull && cur.close >= prev.open && cur.open <= prev.close) {
                patterns.add("Bullish Engulfing")
            }
            if (prevBull && !curBull && cur.open >= prev.close && cur.close <= prev.open) {
                patterns.add("Bearish Engulfing")
            }
            if (cur.high <= prev.high && cur.low >= prev.low) {
                patterns.add("Inside Bar")
            }
        }
        return if (patterns.isEmpty()) listOf("Standard Bar") else patterns
    }
}
