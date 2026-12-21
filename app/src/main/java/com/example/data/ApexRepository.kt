package com.example.data

import com.example.ai.MacroWorldAiEngine
import com.example.ai.MacroWorldAnalysis
import com.example.core.MarketTime
import com.example.core.StockInstrument
import com.example.core.SymbolRegistry
import com.example.data.alerts.AlertDispatcher
import com.example.data.local.ApexDao
import com.example.data.local.BacktestRunEntity
import com.example.data.local.CandleEntity
import com.example.data.local.CustomSymbolEntity
import com.example.data.local.MacroBriefingEntity
import com.example.data.local.NotificationEntity
import com.example.data.local.PredictionEntity
import com.example.data.local.SettingsStore
import com.example.data.local.SignalEntity
import com.example.data.local.SystemLogEntity
import com.example.data.market.BrokerWebSocketAdapter
import com.example.data.market.BrokerWebSocketClient
import com.example.data.market.CandleValidator
import com.example.data.market.GlobalMacroClient
import com.example.data.market.LiveTickQuote
import com.example.data.market.MarketDataProvider
import com.example.data.market.SyntheticDemoProvider
import com.example.data.market.UpstoxLiveClient
import com.example.data.market.YahooDelayedProvider
import com.example.data.news.NewsSentimentService
import com.example.domain.BacktestConfig
import com.example.domain.BacktestResult
import com.example.domain.BacktestStrategy
import com.example.domain.Candle
import com.example.domain.CandleInterval
import com.example.domain.ConnectionState
import com.example.domain.DataSourceMode
import com.example.domain.EnsemblePrediction
import com.example.domain.EvaluationSummary
import com.example.domain.IndicatorSeries
import com.example.domain.LedgerStats
import com.example.domain.MacroIndicatorQuote
import com.example.domain.NewsFeedState
import com.example.domain.PredictionClass
import com.example.domain.PredictionHorizon
import com.example.domain.QuoteSnapshot
import com.example.domain.SettingsState
import com.example.domain.SignalAction
import com.example.domain.TradingSignal
import com.example.quant.BacktestEngine
import com.example.quant.PredictionEngine
import com.example.quant.SignalEngine
import com.example.quant.TechnicalAnalysisEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

data class SymbolAnalysisBundle(
    val instrument: StockInstrument,
    val candles: List<Candle>,
    val indicators: IndicatorSeries,
    val prediction: EnsemblePrediction,
    val evaluation: EvaluationSummary,
    val signal: TradingSignal,
    val oosProbs: Array<DoubleArray>
)

data class MarketRefreshResult(
    val quotes: List<QuoteSnapshot>,
    val connectionState: ConnectionState,
    val activeMode: DataSourceMode,
    val lastUpdatedUtc: Long,
    val feedLatencyMs: Long,
    val quoteSourceLabel: String,
    val errorMessage: String?,
    val analyses: Map<String, SymbolAnalysisBundle>
)

data class FastQuoteBatchResult(
    val ticks: List<LiveTickQuote>,
    val avgLatencyMs: Long,
    val sourceLabel: String,
    val errorMessage: String?
)

/**
 * Unified repository coordinating Yahoo fast 1m/LTP polling, authorized Upstox real-time API,
 * real OkHttp WebSocket streaming, explicit Synthetic Demo mode, Room persistence,
 * ML prediction & ledger evaluation, signal generation, backtesting, paper trading, and news.
 */
class ApexRepository(
    val dao: ApexDao,
    val settingsStore: SettingsStore,
    private val alertDispatcher: AlertDispatcher? = null
) {
    private val yahooProvider = YahooDelayedProvider()
    private val globalMacroClient = GlobalMacroClient()
    private val upstoxClient = UpstoxLiveClient()
    private val wsClient = BrokerWebSocketClient()
    private val demoProvider = SyntheticDemoProvider()
    private val predictionEngine = PredictionEngine()
    val paperTrading = PaperTradingEngine(dao) { title, body ->
        dispatchExternalAlert(title, body)
    }
    private val newsService = NewsSentimentService()

    private val cachedBundles = ConcurrentHashMap<String, SymbolAnalysisBundle>()
    private val latestQuotes = ConcurrentHashMap<String, QuoteSnapshot>()

    @Volatile
    private var latestSettings: SettingsState = SettingsState()

    fun updateCachedSettings(settings: SettingsState) {
        latestSettings = settings
    }

    suspend fun fetchGlobalMacroQuotes(): List<MacroIndicatorQuote> = withContext(Dispatchers.IO) {
        globalMacroClient.fetchAll()
    }

    suspend fun loadAndRegisterCustomSymbols() = withContext(Dispatchers.IO) {
        val entities = dao.getCustomSymbols()
        SymbolRegistry.registerCustomSymbols(
            entities.map {
                StockInstrument(
                    symbol = it.symbol,
                    displayName = it.displayName,
                    yahooTicker = it.yahooTicker,
                    exchange = it.exchange,
                    sector = it.sector,
                    isIndex = it.isIndex,
                    currency = it.currency,
                    seedPrice = 100.0,
                    annualVolatility = 0.25,
                    upstoxKey = ""
                )
            }
        )
    }

    suspend fun addCustomSymbol(
        rawTicker: String,
        displayName: String,
        exchangeChoice: String,
        sector: String
    ): Result<StockInstrument> = withContext(Dispatchers.IO) {
        runCatching {
            val inst = SymbolRegistry.normalizeCustomTicker(rawTicker, displayName, exchangeChoice, sector)
                ?: error("Enter a valid ticker symbol (e.g., ZOMATO, TATAPOWER, AAPL, NIFTYBEES).")
            if (SymbolRegistry.builtInAll.any { it.symbol.equals(inst.symbol, ignoreCase = true) }) {
                error("${inst.symbol} is already included in the built-in watchlist.")
            }
            // Verify live quote resolves on Yahoo before saving so dead tickers aren't added silently
            yahooProvider.fetchLiveQuote(inst).getOrThrow()
            dao.upsertCustomSymbol(
                CustomSymbolEntity(
                    symbol = inst.symbol,
                    displayName = inst.displayName,
                    yahooTicker = inst.yahooTicker,
                    exchange = inst.exchange,
                    sector = inst.sector,
                    currency = inst.currency,
                    isIndex = inst.isIndex,
                    addedAtUtc = MarketTime.nowUtcMillis()
                )
            )
            loadAndRegisterCustomSymbols()
            settingsStore.toggleWatchlist(inst.symbol)
            inst
        }
    }

    suspend fun removeCustomSymbol(symbol: String) = withContext(Dispatchers.IO) {
        dao.deleteCustomSymbol(symbol)
        cachedBundles.remove(symbol)
        latestQuotes.remove(symbol)
        loadAndRegisterCustomSymbols()
    }

    suspend fun saveMacroBriefing(analysis: MacroWorldAnalysis) = withContext(Dispatchers.IO) {
        dao.insertMacroBriefing(
            MacroBriefingEntity(
                generatedAtUtc = analysis.generatedAtUtc,
                globalBias = analysis.globalBias,
                macroImpactScore = analysis.macroImpactScore,
                niftyShortTermTilt = analysis.niftyShortTermTilt,
                executiveSummary = analysis.executiveSummary,
                driversJson = MacroWorldAiEngine.driversToJson(analysis.drivers),
                keyRisksJson = MacroWorldAiEngine.risksToJson(analysis.keyRisks),
                combinedSignalGuidance = analysis.combinedSignalGuidance,
                sourceHeadlinesCount = analysis.sourceHeadlinesCount
            )
        )
        if (analysis.globalBias == "RISK_OFF" && latestSettings.notifyMacroAlerts) {
            val title = "Macro Alert: RISK-OFF (${analysis.macroImpactScore})"
            val body = "NIFTY tilt: ${analysis.niftyShortTermTilt}. ${analysis.executiveSummary}"
            dao.insertNotification(
                NotificationEntity(
                    timestampUtc = analysis.generatedAtUtc,
                    title = title,
                    body = body,
                    category = "MACRO",
                    symbol = "^NSEI"
                )
            )
            dispatchExternalAlert(title, body)
        }
    }

    suspend fun sendTestTelegramAlert(): Result<String> {
        val (token, chatId) = settingsStore.getTelegramCredentials()
        val dispatcher = alertDispatcher
            ?: return Result.failure(IllegalStateException("Alert dispatcher unavailable."))
        return dispatcher.sendTelegramMessage(
            token,
            chatId,
            "Apex Trader AI test alert succeeded at ${MarketTime.formatIstFull(MarketTime.nowUtcMillis())}."
        )
    }

    suspend fun dispatchExternalAlert(title: String, body: String) {
        val dispatcher = alertDispatcher ?: return
        dispatcher.postLocalNotification(title, body)
        val (token, chatId) = settingsStore.getTelegramCredentials()
        if (!token.isNullOrBlank() && chatId.isNotBlank()) {
            dispatcher.sendTelegramMessage(token, chatId, "[$title]\n$body")
        }
    }

    private fun providerFor(mode: DataSourceMode): MarketDataProvider = when (mode) {
        DataSourceMode.LIVE_DELAYED, DataSourceMode.UPSTOX_LIVE -> yahooProvider
        DataSourceMode.BROKER_WS -> yahooProvider // historical candles use Yahoo; live ticks stream via BrokerWebSocketClient
        DataSourceMode.SYNTHETIC_DEMO -> demoProvider
        DataSourceMode.HISTORICAL_CACHE -> yahooProvider
    }

    /**
     * Ultra-fast lightweight live quote refresh (zero ML retraining overhead):
     * - UPSTOX_LIVE: single batch call to api.upstox.com/v2/market-quote/quotes using user's Bearer token
     * - LIVE_DELAYED / BROKER_WS fallback: parallel 1m regularMarketPrice poll with query1/query2 failover
     * - SYNTHETIC_DEMO: explicitly labelled synthetic tick step
     */
    suspend fun pollLiveQuotes(settings: SettingsState): FastQuoteBatchResult = withContext(Dispatchers.IO) {
        latestSettings = settings
        when (settings.dataSourceMode) {
            DataSourceMode.UPSTOX_LIVE -> {
                val token = settingsStore.getBrokerToken()
                if (token.isNullOrBlank()) {
                    return@withContext FastQuoteBatchResult(
                        emptyList(),
                        0L,
                        "Upstox (Token Missing)",
                        "Paste your Upstox API Bearer token in Settings -> API Credentials to stream live NSE quotes."
                    )
                }
                val res = upstoxClient.fetchBatchQuotes(SymbolRegistry.all, token)
                res.fold(
                    onSuccess = { ticks ->
                        val avgLat = if (ticks.isNotEmpty()) ticks.map { it.latencyMs }.average().toLong() else 0L
                        paperTrading.evaluateMonitors(ticks.associate { it.symbol to it.ltp }, settings.slippageBps, settings.notifyStopTarget)
                        FastQuoteBatchResult(ticks, avgLat, "Upstox Live API", null)
                    },
                    onFailure = { e ->
                        FastQuoteBatchResult(emptyList(), 0L, "Upstox Error", e.message ?: "Upstox API failed")
                    }
                )
            }
            DataSourceMode.LIVE_DELAYED -> {
                val ticks = coroutineScope {
                    SymbolRegistry.all.map { inst ->
                        async { yahooProvider.fetchLiveQuote(inst).getOrNull() }
                    }.awaitAll().filterNotNull()
                }
                if (ticks.isEmpty()) {
                    FastQuoteBatchResult(emptyList(), 0L, "Yahoo Offline", "Unable to reach Yahoo Finance NSE quote servers.")
                } else {
                    val avgLat = ticks.map { it.latencyMs }.average().toLong()
                    paperTrading.evaluateMonitors(ticks.associate { it.symbol to it.ltp }, settings.slippageBps, settings.notifyStopTarget)
                    FastQuoteBatchResult(ticks, avgLat, "Yahoo 1m LTP", null)
                }
            }
            DataSourceMode.SYNTHETIC_DEMO -> {
                demoProvider.advanceTick()
                val ticks = SymbolRegistry.all.mapNotNull { inst ->
                    val existing = latestQuotes[inst.symbol] ?: return@mapNotNull null
                    val shock = (kotlin.random.Random.nextDouble() - 0.5) * (inst.annualVolatility / 80.0)
                    val nextPrice = (existing.price * (1.0 + shock)).coerceAtLeast(1.0)
                    LiveTickQuote(
                        symbol = inst.symbol,
                        ltp = nextPrice,
                        previousClose = existing.previousClose,
                        open = existing.open,
                        dayHigh = maxOf(existing.dayHigh, nextPrice),
                        dayLow = minOf(existing.dayLow, nextPrice),
                        volume = existing.volume + kotlin.random.Random.nextLong(200L, 4500L),
                        timestampUtc = MarketTime.nowUtcMillis(),
                        latencyMs = 1L,
                        sourceLabel = "DEMO·SYNTH"
                    )
                }
                if (ticks.isNotEmpty()) {
                    paperTrading.evaluateMonitors(ticks.associate { it.symbol to it.ltp }, settings.slippageBps, settings.notifyStopTarget)
                }
                FastQuoteBatchResult(ticks, 1L, "DEMO·SYNTH", null)
            }
            else -> FastQuoteBatchResult(emptyList(), 0L, settings.dataSourceMode.badge, null)
        }
    }

    suspend fun connectBrokerWebSocket(
        wsUrl: String,
        onTick: (LiveTickQuote) -> Unit,
        onStateChange: (connected: Boolean, message: String) -> Unit
    ) {
        val token = settingsStore.getBrokerToken()
        if (wsUrl.isBlank() || !wsUrl.startsWith("ws")) {
            onStateChange(false, "Enter a valid wss:// WebSocket URL in Settings.")
            return
        }
        wsClient.connect(wsUrl, token, onTick, onStateChange)
    }

    fun disconnectBrokerWebSocket() {
        wsClient.disconnect()
    }

    suspend fun evaluateLiveTickMonitors(ticks: Map<String, Double>, settings: SettingsState) {
        paperTrading.evaluateMonitors(ticks, settings.slippageBps, settings.notifyStopTarget)
    }

    suspend fun refreshUniverse(
        settings: SettingsState,
        advanceDemoTick: Boolean = false
    ): MarketRefreshResult = withContext(Dispatchers.IO) {
        latestSettings = settings
        paperTrading.ensureAccount(settings.initialPaperCapital)

        val mode = settings.dataSourceMode
        if (mode == DataSourceMode.SYNTHETIC_DEMO && advanceDemoTick) {
            demoProvider.advanceTick()
        }

        val interval = settings.defaultInterval
        val horizon = settings.defaultHorizon
        val nowUtc = MarketTime.nowUtcMillis()

        val instruments = SymbolRegistry.all
        val fetched = mutableListOf<QuoteSnapshot>()
        val freshBundles = mutableMapOf<String, SymbolAnalysisBundle>()
        var successCount = 0
        var lastError: String? = null
        var anyStale = false
        var avgLatencyMs = 0L
        var quoteSourceLabel = mode.badge

        // Optional real-time Upstox batch quotes overlay when configured
        val upstoxTicks: Map<String, LiveTickQuote> = if (mode == DataSourceMode.UPSTOX_LIVE) {
            val token = settingsStore.getBrokerToken()
            if (token.isNullOrBlank()) {
                lastError = "Upstox access token missing. Paste Bearer token in Settings."
                emptyMap()
            } else {
                upstoxClient.fetchBatchQuotes(instruments, token).fold(
                    onSuccess = { list ->
                        avgLatencyMs = if (list.isNotEmpty()) list.map { it.latencyMs }.average().toLong() else 0L
                        quoteSourceLabel = "Upstox Live API"
                        list.associateBy { it.symbol }
                    },
                    onFailure = { e ->
                        lastError = e.message
                        emptyMap()
                    }
                )
            }
        } else emptyMap()

        val provider = providerFor(mode)
        val results = coroutineScope {
            instruments.map { inst ->
                async { inst to loadInstrumentData(inst, interval, mode, provider) }
            }.awaitAll()
        }

        val openPositions = dao.getPositions().associateBy { it.symbol }

        for ((inst, res) in results) {
            val (rawCandles, prevClose, err) = res
            if (err != null) lastError = err
            if (rawCandles.isEmpty()) continue
            successCount++

            // If real-time Upstox quote exists, synchronize active candle close/high/low/time to true exchange LTP
            val uTick = upstoxTicks[inst.symbol]
            val candles = if (uTick != null) {
                rawCandles.toMutableList().apply {
                    val last = last()
                    this[lastIndex] = last.copy(
                        close = uTick.ltp,
                        high = maxOf(last.high, uTick.ltp),
                        low = minOf(last.low, uTick.ltp),
                        volume = uTick.volume ?: last.volume,
                        timestampUtc = maxOf(last.timestampUtc, uTick.timestampUtc),
                        isSynthetic = false
                    )
                }
            } else rawCandles

            val lastCandle = candles.last()
            val isStale = if (lastCandle.isSynthetic) false else CandleValidator.isStale(lastCandle.timestampUtc, interval, nowUtc)
            if (isStale) anyStale = true

            val prev = uTick?.previousClose ?: prevClose ?: if (candles.size >= 2) candles[candles.size - 2].close else lastCandle.open
            val recentSlice = candles.takeLast(20)
            val dayHigh = uTick?.dayHigh ?: recentSlice.maxOf { it.high }
            val dayLow = uTick?.dayLow ?: recentSlice.minOf { it.low }

            var predClass = PredictionClass.NEUTRAL
            var conf = 0.0
            var sigAction = SignalAction.NO_TRADE

            val shouldTrainFull = inst.isIndex || inst.symbol in settings.watchlist || cachedBundles[inst.symbol] == null
            val bundle = if (shouldTrainFull && candles.size >= 85) {
                runCatching {
                    val indicators = TechnicalAnalysisEngine.computeSeries(candles)
                    val trained = predictionEngine.trainAndPredict(inst.symbol, candles, interval, horizon)
                    val pred = trained.latestPrediction.copy(isStale = isStale)
                    val sig = SignalEngine.generateSignal(
                        prediction = pred,
                        indicators = indicators.latest,
                        confidenceThreshold = settings.confidenceThreshold,
                        minRiskReward = settings.minRiskReward,
                        hasOpenPosition = inst.symbol in openPositions
                    )
                    recordPredictionAndSignal(pred, sig)
                    SymbolAnalysisBundle(inst, candles, indicators, pred, trained.evaluation, sig, trained.historicalSignals)
                }.getOrNull()
            } else {
                cachedBundles[inst.symbol]
            }

            if (bundle != null) {
                cachedBundles[inst.symbol] = bundle
                freshBundles[inst.symbol] = bundle
                predClass = bundle.prediction.predictedClass
                conf = bundle.prediction.calibratedConfidence
                sigAction = bundle.signal.action
            }

            evaluatePendingPredictionsForSymbol(inst.symbol, candles)

            val snap = QuoteSnapshot(
                symbol = inst.symbol,
                name = inst.displayName,
                sector = inst.sector,
                isIndex = inst.isIndex,
                price = lastCandle.close,
                previousClose = prev,
                open = uTick?.open ?: candles.takeLast(20).firstOrNull()?.open ?: lastCandle.open,
                dayHigh = dayHigh,
                dayLow = dayLow,
                volume = uTick?.volume ?: lastCandle.volume,
                updatedAtUtc = lastCandle.timestampUtc,
                sourceMode = if (lastCandle.isSynthetic) DataSourceMode.SYNTHETIC_DEMO else mode,
                isStale = isStale,
                predictedClass = predClass,
                confidence = conf,
                latestSignal = sigAction,
                sparkline = candles.takeLast(24).map { it.close }
            )
            fetched.add(snap)
            latestQuotes[inst.symbol] = snap
        }

        val ltpMap = fetched.associate { it.symbol to it.price }
        paperTrading.evaluateMonitors(ltpMap, settings.slippageBps, settings.notifyStopTarget)

        val connectionState = when {
            mode == DataSourceMode.SYNTHETIC_DEMO && successCount > 0 -> ConnectionState.SYNTHETIC
            mode == DataSourceMode.UPSTOX_LIVE && upstoxTicks.isEmpty() -> ConnectionState.DISCONNECTED
            successCount == 0 -> ConnectionState.DISCONNECTED
            anyStale -> ConnectionState.DEGRADED
            else -> ConnectionState.CONNECTED
        }

        if (connectionState == ConnectionState.DISCONNECTED && settings.notifyDisconnect) {
            dao.insertLog(
                SystemLogEntity(
                    timestampUtc = nowUtc,
                    level = "ERROR",
                    component = "DATA",
                    message = "Provider ${mode.label} disconnected: ${lastError ?: "No symbols fetched"}"
                )
            )
        } else if (successCount > 0) {
            dao.insertLog(
                SystemLogEntity(
                    timestampUtc = nowUtc,
                    level = "INFO",
                    component = "DATA",
                    message = "Synced $successCount/${instruments.size} symbols via $quoteSourceLabel (${interval.label})"
                )
            )
        }

        MarketRefreshResult(
            quotes = fetched,
            connectionState = connectionState,
            activeMode = mode,
            lastUpdatedUtc = nowUtc,
            feedLatencyMs = avgLatencyMs,
            quoteSourceLabel = quoteSourceLabel,
            errorMessage = if (connectionState == ConnectionState.DISCONNECTED) (lastError ?: "Unable to connect to ${mode.label}") else null,
            analyses = freshBundles
        )
    }

    private data class LoadTriple(val candles: List<Candle>, val prevClose: Double?, val error: String?)

    private suspend fun loadInstrumentData(
        inst: StockInstrument,
        interval: CandleInterval,
        mode: DataSourceMode,
        provider: MarketDataProvider
    ): LoadTriple {
        if (mode == DataSourceMode.HISTORICAL_CACHE) {
            val cached = dao.getCandles(inst.symbol, interval.name).map { it.toDomain(interval) }
            return if (cached.isNotEmpty()) {
                LoadTriple(cached, cached.getOrNull(cached.size - 2)?.close, null)
            } else {
                LoadTriple(emptyList(), null, "No cached candles found for ${inst.symbol}")
            }
        }

        val res = provider.fetchCandles(inst, interval)
        return res.fold(
            onSuccess = { (raw, prev) ->
                val clean = CandleValidator.sanitize(raw)
                if (clean.isNotEmpty()) {
                    dao.insertCandles(clean.takeLast(260).map { it.toEntity() })
                }
                LoadTriple(clean, prev, null)
            },
            onFailure = { e ->
                if (mode != DataSourceMode.SYNTHETIC_DEMO) {
                    val cached = dao.getCandles(inst.symbol, interval.name)
                        .filter { !it.isSynthetic }
                        .map { it.toDomain(interval) }
                    if (cached.size >= 30) {
                        LoadTriple(cached, cached.getOrNull(cached.size - 2)?.close, "Live error (showing cached): ${e.message}")
                    } else {
                        LoadTriple(emptyList(), null, e.message ?: "Provider error")
                    }
                } else {
                    LoadTriple(emptyList(), null, e.message)
                }
            }
        )
    }

    suspend fun analyzeSymbol(
        symbol: String,
        interval: CandleInterval,
        horizon: PredictionHorizon,
        settings: SettingsState
    ): Result<SymbolAnalysisBundle> = withContext(Dispatchers.IO) {
        runCatching {
            val inst = SymbolRegistry.find(symbol) ?: error("Unknown symbol $symbol")
            val provider = providerFor(settings.dataSourceMode)
            val loaded = loadInstrumentData(inst, interval, settings.dataSourceMode, provider)
            if (loaded.candles.size < 85) {
                error(loaded.error ?: "Insufficient candles (${loaded.candles.size}) for $symbol (${interval.label})")
            }
            val indicators = TechnicalAnalysisEngine.computeSeries(loaded.candles)
            val trained = predictionEngine.trainAndPredict(symbol, loaded.candles, interval, horizon)
            val isStale = if (loaded.candles.last().isSynthetic) false else CandleValidator.isStale(loaded.candles.last().timestampUtc, interval)
            val pred = trained.latestPrediction.copy(isStale = isStale)
            val hasPos = dao.getPosition(symbol) != null
            val sig = SignalEngine.generateSignal(
                prediction = pred,
                indicators = indicators.latest,
                confidenceThreshold = settings.confidenceThreshold,
                minRiskReward = settings.minRiskReward,
                hasOpenPosition = hasPos
            )
            recordPredictionAndSignal(pred, sig)
            val bundle = SymbolAnalysisBundle(inst, loaded.candles, indicators, pred, trained.evaluation, sig, trained.historicalSignals)
            cachedBundles[symbol] = bundle
            bundle
        }
    }

    suspend fun runBacktest(config: BacktestConfig, settings: SettingsState): Result<BacktestResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val inst = SymbolRegistry.find(config.symbol) ?: error("Unknown symbol ${config.symbol}")
                val provider = providerFor(settings.dataSourceMode)
                val loaded = loadInstrumentData(inst, config.interval, settings.dataSourceMode, provider)
                val candles = loaded.candles
                if (candles.size < 85) {
                    error(loaded.error ?: "Need at least 85 candles for backtesting ${config.symbol}")
                }
                val oosProbs = if (config.strategy == BacktestStrategy.AI_ENSEMBLE) {
                    predictionEngine.trainAndPredict(
                        config.symbol,
                        candles,
                        config.interval,
                        settings.defaultHorizon
                    ).historicalSignals
                } else null

                val result = BacktestEngine.run(candles, config, oosProbs)
                dao.insertBacktestRun(
                    BacktestRunEntity(
                        id = result.runId,
                        symbol = config.symbol,
                        strategyKey = config.strategy.name,
                        intervalKey = config.interval.name,
                        initialCapital = config.initialCapital,
                        totalReturnPct = result.totalReturnPct,
                        annualizedReturnPct = result.annualizedReturnPct,
                        benchmarkReturnPct = result.benchmarkReturnPct,
                        winRatePct = result.winRatePct,
                        profitFactor = result.profitFactor,
                        maxDrawdownPct = result.maxDrawdownPct,
                        sharpeRatio = result.sharpeRatio,
                        sortinoRatio = result.sortinoRatio,
                        tradeCount = result.tradeCount,
                        isSynthetic = result.isSynthetic,
                        executedAtUtc = result.executedAtUtc
                    )
                )
                result
            }
        }

    suspend fun fetchNews(symbol: String): NewsFeedState {
        val inst = SymbolRegistry.find(symbol) ?: return NewsFeedState.Unavailable("Unknown symbol.")
        return newsService.fetchSymbolNews(inst.symbol, inst.displayName)
    }

    suspend fun fetchGlobalMacroNews(): NewsFeedState = newsService.fetchGlobalMacroHeadlines()


    private suspend fun recordPredictionAndSignal(pred: EnsemblePrediction, sig: TradingSignal) {
        val predId = "${pred.symbol}_${pred.horizon.name}_${pred.timestampUtc}"
        dao.insertPrediction(
            PredictionEntity(
                id = predId,
                symbol = pred.symbol,
                intervalKey = pred.interval.name,
                horizonKey = pred.horizon.name,
                modelId = "ensemble_v1",
                modelVersion = pred.modelVersion,
                predictedClass = pred.predictedClass.name,
                predictedProbability = pred.calibratedConfidence,
                probabilitiesCsv = pred.probabilities.joinToString(","),
                expectedReturnPct = pred.expectedReturnPct,
                modelAgreement = pred.modelAgreement,
                regimeKey = pred.regime.name,
                referencePrice = pred.referencePrice,
                generatedAtUtc = pred.timestampUtc,
                expiresAtUtc = pred.timestampUtc + pred.horizon.durationMillis,
                isSynthetic = pred.isSynthetic
            )
        )

        val latestSig = dao.getLatestSignalForSymbol(sig.symbol)
        if (!SignalEngine.isDuplicate(latestSig?.action, latestSig?.generatedAtUtc, sig)) {
            dao.insertSignal(
                SignalEntity(
                    id = sig.id,
                    symbol = sig.symbol,
                    action = sig.action.name,
                    referencePrice = sig.referencePrice,
                    predictedClass = sig.predictedClass.name,
                    horizonKey = sig.horizon.name,
                    entryLow = sig.entryLow,
                    entryHigh = sig.entryHigh,
                    stopLoss = sig.stopLoss,
                    target1 = sig.target1,
                    target2 = sig.target2,
                    riskRewardRatio = sig.riskRewardRatio,
                    confidence = sig.confidence,
                    modelAgreement = sig.modelAgreement,
                    probabilitiesCsv = sig.probabilities.joinToString(","),
                    technicalSummary = sig.technicalSummary,
                    explanation = sig.explanation,
                    regimeKey = sig.regime.name,
                    generatedAtUtc = sig.generatedAtUtc,
                    expiresAtUtc = sig.expiresAtUtc,
                    validityStatus = sig.validityStatus,
                    isStale = sig.isStale,
                    isSynthetic = sig.isSynthetic
                )
            )
            if (sig.action == SignalAction.BUY || sig.action == SignalAction.SELL || sig.action == SignalAction.EXIT) {
                if (latestSettings.notifySignals) {
                    val title = "${sig.action.label} Signal: ${SymbolRegistry.shortSymbol(sig.symbol)}"
                    val body = "${sig.predictedClass.label} (${String.format("%.1f", sig.confidence * 100)}% cal. prob) · R:R ${String.format("%.2f", sig.riskRewardRatio)}"
                    dao.insertNotification(
                        NotificationEntity(
                            timestampUtc = MarketTime.nowUtcMillis(),
                            title = title,
                            body = body,
                            category = "SIGNAL",
                            symbol = sig.symbol
                        )
                    )
                    dispatchExternalAlert(title, body)
                }
            }
        }
    }

    private suspend fun evaluatePendingPredictionsForSymbol(symbol: String, candles: List<Candle>) {
        val pending = dao.getPendingPredictions().filter { it.symbol == symbol }
        if (pending.isEmpty()) return
        val now = MarketTime.nowUtcMillis()

        for (p in pending) {
            val futureCandle = candles.firstOrNull { it.timestampUtc >= p.expiresAtUtc } ?: continue
            val retPct = ((futureCandle.close - p.referencePrice) / p.referencePrice) * 100.0
            val interval = CandleInterval.entries.firstOrNull { it.name == p.intervalKey } ?: CandleInterval.M15
            val horizon = PredictionHorizon.entries.firstOrNull { it.name == p.horizonKey } ?: PredictionHorizon.H1
            val hBars = PredictionEngine.horizonBars(interval, horizon)
            val (strong, mild) = PredictionEngine.thresholdsForHorizon(interval, hBars)
            val actualClass = PredictionEngine.returnToClass(retPct, strong, mild)
            val predictedClass = PredictionClass.entries.firstOrNull { it.name == p.predictedClass } ?: PredictionClass.NEUTRAL

            val isDirectionCorrect = when {
                predictedClass.isBullish && actualClass.isBullish -> true
                predictedClass.isBearish && actualClass.isBearish -> true
                predictedClass == actualClass -> true
                else -> false
            }

            dao.markPredictionEvaluated(
                id = p.id,
                actualPrice = futureCandle.close,
                actualClass = actualClass.name,
                isCorrect = isDirectionCorrect,
                evaluatedAtUtc = now
            )
        }
    }

    suspend fun computeLedgerStats(): LedgerStats = withContext(Dispatchers.IO) {
        val all = dao.getAllPredictions()
        val evaluated = all.filter { it.evaluated }
        val overall = if (evaluated.isNotEmpty()) {
            evaluated.count { it.isCorrect == true }.toDouble() / evaluated.size * 100.0
        } else 0.0
        val bySymbol = evaluated.groupBy { SymbolRegistry.shortSymbol(it.symbol) }
            .mapValues { (_, list) -> list.count { it.isCorrect == true }.toDouble() / list.size * 100.0 }
        val byHorizon = evaluated.groupBy { it.horizonKey }
            .mapValues { (_, list) -> list.count { it.isCorrect == true }.toDouble() / list.size * 100.0 }
        val byRegime = evaluated.groupBy { it.regimeKey }
            .mapValues { (_, list) -> list.count { it.isCorrect == true }.toDouble() / list.size * 100.0 }

        LedgerStats(
            totalRecorded = all.size,
            evaluatedCount = evaluated.size,
            pendingCount = all.size - evaluated.size,
            overallAccuracyPct = overall,
            bySymbol = bySymbol,
            byHorizon = byHorizon,
            byRegime = byRegime
        )
    }

    fun getCachedBundle(symbol: String): SymbolAnalysisBundle? = cachedBundles[symbol]
    fun getAllCachedBundles(): List<SymbolAnalysisBundle> = cachedBundles.values.toList()
    fun getLatestPrice(symbol: String): Double? = latestQuotes[symbol]?.price

    private fun Candle.toEntity() = CandleEntity(
        symbol = symbol,
        intervalKey = interval.name,
        timestampUtc = timestampUtc,
        open = open,
        high = high,
        low = low,
        close = close,
        volume = volume,
        isSynthetic = isSynthetic
    )

    private fun CandleEntity.toDomain(interval: CandleInterval) = Candle(
        symbol = symbol,
        interval = interval,
        timestampUtc = timestampUtc,
        open = open,
        high = high,
        low = low,
        close = close,
        volume = volume,
        isSynthetic = isSynthetic
    )
}
