package com.example.domain

enum class DataSourceMode(val label: String, val badge: String, val isSynthetic: Boolean) {
    LIVE_DELAYED("Live Poll (Yahoo NSE 1m/LTP)", "LIVE 1M", false),
    UPSTOX_LIVE("Upstox Real-Time NSE API", "UPSTOX LIVE", false),
    BROKER_WS("Custom Broker WebSocket (wss://)", "WS LIVE", false),
    HISTORICAL_CACHE("Local Historical Cache", "CACHED", false),
    SYNTHETIC_DEMO("Demo Mode (Synthetic Data)", "DEMO·SYNTH", true)
}

enum class ConnectionState(val label: String) {
    CONNECTED("Connected"),
    CONNECTING("Connecting"),
    DEGRADED("Stale Data"),
    DISCONNECTED("Disconnected"),
    SYNTHETIC("Synthetic Demo")
}

enum class CandleInterval(val label: String, val yahooInterval: String, val yahooRange: String, val durationMillis: Long) {
    M5("5m", "5m", "5d", 5 * 60_000L),
    M15("15m", "15m", "1mo", 15 * 60_000L),
    M30("30m", "30m", "1mo", 30 * 60_000L),
    H1("1h", "60m", "3mo", 60 * 60_000L),
    D1("1D", "1d", "2y", 24 * 60 * 60_000L)
}

enum class PredictionHorizon(val label: String, val barsAheadDefault: Int, val durationMillis: Long) {
    M5("5 Min", 1, 5 * 60_000L),
    M15("15 Min", 3, 15 * 60_000L),
    M30("30 Min", 6, 30 * 60_000L),
    H1("1 Hour", 4, 60 * 60_000L),
    NEXT_SESSION("Next Session", 1, 24 * 60 * 60_000L)
}

enum class PredictionClass(val label: String, val shortLabel: String, val ordinalScore: Int) {
    STRONG_BEARISH("Strong Bearish", "S.BEAR", -2),
    BEARISH("Bearish", "BEAR", -1),
    NEUTRAL("Neutral", "NEUT", 0),
    BULLISH("Bullish", "BULL", 1),
    STRONG_BULLISH("Strong Bullish", "S.BULL", 2);

    val isBullish: Boolean get() = this == BULLISH || this == STRONG_BULLISH
    val isBearish: Boolean get() = this == BEARISH || this == STRONG_BEARISH
}

enum class SignalAction(val label: String) {
    BUY("BUY"),
    SELL("SELL"),
    HOLD("HOLD"),
    EXIT("EXIT"),
    NO_TRADE("NO TRADE")
}

enum class MarketRegime(val label: String, val shortLabel: String, val guidance: String) {
    STRONG_UPTREND("Strong Uptrend", "UPTREND", "Favor pullback entries and trend continuation."),
    STRONG_DOWNTREND("Strong Downtrend", "DOWNTREND", "Favor defensive stance or breakdown setups."),
    SIDEWAYS("Sideways Range", "SIDEWAYS", "Avoid aggressive breakouts; require strict R:R."),
    HIGH_VOLATILITY("High Volatility", "HIGH VOL", "Reduce position sizing; widen ATR stops."),
    LOW_VOLATILITY("Low Volatility", "LOW VOL", "Watch for volatility squeeze breakouts."),
    UNCERTAIN("Uncertain Regime", "UNCERTAIN", "Require stronger multi-model agreement.")
}

enum class OrderSide { BUY, SELL }
enum class OrderType { MARKET, LIMIT }
enum class OrderStatus { FILLED, PENDING, CANCELLED, REJECTED }
enum class BacktestStrategy(val label: String, val description: String) {
    AI_ENSEMBLE("AI Ensemble", "Uses causal ML ensemble predictions with ATR risk controls."),
    EMA_TREND("EMA 9/21 Cross", "Trend-following crossover gated by SMA 50 slope."),
    RSI_BB_MEAN_REV("RSI + BB Mean Rev", "Buys oversold lower band snaps, exits at midline."),
    BREAKOUT_ATR("Volatility Breakout", "20-bar high/low breakout with relative volume confirmation.")
}

data class Candle(
    val symbol: String,
    val interval: CandleInterval,
    val timestampUtc: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Long,
    val isSynthetic: Boolean = false
)

data class QuoteSnapshot(
    val symbol: String,
    val name: String,
    val sector: String,
    val isIndex: Boolean,
    val price: Double,
    val previousClose: Double,
    val open: Double,
    val dayHigh: Double,
    val dayLow: Double,
    val volume: Long,
    val updatedAtUtc: Long,
    val sourceMode: DataSourceMode,
    val isStale: Boolean,
    val predictedClass: PredictionClass = PredictionClass.NEUTRAL,
    val confidence: Double = 0.0,
    val latestSignal: SignalAction = SignalAction.NO_TRADE,
    val sparkline: List<Double> = emptyList()
) {
    val change: Double get() = price - previousClose
    val changePct: Double get() = if (previousClose > 0) (change / previousClose) * 100.0 else 0.0
}

data class IndicatorSnapshot(
    val timestampUtc: Long,
    val sma20: Double,
    val sma50: Double,
    val sma100: Double,
    val sma200: Double,
    val ema9: Double,
    val ema21: Double,
    val ema50: Double,
    val rsi14: Double,
    val macdLine: Double,
    val macdSignal: Double,
    val macdHist: Double,
    val stochRsiK: Double,
    val stochRsiD: Double,
    val roc10: Double,
    val bbUpper: Double,
    val bbMiddle: Double,
    val bbLower: Double,
    val bbPercentB: Double,
    val bbBandwidth: Double,
    val atr14: Double,
    val historicalVol20: Double,
    val vwap: Double,
    val obv: Double,
    val volumeMa20: Double,
    val relativeVolume: Double,
    val supportLevel: Double,
    val resistanceLevel: Double,
    val trendStrength: Double,
    val breakoutSignal: String,
    val candlePatterns: List<String>,
    val regime: MarketRegime
)

data class IndicatorSeries(
    val timestamps: List<Long>,
    val ema9: List<Double>,
    val ema21: List<Double>,
    val sma50: List<Double>,
    val bbUpper: List<Double>,
    val bbLower: List<Double>,
    val vwap: List<Double>,
    val latest: IndicatorSnapshot
)

data class ModelOutput(
    val modelId: String,
    val modelName: String,
    val modelVersion: String,
    val probabilities: DoubleArray, // length 5 matching PredictionClass.entries
    val predictedClass: PredictionClass,
    val confidence: Double,
    val expectedReturnPct: Double
)

data class FeatureImportance(
    val featureName: String,
    val weight: Double
)

data class CalibrationBucket(
    val label: String,
    val avgPredictedProb: Double,
    val observedAccuracy: Double,
    val count: Int
)

data class WalkForwardFold(
    val foldIndex: Int,
    val trainSize: Int,
    val testSize: Int,
    val accuracy: Double,
    val macroF1: Double,
    val brierScore: Double
)

data class ModelMetrics(
    val modelId: String,
    val modelName: String,
    val accuracy: Double,
    val precisionMacro: Double,
    val recallMacro: Double,
    val f1Macro: Double,
    val brierScore: Double,
    val logLoss: Double,
    val sampleCount: Int,
    val confusionMatrix: List<List<Int>> // 5x5 actual x predicted
)

data class EnsemblePrediction(
    val symbol: String,
    val interval: CandleInterval,
    val horizon: PredictionHorizon,
    val timestampUtc: Long,
    val referencePrice: Double,
    val probabilities: List<Double>,
    val predictedClass: PredictionClass,
    val calibratedConfidence: Double,
    val expectedReturnPct: Double,
    val modelAgreement: Double,
    val modelOutputs: List<ModelOutput>,
    val featureImportances: List<FeatureImportance>,
    val modelVersion: String,
    val isStale: Boolean,
    val isSynthetic: Boolean,
    val regime: MarketRegime
)

data class TradingSignal(
    val id: String,
    val symbol: String,
    val action: SignalAction,
    val referencePrice: Double,
    val predictedClass: PredictionClass,
    val horizon: PredictionHorizon,
    val entryLow: Double,
    val entryHigh: Double,
    val stopLoss: Double,
    val target1: Double,
    val target2: Double,
    val riskRewardRatio: Double,
    val confidence: Double,
    val modelAgreement: Double,
    val probabilities: List<Double>,
    val technicalSummary: String,
    val explanation: String,
    val regime: MarketRegime,
    val generatedAtUtc: Long,
    val expiresAtUtc: Long,
    val validityStatus: String,
    val isStale: Boolean,
    val isSynthetic: Boolean,
    val outcomePrice: Double? = null,
    val outcomeClass: PredictionClass? = null,
    val isCorrect: Boolean? = null
)

data class EvaluationSummary(
    val symbol: String,
    val trainedAtUtc: Long,
    val modelVersion: String,
    val trainSamples: Int,
    val validationSamples: Int,
    val testSamples: Int,
    val purgeGapBars: Int,
    val models: List<ModelMetrics>,
    val calibrationBuckets: List<CalibrationBucket>,
    val walkForwardFolds: List<WalkForwardFold>,
    val featureImportances: List<FeatureImportance>
)

data class BacktestConfig(
    val symbol: String,
    val strategy: BacktestStrategy,
    val interval: CandleInterval,
    val initialCapital: Double = 10_00_000.0,
    val positionSizePct: Double = 0.25,
    val stopLossAtrMult: Double = 1.8,
    val takeProfitAtrMult: Double = 3.0,
    val feeBps: Double = 12.0, // combined brokerage + STT + GST + stamp approx one-way
    val slippageBps: Double = 5.0
)

data class BacktestTrade(
    val entryTimeUtc: Long,
    val exitTimeUtc: Long,
    val side: OrderSide,
    val entryPrice: Double,
    val exitPrice: Double,
    val quantity: Int,
    val netPnl: Double,
    val returnPct: Double,
    val holdingBars: Int,
    val exitReason: String
)

data class EquityPoint(
    val timestampUtc: Long,
    val strategyEquity: Double,
    val benchmarkEquity: Double
)

data class BacktestResult(
    val runId: String,
    val config: BacktestConfig,
    val executedAtUtc: Long,
    val totalReturnPct: Double,
    val annualizedReturnPct: Double,
    val benchmarkReturnPct: Double,
    val winRatePct: Double,
    val lossRatePct: Double,
    val profitFactor: Double,
    val maxDrawdownPct: Double,
    val sharpeRatio: Double,
    val sortinoRatio: Double,
    val avgWinInr: Double,
    val avgLossInr: Double,
    val tradeCount: Int,
    val avgHoldingBars: Double,
    val trades: List<BacktestTrade>,
    val equityCurve: List<EquityPoint>,
    val isSynthetic: Boolean
)

enum class SentimentLabel(val label: String) {
    POSITIVE("POSITIVE"),
    NEUTRAL("NEUTRAL"),
    NEGATIVE("NEGATIVE")
}

data class NewsArticleItem(
    val id: String,
    val symbol: String,
    val title: String,
    val source: String,
    val publishedAtUtc: Long,
    val url: String,
    val sentiment: SentimentLabel,
    val sentimentScore: Double
)

sealed class NewsFeedState {
    data object Idle : NewsFeedState()
    data object Loading : NewsFeedState()
    data class Loaded(val articles: List<NewsArticleItem>, val fetchedAtUtc: Long) : NewsFeedState()
    data class Unavailable(val reason: String) : NewsFeedState()
}

data class LedgerStats(
    val totalRecorded: Int,
    val evaluatedCount: Int,
    val pendingCount: Int,
    val overallAccuracyPct: Double,
    val bySymbol: Map<String, Double>,
    val byHorizon: Map<String, Double>,
    val byRegime: Map<String, Double>
)

data class MarketBreadth(
    val advancing: Int,
    val declining: Int,
    val unchanged: Int
)

data class SettingsState(
    val dataSourceMode: DataSourceMode = DataSourceMode.LIVE_DELAYED,
    val brokerWsUrl: String = "",
    val hasBrokerToken: Boolean = false,
    val hasNewsKey: Boolean = false,
    val hasTelegramToken: Boolean = false,
    val telegramChatId: String = "",
    val confidenceThreshold: Double = 0.42,
    val minRiskReward: Double = 1.5,
    val defaultHorizon: PredictionHorizon = PredictionHorizon.H1,
    val defaultInterval: CandleInterval = CandleInterval.M15,
    val initialPaperCapital: Double = 10_00_000.0,
    val maxRiskPerTradePct: Double = 2.0,
    val slippageBps: Double = 5.0,
    val watchlist: Set<String> = emptySet(),
    val notifySignals: Boolean = true,
    val notifyStopTarget: Boolean = true,
    val notifyDisconnect: Boolean = true,
    val notifyMacroAlerts: Boolean = true
)

data class SymbolAnalysisSummary(
    val symbol: String,
    val displayName: String,
    val price: Double,
    val regime: String,
    val predictedClass: String,
    val confidencePct: Double,
    val agreementPct: Double,
    val signalAction: String,
    val technicalSummary: String
)

data class MacroIndicatorQuote(
    val key: String,
    val label: String,
    val price: Double,
    val changePct: Double,
    val unitPrefix: String = "",
    val decimals: Int = 2,
    val invertRiskColor: Boolean = false,
    val updatedAtUtc: Long = 0L
)

data class SectorSummary(
    val sector: String,
    val avgChangePct: Double,
    val count: Int,
    val bullishCount: Int
)

data class CopilotMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val timestampUtc: Long,
    val isError: Boolean = false,
    val isStreaming: Boolean = false
)

data class RiskSizingResult(
    val maxLossBudgetInr: Double,
    val riskPerShareInr: Double,
    val recommendedQty: Int,
    val notionalValueInr: Double,
    val riskRewardRatio: Double?
)


