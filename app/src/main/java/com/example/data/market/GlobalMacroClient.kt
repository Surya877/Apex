package com.example.data.market

import com.example.domain.MacroIndicatorQuote
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * Fetches live global macro indicators that drive Indian NSE / NIFTY 50 moves:
 * USD/INR, Brent Crude, India VIX, Gold, S&P 500, and Nasdaq Composite.
 * Never fabricates fallback prices — omits any ticker that fails to respond.
 */
class GlobalMacroClient(
    private val yahooClient: YahooFinanceClient = YahooFinanceClient()
) {
    private data class MacroSpec(
        val key: String,
        val label: String,
        val yahooTicker: String,
        val unitPrefix: String,
        val decimals: Int,
        val invertColor: Boolean = false // true for VIX / USD-INR where spikes typically pressure equities
    )

    private val specs = listOf(
        MacroSpec("USDINR", "USD/INR", "INR=X", "₹", 2, invertColor = true),
        MacroSpec("BRENT", "Brent Crude", "BZ=F", "$", 2, invertColor = true),
        MacroSpec("INDIAVIX", "India VIX", "^INDIAVIX", "", 2, invertColor = true),
        MacroSpec("GOLD", "Gold", "GC=F", "$", 1, invertColor = false),
        MacroSpec("SPX", "S&P 500", "^GSPC", "", 1, invertColor = false),
        MacroSpec("IXIC", "Nasdaq", "^IXIC", "", 1, invertColor = false)
    )

    suspend fun fetchAll(): List<MacroIndicatorQuote> = coroutineScope {
        specs.map { spec ->
            async {
                yahooClient.fetchLiveQuote(spec.key, spec.yahooTicker).getOrNull()?.let { tick ->
                    val prev = tick.previousClose ?: tick.ltp
                    val chg = tick.ltp - prev
                    val chgPct = if (prev > 0.0) (chg / prev) * 100.0 else 0.0
                    MacroIndicatorQuote(
                        key = spec.key,
                        label = spec.label,
                        price = tick.ltp,
                        changePct = chgPct,
                        unitPrefix = spec.unitPrefix,
                        decimals = spec.decimals,
                        invertRiskColor = spec.invertColor,
                        updatedAtUtc = tick.timestampUtc
                    )
                }
            }
        }.awaitAll().filterNotNull()
    }
}
