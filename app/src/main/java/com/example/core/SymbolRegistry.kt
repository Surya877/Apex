package com.example.core

/**
 * Configurable multi-exchange instrument registry.
 * Currently initialized with NSE indices and high-liquidity equities;
 * supports future BSE, NYSE, NASDAQ, and ETF expansion without rewriting engines.
 */
data class StockInstrument(
    val symbol: String,
    val displayName: String,
    val yahooTicker: String,
    val exchange: String,
    val sector: String,
    val isIndex: Boolean = false,
    val currency: String = "INR",
    val seedPrice: Double,
    val annualVolatility: Double = 0.22,
    val upstoxKey: String = ""
)

object SymbolRegistry {
    val indices: List<StockInstrument> = listOf(
        StockInstrument("^NSEI", "NIFTY 50", "^NSEI", "NSE", "Index", isIndex = true, seedPrice = 24_280.0, annualVolatility = 0.14, upstoxKey = "NSE_INDEX|Nifty 50"),
        StockInstrument("^NSEBANK", "BANK NIFTY", "^NSEBANK", "NSE", "Banking Index", isIndex = true, seedPrice = 51_940.0, annualVolatility = 0.18, upstoxKey = "NSE_INDEX|Nifty Bank"),
        StockInstrument("^CNXIT", "NIFTY IT", "^CNXIT", "NSE", "IT Index", isIndex = true, seedPrice = 42_610.0, annualVolatility = 0.20, upstoxKey = "NSE_INDEX|Nifty IT")
    )

    val equities: List<StockInstrument> = listOf(
        StockInstrument("RELIANCE", "Reliance Industries", "RELIANCE.NS", "NSE", "Energy", seedPrice = 1_285.0, annualVolatility = 0.23, upstoxKey = "NSE_EQ|INE002A01018"),
        StockInstrument("TCS", "Tata Consultancy Services", "TCS.NS", "NSE", "IT", seedPrice = 4_190.0, annualVolatility = 0.21, upstoxKey = "NSE_EQ|INE467B01029"),
        StockInstrument("HDFCBANK", "HDFC Bank", "HDFCBANK.NS", "NSE", "Banking", seedPrice = 1_765.0, annualVolatility = 0.22, upstoxKey = "NSE_EQ|INE040A01034"),
        StockInstrument("INFY", "Infosys", "INFY.NS", "NSE", "IT", seedPrice = 1_895.0, annualVolatility = 0.25, upstoxKey = "NSE_EQ|INE009A01021"),
        StockInstrument("ICICIBANK", "ICICI Bank", "ICICIBANK.NS", "NSE", "Banking", seedPrice = 1_298.0, annualVolatility = 0.23, upstoxKey = "NSE_EQ|INE090A01021"),
        StockInstrument("SBIN", "State Bank of India", "SBIN.NS", "NSE", "Banking", seedPrice = 842.0, annualVolatility = 0.28, upstoxKey = "NSE_EQ|INE062A01020"),
        StockInstrument("BHARTIARTL", "Bharti Airtel", "BHARTIARTL.NS", "NSE", "Telecom", seedPrice = 1_620.0, annualVolatility = 0.22, upstoxKey = "NSE_EQ|INE397D01024"),
        StockInstrument("ITC", "ITC Limited", "ITC.NS", "NSE", "FMCG", seedPrice = 472.0, annualVolatility = 0.18, upstoxKey = "NSE_EQ|INE154A01025"),
        StockInstrument("LT", "Larsen & Toubro", "LT.NS", "NSE", "Infra", seedPrice = 3_645.0, annualVolatility = 0.24, upstoxKey = "NSE_EQ|INE018A01030"),
        StockInstrument("KOTAKBANK", "Kotak Mahindra Bank", "KOTAKBANK.NS", "NSE", "Banking", seedPrice = 1_790.0, annualVolatility = 0.22, upstoxKey = "NSE_EQ|INE237A01028"),
        StockInstrument("AXISBANK", "Axis Bank", "AXISBANK.NS", "NSE", "Banking", seedPrice = 1_142.0, annualVolatility = 0.26, upstoxKey = "NSE_EQ|INE238A01034"),
        StockInstrument("HINDUNILVR", "Hindustan Unilever", "HINDUNILVR.NS", "NSE", "FMCG", seedPrice = 2_385.0, annualVolatility = 0.18, upstoxKey = "NSE_EQ|INE030A01027"),
        StockInstrument("MARUTI", "Maruti Suzuki", "MARUTI.NS", "NSE", "Auto", seedPrice = 11_480.0, annualVolatility = 0.22, upstoxKey = "NSE_EQ|INE585B01010"),
        StockInstrument("TATAMOTORS", "Tata Motors", "TATAMOTORS.NS", "NSE", "Auto", seedPrice = 796.0, annualVolatility = 0.31, upstoxKey = "NSE_EQ|INE155A01022"),
        StockInstrument("SUNPHARMA", "Sun Pharma", "SUNPHARMA.NS", "NSE", "Pharma", seedPrice = 1_845.0, annualVolatility = 0.21, upstoxKey = "NSE_EQ|INE044A01036")
    )

    @Volatile
    private var customInstruments: List<StockInstrument> = emptyList()

    val builtInAll: List<StockInstrument> = indices + equities

    val all: List<StockInstrument>
        get() = builtInAll + customInstruments

    val allEquities: List<StockInstrument>
        get() = equities + customInstruments

    val defaultWatchlist: Set<String> = setOf(
        "RELIANCE", "TCS", "HDFCBANK", "INFY", "ICICIBANK", "SBIN", "TATAMOTORS", "LT"
    )

    fun registerCustomSymbols(items: List<StockInstrument>) {
        val builtInKeys = builtInAll.map { it.symbol.uppercase() }.toSet()
        customInstruments = items.filter { it.symbol.uppercase() !in builtInKeys }
    }

    /**
     * Normalizes user-entered ticker into a StockInstrument:
     * - "ZOMATO" -> ZOMATO.NS (NSE)
     * - "TATAMOTORS.NS" -> TATAMOTORS.NS (NSE)
     * - "RELIANCE.BO" -> RELIANCE.BO (BSE)
     * - "AAPL" / "US:AAPL" -> AAPL (US)
     */
    fun normalizeCustomTicker(
        rawTicker: String,
        displayName: String,
        exchangeChoice: String,
        sector: String
    ): StockInstrument? {
        val trimmed = rawTicker.trim().uppercase()
        if (trimmed.isBlank()) return null
        val cleaned = trimmed.replace(Regex("[^A-Z0-9.^=-]"), "")
        if (cleaned.isBlank()) return null

        val yahooTicker: String
        val symbol: String
        val exchange: String
        val currency: String

        when {
            cleaned.endsWith(".NS") -> {
                yahooTicker = cleaned
                symbol = cleaned.removeSuffix(".NS")
                exchange = "NSE"
                currency = "INR"
            }
            cleaned.endsWith(".BO") -> {
                yahooTicker = cleaned
                symbol = cleaned.removeSuffix(".BO") + ".BO"
                exchange = "BSE"
                currency = "INR"
            }
            cleaned.startsWith("^") -> {
                yahooTicker = cleaned
                symbol = cleaned
                exchange = exchangeChoice.ifBlank { "INDEX" }
                currency = if (exchange == "NSE" || exchange == "BSE") "INR" else "USD"
            }
            exchangeChoice == "US" -> {
                yahooTicker = cleaned
                symbol = cleaned
                exchange = "US"
                currency = "USD"
            }
            exchangeChoice == "BSE" -> {
                yahooTicker = "$cleaned.BO"
                symbol = "$cleaned.BO"
                exchange = "BSE"
                currency = "INR"
            }
            else -> {
                yahooTicker = "$cleaned.NS"
                symbol = cleaned
                exchange = "NSE"
                currency = "INR"
            }
        }

        val finalName = displayName.trim().ifBlank { symbol }
        val finalSector = sector.trim().ifBlank { "Custom" }
        return StockInstrument(
            symbol = symbol,
            displayName = finalName,
            yahooTicker = yahooTicker,
            exchange = exchange,
            sector = finalSector,
            isIndex = cleaned.startsWith("^"),
            currency = currency,
            seedPrice = 100.0,
            annualVolatility = 0.25,
            upstoxKey = ""
        )
    }

    fun isCustom(symbol: String): Boolean =
        customInstruments.any { it.symbol.equals(symbol, ignoreCase = true) }

    fun find(symbol: String): StockInstrument? = all.firstOrNull {
        it.symbol.equals(symbol, ignoreCase = true) ||
            it.yahooTicker.equals(symbol, ignoreCase = true)
    }

    fun shortSymbol(symbol: String): String = when (symbol) {
        "^NSEI" -> "NIFTY 50"
        "^NSEBANK" -> "BANK NIFTY"
        "^CNXIT" -> "NIFTY IT"
        else -> symbol
    }
}

