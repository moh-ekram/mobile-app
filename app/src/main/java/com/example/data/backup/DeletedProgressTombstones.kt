package com.example.data.backup

import android.content.Context
import org.json.JSONObject
import java.util.Locale

/**
 * Tracks explicit user deletions where "Delete All" / "Delete Progress" was chosen
 * (`keepProgress == false`), so monotonic Drive/local backup merges preserve user intent
 * instead of resurrecting intentionally deleted courses, question banks, or exam batches.
 *
 * When the user keeps progress (`keepProgress == true`) or re-imports/studies an item,
 * its tombstone is cleared so future progress backs up normally.
 */
object DeletedProgressTombstones {
    private const val PREFS_NAME = "memorizer_deleted_tombstones"
    private const val KEY_JSON = "tombstones_json"

    private fun normalizeKey(raw: String): String =
        raw.trim().lowercase(Locale.US)

    private fun readPrefsJson(context: Context): JSONObject {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_JSON, null)
            ?: return emptyRoot()
        return try {
            val obj = JSONObject(raw)
            ensureSections(obj)
            obj
        } catch (_: Exception) {
            emptyRoot()
        }
    }

    private fun savePrefsJson(context: Context, root: JSONObject) {
        ensureSections(root)
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_JSON, root.toString())
            .apply()
    }

    fun emptyRoot(): JSONObject = JSONObject().apply {
        put("courses", JSONObject())
        put("courseTitles", JSONObject())
        put("banks", JSONObject())
        put("examCourses", JSONObject())
    }

    private fun ensureSections(root: JSONObject): JSONObject {
        if (!root.has("courses") || root.optJSONObject("courses") == null) root.put("courses", JSONObject())
        if (!root.has("courseTitles") || root.optJSONObject("courseTitles") == null) root.put("courseTitles", JSONObject())
        if (!root.has("banks") || root.optJSONObject("banks") == null) root.put("banks", JSONObject())
        if (!root.has("examCourses") || root.optJSONObject("examCourses") == null) root.put("examCourses", JSONObject())
        return root
    }

    fun loadJson(context: Context): JSONObject = readPrefsJson(context)

    fun saveJson(context: Context, root: JSONObject) = savePrefsJson(context, root)

    fun markCourseDeleted(
        context: Context,
        courseId: String,
        courseTitle: String? = null,
        deletedAt: Long = System.currentTimeMillis()
    ) {
        val root = readPrefsJson(context)
        val cleanId = courseId.trim()
        if (cleanId.isNotEmpty()) {
            root.optJSONObject("courses")?.put(cleanId, deletedAt)
        }
        val cleanTitle = courseTitle?.trim().orEmpty()
        if (cleanTitle.isNotEmpty() && !BackupIntegrityHelper.isPlaceholderCourseTitle(cleanTitle)) {
            root.optJSONObject("courseTitles")?.put(normalizeKey(cleanTitle), deletedAt)
        }
        savePrefsJson(context, root)
    }

    fun clearCourseDeleted(
        context: Context,
        courseId: String,
        courseTitle: String? = null
    ) {
        val root = readPrefsJson(context)
        var changed = false
        val cleanId = courseId.trim()
        if (cleanId.isNotEmpty() && root.optJSONObject("courses")?.has(cleanId) == true) {
            root.optJSONObject("courses")?.remove(cleanId)
            changed = true
        }
        val normTitle = courseTitle?.let { normalizeKey(it) }.orEmpty()
        if (normTitle.isNotEmpty() && root.optJSONObject("courseTitles")?.has(normTitle) == true) {
            root.optJSONObject("courseTitles")?.remove(normTitle)
            changed = true
        }
        if (changed) savePrefsJson(context, root)
    }

    fun markBankDeleted(
        context: Context,
        bankName: String,
        deletedAt: Long = System.currentTimeMillis()
    ) {
        val norm = normalizeKey(bankName)
        if (norm.isEmpty()) return
        val root = readPrefsJson(context)
        root.optJSONObject("banks")?.put(norm, deletedAt)
        savePrefsJson(context, root)
    }

    fun clearBankDeleted(context: Context, bankName: String) {
        val norm = normalizeKey(bankName)
        if (norm.isEmpty()) return
        val root = readPrefsJson(context)
        if (root.optJSONObject("banks")?.has(norm) == true) {
            root.optJSONObject("banks")?.remove(norm)
            savePrefsJson(context, root)
        }
    }

    fun markExamCourseDeleted(
        context: Context,
        examCourseId: String,
        deletedAt: Long = System.currentTimeMillis()
    ) {
        val cleanId = examCourseId.trim()
        if (cleanId.isEmpty()) return
        val root = readPrefsJson(context)
        root.optJSONObject("examCourses")?.put(cleanId, deletedAt)
        savePrefsJson(context, root)
    }

    fun clearExamCourseDeleted(context: Context, examCourseId: String) {
        val cleanId = examCourseId.trim()
        if (cleanId.isEmpty()) return
        val root = readPrefsJson(context)
        if (root.optJSONObject("examCourses")?.has(cleanId) == true) {
            root.optJSONObject("examCourses")?.remove(cleanId)
            savePrefsJson(context, root)
        }
    }

    fun clearAll(context: Context) {
        savePrefsJson(context, emptyRoot())
    }

    fun mergeJson(local: JSONObject?, remote: JSONObject?): JSONObject {
        val merged = emptyRoot()
        for (section in listOf("courses", "courseTitles", "banks", "examCourses")) {
            val target = merged.getJSONObject(section)
            for (src in listOf(remote, local)) {
                val obj = src?.optJSONObject(section) ?: continue
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val ts = obj.optLong(k, 0L)
                    if (ts > 0L && ts > target.optLong(k, 0L)) {
                        target.put(k, ts)
                    }
                }
            }
        }
        return merged
    }

    fun isCourseTombstoned(
        tombstones: JSONObject?,
        courseId: String,
        courseTitle: String,
        remoteTimestamp: Long
    ): Boolean {
        if (tombstones == null) return false
        val byId = tombstones.optJSONObject("courses")?.optLong(courseId.trim(), 0L) ?: 0L
        if (byId > 0L && byId >= remoteTimestamp) return true
        val normTitle = normalizeKey(courseTitle)
        if (normTitle.isNotEmpty() && !BackupIntegrityHelper.isPlaceholderCourseTitle(courseTitle)) {
            val byTitle = tombstones.optJSONObject("courseTitles")?.optLong(normTitle, 0L) ?: 0L
            if (byTitle > 0L && byTitle >= remoteTimestamp) return true
        }
        return false
    }

    fun isBankTombstoned(
        tombstones: JSONObject?,
        bankName: String,
        itemTimestamp: Long,
        fallbackBackupTimestamp: Long
    ): Boolean {
        if (tombstones == null) return false
        val norm = normalizeKey(bankName)
        if (norm.isEmpty()) return false
        val deletedAt = tombstones.optJSONObject("banks")?.optLong(norm, 0L) ?: 0L
        if (deletedAt <= 0L) return false
        val effectiveTs = maxOf(itemTimestamp, fallbackBackupTimestamp)
        return deletedAt >= effectiveTs
    }

    fun isExamCourseTombstoned(
        tombstones: JSONObject?,
        examCourseId: String,
        remoteTimestamp: Long
    ): Boolean {
        if (tombstones == null) return false
        val cleanId = examCourseId.trim()
        if (cleanId.isEmpty()) return false
        val deletedAt = tombstones.optJSONObject("examCourses")?.optLong(cleanId, 0L) ?: 0L
        return deletedAt > 0L && deletedAt >= remoteTimestamp
    }
}
