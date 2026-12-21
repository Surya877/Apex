package com.example.data.market

import com.example.domain.Candle
import com.example.domain.CandleInterval
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class YahooChartPayload(
    val candles: List<Candle>,
    val previousClose: Double?,
    val regularMarketPrice: Double?,
    val regularMarketDayHigh: Double?,
    val regularMarketDayLow: Double?,
    val regularMarketVolume: Long?,
    val regularMarketTimeUtc: Long,
    val latencyMs: Long = 0L
)

data class LiveTickQuote(
    val symbol: String,
    val ltp: Double,
    val previousClose: Double?,
    val open: Double?,
    val dayHigh: Double?,
    val dayLow: Double?,
    val volume: Long?,
    val timestampUtc: Long,
    val latencyMs: Long,
    val sourceLabel: String
)

/**
 * Fetches live/delayed NSE OHLCV market data and fast 1m/LTP quotes via Yahoo Finance v8 Chart API
 * with automatic host failover (query1 <-> query2), latency telemetry, and strict validation.
 */
class YahooFinanceClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
) {
    private val hosts = listOf(
        "https://query1.finance.yahoo.com",
        "https://query2.finance.yahoo.com"
    )

    suspend fun fetchChart(
        symbol: String,
        yahooTicker: String,
        interval: CandleInterval
    ): Result<YahooChartPayload> = withContext(Dispatchers.IO) {
        val encodedTicker = URLEncoder.encode(yahooTicker, "UTF-8")
        val path = "/v8/finance/chart/$encodedTicker" +
            "?interval=${interval.yahooInterval}&range=${interval.yahooRange}&includePrePost=false"

        var lastError: Throwable? = null
        for (host in hosts) {
            val res = runCatching {
                val startNs = System.nanoTime()
                val request = Request.Builder()
                    .url(host + path)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) ApexTraderAI/1.2")
                    .header("Accept", "application/json")
                    .header("Cache-Control", "no-cache")
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        error("Market API HTTP ${response.code} for $symbol")
                    }
                    val body = response.body?.string() ?: error("Empty response from market API")
                    val latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    parseChartJson(symbol, interval, body, latencyMs)
                }
            }
            if (res.isSuccess) return@withContext res
            lastError = res.exceptionOrNull()
        }
        Result.failure(lastError ?: IllegalStateException("Failed to fetch $symbol from Yahoo Finance"))
    }

    /**
     * Lightweight 1-minute live quote poll reading exact meta.regularMarketPrice & regularMarketTime
     * so prices update accurately within seconds without re-downloading full historical series.
     */
    suspend fun fetchLiveQuote(
        symbol: String,
        yahooTicker: String
    ): Result<LiveTickQuote> = withContext(Dispatchers.IO) {
        val encodedTicker = URLEncoder.encode(yahooTicker, "UTF-8")
        val path = "/v8/finance/chart/$encodedTicker?interval=1m&range=1d&includePrePost=false"

        var lastError: Throwable? = null
        for (host in hosts) {
            val res = runCatching {
                val startNs = System.nanoTime()
                val request = Request.Builder()
                    .url(host + path)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) ApexTraderAI/1.2")
                    .header("Accept", "application/json")
                    .header("Cache-Control", "no-cache")
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        error("Quote API HTTP ${response.code} for $symbol")
                    }
                    val body = response.body?.string() ?: error("Empty quote response")
                    val latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    parseLiveMeta(symbol, body, latencyMs)
                }
            }
            if (res.isSuccess) return@withContext res
            lastError = res.exceptionOrNull()
        }
        Result.failure(lastError ?: IllegalStateException("Failed to poll live quote for $symbol"))
    }

    internal fun parseLiveMeta(symbol: String, rawJson: String, latencyMs: Long): LiveTickQuote {
        val root = JSONObject(rawJson)
        val result0 = root.getJSONObject("chart").getJSONArray("result").getJSONObject(0)
        val meta = result0.getJSONObject("meta")
        val ltp = meta.optDouble("regularMarketPrice").takeIf { it.isFinite() && it > 0 }
            ?: error("Missing regularMarketPrice for $symbol")
        val prevClose = meta.optDouble("chartPreviousClose").takeIf { it.isFinite() && it > 0 }
            ?: meta.optDouble("previousClose").takeIf { it.isFinite() && it > 0 }
        val dayHigh = meta.optDouble("regularMarketDayHigh").takeIf { it.isFinite() && it > 0 }
        val dayLow = meta.optDouble("regularMarketDayLow").takeIf { it.isFinite() && it > 0 }
        val vol = meta.optLong("regularMarketVolume", -1L).takeIf { it >= 0L }
        val regTimeUtc = meta.optLong("regularMarketTime", 0L).let {
            if (it > 0) it * 1000L else System.currentTimeMillis()
        }
        return LiveTickQuote(
            symbol = symbol,
            ltp = ltp,
            previousClose = prevClose,
            open = null,
            dayHigh = dayHigh,
            dayLow = dayLow,
            volume = vol,
            timestampUtc = regTimeUtc,
            latencyMs = latencyMs,
            sourceLabel = "Yahoo 1m LTP"
        )
    }

    internal fun parseChartJson(
        symbol: String,
        interval: CandleInterval,
        rawJson: String,
        latencyMs: Long = 0L
    ): YahooChartPayload {
        val root = JSONObject(rawJson)
        val chart = root.getJSONObject("chart")
        val err = chart.optJSONObject("error")
        if (err != null) {
            error(err.optString("description", "Unknown market API error"))
        }
        val results = chart.optJSONArray("result")
        if (results == null || results.length() == 0) {
            error("No chart data returned for $symbol")
        }
        val result0 = results.getJSONObject(0)
        val meta = result0.optJSONObject("meta")
        val prevClose = meta?.optDouble("chartPreviousClose")?.takeIf { it.isFinite() && it > 0 }
            ?: meta?.optDouble("previousClose")?.takeIf { it.isFinite() && it > 0 }
        val regPrice = meta?.optDouble("regularMarketPrice")?.takeIf { it.isFinite() && it > 0 }
        val regHigh = meta?.optDouble("regularMarketDayHigh")?.takeIf { it.isFinite() && it > 0 }
        val regLow = meta?.optDouble("regularMarketDayLow")?.takeIf { it.isFinite() && it > 0 }
        val regVol = meta?.optLong("regularMarketVolume", -1L)?.takeIf { it >= 0L }
        val regTimeUtc = meta?.optLong("regularMarketTime", 0L)?.let {
            if (it > 0) it * 1000L else System.currentTimeMillis()
        } ?: System.currentTimeMillis()

        val timestamps = result0.optJSONArray("timestamp")
            ?: error("Missing timestamp array for $symbol")
        val indicators = result0.getJSONObject("indicators")
        val quoteArr = indicators.getJSONArray("quote")
        val quote = quoteArr.getJSONObject(0)
        val opens = quote.getJSONArray("open")
        val highs = quote.getJSONArray("high")
        val lows = quote.getJSONArray("low")
        val closes = quote.getJSONArray("close")
        val volumes = quote.optJSONArray("volume")

        val byTimestamp = linkedMapOf<Long, Candle>()
        for (i in 0 until timestamps.length()) {
            val tsSec = timestamps.optLong(i, -1L)
            if (tsSec <= 0L) continue
            val o = opens.optDouble(i)
            val h = highs.optDouble(i)
            val l = lows.optDouble(i)
            val c = closes.optDouble(i)
            if (!o.isFinite() || !h.isFinite() || !l.isFinite() || !c.isFinite()) continue
            if (o <= 0 || h <= 0 || l <= 0 || c <= 0) continue
            val safeHigh = maxOf(h, o, c)
            val safeLow = minOf(l, o, c)
            val v = volumes?.optLong(i, 0L)?.coerceAtLeast(0L) ?: 0L
            val tsUtc = tsSec * 1000L
            byTimestamp[tsUtc] = Candle(
                symbol = symbol,
                interval = interval,
                timestampUtc = tsUtc,
                open = o,
                high = safeHigh,
                low = safeLow,
                close = c,
                volume = v,
                isSynthetic = false
            )
        }

        val cleaned = byTimestamp.values.sortedBy { it.timestampUtc }
        if (cleaned.size < 30) {
            error("Insufficient valid candles (${cleaned.size}) for $symbol")
        }
        return YahooChartPayload(
            candles = cleaned,
            previousClose = prevClose,
            regularMarketPrice = regPrice,
            regularMarketDayHigh = regHigh,
            regularMarketDayLow = regLow,
            regularMarketVolume = regVol,
            regularMarketTimeUtc = regTimeUtc,
            latencyMs = latencyMs
        )
    }
}
