package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.SymbolRegistry
import com.example.domain.CandleInterval
import com.example.domain.DataSourceMode
import com.example.domain.PredictionHorizon
import com.example.domain.SettingsState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.apexDataStore by preferencesDataStore(name = "apex_settings")

/**
 * Local settings store.
 * Sensitive credentials (optional broker/news/Telegram tokens) are kept private in app storage,
 * never logged, and never exposed as plain text in database rows or UI exports.
 */
class SettingsStore(private val context: Context) {
    private object Keys {
        val DATA_MODE = stringPreferencesKey("data_mode")
        val BROKER_WS_URL = stringPreferencesKey("broker_ws_url")
        val BROKER_TOKEN = stringPreferencesKey("broker_token")
        val NEWS_KEY = stringPreferencesKey("news_key")
        val TELEGRAM_TOKEN = stringPreferencesKey("telegram_token")
        val TELEGRAM_CHAT_ID = stringPreferencesKey("telegram_chat_id")
        val CONFIDENCE_THRESHOLD = doublePreferencesKey("confidence_threshold")
        val MIN_RISK_REWARD = doublePreferencesKey("min_risk_reward")
        val DEFAULT_HORIZON = stringPreferencesKey("default_horizon")
        val DEFAULT_INTERVAL = stringPreferencesKey("default_interval")
        val INITIAL_CAPITAL = doublePreferencesKey("initial_capital")
        val MAX_RISK_PCT = doublePreferencesKey("max_risk_pct")
        val SLIPPAGE_BPS = doublePreferencesKey("slippage_bps")
        val WATCHLIST = stringSetPreferencesKey("watchlist")
        val NOTIFY_SIGNALS = booleanPreferencesKey("notify_signals")
        val NOTIFY_STOP_TARGET = booleanPreferencesKey("notify_stop_target")
        val NOTIFY_DISCONNECT = booleanPreferencesKey("notify_disconnect")
        val NOTIFY_MACRO_ALERTS = booleanPreferencesKey("notify_macro_alerts")
    }

    val settingsFlow: Flow<SettingsState> = context.apexDataStore.data.map { prefs ->
        val mode = prefs[Keys.DATA_MODE]?.let { name ->
            DataSourceMode.entries.firstOrNull { it.name == name }
        } ?: DataSourceMode.LIVE_DELAYED

        val horizon = prefs[Keys.DEFAULT_HORIZON]?.let { name ->
            PredictionHorizon.entries.firstOrNull { it.name == name }
        } ?: PredictionHorizon.H1

        val interval = prefs[Keys.DEFAULT_INTERVAL]?.let { name ->
            CandleInterval.entries.firstOrNull { it.name == name }
        } ?: CandleInterval.M15

        SettingsState(
            dataSourceMode = mode,
            brokerWsUrl = prefs[Keys.BROKER_WS_URL].orEmpty(),
            hasBrokerToken = !prefs[Keys.BROKER_TOKEN].isNullOrBlank(),
            hasNewsKey = !prefs[Keys.NEWS_KEY].isNullOrBlank(),
            hasTelegramToken = !prefs[Keys.TELEGRAM_TOKEN].isNullOrBlank(),
            telegramChatId = prefs[Keys.TELEGRAM_CHAT_ID].orEmpty(),
            confidenceThreshold = prefs[Keys.CONFIDENCE_THRESHOLD] ?: 0.40,
            minRiskReward = prefs[Keys.MIN_RISK_REWARD] ?: 1.4,
            defaultHorizon = horizon,
            defaultInterval = interval,
            initialPaperCapital = prefs[Keys.INITIAL_CAPITAL] ?: 10_00_000.0,
            maxRiskPerTradePct = prefs[Keys.MAX_RISK_PCT] ?: 2.0,
            slippageBps = prefs[Keys.SLIPPAGE_BPS] ?: 5.0,
            watchlist = prefs[Keys.WATCHLIST] ?: SymbolRegistry.defaultWatchlist,
            notifySignals = prefs[Keys.NOTIFY_SIGNALS] ?: true,
            notifyStopTarget = prefs[Keys.NOTIFY_STOP_TARGET] ?: true,
            notifyDisconnect = prefs[Keys.NOTIFY_DISCONNECT] ?: true,
            notifyMacroAlerts = prefs[Keys.NOTIFY_MACRO_ALERTS] ?: true
        )
    }

    suspend fun setDataSourceMode(mode: DataSourceMode) {
        context.apexDataStore.edit { it[Keys.DATA_MODE] = mode.name }
    }

    suspend fun saveBrokerConfig(wsUrl: String, token: String?) {
        context.apexDataStore.edit {
            it[Keys.BROKER_WS_URL] = wsUrl.trim()
            if (token != null && token.isNotBlank()) {
                it[Keys.BROKER_TOKEN] = token.trim()
            }
        }
    }

    suspend fun getBrokerToken(): String? {
        return context.apexDataStore.data.first()[Keys.BROKER_TOKEN]?.takeIf { it.isNotBlank() }
    }

    suspend fun clearBrokerToken() {
        context.apexDataStore.edit { it.remove(Keys.BROKER_TOKEN) }
    }

    suspend fun saveNewsKey(key: String) {
        context.apexDataStore.edit {
            if (key.isBlank()) it.remove(Keys.NEWS_KEY) else it[Keys.NEWS_KEY] = key.trim()
        }
    }

    suspend fun saveTelegramConfig(token: String?, chatId: String) {
        context.apexDataStore.edit {
            it[Keys.TELEGRAM_CHAT_ID] = chatId.trim()
            if (token != null && token.isNotBlank()) {
                it[Keys.TELEGRAM_TOKEN] = token.trim()
            }
        }
    }

    suspend fun getTelegramCredentials(): Pair<String?, String> {
        val prefs = context.apexDataStore.data.first()
        val token = prefs[Keys.TELEGRAM_TOKEN]?.takeIf { it.isNotBlank() }
        val chatId = prefs[Keys.TELEGRAM_CHAT_ID].orEmpty().trim()
        return token to chatId
    }

    suspend fun updateSignalThresholds(confidence: Double, minRr: Double) {
        context.apexDataStore.edit {
            it[Keys.CONFIDENCE_THRESHOLD] = confidence.coerceIn(0.25, 0.85)
            it[Keys.MIN_RISK_REWARD] = minRr.coerceIn(1.0, 4.0)
        }
    }

    suspend fun updateRiskParams(initialCapital: Double, maxRiskPct: Double, slippageBps: Double) {
        context.apexDataStore.edit {
            it[Keys.INITIAL_CAPITAL] = initialCapital.coerceIn(10_000.0, 10_00_00_000.0)
            it[Keys.MAX_RISK_PCT] = maxRiskPct.coerceIn(0.25, 10.0)
            it[Keys.SLIPPAGE_BPS] = slippageBps.coerceIn(0.0, 50.0)
        }
    }

    suspend fun setDefaultHorizon(horizon: PredictionHorizon) {
        context.apexDataStore.edit { it[Keys.DEFAULT_HORIZON] = horizon.name }
    }

    suspend fun setDefaultInterval(interval: CandleInterval) {
        context.apexDataStore.edit { it[Keys.DEFAULT_INTERVAL] = interval.name }
    }

    suspend fun toggleWatchlist(symbol: String) {
        context.apexDataStore.edit { prefs ->
            val current = (prefs[Keys.WATCHLIST] ?: SymbolRegistry.defaultWatchlist).toMutableSet()
            if (symbol in current) current.remove(symbol) else current.add(symbol)
            prefs[Keys.WATCHLIST] = current
        }
    }

    suspend fun updateNotificationPrefs(
        signals: Boolean,
        stopTarget: Boolean,
        disconnect: Boolean,
        macroAlerts: Boolean = true
    ) {
        context.apexDataStore.edit {
            it[Keys.NOTIFY_SIGNALS] = signals
            it[Keys.NOTIFY_STOP_TARGET] = stopTarget
            it[Keys.NOTIFY_DISCONNECT] = disconnect
            it[Keys.NOTIFY_MACRO_ALERTS] = macroAlerts
        }
    }
}
