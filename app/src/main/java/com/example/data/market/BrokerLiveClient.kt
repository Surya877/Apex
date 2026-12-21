package com.example.data.market

import com.example.core.StockInstrument
import com.example.core.SymbolRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Authorized real-time Upstox Market Quotes REST v2 client.
 * Requires the user's own Upstox API Bearer access token entered in Settings.
 * Fetches live exchange LTP, OHLC, Day High/Low, and Volume for NSE indices & stocks in ONE batch call.
 */
class UpstoxLiveClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
) {
    suspend fun fetchBatchQuotes(
        instruments: List<StockInstrument>,
        accessToken: String
    ): Result<List<LiveTickQuote>> = withContext(Dispatchers.IO) {
        runCatching {
            val valid = instruments.filter { it.upstoxKey.isNotBlank() }
            if (valid.isEmpty()) error("No Upstox instrument keys configured.")
            val keysParam = URLEncoder.encode(valid.joinToString(",") { it.upstoxKey }, "UTF-8")
            val url = "https://api.upstox.com/v2/market-quote/quotes?instrument_key=$keysParam"

            val startNs = System.nanoTime()
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("Authorization", "Bearer $accessToken")
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (resp.code == 401 || resp.code == 403) {
                    error("Upstox token expired or unauthorized (HTTP ${resp.code}). Update token in Settings.")
                }
                if (!resp.isSuccessful) {
                    error("Upstox API HTTP ${resp.code}")
                }
                val body = resp.body?.string() ?: error("Empty Upstox response")
                val latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                parseUpstoxQuotes(body, valid, latencyMs)
            }
        }
    }

    internal fun parseUpstoxQuotes(
        rawJson: String,
        instruments: List<StockInstrument>,
        latencyMs: Long
    ): List<LiveTickQuote> {
        val root = JSONObject(rawJson)
        val status = root.optString("status")
        if (status != "success") {
            error("Upstox error: ${root.optString("message", status)}")
        }
        val data = root.optJSONObject("data") ?: return emptyList()
        val keyToSymbol = instruments.associateBy { it.upstoxKey }
        val out = mutableListOf<LiveTickQuote>()

        val keys = data.keys()
        while (keys.hasNext()) {
            val responseKey = keys.next()
            val obj = data.optJSONObject(responseKey) ?: continue
            val instToken = obj.optString("instrument_token")
            val inst = keyToSymbol[instToken] ?: instruments.firstOrNull {
                responseKey.contains(it.symbol, ignoreCase = true)
            } ?: continue
            val ltp = obj.optDouble("last_price").takeIf { it.isFinite() && it > 0 } ?: continue
            val ohlc = obj.optJSONObject("ohlc")
            val open = ohlc?.optDouble("open")?.takeIf { it.isFinite() && it > 0 }
            val high = ohlc?.optDouble("high")?.takeIf { it.isFinite() && it > 0 }
            val low = ohlc?.optDouble("low")?.takeIf { it.isFinite() && it > 0 }
            val closePrev = ohlc?.optDouble("close")?.takeIf { it.isFinite() && it > 0 }
            val vol = obj.optLong("volume", -1L).takeIf { it >= 0L }
            val ts = obj.optLong("last_trade_time", 0L).let {
                if (it > 0L) it else System.currentTimeMillis()
            }
            out.add(
                LiveTickQuote(
                    symbol = inst.symbol,
                    ltp = ltp,
                    previousClose = closePrev,
                    open = open,
                    dayHigh = high,
                    dayLow = low,
                    volume = vol,
                    timestampUtc = ts,
                    latencyMs = latencyMs,
                    sourceLabel = "Upstox Live"
                )
            )
        }
        return out
    }
}

/**
 * Real OkHttp WebSocket streaming client for authorized broker tick bridges.
 * Accepts JSON messages of the form:
 * {"symbol":"RELIANCE","ltp":1285.40,"volume":150230,"high":1292.0,"low":1278.5,"prevClose":1280.0,"ts":1735000000000}
 * Also supports {"ticks":[...]} batch envelopes.
 */
class BrokerWebSocketClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .pingInterval(20, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()
) {
    private var webSocket: WebSocket? = null

    fun connect(
        url: String,
        bearerToken: String?,
        onTick: (LiveTickQuote) -> Unit,
        onStateChange: (connected: Boolean, message: String) -> Unit
    ) {
        disconnect()
        val reqBuilder = Request.Builder().url(url)
        if (!bearerToken.isNullOrBlank()) {
            reqBuilder.header("Authorization", "Bearer $bearerToken")
        }
        webSocket = httpClient.newWebSocket(
            reqBuilder.build(),
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    onStateChange(true, "WebSocket live stream connected")
                    // Send subscription frame for all configured NSE symbols
                    val symbolsJson = SymbolRegistry.all.joinToString(",") { "\"${it.symbol}\"" }
                    webSocket.send("{\"action\":\"subscribe\",\"symbols\":[$symbolsJson]}")
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    parseTickPayload(text).forEach(onTick)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    onStateChange(false, "WebSocket error: ${t.message ?: response?.code ?: "disconnected"}")
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    onStateChange(false, "WebSocket closed ($code)")
                }
            }
        )
    }

    fun disconnect() {
        webSocket?.close(1000, "Client closed")
        webSocket = null
    }

    internal fun parseTickPayload(raw: String): List<LiveTickQuote> {
        return runCatching {
            val root = JSONObject(raw)
            val arr = root.optJSONArray("ticks")
            if (arr != null) {
                (0 until arr.length()).mapNotNull { i ->
                    arr.optJSONObject(i)?.let { parseSingleTick(it) }
                }
            } else {
                listOfNotNull(parseSingleTick(root))
            }
        }.getOrDefault(emptyList())
    }

    private fun parseSingleTick(obj: JSONObject): LiveTickQuote? {
        val sym = obj.optString("symbol").takeIf { it.isNotBlank() } ?: return null
        val ltp = obj.optDouble("ltp").takeIf { it.isFinite() && it > 0 }
            ?: obj.optDouble("last_price").takeIf { it.isFinite() && it > 0 }
            ?: return null
        val prev = obj.optDouble("prevClose").takeIf { it.isFinite() && it > 0 }
            ?: obj.optDouble("previous_close").takeIf { it.isFinite() && it > 0 }
        val open = obj.optDouble("open").takeIf { it.isFinite() && it > 0 }
        val high = obj.optDouble("high").takeIf { it.isFinite() && it > 0 }
        val low = obj.optDouble("low").takeIf { it.isFinite() && it > 0 }
        val vol = obj.optLong("volume", -1L).takeIf { it >= 0L }
        val ts = obj.optLong("ts", 0L).let { if (it > 0L) it else System.currentTimeMillis() }
        return LiveTickQuote(
            symbol = sym,
            ltp = ltp,
            previousClose = prev,
            open = open,
            dayHigh = high,
            dayLow = low,
            volume = vol,
            timestampUtc = ts,
            latencyMs = (System.currentTimeMillis() - ts).coerceAtLeast(1L),
            sourceLabel = "Broker WS Live"
        )
    }
}
