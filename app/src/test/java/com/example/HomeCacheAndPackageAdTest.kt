package com.example

import com.example.data.cache.HomeStatsCalculator
import com.example.data.firebase.AdminCatalogParser
import com.example.data.firebase.AdminVisibilityState
import com.example.data.firebase.PackageAccessResolver
import com.example.data.firebase.PackageEntitlements
import com.example.data.firebase.RemoteCatalogItem
import com.example.data.firebase.RemoteExamCourseItem
import com.example.data.firebase.RemotePackageAdItem
import com.example.data.model.CourseEntity
import com.example.data.model.ExamCourseEntity
import com.example.data.model.ExamEntity
import com.example.data.model.VocabularyWordEntity
import com.example.ui.screens.resolvePackageTargetRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeCacheAndPackageAdTest {

    @Test
    fun computeSnapshotAggregatesCourseStatusesGroupsInNaturalOrderAndCourseSummaries() {
        val courses = listOf(
            CourseEntity(id = "c1", title = "GRE Master", description = ""),
            CourseEntity(id = "c2", title = "BCS Vocab", description = "")
        )
        val words = listOf(
            VocabularyWordEntity(id = "w1", word = "lucid", meaning = "clear", group = "10", status = "know", courseId = "c1", isReported = true),
            VocabularyWordEntity(id = "w2", word = "candid", meaning = "frank", group = "2", status = "almost_learned", courseId = "c1"),
            VocabularyWordEntity(id = "w3", word = "arcane", meaning = "secret", group = "1", status = "confusion", courseId = "c1"),
            VocabularyWordEntity(id = "w4", word = "terse", meaning = "brief", group = "1", status = "dont_know", courseId = "c1", isReported = true),
            VocabularyWordEntity(id = "w5", word = "vapid", meaning = "dull", group = "2", status = "unrated", courseId = "c1"),
            VocabularyWordEntity(id = "w6", word = "mitigate", meaning = "lessen", group = "1", status = "know", courseId = "c1"),
            // Words in another course shouldn't pollute active course counts, only c2 summary
            VocabularyWordEntity(id = "w7", word = "ephemeral", meaning = "short-lived", group = "1", status = "know", courseId = "c2"),
            VocabularyWordEntity(id = "w8", word = "pragmatic", meaning = "practical", group = "1", status = "unrated", courseId = "c2")
        )

        val snapshot = HomeStatsCalculator.computeSnapshot(
            courses = courses,
            words = words,
            activeCourseId = "c1",
            timestampMs = 1733300000000L
        )

        assertTrue(snapshot.hasSelectedCourse)
        assertEquals("c1", snapshot.activeCourseId)
        assertEquals("GRE Master", snapshot.activeCourseTitle)
        assertEquals(6, snapshot.totalWords)
        assertEquals(2, snapshot.knowCount)
        assertEquals(1, snapshot.almostLearnedCount)
        assertEquals(1, snapshot.confusionCount)
        assertEquals(1, snapshot.dontKnowCount)
        assertEquals(1, snapshot.unratedCount)
        assertEquals(2, snapshot.flaggedCount)

        // Groups must be ordered numerically: 1, 2, 10, preserving per-group tag counts
        assertEquals(listOf("1", "2", "10"), snapshot.groups.map { it.group })
        val grp1 = snapshot.groups[0]
        assertEquals(3, grp1.totalWords)
        assertEquals(1, grp1.knowCount)
        assertEquals(0, grp1.almostLearnedCount)
        assertEquals(1, grp1.confusionCount)
        assertEquals(1, grp1.dontKnowCount)
        assertEquals(0, grp1.unratedCount)
        assertEquals(33, grp1.percentage)

        val grp2 = snapshot.groups[1]
        assertEquals(2, grp2.totalWords)
        assertEquals(1, grp2.almostLearnedCount)
        assertEquals(1, grp2.unratedCount)

        assertEquals(1, snapshot.groups[2].totalWords)
        assertEquals(1, snapshot.groups[2].knowCount)
        assertEquals(100, snapshot.groups[2].percentage)

        // Course summaries cover all courses
        assertEquals(2, snapshot.courseSummaries.size)
        val c1Summary = snapshot.courseSummaries.first { it.id == "c1" }
        val c2Summary = snapshot.courseSummaries.first { it.id == "c2" }
        assertEquals(6, c1Summary.totalWords)
        assertEquals(2, c1Summary.knowCount)
        assertEquals(2, c2Summary.totalWords)
        assertEquals(1, c2Summary.knowCount)
        assertEquals(50, c2Summary.percentage)
    }

    @Test
    fun homeStatsSnapshotJsonRoundTripPreservesAllCountersGroupsAndSummaries() {
        val courses = listOf(CourseEntity(id = "c1", title = "IBA Vocab", description = ""))
        val words = listOf(
            VocabularyWordEntity(id = "w1", word = "aloof", meaning = "distant", group = "1", status = "know", courseId = "c1"),
            VocabularyWordEntity(id = "w2", word = "jesting", meaning = "joking", group = "2", status = "dont_know", courseId = "c1", isReported = true)
        )
        val original = HomeStatsCalculator.computeSnapshot(courses, words, "c1", timestampMs = 123456789L)
        val json = HomeStatsCalculator.toJson(original)
        val restored = HomeStatsCalculator.fromJson(json)

        assertNotNull(restored)
        assertEquals(original, restored)
    }

    @Test
    fun parsePackageAdItemSupportsAutoTemplateComboIdsAndPriceFormatting() {
        val data = mapOf(
            "title" to "47th BCS Complete Bundle",
            "subtitle" to "Full Prep + Live Tests",
            "badgeText" to "BEST VALUE",
            "bannerMode" to "template",
            "features" to listOf("Courses", "Question Bank", "Exams", "eBooks"),
            "courseIds" to listOf("cat_course_bcs", "cat_course_vocab"),
            "qbIds" to listOf("cat_qb_bcs"),
            "examCourseIds" to listOf("exam_bcs_47"),
            "examIds" to listOf("ex_1", "ex_2"),
            "price" to 499,
            "originalPrice" to 999,
            "accentColorHex" to "#4F46E5",
            "ctaLabel" to "Enroll Now",
            "actionUrl" to "https://example.com/?enroll=pkg_bcs_47",
            "displayOrder" to 1,
            "isActive" to true,
            "updatedAt" to 1733300000000L
        )

        val item = AdminCatalogParser.parsePackageAdItem("pkg_bcs_47", data)
        assertNotNull(item)
        assertEquals("pkg_bcs_47", item?.id)
        assertEquals("47th BCS Complete Bundle", item?.title)
        assertEquals("BEST VALUE", item?.badgeText)
        assertEquals("template", item?.bannerMode)
        assertFalse(item?.usesCustomImage == true)
        assertFalse(item?.isFreePackage == true)
        assertEquals(listOf("Courses", "Question Bank", "Exams", "eBooks"), item?.features)
        assertEquals(listOf("cat_course_bcs", "cat_course_vocab"), item?.courseIds)
        assertEquals(listOf("cat_qb_bcs"), item?.qbIds)
        assertEquals(listOf("exam_bcs_47"), item?.examCourseIds)
        assertEquals(listOf("ex_1", "ex_2"), item?.examIds)
        assertEquals("৳499", item?.priceText)
        assertEquals("৳999", item?.originalPriceText)
        assertEquals("Enroll Now", item?.ctaLabel)
        assertEquals("https://example.com/?enroll=pkg_bcs_47", item?.actionUrl)
        assertTrue(item?.isActive == true)
    }

    @Test
    fun parsePackageAdItemNormalizesGoogleDriveBannerImagesAndBooleanFeatures() {
        val data = mapOf(
            "title" to "IBA MBA Crash Course",
            "bannerMode" to "image",
            "imageUrl" to "https://drive.google.com/file/d/1AbCdEfGhIjKlMnOpQrStUvWxYz/view?usp=sharing",
            "includeCourses" to true,
            "includeQb" to true,
            "includeExams" to false,
            "priceText" to "৳750",
            "isActive" to true
        )

        val item = AdminCatalogParser.parsePackageAdItem("pkg_iba", data)
        assertNotNull(item)
        assertTrue(item?.usesCustomImage == true)
        assertEquals(
            "https://drive.google.com/uc?export=view&id=1AbCdEfGhIjKlMnOpQrStUvWxYz",
            item?.imageUrl
        )
        assertEquals(listOf("Courses", "Question Bank"), item?.features)
    }

    @Test
    fun packageAdsCacheRoundTripAndActiveVisibilityOrderingWorkAsExpected() {
        val activeLowOrder = RemotePackageAdItem(
            id = "pkg_2",
            title = "Second Offer",
            features = listOf("Question Bank"),
            qbIds = listOf("qb_2"),
            priceText = "৳299",
            displayOrder = 2,
            isActive = true
        )
        val activeTopOrder = RemotePackageAdItem(
            id = "pkg_1",
            title = "Top Offer",
            features = listOf("Courses", "Exams"),
            courseIds = listOf("course_1"),
            examCourseIds = listOf("exam_course_1"),
            priceText = "৳599",
            displayOrder = 1,
            isActive = true
        )
        val inactiveItem = RemotePackageAdItem(
            id = "pkg_hidden",
            title = "Hidden Offer",
            displayOrder = 0,
            isActive = false
        )

        val json = HomeStatsCalculator.packageAdsToJson(listOf(activeLowOrder, activeTopOrder, inactiveItem))
        val decoded = HomeStatsCalculator.packageAdsFromJson(json)
        assertEquals(3, decoded.size)
        assertEquals(listOf("course_1"), decoded.first { it.id == "pkg_1" }.courseIds)
        assertEquals(listOf("exam_course_1"), decoded.first { it.id == "pkg_1" }.examCourseIds)
        assertEquals(listOf("qb_2"), decoded.first { it.id == "pkg_2" }.qbIds)

        val state = AdminVisibilityState(hasPackagesLoaded = true, packageAds = decoded)
        assertEquals(listOf("pkg_1", "pkg_2"), state.activePackageAds.map { it.id })
    }

    @Test
    fun packageEntitlementsParsingCacheRoundTripAndAccessGatingWorkCorrectly() {
        val rawMap = mapOf(
            "activePackageIds" to listOf("pkg_bcs"),
            "unlockedCourseIds" to listOf("cat_c1"),
            "unlockedQbIds" to listOf("cat_qb1"),
            "unlockedExamCourseIds" to listOf("cat_ex1"),
            "unlockedExamIds" to listOf("paper_1"),
            "updatedAt" to 1733300100000L
        )
        val parsed = AdminCatalogParser.parsePackageEntitlements(rawMap)
        assertTrue(parsed.isPackageEnrolled("pkg_bcs"))
        assertEquals(setOf("cat_c1"), parsed.unlockedCourseIds)
        assertEquals(setOf("cat_qb1"), parsed.unlockedQbIds)
        assertEquals(setOf("cat_ex1"), parsed.unlockedExamCourseIds)
        assertEquals(setOf("paper_1"), parsed.unlockedExamIds)

        val roundTripped = HomeStatsCalculator.packageEntitlementsFromJson(
            HomeStatsCalculator.packageEntitlementsToJson(parsed)
        )
        assertEquals(parsed, roundTripped)

        // Package gating verification
        val paidPkg = RemotePackageAdItem(
            id = "pkg_paid",
            title = "IBA Paid Bundle",
            priceText = "৳799",
            actionUrl = "https://site.app/?enroll=pkg_paid",
            courseIds = listOf("cat_iba_vocab"),
            qbIds = listOf("cat_iba_qb"),
            examCourseIds = listOf("cat_iba_batch"),
            isActive = true
        )
        val freeCourse = RemoteCatalogItem(id = "cat_free_vocab", type = "course", title = "Free Vocab")
        val paidCourse = RemoteCatalogItem(id = "cat_iba_vocab", type = "course", title = "IBA Vocab")
        val paidQb = RemoteCatalogItem(id = "cat_iba_qb", type = "qb", title = "IBA QB")
        val paidExamCourse = RemoteExamCourseItem(id = "cat_iba_batch", title = "IBA Batch")

        val noAccess = PackageEntitlements()
        assertNull(PackageAccessResolver.findBlockingPackageForCourse(freeCourse, listOf(paidPkg), noAccess))
        assertEquals("pkg_paid", PackageAccessResolver.findBlockingPackageForCourse(paidCourse, listOf(paidPkg), noAccess)?.id)
        assertEquals("pkg_paid", PackageAccessResolver.findBlockingPackageForQb(paidQb, listOf(paidPkg), noAccess)?.id)
        assertEquals("pkg_paid", PackageAccessResolver.findBlockingPackageForExamCourse(paidExamCourse, listOf(paidPkg), noAccess)?.id)

        // Once activePackageIds contains pkg_paid, all combo items unlock automatically
        val unlockedViaPackage = PackageEntitlements(activePackageIds = setOf("pkg_paid"))
        assertNull(PackageAccessResolver.findBlockingPackageForCourse(paidCourse, listOf(paidPkg), unlockedViaPackage))
        assertNull(PackageAccessResolver.findBlockingPackageForQb(paidQb, listOf(paidPkg), unlockedViaPackage))
        assertNull(PackageAccessResolver.findBlockingPackageForExamCourse(paidExamCourse, listOf(paidPkg), unlockedViaPackage))
    }

    @Test
    fun resolvePackageTargetRouteMapsAdminFriendlyKeywordsToAppRoutes() {
        assertEquals("courses", resolvePackageTargetRoute("courses"))
        assertEquals("exam", resolvePackageTargetRoute("Exams"))
        assertEquals("question_bank", resolvePackageTargetRoute("qb"))
        assertEquals("books", resolvePackageTargetRoute("eBooks"))
        assertEquals("article_reader", resolvePackageTargetRoute("articles"))
        assertEquals("confusion_set", resolvePackageTargetRoute("confusion"))
        assertNull(resolvePackageTargetRoute("https://example.com"))
    }

    @Test
    fun parseCatalogItemExtractsQbLinkedBookIdsAndTitles() {
        val qbDoc = mapOf(
            "type" to "qb",
            "title" to "47th BCS Preliminary QB",
            "linkedBookIds" to listOf("book_1", "book_2"),
            "linkedBookTitles" to listOf("Bangladesh Affairs", "Bangla Literature"),
            "isActive" to true
        )
        val parsed = AdminCatalogParser.parseCatalogItem("qb_47", qbDoc)
        assertNotNull(parsed)
        assertEquals("qb", parsed?.type)
        assertEquals(listOf("book_1", "book_2"), parsed?.linkedBookIds)
        assertEquals(listOf("Bangladesh Affairs", "Bangla Literature"), parsed?.linkedBookTitles)
    }

    @Test
    fun parseExamCourseItemExtractsExamCountFromFieldOrParsedJson() {
        val explicitCountDoc = mapOf(
            "title" to "BCS Model Test Batch",
            "examCount" to 12,
            "isActive" to true
        )
        val parsedExplicit = AdminCatalogParser.parseExamCourseItem("ec_1", explicitCountDoc)
        assertEquals(12, parsedExplicit?.examCount)

        val jsonFallbackDoc = mapOf(
            "title" to "IBA Mock Batch",
            "parsedJson" to """[{"title":"Mock 1"},{"title":"Mock 2"},{"title":"Mock 3"}]""",
            "isActive" to true
        )
        val parsedFallback = AdminCatalogParser.parseExamCourseItem("ec_2", jsonFallbackDoc)
        assertEquals(3, parsedFallback?.examCount)
    }

    @Test
    fun resolvePackageBreakdownCountsModulesTotalExamsAndOnlyExamCourseNames() {
        val pkg = RemotePackageAdItem(
            id = "pkg_combo",
            title = "Complete Prep",
            priceText = "৳999",
            courseIds = listOf("c_gre", "c_bcs", "c_ielts"),
            qbIds = listOf("qb_1", "qb_2"),
            examCourseIds = listOf("ec_bcs", "ec_bank"),
            isActive = true
        )
        val activeCourses = listOf(
            RemoteCatalogItem(id = "c_gre", type = "course", title = "GRE Master"),
            RemoteCatalogItem(id = "c_bcs", type = "course", title = "BCS Vocab"),
            RemoteCatalogItem(id = "c_ielts", type = "course", title = "IELTS Core")
        )
        val activeQbs = listOf(
            RemoteCatalogItem(id = "qb_1", type = "qb", title = "BCS Bank"),
            RemoteCatalogItem(id = "qb_2", type = "qb", title = "IBA Bank")
        )
        val activeExamCourses = listOf(
            RemoteExamCourseItem(id = "ec_bcs", title = "47th BCS Live Batch", examCount = 10),
            RemoteExamCourseItem(id = "ec_bank", title = "Bank Job Batch", examCount = 7)
        )

        val breakdown = PackageAccessResolver.resolvePackageBreakdown(
            pkg = pkg,
            activeCourses = activeCourses,
            activeQbFiles = activeQbs,
            activeExamCourses = activeExamCourses
        )

        assertEquals(3, breakdown.courseCount)
        assertEquals(2, breakdown.qbCount)
        assertEquals(2, breakdown.examCourseCount)
        assertEquals(17, breakdown.totalExamCount)
        assertEquals(listOf("GRE Master", "BCS Vocab", "IELTS Core"), breakdown.courseNames)
        assertEquals(listOf("BCS Bank", "IBA Bank"), breakdown.qbNames)
        assertEquals(listOf("47th BCS Live Batch", "Bank Job Batch"), breakdown.examCourseNames)
        assertEquals(listOf("3 Courses", "2 Question banks", "17 Exams"), breakdown.summaryPills())
    }

    @Test
    fun strictFreePackageAndPurchasedPackageGatingHidesUnpurchasedContent() {
        val freePkg = RemotePackageAdItem(
            id = "pkg_free",
            title = "Starter Free Pack",
            priceText = "Free",
            courseIds = listOf("c_free"),
            qbIds = listOf("qb_free"),
            examCourseIds = listOf("ec_free"),
            isActive = true
        )
        val paidPkg = RemotePackageAdItem(
            id = "pkg_paid",
            title = "Premium Pack",
            priceText = "৳499",
            courseIds = listOf("c_paid"),
            qbIds = listOf("qb_paid"),
            examCourseIds = listOf("ec_paid"),
            isActive = true
        )
        val freeCourse = RemoteCatalogItem(id = "c_free", type = "course", title = "Starter Vocab")
        val paidCourse = RemoteCatalogItem(id = "c_paid", type = "course", title = "Pro Vocab")
        val unbundledCourse = RemoteCatalogItem(id = "c_unbundled", type = "course", title = "Hidden Vocab")

        val freeQb = RemoteCatalogItem(id = "qb_free", type = "qb", title = "Starter QB")
        val paidQb = RemoteCatalogItem(id = "qb_paid", type = "qb", title = "Pro QB")

        val freeExamCourse = RemoteExamCourseItem(id = "ec_free", title = "Starter Exam Batch", examCount = 2)
        val paidExamCourse = RemoteExamCourseItem(id = "ec_paid", title = "Pro Exam Batch", examCount = 15)

        val localFreeCourse = CourseEntity(id = "course_c_free", title = "Starter Vocab", description = "")
        val localPaidCourse = CourseEntity(id = "course_c_paid", title = "Pro Vocab", description = "")
        val localFreeExam = ExamCourseEntity(id = "ec_free", title = "Starter Exam Batch", isEnrolled = true)
        val localPaidExam = ExamCourseEntity(id = "ec_paid", title = "Pro Exam Batch", isEnrolled = true)

        val state = AdminVisibilityState(
            isAuthenticated = true,
            hasContentCatalogLoaded = true,
            hasExamCatalogLoaded = true,
            hasPackagesLoaded = true,
            contentCatalog = listOf(freeCourse, paidCourse, unbundledCourse, freeQb, paidQb),
            examCourseCatalog = listOf(freeExamCourse, paidExamCourse),
            packageAds = listOf(freePkg, paidPkg)
        )

        // New user with zero purchased entitlements: sees ONLY Free package items
        val newUserAccessible = PackageAccessResolver.collectAccessibleKeys(listOf(freePkg, paidPkg), PackageEntitlements())
        assertTrue(PackageAccessResolver.isCourseCatalogItemAccessible(freeCourse, newUserAccessible))
        assertFalse(PackageAccessResolver.isCourseCatalogItemAccessible(paidCourse, newUserAccessible))
        assertFalse(PackageAccessResolver.isCourseCatalogItemAccessible(unbundledCourse, newUserAccessible))

        assertTrue(PackageAccessResolver.isQbCatalogItemAccessible(freeQb, newUserAccessible))
        assertFalse(PackageAccessResolver.isQbCatalogItemAccessible(paidQb, newUserAccessible))

        assertTrue(PackageAccessResolver.isExamCourseCatalogItemAccessible(freeExamCourse, newUserAccessible))
        assertFalse(PackageAccessResolver.isExamCourseCatalogItemAccessible(paidExamCourse, newUserAccessible))

        assertTrue(PackageAccessResolver.isLocalCourseAccessible(localFreeCourse, null, state, newUserAccessible))
        assertFalse(PackageAccessResolver.isLocalCourseAccessible(localPaidCourse, null, state, newUserAccessible))
        val freeExamEntity = ExamEntity(id = "e1", courseId = "ec_free", title = "Demo 1", status = "Running", questionCount = 10, durationMinutes = 10)
        assertTrue(PackageAccessResolver.isLocalExamCourseAccessible(localFreeExam, null, state, newUserAccessible, listOf(freeExamEntity)))
        assertFalse(PackageAccessResolver.isLocalExamCourseAccessible(localPaidExam, null, state, newUserAccessible))
        assertTrue(PackageAccessResolver.isExamEntityAccessible(freeExamEntity, localFreeExam, null, state, newUserAccessible))
        assertFalse(PackageAccessResolver.isExamEntityAccessible(ExamEntity(id = "e2", courseId = "ec_paid", title = "Paid Demo", status = "Running", questionCount = 10, durationMinutes = 10), localPaidExam, null, state, newUserAccessible))

        // After purchasing Premium Pack: both Free and Premium unlock, unbundled stays hidden
        val purchasedAccessible = PackageAccessResolver.collectAccessibleKeys(
            listOf(freePkg, paidPkg),
            PackageEntitlements(activePackageIds = setOf("pkg_paid"))
        )
        assertTrue(PackageAccessResolver.isCourseCatalogItemAccessible(freeCourse, purchasedAccessible))
        assertTrue(PackageAccessResolver.isCourseCatalogItemAccessible(paidCourse, purchasedAccessible))
        assertFalse(PackageAccessResolver.isCourseCatalogItemAccessible(unbundledCourse, purchasedAccessible))
        assertTrue(PackageAccessResolver.isQbCatalogItemAccessible(paidQb, purchasedAccessible))
        assertTrue(PackageAccessResolver.isExamCourseCatalogItemAccessible(paidExamCourse, purchasedAccessible))
        assertTrue(PackageAccessResolver.isLocalCourseAccessible(localPaidCourse, null, state, purchasedAccessible))
        assertTrue(PackageAccessResolver.isLocalExamCourseAccessible(localPaidExam, null, state, purchasedAccessible))
    }

    @Test
    fun freePackagePriceDetectionHandlesAllFreeVariantsAndPaidPrices() {
        val freePrices = listOf("free", "Free", "Free Access", "ফ্রি", "0", "0.0", "0.00", "৳0", "৳ 0", "$0", "BDT 0", "0 tk")
        freePrices.forEach { price ->
            val pkg = RemotePackageAdItem(id = "p1", title = "Starter", priceText = price)
            assertTrue("Expected '$price' to be treated as free package", pkg.isFreePackage)
        }
        val explicitFree = listOf("Free", "Free Access", "ফ্রি", "0", "0.0", "0.00", "৳0", "৳ 0", "BDT 0", "0 tk")
        explicitFree.forEach { price ->
            val pkg = RemotePackageAdItem(id = "p2", title = "Explicit", priceText = price)
            assertTrue("Expected '$price' to be explicitly free", pkg.isExplicitlyFreePrice)
        }
        val blankPricePkg = RemotePackageAdItem(id = "p_empty", title = "No Price", priceText = "")
        assertFalse("Blank priceText must NOT be treated as free", blankPricePkg.isFreePackage)
        assertFalse(blankPricePkg.isExplicitlyFreePrice)

        val paidPrices = listOf("৳499", "499", "100 tk", "$9.99", "BDT 250")
        paidPrices.forEach { price ->
            val pkg = RemotePackageAdItem(id = "p_paid", title = "Paid", priceText = price)
            assertFalse("Expected '$price' to be paid", pkg.isFreePackage)
            assertFalse("Expected '$price' not to be explicitly free", pkg.isExplicitlyFreePrice)
        }
    }

    @Test
    fun extractBundleItemsAndParsePackageEntitlementsPreserveAllMultiKeyFields() {
        val pkgData = mapOf(
            "title" to "47th BCS Combo",
            "priceText" to "Free Access",
            "bundleItems" to listOf(
                mapOf(
                    "id" to "cat_course_vocab",
                    "type" to "course",
                    "title" to "GRE Master Vocab",
                    "courseKey" to "GRE Master Vocab",
                    "driveFileId" to "drive_course_abc123"
                ),
                mapOf(
                    "id" to "cat_qb_bcs",
                    "type" to "qb",
                    "title" to "BCS QB",
                    "driveFileId" to "drive_qb_xyz789"
                ),
                mapOf(
                    "id" to "exam_course_bcs_47",
                    "type" to "exam_course",
                    "title" to "BCS 47 Live"
                ),
                mapOf(
                    "id" to "paper_live_1",
                    "type" to "exam",
                    "title" to "Model Test 1"
                )
            ),
            "isActive" to true
        )

        val pkg = AdminCatalogParser.parsePackageAdItem("pkg_combo_47", pkgData)
        assertNotNull(pkg)
        assertTrue(pkg?.isFreePackage == true)
        assertTrue(pkg?.isExplicitlyFreePrice == true)
        assertEquals(4, pkg?.bundleItems?.size)
        assertEquals(listOf("cat_course_vocab"), pkg?.courseIds)
        assertEquals(listOf("cat_qb_bcs"), pkg?.qbIds)
        assertEquals(listOf("exam_course_bcs_47"), pkg?.examCourseIds)
        assertEquals(listOf("paper_live_1"), pkg?.examIds)

        val entitlementMap = mapOf(
            "activePackageIds" to listOf("pkg_combo_47"),
            "unlockedCourseIds" to listOf("cat_course_vocab"),
            "unlockedCourseKeys" to listOf("GRE Master Vocab"),
            "unlockedCourseDriveFileIds" to listOf("drive_course_abc123"),
            "unlockedQbIds" to listOf("cat_qb_bcs"),
            "unlockedQbDriveFileIds" to listOf("drive_qb_xyz789"),
            "unlockedExamCourseIds" to listOf("exam_course_bcs_47"),
            "unlockedExamIds" to listOf("paper_live_1"),
            "updatedAt" to 1733400000000L
        )
        val parsed = AdminCatalogParser.parsePackageEntitlements(entitlementMap)
        assertEquals(setOf("gre_master_vocab"), parsed.unlockedCourseKeys)
        assertEquals(setOf("drive_course_abc123"), parsed.unlockedCourseDriveFileIds)
        assertEquals(setOf("drive_qb_xyz789"), parsed.unlockedQbDriveFileIds)
    }

    @Test
    fun cacheRoundTripPreservesBundleItemsAndAllExtendedEntitlementSets() {
        val pkg = RemotePackageAdItem(
            id = "pkg_bundle",
            title = "Bundle With Metadata",
            priceText = "Free",
            courseIds = listOf("c1"),
            qbIds = listOf("qb1"),
            examCourseIds = listOf("ec1"),
            examIds = listOf("ex1"),
            bundleItems = listOf(
                com.example.data.firebase.PackageBundleItem(
                    id = "c1",
                    type = "course",
                    courseId = "c1",
                    title = "Vocab Pro",
                    name = "Vocab Pro",
                    courseKey = "vocab_pro",
                    driveFileId = "drv_c1"
                ),
                com.example.data.firebase.PackageBundleItem(
                    id = "qb1",
                    type = "qb",
                    courseId = "qb1",
                    title = "QB Pro",
                    name = "QB Pro",
                    driveFileId = "drv_qb1"
                )
            )
        )
        val decodedPkgs = HomeStatsCalculator.packageAdsFromJson(
            HomeStatsCalculator.packageAdsToJson(listOf(pkg))
        )
        assertEquals(1, decodedPkgs.size)
        assertEquals(2, decodedPkgs[0].bundleItems.size)
        assertEquals("drv_c1", decodedPkgs[0].bundleItems[0].driveFileId)
        assertEquals("vocab_pro", decodedPkgs[0].bundleItems[0].courseKey)

        val ent = PackageEntitlements(
            activePackageIds = setOf("pkg_bundle"),
            unlockedCourseIds = setOf("c1"),
            unlockedCourseKeys = setOf("vocab_pro"),
            unlockedCourseDriveFileIds = setOf("drv_c1"),
            unlockedQbIds = setOf("qb1"),
            unlockedQbDriveFileIds = setOf("drv_qb1"),
            unlockedExamCourseIds = setOf("ec1"),
            unlockedExamIds = setOf("ex1"),
            directEnrolledCourseIds = setOf("direct_c2"),
            directEnrolledExamCourseIds = setOf("direct_ec2"),
            updatedAt = 1733500000000L
        )
        val decodedEnt = HomeStatsCalculator.packageEntitlementsFromJson(
            HomeStatsCalculator.packageEntitlementsToJson(ent)
        )
        assertEquals(ent, decodedEnt)
    }

    @Test
    fun multiKeyPackageAccessResolverUnlocksByDriveFileIdCourseKeyAndDirectEnrollments() {
        val pkg = RemotePackageAdItem(
            id = "pkg_multi",
            title = "Multi Key Pack",
            priceText = "৳499",
            bundleItems = listOf(
                com.example.data.firebase.PackageBundleItem(
                    id = "orig_course_id",
                    type = "course",
                    title = "Word Smart I",
                    courseKey = "Word Smart I",
                    driveFileId = "drv_word_smart"
                ),
                com.example.data.firebase.PackageBundleItem(
                    id = "orig_qb_id",
                    type = "qb",
                    title = "Analytical QB",
                    driveFileId = "drv_analytical_qb"
                )
            ),
            isActive = true
        )

        val expanded = PackageAccessResolver.expandEntitlementsWithPackages(
            base = PackageEntitlements(activePackageIds = setOf("pkg_multi")),
            packages = listOf(pkg)
        )
        assertTrue("drv_word_smart" in expanded.unlockedCourseDriveFileIds)
        assertTrue("word_smart_i" in expanded.unlockedCourseKeys)
        assertTrue("drv_analytical_qb" in expanded.unlockedQbDriveFileIds)

        val renamedCourseSameDrive = RemoteCatalogItem(
            id = "new_catalog_id_99",
            type = "course",
            title = "Completely Renamed Vocab",
            driveFileId = "drv_word_smart"
        )
        val courseMatchedByKey = RemoteCatalogItem(
            id = "another_id_100",
            type = "course",
            title = "Word Smart I"
        )
        val directEnrolledCourse = RemoteCatalogItem(
            id = "direct_c_55",
            type = "course",
            title = "Direct User Course"
        )
        val qbMatchedByDrive = RemoteCatalogItem(
            id = "renamed_qb_id",
            type = "qb",
            title = "Renamed QB",
            driveFileId = "drv_analytical_qb"
        )
        val examMatchedByExcelId = RemoteExamCourseItem(
            id = "cat_exam_doc",
            title = "Direct Exam Batch",
            excelCourseId = "direct_ec_77"
        )
        val examMatchedBySinglePaper = RemoteExamCourseItem(
            id = "cat_exam_single",
            title = "Single Exam Batch"
        )
        val localCourseForSingleExam = ExamCourseEntity(id = "cat_exam_single", title = "Single Exam Batch")
        val unlockedSingleExam = ExamEntity(
            id = "single_paper_1",
            courseId = "cat_exam_single",
            title = "Paper 1",
            status = "Running",
            questionCount = 20,
            durationMinutes = 20
        )

        val entitlements = expanded.mergeWith(
            PackageEntitlements(
                directEnrolledCourseIds = setOf("direct_c_55"),
                directEnrolledExamCourseIds = setOf("direct_ec_77"),
                unlockedExamIds = setOf("single_paper_1")
            )
        )
        val accessible = PackageAccessResolver.collectAccessibleKeys(listOf(pkg), entitlements)

        assertTrue(PackageAccessResolver.isCourseCatalogItemAccessible(renamedCourseSameDrive, accessible))
        assertTrue(PackageAccessResolver.isCourseCatalogItemAccessible(courseMatchedByKey, accessible))
        assertTrue(PackageAccessResolver.isCourseCatalogItemAccessible(directEnrolledCourse, accessible))
        assertTrue(PackageAccessResolver.isQbCatalogItemAccessible(qbMatchedByDrive, accessible))
        assertTrue(PackageAccessResolver.isExamCourseCatalogItemAccessible(examMatchedByExcelId, accessible))
        assertTrue(
            PackageAccessResolver.isExamCourseCatalogItemAccessible(
                item = examMatchedBySinglePaper,
                accessible = accessible,
                localCourses = listOf(localCourseForSingleExam),
                localExams = listOf(unlockedSingleExam)
            )
        )
    }

    @Test
    fun dominantTagSelectsHighestCountTagWhileHeightUsesKnowPercentage() {
        val mostlyDontKnow = com.example.data.cache.HomeGroupStat(
            group = "1",
            displayName = "Group 1",
            shortLabel = "G1",
            totalWords = 20,
            knowCount = 4,
            almostLearnedCount = 2,
            confusionCount = 1,
            dontKnowCount = 10,
            unratedCount = 3
        )
        assertEquals(20, mostlyDontKnow.percentage)
        assertEquals(0.20f, mostlyDontKnow.progress, 0.001f)
        assertEquals("dont_know", mostlyDontKnow.dominantTag())

        val mostlyAlmost = mostlyDontKnow.copy(almostLearnedCount = 12, dontKnowCount = 2)
        assertEquals("almost_learned", mostlyAlmost.dominantTag())

        val mostlyConfusion = mostlyDontKnow.copy(confusionCount = 14, dontKnowCount = 1)
        assertEquals("confusion", mostlyConfusion.dominantTag())

        val mostlyKnow = mostlyDontKnow.copy(knowCount = 15, dontKnowCount = 2)
        assertEquals(75, mostlyKnow.percentage)
        assertEquals("know", mostlyKnow.dominantTag())

        val emptyGroup = com.example.data.cache.HomeGroupStat(
            group = "2",
            displayName = "Group 2",
            shortLabel = "G2",
            totalWords = 0,
            knowCount = 0
        )
        assertEquals(0, emptyGroup.percentage)
        assertEquals("unrated", emptyGroup.dominantTag())
    }

    @Test
    fun filterVisibleCoursesDeduplicatesZeroWordGhostsAndHidesInaccessibleBackupCourses() {
        val cPrevFull = CourseEntity(id = "cat_c_prev", title = "Previous year exam vocabulary")
        val cPrevZero = CourseEntity(id = "course_prev_zero", title = "Previous year exam vocabulary")
        val cIdiomFull = CourseEntity(id = "cat_c_idiom", title = "Idiom_and_phrases")
        val cIdiomZero = CourseEntity(id = "c_idiom_zero", title = "Idiom_and_phrases")
        val cBackupInaccessible = CourseEntity(id = "bank_bcs_gre", title = "Bank-BCS-GRE")

        val remotePrev = RemoteCatalogItem(id = "prev_id", type = "course", title = "Previous year exam vocabulary", isActive = true)
        val remoteIdiom = RemoteCatalogItem(id = "idiom_id", type = "course", title = "Idiom_and_phrases", isActive = true)
        val remotePaid = RemoteCatalogItem(id = "paid_id", type = "course", title = "Bank-BCS-GRE", isActive = true)

        val freePkg = RemotePackageAdItem(
            id = "pkg_free",
            title = "Free Starter",
            priceText = "Free",
            courseIds = listOf("prev_id", "idiom_id"),
            isActive = true
        )
        val paidPkgNoPriceLeak = RemotePackageAdItem(
            id = "pkg_paid_blank",
            title = "Premium Pack",
            priceText = "",
            courseIds = listOf("paid_id"),
            isActive = true
        )

        val state = AdminVisibilityState(
            isAuthenticated = true,
            hasContentCatalogLoaded = true,
            hasPackagesLoaded = true,
            contentCatalog = listOf(remotePrev, remoteIdiom, remotePaid),
            packageAds = listOf(freePkg, paidPkgNoPriceLeak)
        )

        val accessible = PackageAccessResolver.collectAccessibleKeys(state.packageAds, PackageEntitlements())
        val allLocal = listOf(cPrevZero, cPrevFull, cIdiomZero, cIdiomFull, cBackupInaccessible)
        val entitled = allLocal.filter { course ->
            PackageAccessResolver.isLocalCourseAccessible(course, null, state, accessible)
        }
        assertFalse("Unentitled backup course Bank-BCS-GRE must stay hidden", entitled.any { it.id == "bank_bcs_gre" })

        val visible = com.example.data.firebase.AdminVisibilityFilter.filterVisibleCourses(
            localCourses = entitled,
            state = state,
            wordCountsByCourseId = mapOf(
                "cat_c_prev" to 1207,
                "course_prev_zero" to 0,
                "cat_c_idiom" to 626,
                "c_idiom_zero" to 0,
                "bank_bcs_gre" to 1108
            ),
            progressScoresByCourseId = mapOf(
                "cat_c_prev" to 200,
                "course_prev_zero" to 0,
                "cat_c_idiom" to 136,
                "c_idiom_zero" to 0
            )
        )

        assertEquals(2, visible.size)
        assertEquals(setOf("cat_c_prev", "cat_c_idiom"), visible.map { it.id }.toSet())
    }

    @Test
    fun partialExamEntitlementUnlocksOnlyGrantedExamNotSiblings() {
        val ec = ExamCourseEntity(id = "ec_bcs", title = "BCS Model Batch", isEnrolled = true)
        val examGranted = ExamEntity(
            id = "ex_1",
            courseId = "ec_bcs",
            title = "Model Test 1",
            status = "Running",
            questionCount = 20,
            durationMinutes = 20
        )
        val examSiblingLocked = ExamEntity(
            id = "ex_2",
            courseId = "ec_bcs",
            title = "Model Test 2",
            status = "Running",
            questionCount = 20,
            durationMinutes = 20
        )
        val remoteBatch = RemoteExamCourseItem(id = "ec_bcs", title = "BCS Model Batch", isActive = true)
        val state = AdminVisibilityState(
            isAuthenticated = true,
            hasExamCatalogLoaded = true,
            hasPackagesLoaded = true,
            examCourseCatalog = listOf(remoteBatch)
        )

        val accessible = PackageAccessResolver.collectAccessibleKeys(
            packages = emptyList(),
            entitlements = PackageEntitlements(unlockedExamIds = setOf("ex_1"))
        )

        assertTrue(PackageAccessResolver.isExamEntityAccessible(examGranted, ec, null, state, accessible))
        assertFalse("Sibling exam in the same batch must remain locked", PackageAccessResolver.isExamEntityAccessible(examSiblingLocked, ec, null, state, accessible))
    }

    @Test
    fun parseApprovedPackageEnrollmentDocRespectsApprovalStatusesAndGmailBundles() {
        val pendingDoc = mapOf(
            "packageId" to "pkg_paid_1",
            "status" to "pending",
            "userEmailLower" to "student@gmail.com",
            "unlockedCourseIds" to listOf("c_paid")
        )
        assertNull(AdminCatalogParser.parseApprovedPackageEnrollmentDoc("enroll_1", pendingDoc))

        val rejectedDoc = mapOf(
            "packageId" to "pkg_paid_1",
            "status" to "rejected",
            "unlockedCourseIds" to listOf("c_paid")
        )
        assertNull(AdminCatalogParser.parseApprovedPackageEnrollmentDoc("enroll_2", rejectedDoc))

        val approvedDoc = mapOf(
            "packageId" to "pkg_paid_1",
            "status" to "approved",
            "userEmailLower" to "student@gmail.com",
            "unlockedCourseIds" to listOf("c_paid"),
            "unlockedQbIds" to listOf("qb_paid"),
            "unlockedExamCourseIds" to listOf("ec_paid"),
            "isActive" to true
        )
        val parsed = AdminCatalogParser.parseApprovedPackageEnrollmentDoc("enroll_3", approvedDoc)
        assertNotNull(parsed)
        assertTrue("pkg_paid_1" in parsed!!.activePackageIds)
        assertTrue("c_paid" in parsed.unlockedCourseIds)
        assertTrue("qb_paid" in parsed.unlockedQbIds)
        assertTrue("ec_paid" in parsed.unlockedExamCourseIds)
    }
}


