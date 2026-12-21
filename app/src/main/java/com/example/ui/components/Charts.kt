package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.MarketTime
import com.example.core.PriceFormatter
import com.example.domain.CalibrationBucket
import com.example.domain.Candle
import com.example.domain.EquityPoint
import com.example.domain.IndicatorSeries
import com.example.domain.PredictionClass
import com.example.ui.theme.ApexAmber
import com.example.ui.theme.ApexBear
import com.example.ui.theme.ApexBlue
import com.example.ui.theme.ApexBorder
import com.example.ui.theme.ApexBull
import com.example.ui.theme.ApexCyan
import com.example.ui.theme.ApexSurfaceHigh
import com.example.ui.theme.ApexTextMuted
import com.example.ui.theme.ApexTextPrimary
import com.example.ui.theme.ApexTextSecondary
import com.example.ui.theme.ApexViolet
import com.example.ui.theme.JetBrainsMonoFamily
import kotlin.math.max
import kotlin.math.min

/**
 * Interactive TradingView-style Candlestick Chart with volume histogram,
 * EMA 9, EMA 21, Bollinger Bands, VWAP overlays, and touch scrub crosshair.
 */
@Composable
fun CandlestickChart(
    candles: List<Candle>,
    indicators: IndicatorSeries?,
    showEma: Boolean = true,
    showVwap: Boolean = true,
    showBollinger: Boolean = false,
    visibleCount: Int = 55,
    modifier: Modifier = Modifier
) {
    if (candles.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(220.dp),
            contentAlignment = Alignment.Center
        ) {
            Text("No candle data loaded", color = ApexTextMuted, style = MaterialTheme.typography.bodySmall)
        }
        return
    }

    val startIdx = max(0, candles.size - visibleCount)
    val slice = candles.subList(startIdx, candles.size)
    var scrubIdx by remember(candles.size) { mutableIntStateOf(-1) }
    val selectedCandle = if (scrubIdx in slice.indices) slice[scrubIdx] else slice.last()

    Column(modifier = modifier.fillMaxWidth()) {
        // Crosshair OHLC header strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val isBull = selectedCandle.close >= selectedCandle.open
            val col = if (isBull) ApexBull else ApexBear
            Text(
                text = "O ${PriceFormatter.num(selectedCandle.open)}  H ${PriceFormatter.num(selectedCandle.high)}  L ${PriceFormatter.num(selectedCandle.low)}  C ${PriceFormatter.num(selectedCandle.close)}",
                fontFamily = JetBrainsMonoFamily,
                fontSize = 10.sp,
                color = col
            )
            Text(
                text = MarketTime.formatIstShort(selectedCandle.timestampUtc),
                fontFamily = JetBrainsMonoFamily,
                fontSize = 10.sp,
                color = ApexTextMuted
            )
        }

        val priceHi = slice.maxOf { it.high }
        val priceLo = slice.minOf { it.low }
        val pad = max(0.5, (priceHi - priceLo) * 0.08)
        val maxP = priceHi + pad
        val minP = max(0.0, priceLo - pad)
        val rangeP = max(1e-4, maxP - minP)
        val maxVol = max(1L, slice.maxOf { it.volume }).toFloat()

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(230.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF0A0E14))
                .pointerInput(slice.size) {
                    detectHorizontalDragGestures(
                        onDragEnd = { scrubIdx = -1 },
                        onDragCancel = { scrubIdx = -1 },
                        onHorizontalDrag = { change, _ ->
                            val frac = (change.position.x / size.width.toFloat()).coerceIn(0f, 0.999f)
                            scrubIdx = (frac * slice.size).toInt().coerceIn(0, slice.size - 1)
                        }
                    )
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize().padding(top = 10.dp, bottom = 6.dp, start = 4.dp, end = 52.dp)) {
                val w = size.width
                val h = size.height
                val chartH = h * 0.78f
                val volTop = h * 0.82f
                val volH = h * 0.18f
                val step = w / slice.size.toFloat()
                val bodyW = (step * 0.62f).coerceIn(2f, 14f)

                fun yForPrice(p: Double): Float = (chartH * (1f - ((p - minP) / rangeP).toFloat())).coerceIn(0f, chartH)

                // Horizontal gridlines
                val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                for (g in 0..3) {
                    val y = chartH * (g / 3f)
                    drawLine(
                        color = ApexBorder.copy(alpha = 0.55f),
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = 1f,
                        pathEffect = dash
                    )
                }

                // Volume histogram
                for (i in slice.indices) {
                    val c = slice[i]
                    val x = i * step + step / 2f
                    val barH = (c.volume.toFloat() / maxVol) * volH
                    val color = if (c.close >= c.open) ApexBull.copy(alpha = 0.35f) else ApexBear.copy(alpha = 0.35f)
                    drawRect(
                        color = color,
                        topLeft = Offset(x - bodyW / 2f, volTop + volH - barH),
                        size = Size(bodyW, barH)
                    )
                }

                // Bollinger fill & lines
                if (showBollinger && indicators != null && indicators.bbUpper.size >= candles.size) {
                    val upperPath = Path()
                    val lowerPath = Path()
                    for (i in slice.indices) {
                        val idx = startIdx + i
                        val x = i * step + step / 2f
                        val yU = yForPrice(indicators.bbUpper[idx])
                        val yL = yForPrice(indicators.bbLower[idx])
                        if (i == 0) {
                            upperPath.moveTo(x, yU)
                            lowerPath.moveTo(x, yL)
                        } else {
                            upperPath.lineTo(x, yU)
                            lowerPath.lineTo(x, yL)
                        }
                    }
                    drawPath(upperPath, color = ApexViolet.copy(alpha = 0.55f), style = Stroke(width = 1.6f))
                    drawPath(lowerPath, color = ApexViolet.copy(alpha = 0.55f), style = Stroke(width = 1.6f))
                }

                // Candlesticks
                for (i in slice.indices) {
                    val c = slice[i]
                    val x = i * step + step / 2f
                    val isBull = c.close >= c.open
                    val color = if (isBull) ApexBull else ApexBear
                    val yHigh = yForPrice(c.high)
                    val yLow = yForPrice(c.low)
                    val yOpen = yForPrice(c.open)
                    val yClose = yForPrice(c.close)

                    drawLine(
                        color = color,
                        start = Offset(x, yHigh),
                        end = Offset(x, yLow),
                        strokeWidth = 1.6f
                    )
                    val top = min(yOpen, yClose)
                    val bh = max(2f, kotlin.math.abs(yClose - yOpen))
                    drawRect(
                        color = color,
                        topLeft = Offset(x - bodyW / 2f, top),
                        size = Size(bodyW, bh)
                    )
                }

                // Overlays: EMA 9, EMA 21, VWAP
                if (showEma && indicators != null && indicators.ema9.size >= candles.size) {
                    drawLineSeries(indicators.ema9, startIdx, slice.size, step, ::yForPrice, ApexAmber, 2.0f)
                    drawLineSeries(indicators.ema21, startIdx, slice.size, step, ::yForPrice, ApexBlue, 2.0f)
                }
                if (showVwap && indicators != null && indicators.vwap.size >= candles.size) {
                    drawLineSeries(indicators.vwap, startIdx, slice.size, step, ::yForPrice, ApexCyan, 1.8f, dashed = true)
                }

                // Last price line
                val lastY = yForPrice(slice.last().close)
                drawLine(
                    color = (if (slice.last().close >= slice.last().open) ApexBull else ApexBear).copy(alpha = 0.6f),
                    start = Offset(0f, lastY),
                    end = Offset(w, lastY),
                    strokeWidth = 1.2f,
                    pathEffect = dash
                )

                // Active scrub crosshair
                if (scrubIdx in slice.indices) {
                    val cx = scrubIdx * step + step / 2f
                    drawLine(
                        color = ApexTextPrimary.copy(alpha = 0.5f),
                        start = Offset(cx, 0f),
                        end = Offset(cx, h),
                        strokeWidth = 1.2f,
                        pathEffect = dash
                    )
                }
            }

            // Right price axis labels
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 6.dp, end = 6.dp)
                    .height(175.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End
            ) {
                Text(PriceFormatter.num(maxP, 1), fontFamily = JetBrainsMonoFamily, fontSize = 9.sp, color = ApexTextMuted)
                Text(PriceFormatter.num((maxP + minP) / 2.0, 1), fontFamily = JetBrainsMonoFamily, fontSize = 9.sp, color = ApexTextMuted)
                Text(PriceFormatter.num(minP, 1), fontFamily = JetBrainsMonoFamily, fontSize = 9.sp, color = ApexTextMuted)
            }
        }

        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (showEma) {
                LegendDot("EMA 9", ApexAmber)
                LegendDot("EMA 21", ApexBlue)
            }
            if (showVwap) LegendDot("VWAP", ApexCyan)
            if (showBollinger) LegendDot("BB(20,2)", ApexViolet)
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawLineSeries(
    values: List<Double>,
    startIdx: Int,
    count: Int,
    step: Float,
    yForPrice: (Double) -> Float,
    color: Color,
    strokeWidth: Float,
    dashed: Boolean = false
) {
    val path = Path()
    for (i in 0 until count) {
        val x = i * step + step / 2f
        val y = yForPrice(values[startIdx + i])
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    drawPath(
        path = path,
        color = color,
        style = Stroke(
            width = strokeWidth,
            cap = StrokeCap.Round,
            pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(8f, 5f), 0f) else null
        )
    )
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.width(10.dp).height(3.dp).background(color, RoundedCornerShape(2.dp)))
        Text(label, fontFamily = JetBrainsMonoFamily, fontSize = 10.sp, color = ApexTextSecondary)
    }
}

@Composable
fun MiniSparkline(
    values: List<Double>,
    isPositive: Boolean,
    modifier: Modifier = Modifier
) {
    val strokeColor = if (isPositive) ApexBull else ApexBear
    Canvas(modifier = modifier) {
        if (values.size < 2) return@Canvas
        val minV = values.minOrNull() ?: return@Canvas
        val maxV = values.maxOrNull() ?: return@Canvas
        val range = max(1e-5, maxV - minV)
        val step = size.width / (values.size - 1).toFloat()

        val line = Path()
        val fill = Path()
        values.forEachIndexed { idx, v ->
            val x = idx * step
            val y = size.height * (1f - ((v - minV) / range).toFloat()) * 0.85f + size.height * 0.07f
            if (idx == 0) {
                line.moveTo(x, y)
                fill.moveTo(x, size.height)
                fill.lineTo(x, y)
            } else {
                line.lineTo(x, y)
                fill.lineTo(x, y)
            }
        }
        fill.lineTo(size.width, size.height)
        fill.close()

        drawPath(
            path = fill,
            brush = Brush.verticalGradient(listOf(strokeColor.copy(alpha = 0.25f), Color.Transparent))
        )
        drawPath(
            path = line,
            color = strokeColor,
            style = Stroke(width = 2.4f, cap = StrokeCap.Round)
        )
    }
}

@Composable
fun EquityCurveChart(
    points: List<EquityPoint>,
    showBenchmark: Boolean = true,
    modifier: Modifier = Modifier
) {
    if (points.size < 2) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(140.dp),
            contentAlignment = Alignment.Center
        ) {
            Text("Not enough snapshots yet to plot equity curve.", color = ApexTextMuted, style = MaterialTheme.typography.bodySmall)
        }
        return
    }

    val allVals = points.flatMap { if (showBenchmark) listOf(it.strategyEquity, it.benchmarkEquity) else listOf(it.strategyEquity) }
    val minV = allVals.minOrNull() ?: 0.0
    val maxV = allVals.maxOrNull() ?: 1.0
    val range = max(1.0, maxV - minV)

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(155.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF0A0E14))
                .padding(10.dp)
        ) {
            val step = size.width / (points.size - 1).toFloat()
            fun yFor(v: Double) = size.height * (1f - ((v - minV) / range).toFloat())

            if (showBenchmark) {
                val bp = Path()
                points.forEachIndexed { i, p ->
                    val x = i * step
                    val y = yFor(p.benchmarkEquity)
                    if (i == 0) bp.moveTo(x, y) else bp.lineTo(x, y)
                }
                drawPath(
                    bp,
                    color = ApexTextMuted,
                    style = Stroke(width = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f))
                )
            }

            val sp = Path()
            val fp = Path()
            points.forEachIndexed { i, p ->
                val x = i * step
                val y = yFor(p.strategyEquity)
                if (i == 0) {
                    sp.moveTo(x, y)
                    fp.moveTo(x, size.height)
                    fp.lineTo(x, y)
                } else {
                    sp.lineTo(x, y)
                    fp.lineTo(x, y)
                }
            }
            fp.lineTo(size.width, size.height)
            fp.close()

            val endPositive = points.last().strategyEquity >= points.first().strategyEquity
            val col = if (endPositive) ApexBlue else ApexBear
            drawPath(fp, brush = Brush.verticalGradient(listOf(col.copy(alpha = 0.28f), Color.Transparent)))
            drawPath(sp, color = col, style = Stroke(width = 2.8f, cap = StrokeCap.Round))
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LegendDot("Strategy", ApexBlue)
                if (showBenchmark) LegendDot("Buy & Hold", ApexTextMuted)
            }
            Text(
                text = "${PriceFormatter.compactInr(minV)} → ${PriceFormatter.compactInr(maxV)}",
                fontFamily = JetBrainsMonoFamily,
                fontSize = 10.sp,
                color = ApexTextMuted
            )
        }
    }
}

@Composable
fun ProbabilityDistributionBars(
    probabilities: List<Double>,
    modifier: Modifier = Modifier
) {
    val labels = PredictionClass.entries.map { it.shortLabel }
    val colors = listOf(ApexBear, ApexBear.copy(alpha = 0.72f), ApexTextMuted, ApexBull.copy(alpha = 0.72f), ApexBull)
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        probabilities.forEachIndexed { idx, p ->
            val pct = (p * 100.0).coerceIn(0.0, 100.0)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = labels.getOrElse(idx) { "" },
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.sp,
                    color = ApexTextSecondary,
                    modifier = Modifier.width(50.dp)
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(ApexSurfaceHigh)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth((pct / 100.0).toFloat().coerceAtLeast(0.02f))
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(colors.getOrElse(idx) { ApexBlue })
                    )
                }
                Text(
                    text = "${PriceFormatter.num(pct, 1)}%",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.sp,
                    color = ApexTextPrimary,
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(46.dp)
                )
            }
        }
    }
}

@Composable
fun ConfusionMatrixGrid(
    matrix: List<List<Int>>,
    modifier: Modifier = Modifier
) {
    val labels = listOf("SB", "BR", "NT", "BL", "SBL")
    val maxCell = matrix.flatten().maxOrNull()?.coerceAtLeast(1) ?: 1

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Box(modifier = Modifier.width(34.dp))
            labels.forEach { l ->
                Text(
                    text = l,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 9.sp,
                    color = ApexTextMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        matrix.forEachIndexed { r, row ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = labels.getOrElse(r) { "" },
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 9.sp,
                    color = ApexTextMuted,
                    modifier = Modifier.width(31.dp)
                )
                row.forEachIndexed { c, value ->
                    val intensity = value.toFloat() / maxCell.toFloat()
                    val baseCol = if (r == c) ApexBull else ApexBlue
                    val bg = if (value == 0) ApexSurfaceHigh else baseCol.copy(alpha = 0.16f + intensity * 0.58f)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(28.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(bg),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = value.toString(),
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 10.sp,
                            fontWeight = if (r == c) FontWeight.Bold else FontWeight.Normal,
                            color = if (value > 0) ApexTextPrimary else ApexTextMuted
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = "Rows = Actual · Columns = Predicted (SB/BR/NT/BL/SBL)",
            style = MaterialTheme.typography.bodySmall,
            color = ApexTextMuted
        )
    }
}

@Composable
fun CalibrationChart(
    buckets: List<CalibrationBucket>,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        buckets.forEach { b ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = b.label,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.sp,
                    color = ApexTextSecondary,
                    modifier = Modifier.width(52.dp)
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(ApexSurfaceHigh)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(b.avgPredictedProb.toFloat().coerceIn(0.02f, 1f))
                                .height(6.dp)
                                .background(ApexBlue, RoundedCornerShape(3.dp))
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(ApexSurfaceHigh)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(b.observedAccuracy.toFloat().coerceIn(0.02f, 1f))
                                .height(6.dp)
                                .background(ApexBull, RoundedCornerShape(3.dp))
                        )
                    }
                }
                Text(
                    text = "n=${b.count}",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.sp,
                    color = ApexTextMuted,
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(42.dp)
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LegendDot("Avg Predicted Prob", ApexBlue)
            LegendDot("Observed Accuracy", ApexBull)
        }
    }
}
