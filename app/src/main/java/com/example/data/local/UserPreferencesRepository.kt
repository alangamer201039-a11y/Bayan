package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AppLanguage
import com.example.model.NotificationScope
import com.example.model.ReadingFontSize
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.bayanPrefsDataStore: DataStore<Preferences> by preferencesDataStore(name = "bayan_prefs")

data class UserPreferences(
    val selectedProvince: String = "صلاح الدين",
    val isDarkTheme: Boolean = true,
    val fontSize: ReadingFontSize = ReadingFontSize.MEDIUM,
    val verifiedSourcesOnly: Boolean = true,
    val autoRefreshEnabled: Boolean = true,
    val language: AppLanguage = AppLanguage.ARABIC,
    val notificationsEnabled: Boolean = false,
    val notificationScope: NotificationScope = NotificationScope.BREAKING_ONLY,
    val disabledSourceIds: Set<String> = emptySet(),
    val readArticleIds: Set<String> = emptySet()
)

class UserPreferencesRepository(private val context: Context) {
    private companion object {
        const val MAX_READ_IDS = 1000
    }

    private object Keys {
        val SELECTED_PROVINCE = stringPreferencesKey("selected_province")
        val IS_DARK_THEME = booleanPreferencesKey("is_dark_theme")
        val FONT_SIZE = stringPreferencesKey("font_size")
        val VERIFIED_SOURCES_ONLY = booleanPreferencesKey("verified_sources_only")
        val AUTO_REFRESH_ENABLED = booleanPreferencesKey("auto_refresh_enabled")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val NOTIFICATION_SCOPE = stringPreferencesKey("notification_scope")
        val DISABLED_SOURCE_IDS = stringSetPreferencesKey("disabled_source_ids")
        val READ_ARTICLE_IDS = stringPreferencesKey("read_article_ids")
    }

    val userPreferences: Flow<UserPreferences> = context.bayanPrefsDataStore.data.map { prefs ->
        UserPreferences(
            selectedProvince = prefs[Keys.SELECTED_PROVINCE] ?: "صلاح الدين",
            isDarkTheme = prefs[Keys.IS_DARK_THEME] ?: true,
            fontSize = ReadingFontSize.fromKey(prefs[Keys.FONT_SIZE] ?: ReadingFontSize.MEDIUM.key),
            verifiedSourcesOnly = prefs[Keys.VERIFIED_SOURCES_ONLY] ?: true,
            autoRefreshEnabled = prefs[Keys.AUTO_REFRESH_ENABLED] ?: true,
            language = AppLanguage.fromCode(prefs[Keys.APP_LANGUAGE] ?: AppLanguage.ARABIC.code),
            notificationsEnabled = prefs[Keys.NOTIFICATIONS_ENABLED] ?: false,
            notificationScope = NotificationScope.fromKey(
                prefs[Keys.NOTIFICATION_SCOPE] ?: NotificationScope.BREAKING_ONLY.key
            ),
            disabledSourceIds = prefs[Keys.DISABLED_SOURCE_IDS] ?: emptySet(),
            readArticleIds = prefs[Keys.READ_ARTICLE_IDS].toIdList().toSet()
        )
    }

    /** Keeps the most recently read ids only, so the file stays small. */
    suspend fun markArticleRead(id: String) {
        context.bayanPrefsDataStore.edit { prefs ->
            val ids = prefs[Keys.READ_ARTICLE_IDS].toIdList()
            if (id !in ids) {
                prefs[Keys.READ_ARTICLE_IDS] = (ids + id).takeLast(MAX_READ_IDS).joinToString("\n")
            }
        }
    }

    private fun String?.toIdList(): List<String> = this?.split("\n")?.filter { it.isNotBlank() }.orEmpty()

    suspend fun setSelectedProvince(province: String) {
        context.bayanPrefsDataStore.edit { prefs ->
            prefs[Keys.SELECTED_PROVINCE] = province
        }
    }

    suspend fun setDarkTheme(isDark: Boolean) {
        context.bayanPrefsDataStore.edit { prefs ->
            prefs[Keys.IS_DARK_THEME] = isDark
        }
    }

    suspend fun setFontSize(fontSize: ReadingFontSize) {
        context.bayanPrefsDataStore.edit { prefs ->
            prefs[Keys.FONT_SIZE] = fontSize.key
        }
    }

    suspend fun setVerifiedSourcesOnly(enabled: Boolean) {
        context.bayanPrefsDataStore.edit { prefs ->
            prefs[Keys.VERIFIED_SOURCES_ONLY] = enabled
        }
    }

    suspend fun setAutoRefreshEnabled(enabled: Boolean) {
        context.bayanPrefsDataStore.edit { prefs ->
            prefs[Keys.AUTO_REFRESH_ENABLED] = enabled
        }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.bayanPrefsDataStore.edit { prefs ->
            prefs[Keys.APP_LANGUAGE] = language.code
        }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        context.bayanPrefsDataStore.edit { prefs ->
            prefs[Keys.NOTIFICATIONS_ENABLED] = enabled
        }
    }

    suspend fun setNotificationScope(scope: NotificationScope) {
        context.bayanPrefsDataStore.edit { prefs ->
            prefs[Keys.NOTIFICATION_SCOPE] = scope.key
        }
    }

    suspend fun setSourceEnabled(sourceId: String, enabled: Boolean) {
        context.bayanPrefsDataStore.edit { prefs ->
            val current = prefs[Keys.DISABLED_SOURCE_IDS]?.toMutableSet() ?: mutableSetOf()
            if (enabled) {
                current.remove(sourceId)
            } else {
                current.add(sourceId)
            }
            prefs[Keys.DISABLED_SOURCE_IDS] = current
        }
    }

    suspend fun enableAllSources() {
        context.bayanPrefsDataStore.edit { prefs ->
            prefs.remove(Keys.DISABLED_SOURCE_IDS)
        }
    }
}
