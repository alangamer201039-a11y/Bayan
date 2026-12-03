package com.example.data.remote

import android.util.Xml
import androidx.core.text.HtmlCompat
import com.example.model.AppLanguage
import com.example.model.FeedEndpoint
import com.example.model.IraqRelevanceFilter
import com.example.model.NewsArticle
import com.example.model.NewsCategory
import com.example.model.OfficialFeeds
import com.example.model.SourceTrustLevel
import com.example.model.TrustedSource
import com.example.model.TrustedSources
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.IOException
import java.io.StringReader
import java.net.URLEncoder
import java.nio.charset.Charset
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

data class ProgressiveFeedBatch(
    val articles: List<NewsArticle>,
    val fastBatchCompleted: Boolean,
    val settledCount: Int,
    val totalCount: Int
)

class RssNewsService(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .callTimeout(4, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build(),
    private val translationFilter: NewsTranslationFilter = NewsTranslationFilter(),
    private val articleContentFetcher: ArticleContentFetcher = ArticleContentFetcher(
        client.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(18, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    )
) {
    fun fetchCategoriesProgressively(
        categories: List<NewsCategory>,
        verifiedSourcesOnly: Boolean = true,
        language: AppLanguage = AppLanguage.ARABIC,
        disabledSourceIds: Set<String> = emptySet(),
        sourceTimeoutMs: Long = SOURCE_TIMEOUT_MS,
        fastSourcesThreshold: Int = FAST_SOURCES_THRESHOLD
    ): Flow<ProgressiveFeedBatch> = channelFlow {
        val tasks = buildEndpointTasks(
            categories = categories,
            verifiedSourcesOnly = verifiedSourcesOnly,
            disabledSourceIds = disabledSourceIds
        )
        if (tasks.isEmpty()) {
            send(
                ProgressiveFeedBatch(
                    articles = emptyList(),
                    fastBatchCompleted = true,
                    settledCount = 0,
                    totalCount = 0
                )
            )
            return@channelFlow
        }

        val resultsChannel = Channel<Pair<NewsCategory, List<NewsArticle>>>(capacity = Channel.UNLIMITED)
        val total = tasks.size
        val fastCutoff = fastSourcesThreshold.coerceAtMost(total).coerceAtLeast(1)

        withContext(Dispatchers.IO) {
            supervisorScope {
                tasks.forEach { (cat, endpoint) ->
                    launch {
                        val articles = withTimeoutOrNull(sourceTimeoutMs) {
                            runCatching {
                                fetchAndParseEndpointSuspend(
                                    endpoint = endpoint,
                                    category = cat,
                                    language = language,
                                    disabledSourceIds = disabledSourceIds
                                )
                            }.getOrNull()
                        }.orEmpty()
                        resultsChannel.send(cat to articles)
                    }
                }

                var settled = 0
                var nonEmptyArrived = 0
                var fastCompleted = false
                val seenKeys = mutableSetOf<String>()
                val seenKeysWithImage = mutableSetOf<String>()
                val collectedForEnrichment = mutableListOf<NewsArticle>()

                while (settled < total) {
                    val (_, rawBatch) = resultsChannel.receive()
                    settled++

                    val filteredBatch = filterArticlesForPreferences(
                        articles = rawBatch,
                        verifiedSourcesOnly = verifiedSourcesOnly,
                        disabledSourceIds = disabledSourceIds
                    )
                    val uniqueBatch = filteredBatch.filter { article ->
                        val keys = articleDedupKeys(article)
                        val hasImage = !article.imageUrl.isNullOrBlank()
                        val isNew = keys.none { it in seenKeys }
                        val upgradesImage = hasImage && keys.none { it in seenKeysWithImage }
                        if (isNew || upgradesImage) {
                            seenKeys.addAll(keys)
                            if (hasImage) {
                                seenKeysWithImage.addAll(keys)
                            }
                            true
                        } else {
                            false
                        }
                    }

                    val translatedBatch = if (uniqueBatch.isNotEmpty()) {
                        translationFilter.translateArticles(uniqueBatch, language)
                    } else {
                        emptyList()
                    }

                    if (translatedBatch.isNotEmpty()) {
                        nonEmptyArrived++
                        collectedForEnrichment.addAll(translatedBatch)
                    }

                    if (!fastCompleted && (nonEmptyArrived >= fastCutoff || settled >= total)) {
                        fastCompleted = true
                    }

                    if (translatedBatch.isNotEmpty() || fastCompleted) {
                        send(
                            ProgressiveFeedBatch(
                                articles = translatedBatch,
                                fastBatchCompleted = fastCompleted,
                                settledCount = settled,
                                totalCount = total
                            )
                        )
                    }
                }
                resultsChannel.close()

                // Non-blocking background enrichment after fast feed is already visible, streamed in small chunks
                if (collectedForEnrichment.isNotEmpty()) {
                    val missingImageCandidates = deduplicateArticles(collectedForEnrichment)
                        .filter { (it.imageUrl.isNullOrBlank() || it.fullContent.isNullOrBlank()) && it.link.isNotBlank() }
                    val directMissingImage = missingImageCandidates
                        .filter { it.imageUrl.isNullOrBlank() && !it.link.contains("news.google.com", ignoreCase = true) }
                        .sortedByDescending { it.publishedEpochMs }
                    val googleMissingImage = missingImageCandidates
                        .filter { it.imageUrl.isNullOrBlank() && it.link.contains("news.google.com", ignoreCase = true) }
                        .sortedByDescending { it.publishedEpochMs }
                    val restMissingText = missingImageCandidates
                        .filter { !it.imageUrl.isNullOrBlank() && it.fullContent.isNullOrBlank() }
                        .sortedByDescending { it.publishedEpochMs }

                    val prioritized = (directMissingImage.take(14) + googleMissingImage.take(14) + restMissingText.take(6))
                        .distinctBy { it.id }

                    if (prioritized.isNotEmpty()) {
                        val enrichChannel = Channel<NewsArticle>(capacity = Channel.UNLIMITED)
                        val semaphore = Semaphore(6)
                        val enrichJob = launch {
                            supervisorScope {
                                prioritized.map { article ->
                                    async {
                                        val enrichedArticle = enrichSingleArticle(article, semaphore)
                                        if (enrichedArticle != null &&
                                            (!enrichedArticle.imageUrl.isNullOrBlank() ||
                                                !enrichedArticle.fullContent.isNullOrBlank())
                                        ) {
                                            enrichChannel.send(enrichedArticle)
                                        }
                                    }
                                }.awaitAll()
                            }
                            enrichChannel.close()
                        }

                        val buffer = mutableListOf<NewsArticle>()
                        for (enrichedItem in enrichChannel) {
                            buffer.add(enrichedItem)
                            if (buffer.size >= 4) {
                                val translated = runCatching {
                                    translationFilter.translateArticles(buffer.toList(), language)
                                }.getOrElse { buffer.toList() }
                                buffer.clear()
                                if (translated.isNotEmpty()) {
                                    send(
                                        ProgressiveFeedBatch(
                                            articles = translated,
                                            fastBatchCompleted = true,
                                            settledCount = total,
                                            totalCount = total
                                        )
                                    )
                                }
                            }
                        }
                        if (buffer.isNotEmpty()) {
                            val translated = runCatching {
                                translationFilter.translateArticles(buffer.toList(), language)
                            }.getOrElse { buffer.toList() }
                            buffer.clear()
                            if (translated.isNotEmpty()) {
                                send(
                                    ProgressiveFeedBatch(
                                        articles = translated,
                                        fastBatchCompleted = true,
                                        settledCount = total,
                                        totalCount = total
                                    )
                                )
                            }
                        }
                        enrichJob.join()
                    }
                }
            }
        }
    }

    suspend fun fetchCategoryFeed(
        category: NewsCategory,
        verifiedSourcesOnly: Boolean = true,
        language: AppLanguage = AppLanguage.ARABIC,
        disabledSourceIds: Set<String> = emptySet()
    ): List<NewsArticle> = withContext(Dispatchers.IO) {
        val tasks = buildEndpointTasks(
            categories = listOf(category),
            verifiedSourcesOnly = verifiedSourcesOnly,
            disabledSourceIds = disabledSourceIds
        )
        if (tasks.isEmpty()) return@withContext emptyList()

        supervisorScope {
            val fetchedLists = tasks.map { (cat, endpoint) ->
                async {
                    withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
                        runCatching {
                            fetchAndParseEndpointSuspend(
                                endpoint = endpoint,
                                category = cat,
                                language = language,
                                disabledSourceIds = disabledSourceIds
                            )
                        }.getOrNull()
                    }.orEmpty()
                }
            }.awaitAll()

            val merged = deduplicateArticles(
                filterArticlesForPreferences(
                    articles = fetchedLists.flatten(),
                    verifiedSourcesOnly = verifiedSourcesOnly,
                    disabledSourceIds = disabledSourceIds
                )
            ).sortedWith(
                compareByDescending<NewsArticle> { it.trustLevel == SourceTrustLevel.OFFICIAL }
                    .thenByDescending { it.publishedEpochMs }
            )

            val candidates = merged.take(25)
            val enriched = enrichTopShortArticles(candidates, maxToEnrich = 12)
            translationFilter.translateArticles(enriched, language)
        }
    }

    private fun buildEndpointTasks(
        categories: List<NewsCategory>,
        verifiedSourcesOnly: Boolean,
        disabledSourceIds: Set<String>
    ): List<Pair<NewsCategory, FeedEndpoint>> {
        val seenUrls = mutableSetOf<String>()
        val result = mutableListOf<Pair<NewsCategory, FeedEndpoint>>()
        for (cat in categories) {
            val configuredFeeds = OfficialFeeds.unifiedFeedsFor(cat, disabledSourceIds)
            val endpoints: List<FeedEndpoint> = if (verifiedSourcesOnly) {
                configuredFeeds
            } else {
                val queries = listOfNotNull(cat.rssQuery, cat.rssQueryCkb).distinct()
                val fallbackEndpoints = queries.map { q ->
                    val encoded = URLEncoder.encode(q, "UTF-8")
                    FeedEndpoint(
                        url = "https://news.google.com/rss/search?q=$encoded&hl=ar&gl=IQ&ceid=IQ:ar",
                        filterIraqOnly = true
                    )
                }
                fallbackEndpoints + configuredFeeds
            }
            for (endpoint in endpoints) {
                if (seenUrls.add(endpoint.url)) {
                    result.add(cat to endpoint)
                }
            }
        }
        return result
    }

    private fun filterArticlesForPreferences(
        articles: List<NewsArticle>,
        verifiedSourcesOnly: Boolean,
        disabledSourceIds: Set<String>
    ): List<NewsArticle> {
        val iraqValid = articles.filter { article ->
            IraqRelevanceFilter.isRelatedToIraq(article) &&
                !TrustedSources.isRemovedLegacySource(article.sourceDomain, article.link)
        }
        val userEnabled = if (disabledSourceIds.isEmpty()) {
            iraqValid
        } else {
            iraqValid.filter { article ->
                val matched = TrustedSources.findMatch(article.source, article.sourceDomain, article.link)
                matched == null || matched.id !in disabledSourceIds
            }
        }
        return if (verifiedSourcesOnly) {
            userEnabled.filter { it.trustLevel != SourceTrustLevel.GENERAL }
                .ifEmpty { userEnabled }
        } else {
            userEnabled
        }
    }

    private suspend fun enrichSingleArticle(
        article: NewsArticle,
        semaphore: Semaphore
    ): NewsArticle? {
        val extracted = semaphore.withPermit {
            withTimeoutOrNull(ENRICH_TIMEOUT_MS) {
                runCatching {
                    articleContentFetcher.fetchFullArticle(
                        articleUrl = article.link,
                        titleHint = article.originalTitle.ifBlank { article.title }
                    )
                }.getOrNull()
            }
        } ?: return null

        val hasNewText = extracted.fullText.isNotBlank()
        val bestFullText = if (hasNewText && (article.fullContent.isNullOrBlank() || extracted.fullText.length > article.fullContent.length)) {
            extracted.fullText
        } else {
            article.fullContent
        }
        val detectedLang = if (hasNewText) {
            NewsTranslationFilter.detectLanguage(bestFullText.orEmpty())
        } else {
            AppLanguage.fromCode(article.originalLanguageCode)
        }
        val updatedSummary = article.summary.ifBlank { extracted.leadSummary }
        val updatedOriginalSummary = article.originalSummary.ifBlank { extracted.leadSummary }
        val updatedImageUrl = article.imageUrl?.takeIf { it.isNotBlank() } ?: extracted.imageUrl
        return article.copy(
            summary = updatedSummary,
            fullContent = bestFullText,
            originalSummary = updatedOriginalSummary,
            originalFullContent = bestFullText ?: article.originalFullContent,
            originalLanguageCode = detectedLang.code,
            imageUrl = updatedImageUrl
        )
    }

    private suspend fun enrichTopShortArticles(
        articles: List<NewsArticle>,
        maxToEnrich: Int
    ): List<NewsArticle> = supervisorScope {
        val targetIds = articles
            .filter { (it.fullContent.isNullOrBlank() || it.imageUrl.isNullOrBlank()) && it.link.isNotBlank() }
            .take(maxToEnrich)
            .map { it.id }
            .toSet()

        if (targetIds.isEmpty()) return@supervisorScope articles

        val semaphore = Semaphore(6)
        articles.map { article ->
            if (article.id !in targetIds) {
                async { article }
            } else {
                async {
                    enrichSingleArticle(article, semaphore) ?: article
                }
            }
        }.awaitAll()
    }

    private suspend fun fetchAndParseEndpointSuspend(
        endpoint: FeedEndpoint,
        category: NewsCategory,
        language: AppLanguage,
        disabledSourceIds: Set<String>
    ): List<NewsArticle> {
        val directResult = executeSuspendGet(
            url = endpoint.url,
            acceptHeader = "application/rss+xml, application/atom+xml, application/xml, text/xml;q=0.9, */*;q=0.8"
        )
        if (directResult is FetchAttempt.Success) {
            val cleanXml = sanitizeXmlPayload(directResult.body)
            if (cleanXml.isNotEmpty()) {
                val parsed = runCatching {
                    parseRssXml(cleanXml, category, endpoint.forcedSource, language)
                }.getOrNull()
                if (!parsed.isNullOrEmpty()) {
                    return filterEndpointResults(parsed, endpoint.filterIraqOnly, disabledSourceIds)
                }
            }
        }

        // Fast CORS/JSON fallback within remaining per-source timeout budget
        val fallbackUrls = buildCorsFallbackUrls(endpoint.url)
        for (relayUrl in fallbackUrls) {
            val relayOutcome = executeSuspendGet(
                url = relayUrl,
                acceptHeader = "application/json, application/rss+xml, application/xml, text/xml;q=0.9, */*;q=0.8"
            )
            val body = (relayOutcome as? FetchAttempt.Success)?.body ?: continue
            val parsed = parseRelayPayload(relayUrl, body, category, endpoint.forcedSource, language)
            if (!parsed.isNullOrEmpty()) {
                return filterEndpointResults(parsed, endpoint.filterIraqOnly, disabledSourceIds)
            }
        }
        return emptyList()
    }

    internal fun fetchAndParseEndpoint(
        endpoint: FeedEndpoint,
        category: NewsCategory,
        language: AppLanguage
    ): List<NewsArticle> {
        // Tier 1: Direct fetch with realistic headers + 1 retry on transient server/network glitches
        val directResult = executeDirectWithRetry(endpoint.url)
        if (directResult != null) {
            val cleanXml = sanitizeXmlPayload(directResult)
            if (cleanXml.isNotEmpty()) {
                val parsed = runCatching {
                    parseRssXml(cleanXml, category, endpoint.forcedSource, language)
                }.getOrNull()
                if (!parsed.isNullOrEmpty()) {
                    return filterEndpointResults(parsed, endpoint.filterIraqOnly)
                }
            }
        }

        // Tier 2: Public CORS-safe relay & JSON-bridge fallbacks when origin blocks direct access (403/CORS/WAF/TLS)
        val fallbackUrls = buildCorsFallbackUrls(endpoint.url)
        for (relayUrl in fallbackUrls) {
            val body = executeSingleTextGet(
                url = relayUrl,
                acceptHeader = "application/json, application/rss+xml, application/xml, text/xml;q=0.9, */*;q=0.8"
            ) ?: continue

            val parsed = parseRelayPayload(relayUrl, body, category, endpoint.forcedSource, language)
            if (!parsed.isNullOrEmpty()) {
                return filterEndpointResults(parsed, endpoint.filterIraqOnly)
            }
        }

        return emptyList()
    }

    private fun parseRelayPayload(
        relayUrl: String,
        body: String,
        category: NewsCategory,
        forcedSource: TrustedSource?,
        language: AppLanguage
    ): List<NewsArticle>? {
        return if (relayUrl.contains("api.rss2json.com", ignoreCase = true)) {
            runCatching {
                parseRss2Json(body, category, forcedSource, language)
            }.getOrNull()
        } else {
            val cleanXml = sanitizeXmlPayload(body)
            if (cleanXml.isNotEmpty()) {
                runCatching {
                    parseRssXml(cleanXml, category, forcedSource, language)
                }.getOrNull()
            } else {
                null
            }
        }
    }

    private fun filterEndpointResults(
        parsed: List<NewsArticle>,
        filterIraqOnly: Boolean,
        disabledSourceIds: Set<String> = emptySet()
    ): List<NewsArticle> {
        return parsed.filter { article ->
            val iraqOk = !filterIraqOnly || IraqRelevanceFilter.isRelatedToIraq(article)
            val notRemoved = !TrustedSources.isRemovedLegacySource(article.sourceDomain, article.link)
            val notDisabled = if (disabledSourceIds.isEmpty()) {
                true
            } else {
                val matched = TrustedSources.findMatch(article.source, article.sourceDomain, article.link)
                matched == null || matched.id !in disabledSourceIds
            }
            iraqOk && notRemoved && notDisabled
        }
    }

    private suspend fun executeSuspendGet(url: String, acceptHeader: String): FetchAttempt {
        val request = Request.Builder()
            .url(url)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
            )
            .header("Accept", acceptHeader)
            .header("Accept-Language", "ar-IQ,ar;q=0.95,ckb;q=0.9,en;q=0.7")
            .header("Cache-Control", "no-cache")
            .header("Pragma", "no-cache")
            .build()

        return suspendCancellableCoroutine { cont ->
            val call = client.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) {
                        cont.resume(FetchAttempt.Retryable)
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { res ->
                        val outcome = if (res.isSuccessful) {
                            val bytes = res.body?.bytes()
                            if (bytes != null) {
                                FetchAttempt.Success(decodeXmlBytes(bytes, res.header("Content-Type")))
                            } else {
                                FetchAttempt.Empty
                            }
                        } else if (res.code == 429 || res.code in 500..599) {
                            FetchAttempt.Retryable
                        } else {
                            FetchAttempt.Blocked
                        }
                        if (cont.isActive) {
                            cont.resume(outcome)
                        }
                    }
                }
            })
        }
    }

    private fun executeDirectWithRetry(url: String): String? {
        repeat(2) { attempt ->
            val request = Request.Builder()
                .url(url)
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                )
                .header(
                    "Accept",
                    "application/rss+xml, application/atom+xml, application/xml, text/xml;q=0.9, */*;q=0.8"
                )
                .header("Accept-Language", "ar-IQ,ar;q=0.95,ckb;q=0.9,en;q=0.7")
                .header("Cache-Control", "no-cache")
                .header("Pragma", "no-cache")
                .build()

            val outcome = runCatching {
                client.newCall(request).execute().use { response ->
                    val code = response.code
                    if (response.isSuccessful) {
                        val bytes = response.body?.bytes() ?: return@use FetchAttempt.Empty
                        FetchAttempt.Success(decodeXmlBytes(bytes, response.header("Content-Type")))
                    } else if (code == 429 || code in 500..599) {
                        FetchAttempt.Retryable
                    } else {
                        FetchAttempt.Blocked
                    }
                }
            }.getOrElse { FetchAttempt.Retryable }

            when (outcome) {
                is FetchAttempt.Success -> return outcome.body
                FetchAttempt.Blocked, FetchAttempt.Empty -> return null
                FetchAttempt.Retryable -> if (attempt == 0) {
                    runCatching { Thread.sleep(150L) }
                }
            }
        }
        return null
    }

    private fun executeSingleTextGet(url: String, acceptHeader: String): String? {
        val request = Request.Builder()
            .url(url)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
            )
            .header("Accept", acceptHeader)
            .header("Accept-Language", "ar-IQ,ar;q=0.95,ckb;q=0.9,en;q=0.7")
            .build()

        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val bytes = response.body?.bytes() ?: return@use null
                decodeXmlBytes(bytes, response.header("Content-Type"))
            }
        }.getOrNull()
    }

    private sealed interface FetchAttempt {
        data class Success(val body: String) : FetchAttempt
        data object Retryable : FetchAttempt
        data object Blocked : FetchAttempt
        data object Empty : FetchAttempt
    }

    internal fun buildCorsFallbackUrls(feedUrl: String): List<String> {
        val encoded = URLEncoder.encode(feedUrl, "UTF-8")
        return listOf(
            "https://api.allorigins.win/raw?url=$encoded",
            "https://api.rss2json.com/v1/api.json?rss_url=$encoded",
            "https://corsproxy.io/?$encoded"
        )
    }

    internal fun sanitizeXmlPayload(raw: String): String {
        if (raw.isBlank()) return ""
        val withoutBom = raw.trimStart('\uFEFF', '\u200B', '\u200E', '\u200F').trim()
        val xmlDeclIdx = withoutBom.indexOf("<?xml", ignoreCase = true)
        val rootStartIdx = listOf("<rss", "<feed", "<rdf:rdf", "<urlset")
            .map { withoutBom.indexOf(it, ignoreCase = true) }
            .filter { it >= 0 }
            .minOrNull() ?: -1
        val startIdx = when {
            xmlDeclIdx >= 0 && (rootStartIdx < 0 || xmlDeclIdx < rootStartIdx) -> xmlDeclIdx
            rootStartIdx >= 0 -> rootStartIdx
            else -> withoutBom.indexOf('<')
        }
        if (startIdx < 0) return ""
        val xml = if (startIdx > 0) withoutBom.substring(startIdx) else withoutBom
        val sampleLower = xml.take(1500).lowercase(Locale.ROOT)
        // Reject HTML WAF/Cloudflare challenge responses pretending to be RSS
        if (sampleLower.contains("<!doctype html") &&
            !sampleLower.contains("<rss") &&
            !sampleLower.contains("<feed") &&
            !sampleLower.contains("<urlset")
        ) {
            return ""
        }
        val hasFeedMarkers = sampleLower.contains("<rss") ||
            sampleLower.contains("<feed") ||
            sampleLower.contains("<rdf:rdf") ||
            sampleLower.contains("<urlset") ||
            xml.contains("<item", ignoreCase = true) ||
            xml.contains("<entry", ignoreCase = true) ||
            xml.contains("<url>", ignoreCase = true)
        return if (hasFeedMarkers) xml else ""
    }

    internal fun decodeXmlBytes(bytes: ByteArray, contentType: String?): String {
        val headerCharset = extractCharsetName(contentType)
        val asciiHead = String(bytes, 0, bytes.size.coerceAtMost(256), Charsets.ISO_8859_1)
        val xmlDeclCharset = xmlEncodingRegex.find(asciiHead)?.groupValues?.getOrNull(1)?.trim()
        val chosenCharset = listOfNotNull(headerCharset, xmlDeclCharset)
            .firstNotNullOfOrNull { name -> runCatching { Charset.forName(name) }.getOrNull() }
            ?: Charsets.UTF_8
        return String(bytes, chosenCharset)
    }

    private fun extractCharsetName(contentType: String?): String? {
        if (contentType.isNullOrBlank()) return null
        return contentTypeCharsetRegex.find(contentType)?.groupValues?.getOrNull(1)?.trim()
    }

    internal fun parseRss2Json(
        jsonStr: String,
        category: NewsCategory,
        forcedSource: TrustedSource? = null,
        language: AppLanguage = AppLanguage.ARABIC
    ): List<NewsArticle> {
        val root = JSONObject(jsonStr)
        val status = root.optString("status", "").lowercase(Locale.ROOT)
        if (status.isNotBlank() && status != "ok") return emptyList()

        val feedObj = root.optJSONObject("feed")
        val feedTitle = feedObj?.optString("title", "").orEmpty()
        val feedUrl = feedObj?.optString("link", "").orEmpty()
            .ifBlank { feedObj?.optString("url", "").orEmpty() }
        val items = root.optJSONArray("items") ?: return emptyList()

        val nowMs = System.currentTimeMillis()
        val results = mutableListOf<NewsArticle>()
        for (i in 0 until items.length().coerceAtMost(15)) {
            val item = items.optJSONObject(i) ?: continue
            val enclosureObj = item.optJSONObject("enclosure")
            val enclosureUrl = enclosureObj?.optString("link", "").orEmpty()
                .ifBlank { enclosureObj?.optString("url", "").orEmpty() }
            val thumbnail = item.optString("thumbnail", "")
            val description = item.optString("description", "")
            val content = item.optString("content", "")

            val article = buildArticle(
                rawTitle = item.optString("title", ""),
                rawLink = item.optString("link", "").ifBlank { item.optString("guid", "") },
                rawPubDate = item.optString("pubDate", ""),
                rawDescription = description,
                rawSummary = "",
                rawContent = content,
                rawContentEncoded = "",
                rawSource = item.optString("author", "").ifBlank { feedTitle },
                rawSourceUrl = feedUrl,
                rawImageCandidates = listOf(thumbnail, enclosureUrl),
                category = category,
                forcedSource = forcedSource,
                language = language,
                nowMs = nowMs
            )
            if (article != null) {
                results.add(article)
            }
        }
        return results
    }

    internal fun parseRssXml(
        xml: String,
        category: NewsCategory,
        forcedSource: TrustedSource? = null,
        language: AppLanguage = AppLanguage.ARABIC
    ): List<NewsArticle> {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(StringReader(xml))

        val articles = mutableListOf<NewsArticle>()
        var insideItem = false
        var insideSitemapUrl = false
        var insideItemImage = false
        var rawTitle = ""
        var rawLink = ""
        var rawPubDate = ""
        var rawDescription = ""
        var rawSummary = ""
        var rawContent = ""
        var rawContentEncoded = ""
        var rawSource = ""
        var rawSourceUrl = ""
        val rawMediaContentUrls = mutableListOf<String>()
        val rawMediaThumbnailUrls = mutableListOf<String>()
        val rawEnclosureUrls = mutableListOf<String>()
        val rawItemImageUrls = mutableListOf<String>()

        val nowMs = System.currentTimeMillis()
        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when (val tagName = parser.name.lowercase(Locale.ROOT)) {
                        "item", "entry" -> {
                            insideItem = true
                            insideSitemapUrl = false
                            insideItemImage = false
                            rawTitle = ""
                            rawLink = ""
                            rawPubDate = ""
                            rawDescription = ""
                            rawSummary = ""
                            rawContent = ""
                            rawContentEncoded = ""
                            rawSource = ""
                            rawSourceUrl = ""
                            rawMediaContentUrls.clear()
                            rawMediaThumbnailUrls.clear()
                            rawEnclosureUrls.clear()
                            rawItemImageUrls.clear()
                        }
                        "url" -> if (!insideItem) {
                            insideItem = true
                            insideSitemapUrl = true
                            insideItemImage = false
                            rawTitle = ""
                            rawLink = ""
                            rawPubDate = ""
                            rawDescription = ""
                            rawSummary = ""
                            rawContent = ""
                            rawContentEncoded = ""
                            rawSource = ""
                            rawSourceUrl = ""
                            rawMediaContentUrls.clear()
                            rawMediaThumbnailUrls.clear()
                            rawEnclosureUrls.clear()
                            rawItemImageUrls.clear()
                        } else if (insideItemImage) {
                            val textUrl = safeNextText(parser).trim()
                            if (textUrl.isNotBlank()) rawItemImageUrls.add(textUrl)
                        }
                        "loc" -> if (insideItem && !insideItemImage && rawLink.isBlank()) {
                            rawLink = safeNextText(parser).trim()
                        }
                        "title", "news:title" -> if (insideItem && (tagName == "title" || rawTitle.isBlank())) {
                            rawTitle = safeNextText(parser)
                        }
                        "link" -> if (insideItem) {
                            val rel = parser.getAttributeValue(null, "rel").orEmpty().lowercase(Locale.ROOT)
                            val type = parser.getAttributeValue(null, "type").orEmpty().lowercase(Locale.ROOT)
                            val href = parser.getAttributeValue(null, "href").orEmpty()
                            if (rel == "enclosure" && (type.startsWith("image/") || isLikelyImageUrl(href))) {
                                if (href.isNotBlank()) rawEnclosureUrls.add(href)
                            } else if (rawLink.isBlank() || rel == "alternate" || rel.isBlank()) {
                                rawLink = if (href.isNotBlank()) href else safeNextText(parser)
                            }
                        }
                        "pubdate", "published", "updated", "news:publication_date", "lastmod", "dc:date" ->
                            if (insideItem && rawPubDate.isBlank()) {
                                rawPubDate = safeNextText(parser)
                            }
                        "description" -> if (insideItem && rawDescription.isBlank()) {
                            rawDescription = safeNextText(parser)
                        }
                        "summary" -> if (insideItem && rawSummary.isBlank()) {
                            rawSummary = safeNextText(parser)
                        }
                        "content" -> if (insideItem && rawContent.isBlank()) {
                            rawContent = safeNextText(parser)
                        }
                        "content:encoded" -> if (insideItem && rawContentEncoded.isBlank()) {
                            rawContentEncoded = safeNextText(parser)
                        }
                        "source" -> if (insideItem) {
                            rawSourceUrl = parser.getAttributeValue(null, "url").orEmpty()
                            rawSource = safeNextText(parser)
                        }
                        "news:name" -> if (insideItem && rawSource.isBlank()) {
                            rawSource = safeNextText(parser)
                        }
                        "media:content" -> if (insideItem) {
                            val url = parser.getAttributeValue(null, "url").orEmpty()
                            val medium = parser.getAttributeValue(null, "medium").orEmpty().lowercase(Locale.ROOT)
                            val type = parser.getAttributeValue(null, "type").orEmpty().lowercase(Locale.ROOT)
                            val isNonImage = medium == "video" || medium == "audio" ||
                                type.startsWith("video/") || type.startsWith("audio/")
                            if (url.isNotBlank() && !isNonImage) {
                                rawMediaContentUrls.add(url)
                            }
                        }
                        "media:thumbnail" -> if (insideItem) {
                            val url = parser.getAttributeValue(null, "url").orEmpty()
                                .ifBlank { parser.getAttributeValue(null, "href").orEmpty() }
                            if (url.isNotBlank()) rawMediaThumbnailUrls.add(url)
                        }
                        "enclosure" -> if (insideItem) {
                            val url = parser.getAttributeValue(null, "url").orEmpty()
                            val type = parser.getAttributeValue(null, "type").orEmpty().lowercase(Locale.ROOT)
                            val isNonImage = type.startsWith("video/") || type.startsWith("audio/")
                            if (url.isNotBlank() && !isNonImage &&
                                (type.startsWith("image/") || type.isBlank() || type == "application/octet-stream")
                            ) {
                                rawEnclosureUrls.add(url)
                            }
                        }
                        "itunes:image", "media:image" -> if (insideItem) {
                            val href = parser.getAttributeValue(null, "href").orEmpty()
                                .ifBlank { parser.getAttributeValue(null, "url").orEmpty() }
                            if (href.isNotBlank()) rawItemImageUrls.add(href)
                        }
                        "image:loc" -> if (insideItem) {
                            val textUrl = safeNextText(parser).trim()
                            if (textUrl.isNotBlank()) rawItemImageUrls.add(textUrl)
                        }
                        "thumb", "thumbnail", "photo", "featured_image", "image_url" -> if (insideItem) {
                            val attrUrl = parser.getAttributeValue(null, "url").orEmpty()
                                .ifBlank { parser.getAttributeValue(null, "src").orEmpty() }
                            val textUrl = attrUrl.ifBlank { safeNextText(parser).trim() }
                            if (textUrl.isNotBlank()) rawItemImageUrls.add(textUrl)
                        }
                        "image", "image:image" -> if (insideItem) {
                            insideItemImage = true
                            val attrUrl = parser.getAttributeValue(null, "url").orEmpty()
                                .ifBlank { parser.getAttributeValue(null, "href").orEmpty() }
                                .ifBlank { parser.getAttributeValue(null, "src").orEmpty() }
                            if (attrUrl.isNotBlank()) {
                                rawItemImageUrls.add(attrUrl)
                            }
                        }
                    }
                }
                XmlPullParser.TEXT -> if (insideItem && insideItemImage) {
                    val directText = parser.text.orEmpty().trim()
                    if (directText.startsWith("http://", ignoreCase = true) ||
                        directText.startsWith("https://", ignoreCase = true) ||
                        directText.startsWith("//") ||
                        directText.startsWith("/")
                    ) {
                        rawItemImageUrls.add(directText)
                    }
                }
                XmlPullParser.END_TAG -> {
                    val tagLower = parser.name.lowercase(Locale.ROOT)
                    if ((tagLower == "image" || tagLower == "image:image") && insideItemImage) {
                        insideItemImage = false
                    }
                    val closedEntry = (tagLower == "item" || tagLower == "entry" || (tagLower == "url" && insideSitemapUrl))
                    if (closedEntry && insideItem) {
                        insideItem = false
                        insideSitemapUrl = false
                        insideItemImage = false
                        val normalized = buildArticle(
                            rawTitle = rawTitle,
                            rawLink = rawLink,
                            rawPubDate = rawPubDate,
                            rawDescription = rawDescription,
                            rawSummary = rawSummary,
                            rawContent = rawContent,
                            rawContentEncoded = rawContentEncoded,
                            rawSource = rawSource,
                            rawSourceUrl = rawSourceUrl,
                            rawImageCandidates = rawMediaContentUrls +
                                rawEnclosureUrls +
                                rawMediaThumbnailUrls +
                                rawItemImageUrls,
                            category = category,
                            forcedSource = forcedSource,
                            language = language,
                            nowMs = nowMs
                        )
                        if (normalized != null) {
                            articles.add(normalized)
                        }
                        if (articles.size >= 15) break
                    }
                }
            }
            eventType = parser.next()
        }
        return articles
    }

    private fun safeNextText(parser: XmlPullParser): String {
        return try {
            parser.nextText().orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    private fun buildArticle(
        rawTitle: String,
        rawLink: String,
        rawPubDate: String,
        rawDescription: String,
        rawSummary: String,
        rawContent: String,
        rawContentEncoded: String,
        rawSource: String,
        rawSourceUrl: String,
        rawImageCandidates: List<String>,
        category: NewsCategory,
        forcedSource: TrustedSource?,
        language: AppLanguage,
        nowMs: Long
    ): NewsArticle? {
        var cleanTitle = stripHtml(rawTitle)
        if (cleanTitle.isBlank()) return null

        val defaultSourceLabel = if (language == AppLanguage.KURDISH) "سەرچاوەی هەواڵ" else "مصدر إخباري"
        var source = forcedSource?.displayName(language) ?: stripHtml(rawSource).ifBlank { defaultSourceLabel }
        val separatorIdx = cleanTitle.lastIndexOf(" - ")
        if (separatorIdx > 0) {
            val extractedSource = cleanTitle.substring(separatorIdx + 3).trim()
            if (extractedSource.isNotBlank()) {
                if (forcedSource == null) {
                    source = extractedSource
                }
                cleanTitle = cleanTitle.substring(0, separatorIdx).trim()
            }
        }

        val cleanTitleNormalized = cleanTitle.trim()
        val parsedBodies = listOf(rawContentEncoded, rawContent, rawDescription, rawSummary)
            .filter { it.isNotBlank() }
            .map { cleanBodyParagraphs(it, cleanTitleNormalized, source) }
            .filter { it.isNotEmpty() }

        val richParagraphs = parsedBodies
            .maxByOrNull { list -> list.sumOf { it.length } }
            .orEmpty()
        val fullBody = richParagraphs.joinToString("\n\n").trim()

        val shortTeaser = parsedBodies
            .filter { it != richParagraphs }
            .map { it.joinToString(" ").trim() }
            .firstOrNull { it.length > 24 }
            .orEmpty()

        val hasSubstantialFullText = fullBody.length > 180 || richParagraphs.size >= 2
        val fullContent: String? = if (hasSubstantialFullText) fullBody else null
        val summary = when {
            shortTeaser.length in 25..240 -> shortTeaser
            hasSubstantialFullText -> ArticleContentFetcher.buildLeadSummary(richParagraphs, maxChars = 220)
            fullBody.length > 24 -> fullBody
            else -> ""
        }

        val detectedSourceLang = NewsTranslationFilter.detectLanguage("$cleanTitle $summary ${fullContent.orEmpty().take(200)}")

        val (trustLevel, sourceDomain) = if (forcedSource != null) {
            forcedSource.trustLevel to forcedSource.domain
        } else {
            TrustedSources.classify(source, rawSourceUrl, rawLink)
        }

        val htmlImageCandidates = extractImageUrlsFromHtml(rawContentEncoded) +
            extractImageUrlsFromHtml(rawContent) +
            extractImageUrlsFromHtml(rawDescription) +
            extractImageUrlsFromHtml(rawSummary)
        val imageUrl = (rawImageCandidates + htmlImageCandidates)
            .firstNotNullOfOrNull { candidate ->
                normalizeImageUrl(
                    candidate = candidate,
                    articleLink = rawLink,
                    sourceUrl = rawSourceUrl,
                    fallbackDomain = sourceDomain
                )
            }

        val publishedMs = parseRssDate(rawPubDate) ?: (nowMs - 45L * 60_000L)
        val ageMinutes = ((nowMs - publishedMs) / 60_000L).coerceAtLeast(1L)
        val isBreaking = category == NewsCategory.BREAKING && ageMinutes < 180L
        val idKey = rawLink.ifBlank { cleanTitle }
        val id = "n" + idKey.hashCode().toUInt().toString(36)

        return NewsArticle(
            id = id,
            categoryId = category.id,
            isBreaking = isBreaking,
            source = source,
            sourceDomain = sourceDomain,
            trustLevel = trustLevel,
            publishedEpochMs = publishedMs,
            title = cleanTitle,
            summary = summary,
            link = rawLink.trim(),
            imageUrl = imageUrl,
            fullContent = fullContent,
            isSaved = false,
            languageCode = detectedSourceLang.code,
            originalTitle = cleanTitle,
            originalSummary = summary,
            originalFullContent = fullContent,
            originalLanguageCode = detectedSourceLang.code
        )
    }

    private fun cleanBodyParagraphs(
        rawHtml: String,
        cleanTitle: String,
        source: String
    ): List<String> {
        val rawParagraphs = ArticleContentFetcher.htmlToParagraphs(rawHtml)
        if (rawParagraphs.isEmpty()) return emptyList()

        return rawParagraphs.mapNotNull { paragraph ->
            var cleaned = paragraph.trim()
            if (cleaned.startsWith(cleanTitle)) {
                cleaned = cleaned.removePrefix(cleanTitle).trimStart(' ', '-', ':', '—', '•')
            }
            if (source.isNotBlank() && cleaned.endsWith(source)) {
                cleaned = cleaned.removeSuffix(source).trimEnd(' ', '-', ':', '—', '•')
            }
            val lower = cleaned.lowercase(Locale.ROOT)
            val isWrapper = lower.contains("عرض التغطية الكاملة") ||
                lower.contains("view full coverage") ||
                lower.contains("تفاصيل الخبر كاملة متوفرة")
            cleaned.trim().takeIf {
                it.isNotBlank() &&
                    !isWrapper &&
                    it != cleanTitle &&
                    it != source &&
                    it.length > 12
            }
        }
    }

    private fun extractImageUrlsFromHtml(html: String): List<String> {
        if (html.isBlank()) return emptyList()
        val unescapedHtml = if (html.contains("&lt;", ignoreCase = true) || html.contains("&quot;", ignoreCase = true)) {
            html.replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&#x27;", "'")
                .replace("&amp;", "&")
        } else {
            html
        }
        val urls = mutableListOf<String>()
        imgTagRegex.findAll(unescapedHtml).forEach { tagMatch ->
            val tag = tagMatch.value
            val lower = tag.lowercase(Locale.ROOT)
            if (uiImgNoiseRegex.containsMatchIn(lower)) {
                return@forEach
            }
            val w = imgWidthRegex.find(tag)?.groupValues?.getOrNull(1)?.toIntOrNull()
            val h = imgHeightRegex.find(tag)?.groupValues?.getOrNull(1)?.toIntOrNull()
            if ((w != null && w in 1..48) || (h != null && h in 1..48)) {
                return@forEach
            }
            imgSrcRegex.find(tag)?.groupValues?.getOrNull(1)?.trim()
                ?.takeIf { it.isNotBlank() }
                ?.let { urls.add(it) }
            imgSrcSetRegex.find(tag)?.groupValues?.getOrNull(1)
                ?.split(",")
                ?.firstOrNull()
                ?.trim()
                ?.substringBefore(" ")
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?.let { urls.add(it) }
        }
        sourceTagRegex.findAll(unescapedHtml).forEach { sourceMatch ->
            imgSrcSetRegex.find(sourceMatch.value)?.groupValues?.getOrNull(1)
                ?.split(",")
                ?.firstOrNull()
                ?.trim()
                ?.substringBefore(" ")
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?.let { urls.add(it) }
        }
        return urls
    }

    private fun normalizeImageUrl(
        candidate: String,
        articleLink: String,
        sourceUrl: String,
        fallbackDomain: String
    ): String? {
        val unescaped = candidate
            .replace("&amp;", "&")
            .trim()
            .replace(" ", "%20")
        if (unescaped.isBlank()) return null

        val lower = unescaped.lowercase(Locale.ROOT)
        if (lower.startsWith("data:") || lower.startsWith("javascript:") || lower.startsWith("cid:")) {
            return null
        }

        val resolved = when {
            lower.startsWith("https://") || lower.startsWith("http://") -> unescaped
            unescaped.startsWith("//") -> "https:$unescaped"
            unescaped.startsWith("/") -> {
                val baseOrigin = extractOrigin(articleLink)
                    ?: extractOrigin(sourceUrl)
                    ?: fallbackDomain.takeIf { it.isNotBlank() }?.let { "https://$it" }
                if (baseOrigin != null) "$baseOrigin$unescaped" else return null
            }
            else -> {
                val base = articleLink.takeIf { it.startsWith("http", ignoreCase = true) }
                    ?: sourceUrl.takeIf { it.startsWith("http", ignoreCase = true) }
                    ?: fallbackDomain.takeIf { it.isNotBlank() }?.let { "https://$it/" }
                base?.toHttpUrlOrNull()?.resolve(unescaped)?.toString() ?: return null
            }
        }

        return ArticleContentFetcher.sanitizeArticleImageUrl(resolved)
    }

    private fun extractOrigin(url: String): String? {
        val trimmed = url.trim()
        val schemeIdx = trimmed.indexOf("://")
        if (schemeIdx <= 0) return null
        val afterScheme = trimmed.substring(schemeIdx + 3)
        val host = afterScheme.substringBefore("/").substringBefore("?")
        if (host.isBlank() || !host.contains(".")) return null
        val scheme = trimmed.substring(0, schemeIdx).lowercase(Locale.ROOT)
        return "$scheme://$host"
    }

    private fun isLikelyImageUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT).substringBefore("?").substringBefore("#")
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
            lower.endsWith(".png") || lower.endsWith(".webp") ||
            lower.endsWith(".avif") || lower.endsWith(".gif") ||
            lower.contains("/image") || lower.contains("/img") || lower.contains("/media")
    }

    companion object {
        const val SOURCE_TIMEOUT_MS = 4000L
        const val ENRICH_TIMEOUT_MS = 15000L
        const val FAST_SOURCES_THRESHOLD = 3
        private val isoColonTzRegex = Regex("""([+-]\d{2}):(\d{2})$""")
        private val arabicDiacriticsRegex = Regex("[\u064B-\u065F\u0670\u0640]")
        private val punctuationRegex = Regex("[\\p{Punct}«»“”‘’،؛؟ـ]+")
        private val whitespaceRegex = Regex("\\s+")
        private val contentTypeCharsetRegex = Regex("""charset\s*=\s*["']?([A-Za-z0-9._-]+)""", RegexOption.IGNORE_CASE)
        private val xmlEncodingRegex = Regex("""<\?xml\b[^>]*encoding\s*=\s*["']([A-Za-z0-9._-]+)["']""", RegexOption.IGNORE_CASE)
        private val imgTagRegex = Regex(
            """<img\b[^>]*>""",
            RegexOption.IGNORE_CASE
        )
        private val sourceTagRegex = Regex(
            """<source\b[^>]*>""",
            RegexOption.IGNORE_CASE
        )
        private val imgSrcRegex = Regex(
            """\b(?:data-src|data-original|data-lazy-src|data-lazy|data-url|data-image|src)\s*=\s*["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        )
        private val imgSrcSetRegex = Regex(
            """\b(?:data-srcset|srcset)\s*=\s*["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        )
        private val imgWidthRegex = Regex("""\bwidth\s*=\s*["']?(\d+)["']?""", RegexOption.IGNORE_CASE)
        private val imgHeightRegex = Regex("""\bheight\s*=\s*["']?(\d+)["']?""", RegexOption.IGNORE_CASE)
        private val uiImgNoiseRegex = Regex("""(?:^|[^a-z0-9])(avatar|logo|emoji|wp-smiley|icon|icons|badge|badges)(?:[^a-z0-9]|$)""")

        fun normalizeTitleKey(rawTitle: String): String {
            val withoutSource = rawTitle.substringBeforeLast(" - ").trim()
            return withoutSource
                .replace(arabicDiacriticsRegex, "")
                .replace(punctuationRegex, " ")
                .replace(whitespaceRegex, " ")
                .trim()
                .lowercase(Locale.ROOT)
        }

        fun canonicalLinkKey(rawLink: String): String {
            val trimmed = rawLink.trim()
            if (trimmed.isBlank()) return ""
            return trimmed
                .removePrefix("https://")
                .removePrefix("http://")
                .removePrefix("www.")
                .substringBefore("#")
                .trimEnd('/')
                .lowercase(Locale.ROOT)
        }

        fun articleDedupKeys(article: NewsArticle): List<String> = buildList {
            add("id:${article.id}")
            val origTitleKey = normalizeTitleKey(article.originalTitle.ifBlank { article.title })
            if (origTitleKey.isNotBlank()) add("t:$origTitleKey")
            val titleKey = normalizeTitleKey(article.title)
            if (titleKey.isNotBlank() && titleKey != origTitleKey) add("t:$titleKey")
            val linkKey = canonicalLinkKey(article.link)
            if (linkKey.isNotBlank()) add("u:$linkKey")
        }

        fun deduplicateArticles(articles: List<NewsArticle>): List<NewsArticle> {
            if (articles.size <= 1) return articles
            val seen = mutableSetOf<String>()
            val ranked = articles.sortedWith(
                compareByDescending<NewsArticle> { !it.imageUrl.isNullOrBlank() }
                    .thenByDescending { it.fullContent?.length ?: 0 }
                    .thenByDescending { it.trustLevel == SourceTrustLevel.OFFICIAL }
                    .thenByDescending { it.publishedEpochMs }
            )
            return ranked.filter { article ->
                val keys = articleDedupKeys(article)
                val isNew = keys.none { it in seen }
                if (isNew) {
                    seen.addAll(keys)
                }
                isNew
            }.sortedByDescending { it.publishedEpochMs }
        }
    }

    private fun stripHtml(html: String): String {
        if (html.isBlank()) return ""
        return HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_COMPACT)
            .toString()
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun parseRssDate(dateStr: String): Long? {
        if (dateStr.isBlank()) return null
        val normalized = dateStr.trim().replace(isoColonTzRegex, "$1$2")
        val patterns = listOf(
            "EEE, dd MMM yyyy HH:mm:ss z",
            "EEE, dd MMM yyyy HH:mm:ss Z",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ssZ",
            "yyyy-MM-dd'T'HH:mm:ss.SSSZ",
            "yyyy-MM-dd HH:mm:ss"
        )
        for (pattern in patterns) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.ENGLISH).apply {
                    timeZone = TimeZone.getTimeZone("GMT")
                }
                val parsed = sdf.parse(normalized)
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
                // try next pattern
            }
        }
        return null
    }
}
