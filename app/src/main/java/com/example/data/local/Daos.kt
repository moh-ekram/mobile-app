package com.example.data.local

import androidx.room.*
import com.example.data.model.*
import kotlinx.coroutines.flow.Flow

@Dao
interface CourseDao {
    @Query("SELECT * FROM courses ORDER BY createdAt ASC")
    fun getAllCourses(): Flow<List<CourseEntity>>

    @Query("SELECT * FROM courses ORDER BY createdAt ASC")
    suspend fun getAllCoursesList(): List<CourseEntity>

    @Query("SELECT * FROM courses WHERE id = :id LIMIT 1")
    suspend fun getCourseById(id: String): CourseEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCourse(course: CourseEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCourses(courses: List<CourseEntity>)

    @Delete
    suspend fun deleteCourse(course: CourseEntity)

    @Query("DELETE FROM courses WHERE id = :id")
    suspend fun deleteCourseById(id: String)

    @Query("UPDATE courses SET title = :newTitle WHERE id = :courseId")
    suspend fun updateCourseTitle(courseId: String, newTitle: String)

    @Query("UPDATE courses SET title = :newTitle, description = :newDesc WHERE id = :courseId")
    suspend fun updateCourseMetadata(courseId: String, newTitle: String, newDesc: String?)

    @Query("DELETE FROM courses")
    suspend fun clearAll()
}

@Dao
interface ArticleDao {
    @Query("SELECT * FROM saved_articles ORDER BY createdAt DESC")
    fun getAllArticles(): Flow<List<ArticleEntity>>

    @Query("SELECT * FROM saved_articles ORDER BY createdAt DESC")
    suspend fun getAllArticlesList(): List<ArticleEntity>

    @Query("SELECT * FROM saved_articles WHERE courseId = :courseId ORDER BY createdAt DESC")
    fun getArticlesByCourse(courseId: String): Flow<List<ArticleEntity>>

    @Query("SELECT * FROM saved_articles WHERE id = :id LIMIT 1")
    suspend fun getArticleById(id: String): ArticleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertArticle(article: ArticleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertArticles(articles: List<ArticleEntity>)

    @Delete
    suspend fun deleteArticle(article: ArticleEntity)

    @Query("DELETE FROM saved_articles WHERE id = :id")
    suspend fun deleteArticleById(id: String)

    @Query("DELETE FROM saved_articles")
    suspend fun clearAll()
}

@Dao
interface ArticleBookGroupDao {
    @Query("SELECT * FROM article_book_groups ORDER BY updatedAt DESC")
    fun getAllBookGroups(): Flow<List<ArticleBookGroupEntity>>

    @Query("SELECT * FROM article_book_groups WHERE id = :id LIMIT 1")
    suspend fun getBookGroupById(id: String): ArticleBookGroupEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBookGroup(group: ArticleBookGroupEntity)

    @Query("DELETE FROM article_book_groups WHERE id = :id")
    suspend fun deleteBookGroupById(id: String)

    @Query("DELETE FROM article_book_groups")
    suspend fun clearAll()
}

@Dao
interface DeletedArticleDao {
    @Query("SELECT normalizedTitle FROM deleted_article_titles")
    suspend fun getAllDeletedNormalizedTitles(): List<String>

    @Query("SELECT * FROM deleted_article_titles")
    suspend fun getAllDeletedEntities(): List<DeletedArticleTitleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeleted(entity: DeletedArticleTitleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeletedList(list: List<DeletedArticleTitleEntity>)

    @Query("DELETE FROM deleted_article_titles WHERE normalizedTitle = :normalizedTitle")
    suspend fun removeDeleted(normalizedTitle: String)

    @Query("DELETE FROM deleted_article_titles")
    suspend fun clearAll()
}

@Dao
interface VocabularyDao {
    @Query("SELECT * FROM vocabulary_words ORDER BY `group` ASC, id ASC")
    fun getAllWords(): Flow<List<VocabularyWordEntity>>

    @Query("SELECT * FROM vocabulary_words ORDER BY `group` ASC, id ASC")
    suspend fun getAllWordsList(): List<VocabularyWordEntity>

    @Query("SELECT * FROM vocabulary_words WHERE courseId = :courseId ORDER BY `group` ASC, id ASC")
    fun getWordsByCourse(courseId: String): Flow<List<VocabularyWordEntity>>

    @Query("SELECT * FROM vocabulary_words WHERE courseId = :courseId ORDER BY `group` ASC, id ASC")
    suspend fun getWordsListByCourse(courseId: String): List<VocabularyWordEntity>

    @Query("SELECT DISTINCT `group` FROM vocabulary_words WHERE courseId = :courseId ORDER BY `group` ASC")
    fun getDistinctGroupsByCourse(courseId: String): Flow<List<String>>

    @Query("SELECT * FROM vocabulary_words WHERE `group` = :group ORDER BY id ASC")
    fun getWordsByGroup(group: String): Flow<List<VocabularyWordEntity>>

    @Query("SELECT DISTINCT `group` FROM vocabulary_words ORDER BY `group` ASC")
    fun getDistinctGroups(): Flow<List<String>>

    @Query("SELECT * FROM vocabulary_words WHERE id = :id LIMIT 1")
    suspend fun getWordById(id: String): VocabularyWordEntity?

    @Query("SELECT * FROM vocabulary_words WHERE id IN (:ids)")
    suspend fun getWordsByIds(ids: List<String>): List<VocabularyWordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWords(words: List<VocabularyWordEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWord(word: VocabularyWordEntity)

    @Update
    suspend fun updateWord(word: VocabularyWordEntity)

    @Query("SELECT * FROM archived_word_progress WHERE originalId IN (:ids)")
    suspend fun getArchivedProgressForWords(ids: List<String>): List<ArchivedWordProgressEntity>

    /**
     * Upserts incoming words while preserving all user learning progress,
     * flashcard ratings, quiz counts, and review timestamps strictly and solely
     * for matching word IDs (never by word text or any other column).
     * Returns Pair(updatedExistingCount, insertedNewCount).
     */
    @Transaction
    suspend fun safeUpsertWordsPreservingProgress(incomingWords: List<VocabularyWordEntity>): Pair<Int, Int> {
        if (incomingWords.isEmpty()) return Pair(0, 0)
        val incomingIds = incomingWords.map { it.id }
        // Batch fetch all existing words that share IDs with incoming words
        val existingWordsMap = getWordsByIds(incomingIds).associateBy { it.id }
        val archivedList = try {
            getArchivedProgressForWords(incomingIds)
        } catch (_: Exception) {
            emptyList()
        }
        val archivedById = archivedList.associateBy { it.originalId }

        var updatedCount = 0
        var insertedCount = 0

        val merged = incomingWords.map { incoming ->
            // Strictly match word progress solely and fundamentally by id column only
            val existing = existingWordsMap[incoming.id]
            val archived = archivedById[incoming.id]

            if (existing != null) {
                updatedCount++
                // Preserve user learning progress and quiz statistics
                incoming.copy(
                    status = if (existing.status.isNotBlank() && existing.status != "unrated") existing.status else incoming.status,
                    timesReviewed = existing.timesReviewed,
                    lastReviewedAt = existing.lastReviewedAt,
                    isReported = existing.isReported,
                    reportReason = existing.reportReason,
                    lastQuizStatus = existing.lastQuizStatus,
                    quizCorrectCount = existing.quizCorrectCount,
                    quizIncorrectCount = existing.quizIncorrectCount
                )
            } else if (archived != null && (archived.status != "unrated" || archived.timesReviewed > 0 || archived.quizCorrectCount > 0 || archived.quizIncorrectCount > 0 || archived.isReported)) {
                // Restored from archived progress of previously deleted course with matching originalId
                updatedCount++
                incoming.copy(
                    status = archived.status,
                    timesReviewed = archived.timesReviewed,
                    lastReviewedAt = archived.lastReviewedAt,
                    isReported = archived.isReported,
                    reportReason = archived.reportReason,
                    lastQuizStatus = archived.lastQuizStatus,
                    quizCorrectCount = archived.quizCorrectCount,
                    quizIncorrectCount = archived.quizIncorrectCount
                )
            } else {
                insertedCount++
                incoming
            }
        }
        insertWords(merged)
        return Pair(updatedCount, insertedCount)
    }

    @Query("UPDATE vocabulary_words SET status = :status, timesReviewed = timesReviewed + 1, lastReviewedAt = :timestamp WHERE id = :id")
    suspend fun updateWordStatus(id: String, status: String, timestamp: Long = System.currentTimeMillis())

    @Query("UPDATE vocabulary_words SET isReported = :isReported, reportReason = :reason WHERE id = :id")
    suspend fun reportWord(id: String, isReported: Boolean = true, reason: String? = null)

    @Query("UPDATE vocabulary_words SET lastQuizStatus = :status, quizCorrectCount = CASE WHEN :isCorrect = 1 THEN quizCorrectCount + 1 ELSE quizCorrectCount END, quizIncorrectCount = CASE WHEN :isCorrect = 0 THEN quizIncorrectCount + 1 ELSE quizIncorrectCount END WHERE id = :id")
    suspend fun recordQuizAttempt(id: String, status: String, isCorrect: Boolean)

    @Delete
    suspend fun deleteWord(word: VocabularyWordEntity)

    @Query("DELETE FROM vocabulary_words WHERE id = :id")
    suspend fun deleteWordById(id: String)

    @Query("DELETE FROM vocabulary_words WHERE id IN (:ids)")
    suspend fun deleteWordsByIds(ids: List<String>)

    @Query("UPDATE vocabulary_words SET `group` = :newGroup WHERE id IN (:ids)")
    suspend fun updateGroupForWords(ids: List<String>, newGroup: String)

    @Query("UPDATE vocabulary_words SET courseId = :newCourseId WHERE id IN (:ids)")
    suspend fun moveWordsToCourse(ids: List<String>, newCourseId: String)

    @Query("UPDATE vocabulary_words SET status = :newStatus WHERE id IN (:ids)")
    suspend fun updateStatusForWords(ids: List<String>, newStatus: String)

    @Query("DELETE FROM vocabulary_words WHERE courseId = :courseId")
    suspend fun deleteWordsByCourse(courseId: String)

    @Transaction
    suspend fun pruneRemovedWordsInCourse(courseId: String, activeWordIds: Set<String>): List<VocabularyWordEntity> {
        if (activeWordIds.isEmpty()) return emptyList()
        val existing = getWordsListByCourse(courseId)
        val toRemove = existing.filter { it.id !in activeWordIds }
        if (toRemove.isNotEmpty()) {
            toRemove.map { it.id }.chunked(500).forEach { chunk ->
                deleteWordsByIds(chunk)
            }
        }
        return toRemove
    }

    @Query(
        """
        UPDATE vocabulary_words
        SET status = 'unrated',
            timesReviewed = 0,
            lastReviewedAt = 0,
            isReported = 0,
            reportReason = NULL,
            lastQuizStatus = 'not_studied',
            quizCorrectCount = 0,
            quizIncorrectCount = 0
        """
    )
    suspend fun resetAllWordProgress()

    @Query("DELETE FROM vocabulary_words")
    suspend fun clearAll()
}

@Dao
interface QuestionBankDao {
    @Query("SELECT * FROM question_bank_items ORDER BY id ASC")
    fun getAllQuestions(): Flow<List<QuestionBankEntity>>

    @Query("SELECT * FROM question_bank_items ORDER BY id ASC")
    suspend fun getAllQuestionsList(): List<QuestionBankEntity>

    @Query("SELECT DISTINCT bankName FROM question_bank_items ORDER BY bankName ASC")
    fun getDistinctBankNames(): Flow<List<String>>

    @Query("SELECT DISTINCT bankName FROM question_bank_items ORDER BY bankName ASC")
    suspend fun getDistinctBankNamesList(): List<String>

    @Query("SELECT * FROM question_bank_items WHERE bankName = :bankName ORDER BY id ASC")
    fun getQuestionsByBank(bankName: String): Flow<List<QuestionBankEntity>>

    @Query("SELECT * FROM question_bank_items WHERE bankName = :bankName ORDER BY id ASC")
    suspend fun getQuestionsListByBank(bankName: String): List<QuestionBankEntity>

    @Query("SELECT * FROM question_bank_items WHERE id = :id LIMIT 1")
    suspend fun getQuestionById(id: String): QuestionBankEntity?

    @Query("UPDATE question_bank_items SET status = :status, timesAnswered = :timesAnswered, lastAnsweredAt = :lastAnsweredAt WHERE id = :id")
    suspend fun updateQuestionProgress(id: String, status: String, timesAnswered: Int, lastAnsweredAt: Long)

    @Transaction
    suspend fun insertOrMergeQuestions(
        incoming: List<QuestionBankEntity>,
        savedProgressMap: Map<String, QbProgressRecord> = emptyMap()
    ): Pair<Int, Int> {
        if (incoming.isEmpty()) return Pair(0, 0)
        val existingMap = getAllQuestionsList().associateBy { it.id }

        var updated = 0
        var inserted = 0
        val merged = incoming.map { inc ->
            val ex = existingMap[inc.id]
            val savedProg = savedProgressMap[inc.id]

            val matchedProg = when {
                savedProg != null && savedProg.status.isNotBlank() && savedProg.status != "unrated" -> savedProg
                ex != null && ex.status.isNotBlank() && ex.status != "unrated" -> QbProgressRecord(ex.id, ex.status, ex.timesAnswered, ex.lastAnsweredAt, ex.bankName, ex.question)
                savedProg != null && savedProg.timesAnswered > 0 -> savedProg
                ex != null && ex.timesAnswered > 0 -> QbProgressRecord(ex.id, ex.status, ex.timesAnswered, ex.lastAnsweredAt, ex.bankName, ex.question)
                savedProg != null -> savedProg
                ex != null -> QbProgressRecord(ex.id, ex.status, ex.timesAnswered, ex.lastAnsweredAt, ex.bankName, ex.question)
                else -> null
            }

            if (ex != null || (matchedProg != null && (matchedProg.status != "unrated" || matchedProg.timesAnswered > 0))) {
                updated++
                if (matchedProg != null) {
                    inc.copy(
                        status = if (matchedProg.status.isNotBlank() && matchedProg.status != "unrated") matchedProg.status else inc.status,
                        timesAnswered = maxOf(matchedProg.timesAnswered, inc.timesAnswered),
                        lastAnsweredAt = maxOf(matchedProg.lastAnsweredAt, inc.lastAnsweredAt)
                    )
                } else {
                    inc
                }
            } else {
                inserted++
                inc
            }
        }
        insertQuestions(merged)
        return Pair(updated, inserted)
    }

    @Query("UPDATE question_bank_items SET status = :status, timesAnswered = timesAnswered + 1, lastAnsweredAt = :timestamp WHERE id = :id")
    suspend fun updateQuestionStatus(id: String, status: String, timestamp: Long = System.currentTimeMillis())

    @Query("DELETE FROM question_bank_items WHERE bankName = :bankName")
    suspend fun deleteQuestionsByBankName(bankName: String)

    @Query("UPDATE question_bank_items SET bankName = :newBankName WHERE bankName = :oldBankName")
    suspend fun renameBank(oldBankName: String, newBankName: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertQuestions(questions: List<QuestionBankEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertQuestion(question: QuestionBankEntity)

    @Delete
    suspend fun deleteQuestion(question: QuestionBankEntity)

    @Query("DELETE FROM question_bank_items WHERE id = :id")
    suspend fun deleteQuestionById(id: String)

    @Query("DELETE FROM question_bank_items WHERE id IN (:ids)")
    suspend fun deleteQuestionsByIds(ids: List<String>)

    @Transaction
    suspend fun pruneRemovedQuestionsInBank(bankName: String, activeIds: Set<String>): Int {
        if (activeIds.isEmpty()) return 0
        val existing = getQuestionsListByBank(bankName)
        val toRemoveIds = existing.filter { it.id !in activeIds }.map { it.id }
        if (toRemoveIds.isNotEmpty()) {
            toRemoveIds.chunked(500).forEach { chunk ->
                deleteQuestionsByIds(chunk)
            }
        }
        return toRemoveIds.size
    }

    @Query(
        """
        UPDATE question_bank_items
        SET status = 'unrated',
            timesAnswered = 0,
            lastAnsweredAt = 0
        """
    )
    suspend fun resetAllQuestionProgress()

    @Query("DELETE FROM question_bank_items")
    suspend fun clearAll()
}

@Dao
interface UserProgressDao {
    @Query("SELECT * FROM user_progress WHERE userId = :userId LIMIT 1")
    fun getProgress(userId: String): Flow<UserProgressEntity?>

    @Query("SELECT * FROM user_progress WHERE userId = :userId LIMIT 1")
    suspend fun getProgressOnce(userId: String): UserProgressEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdate(progress: UserProgressEntity)

    @Query("DELETE FROM user_progress")
    suspend fun clearAll()
}

@Dao
interface ArchivedWordProgressDao {
    @Query("SELECT * FROM archived_word_progress")
    suspend fun getAll(): List<ArchivedWordProgressEntity>

    @Query("SELECT * FROM archived_word_progress WHERE courseId = :courseId")
    suspend fun getByCourse(courseId: String): List<ArchivedWordProgressEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<ArchivedWordProgressEntity>)

    @Query("DELETE FROM archived_word_progress WHERE courseId = :courseId")
    suspend fun deleteByCourse(courseId: String)

    @Query("DELETE FROM archived_word_progress")
    suspend fun clearAll()
}


