package com.example.data.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.model.AppLanguage
import com.example.model.IraqiProvinces
import com.example.model.NewsArticle
import com.example.model.NewsCategory
import com.example.model.NotificationScope

class NewsNotificationHelper(
    private val context: Context,
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )
) {
    fun hasNotificationPermission(): Boolean {
        val runtimeGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return runtimeGranted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun ensureChannel(language: AppLanguage = AppLanguage.ARABIC) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        val channelName = if (language == AppLanguage.KURDISH) {
            "ئاگادارکردنەوەی هەواڵەکانی بەیان عێراق"
        } else {
            "تنبيهات أخبار بيان العراق"
        }
        val channelDesc = if (language == AppLanguage.KURDISH) {
            "ئاگادارکردنەوەی هەواڵە بەپەلەکان و هەواڵی پارێزگای هەڵبژێردراو"
        } else {
            "إشعارات فورية للأخبار العاجلة وأخبار المحافظة المختارة"
        }
        val channel = NotificationChannel(
            CHANNEL_ID,
            channelName,
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = channelDesc
        }
        manager.createNotificationChannel(channel)
    }

    internal fun matchesScope(
        article: NewsArticle,
        scope: NotificationScope,
        selectedProvinceName: String
    ): Boolean {
        return when (scope) {
            NotificationScope.BREAKING_ONLY ->
                article.isBreaking || article.categoryId == NewsCategory.BREAKING.id
            NotificationScope.SELECTED_PROVINCE ->
                matchesProvince(article, selectedProvinceName)
        }
    }

    internal fun matchesProvince(
        article: NewsArticle,
        selectedProvinceName: String
    ): Boolean {
        val province = IraqiProvinces.findByName(selectedProvinceName)
        val tokens = buildList {
            add(province.nameAr)
            add(province.nameAr.substringBefore(" ("))
            province.nameAr.substringAfter(" (", "").substringBefore(")", "")
                .takeIf { it.isNotBlank() }
                ?.let { add(it) }
            add(province.nameCkb)
            add(province.nameCkb.substringBefore(" ("))
            province.nameCkb.substringAfter(" (", "").substringBefore(")", "")
                .takeIf { it.isNotBlank() }
                ?.let { add(it) }
        }.map { it.trim() }.filter { it.length >= 2 }.distinct()

        val haystack = "${article.title} ${article.summary}"
        return tokens.any { token -> haystack.contains(token, ignoreCase = true) }
    }

    internal fun filterEligibleArticles(
        articles: List<NewsArticle>,
        scope: NotificationScope,
        selectedProvinceName: String,
        alreadyNotifiedIds: Set<String>
    ): List<NewsArticle> {
        return articles
            .filter { it.id !in alreadyNotifiedIds }
            .filter { matchesScope(it, scope, selectedProvinceName) }
            .sortedByDescending { it.publishedEpochMs }
    }

    @SuppressLint("MissingPermission")
    fun dispatchAlertsIfEnabled(
        articles: List<NewsArticle>,
        enabled: Boolean,
        scope: NotificationScope,
        selectedProvinceName: String,
        language: AppLanguage
    ): Int {
        if (!enabled || articles.isEmpty() || !hasNotificationPermission()) {
            return 0
        }
        ensureChannel(language)

        val notifiedIds = loadNotifiedIds().toMutableSet()
        val eligible = filterEligibleArticles(
            articles = articles,
            scope = scope,
            selectedProvinceName = selectedProvinceName,
            alreadyNotifiedIds = notifiedIds
        ).take(MAX_NOTIFICATIONS_PER_BATCH)

        if (eligible.isEmpty()) return 0

        val manager = NotificationManagerCompat.from(context)
        var postedCount = 0

        eligible.forEach { article ->
            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_ARTICLE_ID, article.id)
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                article.id.hashCode(),
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val labelPrefix = when (scope) {
                NotificationScope.BREAKING_ONLY -> if (language == AppLanguage.KURDISH) "بەپەلە • " else "عاجل • "
                NotificationScope.SELECTED_PROVINCE -> {
                    val provLabel = IraqiProvinces.findByName(selectedProvinceName).displayName(language)
                    "$provLabel • "
                }
            }

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_bayan)
                .setContentTitle("$labelPrefix${article.source}")
                .setContentText(article.title)
                .setStyle(
                    NotificationCompat.BigTextStyle()
                        .bigText(article.summary.ifBlank { article.title })
                )
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

            val posted = runCatching {
                manager.notify(article.id.hashCode(), notification)
                true
            }.getOrDefault(false)

            if (posted) {
                notifiedIds.add(article.id)
                postedCount++
            }
        }

        if (postedCount > 0) {
            saveNotifiedIds(notifiedIds)
        }
        return postedCount
    }

    private fun loadNotifiedIds(): List<String> {
        val raw = prefs.getString(KEY_NOTIFIED_IDS, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split(",").filter { it.isNotBlank() }
    }

    private fun saveNotifiedIds(ids: Set<String>) {
        val trimmed = ids.toList().takeLast(MAX_STORED_IDS)
        prefs.edit().putString(KEY_NOTIFIED_IDS, trimmed.joinToString(",")).apply()
    }

    companion object {
        const val CHANNEL_ID = "bayan_news_alerts"
        const val EXTRA_ARTICLE_ID = "extra_article_id"
        private const val PREFS_NAME = "bayan_notification_history"
        private const val KEY_NOTIFIED_IDS = "notified_article_ids"
        private const val MAX_NOTIFICATIONS_PER_BATCH = 2
        private const val MAX_STORED_IDS = 150
    }
}
