package com.example.data.cache

import android.content.Context
import com.example.data.firebase.PackageEntitlements
import com.example.data.firebase.RemotePackageAdItem
import com.example.data.model.CourseEntity
import com.example.data.model.VocabularyWordEntity
import com.example.ui.theme.normalizeWordStatus
import org.json.JSONArray
import org.json.JSONObject

data class HomeCourseSummary(
    val id: String,
    val title: String,
    val totalWords: Int,
    val knowCount: Int
) {
    val percentage: Int
        get() = if (totalWords > 0) ((knowCount.toFloat() / totalWords) * 100).toInt() else 0
}

data class HomeGroupStat(
    val group: String,
    val displayName: String,
    val shortLabel: String,
    val totalWords: Int,
    val knowCount: Int,
    val almostLearnedCount: Int = 0,
    val confusionCount: Int = 0,
    val dontKnowCount: Int = 0,
    val unratedCount: Int = 0
) {
    val percentage: Int
        get() = if (totalWords > 0) (knowCount * 100 / totalWords) else 0

    val progress: Float
        get() = if (totalWords > 0) (knowCount.toFloat() / totalWords).coerceIn(0f, 1f) else 0f

    fun dominantTag(): String {
        val ranked = listOf(
            "know" to knowCount,
            "almost_learned" to almostLearnedCount,
            "confusion" to confusionCount,
            "dont_know" to dontKnowCount,
            "unrated" to unratedCount
        )
        return ranked.maxByOrNull { it.second }?.takeIf { it.second > 0 }?.first ?: "unrated"
    }
}

data class HomeStatsSnapshot(
    val activeCourseId: String = "",
    val activeCourseTitle: String = "",
    val hasSelectedCourse: Boolean = false,
    val totalWords: Int = 0,
    val knowCount: Int = 0,
    val almostLearnedCount: Int = 0,
    val confusionCount: Int = 0,
    val dontKnowCount: Int = 0,
    val unratedCount: Int = 0,
    val flaggedCount: Int = 0,
    val groups: List<HomeGroupStat> = emptyList(),
    val courseSummaries: List<HomeCourseSummary> = emptyList(),
    val updatedAt: Long = 0L
) {
    val hasCachedContent: Boolean
        get() = hasSelectedCourse || totalWords > 0 || courseSummaries.isNotEmpty()

    val knowPercent: Int
        get() = if (totalWords > 0) ((knowCount.toFloat() / totalWords) * 100).toInt() else 0

    val almostLearnedPercent: Int
        get() = if (totalWords > 0) ((almostLearnedCount.toFloat() / totalWords) * 100).toInt() else 0

    val confusionPercent: Int
        get() = if (totalWords > 0) ((confusionCount.toFloat() / totalWords) * 100).toInt() else 0

    val dontKnowPercent: Int
        get() = if (totalWords > 0) ((dontKnowCount.toFloat() / totalWords) * 100).toInt() else 0

    val unratedPercent: Int
        get() = if (totalWords > 0) ((unratedCount.toFloat() / totalWords) * 100).toInt() else 0

    val knowProgress: Float
        get() = if (totalWords > 0) (knowCount.toFloat() / totalWords).coerceIn(0f, 1f) else 0f

    val almostLearnedProgress: Float
        get() = if (totalWords > 0) (almostLearnedCount.toFloat() / totalWords).coerceIn(0f, 1f) else 0f

    val confusionProgress: Float
        get() = if (totalWords > 0) (confusionCount.toFloat() / totalWords).coerceIn(0f, 1f) else 0f

    val dontKnowProgress: Float
        get() = if (totalWords > 0) (dontKnowCount.toFloat() / totalWords).coerceIn(0f, 1f) else 0f

    val unratedProgress: Float
        get() = if (totalWords > 0) (unratedCount.toFloat() / totalWords).coerceIn(0f, 1f) else 0f
}

object HomeStatsCalculator {

    fun computeSnapshot(
        courses: List<CourseEntity>,
        words: List<VocabularyWordEntity>,
        activeCourseId: String,
        timestampMs: Long = System.currentTimeMillis()
    ): HomeStatsSnapshot {
        val selectedCourse = courses.find { it.id == activeCourseId } ?: courses.firstOrNull()
        val resolvedActiveId = selectedCourse?.id ?: activeCourseId

        val courseTotalCounts = HashMap<String, Int>(courses.size.coerceAtLeast(4))
        val courseKnowCounts = HashMap<String, Int>(courses.size.coerceAtLeast(4))

        var totalWords = 0
        var knowCount = 0
        var almostLearnedCount = 0
        var confusionCount = 0
        var dontKnowCount = 0
        var unratedCount = 0
        var flaggedCount = 0

        // [0] = total, [1] = know, [2] = almost_learned, [3] = confusion, [4] = dont_know, [5] = unrated
        val groupBuckets = HashMap<String, IntArray>()

        for (w in words) {
            val cId = w.courseId
            courseTotalCounts[cId] = (courseTotalCounts[cId] ?: 0) + 1
            val isExactKnow = w.status == "know"
            if (isExactKnow) {
                courseKnowCounts[cId] = (courseKnowCounts[cId] ?: 0) + 1
            }

            if (selectedCourse == null || cId == selectedCourse.id) {
                totalWords++
                if (w.isReported) flaggedCount++

                val normalizedStatus = normalizeWordStatus(w.status)
                when (w.status) {
                    "know" -> knowCount++
                    "confusion" -> confusionCount++
                    "dont_know" -> dontKnowCount++
                }
                when (normalizedStatus) {
                    "almost_learned" -> almostLearnedCount++
                    "unrated" -> unratedCount++
                }

                val grp = w.group.trim()
                if (grp.isNotEmpty()) {
                    val counts = groupBuckets.getOrPut(grp) { IntArray(6) }
                    counts[0] = counts[0] + 1
                    when {
                        isExactKnow -> counts[1] = counts[1] + 1
                        normalizedStatus == "almost_learned" -> counts[2] = counts[2] + 1
                        w.status == "confusion" -> counts[3] = counts[3] + 1
                        w.status == "dont_know" -> counts[4] = counts[4] + 1
                        else -> counts[5] = counts[5] + 1
                    }
                }
            }
        }

        val sortedGroupStats = groupBuckets.keys
            .sortedWith(compareBy({ it.toIntOrNull() ?: Int.MAX_VALUE }, { it }))
            .map { grp ->
                val counts = groupBuckets[grp] ?: IntArray(6)
                val isNumeric = grp.all { it.isDigit() }
                HomeGroupStat(
                    group = grp,
                    displayName = if (isNumeric) "Grp $grp" else grp,
                    shortLabel = if (isNumeric) grp else grp.take(8),
                    totalWords = counts[0],
                    knowCount = counts[1],
                    almostLearnedCount = counts[2],
                    confusionCount = counts[3],
                    dontKnowCount = counts[4],
                    unratedCount = counts[5]
                )
            }

        val courseSummaries = courses.distinctBy { it.id }.map { course ->
            HomeCourseSummary(
                id = course.id,
                title = course.title,
                totalWords = courseTotalCounts[course.id] ?: 0,
                knowCount = courseKnowCounts[course.id] ?: 0
            )
        }

        return HomeStatsSnapshot(
            activeCourseId = resolvedActiveId,
            activeCourseTitle = selectedCourse?.title ?: "",
            hasSelectedCourse = selectedCourse != null,
            totalWords = totalWords,
            knowCount = knowCount,
            almostLearnedCount = almostLearnedCount,
            confusionCount = confusionCount,
            dontKnowCount = dontKnowCount,
            unratedCount = unratedCount,
            flaggedCount = flaggedCount,
            groups = sortedGroupStats,
            courseSummaries = courseSummaries,
            updatedAt = timestampMs
        )
    }

    fun toJson(snapshot: HomeStatsSnapshot): String {
        val root = JSONObject().apply {
            put("activeCourseId", snapshot.activeCourseId)
            put("activeCourseTitle", snapshot.activeCourseTitle)
            put("hasSelectedCourse", snapshot.hasSelectedCourse)
            put("totalWords", snapshot.totalWords)
            put("knowCount", snapshot.knowCount)
            put("almostLearnedCount", snapshot.almostLearnedCount)
            put("confusionCount", snapshot.confusionCount)
            put("dontKnowCount", snapshot.dontKnowCount)
            put("unratedCount", snapshot.unratedCount)
            put("flaggedCount", snapshot.flaggedCount)
            put("updatedAt", snapshot.updatedAt)

            put("groups", JSONArray().apply {
                snapshot.groups.forEach { grp ->
                    put(JSONObject().apply {
                        put("group", grp.group)
                        put("displayName", grp.displayName)
                        put("shortLabel", grp.shortLabel)
                        put("totalWords", grp.totalWords)
                        put("knowCount", grp.knowCount)
                        put("almostLearnedCount", grp.almostLearnedCount)
                        put("confusionCount", grp.confusionCount)
                        put("dontKnowCount", grp.dontKnowCount)
                        put("unratedCount", grp.unratedCount)
                    })
                }
            })

            put("courseSummaries", JSONArray().apply {
                snapshot.courseSummaries.forEach { cs ->
                    put(JSONObject().apply {
                        put("id", cs.id)
                        put("title", cs.title)
                        put("totalWords", cs.totalWords)
                        put("knowCount", cs.knowCount)
                    })
                }
            })
        }
        return root.toString()
    }

    fun fromJson(raw: String?): HomeStatsSnapshot? {
        if (raw.isNullOrBlank()) return null
        return try {
            val root = JSONObject(raw)
            val groupsArr = root.optJSONArray("groups") ?: JSONArray()
            val groups = ArrayList<HomeGroupStat>(groupsArr.length())
            for (i in 0 until groupsArr.length()) {
                val obj = groupsArr.optJSONObject(i) ?: continue
                val g = obj.optString("group", "")
                if (g.isNotBlank()) {
                    val total = obj.optInt("totalWords", 0)
                    val know = obj.optInt("knowCount", 0)
                    val almost = obj.optInt("almostLearnedCount", 0)
                    val confusion = obj.optInt("confusionCount", 0)
                    val dontKnow = obj.optInt("dontKnowCount", 0)
                    val unrated = if (obj.has("unratedCount")) {
                        obj.optInt("unratedCount", 0)
                    } else {
                        (total - know - almost - confusion - dontKnow).coerceAtLeast(0)
                    }
                    groups.add(
                        HomeGroupStat(
                            group = g,
                            displayName = obj.optString("displayName", g),
                            shortLabel = obj.optString("shortLabel", g),
                            totalWords = total,
                            knowCount = know,
                            almostLearnedCount = almost,
                            confusionCount = confusion,
                            dontKnowCount = dontKnow,
                            unratedCount = unrated
                        )
                    )
                }
            }

            val coursesArr = root.optJSONArray("courseSummaries") ?: JSONArray()
            val courses = ArrayList<HomeCourseSummary>(coursesArr.length())
            for (i in 0 until coursesArr.length()) {
                val obj = coursesArr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "")
                if (id.isNotBlank()) {
                    courses.add(
                        HomeCourseSummary(
                            id = id,
                            title = obj.optString("title", ""),
                            totalWords = obj.optInt("totalWords", 0),
                            knowCount = obj.optInt("knowCount", 0)
                        )
                    )
                }
            }

            HomeStatsSnapshot(
                activeCourseId = root.optString("activeCourseId", ""),
                activeCourseTitle = root.optString("activeCourseTitle", ""),
                hasSelectedCourse = root.optBoolean("hasSelectedCourse", false),
                totalWords = root.optInt("totalWords", 0),
                knowCount = root.optInt("knowCount", 0),
                almostLearnedCount = root.optInt("almostLearnedCount", 0),
                confusionCount = root.optInt("confusionCount", 0),
                dontKnowCount = root.optInt("dontKnowCount", 0),
                unratedCount = root.optInt("unratedCount", 0),
                flaggedCount = root.optInt("flaggedCount", 0),
                groups = groups,
                courseSummaries = courses,
                updatedAt = root.optLong("updatedAt", 0L)
            )
        } catch (_: Exception) {
            null
        }
    }

    fun packageAdsToJson(items: List<RemotePackageAdItem>): String {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(JSONObject().apply {
                put("id", item.id)
                put("title", item.title)
                put("subtitle", item.subtitle)
                put("badgeText", item.badgeText)
                put("bannerMode", item.bannerMode)
                put("imageUrl", item.imageUrl)
                put("features", JSONArray().apply { item.features.forEach { put(it) } })
                put("priceText", item.priceText)
                put("originalPriceText", item.originalPriceText)
                put("accentColorHex", item.accentColorHex)
                put("ctaLabel", item.ctaLabel)
                put("targetRoute", item.targetRoute)
                put("actionUrl", item.actionUrl)
                put("description", item.description)
                put("displayOrder", item.displayOrder)
                put("isActive", item.isActive)
                put("updatedAt", item.updatedAt)
                put("courseIds", JSONArray().apply { item.courseIds.forEach { put(it) } })
                put("qbIds", JSONArray().apply { item.qbIds.forEach { put(it) } })
                put("examCourseIds", JSONArray().apply { item.examCourseIds.forEach { put(it) } })
                put("examIds", JSONArray().apply { item.examIds.forEach { put(it) } })
                put("bundleItems", JSONArray().apply {
                    item.bundleItems.forEach { b ->
                        put(JSONObject().apply {
                            put("id", b.id)
                            put("type", b.type)
                            put("courseId", b.courseId)
                            put("title", b.title)
                            put("name", b.name)
                            put("courseKey", b.courseKey)
                            put("driveFileId", b.driveFileId)
                        })
                    }
                })
            })
        }
        return arr.toString()
    }

    private fun readStringList(obj: JSONObject, key: String): List<String> {
        val arr = obj.optJSONArray(key) ?: return emptyList()
        val list = ArrayList<String>(arr.length())
        for (j in 0 until arr.length()) {
            val s = arr.optString(j, "").trim()
            if (s.isNotEmpty()) list.add(s)
        }
        return list
    }

    private fun readBundleItems(obj: JSONObject): List<com.example.data.firebase.PackageBundleItem> {
        val arr = obj.optJSONArray("bundleItems") ?: return emptyList()
        val list = ArrayList<com.example.data.firebase.PackageBundleItem>(arr.length())
        for (j in 0 until arr.length()) {
            val itemObj = arr.optJSONObject(j) ?: continue
            list.add(
                com.example.data.firebase.PackageBundleItem(
                    id = itemObj.optString("id", ""),
                    type = itemObj.optString("type", ""),
                    courseId = itemObj.optString("courseId", ""),
                    title = itemObj.optString("title", ""),
                    name = itemObj.optString("name", ""),
                    courseKey = itemObj.optString("courseKey", ""),
                    driveFileId = itemObj.optString("driveFileId", "")
                )
            )
        }
        return list
    }

    fun packageAdsFromJson(raw: String?): List<RemotePackageAdItem> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val result = ArrayList<RemotePackageAdItem>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "")
                val title = obj.optString("title", "")
                val imageUrl = obj.optString("imageUrl", "")
                if (id.isBlank() || (title.isBlank() && imageUrl.isBlank())) continue

                result.add(
                    RemotePackageAdItem(
                        id = id,
                        title = title,
                        subtitle = obj.optString("subtitle", ""),
                        badgeText = obj.optString("badgeText", ""),
                        bannerMode = obj.optString("bannerMode", "auto"),
                        imageUrl = imageUrl,
                        features = readStringList(obj, "features"),
                        priceText = obj.optString("priceText", ""),
                        originalPriceText = obj.optString("originalPriceText", ""),
                        accentColorHex = obj.optString("accentColorHex", ""),
                        ctaLabel = obj.optString("ctaLabel", "View Details"),
                        targetRoute = obj.optString("targetRoute", ""),
                        actionUrl = obj.optString("actionUrl", ""),
                        description = obj.optString("description", ""),
                        displayOrder = obj.optInt("displayOrder", 0),
                        isActive = obj.optBoolean("isActive", true),
                        updatedAt = obj.optLong("updatedAt", 0L),
                        courseIds = readStringList(obj, "courseIds"),
                        qbIds = readStringList(obj, "qbIds"),
                        examCourseIds = readStringList(obj, "examCourseIds"),
                        examIds = readStringList(obj, "examIds"),
                        bundleItems = readBundleItems(obj)
                    )
                )
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun packageEntitlementsToJson(entitlements: PackageEntitlements): String {
        return JSONObject().apply {
            put("activePackageIds", JSONArray().apply { entitlements.activePackageIds.forEach { put(it) } })
            put("unlockedCourseIds", JSONArray().apply { entitlements.unlockedCourseIds.forEach { put(it) } })
            put("unlockedCourseKeys", JSONArray().apply { entitlements.unlockedCourseKeys.forEach { put(it) } })
            put("unlockedCourseDriveFileIds", JSONArray().apply { entitlements.unlockedCourseDriveFileIds.forEach { put(it) } })
            put("unlockedQbIds", JSONArray().apply { entitlements.unlockedQbIds.forEach { put(it) } })
            put("unlockedQbDriveFileIds", JSONArray().apply { entitlements.unlockedQbDriveFileIds.forEach { put(it) } })
            put("unlockedExamCourseIds", JSONArray().apply { entitlements.unlockedExamCourseIds.forEach { put(it) } })
            put("unlockedExamIds", JSONArray().apply { entitlements.unlockedExamIds.forEach { put(it) } })
            put("directEnrolledCourseIds", JSONArray().apply { entitlements.directEnrolledCourseIds.forEach { put(it) } })
            put("directEnrolledExamCourseIds", JSONArray().apply { entitlements.directEnrolledExamCourseIds.forEach { put(it) } })
            put("updatedAt", entitlements.updatedAt)
        }.toString()
    }

    fun packageEntitlementsFromJson(raw: String?): PackageEntitlements {
        if (raw.isNullOrBlank()) return PackageEntitlements()
        return try {
            val obj = JSONObject(raw)
            PackageEntitlements(
                activePackageIds = readStringList(obj, "activePackageIds").toSet(),
                unlockedCourseIds = readStringList(obj, "unlockedCourseIds").toSet(),
                unlockedCourseKeys = readStringList(obj, "unlockedCourseKeys").toSet(),
                unlockedCourseDriveFileIds = readStringList(obj, "unlockedCourseDriveFileIds").toSet(),
                unlockedQbIds = readStringList(obj, "unlockedQbIds").toSet(),
                unlockedQbDriveFileIds = readStringList(obj, "unlockedQbDriveFileIds").toSet(),
                unlockedExamCourseIds = readStringList(obj, "unlockedExamCourseIds").toSet(),
                unlockedExamIds = readStringList(obj, "unlockedExamIds").toSet(),
                directEnrolledCourseIds = readStringList(obj, "directEnrolledCourseIds").toSet(),
                directEnrolledExamCourseIds = readStringList(obj, "directEnrolledExamCourseIds").toSet(),
                updatedAt = obj.optLong("updatedAt", 0L)
            )
        } catch (_: Exception) {
            PackageEntitlements()
        }
    }
}

object HomeStatsCacheStore {
    private const val PREFS_NAME = "home_stats_mobile_cache"
    private const val KEY_STATS_PREFIX = "stats_snapshot_"
    private const val KEY_ENTITLEMENTS_PREFIX = "pkg_entitlements_"
    private const val KEY_PACKAGES_CACHE = "cached_package_ads_json"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun normalizeUserKey(userId: String?): String =
        userId?.trim()?.takeIf { it.isNotBlank() } ?: "default"

    fun loadSnapshot(context: Context, userId: String?): HomeStatsSnapshot? {
        val key = KEY_STATS_PREFIX + normalizeUserKey(userId)
        val raw = prefs(context).getString(key, null) ?: return null
        return HomeStatsCalculator.fromJson(raw)
    }

    fun saveSnapshot(context: Context, userId: String?, snapshot: HomeStatsSnapshot) {
        val key = KEY_STATS_PREFIX + normalizeUserKey(userId)
        prefs(context).edit().putString(key, HomeStatsCalculator.toJson(snapshot)).apply()
    }

    fun loadPackageAds(context: Context): List<RemotePackageAdItem> {
        val raw = prefs(context).getString(KEY_PACKAGES_CACHE, null) ?: return emptyList()
        return HomeStatsCalculator.packageAdsFromJson(raw)
    }

    fun savePackageAds(context: Context, items: List<RemotePackageAdItem>) {
        prefs(context).edit()
            .putString(KEY_PACKAGES_CACHE, HomeStatsCalculator.packageAdsToJson(items))
            .apply()
    }

    fun loadPackageEntitlements(context: Context, userId: String?): PackageEntitlements {
        val key = KEY_ENTITLEMENTS_PREFIX + normalizeUserKey(userId)
        val raw = prefs(context).getString(key, null) ?: return PackageEntitlements()
        return HomeStatsCalculator.packageEntitlementsFromJson(raw)
    }

    fun savePackageEntitlements(context: Context, userId: String?, entitlements: PackageEntitlements) {
        val key = KEY_ENTITLEMENTS_PREFIX + normalizeUserKey(userId)
        prefs(context).edit()
            .putString(key, HomeStatsCalculator.packageEntitlementsToJson(entitlements))
            .apply()
    }

    fun clearUserStatsCache(context: Context) {
        val p = prefs(context)
        val editor = p.edit()
        p.all.keys
            .filter { it.startsWith(KEY_STATS_PREFIX) || it.startsWith(KEY_ENTITLEMENTS_PREFIX) }
            .forEach { editor.remove(it) }
        editor.apply()
    }
}
