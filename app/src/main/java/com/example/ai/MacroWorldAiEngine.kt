package com.example.ai

import android.util.Log
import com.example.core.MarketTime
import com.example.domain.MacroIndicatorQuote
import com.example.domain.NewsArticleItem
import com.example.domain.QuoteSnapshot
import com.example.domain.SymbolAnalysisSummary
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "MacroWorldAiEngine"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_PHRASES = listOf(
    "unavailable", "overloaded", "high demand", "resource exhausted",
    "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
)

data class MacroEventDriver(
    val event: String,
    val sectorImpact: String,
    val polarity: String, // BULLISH | NEUTRAL | BEARISH
    val whyItMatters: String
)

data class MacroWorldAnalysis(
    val globalBias: String, // RISK_ON | MIXED | RISK_OFF
    val macroImpactScore: Int, // -100 to +100
    val niftyShortTermTilt: String, // BULLISH | NEUTRAL | BEARISH
    val executiveSummary: String,
    val drivers: List<MacroEventDriver>,
    val keyRisks: List<String>,
    val combinedSignalGuidance: String,
    val sourceHeadlinesCount: Int,
    val generatedAtUtc: Long
)

data class StockMacroVerdict(
    val symbol: String,
    val combinedBias: String, // BULLISH | NEUTRAL | BEARISH | NO_TRADE
    val headlineSentimentScore: Int, // -100 to +100
    val rationale: String,
    val worldEventImpact: String,
    val keyRisk: String,
    val sourceHeadlinesCount: Int,
    val generatedAtUtc: Long
)

sealed interface MacroAiUiState {
    data object Idle : MacroAiUiState
    data object Loading : MacroAiUiState
    data class Success(val analysis: MacroWorldAnalysis) : MacroAiUiState
    data class Error(val message: String) : MacroAiUiState
}

sealed interface StockAiUiState {
    data object Idle : StockAiUiState
    data object Loading : StockAiUiState
    data class Success(val verdict: StockMacroVerdict) : StockAiUiState
    data class Error(val message: String) : StockAiUiState
}

/**
 * Gemini-powered Global Macro & Daily World News Market Intelligence engine via Firebase AI Logic.
 * Strictly grounded in REAL fetched RSS news headlines + live quantitative NSE model metrics.
 * Never fabricates news events or substitutes mock responses on failure.
 */
class MacroWorldAiEngine {

    private val macroSchema = Schema.obj(
        properties = mapOf(
            "globalBias" to Schema.enumeration(
                values = listOf("RISK_ON", "MIXED", "RISK_OFF"),
                description = "Overall global risk appetite affecting Indian equities"
            ),
            "macroImpactScore" to Schema.integer(
                description = "Net macro impact on NSE/NIFTY from -100 (strongly bearish) to +100 (strongly bullish)"
            ),
            "niftyShortTermTilt" to Schema.enumeration(
                values = listOf("BULLISH", "NEUTRAL", "BEARISH"),
                description = "Short-term directional tilt for NIFTY 50 combining world events and market breadth"
            ),
            "executiveSummary" to Schema.string(
                description = "2-3 concise sentences explaining today's global events and why they push markets up or down"
            ),
            "drivers" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "event" to Schema.string(description = "Specific event grounded in the provided headlines"),
                        "sectorImpact" to Schema.string(description = "Affected NSE sectors e.g. IT, Banking, Auto, Oil & Gas"),
                        "polarity" to Schema.enumeration(listOf("BULLISH", "NEUTRAL", "BEARISH")),
                        "whyItMatters" to Schema.string(description = "1 concise sentence explaining the market mechanism")
                    )
                ),
                description = "3 to 5 key real-world drivers extracted from the headlines"
            ),
            "keyRisks" to Schema.array(
                items = Schema.string(),
                description = "2 to 3 risks or uncertainties that could reverse the outlook"
            ),
            "combinedSignalGuidance" to Schema.string(
                description = "1-2 sentences on how to weigh macro news alongside quantitative ML signals without overriding risk controls"
            )
        )
    )

    private val stockVerdictSchema = Schema.obj(
        properties = mapOf(
            "combinedBias" to Schema.enumeration(listOf("BULLISH", "NEUTRAL", "BEARISH", "NO_TRADE")),
            "headlineSentimentScore" to Schema.integer(description = "Score from -100 to +100 based on provided headlines"),
            "rationale" to Schema.string(description = "2-3 sentences fusing the 4 quant ML models, technicals, and news"),
            "worldEventImpact" to Schema.string(description = "1-2 sentences on how macro/company news affects this stock"),
            "keyRisk" to Schema.string(description = "Single primary risk factor that could invalidate the thesis")
        )
    )

    private val systemPrompt = content {
        text(
            "You are a senior quantitative macro strategist for Indian NSE equities. " +
                "Base every factual claim strictly on the news headlines and numerical metrics provided in the prompt. " +
                "NEVER invent news events, prices, earnings numbers, or guaranteed returns. " +
                "Keep language objective, concise, and risk-aware. If headlines are sparse or mixed, explicitly state uncertainty."
        )
    }

    private fun macroConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = macroSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private fun stockConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = stockVerdictSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    // Primary: gemini-4-hydrogen with ThinkingLevel.LOW (NEVER MINIMAL — HTTP 400).
    // Fallback: gemini-3.5-flash-lite with ThinkingLevel.MINIMAL.
    private val primaryMacroModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = macroConfig(ThinkingLevel.LOW),
            systemInstruction = systemPrompt
        )
    }

    private val fallbackMacroModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = macroConfig(ThinkingLevel.MINIMAL),
            systemInstruction = systemPrompt
        )
    }

    private val primaryStockModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = stockConfig(ThinkingLevel.LOW),
            systemInstruction = systemPrompt
        )
    }

    private val fallbackStockModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = stockConfig(ThinkingLevel.MINIMAL),
            systemInstruction = systemPrompt
        )
    }

    private fun copilotConfig(level: ThinkingLevel) = generationConfig {
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val copilotSystemPrompt = content {
        text(
            "You are Apex Trader AI's grounded market copilot for Indian NSE equities and global macro. " +
                "Answer concisely and clearly in plain English (short paragraphs or bullet points, no fluff). " +
                "ONLY cite prices, percentages, positions, signals, and headlines provided in the LIVE CONTEXT. " +
                "If a data point is missing or stale, say so transparently. Never invent live numbers or promise guaranteed returns."
        )
    }

    private val primaryCopilotModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = copilotConfig(ThinkingLevel.LOW),
            systemInstruction = copilotSystemPrompt
        )
    }

    private val fallbackCopilotModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = copilotConfig(ThinkingLevel.MINIMAL),
            systemInstruction = copilotSystemPrompt
        )
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_REGEX.containsMatchIn(msg)) return false
            return TRANSIENT_HTTP_REGEX.containsMatchIn(msg) || TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun streamJsonWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        prompt: String
    ): String {
        val execute: suspend (GenerativeModel) -> String = { model ->
            val buf = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val txt = chunk.text
                if (!txt.isNullOrEmpty()) buf.append(txt)
            }
            buf.toString()
        }
        return try {
            withTimeout(PRIMARY_TIMEOUT_MS) { execute(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; failing over", e)
            withTimeout(FALLBACK_TIMEOUT_MS) { execute(fallback) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient error; failing over", e)
            withTimeout(FALLBACK_TIMEOUT_MS) { execute(fallback) }
        }
    }

    suspend fun analyzeGlobalMacro(
        headlines: List<NewsArticleItem>,
        indices: List<QuoteSnapshot>,
        macroQuotes: List<MacroIndicatorQuote> = emptyList(),
        advancing: Int,
        declining: Int,
        bullishSignalsCount: Int,
        bearishSignalsCount: Int
    ): MacroWorldAnalysis {
        val idxSummary = indices.joinToString("\n") { q ->
            "- ${q.name}: ${String.format("%.2f", q.price)} (${String.format("%+.2f", q.changePct)}%) | ML=${q.predictedClass.label} (${String.format("%.1f", q.confidence * 100)}%)"
        }.ifBlank { "- Indices loading" }

        val macroSummary = macroQuotes.joinToString("\n") { m ->
            "- ${m.label}: ${m.unitPrefix}${String.format("%.${m.decimals}f", m.price)} (${String.format("%+.2f", m.changePct)}%)"
        }.ifBlank { "- Live global macro quotes unavailable" }

        val newsBlock = if (headlines.isEmpty()) {
            "No live RSS headlines could be retrieved. Explicitly note limited news visibility."
        } else {
            headlines.joinToString("\n") { h ->
                "- [${h.source} | ${MarketTime.formatIstShort(h.publishedAtUtc)}] ${h.title}"
            }
        }

        val prompt = """
            Analyze today's global world events and Indian NSE market conditions as of ${MarketTime.formatIstFull(MarketTime.nowUtcMillis())}.

            LIVE INDEX SNAPSHOT:
            $idxSummary
            Tracked NSE Breadth: $advancing Advancing vs $declining Declining
            Active Quant Signals: $bullishSignalsCount BUY vs $bearishSignalsCount SELL

            LIVE GLOBAL MACRO INDICATORS:
            $macroSummary

            VERIFIED DAILY WORLD & MARKET HEADLINES (${headlines.size}):
            $newsBlock

            Identify how global macro events (central banks, inflation, crude oil, currencies, India VIX, US indices, geopolitics, tariffs, earnings) interact with NSE equities today and produce the structured JSON assessment.
        """.trimIndent()

        val rawJson = streamJsonWithFallback(primaryMacroModel, fallbackMacroModel, prompt)
        if (rawJson.isBlank()) error("AI returned an empty macro analysis.")

        val obj = JSONObject(rawJson)
        val driversArr = obj.optJSONArray("drivers")
        val drivers = buildList {
            if (driversArr != null) {
                for (i in 0 until driversArr.length()) {
                    val d = driversArr.optJSONObject(i) ?: continue
                    add(
                        MacroEventDriver(
                            event = d.optString("event"),
                            sectorImpact = d.optString("sectorImpact"),
                            polarity = d.optString("polarity", "NEUTRAL"),
                            whyItMatters = d.optString("whyItMatters")
                        )
                    )
                }
            }
        }
        val risksArr = obj.optJSONArray("keyRisks")
        val risks = buildList {
            if (risksArr != null) {
                for (i in 0 until risksArr.length()) {
                    val r = risksArr.optString(i)
                    if (r.isNotBlank()) add(r)
                }
            }
        }

        return MacroWorldAnalysis(
            globalBias = obj.optString("globalBias", "MIXED"),
            macroImpactScore = obj.optInt("macroImpactScore", 0).coerceIn(-100, 100),
            niftyShortTermTilt = obj.optString("niftyShortTermTilt", "NEUTRAL"),
            executiveSummary = obj.optString("executiveSummary"),
            drivers = drivers,
            keyRisks = risks,
            combinedSignalGuidance = obj.optString("combinedSignalGuidance"),
            sourceHeadlinesCount = headlines.size,
            generatedAtUtc = MarketTime.nowUtcMillis()
        )
    }

    suspend fun analyzeStockWithNews(
        summary: SymbolAnalysisSummary,
        stockHeadlines: List<NewsArticleItem>,
        globalHeadlines: List<NewsArticleItem>
    ): StockMacroVerdict {
        val stockNewsText = stockHeadlines.take(8).joinToString("\n") { "- [${it.source}] ${it.title}" }
            .ifBlank { "- No company-specific RSS headlines returned." }
        val macroNewsText = globalHeadlines.take(6).joinToString("\n") { "- [${it.source}] ${it.title}" }
            .ifBlank { "- No global macro headlines available." }

        val prompt = """
            Provide a risk-aware combined quantitative + news verdict for ${summary.symbol} (${summary.displayName}) as of ${MarketTime.formatIstFull(MarketTime.nowUtcMillis())}.

            QUANT ML & TECHNICAL SUMMARY:
            - Price: ₹${String.format("%.2f", summary.price)}
            - Market Regime: ${summary.regime}
            - Ensemble ML Prediction: ${summary.predictedClass} (${String.format("%.1f", summary.confidencePct)}% calibrated prob, ${String.format("%.0f", summary.agreementPct)}% model agreement)
            - Risk-Gated Signal: ${summary.signalAction}
            - Indicators: ${summary.technicalSummary}

            COMPANY-SPECIFIC HEADLINES:
            $stockNewsText

            GLOBAL MACRO HEADLINES:
            $macroNewsText
        """.trimIndent()

        val rawJson = streamJsonWithFallback(primaryStockModel, fallbackStockModel, prompt)
        if (rawJson.isBlank()) error("AI returned an empty stock verdict.")

        val obj = JSONObject(rawJson)
        return StockMacroVerdict(
            symbol = summary.symbol,
            combinedBias = obj.optString("combinedBias", "NEUTRAL"),
            headlineSentimentScore = obj.optInt("headlineSentimentScore", 0).coerceIn(-100, 100),
            rationale = obj.optString("rationale"),
            worldEventImpact = obj.optString("worldEventImpact"),
            keyRisk = obj.optString("keyRisk"),
            sourceHeadlinesCount = stockHeadlines.size + globalHeadlines.size,
            generatedAtUtc = MarketTime.nowUtcMillis()
        )
    }

    /**
     * Streams grounded plain-English answers for the Ask AI Market Assistant chat panel.
     */
    suspend fun streamCopilotAnswer(
        question: String,
        liveContextSummary: String,
        onPartialText: (String) -> Unit
    ): String {
        val prompt = """
            LIVE MARKET & PORTFOLIO CONTEXT (${MarketTime.formatIstFull(MarketTime.nowUtcMillis())}):
            $liveContextSummary

            USER QUESTION:
            $question
        """.trimIndent()

        val runStream: suspend (GenerativeModel) -> String = { model ->
            val buf = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val txt = chunk.text
                if (!txt.isNullOrEmpty()) {
                    buf.append(txt)
                    onPartialText(buf.toString())
                }
            }
            buf.toString()
        }

        val answer = try {
            withTimeout(PRIMARY_TIMEOUT_MS) { runStream(primaryCopilotModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Copilot primary timed out; failing over", e)
            withTimeout(FALLBACK_TIMEOUT_MS) { runStream(fallbackCopilotModel) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) throw e
            Log.w(TAG, "Copilot primary hit transient error; failing over", e)
            withTimeout(FALLBACK_TIMEOUT_MS) { runStream(fallbackCopilotModel) }
        }
        if (answer.isBlank()) error("AI assistant returned an empty reply.")
        return answer
    }

    companion object {
        fun driversToJson(drivers: List<MacroEventDriver>): String {
            val arr = JSONArray()
            for (d in drivers) {
                arr.put(
                    JSONObject()
                        .put("event", d.event)
                        .put("sectorImpact", d.sectorImpact)
                        .put("polarity", d.polarity)
                        .put("whyItMatters", d.whyItMatters)
                )
            }
            return arr.toString()
        }

        fun risksToJson(risks: List<String>): String {
            val arr = JSONArray()
            for (r in risks) arr.put(r)
            return arr.toString()
        }

        fun driversFromJson(raw: String): List<MacroEventDriver> = runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        MacroEventDriver(
                            event = o.optString("event"),
                            sectorImpact = o.optString("sectorImpact"),
                            polarity = o.optString("polarity", "NEUTRAL"),
                            whyItMatters = o.optString("whyItMatters")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())

        fun risksFromJson(raw: String): List<String> = runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i)
                    if (s.isNotBlank()) add(s)
                }
            }
        }.getOrDefault(emptyList())
    }
}

