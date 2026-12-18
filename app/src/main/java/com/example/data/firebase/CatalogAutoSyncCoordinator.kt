package com.example.data.firebase

import android.content.Context
import android.util.Log
import com.example.data.repository.BookRepository
import com.example.data.repository.MemorizerRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class AutoSyncSummary(
    val syncedCourses: Int = 0,
    val syncedQbBanks: Int = 0,
    val syncedBooks: Int = 0,
    val syncedArticles: Int = 0,
    val syncedExamCourses: Int = 0,
    val newlyAddedCourseIds: List<String> = emptyList(),
    val errors: List<String> = emptyList()
) {
    val totalUpdated: Int
        get() = syncedCourses + syncedQbBanks + syncedBooks + syncedArticles + syncedExamCourses
}

/**
 * Coordinates zero-touch auto-parsing of all active Admin catalog items (Google Drive / Firestore
 * parsed payloads) into local Room storage and propagates any live edit immediately while
 * preserving user learning progress, bookmarks, and exam attempts.
 */
class CatalogAutoSyncCoordinator(
    private val context: Context,
    private val repository: MemorizerRepository,
    private val bookRepository: BookRepository,
    private val firestoreSyncRepository: FirestoreSyncRepository
) {
    private val syncMutex = Mutex()

    suspend fun syncAllActiveCatalogs(
        state: AdminVisibilityState,
        userId: String,
        entitlements: PackageEntitlements = PackageEntitlements(),
        forceDriveProbe: Boolean = false,
        includeHeavyBooks: Boolean = true,
        onLinksUpdated: () -> Unit = {}
    ): AutoSyncSummary = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            var updatedCourses = 0
            var updatedQb = 0
            var updatedBooks = 0
            var updatedArticles = 0
            var updatedExams = 0
            val newCourseIds = mutableListOf<String>()
            val errors = mutableListOf<String>()

            val packagesReady = state.hasPackagesLoaded || state.packageAds.isNotEmpty()
            val accessible = PackageAccessResolver.collectAccessibleKeys(state.packageAds, entitlements)

            if (state.hasContentCatalogLoaded) {
                // 1. Vocabulary Courses (only active free-package or purchased/entitled courses)
                if (packagesReady) {
                    try {
                        val existingCourses = repository.getAllCoursesList()
                        val courseLinks = AdminVisibilityPrefsStore.loadLinksForModule(context, "course")
                        for (item in state.activeCourses) {
                            if (!PackageAccessResolver.isCourseCatalogItemAccessible(item, accessible)) {
                                continue
                            }
                            val fp = item.syncFingerprint()
                            if (AdminVisibilityPrefsStore.isCatalogItemDismissedForFingerprint(context, "course", item.id, fp)) {
                                continue
                            }
                            val matchedCourse = existingCourses.firstOrNull { c ->
                                AdminVisibilityFilter.matchesCatalogItem(c.id, c.title, c.description.orEmpty(), courseLinks[c.id], item)
                            }
                            val linkMeta = matchedCourse?.let { courseLinks[it.id] }
                                ?: courseLinks.values.firstOrNull { it.catalogId == item.id }

                            val shouldSync = when {
                                matchedCourse == null -> true
                                linkMeta == null -> true
                                linkMeta.syncedFingerprint != fp -> true
                                forceDriveProbe && !item.hasInlinePayload() && item.effectiveDownloadTarget().isNotBlank() -> true
                                else -> false
                            }
                            if (!shouldSync) continue

                            val res = repository.syncCatalogCourseItem(
                                item = item,
                                preserveProgress = true,
                                userId = userId,
                                existingCourseIdOverride = matchedCourse?.id,
                                knownContentSha256 = linkMeta?.syncedContentHash
                            )
                            res.onSuccess { outcome ->
                                AdminVisibilityPrefsStore.clearCatalogItemDismissed(context, "course", item.id)
                                AdminVisibilityPrefsStore.saveCatalogLink(
                                    context = context,
                                    module = "course",
                                    localKey = outcome.detail.courseId,
                                    catalogId = item.id,
                                    driveFileId = item.driveFileId,
                                    title = item.title,
                                    syncedFingerprint = fp,
                                    syncedContentHash = outcome.contentSha256,
                                    syncedAt = System.currentTimeMillis()
                                )
                                if (matchedCourse == null) {
                                    newCourseIds.add(outcome.detail.courseId)
                                }
                                if (outcome.updated) {
                                    updatedCourses++
                                }
                                onLinksUpdated()
                            }.onFailure { err ->
                                Log.w("CatalogAutoSync", "Course sync failed for ${item.title}: ${err.message}")
                                errors.add("${item.title}: ${err.message}")
                            }
                        }
                    } catch (e: Exception) {
                        Log.w("CatalogAutoSync", "Course pass failed: ${e.message}")
                    }
                }

                // 2. Question Banks (only active free-package or purchased/entitled QBs; also keep QB->eBook links fresh)
                if (packagesReady) {
                    try {
                        val existingBanks = repository.getDistinctQbBankNamesList()
                        val qbLinks = AdminVisibilityPrefsStore.loadLinksForModule(context, "qb")
                        for (item in state.activeQbFiles) {
                            if (!PackageAccessResolver.isQbCatalogItemAccessible(item, accessible)) {
                                continue
                            }
                            val fp = item.syncFingerprint()
                            if (AdminVisibilityPrefsStore.isCatalogItemDismissedForFingerprint(context, "qb", item.id, fp)) {
                                continue
                            }
                            val matchedBank = existingBanks.firstOrNull { bank ->
                                AdminVisibilityFilter.matchesCatalogItem(bank, bank, "", qbLinks[bank], item)
                            }
                            val linkMeta = matchedBank?.let { qbLinks[it] }
                                ?: qbLinks.values.firstOrNull { it.catalogId == item.id }

                            if (matchedBank != null && linkMeta != null &&
                                (linkMeta.linkedBookIds != item.linkedBookIds || linkMeta.linkedBookTitles != item.linkedBookTitles)
                            ) {
                                AdminVisibilityPrefsStore.saveCatalogLink(
                                    context = context,
                                    module = "qb",
                                    localKey = matchedBank,
                                    catalogId = item.id,
                                    driveFileId = item.driveFileId,
                                    title = item.title,
                                    syncedFingerprint = linkMeta.syncedFingerprint,
                                    syncedContentHash = linkMeta.syncedContentHash,
                                    syncedAt = linkMeta.syncedAt,
                                    linkedBookIds = item.linkedBookIds,
                                    linkedBookTitles = item.linkedBookTitles
                                )
                            }

                            val shouldSync = when {
                                matchedBank == null -> true
                                linkMeta == null -> true
                                linkMeta.syncedFingerprint != fp -> true
                                forceDriveProbe && !item.hasInlinePayload() && item.effectiveDownloadTarget().isNotBlank() -> true
                                else -> false
                            }
                            if (!shouldSync) continue

                            val res = repository.syncCatalogQuestionBankItem(
                                item = item,
                                existingBankNameOverride = matchedBank,
                                knownContentSha256 = linkMeta?.syncedContentHash
                            )
                            res.onSuccess { outcome ->
                                AdminVisibilityPrefsStore.clearCatalogItemDismissed(context, "qb", item.id)
                                AdminVisibilityPrefsStore.saveCatalogLink(
                                    context = context,
                                    module = "qb",
                                    localKey = outcome.bankName,
                                    catalogId = item.id,
                                    driveFileId = item.driveFileId,
                                    title = item.title,
                                    syncedFingerprint = fp,
                                    syncedContentHash = outcome.contentSha256,
                                    syncedAt = System.currentTimeMillis(),
                                    linkedBookIds = item.linkedBookIds,
                                    linkedBookTitles = item.linkedBookTitles
                                )
                                if (outcome.updated) updatedQb++
                                onLinksUpdated()
                            }.onFailure { err ->
                                Log.w("CatalogAutoSync", "QB sync failed for ${item.title}: ${err.message}")
                                errors.add("${item.title}: ${err.message}")
                            }
                        }
                    } catch (e: Exception) {
                        Log.w("CatalogAutoSync", "QB pass failed: ${e.message}")
                    }
                }

                // 3. Articles
                try {
                    val existingArticles = repository.getAllArticlesList()
                    val articleLinks = AdminVisibilityPrefsStore.loadLinksForModule(context, "article")
                    for (item in state.activeArticles) {
                        val fp = item.syncFingerprint()
                        if (AdminVisibilityPrefsStore.isCatalogItemDismissedForFingerprint(context, "article", item.id, fp)) {
                            continue
                        }
                        val matchedArticle = existingArticles.firstOrNull { art ->
                            AdminVisibilityFilter.matchesCatalogItem(art.id, art.title, art.sourceUrl, articleLinks[art.id], item)
                        }
                        val linkMeta = matchedArticle?.let { articleLinks[it.id] }
                            ?: articleLinks.values.firstOrNull { it.catalogId == item.id }

                        val shouldSync = when {
                            matchedArticle == null -> true
                            linkMeta == null -> true
                            linkMeta.syncedFingerprint != fp -> true
                            forceDriveProbe && !item.hasInlinePayload() && item.effectiveDownloadTarget().isNotBlank() -> true
                            else -> false
                        }
                        if (!shouldSync) continue

                        val res = repository.syncCatalogArticleItem(
                            item = item,
                            knownContentSha256 = linkMeta?.syncedContentHash,
                            clearDeletedMark = (linkMeta == null || linkMeta.syncedFingerprint != fp)
                        )
                        res.onSuccess { outcome ->
                            AdminVisibilityPrefsStore.clearCatalogItemDismissed(context, "article", item.id)
                            AdminVisibilityPrefsStore.saveCatalogLink(
                                context = context,
                                module = "article",
                                localKey = outcome.article.id,
                                catalogId = item.id,
                                driveFileId = item.driveFileId,
                                title = item.title,
                                syncedFingerprint = fp,
                                syncedContentHash = outcome.contentSha256,
                                syncedAt = System.currentTimeMillis()
                            )
                            if (outcome.updated) {
                                updatedArticles++
                            }
                            onLinksUpdated()
                        }.onFailure { err ->
                            Log.w("CatalogAutoSync", "Article sync failed for ${item.title}: ${err.message}")
                            errors.add("${item.title}: ${err.message}")
                        }
                    }
                } catch (e: Exception) {
                    Log.w("CatalogAutoSync", "Article pass failed: ${e.message}")
                }

                // 4. Offline Books (.docx/.doc/.rtf)
                try {
                    bookRepository.deduplicateBooks()
                    var existingBooks = bookRepository.getAllBooksList()
                    val bookLinks = AdminVisibilityPrefsStore.loadLinksForModule(context, "book")
                    val distinctCatalogBooks = state.activeBooks.distinctBy { item ->
                        item.driveFileId.takeIf { it.isNotBlank() }?.let { "drive:$it" }
                            ?: AdminCatalogParser.normalizeComparableTitle(item.title).takeIf { it.isNotBlank() }?.let { "title:$it" }
                            ?: "id:${item.id}"
                    }
                    for (item in distinctCatalogBooks) {
                        val fp = item.syncFingerprint()
                        if (AdminVisibilityPrefsStore.isCatalogItemDismissedForFingerprint(context, "book", item.id, fp)) {
                            continue
                        }
                        val matchedBook = existingBooks.firstOrNull { bk ->
                            AdminVisibilityFilter.matchesCatalogItem(bk.id, bk.title, bk.sourceRef, bookLinks[bk.id], item)
                        }
                        val linkMeta = matchedBook?.let { bookLinks[it.id] }
                            ?: bookLinks.values.firstOrNull { it.catalogId == item.id }

                        val shouldSync = when {
                            matchedBook == null -> true
                            linkMeta == null -> true
                            linkMeta.syncedFingerprint != fp -> true
                            forceDriveProbe && includeHeavyBooks && item.effectiveDownloadTarget().isNotBlank() -> true
                            else -> false
                        }
                        if (!shouldSync) continue

                        val res = bookRepository.downloadAndSyncCatalogBook(
                            item = item,
                            existingBookIdOverride = matchedBook?.id,
                            knownContentSha256 = linkMeta?.syncedContentHash
                        )
                        res.onSuccess { outcome ->
                            AdminVisibilityPrefsStore.clearCatalogItemDismissed(context, "book", item.id)
                            AdminVisibilityPrefsStore.saveCatalogLink(
                                context = context,
                                module = "book",
                                localKey = outcome.book.id,
                                catalogId = item.id,
                                driveFileId = item.driveFileId,
                                title = item.title,
                                syncedFingerprint = fp,
                                syncedContentHash = outcome.contentSha256,
                                syncedAt = System.currentTimeMillis()
                            )
                            existingBooks = bookRepository.getAllBooksList()
                            if (outcome.reindexed || matchedBook == null || outcome.book.title != matchedBook.title) {
                                updatedBooks++
                            }
                            onLinksUpdated()
                        }.onFailure { err ->
                            Log.w("CatalogAutoSync", "Book sync failed for ${item.title}: ${err.message}")
                            errors.add("${item.title}: ${err.message}")
                        }
                    }
                    bookRepository.deduplicateBooks()
                } catch (e: Exception) {
                    Log.w("CatalogAutoSync", "Book pass failed: ${e.message}")
                }
            }

            // 5. Exam Courses & Papers (only active free-package or purchased/entitled exam courses)
            if (state.hasExamCatalogLoaded && packagesReady) {
                try {
                    val existingExamCourses = repository.getAllExamCoursesList()
                    val expandedEnt = PackageAccessResolver.expandEntitlementsWithPackages(entitlements, state.packageAds)
                    val allUnlockedExamCourseIds = expandedEnt.unlockedExamCourseIds + expandedEnt.directEnrolledExamCourseIds
                    val existingExams = if (accessible.examIds.isNotEmpty() || expandedEnt.unlockedExamIds.isNotEmpty()) {
                        repository.getAllExamsList()
                    } else emptyList()
                    val loadedLinks = AdminVisibilityPrefsStore.loadLinksForModule(context, "exam_course")
                    // Auto-heal any polluted links where a local course was bound to a different remote course ID/title
                    val remoteById = state.activeExamCourses.associateBy { it.id }
                    loadedLinks.forEach { (localKey, meta) ->
                        val localCourse = existingExamCourses.firstOrNull { it.id == localKey }
                        val remoteItem = remoteById[meta.catalogId]
                        if (localCourse != null && remoteItem != null &&
                            !AdminVisibilityFilter.matchesExamCourse(localCourse, null, remoteItem)
                        ) {
                            AdminVisibilityPrefsStore.removeCatalogLinkByLocalKey(context, "exam_course", localKey)
                            onLinksUpdated()
                        }
                    }
                    val examLinks = AdminVisibilityPrefsStore.loadLinksForModule(context, "exam_course")
                    for (item in state.activeExamCourses) {
                        if (!PackageAccessResolver.isExamCourseCatalogItemAccessible(
                                item = item,
                                accessible = accessible,
                                localCourses = existingExamCourses,
                                examLinks = examLinks,
                                localExams = existingExams
                            )
                        ) {
                            continue
                        }
                        val fp = item.syncFingerprint()
                        val matchedCourse = existingExamCourses.firstOrNull { c ->
                            AdminVisibilityFilter.matchesExamCourse(c, examLinks[c.id], item)
                        }
                        val isExplicitlyEntitled = PackageAccessResolver.anyIdMatches(
                            item.id,
                            allUnlockedExamCourseIds
                        ) || (item.excelCourseId.isNotBlank() && PackageAccessResolver.anyIdMatches(
                            item.excelCourseId,
                            allUnlockedExamCourseIds
                        )) || (item.driveFileId.isNotBlank() && PackageAccessResolver.anyIdMatches(
                            item.driveFileId,
                            allUnlockedExamCourseIds
                        )) || (matchedCourse != null && PackageAccessResolver.anyIdMatches(
                            matchedCourse.id,
                            allUnlockedExamCourseIds
                        ))
                        if (isExplicitlyEntitled && matchedCourse != null && !matchedCourse.isEnrolled) {
                            repository.setExamCourseEnrolled(matchedCourse.id, true)
                        }
                        val linkMeta = matchedCourse?.let { examLinks[it.id] }
                            ?: examLinks.values.firstOrNull { it.catalogId == item.id }
                        if (matchedCourse != null && linkMeta != null &&
                            (linkMeta.linkedBookIds != item.linkedBookIds || linkMeta.linkedBookTitles != item.linkedBookTitles)
                        ) {
                            AdminVisibilityPrefsStore.saveCatalogLink(
                                context = context,
                                module = "exam_course",
                                localKey = matchedCourse.id,
                                catalogId = item.id,
                                driveFileId = item.driveFileId,
                                title = item.title,
                                syncedFingerprint = linkMeta.syncedFingerprint,
                                syncedContentHash = linkMeta.syncedContentHash,
                                syncedAt = linkMeta.syncedAt,
                                linkedBookIds = item.linkedBookIds,
                                linkedBookTitles = item.linkedBookTitles
                            )
                            onLinksUpdated()
                        }
                        val existingCourseExams = matchedCourse?.let {
                            repository.getExamsByCourseIdList(it.id)
                        }.orEmpty()
                        val hasExams = existingCourseExams.isNotEmpty()
                        val savedSourceStates = AdminVisibilityPrefsStore.loadExamSourceFileStates(context, item.id)
                        val existingExamIds = existingCourseExams.map { it.id }.toSet()
                        val effectiveSources = item.effectiveSourceFiles()
                        val activeFileKeys = effectiveSources.map { it.fileKey() }.toSet()
                        val activeSavedEntries = savedSourceStates.filterKeys { it in activeFileKeys }
                        val totalSavedIdRefs = activeSavedEntries.values.sumOf { it.examIds.size }
                        val distinctSavedIds = activeSavedEntries.values.flatMap { it.examIds }.toSet()
                        val hasOverlappingSourceIds = totalSavedIdRefs > distinctSavedIds.size
                        val hasSchemaUpgradePending = effectiveSources.size > 1 && activeSavedEntries.values.any {
                            it.schemaVersion < AdminVisibilityPrefsStore.CURRENT_EXAM_SOURCE_SCHEMA_VERSION
                        }
                        val hasExamCountDeficit = item.examCount > 0 &&
                            existingCourseExams.size < item.examCount &&
                            (forceDriveProbe || activeSavedEntries.size < effectiveSources.size || effectiveSources.size > 1)
                        val hasPendingSourceFileChanges = effectiveSources.any { sf ->
                            val st = savedSourceStates[sf.fileKey()]
                            st == null || st.signature != sf.fileSignature() ||
                                (st.examIds.isNotEmpty() && st.examIds.any { it !in existingExamIds })
                        } || hasOverlappingSourceIds || hasSchemaUpgradePending || hasExamCountDeficit

                        val shouldSync = when {
                            matchedCourse == null -> true
                            !hasExams && (item.effectiveDownloadTarget().isNotBlank() || item.parsedJson.isNotBlank()) -> true
                            linkMeta == null -> true
                            linkMeta.syncedFingerprint != fp -> true
                            hasPendingSourceFileChanges -> true
                            forceDriveProbe && !item.hasInlinePayload() && item.effectiveDownloadTarget().isNotBlank() -> true
                            else -> false
                        }
                        if (!shouldSync) continue

                        // enroll = true if unlocked via packageEntitlements; otherwise preserve existing enrollment
                        val res = repository.syncCatalogExamCourseItem(
                            item = item,
                            enroll = if (isExplicitlyEntitled) true else null,
                            existingCourseIdOverride = matchedCourse?.id,
                            knownContentSha256 = linkMeta?.syncedContentHash,
                            forceDriveProbe = forceDriveProbe,
                            examControls = state.examControls
                        )
                        res.onSuccess { outcome ->
                            val targetCourses = outcome.result.courses.filter { c ->
                                outcome.result.courses.size == 1 ||
                                    AdminVisibilityFilter.matchesExamCourse(c, null, item)
                            }.ifEmpty { outcome.result.courses.take(1) }

                            targetCourses.forEach { course ->
                                AdminVisibilityPrefsStore.saveCatalogLink(
                                    context = context,
                                    module = "exam_course",
                                    localKey = course.id,
                                    catalogId = item.id,
                                    driveFileId = item.driveFileId,
                                    title = item.title,
                                    syncedFingerprint = fp,
                                    syncedContentHash = outcome.contentSha256,
                                    syncedAt = System.currentTimeMillis(),
                                    linkedBookIds = item.linkedBookIds,
                                    linkedBookTitles = item.linkedBookTitles
                                )
                            }
                            if (outcome.updated) updatedExams++
                            onLinksUpdated()
                        }.onFailure { err ->
                            Log.w("CatalogAutoSync", "Exam sync failed for ${item.title}: ${err.message}")
                            errors.add("${item.title}: ${err.message}")
                        }
                    }
                } catch (e: Exception) {
                    Log.w("CatalogAutoSync", "Exam pass failed: ${e.message}")
                }
            }

            AutoSyncSummary(
                syncedCourses = updatedCourses,
                syncedQbBanks = updatedQb,
                syncedBooks = updatedBooks,
                syncedArticles = updatedArticles,
                syncedExamCourses = updatedExams,
                newlyAddedCourseIds = newCourseIds,
                errors = errors
            )
        }
    }
}
