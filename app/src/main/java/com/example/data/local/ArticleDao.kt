package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ArticleDao {
    // Newest 500 plus every saved article, so the list cannot grow without bound.
    @Query(
        "SELECT * FROM articles WHERE isSaved = 1 OR id IN " +
            "(SELECT id FROM articles ORDER BY publishedEpochMs DESC LIMIT 500) " +
            "ORDER BY publishedEpochMs DESC"
    )
    fun observeAllArticles(): Flow<List<ArticleEntity>>

    @Query("SELECT * FROM articles WHERE isSaved = 1 ORDER BY savedAtMs DESC")
    fun observeSavedArticles(): Flow<List<ArticleEntity>>

    @Query("SELECT * FROM articles WHERE id IN (:ids)")
    suspend fun getArticlesByIds(ids: List<String>): List<ArticleEntity>

    @Query("SELECT id FROM articles WHERE isSaved = 1")
    suspend fun getSavedArticleIds(): List<String>

    @Query("SELECT COUNT(*) FROM articles")
    suspend fun getArticleCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertArticles(articles: List<ArticleEntity>)

    @Query("UPDATE articles SET isSaved = :isSaved, savedAtMs = :savedAtMs WHERE id = :id")
    suspend fun updateSavedState(id: String, isSaved: Boolean, savedAtMs: Long)

    @Query("UPDATE articles SET source = :source, title = :title, summary = :summary, fullContent = :fullContent, languageCode = :languageCode WHERE id = :id")
    suspend fun updateTranslatedContent(
        id: String,
        source: String,
        title: String,
        summary: String,
        fullContent: String?,
        languageCode: String
    )

    @Query(
        "UPDATE articles SET summary = :summary, fullContent = :fullContent, originalSummary = :originalSummary, " +
            "originalFullContent = :originalFullContent, originalLanguageCode = :originalLanguageCode, " +
            "languageCode = :languageCode, " +
            "imageUrl = CASE WHEN imageUrl IS NULL OR imageUrl = '' THEN :imageUrl ELSE imageUrl END WHERE id = :id"
    )
    suspend fun updateFullContent(
        id: String,
        summary: String,
        fullContent: String,
        originalSummary: String,
        originalFullContent: String,
        originalLanguageCode: String,
        languageCode: String,
        imageUrl: String?
    )

    @Query("UPDATE articles SET imageUrl = :imageUrl WHERE id = :id AND (imageUrl IS NULL OR imageUrl = '')")
    suspend fun updateArticleImageIfMissing(id: String, imageUrl: String)

    @Query("DELETE FROM articles WHERE isSaved = 0 AND cachedAtMs < :cutoffMs")
    suspend fun pruneOldCache(cutoffMs: Long)
}
