package com.example.ui

import android.app.Application
import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.local.BayanDatabase
import com.example.data.local.LocalNewsBackupStore
import com.example.data.local.UserPreferencesRepository
import com.example.data.location.LocationTracker
import com.example.data.notifications.NewsNotificationHelper
import com.example.data.remote.AndroidNetworkConnectivityChecker
import com.example.data.remote.RssNewsService
import com.example.data.repository.BayanRepository
import com.example.data.repository.OfflineNoNetworkException
import com.example.model.AppLanguage
import com.example.model.BayanTab
import com.example.model.IraqRelevanceFilter
import com.example.model.IraqSportsLocalizer
import com.example.model.IraqiProvinces
import com.example.model.MatchStatus
import com.example.model.NewsArticle
import com.example.model.NewsCategory
import com.example.model.NotificationScope
import com.example.model.ProvinceWeather
import com.example.model.ReadingFontSize
import com.example.model.SourceTrustLevel
import com.example.model.SportsFilter
import com.example.model.SportsMatch
import com.example.model.TrustedSources
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class BayanUiState(
    val activeTab: BayanTab = BayanTab.HOME,
    val selectedCategory: NewsCategory = NewsCategory.ALL,
    val isSearchVisible: Boolean = false,
    val searchQuery: String = "",
    val isDarkTheme: Boolean = true,
    val selectedProvince: String = "صلاح الدين",
    val fontSize: ReadingFontSize = ReadingFontSize.MEDIUM,
    val verifiedSourcesOnly: Boolean = true,
    val autoRefreshEnabled: Boolean = true,
    val language: AppLanguage = AppLanguage.ARABIC,
    val notificationsEnabled: Boolean = false,
    val notificationScope: NotificationScope = NotificationScope.BREAKING_ONLY,
    val disabledSourceIds: Set<String> = emptySet(),
    val weather: ProvinceWeather? = null,
    val isWeatherLoading: Boolean = false,
    val isDetectingLocation: Boolean = false,
    val allArticles: List<NewsArticle> = emptyList(),
    val savedArticles: List<NewsArticle> = emptyList(),
    val filteredArticles: List<NewsArticle> = emptyList(),
    val sportsMatches: List<SportsMatch> = emptyList(),
    val sportsNewsArticles: List<NewsArticle> = emptyList(),
    val selectedSportsFilter: SportsFilter = SportsFilter.ALL,
    val isSportsLoading: Boolean = false,
    val hasSportsError: Boolean = false,
    val openedMatch: SportsMatch? = null,
    val isMatchDetailLoading: Boolean = false,
    val isLoading: Boolean = false,
    val hasLoadError: Boolean = false,
    val isOfflineBackupActive: Boolean = false,
    val lastCacheUpdatedEpochMs: Long = 0L,
    val openedArticle: NewsArticle? = null,
    val isFullArticleLoading: Boolean = false,
    val toastMessage: String? = null
)

private data class TransientState(
    val activeTab: BayanTab = BayanTab.HOME,
    val selectedCategory: NewsCategory = NewsCategory.ALL,
    val isSearchVisible: Boolean = false,
    val searchQuery: String = "",
    val isLoading: Boolean = false,
    val hasLoadError: Boolean = false,
    val isOfflineBackupActive: Boolean = false,
    val lastCacheUpdatedEpochMs: Long = 0L,
    val weather: ProvinceWeather? = null,
    val isWeatherLoading: Boolean = false,
    val isDetectingLocation: Boolean = false,
    val selectedSportsFilter: SportsFilter = SportsFilter.ALL,
    val isSportsLoading: Boolean = false,
    val hasSportsError: Boolean = false,
    val openedMatchId: String? = null,
    val isMatchDetailLoading: Boolean = false,
    val openedArticleId: String? = null,
    val isFullArticleLoading: Boolean = false,
    val toastMessage: String? = null
)

class BayanViewModel(application: Application) : AndroidViewModel(application) {
    private val locationTracker: LocationTracker by lazy {
        LocationTracker(application)
    }

    private val notificationHelper: NewsNotificationHelper by lazy {
        NewsNotificationHelper(application)
    }

    private val repository: BayanRepository by lazy {
        val db = BayanDatabase.getInstance(application)
        BayanRepository(
            articleDao = db.articleDao(),
            prefsRepo = UserPreferencesRepository(application),
            sportsMatchDao = db.sportsMatchDao(),
            localBackupStore = LocalNewsBackupStore(application),
            connectivityChecker = AndroidNetworkConnectivityChecker(application)
        )
    }

    private val attemptedImageEnrichIds = mutableSetOf<String>()

    // Declared before init so the refresh loops can read it
    private val inForeground = MutableStateFlow(true)

    fun setForeground(visible: Boolean) {
        inForeground.value = visible
    }

    private val transient = MutableStateFlow(TransientState(isLoading = false, isWeatherLoading = true, isSportsLoading = true))

    private fun localizedRes(language: AppLanguage = uiState.value.language): Resources =
        getApplication<Application>().resourcesForLanguage(language)

    private fun localizedStr(
        @StringRes id: Int,
        language: AppLanguage = uiState.value.language,
        vararg args: Any
    ): String {
        val res = localizedRes(language)
        return if (args.isEmpty()) res.getString(id) else res.getString(id, *args)
    }

    val uiState: StateFlow<BayanUiState> = combine(
        repository.userPreferences,
        repository.allArticles,
        repository.savedArticles,
        repository.sportsMatches,
        transient
    ) { prefs, all, saved, matches, tr ->
        val langArticles = all.filter { it.languageCode == prefs.language.code }
        val iraqOnly = langArticles.filter {
            IraqRelevanceFilter.isRelatedToIraq(it) &&
                !TrustedSources.isRemovedLegacySource(it.sourceDomain, it.link)
        }
        val trustedFiltered = if (prefs.verifiedSourcesOnly && tr.activeTab != BayanTab.SAVED) {
            val verified = iraqOnly.filter { it.trustLevel != SourceTrustLevel.GENERAL }
            verified.ifEmpty { iraqOnly }
        } else {
            iraqOnly
        }
        val sourceFiltered = if (prefs.disabledSourceIds.isEmpty() || tr.activeTab == BayanTab.SAVED) {
            trustedFiltered
        } else {
            trustedFiltered.filter { article ->
                val matched = TrustedSources.findMatch(article.source, article.sourceDomain, article.link)
                matched == null || matched.id !in prefs.disabledSourceIds
            }
        }
        val deduplicatedPool = RssNewsService.deduplicateArticles(sourceFiltered)

        val baseList = when (tr.activeTab) {
            BayanTab.SAVED -> saved
            BayanTab.BREAKING -> deduplicatedPool.filter {
                it.isBreaking || it.categoryId == NewsCategory.BREAKING.id
            }
            BayanTab.HOME -> {
                when (tr.selectedCategory) {
                    NewsCategory.ALL -> deduplicatedPool
                    NewsCategory.HOLIDAYS -> deduplicatedPool.filter { article ->
                        article.categoryId == NewsCategory.HOLIDAYS.id ||
                            "${article.title} ${article.summary}".let { txt ->
                                txt.contains("عطلة") || txt.contains("تعطيل") || txt.contains("العطل") ||
                                    txt.contains("التربية") || txt.contains("إجازة رسمية") ||
                                    txt.contains("پشوو") || txt.contains("ڕاگرتنی دەوام") ||
                                    txt.contains("وەزارەتی پەروەردە")
                            }
                    }
                    NewsCategory.DECISIONS_PROD -> deduplicatedPool.filter { article ->
                        article.categoryId == NewsCategory.DECISIONS_PROD.id ||
                            "${article.title} ${article.summary}".let { txt ->
                                txt.contains("مجلس الوزراء") || txt.contains("مجلس وزراء") ||
                                    txt.contains("دائرة الإعلام والمعلومات") || txt.contains("قرار") ||
                                    txt.contains("إنتاج") || txt.contains("انتاج") ||
                                    txt.contains("مشروع") || txt.contains("صناعة") ||
                                    txt.contains("زراعة") || txt.contains("كهرباء") ||
                                    txt.contains("ئەنجومەنی وەزیران") || txt.contains("حکومەتی هەرێم") ||
                                    txt.contains("فەرمانگەی میدیا و زانیاری") || txt.contains("بڕیار") ||
                                    txt.contains("پڕۆژە") || txt.contains("بەرهەم")
                            }
                    }
                    NewsCategory.GOVERNORATES -> deduplicatedPool.filter { article ->
                        article.categoryId == NewsCategory.GOVERNORATES.id ||
                            "${article.title} ${article.summary}".let { txt ->
                                IraqiProvinces.all.any { prov ->
                                    val primaryAr = prov.nameAr.substringBefore(" (")
                                    val primaryCkb = prov.nameCkb.substringBefore(" (")
                                    txt.contains(primaryAr) || txt.contains(primaryCkb) ||
                                        (prov.nameAr.contains("نينوى") && (txt.contains("نينوى") || txt.contains("نەینەوا"))) ||
                                        (prov.nameAr.contains("الديوانية") && (txt.contains("الديوانية") || txt.contains("دیوانیە")))
                                }
                            }
                    }
                    else -> deduplicatedPool.filter { it.categoryId == tr.selectedCategory.id }
                }
            }
            BayanTab.SETTINGS -> emptyList()
        }

        val query = tr.searchQuery.trim()
        val filtered = if (query.isEmpty()) {
            baseList
        } else {
            baseList.filter {
                it.title.contains(query, ignoreCase = true) ||
                    it.summary.contains(query, ignoreCase = true) ||
                    it.source.contains(query, ignoreCase = true)
            }
        }

        val rawSportsNews = deduplicatedPool.filter { it.categoryId == NewsCategory.SPORTS.id }
        val sportsNews = if (query.isEmpty()) {
            rawSportsNews
        } else {
            rawSportsNews.filter {
                it.title.contains(query, ignoreCase = true) ||
                    it.summary.contains(query, ignoreCase = true) ||
                    it.source.contains(query, ignoreCase = true)
            }
        }
        val sortedMatches = matches.sortedWith(
            compareBy<SportsMatch> {
                when (it.status) {
                    MatchStatus.LIVE -> 0
                    MatchStatus.SCHEDULED -> 1
                    MatchStatus.FINISHED -> 2
                    MatchStatus.POSTPONED -> 3
                }
            }.thenBy {
                if (it.status == MatchStatus.FINISHED) -it.kickoffEpochMs else it.kickoffEpochMs
            }
        )
        val filteredMatches = if (query.isEmpty()) {
            sortedMatches
        } else {
            sortedMatches.filter { m ->
                m.homeTeamRaw.contains(query, ignoreCase = true) ||
                    m.awayTeamRaw.contains(query, ignoreCase = true) ||
                    m.localizedHomeTeam(prefs.language).contains(query, ignoreCase = true) ||
                    m.localizedAwayTeam(prefs.language).contains(query, ignoreCase = true) ||
                    m.localizedCompetition(prefs.language).contains(query, ignoreCase = true)
            }
        }

        val opened = tr.openedArticleId?.let { id ->
            all.find { it.id == id } ?: saved.find { it.id == id }
        }
        val openedMatch = tr.openedMatchId?.let { id ->
            matches.find { it.id == id }
        }

        BayanUiState(
            activeTab = tr.activeTab,
            selectedCategory = tr.selectedCategory,
            isSearchVisible = tr.isSearchVisible,
            searchQuery = tr.searchQuery,
            isDarkTheme = prefs.isDarkTheme,
            selectedProvince = prefs.selectedProvince,
            fontSize = prefs.fontSize,
            verifiedSourcesOnly = prefs.verifiedSourcesOnly,
            autoRefreshEnabled = prefs.autoRefreshEnabled,
            language = prefs.language,
            notificationsEnabled = prefs.notificationsEnabled,
            notificationScope = prefs.notificationScope,
            disabledSourceIds = prefs.disabledSourceIds,
            weather = tr.weather,
            isWeatherLoading = tr.isWeatherLoading,
            isDetectingLocation = tr.isDetectingLocation,
            allArticles = langArticles,
            savedArticles = saved,
            filteredArticles = filtered,
            sportsMatches = filteredMatches,
            sportsNewsArticles = sportsNews,
            selectedSportsFilter = tr.selectedSportsFilter,
            isSportsLoading = tr.isSportsLoading,
            hasSportsError = tr.hasSportsError && filteredMatches.isEmpty(),
            openedMatch = openedMatch,
            isMatchDetailLoading = tr.isMatchDetailLoading && openedMatch != null,
            isLoading = tr.isLoading,
            hasLoadError = tr.hasLoadError && filtered.isEmpty(),
            isOfflineBackupActive = tr.isOfflineBackupActive,
            lastCacheUpdatedEpochMs = tr.lastCacheUpdatedEpochMs,
            openedArticle = opened,
            isFullArticleLoading = tr.isFullArticleLoading && opened != null,
            toastMessage = tr.toastMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = BayanUiState(isLoading = false, isWeatherLoading = true, isSportsLoading = true)
    )

    init {
        viewModelScope.launch {
            val restoredSyncMs = repository.restoreLocalBackupIfNeeded()
            val hasCache = repository.hasCachedArticles()
            val online = repository.isInternetAvailable()
            transient.value = transient.value.copy(
                lastCacheUpdatedEpochMs = restoredSyncMs,
                isOfflineBackupActive = !online,
                isLoading = online && !hasCache
            )
            val initialLang = repository.userPreferences.first().language
            repository.retranslateCachedArticles(initialLang)
            if (online) {
                refreshNews(manual = false, background = hasCache)
            }
        }
        refreshSports(manual = false)
        viewModelScope.launch {
            if (locationTracker.hasLocationPermission()) {
                detectLocationAndRefreshWeather(userInitiated = false)
            }
        }
        viewModelScope.launch {
            repository.userPreferences
                .map { it.selectedProvince }
                .distinctUntilChanged()
                .collect { provinceName ->
                    val currentWeather = transient.value.weather
                    if (currentWeather == null || !currentWeather.isFromGpsLocation || currentWeather.provinceName != provinceName) {
                        loadWeatherForProvince(provinceName)
                    }
                }
        }
        // Periodic refresh every 3 minutes, only while enabled and the app is on screen
        viewModelScope.launch {
            var lastRefreshMs = System.currentTimeMillis()
            combine(
                repository.userPreferences.map { it.autoRefreshEnabled },
                inForeground
            ) { enabled, visible -> enabled && visible }
                .distinctUntilChanged()
                .collectLatest { active ->
                    while (active && isActive) {
                        // Refreshes at once on return if the interval already passed
                        delay((lastRefreshMs + 3L * 60_000L - System.currentTimeMillis()).coerceAtLeast(0L))
                        lastRefreshMs = System.currentTimeMillis()
                        refreshNews(manual = false, background = true)
                        refreshSports(manual = false)
                    }
                }
        }
        // Poll every 60s when Sports category is active & matches are live or recently kicked off to catch final whistle immediately
        viewModelScope.launch {
            combine(transient, inForeground) { state, visible ->
                visible && state.activeTab == BayanTab.HOME && state.selectedCategory == NewsCategory.SPORTS
            }
                .distinctUntilChanged()
                .collectLatest { watchingSports ->
                    while (watchingSports && isActive) {
                        delay(60_000L)
                        val nowMs = System.currentTimeMillis()
                        val needsLiveScoreSync = uiState.value.sportsMatches.any {
                            IraqSportsLocalizer.isRecentlyPlayedOrLive(it, nowMs)
                        }
                        if (needsLiveScoreSync) {
                            refreshSports(manual = false)
                        }
                    }
                }
        }
        // Enrich images for visible articles (e.g. restored from cache or Google News wrappers) once per article per session
        viewModelScope.launch {
            uiState
                .map { state ->
                    state.language to state.filteredArticles
                        .filter { it.imageUrl.isNullOrBlank() && it.link.isNotBlank() }
                        .take(16)
                }
                .distinctUntilChanged()
                .conflate()
                .collect { (lang, missingImageArticles) ->
                    val freshCandidates = missingImageArticles.filter { it.id !in attemptedImageEnrichIds }
                    if (freshCandidates.isNotEmpty() && repository.isInternetAvailable()) {
                        attemptedImageEnrichIds.addAll(freshCandidates.map { it.id })
                        repository.enrichMissingArticleImages(
                            articles = freshCandidates,
                            targetLanguage = lang,
                            maxToEnrich = 10
                        )
                    }
                }
        }
    }

    fun selectTab(tab: BayanTab) {
        transient.value = transient.value.copy(activeTab = tab)
    }

    fun selectCategory(category: NewsCategory) {
        transient.value = transient.value.copy(selectedCategory = category)
        if (category != NewsCategory.ALL) {
            val hasArticlesAlready = uiState.value.allArticles.isNotEmpty()
            refreshNews(manual = false, background = hasArticlesAlready)
        }
        if (category == NewsCategory.SPORTS) {
            refreshSports(manual = false)
        }
    }

    fun selectSportsFilter(filter: SportsFilter) {
        transient.value = transient.value.copy(selectedSportsFilter = filter)
    }

    fun refreshSports(manual: Boolean = false) {
        transient.value = transient.value.copy(
            isSportsLoading = true,
            hasSportsError = false
        )
        viewModelScope.launch {
            val res = repository.refreshSportsMatches()
            val lang = uiState.value.language
            transient.value = transient.value.copy(
                isSportsLoading = false,
                hasSportsError = res.isFailure,
                toastMessage = if (manual && res.isFailure && uiState.value.sportsMatches.isEmpty()) {
                    localizedStr(R.string.sports_error_load, lang)
                } else {
                    transient.value.toastMessage
                }
            )
        }
    }

    fun openMatch(match: SportsMatch) {
        transient.value = transient.value.copy(
            openedMatchId = match.id,
            isMatchDetailLoading = true
        )
        viewModelScope.launch {
            repository.refreshMatchDetails(match)
            if (transient.value.openedMatchId == match.id) {
                transient.value = transient.value.copy(isMatchDetailLoading = false)
            }
        }
    }

    fun closeMatch() {
        transient.value = transient.value.copy(
            openedMatchId = null,
            isMatchDetailLoading = false
        )
    }

    fun refreshNews(manual: Boolean = false, background: Boolean = false) {
        val currentCat = transient.value.selectedCategory
        val currentLang = uiState.value.language
        val online = repository.isInternetAvailable()
        if (!online) {
            viewModelScope.launch {
                val restoredMs = repository.restoreLocalBackupIfNeeded()
                val hasCached = uiState.value.allArticles.isNotEmpty()
                transient.value = transient.value.copy(
                    isLoading = false,
                    hasLoadError = !hasCached,
                    isOfflineBackupActive = true,
                    lastCacheUpdatedEpochMs = restoredMs,
                    toastMessage = if (manual) {
                        localizedStr(
                            if (hasCached) R.string.offline_toast_using_cache else R.string.toast_refresh_error,
                            currentLang
                        )
                    } else {
                        transient.value.toastMessage
                    }
                )
            }
            return
        }

        val showBlockingLoader = !background && (manual || uiState.value.allArticles.isEmpty())
        transient.value = transient.value.copy(
            isLoading = showBlockingLoader,
            hasLoadError = false,
            toastMessage = if (manual) localizedStr(R.string.toast_refreshing, currentLang) else transient.value.toastMessage
        )
        viewModelScope.launch {
            val result = repository.refreshNews(
                category = currentCat,
                onFastBatchCompleted = {
                    // Stop spinner immediately as soon as the fastest 3 sources finish arriving
                    transient.value = transient.value.copy(isLoading = false)
                }
            )
            val activeLang = uiState.value.language
            val error = result.exceptionOrNull()
            val isOfflineOrFallback = result.isFailure && (
                error is OfflineNoNetworkException ||
                    !repository.isInternetAvailable() ||
                    uiState.value.allArticles.isNotEmpty()
                )
            val syncMs = repository.getLastSyncEpochMs().takeIf { it > 0L }
                ?: if (result.isSuccess) System.currentTimeMillis() else transient.value.lastCacheUpdatedEpochMs
            transient.value = transient.value.copy(
                isLoading = false,
                hasLoadError = result.isFailure,
                isOfflineBackupActive = isOfflineOrFallback,
                lastCacheUpdatedEpochMs = syncMs,
                toastMessage = when {
                    manual && result.isSuccess -> localizedStr(R.string.toast_refresh_success, activeLang)
                    manual && result.isFailure -> localizedStr(
                        if (isOfflineOrFallback && uiState.value.allArticles.isNotEmpty()) {
                            R.string.offline_toast_using_cache
                        } else {
                            R.string.toast_refresh_error
                        },
                        activeLang
                    )
                    else -> transient.value.toastMessage
                }
            )
            if (result.isSuccess) {
                val latestPrefs = repository.userPreferences.first()
                if (latestPrefs.notificationsEnabled) {
                    val cachedArticles = repository.allArticles.first()
                    notificationHelper.dispatchAlertsIfEnabled(
                        articles = cachedArticles,
                        enabled = true,
                        scope = latestPrefs.notificationScope,
                        selectedProvinceName = latestPrefs.selectedProvince,
                        language = latestPrefs.language
                    )
                }
            }
        }
    }

    private fun loadWeatherForProvince(provinceName: String) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isWeatherLoading = true)
            val province = IraqiProvinces.findByName(provinceName)
            val weather = repository.fetchWeather(province)
            transient.value = transient.value.copy(
                weather = weather ?: transient.value.weather,
                isWeatherLoading = false
            )
        }
    }

    fun refreshWeather() {
        val currentProvince = uiState.value.selectedProvince
        if (locationTracker.hasLocationPermission() && transient.value.weather?.isFromGpsLocation == true) {
            detectLocationAndRefreshWeather(userInitiated = false)
        } else {
            loadWeatherForProvince(currentProvince)
        }
    }

    fun detectLocationAndRefreshWeather(userInitiated: Boolean = true) {
        viewModelScope.launch {
            transient.value = transient.value.copy(
                isDetectingLocation = true,
                isWeatherLoading = true
            )
            val coords = locationTracker.getCurrentCoordinates()
            val lang = uiState.value.language

            if (coords != null && IraqiProvinces.isWithinIraqBounds(coords.latitude, coords.longitude)) {
                val nearest = IraqiProvinces.nearestProvince(coords.latitude, coords.longitude)
                val weather = repository.fetchWeatherByCoordinates(
                    latitude = coords.latitude,
                    longitude = coords.longitude,
                    provinceName = nearest.nameAr,
                    isFromGpsLocation = true
                )
                repository.setSelectedProvince(nearest.nameAr)
                transient.value = transient.value.copy(
                    weather = weather ?: transient.value.weather,
                    isDetectingLocation = false,
                    isWeatherLoading = false,
                    toastMessage = if (userInitiated && weather != null) {
                        localizedStr(R.string.toast_location_detected, lang, nearest.displayName(lang))
                    } else {
                        transient.value.toastMessage
                    }
                )
            } else {
                val fallbackProvince = IraqiProvinces.findByName(uiState.value.selectedProvince)
                val weather = repository.fetchWeather(fallbackProvince)
                transient.value = transient.value.copy(
                    weather = weather ?: transient.value.weather,
                    isDetectingLocation = false,
                    isWeatherLoading = false,
                    toastMessage = when {
                        userInitiated && coords != null -> localizedStr(
                            R.string.toast_location_outside_iraq,
                            lang,
                            fallbackProvince.displayName(lang)
                        )
                        userInitiated -> localizedStr(R.string.toast_location_unavailable, lang)
                        else -> transient.value.toastMessage
                    }
                )
            }
        }
    }

    fun onLocationPermissionDenied() {
        val lang = uiState.value.language
        transient.value = transient.value.copy(
            isDetectingLocation = false,
            toastMessage = localizedStr(R.string.toast_location_permission_denied, lang)
        )
    }

    fun toggleSearch() {
        val nextVisible = !transient.value.isSearchVisible
        transient.value = transient.value.copy(
            isSearchVisible = nextVisible,
            searchQuery = if (!nextVisible) "" else transient.value.searchQuery
        )
    }

    fun updateSearchQuery(query: String) {
        transient.value = transient.value.copy(searchQuery = query)
    }

    fun clearSearch() {
        transient.value = transient.value.copy(searchQuery = "")
    }

    fun toggleTheme() {
        val nextDark = !uiState.value.isDarkTheme
        viewModelScope.launch {
            repository.setDarkTheme(nextDark)
        }
    }

    fun selectProvince(provinceName: String) {
        viewModelScope.launch {
            repository.setSelectedProvince(provinceName)
            val lang = uiState.value.language
            val displayProvince = IraqiProvinces.findByName(provinceName).displayName(lang)
            transient.value = transient.value.copy(
                toastMessage = localizedStr(R.string.toast_province_selected, lang, displayProvince)
            )
        }
    }

    fun selectLanguage(language: AppLanguage) {
        if (language == uiState.value.language) return
        viewModelScope.launch {
            val online = repository.isInternetAvailable()
            repository.setLanguage(language)
            transient.value = transient.value.copy(
                isLoading = online,
                hasLoadError = false,
                isOfflineBackupActive = !online,
                toastMessage = localizedStr(R.string.toast_language_changed, language, language.labelNative)
            )
            repository.retranslateCachedArticles(language)
            if (online) {
                val result = repository.refreshNews(transient.value.selectedCategory)
                val isFallback = result.isFailure && (
                    result.exceptionOrNull() is OfflineNoNetworkException ||
                        !repository.isInternetAvailable() ||
                        uiState.value.allArticles.isNotEmpty()
                    )
                transient.value = transient.value.copy(
                    isLoading = false,
                    hasLoadError = result.isFailure && uiState.value.filteredArticles.isEmpty(),
                    isOfflineBackupActive = isFallback,
                    lastCacheUpdatedEpochMs = repository.getLastSyncEpochMs().takeIf { it > 0L }
                        ?: transient.value.lastCacheUpdatedEpochMs
                )
            }
        }
    }

    fun selectFontSize(fontSize: ReadingFontSize) {
        viewModelScope.launch {
            repository.setFontSize(fontSize)
        }
    }

    fun setVerifiedSourcesOnly(enabled: Boolean) {
        viewModelScope.launch {
            repository.setVerifiedSourcesOnly(enabled)
            val lang = uiState.value.language
            transient.value = transient.value.copy(
                toastMessage = localizedStr(
                    if (enabled) R.string.toast_verified_enabled else R.string.toast_verified_disabled,
                    lang
                )
            )
            refreshNews(manual = false)
        }
    }

    fun setAutoRefreshEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setAutoRefreshEnabled(enabled)
            val lang = uiState.value.language
            transient.value = transient.value.copy(
                toastMessage = localizedStr(
                    if (enabled) R.string.toast_auto_refresh_enabled else R.string.toast_auto_refresh_disabled,
                    lang
                )
            )
        }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setNotificationsEnabled(enabled)
            val lang = uiState.value.language
            if (enabled) {
                notificationHelper.ensureChannel(lang)
            }
            transient.value = transient.value.copy(
                toastMessage = localizedStr(
                    if (enabled) R.string.toast_notifications_enabled else R.string.toast_notifications_disabled,
                    lang
                )
            )
        }
    }

    fun onNotificationPermissionDenied() {
        viewModelScope.launch {
            repository.setNotificationsEnabled(false)
            val lang = uiState.value.language
            transient.value = transient.value.copy(
                toastMessage = localizedStr(R.string.toast_notifications_permission_denied, lang)
            )
        }
    }

    fun setNotificationScope(scope: NotificationScope) {
        viewModelScope.launch {
            repository.setNotificationScope(scope)
            val lang = uiState.value.language
            val provinceDisplay = IraqiProvinces.findByName(uiState.value.selectedProvince).displayName(lang)
            val msg = when (scope) {
                NotificationScope.BREAKING_ONLY -> localizedStr(R.string.toast_notifications_scope_breaking, lang)
                NotificationScope.SELECTED_PROVINCE -> localizedStr(
                    R.string.toast_notifications_scope_province,
                    lang,
                    provinceDisplay
                )
            }
            transient.value = transient.value.copy(toastMessage = msg)
        }
    }

    fun setSourceEnabled(sourceId: String, enabled: Boolean) {
        viewModelScope.launch {
            repository.setSourceEnabled(sourceId, enabled)
            val lang = uiState.value.language
            val sourceLabel = TrustedSources.all.find { it.id == sourceId }?.displayName(lang) ?: sourceId
            transient.value = transient.value.copy(
                toastMessage = localizedStr(
                    if (enabled) R.string.toast_source_enabled else R.string.toast_source_disabled,
                    lang,
                    sourceLabel
                )
            )
            if (enabled) {
                refreshNews(manual = false, background = true)
            }
        }
    }

    fun enableAllSources() {
        viewModelScope.launch {
            repository.enableAllSources()
            val lang = uiState.value.language
            transient.value = transient.value.copy(
                toastMessage = localizedStr(R.string.toast_all_sources_enabled, lang)
            )
            refreshNews(manual = false, background = true)
        }
    }

    fun toggleSaveArticle(article: NewsArticle) {
        viewModelScope.launch {
            val nowSaved = repository.toggleSave(article)
            val lang = uiState.value.language
            transient.value = transient.value.copy(
                toastMessage = localizedStr(
                    if (nowSaved) R.string.toast_saved else R.string.toast_unsaved,
                    lang
                )
            )
        }
    }

    fun openArticle(article: NewsArticle) {
        val online = repository.isInternetAvailable()
        val needsFullText = online && article.fullContent.isNullOrBlank() && article.link.isNotBlank()
        val needsEnrichment = online && (article.fullContent.isNullOrBlank() || article.imageUrl.isNullOrBlank()) && article.link.isNotBlank()
        transient.value = transient.value.copy(
            openedArticleId = article.id,
            isFullArticleLoading = needsFullText
        )
        if (needsEnrichment) {
            val targetLanguage = uiState.value.language
            viewModelScope.launch {
                repository.fetchAndCacheFullArticle(article, targetLanguage)
                if (transient.value.openedArticleId == article.id) {
                    transient.value = transient.value.copy(isFullArticleLoading = false)
                }
            }
        }
    }

    fun closeArticle() {
        transient.value = transient.value.copy(
            openedArticleId = null,
            isFullArticleLoading = false
        )
    }

    fun clearToastMessage() {
        transient.value = transient.value.copy(toastMessage = null)
    }
}
