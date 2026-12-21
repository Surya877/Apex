package com.example.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.MacroAiUiState
import com.example.ai.MacroWorldAiEngine
import com.example.ai.StockAiUiState
import com.example.core.MarketTime
import com.example.core.SymbolRegistry
import com.example.data.ApexRepository
import com.example.data.OrderResult
import com.example.data.SymbolAnalysisBundle
import com.example.data.alerts.AlertDispatcher
import com.example.data.local.ApexDatabase
import com.example.data.local.BacktestRunEntity
import com.example.data.local.CustomSymbolEntity
import com.example.data.local.EquitySnapshotEntity
import com.example.data.local.MacroBriefingEntity
import com.example.data.local.NotificationEntity
import com.example.data.local.PaperAccountEntity
import com.example.data.local.PaperOrderEntity
import com.example.data.local.PaperPositionEntity
import com.example.data.local.PaperTradeEntity
import com.example.data.local.PredictionEntity
import com.example.data.local.SettingsStore
import com.example.data.local.SignalEntity
import com.example.data.local.SystemLogEntity
import com.example.domain.BacktestConfig
import com.example.domain.BacktestResult
import com.example.domain.BacktestStrategy
import com.example.domain.CandleInterval
import com.example.domain.ConnectionState
import com.example.domain.CopilotMessage
import com.example.domain.DataSourceMode
import com.example.domain.LedgerStats
import com.example.domain.MacroIndicatorQuote
import com.example.domain.MarketBreadth
import com.example.domain.NewsArticleItem
import com.example.domain.NewsFeedState
import com.example.domain.OrderSide
import com.example.domain.OrderType
import com.example.domain.PredictionHorizon
import com.example.domain.QuoteSnapshot
import com.example.domain.SettingsState
import com.example.domain.SymbolAnalysisSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

data class DashboardUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val connectionState: ConnectionState = ConnectionState.CONNECTING,
    val activeMode: DataSourceMode = DataSourceMode.LIVE_DELAYED,
    val lastUpdatedUtc: Long = 0L,
    val feedLatencyMs: Long = 0L,
    val quoteSourceLabel: String = "Connecting",
    val wsConnected: Boolean = false,
    val errorMessage: String? = null,
    val quotes: List<QuoteSnapshot> = emptyList(),
    val selectedSymbol: String = "RELIANCE",
    val selectedInterval: CandleInterval = CandleInterval.M15,
    val selectedHorizon: PredictionHorizon = PredictionHorizon.H1,
    val selectedAnalysis: SymbolAnalysisBundle? = null,
    val isAnalyzingSymbol: Boolean = false,
    val analysisError: String? = null,
    val newsState: NewsFeedState = NewsFeedState.Idle,
    val globalHeadlines: List<NewsArticleItem> = emptyList(),
    val globalHeadlinesError: String? = null,
    val macroQuotes: List<MacroIndicatorQuote> = emptyList(),
    val macroAiState: MacroAiUiState = MacroAiUiState.Idle,
    val stockAiState: StockAiUiState = StockAiUiState.Idle,
    val copilotMessages: List<CopilotMessage> = emptyList(),
    val isCopilotStreaming: Boolean = false,
    val isAddingSymbol: Boolean = false,
    val addSymbolError: String? = null,
    val latestBacktest: BacktestResult? = null,
    val isBacktesting: Boolean = false,
    val backtestError: String? = null,
    val ledgerStats: LedgerStats = LedgerStats(0, 0, 0, 0.0, emptyMap(), emptyMap(), emptyMap()),
    val statusBanner: String? = null,
    val showNotificationsSheet: Boolean = false
) {
    val indices: List<QuoteSnapshot> get() = quotes.filter { it.isIndex }
    val equities: List<QuoteSnapshot> get() = quotes.filter { !it.isIndex }
    val marketBreadth: MarketBreadth
        get() {
            val eq = equities
            return MarketBreadth(
                advancing = eq.count { it.changePct > 0.05 },
                declining = eq.count { it.changePct < -0.05 },
                unchanged = eq.count { kotlin.math.abs(it.changePct) <= 0.05 }
            )
        }
    val topBullish: List<QuoteSnapshot>
        get() = equities.sortedByDescending { it.changePct }.take(4)
    val topBearish: List<QuoteSnapshot>
        get() = equities.sortedBy { it.changePct }.take(4)
}

class ApexViewModel(application: Application) : AndroidViewModel(application) {
    private val db = ApexDatabase.getInstance(application)
    private val settingsStore = SettingsStore(application)
    private val alertDispatcher = AlertDispatcher(application)
    private val repository = ApexRepository(db.dao(), settingsStore, alertDispatcher)
    private val macroAiEngine = MacroWorldAiEngine()

    val macroBriefings: StateFlow<List<MacroBriefingEntity>> = db.dao().observeMacroBriefings()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val customSymbols: StateFlow<List<CustomSymbolEntity>> = db.dao().observeCustomSymbols()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings: StateFlow<SettingsState> = settingsStore.settingsFlow.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        SettingsState()
    )

    val signals: StateFlow<List<SignalEntity>> = db.dao().observeSignals()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val predictions: StateFlow<List<PredictionEntity>> = db.dao().observePredictions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val paperAccount: StateFlow<PaperAccountEntity?> = db.dao().observePaperAccount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val paperPositions: StateFlow<List<PaperPositionEntity>> = db.dao().observePositions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val paperOrders: StateFlow<List<PaperOrderEntity>> = db.dao().observeOrders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val paperTrades: StateFlow<List<PaperTradeEntity>> = db.dao().observeTrades()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val equitySnapshots: StateFlow<List<EquitySnapshotEntity>> = db.dao().observeEquitySnapshots()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val backtestHistory: StateFlow<List<BacktestRunEntity>> = db.dao().observeBacktestRuns()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val systemLogs: StateFlow<List<SystemLogEntity>> = db.dao().observeLogs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val notifications: StateFlow<List<NotificationEntity>> = db.dao().observeNotifications()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _uiState = MutableStateFlow(DashboardUiState())
    val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            repository.loadAndRegisterCustomSymbols()
            val initialSettings = settingsStore.settingsFlow.first()
            repository.updateCachedSettings(initialSettings)
            _uiState.update {
                it.copy(
                    activeMode = initialSettings.dataSourceMode,
                    selectedInterval = initialSettings.defaultInterval,
                    selectedHorizon = initialSettings.defaultHorizon
                )
            }
            launch { refreshMacroQuotes() }
            refreshAll(advanceDemoTick = false)
            refreshLedgerStats()
        }

        // Fast live quote polling loop (5s during NSE open hours, 20s otherwise) — no ML retraining overhead
        viewModelScope.launch {
            while (isActive) {
                val delayMs = if (com.example.core.MarketTime.isMarketOpen()) 5_000L else 20_000L
                delay(delayMs)
                val curSettings = settings.value
                if (curSettings.dataSourceMode != DataSourceMode.BROKER_WS &&
                    curSettings.dataSourceMode != DataSourceMode.HISTORICAL_CACHE &&
                    !_uiState.value.isRefreshing
                ) {
                    val batch = repository.pollLiveQuotes(curSettings)
                    if (batch.ticks.isNotEmpty()) {
                        val tickMap = batch.ticks.associateBy { it.symbol }
                        _uiState.update { state ->
                            val updatedQuotes = state.quotes.map { q ->
                                val t = tickMap[q.symbol] ?: return@map q
                                q.copy(
                                    price = t.ltp,
                                    previousClose = t.previousClose ?: q.previousClose,
                                    open = t.open ?: q.open,
                                    dayHigh = t.dayHigh?.let { maxOf(it, t.ltp) } ?: maxOf(q.dayHigh, t.ltp),
                                    dayLow = t.dayLow?.let { minOf(it, t.ltp) } ?: minOf(q.dayLow, t.ltp),
                                    volume = t.volume ?: q.volume,
                                    updatedAtUtc = t.timestampUtc,
                                    isStale = false
                                )
                            }
                            state.copy(
                                quotes = updatedQuotes,
                                lastUpdatedUtc = System.currentTimeMillis(),
                                feedLatencyMs = batch.avgLatencyMs,
                                quoteSourceLabel = batch.sourceLabel,
                                connectionState = if (curSettings.dataSourceMode == DataSourceMode.SYNTHETIC_DEMO) {
                                    ConnectionState.SYNTHETIC
                                } else ConnectionState.CONNECTED
                            )
                        }
                    } else if (batch.errorMessage != null && curSettings.dataSourceMode == DataSourceMode.UPSTOX_LIVE) {
                        _uiState.update {
                            it.copy(
                                connectionState = ConnectionState.DISCONNECTED,
                                errorMessage = batch.errorMessage,
                                quoteSourceLabel = batch.sourceLabel
                            )
                        }
                    }
                }
            }
        }

        // Full candle + ML re-evaluation cycle every 2 minutes
        viewModelScope.launch {
            while (isActive) {
                delay(120_000L)
                if (!_uiState.value.isRefreshing) {
                    refreshAll(advanceDemoTick = false)
                }
            }
        }
    }

    override fun onCleared() {
        repository.disconnectBrokerWebSocket()
        super.onCleared()
    }

    fun refreshAll(advanceDemoTick: Boolean = false) {
        viewModelScope.launch {
            val curSettings = settings.value
            _uiState.update { it.copy(isRefreshing = true, connectionState = ConnectionState.CONNECTING) }
            val result = repository.refreshUniverse(curSettings, advanceDemoTick)
            val ledger = repository.computeLedgerStats()
            val macroQuotes = repository.fetchGlobalMacroQuotes()
            val selectedBundle = repository.getCachedBundle(_uiState.value.selectedSymbol)
                ?: result.analyses.values.firstOrNull { !it.instrument.isIndex }
                ?: result.analyses.values.firstOrNull()

            _uiState.update {
                it.copy(
                    isLoading = false,
                    isRefreshing = false,
                    connectionState = result.connectionState,
                    activeMode = result.activeMode,
                    lastUpdatedUtc = result.lastUpdatedUtc,
                    feedLatencyMs = result.feedLatencyMs,
                    quoteSourceLabel = result.quoteSourceLabel,
                    errorMessage = result.errorMessage,
                    quotes = result.quotes,
                    macroQuotes = macroQuotes.ifEmpty { it.macroQuotes },
                    selectedAnalysis = selectedBundle ?: it.selectedAnalysis,
                    ledgerStats = ledger
                )
            }
        }
    }

    fun refreshMacroQuotes() {
        viewModelScope.launch {
            val quotes = repository.fetchGlobalMacroQuotes()
            if (quotes.isNotEmpty()) {
                _uiState.update { it.copy(macroQuotes = quotes) }
            }
        }
    }

    fun refreshLedgerStats() {
        viewModelScope.launch {
            val stats = repository.computeLedgerStats()
            _uiState.update { it.copy(ledgerStats = stats) }
        }
    }

    fun selectAndAnalyze(
        symbol: String,
        interval: CandleInterval = _uiState.value.selectedInterval,
        horizon: PredictionHorizon = _uiState.value.selectedHorizon
    ) {
        val switchingSymbol = _uiState.value.selectedSymbol != symbol
        _uiState.update {
            it.copy(
                selectedSymbol = symbol,
                selectedInterval = interval,
                selectedHorizon = horizon,
                isAnalyzingSymbol = true,
                analysisError = null,
                selectedAnalysis = repository.getCachedBundle(symbol) ?: it.selectedAnalysis,
                newsState = NewsFeedState.Loading,
                stockAiState = if (switchingSymbol) StockAiUiState.Idle else it.stockAiState
            )
        }
        viewModelScope.launch {
            val res = repository.analyzeSymbol(symbol, interval, horizon, settings.value)
            val ledger = repository.computeLedgerStats()
            res.fold(
                onSuccess = { bundle ->
                    _uiState.update {
                        it.copy(
                            isAnalyzingSymbol = false,
                            selectedAnalysis = bundle,
                            analysisError = null,
                            ledgerStats = ledger
                        )
                    }
                },
                onFailure = { e ->
                    _uiState.update {
                        it.copy(
                            isAnalyzingSymbol = false,
                            analysisError = e.message ?: "Analysis failed for $symbol"
                        )
                    }
                }
            )
        }
        viewModelScope.launch {
            val news = repository.fetchNews(symbol)
            _uiState.update { it.copy(newsState = news) }
        }
    }

    fun analyzeWorldEvents() {
        if (_uiState.value.macroAiState is MacroAiUiState.Loading) return
        viewModelScope.launch {
            _uiState.update { it.copy(macroAiState = MacroAiUiState.Loading, globalHeadlinesError = null) }
            try {
                val newsResult = repository.fetchGlobalMacroNews()
                val headlines = when (newsResult) {
                    is NewsFeedState.Loaded -> {
                        _uiState.update { it.copy(globalHeadlines = newsResult.articles, globalHeadlinesError = null) }
                        newsResult.articles
                    }
                    is NewsFeedState.Unavailable -> {
                        _uiState.update { it.copy(globalHeadlines = emptyList(), globalHeadlinesError = newsResult.reason) }
                        emptyList()
                    }
                    else -> emptyList()
                }
                val state = _uiState.value
                val breadth = state.marketBreadth
                val activeSignals = signals.value
                val bullCount = activeSignals.count { it.action == "BUY" }
                val bearCount = activeSignals.count { it.action == "SELL" }
                val macroQuotes = state.macroQuotes.ifEmpty { repository.fetchGlobalMacroQuotes() }
                if (macroQuotes.isNotEmpty()) {
                    _uiState.update { it.copy(macroQuotes = macroQuotes) }
                }

                val analysis = macroAiEngine.analyzeGlobalMacro(
                    headlines = headlines,
                    indices = state.indices,
                    macroQuotes = macroQuotes,
                    advancing = breadth.advancing,
                    declining = breadth.declining,
                    bullishSignalsCount = bullCount,
                    bearishSignalsCount = bearCount
                )
                repository.saveMacroBriefing(analysis)
                _uiState.update { it.copy(macroAiState = MacroAiUiState.Success(analysis)) }
            } catch (e: TimeoutCancellationException) {
                _uiState.update {
                    it.copy(macroAiState = MacroAiUiState.Error("Macro AI analysis timed out. Please retry."))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("ApexViewModel", "Global macro AI analysis failed", e)
                _uiState.update {
                    it.copy(macroAiState = MacroAiUiState.Error(e.localizedMessage ?: "Macro AI analysis failed."))
                }
            }
        }
    }

    fun analyzeStockWithWorldAi(symbol: String) {
        if (_uiState.value.stockAiState is StockAiUiState.Loading) return
        val bundle = _uiState.value.selectedAnalysis?.takeIf { it.instrument.symbol == symbol }
            ?: repository.getCachedBundle(symbol)
        if (bundle == null) {
            _uiState.update {
                it.copy(stockAiState = StockAiUiState.Error("Wait for quantitative analysis to finish before running AI Verdict."))
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(stockAiState = StockAiUiState.Loading) }
            try {
                val stockHeadlines = when (val ns = _uiState.value.newsState) {
                    is NewsFeedState.Loaded -> ns.articles
                    else -> (repository.fetchNews(symbol) as? NewsFeedState.Loaded)?.articles.orEmpty()
                }
                val globalHeadlines = _uiState.value.globalHeadlines.ifEmpty {
                    when (val gn = repository.fetchGlobalMacroNews()) {
                        is NewsFeedState.Loaded -> {
                            _uiState.update { it.copy(globalHeadlines = gn.articles, globalHeadlinesError = null) }
                            gn.articles
                        }
                        else -> emptyList()
                    }
                }
                val ind = bundle.indicators.latest
                val pred = bundle.prediction
                val sig = bundle.signal
                val summary = SymbolAnalysisSummary(
                    symbol = bundle.instrument.symbol,
                    displayName = bundle.instrument.displayName,
                    price = pred.referencePrice,
                    regime = ind.regime.label,
                    predictedClass = pred.predictedClass.label,
                    confidencePct = pred.calibratedConfidence * 100.0,
                    agreementPct = pred.modelAgreement * 100.0,
                    signalAction = sig.action.label,
                    technicalSummary = "RSI ${String.format("%.1f", ind.rsi14)}, MACD hist ${String.format("%.2f", ind.macdHist)}, EMA9/21 ${String.format("%.1f", ind.ema9)}/${String.format("%.1f", ind.ema21)}, VWAP ${String.format("%.1f", ind.vwap)}, ADX ${String.format("%.1f", ind.trendStrength)}, Breakout: ${ind.breakoutSignal}"
                )
                val verdict = macroAiEngine.analyzeStockWithNews(
                    summary = summary,
                    stockHeadlines = stockHeadlines,
                    globalHeadlines = globalHeadlines
                )
                _uiState.update { it.copy(stockAiState = StockAiUiState.Success(verdict)) }
            } catch (e: TimeoutCancellationException) {
                _uiState.update {
                    it.copy(stockAiState = StockAiUiState.Error("Stock AI verdict timed out. Please retry."))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("ApexViewModel", "Stock AI verdict failed for $symbol", e)
                _uiState.update {
                    it.copy(stockAiState = StockAiUiState.Error(e.localizedMessage ?: "AI verdict failed."))
                }
            }
        }
    }

    fun askCopilot(rawQuestion: String) {
        val question = rawQuestion.trim()
        if (question.isBlank() || _uiState.value.isCopilotStreaming) return

        val now = MarketTime.nowUtcMillis()
        val userMsg = CopilotMessage(id = "u_${UUID.randomUUID()}", isUser = true, text = question, timestampUtc = now)
        val assistantId = "a_${UUID.randomUUID()}"
        val placeholder = CopilotMessage(id = assistantId, isUser = false, text = "", timestampUtc = now, isStreaming = true)

        _uiState.update {
            it.copy(
                copilotMessages = it.copilotMessages + userMsg + placeholder,
                isCopilotStreaming = true
            )
        }

        viewModelScope.launch {
            try {
                val state = _uiState.value
                val ctx = buildCopilotContext(state)
                val finalText = macroAiEngine.streamCopilotAnswer(
                    question = question,
                    liveContextSummary = ctx,
                    onPartialText = { partial ->
                        _uiState.update { s ->
                            s.copy(
                                copilotMessages = s.copilotMessages.map { m ->
                                    if (m.id == assistantId) m.copy(text = partial, isStreaming = true) else m
                                }
                            )
                        }
                    }
                )
                _uiState.update { s ->
                    s.copy(
                        isCopilotStreaming = false,
                        copilotMessages = s.copilotMessages.map { m ->
                            if (m.id == assistantId) m.copy(text = finalText, isStreaming = false) else m
                        }
                    )
                }
            } catch (e: TimeoutCancellationException) {
                updateCopilotError(assistantId, "AI assistant timed out. Please retry.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("ApexViewModel", "Copilot error", e)
                updateCopilotError(assistantId, e.localizedMessage ?: "AI assistant failed to respond.")
            }
        }
    }

    private fun updateCopilotError(msgId: String, errorText: String) {
        _uiState.update { s ->
            s.copy(
                isCopilotStreaming = false,
                copilotMessages = s.copilotMessages.map { m ->
                    if (m.id == msgId) m.copy(text = errorText, isError = true, isStreaming = false) else m
                }
            )
        }
    }

    fun clearCopilotChat() {
        _uiState.update { it.copy(copilotMessages = emptyList(), isCopilotStreaming = false) }
    }

    private fun buildCopilotContext(state: DashboardUiState): String = buildString {
        appendLine("Indices:")
        state.indices.forEach {
            appendLine("- ${it.name}: ${String.format("%.2f", it.price)} (${String.format("%+.2f", it.changePct)}%) ML=${it.predictedClass.label} (${String.format("%.0f", it.confidence * 100)}%)")
        }
        if (state.macroQuotes.isNotEmpty()) {
            appendLine("Global Macro Indicators:")
            state.macroQuotes.forEach {
                appendLine("- ${it.label}: ${it.unitPrefix}${String.format("%.${it.decimals}f", it.price)} (${String.format("%+.2f", it.changePct)}%)")
            }
        }
        val b = state.marketBreadth
        appendLine("Breadth: ${b.advancing} Adv / ${b.declining} Dec / ${b.unchanged} Flat")
        val topQuotes = state.equities.sortedByDescending { kotlin.math.abs(it.changePct) }.take(10)
        if (topQuotes.isNotEmpty()) {
            appendLine("Top Moving Quotes:")
            topQuotes.forEach {
                appendLine("- ${it.symbol} (${it.sector}): ₹${String.format("%.2f", it.price)} (${String.format("%+.2f", it.changePct)}%) | Sig=${it.latestSignal.label}")
            }
        }
        val pos = paperPositions.value
        val acc = paperAccount.value
        appendLine("Paper Portfolio: Cash=₹${String.format("%.0f", acc?.cashBalance ?: settings.value.initialPaperCapital)}, Open Positions=${pos.size}")
        pos.forEach { p ->
            appendLine("- Holding ${p.symbol}: ${p.quantity} qty @ avg ₹${String.format("%.2f", p.avgEntryPrice)}, SL=${p.stopLoss ?: "none"}, TP=${p.targetPrice ?: "none"}")
        }
        val sigs = signals.value.filter { it.action == "BUY" || it.action == "SELL" }.take(6)
        if (sigs.isNotEmpty()) {
            appendLine("Recent Actionable Signals:")
            sigs.forEach { appendLine("- ${it.action} ${it.symbol} (${it.predictedClass}, R:R ${String.format("%.2f", it.riskRewardRatio)})") }
        }
        if (state.globalHeadlines.isNotEmpty()) {
            appendLine("Latest Global Headlines:")
            state.globalHeadlines.take(8).forEach { appendLine("- [${it.source}] ${it.title}") }
        }
    }

    fun addCustomSymbol(rawTicker: String, displayName: String, exchangeChoice: String, sector: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isAddingSymbol = true, addSymbolError = null) }
            val res = repository.addCustomSymbol(rawTicker, displayName, exchangeChoice, sector)
            res.fold(
                onSuccess = { inst ->
                    _uiState.update {
                        it.copy(
                            isAddingSymbol = false,
                            addSymbolError = null,
                            statusBanner = "Added ${inst.symbol} (${inst.yahooTicker}). Refreshing quotes..."
                        )
                    }
                    refreshAll(advanceDemoTick = false)
                },
                onFailure = { e ->
                    _uiState.update {
                        it.copy(
                            isAddingSymbol = false,
                            addSymbolError = e.message ?: "Unable to verify ticker on Yahoo Finance."
                        )
                    }
                }
            )
        }
    }

    fun clearAddSymbolError() {
        _uiState.update { it.copy(addSymbolError = null) }
    }

    fun removeCustomSymbol(symbol: String) {
        viewModelScope.launch {
            repository.removeCustomSymbol(symbol)
            _uiState.update {
                it.copy(
                    quotes = it.quotes.filterNot { q -> q.symbol == symbol },
                    statusBanner = "Removed $symbol from watchlist."
                )
            }
        }
    }

    fun sendTestTelegramAlert() {
        viewModelScope.launch {
            val res = repository.sendTestTelegramAlert()
            res.fold(
                onSuccess = { msg -> _uiState.update { it.copy(statusBanner = msg) } },
                onFailure = { e -> _uiState.update { it.copy(statusBanner = "Telegram failed: ${e.message}") } }
            )
        }
    }

    fun showBanner(message: String) {
        _uiState.update { it.copy(statusBanner = message) }
    }

    fun switchDataMode(mode: DataSourceMode) {
        viewModelScope.launch {
            repository.disconnectBrokerWebSocket()
            settingsStore.setDataSourceMode(mode)
            _uiState.update {
                it.copy(
                    activeMode = mode,
                    wsConnected = false,
                    statusBanner = "Switched to ${mode.label}"
                )
            }
            if (mode == DataSourceMode.BROKER_WS) {
                val url = settings.value.brokerWsUrl
                repository.connectBrokerWebSocket(
                    wsUrl = url,
                    onTick = { tick ->
                        viewModelScope.launch {
                            repository.evaluateLiveTickMonitors(mapOf(tick.symbol to tick.ltp), settings.value)
                        }
                        _uiState.update { state ->
                            val updated = state.quotes.map { q ->
                                if (q.symbol != tick.symbol) q else q.copy(
                                    price = tick.ltp,
                                    previousClose = tick.previousClose ?: q.previousClose,
                                    open = tick.open ?: q.open,
                                    dayHigh = tick.dayHigh?.let { maxOf(it, tick.ltp) } ?: maxOf(q.dayHigh, tick.ltp),
                                    dayLow = tick.dayLow?.let { minOf(it, tick.ltp) } ?: minOf(q.dayLow, tick.ltp),
                                    volume = tick.volume ?: q.volume,
                                    updatedAtUtc = tick.timestampUtc,
                                    isStale = false
                                )
                            }
                            state.copy(
                                quotes = updated,
                                wsConnected = true,
                                connectionState = ConnectionState.CONNECTED,
                                feedLatencyMs = tick.latencyMs,
                                quoteSourceLabel = "Broker WS Live",
                                lastUpdatedUtc = System.currentTimeMillis()
                            )
                        }
                    },
                    onStateChange = { connected, message ->
                        _uiState.update {
                            it.copy(
                                wsConnected = connected,
                                connectionState = if (connected) ConnectionState.CONNECTED else ConnectionState.DISCONNECTED,
                                errorMessage = if (connected) null else message,
                                quoteSourceLabel = if (connected) "Broker WS Live" else "WS Offline"
                            )
                        }
                    }
                )
            }
            refreshAll(advanceDemoTick = false)
        }
    }

    fun placePaperOrder(
        symbol: String,
        side: OrderSide,
        orderType: OrderType,
        quantity: Int,
        limitPrice: Double?,
        stopLoss: Double?,
        targetPrice: Double?
    ) {
        viewModelScope.launch {
            val ltp = _uiState.value.quotes.firstOrNull { it.symbol == symbol }?.price
                ?: repository.getLatestPrice(symbol)
                ?: SymbolRegistry.find(symbol)?.seedPrice
                ?: 0.0
            val res = repository.paperTrading.placeOrder(
                symbol = symbol,
                side = side,
                orderType = orderType,
                quantity = quantity,
                marketPrice = ltp,
                limitPrice = limitPrice,
                stopLoss = stopLoss,
                targetPrice = targetPrice,
                slippageBps = settings.value.slippageBps,
                notifyStopTarget = settings.value.notifyStopTarget
            )
            when (res) {
                is OrderResult.Success -> _uiState.update { it.copy(statusBanner = res.message) }
                is OrderResult.Rejected -> _uiState.update { it.copy(statusBanner = "Rejected: ${res.reason}") }
            }
        }
    }

    fun resetPaperAccount(newCapital: Double) {
        viewModelScope.launch {
            repository.paperTrading.resetAccount(newCapital)
            _uiState.update { it.copy(statusBanner = "Paper account reset.") }
        }
    }

    fun runBacktest(
        symbol: String,
        strategy: BacktestStrategy,
        interval: CandleInterval,
        initialCapital: Double,
        posSizePct: Double,
        slAtrMult: Double,
        tpAtrMult: Double
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBacktesting = true, backtestError = null) }
            val cfg = BacktestConfig(
                symbol = symbol,
                strategy = strategy,
                interval = interval,
                initialCapital = initialCapital,
                positionSizePct = posSizePct,
                stopLossAtrMult = slAtrMult,
                takeProfitAtrMult = tpAtrMult,
                slippageBps = settings.value.slippageBps
            )
            val res = repository.runBacktest(cfg, settings.value)
            res.fold(
                onSuccess = { result ->
                    _uiState.update { it.copy(isBacktesting = false, latestBacktest = result, backtestError = null) }
                },
                onFailure = { e ->
                    _uiState.update { it.copy(isBacktesting = false, backtestError = e.message ?: "Backtest failed") }
                }
            )
        }
    }

    fun updateThresholds(confidence: Double, minRr: Double) {
        viewModelScope.launch {
            settingsStore.updateSignalThresholds(confidence, minRr)
            _uiState.update { it.copy(statusBanner = "Signal thresholds saved.") }
        }
    }

    fun updateRiskSettings(capital: Double, maxRiskPct: Double, slippageBps: Double) {
        viewModelScope.launch {
            settingsStore.updateRiskParams(capital, maxRiskPct, slippageBps)
            _uiState.update { it.copy(statusBanner = "Risk settings updated.") }
        }
    }

    fun updateDefaultHorizon(horizon: PredictionHorizon) {
        viewModelScope.launch {
            settingsStore.setDefaultHorizon(horizon)
            _uiState.update { it.copy(selectedHorizon = horizon) }
        }
    }

    fun updateDefaultInterval(interval: CandleInterval) {
        viewModelScope.launch {
            settingsStore.setDefaultInterval(interval)
            _uiState.update { it.copy(selectedInterval = interval) }
        }
    }

    fun toggleWatchlist(symbol: String) {
        viewModelScope.launch { settingsStore.toggleWatchlist(symbol) }
    }

    fun saveBrokerConfig(wsUrl: String, token: String?) {
        viewModelScope.launch {
            settingsStore.saveBrokerConfig(wsUrl, token)
            _uiState.update { it.copy(statusBanner = "Broker endpoint configuration updated.") }
        }
    }

    fun saveNewsKey(key: String) {
        viewModelScope.launch {
            settingsStore.saveNewsKey(key)
            _uiState.update { it.copy(statusBanner = "News provider key saved locally.") }
        }
    }

    fun saveTelegramConfig(token: String?, chatId: String) {
        viewModelScope.launch {
            settingsStore.saveTelegramConfig(token, chatId)
            _uiState.update { it.copy(statusBanner = "Telegram notification config saved.") }
        }
    }

    fun updateNotifications(signals: Boolean, stopTarget: Boolean, disconnect: Boolean, macroAlerts: Boolean = true) {
        viewModelScope.launch {
            settingsStore.updateNotificationPrefs(signals, stopTarget, disconnect, macroAlerts)
        }
    }

    fun setNotificationsSheetVisible(show: Boolean) {
        _uiState.update { it.copy(showNotificationsSheet = show) }
        if (show) {
            viewModelScope.launch { db.dao().markAllNotificationsRead() }
        }
    }

    fun clearStatusBanner() {
        _uiState.update { it.copy(statusBanner = null) }
    }

    fun getAllCachedBundles(): List<SymbolAnalysisBundle> = repository.getAllCachedBundles()
}
