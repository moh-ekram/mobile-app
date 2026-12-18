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
    val themeAccentHex: String = "",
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
    val endTime: String = "",
    val courseIds: String = "",
    val instruction: String = ""
) {
    fun effectiveCourseIds(): Set<String> {
        val out = linkedSetOf<String>()
        if (courseId.isNotBlank()) out.add(courseId.trim())
        if (courseIds.isNotBlank()) {
            courseIds.split(",").forEach { raw ->
                val trimmed = raw.trim()
                if (trimmed.isNotBlank()) out.add(trimmed)
            }
        }
        return out
    }
}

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
    val isCurrentUser: Boolean = false,
    val rank: Int = 0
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
     *
     * Rules when a Running Date (`exam.examDate`) is specified:
     * - Explicit "Archive" overrides immediately to "Archive".
     * - Before `examDate` (nowMs < dayStart) -> "Upcoming" (shown in Routine only).
     * - On `examDate` (dayStart..dayEnd) -> "Running" (when questions > 0, else "Upcoming").
     * - After `examDate` (next day onwards, nowMs > dayEnd) -> "Archive".
     */
    fun resolveEffectiveCategory(exam: ExamEntity, nowMs: Long = System.currentTimeMillis()): String {
        val raw = exam.status.trim().lowercase(Locale.US)
        if (raw in setOf("archive", "archived", "past", "ended", "closed", "finished")) {
            return "Archive"
        }

        val dayBounds = parseExamDayBounds(exam.examDate)
        if (dayBounds != null) {
            val (dayStart, dayEnd) = dayBounds
            return when {
                nowMs < dayStart -> "Upcoming"
                nowMs > dayEnd -> "Archive"
                else -> if (exam.questionCount > 0) "Running" else "Upcoming"
            }
        }

        // Fallback when no examDate is set: use full date-time bounds if provided, else stored status
        val endMs = parseFlexibleDateTime(exam.endTime)
        if (endMs != null && nowMs > endMs) return "Archive"

        val startMs = parseFlexibleDateTime(exam.startTime)
        if (startMs != null && nowMs < startMs) return "Upcoming"

        return when (raw) {
            "upcoming", "scheduled", "draft" -> "Upcoming"
            "running", "live", "ongoing", "active", "" -> if (exam.questionCount > 0) "Running" else "Upcoming"
            else -> if (exam.questionCount > 0) "Running" else "Upcoming"
        }
    }

    /**
     * Returns local calendar day bounds [00:00:00.000, 23:59:59.999] for a date string.
     */
    fun parseExamDayBounds(rawDate: String): Pair<Long, Long>? {
        val clean = rawDate.trim()
        if (clean.isBlank()) return null

        // Handle date-time strings by extracting the date part first if needed
        val dateFormats = listOf(
            "yyyy-MM-dd",
            "yyyy-M-d",
            "dd-MM-yyyy",
            "dd/MM/yyyy",
            "yyyy/MM/dd",
            "yyyy/M/d",
            "d/M/yyyy",
            "d-M-yyyy",
            "M/d/yyyy",
            "M-d-yyyy",
            "dd MMM yyyy",
            "d MMM yyyy",
            "MMM dd, yyyy",
            "yyyy-MM-dd HH:mm",
            "yyyy-MM-dd'T'HH:mm",
            "dd-MM-yyyy HH:mm",
            "dd/MM/yyyy HH:mm"
        )
        for (pattern in dateFormats) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }
                val parsed: Date? = sdf.parse(clean)
                if (parsed != null) {
                    return dayBoundsForDate(parsed)
                }
            } catch (_: Exception) {
            }
        }

        // Excel serial date fallback (e.g. 46353)
        val serial = clean.toDoubleOrNull()
        if (serial != null && serial in 30000.0..80000.0) {
            val epochOffsetDays = serial.toLong() - 25569L
            val utcCal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
                timeInMillis = epochOffsetDays * 24L * 60L * 60L * 1000L
            }
            val localCal = java.util.Calendar.getInstance().apply {
                set(
                    utcCal.get(java.util.Calendar.YEAR),
                    utcCal.get(java.util.Calendar.MONTH),
                    utcCal.get(java.util.Calendar.DAY_OF_MONTH),
                    0, 0, 0
                )
                set(java.util.Calendar.MILLISECOND, 0)
            }
            return dayBoundsForDate(localCal.time)
        }
        return null
    }

    /**
     * Returns calendar days until `examDate` from today's local midnight (0 = today, 1 = tomorrow, <0 = past).
     */
    fun daysUntilExamDate(rawDate: String, nowMs: Long = System.currentTimeMillis()): Int? {
        val (targetStart, _) = parseExamDayBounds(rawDate) ?: return null
        val (todayStart, _) = dayBoundsForDate(Date(nowMs))
        val diffMs = targetStart - todayStart
        return kotlin.math.round(diffMs.toDouble() / (24.0 * 60.0 * 60.0 * 1000.0)).toInt()
    }

    private fun dayBoundsForDate(date: Date): Pair<Long, Long> {
        val cal = java.util.Calendar.getInstance().apply {
            time = date
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val start = cal.timeInMillis
        cal.set(java.util.Calendar.HOUR_OF_DAY, 23)
        cal.set(java.util.Calendar.MINUTE, 59)
        cal.set(java.util.Calendar.SECOND, 59)
        cal.set(java.util.Calendar.MILLISECOND, 999)
        val end = cal.timeInMillis
        return start to end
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
}
