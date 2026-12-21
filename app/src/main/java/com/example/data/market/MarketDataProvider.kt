package com.example.data.market

import com.example.core.MarketTime
import com.example.core.StockInstrument
import com.example.core.SymbolRegistry
import com.example.domain.Candle
import com.example.domain.CandleInterval
import com.example.domain.DataSourceMode
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Pluggable market data provider adapter interface.
 * Allows switching between live public APIs, authorized broker WebSockets,
 * cached historical records, or explicitly labelled synthetic demo data
 * without rewriting downstream ML, signal, or trading engines.
 */
interface MarketDataProvider {
    val mode: DataSourceMode
    suspend fun fetchCandles(
        instrument: StockInstrument,
        interval: CandleInterval
    ): Result<Pair<List<Candle>, Double?>>
}

class YahooDelayedProvider(
    val client: YahooFinanceClient = YahooFinanceClient()
) : MarketDataProvider {
    override val mode: DataSourceMode = DataSourceMode.LIVE_DELAYED

    override suspend fun fetchCandles(
        instrument: StockInstrument,
        interval: CandleInterval
    ): Result<Pair<List<Candle>, Double?>> {
        return client.fetchChart(instrument.symbol, instrument.yahooTicker, interval)
            .map { payload ->
                val list = payload.candles.toMutableList()
                val ltp = payload.regularMarketPrice
                if (list.isNotEmpty() && ltp != null && ltp > 0) {
                    val last = list.last()
                    // Keep the active bar's close/high/low synchronized with Yahoo's exact regularMarketPrice
                    list[list.lastIndex] = last.copy(
                        close = ltp,
                        high = max(last.high, ltp),
                        low = min(last.low, ltp),
                        volume = payload.regularMarketVolume ?: last.volume,
                        timestampUtc = max(last.timestampUtc, payload.regularMarketTimeUtc)
                    )
                }
                list to payload.previousClose
            }
    }

    suspend fun fetchLiveQuote(instrument: StockInstrument): Result<LiveTickQuote> {
        return client.fetchLiveQuote(instrument.symbol, instrument.yahooTicker)
    }
}

class BrokerWebSocketAdapter(
    private val endpointProvider: () -> String,
    private val hasCredentialsProvider: () -> Boolean
) : MarketDataProvider {
    override val mode: DataSourceMode = DataSourceMode.BROKER_WS

    override suspend fun fetchCandles(
        instrument: StockInstrument,
        interval: CandleInterval
    ): Result<Pair<List<Candle>, Double?>> {
        val url = endpointProvider()
        if (url.isBlank() || !hasCredentialsProvider()) {
            return Result.failure(
                IllegalStateException(
                    "Authorized broker WebSocket endpoint or token not configured in Settings."
                )
            )
        }
        return Result.failure(
            IllegalStateException(
                "Broker WebSocket bridge ($url) requires an active authenticated session token. " +
                    "Switch to Live / Delayed API or Demo mode."
            )
        )
    }
}

/**
 * Explicitly labelled synthetic demo data generator for offline testing,
 * ML pipeline verification, and simulation when exchanges are closed.
 * Uses geometric Brownian motion with regime-switching drift & intraday volume U-curve.
 */
class SyntheticDemoProvider : MarketDataProvider {
    override val mode: DataSourceMode = DataSourceMode.SYNTHETIC_DEMO

    private var tickCounter: Int = 0

    override suspend fun fetchCandles(
        instrument: StockInstrument,
        interval: CandleInterval
    ): Result<Pair<List<Candle>, Double?>> = runCatching {
        val bars = 320
        val candles = generateSeries(instrument, interval, bars, tickOffset = tickCounter)
        val prevClose = if (candles.size > 26) candles[candles.size - 26].close else candles.first().open
        candles to prevClose
    }

    fun advanceTick() {
        tickCounter++
    }

    fun generateSeries(
        instrument: StockInstrument,
        interval: CandleInterval,
        count: Int,
        endTimeUtc: Long = MarketTime.nowUtcMillis(),
        tickOffset: Int = 0
    ): List<Candle> {
        val seed = (instrument.symbol.hashCode() * 31L) + interval.ordinal * 997L + 42L
        val rng = Random(seed)
        val stepMillis = interval.durationMillis
        val barsPerYear = when (interval) {
            CandleInterval.M5 -> 252.0 * 75.0
            CandleInterval.M15 -> 252.0 * 25.0
            CandleInterval.M30 -> 252.0 * 12.5
            CandleInterval.H1 -> 252.0 * 6.25
            CandleInterval.D1 -> 252.0
        }
        val dt = 1.0 / barsPerYear
        val sigma = instrument.annualVolatility * sqrt(dt)

        var price = instrument.seedPrice * (0.94 + rng.nextDouble() * 0.10)
        var regimeDrift = 0.0
        val startTime = endTimeUtc - (count - 1).toLong() * stepMillis
        val baseVol = if (instrument.isIndex) 1_800_000L else 420_000L

        val out = ArrayList<Candle>(count + tickOffset.coerceAtMost(5))
        val total = count + tickOffset.coerceAtMost(200)
        for (i in 0 until total) {
            // Smooth regime switches every ~35-55 bars
            if (i % 40 == 0) {
                val r = rng.nextDouble()
                regimeDrift = when {
                    r < 0.30 -> 0.24 * dt     // bullish drift
                    r < 0.58 -> -0.20 * dt    // bearish drift
                    r < 0.80 -> 0.02 * dt     // sideways
                    else -> (if (rng.nextBoolean()) 0.38 else -0.34) * dt // strong trend impulse
                }
            }
            val wave = sin(i / 14.0) * sigma * 0.35
            val z1 = gaussian(rng)
            val volScale = if (i % 55 in 40..50) 1.55 else 1.0
            val ret = regimeDrift + wave + z1 * sigma * volScale
            val open = price
            val close = max(1.0, open * exp(ret))
            val wickUp = abs(gaussian(rng)) * sigma * 0.75 * max(open, close)
            val wickDown = abs(gaussian(rng)) * sigma * 0.75 * min(open, close)
            val high = max(open, close) + wickUp
            val low = max(0.5, min(open, close) - wickDown)
            val uCurve = 1.0 + 0.45 * kotlin.math.cos((i % 25) / 25.0 * 2 * Math.PI)
            val volSpike = if (kotlin.math.abs(ret) > sigma * 1.6) 1.9 else 1.0
            val volume = (baseVol * uCurve * volSpike * (0.75 + rng.nextDouble() * 0.55)).toLong()
            val ts = startTime + i * stepMillis - tickOffset.coerceAtMost(200) * stepMillis
            price = close
            if (i >= total - count) {
                out.add(
                    Candle(
                        symbol = instrument.symbol,
                        interval = interval,
                        timestampUtc = ts,
                        open = open,
                        high = high,
                        low = low,
                        close = close,
                        volume = volume,
                        isSynthetic = true
                    )
                )
            }
        }
        return out
    }

    private fun abs(x: Double): Double = kotlin.math.abs(x)

    private fun gaussian(rng: Random): Double {
        val u1 = max(1e-7, rng.nextDouble())
        val u2 = rng.nextDouble()
        return sqrt(-2.0 * kotlin.math.ln(u1)) * kotlin.math.cos(2.0 * Math.PI * u2)
    }
}

object CandleValidator {
    /** Removes invalid, duplicate, or out-of-order OHLCV candles strictly. */
    fun sanitize(raw: List<Candle>): List<Candle> {
        val map = linkedMapOf<Long, Candle>()
        for (c in raw) {
            if (!c.open.isFinite() || !c.high.isFinite() || !c.low.isFinite() || !c.close.isFinite()) continue
            if (c.open <= 0 || c.high <= 0 || c.low <= 0 || c.close <= 0) continue
            if (c.volume < 0) continue
            val hi = max(c.high, max(c.open, c.close))
            val lo = min(c.low, min(c.open, c.close))
            map[c.timestampUtc] = c.copy(high = hi, low = lo)
        }
        return map.values.sortedBy { it.timestampUtc }
    }

    fun isStale(lastTimestampUtc: Long, interval: CandleInterval, nowUtc: Long = MarketTime.nowUtcMillis()): Boolean {
        val threshold = when (interval) {
            CandleInterval.M5 -> 25 * 60_000L
            CandleInterval.M15 -> 45 * 60_000L
            CandleInterval.M30 -> 90 * 60_000L
            CandleInterval.H1 -> 3 * 60 * 60_000L
            CandleInterval.D1 -> 4 * 24 * 60 * 60_000L
        }
        return (nowUtc - lastTimestampUtc) > threshold && MarketTime.isMarketOpen(nowUtc)
    }
}
