package com.example.data.firebase

import android.content.Context
import com.example.data.model.VocabularyWordEntity
import org.json.JSONObject

object AdminVisibilityPrefsStore {
    private const val PREFS_NAME = "admin_visibility_prefs"
    private const val KEY_IS_SIGNED_IN = "is_signed_in"
    private const val KEY_HAS_GATE = "has_admin_catalog_gate"
    private const val KEY_ALLOWED_COURSES = "allowed_active_course_ids"
    private const val KEY_BLOCKED_COURSES = "blocked_course_ids"
    private const val KEY_ALLOWED_QB_BANKS = "allowed_qb_banks"
    private const val KEY_ALLOWED_BOOKS = "allowed_book_ids"
    private const val KEY_ALLOWED_ARTICLES = "allowed_article_ids"
    private const val KEY_ALLOWED_EXAM_COURSES = "allowed_exam_course_ids"
    private const val KEY_LINKS_JSON = "catalog_links_json"
    private const val KEY_DISMISSED_JSON = "catalog_dismissed_json"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun setSignedIn(context: Context, signedIn: Boolean) {
        prefs(context).edit().putBoolean(KEY_IS_SIGNED_IN, signedIn).apply()
    }

    fun isSignedIn(context: Context): Boolean =
        prefs(context).getBoolean(KEY_IS_SIGNED_IN, false)

    fun saveAllowedCourses(
        context: Context,
        hasGate: Boolean,
        allowedCourseIds: Set<String>,
        blockedCourseIds: Set<String> = emptySet()
    ) {
        prefs(context).edit()
            .putBoolean(KEY_HAS_GATE, hasGate)
            .putStringSet(KEY_ALLOWED_COURSES, HashSet(allowedCourseIds))
            .putStringSet(KEY_BLOCKED_COURSES, HashSet(blockedCourseIds))
            .apply()
    }

    fun saveAllowedQbBanks(context: Context, bankNames: Set<String>) {
        prefs(context).edit().putStringSet(KEY_ALLOWED_QB_BANKS, HashSet(bankNames)).apply()
    }

    fun saveAllowedBooks(context: Context, bookIds: Set<String>) {
        prefs(context).edit().putStringSet(KEY_ALLOWED_BOOKS, HashSet(bookIds)).apply()
    }

    fun saveAllowedArticles(context: Context, articleIds: Set<String>) {
        prefs(context).edit().putStringSet(KEY_ALLOWED_ARTICLES, HashSet(articleIds)).apply()
    }

    fun saveAllowedExamCourses(context: Context, courseIds: Set<String>) {
        prefs(context).edit().putStringSet(KEY_ALLOWED_EXAM_COURSES, HashSet(courseIds)).apply()
    }

    fun getAllowedCourses(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_ALLOWED_COURSES, emptySet())?.toSet() ?: emptySet()

    fun getBlockedCourses(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_BLOCKED_COURSES, emptySet())?.toSet() ?: emptySet()

    fun getAllowedQbBanks(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_ALLOWED_QB_BANKS, emptySet())?.toSet() ?: emptySet()

    fun getAllowedBooks(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_ALLOWED_BOOKS, emptySet())?.toSet() ?: emptySet()

    fun getAllowedArticles(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_ALLOWED_ARTICLES, emptySet())?.toSet() ?: emptySet()

    fun getAllowedExamCourses(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_ALLOWED_EXAM_COURSES, emptySet())?.toSet() ?: emptySet()

    fun filterAllowedWords(context: Context, words: List<VocabularyWordEntity>): List<VocabularyWordEntity> {
        val p = prefs(context)
        val allowed = p.getStringSet(KEY_ALLOWED_COURSES, emptySet()) ?: emptySet()
        val blocked = p.getStringSet(KEY_BLOCKED_COURSES, emptySet()) ?: emptySet()
        if (allowed.isEmpty()) return emptyList()
        return words.filter { it.courseId in allowed && it.courseId !in blocked }
    }

    fun clearSessionVisibility(context: Context) {
        prefs(context).edit()
            .putBoolean(KEY_IS_SIGNED_IN, false)
            .putBoolean(KEY_HAS_GATE, false)
            .remove(KEY_ALLOWED_COURSES)
            .remove(KEY_BLOCKED_COURSES)
            .remove(KEY_ALLOWED_QB_BANKS)
            .remove(KEY_ALLOWED_BOOKS)
            .remove(KEY_ALLOWED_ARTICLES)
            .remove(KEY_ALLOWED_EXAM_COURSES)
            .apply()
    }

    fun saveCatalogLink(
        context: Context,
        module: String,
        localKey: String,
        catalogId: String,
        driveFileId: String,
        title: String,
        syncedFingerprint: String? = null,
        syncedContentHash: String? = null,
        syncedAt: Long? = null,
        linkedBookIds: List<String>? = null,
        linkedBookTitles: List<String>? = null
    ) {
        if (localKey.isBlank()) return
        val p = prefs(context)
        val root = try {
            JSONObject(p.getString(KEY_LINKS_JSON, "{}") ?: "{}")
        } catch (_: Exception) {
            JSONObject()
        }
        val prefix = "$module:"
        // Remove stale entries pointing to the same catalogId under an old localKey (e.g. after rename)
        if (catalogId.isNotBlank()) {
            val staleKeys = mutableListOf<String>()
            val existingKeys = root.keys()
            while (existingKeys.hasNext()) {
                val k = existingKeys.next()
                if (k.startsWith(prefix) && k != "$prefix$localKey") {
                    val obj = root.optJSONObject(k)
                    if (obj?.optString("catalogId", "") == catalogId) {
                        staleKeys.add(k)
                    }
                }
            }
            staleKeys.forEach { root.remove(it) }
        }
        val existingObj = root.optJSONObject("$prefix$localKey")
        val resolvedBookIds = linkedBookIds ?: readJsonStringList(existingObj, "linkedBookIds")
        val resolvedBookTitles = linkedBookTitles ?: readJsonStringList(existingObj, "linkedBookTitles")
        val entry = JSONObject().apply {
            put("catalogId", catalogId)
            put("driveFileId", driveFileId)
            put("title", title)
            put("syncedFingerprint", syncedFingerprint ?: existingObj?.optString("syncedFingerprint", "").orEmpty())
            put("syncedContentHash", syncedContentHash ?: existingObj?.optString("syncedContentHash", "").orEmpty())
            put("syncedAt", syncedAt ?: existingObj?.optLong("syncedAt", System.currentTimeMillis()) ?: System.currentTimeMillis())
            put("linkedBookIds", org.json.JSONArray().apply { resolvedBookIds.forEach { put(it) } })
            put("linkedBookTitles", org.json.JSONArray().apply { resolvedBookTitles.forEach { put(it) } })
        }
        root.put("$prefix$localKey", entry)
        p.edit().putString(KEY_LINKS_JSON, root.toString()).apply()
    }

    private fun readJsonStringList(obj: JSONObject?, key: String): List<String> {
        val arr = obj?.optJSONArray(key) ?: return emptyList()
        val list = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val v = arr.optString(i, "").trim()
            if (v.isNotEmpty()) list.add(v)
        }
        return list
    }

    fun loadLinksForModule(context: Context, module: String): Map<String, CatalogLinkMetadata> {
        val raw = prefs(context).getString(KEY_LINKS_JSON, null) ?: return emptyMap()
        val prefix = "$module:"
        return try {
            val root = JSONObject(raw)
            val result = mutableMapOf<String, CatalogLinkMetadata>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                if (k.startsWith(prefix)) {
                    val obj = root.optJSONObject(k) ?: continue
                    val localKey = k.removePrefix(prefix)
                    result[localKey] = CatalogLinkMetadata(
                        catalogId = obj.optString("catalogId", ""),
                        driveFileId = obj.optString("driveFileId", ""),
                        title = obj.optString("title", ""),
                        syncedFingerprint = obj.optString("syncedFingerprint", ""),
                        syncedContentHash = obj.optString("syncedContentHash", ""),
                        syncedAt = obj.optLong("syncedAt", 0L),
                        linkedBookIds = readJsonStringList(obj, "linkedBookIds"),
                        linkedBookTitles = readJsonStringList(obj, "linkedBookTitles")
                    )
                }
            }
            result
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun getLinkByCatalogId(context: Context, module: String, catalogId: String): Pair<String, CatalogLinkMetadata>? {
        if (catalogId.isBlank()) return null
        val links = loadLinksForModule(context, module)
        return links.entries.firstOrNull { it.value.catalogId == catalogId }?.let { it.key to it.value }
    }

    fun removeCatalogLinkByLocalKey(context: Context, module: String, localKey: String) {
        if (localKey.isBlank()) return
        val p = prefs(context)
        val raw = p.getString(KEY_LINKS_JSON, null) ?: return
        try {
            val root = JSONObject(raw)
            root.remove("$module:$localKey")
            p.edit().putString(KEY_LINKS_JSON, root.toString()).apply()
        } catch (_: Exception) {
        }
    }

    fun markCatalogItemDismissed(context: Context, module: String, catalogId: String, fingerprint: String) {
        if (catalogId.isBlank()) return
        val p = prefs(context)
        val root = try {
            JSONObject(p.getString(KEY_DISMISSED_JSON, "{}") ?: "{}")
        } catch (_: Exception) {
            JSONObject()
        }
        root.put("$module:$catalogId", fingerprint)
        p.edit().putString(KEY_DISMISSED_JSON, root.toString()).apply()
    }

    fun clearCatalogItemDismissed(context: Context, module: String, catalogId: String) {
        if (catalogId.isBlank()) return
        val p = prefs(context)
        val raw = p.getString(KEY_DISMISSED_JSON, null) ?: return
        try {
            val root = JSONObject(raw)
            if (root.has("$module:$catalogId")) {
                root.remove("$module:$catalogId")
                p.edit().putString(KEY_DISMISSED_JSON, root.toString()).apply()
            }
        } catch (_: Exception) {
        }
    }

    fun isCatalogItemDismissedForFingerprint(
        context: Context,
        module: String,
        catalogId: String,
        currentFingerprint: String
    ): Boolean {
        if (catalogId.isBlank()) return false
        val raw = prefs(context).getString(KEY_DISMISSED_JSON, null) ?: return false
        return try {
            val root = JSONObject(raw)
            val key = "$module:$catalogId"
            if (!root.has(key)) false else root.optString(key, "") == currentFingerprint
        } catch (_: Exception) {
            false
        }
    }

    data class ExamSourceFileState(
        val fileKey: String,
        val signature: String,
        val contentSha256: String,
        val examIds: Set<String>,
        val schemaVersion: Int = 1
    )

    const val CURRENT_EXAM_SOURCE_SCHEMA_VERSION = 2
    private const val KEY_EXAM_SOURCE_FILES_JSON = "exam_source_files_state_json"

    fun loadExamSourceFileStates(context: Context, catalogId: String): Map<String, ExamSourceFileState> {
        if (catalogId.isBlank()) return emptyMap()
        val raw = prefs(context).getString(KEY_EXAM_SOURCE_FILES_JSON, null) ?: return emptyMap()
        return try {
            val root = JSONObject(raw)
            val courseObj = root.optJSONObject(catalogId) ?: return emptyMap()
            val out = linkedMapOf<String, ExamSourceFileState>()
            val keys = courseObj.keys()
            while (keys.hasNext()) {
                val fileKey = keys.next()
                val obj = courseObj.optJSONObject(fileKey) ?: continue
                val sig = obj.optString("signature", "")
                val sha = obj.optString("contentSha256", "")
                val ids = readJsonStringList(obj, "examIds").toSet()
                val schema = obj.optInt("schemaVersion", 1)
                out[fileKey] = ExamSourceFileState(
                    fileKey = fileKey,
                    signature = sig,
                    contentSha256 = sha,
                    examIds = ids,
                    schemaVersion = schema
                )
            }
            out
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun saveExamSourceFileStates(
        context: Context,
        catalogId: String,
        states: Map<String, ExamSourceFileState>
    ) {
        if (catalogId.isBlank()) return
        val p = prefs(context)
        val root = try {
            JSONObject(p.getString(KEY_EXAM_SOURCE_FILES_JSON, "{}") ?: "{}")
        } catch (_: Exception) {
            JSONObject()
        }
        val courseObj = JSONObject()
        states.forEach { (fileKey, st) ->
            courseObj.put(fileKey, JSONObject().apply {
                put("signature", st.signature)
                put("contentSha256", st.contentSha256)
                put("schemaVersion", st.schemaVersion)
                put("examIds", org.json.JSONArray().apply { st.examIds.forEach { put(it) } })
            })
        }
        root.put(catalogId, courseObj)
        p.edit().putString(KEY_EXAM_SOURCE_FILES_JSON, root.toString()).apply()
    }
}
