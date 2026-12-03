package com.example.data.local

import android.content.Context
import android.content.SharedPreferences
import com.example.data.remote.ArticleContentFetcher
import com.example.model.AppLanguage
import com.example.model.NewsArticle
import com.example.model.SourceTrustLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class CachedBackupSnapshot(
    val articles: List<NewsArticle>,
    val lastSyncEpochMs: Long
)

/**
 * Durable JSON key-value cache backed by SharedPreferences (Android equivalent of browser localStorage)
 * so cached news articles render immediately upon startup or internet loss alongside Room SQLite.
 */
class LocalNewsBackupStore(
    private val prefs: SharedPreferences
) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    )

    suspend fun saveSnapshot(articles: List<NewsArticle>, syncedAtMs: Long = System.currentTimeMillis()) =
        withContext(Dispatchers.IO) {
            if (articles.isEmpty()) return@withContext
            val capped = articles
                .sortedWith(compareByDescending<NewsArticle> { it.isSaved }.thenByDescending { it.publishedEpochMs })
                .take(MAX_BACKUP_ARTICLES)
            val jsonString = serializeArticles(capped)
            prefs.edit()
                .putString(KEY_ARTICLES_JSON, jsonString)
                .putLong(KEY_LAST_SYNC_MS, syncedAtMs)
                .apply()
        }

    suspend fun loadSnapshot(): CachedBackupSnapshot = withContext(Dispatchers.IO) {
        val rawJson = prefs.getString(KEY_ARTICLES_JSON, null).orEmpty()
        val lastSyncMs = prefs.getLong(KEY_LAST_SYNC_MS, 0L)
        if (rawJson.isBlank()) {
            return@withContext CachedBackupSnapshot(emptyList(), lastSyncMs)
        }
        val parsed = deserializeArticles(rawJson)
        CachedBackupSnapshot(parsed, lastSyncMs)
    }

    fun getLastSyncEpochMs(): Long = prefs.getLong(KEY_LAST_SYNC_MS, 0L)

    internal fun serializeArticles(articles: List<NewsArticle>): String {
        val array = JSONArray()
        articles.forEach { article ->
            val obj = JSONObject().apply {
                put("id", article.id)
                put("categoryId", article.categoryId)
                put("isBreaking", article.isBreaking)
                put("source", article.source)
                put("sourceDomain", article.sourceDomain)
                put("trustLevelKey", article.trustLevel.key)
                put("publishedEpochMs", article.publishedEpochMs)
                put("title", article.title)
                put("summary", article.summary)
                put("link", article.link)
                put("imageUrl", article.imageUrl ?: JSONObject.NULL)
                put("fullContent", article.fullContent ?: JSONObject.NULL)
                put("isSaved", article.isSaved)
                put("languageCode", article.languageCode)
                put("originalTitle", article.originalTitle)
                put("originalSummary", article.originalSummary)
                put("originalFullContent", article.originalFullContent ?: JSONObject.NULL)
                put("originalLanguageCode", article.originalLanguageCode)
            }
            array.put(obj)
        }
        return array.toString()
    }

    internal fun deserializeArticles(rawJson: String): List<NewsArticle> {
        return runCatching {
            val array = JSONArray(rawJson)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    val title = obj.optString("title").trim()
                    if (id.isBlank() || title.isBlank()) continue
                    val rawImage = obj.optString("imageUrl", "").takeIf {
                        it.isNotBlank() && !it.equals("null", ignoreCase = true)
                    }
                    val fullContent = obj.optString("fullContent", "").takeIf {
                        it.isNotBlank() && !it.equals("null", ignoreCase = true)
                    }
                    val originalFull = obj.optString("originalFullContent", "").takeIf {
                        it.isNotBlank() && !it.equals("null", ignoreCase = true)
                    }
                    add(
                        NewsArticle(
                            id = id,
                            categoryId = obj.optString("categoryId", "all"),
                            isBreaking = obj.optBoolean("isBreaking", false),
                            source = obj.optString("source", ""),
                            sourceDomain = obj.optString("sourceDomain", ""),
                            trustLevel = SourceTrustLevel.fromKey(obj.optString("trustLevelKey", "general")),
                            publishedEpochMs = obj.optLong("publishedEpochMs", 0L),
                            title = title,
                            summary = obj.optString("summary", ""),
                            link = obj.optString("link", ""),
                            imageUrl = ArticleContentFetcher.sanitizeArticleImageUrl(
                                url = rawImage,
                                allowLocalResource = true
                            ),
                            fullContent = fullContent,
                            isSaved = obj.optBoolean("isSaved", false),
                            languageCode = obj.optString("languageCode", AppLanguage.ARABIC.code),
                            originalTitle = obj.optString("originalTitle", title),
                            originalSummary = obj.optString("originalSummary", ""),
                            originalFullContent = originalFull,
                            originalLanguageCode = obj.optString("originalLanguageCode", AppLanguage.ARABIC.code)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        private const val PREFS_NAME = "bayan_local_news_backup"
        private const val KEY_ARTICLES_JSON = "cached_articles_json"
        private const val KEY_LAST_SYNC_MS = "last_sync_epoch_ms"
        private const val MAX_BACKUP_ARTICLES = 150
    }
}
