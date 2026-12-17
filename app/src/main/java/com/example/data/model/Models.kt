package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

typealias WordStatus = String // "know", "almost_learned", "confusion", "dont_know", "unrated"

@Entity(tableName = "courses")
data class CourseEntity(
    @PrimaryKey val id: String, // e.g. "course_barrons_333", "course_gre_mastery"
    val title: String,
    val description: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val columnHeadersJson: String? = null // JSON list of detected column headers
)

@Entity(tableName = "saved_articles")
data class ArticleEntity(
    @PrimaryKey val id: String,
    val title: String,
    val content: String,
    val author: String = "Unknown Author",
    val courseId: String = "course_default",
    val createdAt: Long = System.currentTimeMillis(),
    val wordCount: Int = 0,
    val sourceUrl: String = "",
    val websiteName: String = "",
    val publishedDate: String = "",
    val faviconUrl: String = "",
    val coverImageUrl: String = ""
)

@Entity(tableName = "article_book_groups")
data class ArticleBookGroupEntity(
    @PrimaryKey val id: String,
    val title: String,
    val subtitle: String = "",
    val articleIdsJson: String = "[]",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "deleted_article_titles")
data class DeletedArticleTitleEntity(
    @PrimaryKey val normalizedTitle: String,
    val originalTitle: String = "",
    val deletedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "vocabulary_words")
data class VocabularyWordEntity(
    @PrimaryKey val id: String,
    val word: String,
    val meaning: String,
    val group: String = "1",
    val synonyms: String? = null,
    val extraWord: String? = null,
    val extraMeaning: String? = null,
    val example: String? = null,
    val mnemonic: String? = null,
    val status: String = "unrated", // 'know' | 'almost_learned' | 'confusion' | 'dont_know' | 'unrated'
    val customPlacesJson: String? = null,
    val courseId: String = "course_default",
    val timesReviewed: Int = 0,
    val lastReviewedAt: Long = System.currentTimeMillis(),
    val isReported: Boolean = false,
    val reportReason: String? = null,
    val lastQuizStatus: String? = "not_studied", // "correct", "incorrect", "not_studied"
    val quizCorrectCount: Int = 0,
    val quizIncorrectCount: Int = 0
)

@Entity(tableName = "archived_word_progress")
data class ArchivedWordProgressEntity(
    @PrimaryKey val id: String, // composite "${courseId}_${normalizedWord}" or word.id
    val originalId: String,
    val word: String,
    val normalizedWord: String,
    val courseId: String,
    val status: String = "unrated",
    val timesReviewed: Int = 0,
    val lastReviewedAt: Long = System.currentTimeMillis(),
    val isReported: Boolean = false,
    val reportReason: String? = null,
    val lastQuizStatus: String? = "not_studied",
    val quizCorrectCount: Int = 0,
    val quizIncorrectCount: Int = 0,
    val archivedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "question_bank_items")
data class QuestionBankEntity(
    @PrimaryKey val id: String,
    val question: String,
    val opt1: String,
    val opt2: String,
    val opt3: String,
    val opt4: String,
    val opt5: String = "",
    val answer: String,
    val explanation: String? = null,
    val stem: String? = null,
    val stemId: String? = null,
    val filter1: String? = null,
    val filter2: String? = null,
    val filter3: String? = null,
    val filter1Label: String? = "Category",
    val filter2Label: String? = "Difficulty",
    val filter3Label: String? = "Source",
    val bankName: String = "General QB",
    val status: String = "unrated", // 'know', 'almost_learned', 'confusion', 'dont_know', 'unrated'
    val timesAnswered: Int = 0,
    val lastAnsweredAt: Long = 0L
)

data class QbProgressRecord(
    val id: String,
    val status: String = "unrated",
    val timesAnswered: Int = 0,
    val lastAnsweredAt: Long = 0L,
    val bankName: String? = null,
    val questionPrompt: String = ""
)

@Entity(tableName = "user_progress")
data class UserProgressEntity(
    @PrimaryKey val userId: String,
    val totalWords: Int = 0,
    val knowCount: Int = 0,
    val confusionCount: Int = 0,
    val dontKnowCount: Int = 0,
    val unratedCount: Int = 0,
    val streakDays: Int = 1,
    val quizCompleted: Int = 0,
    val quizTotalScore: Int = 0,
    val lastBackupTimestamp: Long = 0L,
    val lastCloudSyncTimestamp: Long = 0L
)

data class UserSession(
    val userId: String,
    val email: String? = null,
    val phoneNumber: String = "",
    val displayName: String,
    val isGuest: Boolean = false,
    val isGoogleUser: Boolean = false,
    val isAdmin: Boolean = false,
    val authMethod: String = "guest",
    val avatarUri: String? = null,
    val targetExam: String = "GRE / IELTS",
    val dailyWordGoal: Int = 20,
    val bio: String = "Aiming for GRE 330+ and IELTS 8.0"
)

object AuthLoginPolicy {
    fun shouldShowLoginScreen(currentUser: UserSession?, showLoginOverlay: Boolean): Boolean =
        currentUser == null || showLoginOverlay

    fun canDismissLoginScreen(currentUser: UserSession?): Boolean =
        currentUser != null

    fun shouldRestoreGuestOnBoot(hasFirebaseUser: Boolean, hasEnteredBefore: Boolean): Boolean =
        !hasFirebaseUser && hasEnteredBefore

    fun isSignedInAccount(currentUser: UserSession?, hasFirebaseUser: Boolean): Boolean =
        currentUser != null && !currentUser.isGuest && hasFirebaseUser
}

data class ManagedUserRecord(
    val id: String,
    val displayName: String,
    val email: String? = null,
    val phoneNumber: String = "",
    val authMethod: String = "email",
    val isAdmin: Boolean = false,
    val isSuspended: Boolean = false,
    val dailyWordGoal: Int = 20,
    val targetExam: String = "GRE / IELTS",
    val lastActiveAt: Long = System.currentTimeMillis()
)

object NaturalOrderComparator : Comparator<String> {
    private val chunkRegex = Regex("""\d+|\D+""")

    override fun compare(a: String?, b: String?): Int {
        val left = a.orEmpty().trim()
        val right = b.orEmpty().trim()
        if (left == right) return 0

        val leftChunks = chunkRegex.findAll(left).map { it.value }.toList()
        val rightChunks = chunkRegex.findAll(right).map { it.value }.toList()
        val count = minOf(leftChunks.size, rightChunks.size)

        for (i in 0 until count) {
            val lChunk = leftChunks[i]
            val rChunk = rightChunks[i]
            val lIsNum = lChunk[0].isDigit()
            val rIsNum = rChunk[0].isDigit()

            val cmp = if (lIsNum && rIsNum) {
                val lTrimmed = lChunk.trimStart('0')
                val rTrimmed = rChunk.trimStart('0')
                val lenCmp = lTrimmed.length.compareTo(rTrimmed.length)
                if (lenCmp != 0) lenCmp
                else {
                    val valCmp = lTrimmed.compareTo(rTrimmed)
                    if (valCmp != 0) valCmp else lChunk.length.compareTo(rChunk.length)
                }
            } else {
                lChunk.compareTo(rChunk, ignoreCase = true)
            }
            if (cmp != 0) return cmp
        }
        return leftChunks.size.compareTo(rightChunks.size)
    }
}
