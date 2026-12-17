package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.model.*

@Database(
    entities = [
        VocabularyWordEntity::class,
        QuestionBankEntity::class,
        UserProgressEntity::class,
        CourseEntity::class,
        ArticleEntity::class,
        DeletedArticleTitleEntity::class,
        ArchivedWordProgressEntity::class,
        BookEntity::class,
        BookPageEntity::class,
        BookTocEntity::class,
        BookBookmarkEntity::class,
        BookHighlightEntity::class,
        BookNoteEntity::class,
        ArticleBookGroupEntity::class,
        ExamCourseEntity::class,
        ExamEntity::class,
        ExamQuestionEntity::class,
        ExamAttemptEntity::class
    ],
    version = 20,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun vocabularyDao(): VocabularyDao
    abstract fun questionBankDao(): QuestionBankDao
    abstract fun userProgressDao(): UserProgressDao
    abstract fun courseDao(): CourseDao
    abstract fun articleDao(): ArticleDao
    abstract fun articleBookGroupDao(): ArticleBookGroupDao
    abstract fun deletedArticleDao(): DeletedArticleDao
    abstract fun archivedWordProgressDao(): ArchivedWordProgressDao
    abstract fun bookDao(): BookDao
    abstract fun examDao(): ExamDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try {
                    db.execSQL("ALTER TABLE `exam_courses` ADD COLUMN `themeAccentHex` TEXT NOT NULL DEFAULT ''")
                } catch (_: Exception) {
                }
            }
        }

        val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val alterStatements = listOf(
                    "ALTER TABLE `exams` ADD COLUMN `courseIds` TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE `exams` ADD COLUMN `instruction` TEXT NOT NULL DEFAULT ''"
                )
                for (stmt in alterStatements) {
                    try {
                        db.execSQL(stmt)
                    } catch (_: Exception) {
                    }
                }
            }
        }

        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `exam_courses` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `subtitle` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `isEnrolled` INTEGER NOT NULL,
                        `sourceUrl` TEXT NOT NULL,
                        `sourceFileName` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                val alterStatements = listOf(
                    "ALTER TABLE `exams` ADD COLUMN `courseId` TEXT NOT NULL DEFAULT 'exam_course_general'",
                    "ALTER TABLE `exams` ADD COLUMN `courseTitle` TEXT NOT NULL DEFAULT 'General Exams'",
                    "ALTER TABLE `exams` ADD COLUMN `serialNumber` INTEGER NOT NULL DEFAULT 1",
                    "ALTER TABLE `exams` ADD COLUMN `syllabus` TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE `exams` ADD COLUMN `startTime` TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE `exams` ADD COLUMN `endTime` TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE `exam_attempts` ADD COLUMN `examCourseId` TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE `exam_attempts` ADD COLUMN `answersJson` TEXT NOT NULL DEFAULT '{}'",
                    "ALTER TABLE `exam_attempts` ADD COLUMN `isRunningAttempt` INTEGER NOT NULL DEFAULT 1",
                    "ALTER TABLE `exam_attempts` ADD COLUMN `participantUid` TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE `exam_attempts` ADD COLUMN `participantName` TEXT NOT NULL DEFAULT ''"
                )
                for (stmt in alterStatements) {
                    try {
                        db.execSQL(stmt)
                    } catch (_: Exception) {
                    }
                }
                // Auto-create enrolled ExamCourse records for any pre-existing exams
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `exam_courses` (
                        `id`, `title`, `subtitle`, `description`, `isEnrolled`, `sourceUrl`, `sourceFileName`, `createdAt`, `updatedAt`
                    )
                    SELECT DISTINCT
                        `courseId`,
                        `courseTitle`,
                        '',
                        'Imported exam series',
                        1,
                        '',
                        `sourceFileName`,
                        MIN(`createdAt`),
                        MAX(`updatedAt`)
                    FROM `exams`
                    GROUP BY `courseId`
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `exams` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `subject` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `examDate` TEXT NOT NULL,
                        `durationMinutes` INTEGER NOT NULL,
                        `totalMarks` REAL NOT NULL,
                        `passMarks` REAL NOT NULL,
                        `marksPerQuestion` REAL NOT NULL,
                        `negativeMarkPerWrong` REAL NOT NULL,
                        `status` TEXT NOT NULL,
                        `sourceFileName` TEXT NOT NULL,
                        `questionCount` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `exam_questions` (
                        `id` TEXT NOT NULL,
                        `examId` TEXT NOT NULL,
                        `orderIndex` INTEGER NOT NULL,
                        `question` TEXT NOT NULL,
                        `opt1` TEXT NOT NULL,
                        `opt2` TEXT NOT NULL,
                        `opt3` TEXT NOT NULL,
                        `opt4` TEXT NOT NULL,
                        `opt5` TEXT NOT NULL,
                        `answer` TEXT NOT NULL,
                        `explanation` TEXT,
                        `stem` TEXT,
                        `subject` TEXT NOT NULL,
                        `marks` REAL NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`examId`) REFERENCES `exams`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_exam_questions_examId` ON `exam_questions` (`examId`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `exam_attempts` (
                        `id` TEXT NOT NULL,
                        `examId` TEXT NOT NULL,
                        `examTitle` TEXT NOT NULL,
                        `attemptedAt` INTEGER NOT NULL,
                        `totalQuestions` INTEGER NOT NULL,
                        `answeredCount` INTEGER NOT NULL,
                        `correctCount` INTEGER NOT NULL,
                        `wrongCount` INTEGER NOT NULL,
                        `skippedCount` INTEGER NOT NULL,
                        `obtainedMarks` REAL NOT NULL,
                        `totalMarks` REAL NOT NULL,
                        `passed` INTEGER NOT NULL,
                        `durationSecondsUsed` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`examId`) REFERENCES `exams`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_exam_attempts_examId` ON `exam_attempts` (`examId`)")
            }
        }

        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try {
                    db.execSQL("ALTER TABLE `book_pages` ADD COLUMN `htmlContent` TEXT NOT NULL DEFAULT ''")
                } catch (_: Exception) {
                }
            }
        }

        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS `game_practice_items`")
                db.execSQL("DROP TABLE IF EXISTS `flashcards`")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `books_new` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `author` TEXT NOT NULL,
                        `subject` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `format` TEXT NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `localFilePath` TEXT NOT NULL,
                        `sourceType` TEXT NOT NULL,
                        `sourceRef` TEXT NOT NULL,
                        `fileSizeBytes` INTEGER NOT NULL,
                        `totalPages` INTEGER NOT NULL,
                        `lastReadPage` INTEGER NOT NULL,
                        `indexStatus` TEXT NOT NULL,
                        `indexError` TEXT,
                        `importedAt` INTEGER NOT NULL,
                        `lastOpenedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `books_new` (
                        `id`, `title`, `author`, `subject`, `description`, `format`, `fileName`,
                        `localFilePath`, `sourceType`, `sourceRef`, `fileSizeBytes`, `totalPages`,
                        `lastReadPage`, `indexStatus`, `indexError`, `importedAt`, `lastOpenedAt`
                    )
                    SELECT
                        `id`, `title`, `author`, `subject`, `description`, `format`, `fileName`,
                        `localFilePath`, `sourceType`, `sourceRef`, `fileSizeBytes`, `totalPages`,
                        `lastReadPage`, `indexStatus`, `indexError`, `importedAt`, `lastOpenedAt`
                    FROM `books`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `books`")
                db.execSQL("ALTER TABLE `books_new` RENAME TO `books`")
            }
        }

        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val alterStatements = listOf(
                    "ALTER TABLE `saved_articles` ADD COLUMN `sourceUrl` TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE `saved_articles` ADD COLUMN `websiteName` TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE `saved_articles` ADD COLUMN `publishedDate` TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE `saved_articles` ADD COLUMN `faviconUrl` TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE `saved_articles` ADD COLUMN `coverImageUrl` TEXT NOT NULL DEFAULT ''"
                )
                for (stmt in alterStatements) {
                    try {
                        db.execSQL(stmt)
                    } catch (_: Exception) {
                    }
                }
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `article_book_groups` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `subtitle` TEXT NOT NULL,
                        `articleIdsJson` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `books` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `author` TEXT NOT NULL,
                        `subject` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `format` TEXT NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `localFilePath` TEXT NOT NULL,
                        `sourceType` TEXT NOT NULL,
                        `sourceRef` TEXT NOT NULL,
                        `fileSizeBytes` INTEGER NOT NULL,
                        `totalPages` INTEGER NOT NULL,
                        `lastReadPage` INTEGER NOT NULL,
                        `lastReaderMode` TEXT NOT NULL,
                        `indexStatus` TEXT NOT NULL,
                        `indexError` TEXT,
                        `importedAt` INTEGER NOT NULL,
                        `lastOpenedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `book_pages` (
                        `id` TEXT NOT NULL,
                        `bookId` TEXT NOT NULL,
                        `pageNumber` INTEGER NOT NULL,
                        `chapterTitle` TEXT NOT NULL,
                        `textContent` TEXT NOT NULL,
                        `wordCount` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_book_pages_bookId` ON `book_pages` (`bookId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_book_pages_bookId_pageNumber` ON `book_pages` (`bookId`, `pageNumber`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `book_toc_entries` (
                        `id` TEXT NOT NULL,
                        `bookId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `level` INTEGER NOT NULL,
                        `pageNumber` INTEGER NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_book_toc_entries_bookId` ON `book_toc_entries` (`bookId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `book_bookmarks` (
                        `id` TEXT NOT NULL,
                        `bookId` TEXT NOT NULL,
                        `pageNumber` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `snippet` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_book_bookmarks_bookId` ON `book_bookmarks` (`bookId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `book_highlights` (
                        `id` TEXT NOT NULL,
                        `bookId` TEXT NOT NULL,
                        `pageNumber` INTEGER NOT NULL,
                        `selectedText` TEXT NOT NULL,
                        `colorHex` TEXT NOT NULL,
                        `startOffset` INTEGER NOT NULL,
                        `endOffset` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_book_highlights_bookId` ON `book_highlights` (`bookId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `book_notes` (
                        `id` TEXT NOT NULL,
                        `bookId` TEXT NOT NULL,
                        `pageNumber` INTEGER NOT NULL,
                        `highlightId` TEXT,
                        `selectedText` TEXT NOT NULL,
                        `noteText` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`bookId`) REFERENCES `books`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_book_notes_bookId` ON `book_notes` (`bookId`)")

                BookFtsHelper.ensureFtsTable(db)
            }
        }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "memorizer_database"
                )
                    .addMigrations(MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20)
                    .addCallback(object : Callback() {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            super.onCreate(db)
                            BookFtsHelper.ensureFtsTable(db)
                        }

                        override fun onOpen(db: SupportSQLiteDatabase) {
                            super.onOpen(db)
                            db.execSQL("PRAGMA foreign_keys = ON")
                            BookFtsHelper.ensureFtsTable(db)
                        }
                    })
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
