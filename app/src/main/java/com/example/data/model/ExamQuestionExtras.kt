package com.example.data.model

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.IndigoPrimary
import com.example.ui.theme.RoseError
import org.json.JSONArray
import org.json.JSONObject

enum class ExamQuestionReviewFilter(
    val key: String,
    val label: String,
    val icon: ImageVector,
    val lightColor: Color,
    val darkColor: Color
) {
    ALL(
        key = "all",
        label = "All",
        icon = Icons.Outlined.DoneAll,
        lightColor = IndigoPrimary,
        darkColor = Color(0xFF818CF8)
    ),
    CORRECT(
        key = "correct",
        label = "Right",
        icon = Icons.Outlined.CheckCircle,
        lightColor = EmeraldSuccess,
        darkColor = Color(0xFF34D399)
    ),
    WRONG(
        key = "wrong",
        label = "Wrong",
        icon = Icons.Outlined.Cancel,
        lightColor = RoseError,
        darkColor = Color(0xFFFB7185)
    ),
    SKIPPED(
        key = "skipped",
        label = "Skipped",
        icon = Icons.Outlined.RemoveCircleOutline,
        lightColor = Color(0xFFD97706),
        darkColor = Color(0xFFFBBF24)
    ),
    FLAGGED(
        key = "flagged",
        label = "Flagged",
        icon = Icons.Outlined.Flag,
        lightColor = Color(0xFF7C3AED),
        darkColor = Color(0xFFA78BFA)
    );

    fun colorFor(isDark: Boolean): Color = if (isDark) darkColor else lightColor
}

val DEFAULT_EXAM_FLAG_TAGS = listOf(
    "Important",
    "Revision",
    "Confusing",
    "Weak Topic",
    "Formula",
    "Doubt",
    "Exam Likely"
)

data class ExamQuestionFlag(
    val questionId: String,
    val examId: String,
    val courseId: String = "",
    val tags: List<String> = emptyList(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    val isFlagged: Boolean get() = tags.isNotEmpty()
}

data class ExamQuestionParticipantStats(
    val rightCount: Int = 0,
    val wrongCount: Int = 0,
    val skippedCount: Int = 0,
    val isGlobal: Boolean = false
) {
    val totalCount: Int get() = (rightCount + wrongCount + skippedCount).coerceAtLeast(0)

    val rightPercent: Int
        get() = if (totalCount > 0) ((rightCount * 100.0) / totalCount).toInt() else 0

    val wrongPercent: Int
        get() = if (totalCount > 0) ((wrongCount * 100.0) / totalCount).toInt() else 0

    val skippedPercent: Int
        get() = if (totalCount > 0) (100 - rightPercent - wrongPercent).coerceAtLeast(0) else 0
}

data class ExamAggregatedReviewRow(
    val index: Int,
    val exam: ExamEntity,
    val question: ExamQuestionEntity,
    val chosenOption: String?,
    val isCorrect: Boolean,
    val isSkipped: Boolean,
    val attemptedAt: Long = 0L,
    val attemptId: String = ""
)

object ExamQuestionFlagsStore {
    private const val PREFS_NAME = "exam_question_flags_prefs"
    private const val KEY_FLAGS_JSON = "flags_map_json"

    fun load(context: Context): Map<String, ExamQuestionFlag> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_FLAGS_JSON, null) ?: return emptyMap()
        return decodeJson(raw)
    }

    fun save(context: Context, flags: Map<String, ExamQuestionFlag>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_FLAGS_JSON, encodeJson(flags)).apply()
    }

    fun encodeJson(flags: Map<String, ExamQuestionFlag>): String {
        val root = JSONObject()
        flags.forEach { (qId, flag) ->
            if (qId.isBlank() || flag.tags.isEmpty()) return@forEach
            val obj = JSONObject().apply {
                put("questionId", flag.questionId)
                put("examId", flag.examId)
                put("courseId", flag.courseId)
                put("updatedAt", flag.updatedAt)
                val arr = JSONArray()
                flag.tags.distinct().forEach { tag ->
                    val clean = tag.trim()
                    if (clean.isNotEmpty()) arr.put(clean)
                }
                put("tags", arr)
            }
            root.put(qId, obj)
        }
        return root.toString()
    }

    fun decodeJson(raw: String?): Map<String, ExamQuestionFlag> {
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            val root = JSONObject(raw)
            val result = linkedMapOf<String, ExamQuestionFlag>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val obj = root.optJSONObject(key) ?: continue
                val tagsArr = obj.optJSONArray("tags")
                val tags = mutableListOf<String>()
                if (tagsArr != null) {
                    for (i in 0 until tagsArr.length()) {
                        val t = tagsArr.optString(i, "").trim()
                        if (t.isNotEmpty()) tags.add(t)
                    }
                }
                if (tags.isNotEmpty()) {
                    result[key] = ExamQuestionFlag(
                        questionId = obj.optString("questionId", key).ifBlank { key },
                        examId = obj.optString("examId", ""),
                        courseId = obj.optString("courseId", ""),
                        tags = tags.distinct(),
                        updatedAt = obj.optLong("updatedAt", 0L)
                    )
                }
            }
            result
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun mergeFlags(
        local: Map<String, ExamQuestionFlag>,
        remote: Map<String, ExamQuestionFlag>
    ): Map<String, ExamQuestionFlag> {
        val merged = LinkedHashMap(local)
        remote.forEach { (qId, rFlag) ->
            val lFlag = merged[qId]
            if (lFlag == null || rFlag.updatedAt >= lFlag.updatedAt) {
                if (rFlag.tags.isNotEmpty()) {
                    merged[qId] = rFlag
                }
            }
        }
        return merged
    }
}
