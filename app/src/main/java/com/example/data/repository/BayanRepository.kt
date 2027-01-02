package com.example.data.repository

import com.example.data.local.ArticleDao
import com.example.data.local.ArticleEntity
import com.example.data.local.LocalNewsBackupStore
import com.example.data.local.SportsMatchDao
import com.example.data.local.SportsMatchEntity
import com.example.data.local.UserPreferences
import com.example.data.local.UserPreferencesRepository
import com.example.data.remote.ArticleContentFetcher
import com.example.data.remote.IraqSportsService
import com.example.data.remote.NetworkConnectivityChecker
import com.example.data.remote.NewsTranslationFilter
import com.example.data.remote.OpenMeteoApi
import com.example.data.remote.RssNewsService
import com.example.data.remote.WeatherClient
import com.example.model.AppLanguage
import com.example.model.IraqiProvince
import com.example.model.NewsArticle
import com.example.model.NewsCategory
import com.example.model.OfficialFeeds
import com.example.model.ProvinceWeather
import com.example.model.ReadingFontSize
import com.example.model.SportsMatch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

class OfflineNoNetworkException(message: String) : IllegalStateException(message)

class BayanRepository(
    private val articleDao: ArticleDao,
    private val prefsRepo: UserPreferencesRepository,
    private val sportsMatchDao: SportsMatchDao? = null,
    private val localBackupStore: LocalNewsBackupStore? = null,
    private val connectivityChecker: NetworkConnectivityChecker? = null,
    private val translationFilter: NewsTranslationFilter = NewsTranslationFilter(),
    private val articleContentFetcher: ArticleContentFetcher = ArticleContentFetcher(),
    private val rssService: RssNewsService = RssNewsService(
        translationFilter = translationFilter
    ),
    private val weatherApi: OpenMeteoApi = WeatherClient.api,
    private val sportsService: IraqSportsService = IraqSportsService()
) {
    val userPreferences: Flow<UserPreferences> = prefsRepo.userPreferences

    val allArticles: Flow<List<NewsArticle>> = articleDao.observeAllArticles()
        .map { entities -> entities.map { it.toDomain() } }

    val savedArticles: Flow<List<NewsArticle>> = articleDao.observeSavedArticles()
        .map { entities -> entities.map { it.toDomain() } }

    val sportsMatches: Flow<List<SportsMatch>> =
        sportsMatchDao?.observeAllMatches()?.map { list -> list.map { it.toDomain() } }
            ?: kotlinx.coroutines.flow.flowOf(emptyList())

    fun isInternetAvailable(): Boolean = connectivityChecker?.isInternetAvailable() ?: true

    fun getLastSyncEpochMs(): Long = localBackupStore?.getLastSyncEpochMs() ?: 0L

    suspend fun hasCachedArticles(): Boolean {
        if (articleDao.getArticleCount() > 0) return true
        val backup = localBackupStore?.loadSnapshot()
        return backup != null && backup.articles.isNotEmpty()
    }

    suspend fun restoreLocalBackupIfNeeded(): Long {
        val backup = localBackupStore?.loadSnapshot()
        if (backup != null && backup.articles.isNotEmpty() && articleDao.getArticleCount() == 0) {
            val entities = RssNewsService.deduplicateArticles(backup.articles).map { article ->
                ArticleEntity.fromDomain(
                    article = article,
                    savedAtMs = if (article.isSaved) System.currentTimeMillis() else 0L
                )
            }
            articleDao.upsertArticles(entities)
        }
        return backup?.lastSyncEpochMs ?: getLastSyncEpochMs()
    }

    private suspend fun syncLocalBackupSnapshot(syncedAtMs: Long? = null) {
        val store = localBackupStore ?: return
        runCatching {
            val current = allArticles.first()
            if (current.isNotEmpty()) {
                val ts = syncedAtMs ?: store.getLastSyncEpochMs().takeIf { it > 0L } ?: System.currentTimeMillis()
                store.saveSnapshot(current, syncedAtMs = ts)
            }
        }
    }

    suspend fun refreshNews(
        category: NewsCategory,
        onFastBatchCompleted: () -> Unit = {}
    ): Result<Int> {
        return try {
            if (!isInternetAvailable()) {
                restoreLocalBackupIfNeeded()
                onFastBatchCompleted()
                return Result.failure(OfflineNoNetworkException("الاتصال بالإنترنت غير متوفر"))
            }

            val prefs = prefsRepo.userPreferences.first()
            val targetCategories = if (category == NewsCategory.ALL) {
                listOf(
                    NewsCategory.BREAKING,
                    NewsCategory.HOLIDAYS,
                    NewsCategory.DECISIONS_PROD,
                    NewsCategory.GOVERNORATES,
                    NewsCategory.ECONOMY
                )
            } else if (category == NewsCategory.MY_PROVINCE) {
                listOf(NewsCategory.GOVERNORATES, NewsCategory.BREAKING)
            } else {
                listOf(category)
            }
            val provinceEndpoints = if (category == NewsCategory.MY_PROVINCE) {
                listOf(
                    NewsCategory.GOVERNORATES to
                        OfficialFeeds.provinceFeed(prefs.selectedProvince, prefs.language)
                )
            } else {
                emptyList()
            }

            val savedIds = articleDao.getSavedArticleIds().toSet()
            val seenIds = mutableSetOf<String>()
            var totalUpserted = 0
            var notifiedFastBatch = false

            rssService.fetchCategoriesProgressively(
                categories = targetCategories,
                verifiedSourcesOnly = prefs.verifiedSourcesOnly,
                language = prefs.language,
                disabledSourceIds = prefs.disabledSourceIds,
                extraEndpoints = provinceEndpoints
            ).collect { batch ->
                if (batch.articles.isNotEmpty()) {
                    val deduped = RssNewsService.deduplicateArticles(batch.articles)
                    val existingById = if (deduped.isNotEmpty()) {
                        deduped.chunked(200)
                            .flatMap { chunk -> articleDao.getArticlesByIds(chunk.map { it.id }) }
                            .associateBy { it.id }
                    } else {
                        emptyMap()
                    }
                    val unique = deduped.map { article ->
                        val existing = existingById[article.id]
                        val mergedImageUrl = article.imageUrl?.takeIf { it.isNotBlank() }
                            ?: existing?.imageUrl?.takeIf { it.isNotBlank() }
                        val mergedFullContent = article.fullContent?.takeIf { it.isNotBlank() }
                            ?: existing?.fullContent?.takeIf { it.isNotBlank() }
                        val mergedOrigFullContent = article.originalFullContent?.takeIf { it.isNotBlank() }
                            ?: existing?.originalFullContent?.takeIf { it.isNotBlank() }
                        val preservedSaved = (article.id in savedIds) || (existing?.isSaved == true)
                        val preservedSavedAt = if (preservedSaved) {
                            existing?.savedAtMs?.takeIf { it > 0L } ?: System.currentTimeMillis()
                        } else {
                            0L
                        }
                        ArticleEntity.fromDomain(
                            article = article.copy(
                                isSaved = preservedSaved,
                                imageUrl = mergedImageUrl,
                                fullContent = mergedFullContent,
                                originalFullContent = mergedOrigFullContent
                            ),
                            savedAtMs = preservedSavedAt
                        )
                    }
                    if (unique.isNotEmpty()) {
                        articleDao.upsertArticles(unique)
                        seenIds.addAll(unique.map { it.id })
                        totalUpserted = seenIds.size
                    }
                }
                if (batch.fastBatchCompleted && !notifiedFastBatch) {
                    notifiedFastBatch = true
                    onFastBatchCompleted()
                }
            }

            if (!notifiedFastBatch) {
                onFastBatchCompleted()
            }

            if (totalUpserted == 0) {
                return Result.failure(IllegalStateException("لم يتم العثور على أخبار حالياً"))
            }

            val nowMs = System.currentTimeMillis()
            // Keep cached articles for 7 days so offline reading remains rich and reliable
            articleDao.pruneOldCache(nowMs - CACHE_RETENTION_MS)
            syncLocalBackupSnapshot(syncedAtMs = nowMs)
            Result.success(totalUpserted)
        } catch (e: Exception) {
            onFastBatchCompleted()
            Result.failure(e)
        }
    }

    suspend fun retranslateCachedArticles(targetLanguage: AppLanguage) {
        val current = allArticles.first()
        val needingTranslation = current.filter {
            it.languageCode != targetLanguage.code ||
                (targetLanguage == AppLanguage.ARABIC &&
                    NewsTranslationFilter.detectLanguage(it.title) != targetLanguage) ||
                (!it.originalFullContent.isNullOrBlank() && it.fullContent.isNullOrBlank())
        }
        if (needingTranslation.isEmpty()) return

        val translated = translationFilter.translateArticles(needingTranslation, targetLanguage)
        translated.forEach { updated ->
            articleDao.updateTranslatedContent(
                id = updated.id,
                source = updated.source,
                title = updated.title,
                summary = updated.summary,
                fullContent = updated.fullContent,
                languageCode = updated.languageCode
            )
        }
        syncLocalBackupSnapshot()
    }

    suspend fun fetchAndCacheFullArticle(
        article: NewsArticle,
        targetLanguage: AppLanguage
    ): NewsArticle? {
        if (article.link.isBlank() || !isInternetAvailable()) return null
        val extracted = runCatching {
            articleContentFetcher.fetchFullArticle(
                articleUrl = article.link,
                titleHint = article.originalTitle.ifBlank { article.title }
            )
        }.getOrNull() ?: return null

        if (extracted.fullText.isBlank() && extracted.imageUrl.isNullOrBlank()) return null

        val hasNewText = extracted.fullText.isNotBlank()
        val bestFullRaw = if (hasNewText && (article.originalFullContent.isNullOrBlank() || extracted.fullText.length > article.originalFullContent.length)) {
            extracted.fullText
        } else {
            article.originalFullContent ?: article.fullContent
        }
        val detectedSourceLang = if (!bestFullRaw.isNullOrBlank()) {
            NewsTranslationFilter.detectLanguage(bestFullRaw)
        } else {
            AppLanguage.fromCode(article.originalLanguageCode)
        }
        val rawOriginalSummary = article.originalSummary.ifBlank { extracted.leadSummary }
        val enrichedRaw = article.copy(
            summary = article.summary.ifBlank { extracted.leadSummary },
            fullContent = bestFullRaw,
            originalSummary = rawOriginalSummary,
            originalFullContent = bestFullRaw,
            originalLanguageCode = detectedSourceLang.code,
            imageUrl = article.imageUrl?.takeIf { it.isNotBlank() } ?: extracted.imageUrl
        )
        val translated = translationFilter.translateArticle(enrichedRaw, targetLanguage)
        val finalFull = translated.fullContent ?: bestFullRaw.orEmpty()

        articleDao.updateFullContent(
            id = translated.id,
            summary = translated.summary,
            fullContent = finalFull,
            originalSummary = translated.originalSummary,
            originalFullContent = bestFullRaw.orEmpty(),
            originalLanguageCode = detectedSourceLang.code,
            languageCode = translated.languageCode,
            imageUrl = translated.imageUrl
        )
        syncLocalBackupSnapshot()
        return translated.copy(fullContent = finalFull.ifBlank { article.fullContent })
    }

    suspend fun enrichMissingArticleImages(
        articles: List<NewsArticle>,
        targetLanguage: AppLanguage,
        maxToEnrich: Int = 10
    ): Int {
        if (!isInternetAvailable()) return 0
        val targets = articles
            .filter { it.imageUrl.isNullOrBlank() && it.link.isNotBlank() }
            .take(maxToEnrich)
        if (targets.isEmpty()) return 0

        val semaphore = Semaphore(4)
        var updatedCount = 0
        supervisorScope {
            val results = targets.map { article ->
                async {
                    val extracted = semaphore.withPermit {
                        withTimeoutOrNull(RssNewsService.ENRICH_TIMEOUT_MS) {
                            runCatching {
                                articleContentFetcher.fetchFullArticle(
                                    articleUrl = article.link,
                                    titleHint = article.originalTitle.ifBlank { article.title }
                                )
                            }.getOrNull()
                        }
                    } ?: return@async false

                    val resolvedImage = extracted.imageUrl?.takeIf { it.isNotBlank() }
                    val hasNewText = extracted.fullText.isNotBlank() && article.originalFullContent.isNullOrBlank()

                    if (resolvedImage != null && hasNewText) {
                        val detectedSourceLang = NewsTranslationFilter.detectLanguage(extracted.fullText)
                        val rawOriginalSummary = article.originalSummary.ifBlank { extracted.leadSummary }
                        val enrichedRaw = article.copy(
                            summary = article.summary.ifBlank { extracted.leadSummary },
                            fullContent = extracted.fullText,
                            originalSummary = rawOriginalSummary,
                            originalFullContent = extracted.fullText,
                            originalLanguageCode = detectedSourceLang.code,
                            imageUrl = resolvedImage
                        )
                        val translated = translationFilter.translateArticle(enrichedRaw, targetLanguage)
                        articleDao.updateFullContent(
                            id = translated.id,
                            summary = translated.summary,
                            fullContent = translated.fullContent ?: extracted.fullText,
                            originalSummary = translated.originalSummary,
                            originalFullContent = extracted.fullText,
                            originalLanguageCode = detectedSourceLang.code,
                            languageCode = translated.languageCode,
                            imageUrl = resolvedImage
                        )
                        true
                    } else if (resolvedImage != null) {
                        articleDao.updateArticleImageIfMissing(article.id, resolvedImage)
                        true
                    } else {
                        false
                    }
                }
            }.awaitAll()
            updatedCount = results.count { it }
        }
        if (updatedCount > 0) {
            syncLocalBackupSnapshot()
        }
        return updatedCount
    }

    suspend fun toggleSave(article: NewsArticle): Boolean {
        val nextSaved = !article.isSaved
        val savedAt = if (nextSaved) System.currentTimeMillis() else 0L
        articleDao.upsertArticles(
            listOf(
                ArticleEntity.fromDomain(
                    article = article.copy(isSaved = nextSaved),
                    savedAtMs = savedAt
                )
            )
        )
        syncLocalBackupSnapshot()
        return nextSaved
    }

    companion object {
        private const val CACHE_RETENTION_MS = 7L * 24L * 60L * 60L * 1000L
    }

    suspend fun fetchWeather(province: IraqiProvince): ProvinceWeather? =
        fetchWeatherByCoordinates(
            latitude = province.lat,
            longitude = province.lon,
            provinceName = province.nameAr,
            isFromGpsLocation = false
        )

    suspend fun fetchWeatherByCoordinates(
        latitude: Double,
        longitude: Double,
        provinceName: String,
        isFromGpsLocation: Boolean
    ): ProvinceWeather? {
        return try {
            val response = weatherApi.getCurrentWeather(latitude, longitude)
            val current = response.current
            val temp = current?.temperature2m?.roundToInt() ?: return null
            val condition = WeatherClient.weatherCodeToArabic(current.weatherCode)
            ProvinceWeather(
                provinceName = provinceName,
                temperatureCelsius = temp,
                conditionAr = condition,
                weatherCode = current.weatherCode,
                apparentTempCelsius = current.apparentTemperature?.roundToInt(),
                humidityPercent = current.relativeHumidity2m,
                windSpeedKmh = current.windSpeed10m?.roundToInt(),
                isDay = (current.isDay ?: 1) == 1,
                isFromGpsLocation = isFromGpsLocation
            )
        } catch (_: Exception) {
            null
        }
    }

    suspend fun markArticleRead(id: String) {
        prefsRepo.markArticleRead(id)
    }

    suspend fun setSelectedProvince(provinceName: String) {
        prefsRepo.setSelectedProvince(provinceName)
    }

    suspend fun setDarkTheme(isDark: Boolean) {
        prefsRepo.setDarkTheme(isDark)
    }

    suspend fun setFontSize(fontSize: ReadingFontSize) {
        prefsRepo.setFontSize(fontSize)
    }

    suspend fun setVerifiedSourcesOnly(enabled: Boolean) {
        prefsRepo.setVerifiedSourcesOnly(enabled)
    }

    suspend fun setAutoRefreshEnabled(enabled: Boolean) {
        prefsRepo.setAutoRefreshEnabled(enabled)
    }

    suspend fun setLanguage(language: AppLanguage) {
        prefsRepo.setLanguage(language)
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        prefsRepo.setNotificationsEnabled(enabled)
    }

    suspend fun setNotificationScope(scope: com.example.model.NotificationScope) {
        prefsRepo.setNotificationScope(scope)
    }

    suspend fun setSourceEnabled(sourceId: String, enabled: Boolean) {
        prefsRepo.setSourceEnabled(sourceId, enabled)
    }

    suspend fun enableAllSources() {
        prefsRepo.enableAllSources()
    }

    suspend fun refreshSportsMatches(): Result<Int> {
        return try {
            val fetched = sportsService.fetchIraqiSportsMatches()
            val dao = sportsMatchDao
            if (dao != null && fetched.isNotEmpty()) {
                val nowMs = System.currentTimeMillis()
                dao.upsertMatches(fetched.map { SportsMatchEntity.fromDomain(it) })
                dao.pruneOldMatches(nowMs - 72L * 60L * 60L * 1000L)
            }
            Result.success(fetched.size)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun refreshMatchDetails(match: SportsMatch): SportsMatch? {
        return runCatching {
            val updated = sportsService.fetchMatchDetails(match)
            sportsMatchDao?.upsertMatches(listOf(SportsMatchEntity.fromDomain(updated)))
            updated
        }.getOrNull()
    }
}
