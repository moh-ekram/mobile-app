package com.example.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CompareArrows
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.cache.HomeStatsCalculator
import com.example.data.cache.HomeStatsSnapshot
import com.example.data.firebase.PackageBundleBreakdown
import com.example.data.firebase.PackageEntitlements
import com.example.data.firebase.RemotePackageAdItem
import com.example.data.model.CourseEntity
import com.example.data.model.UserSession
import com.example.data.model.VocabularyWordEntity
import com.example.ui.theme.*

@Composable
fun HomeScreen(
    user: UserSession?,
    words: List<VocabularyWordEntity>,
    courses: List<CourseEntity> = emptyList(),
    activeCourseId: String = "course_default",
    homeStats: HomeStatsSnapshot? = null,
    packageAds: List<RemotePackageAdItem> = emptyList(),
    packageEntitlements: PackageEntitlements = PackageEntitlements(),
    packageBreakdowns: Map<String, PackageBundleBreakdown> = emptyMap(),
    activatingPackageIds: Set<String> = emptySet(),
    onActivateFreePackage: (RemotePackageAdItem) -> Unit = {},
    onOpenPaidPackageCheckout: (RemotePackageAdItem) -> Unit = {},
    onSelectCourse: (String) -> Unit = {},
    onCreateCourseClick: () -> Unit = {},
    onNavigate: (String) -> Unit,
    onSelectGroup: (String?) -> Unit,
    onSelectStatus: (String) -> Unit = {},
    onSelectFlagged: () -> Unit = {},
    onRefreshWidget: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    LaunchedEffect(Unit) {
        onRefreshWidget()
    }

    val fallbackStats = remember(courses, words, activeCourseId, homeStats == null) {
        if (homeStats == null) {
            HomeStatsCalculator.computeSnapshot(courses, words, activeCourseId)
        } else {
            null
        }
    }
    val stats = homeStats ?: fallbackStats ?: HomeStatsSnapshot()

    val resolvedActiveCourseId = stats.activeCourseId.ifBlank { activeCourseId }
    val courseSummaries = stats.courseSummaries
    val hasAnyCourse = courseSummaries.isNotEmpty() || courses.isNotEmpty()
    val activeCourseTitle = stats.activeCourseTitle.ifBlank {
        courses.find { it.id == resolvedActiveCourseId }?.title ?: courses.firstOrNull()?.title ?: ""
    }
    val hasSelectedCourse = stats.hasSelectedCourse || activeCourseTitle.isNotBlank()

    // Animate deltas smoothly without resetting to 0 when instant cached stats are already shown
    val animSpecInt = tween<Int>(durationMillis = 450, easing = FastOutSlowInEasing)
    val animSpecFloat = tween<Float>(durationMillis = 450, easing = FastOutSlowInEasing)

    val animatedKnowCount by animateIntAsState(stats.knowCount, animSpecInt, label = "know_count_anim")
    val animatedAlmostLearnedCount by animateIntAsState(stats.almostLearnedCount, animSpecInt, label = "almost_learned_count_anim")
    val animatedConfusionCount by animateIntAsState(stats.confusionCount, animSpecInt, label = "confusion_count_anim")
    val animatedDontKnowCount by animateIntAsState(stats.dontKnowCount, animSpecInt, label = "dont_know_count_anim")
    val animatedUnratedCount by animateIntAsState(stats.unratedCount, animSpecInt, label = "unrated_count_anim")

    val animatedKnowPercent by animateIntAsState(stats.knowPercent, animSpecInt, label = "know_percent_anim")
    val animatedAlmostLearnedPercent by animateIntAsState(stats.almostLearnedPercent, animSpecInt, label = "almost_learned_percent_anim")
    val animatedConfusionPercent by animateIntAsState(stats.confusionPercent, animSpecInt, label = "confusion_percent_anim")
    val animatedDontKnowPercent by animateIntAsState(stats.dontKnowPercent, animSpecInt, label = "dont_know_percent_anim")
    val animatedUnratedPercent by animateIntAsState(stats.unratedPercent, animSpecInt, label = "unrated_percent_anim")

    val animatedKnowProgress by animateFloatAsState(stats.knowProgress, animSpecFloat, label = "know_progress_anim")
    val animatedAlmostLearnedProgress by animateFloatAsState(stats.almostLearnedProgress, animSpecFloat, label = "almost_learned_progress_anim")
    val animatedConfusionProgress by animateFloatAsState(stats.confusionProgress, animSpecFloat, label = "confusion_progress_anim")
    val animatedDontKnowProgress by animateFloatAsState(stats.dontKnowProgress, animSpecFloat, label = "dont_know_progress_anim")
    val animatedUnratedProgress by animateFloatAsState(stats.unratedProgress, animSpecFloat, label = "unrated_progress_anim")

    val palette = LocalAppPalette.current
    var showCourseDialog by remember { mutableStateOf(false) }

    if (showCourseDialog) {
        AlertDialog(
            onDismissRequest = { showCourseDialog = false },
            shape = RoundedCornerShape(20.dp),
            containerColor = palette.surface,
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Select Course",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary
                    )
                    IconButton(
                        onClick = { showCourseDialog = false },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = palette.textMuted)
                    }
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!hasAnyCourse) {
                        Text(
                            text = "No courses enrolled yet. Browse active Admin courses below.",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 13.sp,
                            color = palette.textMuted
                        )
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            items(courseSummaries, key = { "course_${it.id}" }) { courseSummary ->
                                val isSelected = courseSummary.id == resolvedActiveCourseId
                                Surface(
                                    onClick = {
                                        onSelectCourse(courseSummary.id)
                                        showCourseDialog = false
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isSelected) {
                                        IndigoPrimary.copy(alpha = if (palette.isDark) 0.22f else 0.1f)
                                    } else {
                                        palette.background
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = courseSummary.title,
                                                fontFamily = PoppinsFontFamily,
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (isSelected) IndigoPrimary else palette.textPrimary
                                            )
                                            Text(
                                                text = "${courseSummary.knowCount} / ${courseSummary.totalWords} words (${courseSummary.percentage}%)",
                                                fontFamily = PoppinsFontFamily,
                                                fontSize = 11.sp,
                                                color = palette.textMuted
                                            )
                                        }
                                        RadioButton(
                                            selected = isSelected,
                                            onClick = {
                                                onSelectCourse(courseSummary.id)
                                                showCourseDialog = false
                                            },
                                            colors = RadioButtonDefaults.colors(selectedColor = IndigoPrimary)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    FilledTonalButton(
                        onClick = {
                            showCourseDialog = false
                            onCreateCourseClick()
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = IndigoPrimary.copy(alpha = if (palette.isDark) 0.22f else 0.10f),
                            contentColor = IndigoPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp), tint = IndigoPrimary)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Browse Courses",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = IndigoPrimary
                        )
                    }
                }
            },
            confirmButton = {}
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Active Course Card (renders immediately from mobile cache on frame 1)
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = palette.surface,
                shadowElevation = if (palette.isDark) 0.dp else 0.5.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showCourseDialog = true }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(IndigoPrimary.copy(alpha = if (palette.isDark) 0.22f else 0.10f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.School,
                                    contentDescription = "Course",
                                    tint = IndigoPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (hasSelectedCourse) activeCourseTitle else "No Course Selected",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (hasSelectedCourse) "${stats.totalWords} words" else "Tap to browse active courses",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 11.5.sp,
                                    color = palette.textMuted
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(IndigoPrimary, IndigoSecondary)
                                )
                            )
                            .clickable {
                                if (!hasAnyCourse) {
                                    onNavigate("courses")
                                } else {
                                    showCourseDialog = true
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                if (!hasAnyCourse) Icons.Outlined.CloudDownload else Icons.Outlined.Folder,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (!hasAnyCourse) "Browse Courses" else "Select Course",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }

        // 5 Progress Rings
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatCircle(
                    title = "Know",
                    count = animatedKnowCount,
                    percentage = animatedKnowPercent,
                    progress = animatedKnowProgress,
                    strokeColor = EmeraldSuccess,
                    textColor = EmeraldSuccess,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectStatus("know") }
                )
                StatCircle(
                    title = "Almost",
                    count = animatedAlmostLearnedCount,
                    percentage = animatedAlmostLearnedPercent,
                    progress = animatedAlmostLearnedProgress,
                    strokeColor = TealAlmost,
                    textColor = TealAlmost,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectStatus("almost_learned") }
                )
                StatCircle(
                    title = "Confusion",
                    count = animatedConfusionCount,
                    percentage = animatedConfusionPercent,
                    progress = animatedConfusionProgress,
                    strokeColor = AmberWarning,
                    textColor = AmberWarning,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectStatus("confusion") }
                )
                StatCircle(
                    title = "Don't Know",
                    count = animatedDontKnowCount,
                    percentage = animatedDontKnowPercent,
                    progress = animatedDontKnowProgress,
                    strokeColor = RoseError,
                    textColor = RoseError,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectStatus("dont_know") }
                )
                StatCircle(
                    title = "Unrated",
                    count = animatedUnratedCount,
                    percentage = animatedUnratedPercent,
                    progress = animatedUnratedProgress,
                    strokeColor = IndigoPrimary,
                    textColor = palette.textPrimary,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectStatus("unrated") }
                )
            }
        }

        // Quick Practice Section — Colorized & 4 buttons per row
        item {
            Text(
                text = "Quick Practice",
                fontFamily = PoppinsFontFamily,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
                modifier = Modifier.padding(top = 2.dp)
            )
        }

        item {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QuickPracticeFlatItem(
                        title = "Quiz test",
                        icon = Icons.Outlined.Checklist,
                        accentColor = IndigoPrimary,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("quick_practice_quiz_test"),
                        onClick = { onNavigate("course_quiz") }
                    )
                    QuickPracticeFlatItem(
                        title = "Question Bank",
                        icon = Icons.Outlined.Quiz,
                        accentColor = Color(0xFF0EA5E9),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("quick_practice_question_bank"),
                        onClick = { onNavigate("question_bank") }
                    )
                    QuickPracticeFlatItem(
                        title = "Read Article",
                        icon = Icons.AutoMirrored.Outlined.MenuBook,
                        accentColor = EmeraldSuccess,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("quick_practice_read_article"),
                        onClick = { onNavigate("article_reader") }
                    )
                    QuickPracticeFlatItem(
                        title = "Confusion Set",
                        icon = Icons.AutoMirrored.Outlined.CompareArrows,
                        accentColor = AmberWarning,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("quick_practice_confusion_set"),
                        onClick = { onNavigate("confusion_set") }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QuickPracticeFlatItem(
                        title = "Courses",
                        icon = Icons.Outlined.School,
                        accentColor = Color(0xFF8B5CF6),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("quick_practice_courses"),
                        onClick = { onNavigate("courses") }
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Spacer(modifier = Modifier.weight(1f))
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }

        // Course Group Statistics — Left-to-Right Scrollable Gradient Bar Diagram
        item {
            CourseGroupBarDiagramCard(
                groups = stats.groups,
                onSelectGroup = { grp ->
                    onSelectGroup(grp)
                    onNavigate("flashcard")
                }
            )
        }

        // Packages Promotional Ad Menu below Course Groups
        item {
            PackagesCarouselSection(
                packages = packageAds,
                entitlements = packageEntitlements,
                packageBreakdowns = packageBreakdowns,
                activatingPackageIds = activatingPackageIds,
                onActivateFreePackage = onActivateFreePackage,
                onOpenPaidPackageCheckout = onOpenPaidPackageCheckout,
                onNavigate = onNavigate
            )
        }
    }
}
