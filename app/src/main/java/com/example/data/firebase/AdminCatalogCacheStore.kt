package com.example.data.firebase

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Local file cache for Admin Firestore catalogs (`contentCatalog`, `examCourseCatalog`,
 * `examControls`, and `packages`) gated by `appConfig/catalog` version tokens so app cold-starts
 * and foreground resumes skip redundant collection reads when catalog data has not changed.
 */
object AdminCatalogCacheStore {
    private const val CACHE_FILE_NAME = "admin_catalog_cache_v1.json"

    data class CachedAdminCatalogs(
        val versionToken: String,
        val cachedAt: Long,
        val contentCatalog: List<RemoteCatalogItem>,
        val examCourseCatalog: List<RemoteExamCourseItem>,
        val examControls: List<RemoteExamControlItem>,
        val packageAds: List<RemotePackageAdItem>
    )

    private fun cacheFile(context: Context): File =
        File(context.applicationContext.filesDir, CACHE_FILE_NAME)

    suspend fun load(context: Context): CachedAdminCatalogs? = withContext(Dispatchers.IO) {
        try {
            val file = cacheFile(context)
            if (!file.exists() || file.length() == 0L) return@withContext null
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val version = root.optString("versionToken", "")
            val cachedAt = root.optLong("cachedAt", 0L)
            if (cachedAt <= 0L) return@withContext null

            val contentArr = root.optJSONArray("contentCatalog") ?: JSONArray()
            val contentCatalog = ArrayList<RemoteCatalogItem>(contentArr.length())
            for (i in 0 until contentArr.length()) {
                val o = contentArr.optJSONObject(i) ?: continue
                contentCatalog.add(
                    RemoteCatalogItem(
                        id = o.optString("id"),
                        type = o.optString("type"),
                        title = o.optString("title"),
                        subtitle = o.optString("subtitle"),
                        author = o.optString("author"),
                        groupName = o.optString("groupName"),
                        driveFileId = o.optString("driveFileId"),
                        sourceUrl = o.optString("sourceUrl"),
                        inlineContent = o.optString("inlineContent"),
                        fileName = o.optString("fileName"),
                        isActive = o.optBoolean("isActive", true),
                        updatedAt = o.optLong("updatedAt", 0L),
                        contentHash = o.optString("contentHash"),
                        revision = o.optLong("revision", 0L),
                        driveModifiedTime = o.optString("driveModifiedTime"),
                        parsedJson = o.optString("parsedJson"),
                        linkedBookIds = readStringArray(o.optJSONArray("linkedBookIds")),
                        linkedBookTitles = readStringArray(o.optJSONArray("linkedBookTitles")),
                        courseKey = o.optString("courseKey")
                    )
                )
            }

            val examCourseArr = root.optJSONArray("examCourseCatalog") ?: JSONArray()
            val examCourseCatalog = ArrayList<RemoteExamCourseItem>(examCourseArr.length())
            for (i in 0 until examCourseArr.length()) {
                val o = examCourseArr.optJSONObject(i) ?: continue
                val sfArr = o.optJSONArray("sourceFiles") ?: JSONArray()
                val sourceFiles = ArrayList<RemoteExamSourceFile>(sfArr.length())
                for (j in 0 until sfArr.length()) {
                    val sfObj = sfArr.optJSONObject(j) ?: continue
                    sourceFiles.add(
                        RemoteExamSourceFile(
                            driveFileId = sfObj.optString("driveFileId"),
                            sourceUrl = sfObj.optString("sourceUrl"),
                            fileName = sfObj.optString("fileName"),
                            modifiedTime = sfObj.optString("modifiedTime"),
                            contentHash = sfObj.optString("contentHash"),
                            revision = sfObj.optLong("revision", 0L)
                        )
                    )
                }
                examCourseCatalog.add(
                    RemoteExamCourseItem(
                        id = o.optString("id"),
                        title = o.optString("title"),
                        excelCourseId = o.optString("excelCourseId"),
                        subtitle = o.optString("subtitle"),
                        description = o.optString("description"),
                        driveFileId = o.optString("driveFileId"),
                        sourceUrl = o.optString("sourceUrl"),
                        fileName = o.optString("fileName"),
                        isActive = o.optBoolean("isActive", true),
                        updatedAt = o.optLong("updatedAt", 0L),
                        contentHash = o.optString("contentHash"),
                        revision = o.optLong("revision", 0L),
                        driveModifiedTime = o.optString("driveModifiedTime"),
                        parsedJson = o.optString("parsedJson"),
                        examCount = o.optInt("examCount", 0),
                        linkedBookIds = readStringArray(o.optJSONArray("linkedBookIds")),
                        linkedBookTitles = readStringArray(o.optJSONArray("linkedBookTitles")),
                        themeAccentHex = o.optString("themeAccentHex"),
                        sourceFiles = sourceFiles
                    )
                )
            }

            val ctrlArr = root.optJSONArray("examControls") ?: JSONArray()
            val examControls = ArrayList<RemoteExamControlItem>(ctrlArr.length())
            for (i in 0 until ctrlArr.length()) {
                val o = ctrlArr.optJSONObject(i) ?: continue
                examControls.add(
                    RemoteExamControlItem(
                        id = o.optString("id"),
                        examId = o.optString("examId"),
                        courseId = o.optString("courseId"),
                        title = o.optString("title"),
                        isActive = o.optBoolean("isActive", true),
                        isPublished = o.optBoolean("isPublished", true),
                        examDate = o.optString("examDate").takeIf { it.isNotBlank() },
                        hasExplicitDate = o.optBoolean("hasExplicitDate", false),
                        status = o.optString("status").takeIf { it.isNotBlank() },
                        startTime = o.optString("startTime").takeIf { it.isNotBlank() },
                        endTime = o.optString("endTime").takeIf { it.isNotBlank() },
                        durationMinutes = if (o.has("durationMinutes") && !o.isNull("durationMinutes")) o.optInt("durationMinutes") else null,
                        marksPerQuestion = if (o.has("marksPerQuestion") && !o.isNull("marksPerQuestion")) o.optDouble("marksPerQuestion").takeIf { !it.isNaN() && it > 0.0 } else null,
                        negativeMarkPerWrong = if (o.has("negativeMarkPerWrong") && !o.isNull("negativeMarkPerWrong")) o.optDouble("negativeMarkPerWrong").takeIf { !it.isNaN() && it >= 0.0 } else null,
                        syllabus = o.optString("syllabus").takeIf { it.isNotBlank() },
                        updatedAt = o.optLong("updatedAt", 0L),
                        instruction = o.optString("instruction")
                    )
                )
            }

            val pkgArr = root.optJSONArray("packageAds") ?: JSONArray()
            val packageAds = ArrayList<RemotePackageAdItem>(pkgArr.length())
            for (i in 0 until pkgArr.length()) {
                val o = pkgArr.optJSONObject(i) ?: continue
                val biArr = o.optJSONArray("bundleItems") ?: JSONArray()
                val bundleItems = ArrayList<PackageBundleItem>(biArr.length())
                for (j in 0 until biArr.length()) {
                    val b = biArr.optJSONObject(j) ?: continue
                    bundleItems.add(
                        PackageBundleItem(
                            id = b.optString("id"),
                            type = b.optString("type"),
                            courseId = b.optString("courseId"),
                            title = b.optString("title"),
                            name = b.optString("name"),
                            courseKey = b.optString("courseKey"),
                            driveFileId = b.optString("driveFileId")
                        )
                    )
                }
                packageAds.add(
                    RemotePackageAdItem(
                        id = o.optString("id"),
                        title = o.optString("title"),
                        subtitle = o.optString("subtitle"),
                        badgeText = o.optString("badgeText"),
                        bannerMode = o.optString("bannerMode", "auto"),
                        imageUrl = o.optString("imageUrl"),
                        features = readStringArray(o.optJSONArray("features")),
                        priceText = o.optString("priceText"),
                        originalPriceText = o.optString("originalPriceText"),
                        accentColorHex = o.optString("accentColorHex"),
                        ctaLabel = o.optString("ctaLabel", "View Details"),
                        targetRoute = o.optString("targetRoute"),
                        actionUrl = o.optString("actionUrl"),
                        description = o.optString("description"),
                        displayOrder = o.optInt("displayOrder", 0),
                        isActive = o.optBoolean("isActive", true),
                        updatedAt = o.optLong("updatedAt", 0L),
                        courseIds = readStringArray(o.optJSONArray("courseIds")),
                        qbIds = readStringArray(o.optJSONArray("qbIds")),
                        examCourseIds = readStringArray(o.optJSONArray("examCourseIds")),
                        examIds = readStringArray(o.optJSONArray("examIds")),
                        bundleItems = bundleItems
                    )
                )
            }

            CachedAdminCatalogs(
                versionToken = version,
                cachedAt = cachedAt,
                contentCatalog = contentCatalog,
                examCourseCatalog = examCourseCatalog,
                examControls = examControls,
                packageAds = packageAds
            )
        } catch (_: Exception) {
            null
        }
    }

    suspend fun save(
        context: Context,
        versionToken: String,
        contentCatalog: List<RemoteCatalogItem>,
        examCourseCatalog: List<RemoteExamCourseItem>,
        examControls: List<RemoteExamControlItem>,
        packageAds: List<RemotePackageAdItem>
    ) = withContext(Dispatchers.IO) {
        try {
            val root = JSONObject().apply {
                put("versionToken", versionToken)
                put("cachedAt", System.currentTimeMillis())
                put("contentCatalog", JSONArray().apply {
                    contentCatalog.forEach { item ->
                        put(JSONObject().apply {
                            put("id", item.id)
                            put("type", item.type)
                            put("title", item.title)
                            put("subtitle", item.subtitle)
                            put("author", item.author)
                            put("groupName", item.groupName)
                            put("driveFileId", item.driveFileId)
                            put("sourceUrl", item.sourceUrl)
                            put("inlineContent", item.inlineContent)
                            put("fileName", item.fileName)
                            put("isActive", item.isActive)
                            put("updatedAt", item.updatedAt)
                            put("contentHash", item.contentHash)
                            put("revision", item.revision)
                            put("driveModifiedTime", item.driveModifiedTime)
                            put("parsedJson", item.parsedJson)
                            put("linkedBookIds", JSONArray(item.linkedBookIds))
                            put("linkedBookTitles", JSONArray(item.linkedBookTitles))
                            put("courseKey", item.courseKey)
                        })
                    }
                })
                put("examCourseCatalog", JSONArray().apply {
                    examCourseCatalog.forEach { item ->
                        put(JSONObject().apply {
                            put("id", item.id)
                            put("title", item.title)
                            put("excelCourseId", item.excelCourseId)
                            put("subtitle", item.subtitle)
                            put("description", item.description)
                            put("driveFileId", item.driveFileId)
                            put("sourceUrl", item.sourceUrl)
                            put("fileName", item.fileName)
                            put("isActive", item.isActive)
                            put("updatedAt", item.updatedAt)
                            put("contentHash", item.contentHash)
                            put("revision", item.revision)
                            put("driveModifiedTime", item.driveModifiedTime)
                            put("parsedJson", item.parsedJson)
                            put("examCount", item.examCount)
                            put("linkedBookIds", JSONArray(item.linkedBookIds))
                            put("linkedBookTitles", JSONArray(item.linkedBookTitles))
                            put("themeAccentHex", item.themeAccentHex)
                            put("sourceFiles", JSONArray().apply {
                                item.sourceFiles.forEach { sf ->
                                    put(JSONObject().apply {
                                        put("driveFileId", sf.driveFileId)
                                        put("sourceUrl", sf.sourceUrl)
                                        put("fileName", sf.fileName)
                                        put("modifiedTime", sf.modifiedTime)
                                        put("contentHash", sf.contentHash)
                                        put("revision", sf.revision)
                                    })
                                }
                            })
                        })
                    }
                })
                put("examControls", JSONArray().apply {
                    examControls.forEach { c ->
                        put(JSONObject().apply {
                            put("id", c.id)
                            put("examId", c.examId)
                            put("courseId", c.courseId)
                            put("title", c.title)
                            put("isActive", c.isActive)
                            put("isPublished", c.isPublished)
                            put("examDate", c.examDate ?: "")
                            put("hasExplicitDate", c.hasExplicitDate)
                            put("status", c.status ?: "")
                            put("startTime", c.startTime ?: "")
                            put("endTime", c.endTime ?: "")
                            if (c.durationMinutes != null) put("durationMinutes", c.durationMinutes)
                            if (c.marksPerQuestion != null) put("marksPerQuestion", c.marksPerQuestion)
                            if (c.negativeMarkPerWrong != null) put("negativeMarkPerWrong", c.negativeMarkPerWrong)
                            put("syllabus", c.syllabus ?: "")
                            put("updatedAt", c.updatedAt)
                            put("instruction", c.instruction)
                        })
                    }
                })
                put("packageAds", JSONArray().apply {
                    packageAds.forEach { p ->
                        put(JSONObject().apply {
                            put("id", p.id)
                            put("title", p.title)
                            put("subtitle", p.subtitle)
                            put("badgeText", p.badgeText)
                            put("bannerMode", p.bannerMode)
                            put("imageUrl", p.imageUrl)
                            put("features", JSONArray(p.features))
                            put("priceText", p.priceText)
                            put("originalPriceText", p.originalPriceText)
                            put("accentColorHex", p.accentColorHex)
                            put("ctaLabel", p.ctaLabel)
                            put("targetRoute", p.targetRoute)
                            put("actionUrl", p.actionUrl)
                            put("description", p.description)
                            put("displayOrder", p.displayOrder)
                            put("isActive", p.isActive)
                            put("updatedAt", p.updatedAt)
                            put("courseIds", JSONArray(p.courseIds))
                            put("qbIds", JSONArray(p.qbIds))
                            put("examCourseIds", JSONArray(p.examCourseIds))
                            put("examIds", JSONArray(p.examIds))
                            put("bundleItems", JSONArray().apply {
                                p.bundleItems.forEach { b ->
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
                })
            }
            cacheFile(context).writeText(root.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }

    private fun readStringArray(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val list = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val s = arr.optString(i, "").trim()
            if (s.isNotEmpty()) list.add(s)
        }
        return list
    }
}
