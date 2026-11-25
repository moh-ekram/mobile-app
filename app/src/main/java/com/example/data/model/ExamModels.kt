package com.example.data.model

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Entity(tableName = "exam_courses")
data class ExamCourseEntity(
    @PrimaryKey val id: String,
    val title: String,
    val subtitle: String = "",
    val description: String = "",
    val isEnrolled: Boolean = false,
    val sourceUrl: String = "",
    val sourceFileName: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "exams")
data class ExamEntity(
    @PrimaryKey val id: String,
    val title: String,
    val subject: String = "General",
    val description: String = "",
    val examDate: String = "",
    val durationMinutes: Int = 30,
    val totalMarks: Double = 0.0,
    val passMarks: Double = 0.0,
    val marksPerQuestion: Double = 1.0,
    val negativeMarkPerWrong: Double = 0.0,
    val status: String = "Running", // Running, Archive, Upcoming
    val sourceFileName: String = "",
    val questionCount: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val courseId: String = "exam_course_general",
    val courseTitle: String = "General Exams",
    val serialNumber: Int = 1,
    val syllabus: String = "",
    val startTime: String = "",
    val endTime: String = ""
)

@Entity(
    tableName = "exam_questions",
    foreignKeys = [
        ForeignKey(
            entity = ExamEntity::class,
            parentColumns = ["id"],
            childColumns = ["examId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["examId"])]
)
data class ExamQuestionEntity(
    @PrimaryKey val id: String,
    val examId: String,
    val orderIndex: Int = 0,
    val question: String,
    val opt1: String,
    val opt2: String,
    val opt3: String = "",
    val opt4: String = "",
    val opt5: String = "",
    val answer: String,
    val explanation: String? = null,
    val stem: String? = null,
    val subject: String = "",
    val marks: Double = 1.0
)

@Entity(
    tableName = "exam_attempts",
    foreignKeys = [
        ForeignKey(
            entity = ExamEntity::class,
            parentColumns = ["id"],
            childColumns = ["examId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["examId"])]
)
data class ExamAttemptEntity(
    @PrimaryKey val id: String,
    val examId: String,
    val examTitle: String,
    val attemptedAt: Long = System.currentTimeMillis(),
    val totalQuestions: Int = 0,
    val answeredCount: Int = 0,
    val correctCount: Int = 0,
    val wrongCount: Int = 0,
    val skippedCount: Int = 0,
    val obtainedMarks: Double = 0.0,
    val totalMarks: Double = 0.0,
    val passed: Boolean = false,
    val durationSecondsUsed: Int = 0,
    val examCourseId: String = "",
    val answersJson: String = "{}",
    val isRunningAttempt: Boolean = true,
    val participantUid: String = "",
    val participantName: String = ""
)

data class ExamLeaderboardEntry(
    val userId: String,
    val examId: String,
    val examCourseId: String = "",
    val participantName: String,
    val obtainedMarks: Double,
    val totalMarks: Double,
    val correctCount: Int,
    val wrongCount: Int,
    val skippedCount: Int,
    val durationSecondsUsed: Int,
    val passed: Boolean,
    val attemptedAt: Long,
    val isCurrentUser: Boolean = false
)

data class ExamCourseLeaderboardEntry(
    val rank: Int,
    val userId: String,
    val participantName: String,
    val totalObtainedMarks: Double,
    val totalPossibleMarks: Double,
    val examsParticipated: Int,
    val avgAccuracyPercent: Int,
    val totalDurationSeconds: Int,
    val isCurrentUser: Boolean = false
)

object ExamCodec {
    fun encodeAnswersJson(answers: Map<String, String>): String {
        val obj = JSONObject()
        answers.forEach { (qId, chosen) ->
            if (qId.isNotBlank() && chosen.isNotBlank()) {
                obj.put(qId, chosen)
            }
        }
        return obj.toString()
    }

    fun decodeAnswersJson(json: String?): Map<String, String> {
        if (json.isNullOrBlank()) return emptyMap()
        return try {
            val obj = JSONObject(json)
            val map = linkedMapOf<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optString(k, "")
                if (v.isNotBlank()) map[k] = v
            }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    /**
     * Resolves an exam into one of three normalized lifecycle categories:
     * "Running", "Archive", or "Upcoming".
     */
    fun resolveEffectiveCategory(exam: ExamEntity, nowMs: Long = System.currentTimeMillis()): String {
        val raw = exam.status.trim().lowercase(Locale.US)
        when (raw) {
            "archive", "archived", "past", "ended", "closed", "finished" -> return "Archive"
            "running", "live", "ongoing" -> return "Running"
            "upcoming", "scheduled", "draft" -> {
                val startMs = parseFlexibleDateTime(exam.startTime.ifBlank { exam.examDate })
                val endMs = parseFlexibleDateTime(exam.endTime)
                if (endMs != null && nowMs > endMs) return "Archive"
                if (startMs != null && nowMs >= startMs && exam.questionCount > 0) return "Running"
                return "Upcoming"
            }
        }

        // Legacy/unspecified ("Active", blank, etc.): use schedule window if present, else Running when questions exist
        val endMs = parseFlexibleDateTime(exam.endTime)
        if (endMs != null && nowMs > endMs) return "Archive"

        val startMs = parseFlexibleDateTime(exam.startTime)
        if (startMs != null && nowMs < startMs) return "Upcoming"

        val dateOnlyMs = if (exam.startTime.isBlank() && exam.endTime.isBlank()) parseEndOfDay(exam.examDate) else null
        if (dateOnlyMs != null && nowMs > dateOnlyMs) return "Archive"

        return if (exam.questionCount > 0) "Running" else "Upcoming"
    }

    private fun parseFlexibleDateTime(raw: String): Long? {
        val clean = raw.trim()
        if (clean.isBlank()) return null
        val formats = listOf(
            "yyyy-MM-dd HH:mm",
            "yyyy-MM-dd'T'HH:mm",
            "dd-MM-yyyy HH:mm",
            "dd/MM/yyyy HH:mm",
            "yyyy-MM-dd h:mm a",
            "dd MMM yyyy HH:mm",
            "dd MMM yyyy h:mm a"
        )
        for (pattern in formats) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }
                val parsed: Date? = sdf.parse(clean)
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun parseEndOfDay(rawDate: String): Long? {
        val clean = rawDate.trim()
        if (clean.isBlank()) return null
        val formats = listOf("yyyy-MM-dd", "dd-MM-yyyy", "dd/MM/yyyy", "dd MMM yyyy")
        for (pattern in formats) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }
                val parsed: Date? = sdf.parse(clean)
                if (parsed != null) {
                    // Consider a date-only exam active until the end of that calendar day (23:59:59)
                    return parsed.time + 24L * 60L * 60L * 1000L - 1000L
                }
            } catch (_: Exception) {
            }
        }
        return null
    }
}
