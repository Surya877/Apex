package com.example.data.news

import android.util.Xml
import com.example.domain.NewsArticleItem
import com.example.domain.NewsFeedState
import com.example.domain.SentimentLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Optional authorized public RSS news collector with transparent lexicon sentiment scoring.
 * Never fabricates articles — clearly reports Unavailable if network/feed fails.
 */
class NewsSentimentService(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
) {
    private val positiveTerms = setOf(
        "surge", "surges", "rally", "rallies", "gain", "gains", "profit", "beat", "beats",
        "upgrade", "upgraded", "bullish", "record", "growth", "strong", "buy", "outperform",
        "expansion", "dividend", "order win", "deal", "positive", "jump", "soar", "high"
    )
    private val negativeTerms = setOf(
        "fall", "falls", "drop", "drops", "slump", "loss", "miss", "misses", "downgrade",
        "downgraded", "bearish", "weak", "sell", "underperform", "penalty", "fine", "probe",
        "decline", "plunge", "risk", "concern", "cut", "low", "crash", "warning", "debt"
    )

    suspend fun fetchGlobalMacroHeadlines(): NewsFeedState =
        withContext(Dispatchers.IO) {
            val queries = listOf(
                "India stock market NIFTY RBI economy",
                "Federal Reserve interest rates crude oil USD INR global markets",
                "world geopolitics tariffs inflation equity markets"
            )
            val collected = linkedMapOf<String, NewsArticleItem>()
            var lastError: String? = null

            for (q in queries) {
                try {
                    val encoded = URLEncoder.encode(q, "UTF-8")
                    val url = "https://news.google.com/rss/search?q=$encoded&hl=en-IN&gl=IN&ceid=IN:en"
                    val request = Request.Builder()
                        .url(url)
                        .header("User-Agent", "Mozilla/5.0 ApexTraderAI/1.2")
                        .build()
                    httpClient.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            lastError = "RSS HTTP ${response.code}"
                        } else {
                            val xml = response.body?.string().orEmpty()
                            parseRss("GLOBAL_MACRO", xml).take(6).forEach { art ->
                                collected.putIfAbsent(art.title.lowercase(Locale.ENGLISH), art)
                            }
                        }
                    }
                } catch (e: Exception) {
                    lastError = e.javaClass.simpleName
                }
            }

            if (collected.isEmpty()) {
                NewsFeedState.Unavailable(
                    "Daily world news RSS unavailable (${lastError ?: "network error"}). Never fabricated."
                )
            } else {
                NewsFeedState.Loaded(
                    collected.values.sortedByDescending { it.publishedAtUtc }.take(18),
                    System.currentTimeMillis()
                )
            }
        }

    suspend fun fetchSymbolNews(symbol: String, displayName: String): NewsFeedState =
        withContext(Dispatchers.IO) {
            try {
                val query = URLEncoder.encode("$displayName NSE stock", "UTF-8")
                val url = "https://news.google.com/rss/search?q=$query&hl=en-IN&gl=IN&ceid=IN:en"
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0 ApexTraderAI/1.0")
                    .build()

                val xml = httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@withContext NewsFeedState.Unavailable(
                            "News RSS returned HTTP ${response.code}. Sentiment offline."
                        )
                    }
                    response.body?.string() ?: return@withContext NewsFeedState.Unavailable(
                        "Empty news response. Sentiment unavailable."
                    )
                }

                val articles = parseRss(symbol, xml).take(12)
                if (articles.isEmpty()) {
                    NewsFeedState.Unavailable("No recent verified articles returned for $symbol.")
                } else {
                    NewsFeedState.Loaded(articles, System.currentTimeMillis())
                }
            } catch (e: Exception) {
                NewsFeedState.Unavailable(
                    "News provider unavailable (${e.javaClass.simpleName}). Sentiment disabled — never fabricated."
                )
            }
        }

    fun scoreSentiment(text: String): Pair<SentimentLabel, Double> {
        val tokens = text.lowercase(Locale.ENGLISH).split(Regex("[^a-z]+")).filter { it.isNotBlank() }
        var pos = 0
        var neg = 0
        for (t in tokens) {
            if (t in positiveTerms) pos++
            if (t in negativeTerms) neg++
        }
        val total = pos + neg
        if (total == 0) return SentimentLabel.NEUTRAL to 0.0
        val score = ((pos - neg).toDouble() / total.toDouble()).coerceIn(-1.0, 1.0)
        val label = when {
            score > 0.2 -> SentimentLabel.POSITIVE
            score < -0.2 -> SentimentLabel.NEGATIVE
            else -> SentimentLabel.NEUTRAL
        }
        return label to score
    }

    private fun parseRss(symbol: String, xml: String): List<NewsArticleItem> {
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(xml))
        val items = mutableListOf<NewsArticleItem>()
        var inItem = false
        var title = ""
        var link = ""
        var source = "News RSS"
        var pubDate = ""
        var currentTag = ""

        val dateFormat = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss z", Locale.ENGLISH)

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    currentTag = parser.name
                    if (currentTag == "item") {
                        inItem = true
                        title = ""
                        link = ""
                        source = "News RSS"
                        pubDate = ""
                    }
                }
                XmlPullParser.TEXT -> if (inItem) {
                    val txt = parser.text ?: ""
                    when (currentTag) {
                        "title" -> title += txt
                        "link" -> link += txt
                        "source" -> source = txt.trim().ifBlank { source }
                        "pubDate" -> pubDate += txt
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "item" && inItem) {
                        val cleanTitle = title.trim()
                        if (cleanTitle.isNotBlank()) {
                            val ts = runCatching { dateFormat.parse(pubDate.trim())?.time }
                                .getOrNull() ?: System.currentTimeMillis()
                            val (label, score) = scoreSentiment(cleanTitle)
                            items.add(
                                NewsArticleItem(
                                    id = "${symbol}_${cleanTitle.hashCode()}",
                                    symbol = symbol,
                                    title = cleanTitle,
                                    source = source,
                                    publishedAtUtc = ts,
                                    url = link.trim(),
                                    sentiment = label,
                                    sentimentScore = score
                                )
                            )
                        }
                        inItem = false
                    }
                    currentTag = ""
                }
            }
            event = parser.next()
        }
        return items.sortedByDescending { it.publishedAtUtc }
    }
}
