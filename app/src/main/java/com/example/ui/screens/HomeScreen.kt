package com.example.ui.screens

import android.speech.tts.TextToSpeech
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CompareArrows
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.model.CourseEntity
import com.example.data.model.UserSession
import com.example.data.model.VocabularyWordEntity
import com.example.ui.theme.*
import java.util.Locale

@Composable
fun HomeScreen(
    user: UserSession?,
    words: List<VocabularyWordEntity>,
    courses: List<CourseEntity> = emptyList(),
    activeCourseId: String = "course_default",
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

    val selectedCourse = courses.find { it.id == activeCourseId } ?: courses.firstOrNull()
    val activeWords = if (selectedCourse != null) {
        words.filter { it.courseId == selectedCourse.id }
    } else {
        words
    }

    val totalWords = activeWords.size
    val knowCount = activeWords.count { it.status == "know" }
    val almostLearnedCount = activeWords.count { normalizeWordStatus(it.status) == "almost_learned" }
    val confusionCount = activeWords.count { it.status == "confusion" }
    val dontKnowCount = activeWords.count { it.status == "dont_know" }
    val unratedCount = activeWords.count { normalizeWordStatus(it.status) == "unrated" }
    val flaggedCount = activeWords.count { it.isReported }
    val masteryPercent = if (totalWords > 0) ((knowCount.toFloat() / totalWords) * 100).toInt() else 0
    val knowPercent = if (totalWords > 0) ((knowCount.toFloat() / totalWords) * 100).toInt() else 0
    val almostLearnedPercent = if (totalWords > 0) ((almostLearnedCount.toFloat() / totalWords) * 100).toInt() else 0
    val confusionPercent = if (totalWords > 0) ((confusionCount.toFloat() / totalWords) * 100).toInt() else 0
    val dontKnowPercent = if (totalWords > 0) ((dontKnowCount.toFloat() / totalWords) * 100).toInt() else 0
    val unratedPercent = if (totalWords > 0) ((unratedCount.toFloat() / totalWords) * 100).toInt() else 0

    var startAnimation by remember { mutableStateOf(false) }
    LaunchedEffect(activeCourseId, totalWords) {
        startAnimation = false
        kotlinx.coroutines.delay(40)
        startAnimation = true
    }

    val animatedKnowCount by animateIntAsState(
        targetValue = if (startAnimation) knowCount else 0,
        animationSpec = tween(durationMillis = 800, easing = FastOutSlowInEasing),
        label = "know_count_anim"
    )
    val animatedAlmostLearnedCount by animateIntAsState(
        targetValue = if (startAnimation) almostLearnedCount else 0,
        animationSpec = tween(durationMillis = 800, easing = FastOutSlowInEasing),
        label = "almost_learned_count_anim"
    )
    val animatedConfusionCount by animateIntAsState(
        targetValue = if (startAnimation) confusionCount else 0,
        animationSpec = tween(durationMillis = 800, easing = FastOutSlowInEasing),
        label = "confusion_count_anim"
    )
    val animatedDontKnowCount by animateIntAsState(
        targetValue = if (startAnimation) dontKnowCount else 0,
        animationSpec = tween(durationMillis = 800, easing = FastOutSlowInEasing),
        label = "dont_know_count_anim"
    )
    val animatedUnratedCount by animateIntAsState(
        targetValue = if (startAnimation) unratedCount else 0,
        animationSpec = tween(durationMillis = 800, easing = FastOutSlowInEasing),
        label = "unrated_count_anim"
    )

    val animatedKnowPercent by animateIntAsState(
        targetValue = if (startAnimation) knowPercent else 0,
        animationSpec = tween(durationMillis = 800, easing = FastOutSlowInEasing),
        label = "know_percent_anim"
    )
    val animatedAlmostLearnedPercent by animateIntAsState(
        targetValue = if (startAnimation) almostLearnedPercent else 0,
        animationSpec = tween(durationMillis = 800, easing = FastOutSlowInEasing),
        label = "almost_learned_percent_anim"
    )
    val animatedConfusionPercent by animateIntAsState(
        targetValue = if (startAnimation) confusionPercent else 0,
        animationSpec = tween(durationMillis = 800, easing = FastOutSlowInEasing),
        label = "confusion_percent_anim"
    )
    val animatedDontKnowPercent by animateIntAsState(
        targetValue = if (startAnimation) dontKnowPercent else 0,
        animationSpec = tween(durationMillis = 800, easing = FastOutSlowInEasing),
        label = "dont_know_percent_anim"
    )
    val animatedUnratedPercent by animateIntAsState(
        targetValue = if (startAnimation) unratedPercent else 0,
        animationSpec = tween(durationMillis = 800, easing = FastOutSlowInEasing),
        label = "unrated_percent_anim"
    )

    val animatedKnowProgress by animateFloatAsState(
        targetValue = if (startAnimation && totalWords > 0) knowCount.toFloat() / totalWords else 0f,
        animationSpec = tween(durationMillis = 800, easing = FastOutSlowInEasing),
        label = "know_progress_anim"
    )
    val animatedAlmostLearnedProgress by animateFloatAsState(
        targetValue = if (startAnimation && totalWords > 0) almostLearnedCount.toFloat() / totalWords else 0f,
        animationSpec = tween(durationMillis = 800, easing = FastOutSlowInEasing),
        label = "almost_learned_progress_anim"
    )
    val animatedConfusionProgress by animateFloatAsState(
        targetValue = if (startAnimation && totalWords > 0) confusionCount.toFloat() / totalWords else 0f,
        animationSpec = tween(durationMillis = 800, easing = FastOutSlowInEasing),
        label = "confusion_progress_anim"
    )
    val animatedDontKnowProgress by animateFloatAsState(
        targetValue = if (startAnimation && totalWords > 0) dontKnowCount.toFloat() / totalWords else 0f,
        animationSpec = tween(durationMillis = 800, easing = FastOutSlowInEasing),
        label = "dont_know_progress_anim"
    )
    val animatedUnratedProgress by animateFloatAsState(
        targetValue = if (startAnimation && totalWords > 0) unratedCount.toFloat() / totalWords else 0f,
        animationSpec = tween(durationMillis = 800, easing = FastOutSlowInEasing),
        label = "unrated_progress_anim"
    )

    val palette = LocalAppPalette.current
    var showCourseDialog by remember { mutableStateOf(false) }

    if (showCourseDialog) {
        AlertDialog(
            onDismissRequest = { showCourseDialog = false },
            shape = RoundedCornerShape(20.dp),
            containerColor = Color.White,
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
                        color = Color(0xFF1C1C1E)
                    )
                    IconButton(
                        onClick = { showCourseDialog = false },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = Color(0xFF8E8E93))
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
                    if (courses.isEmpty()) {
                        Text(
                            text = "No courses enrolled yet. Browse active Admin courses below.",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 13.sp,
                            color = Color(0xFF8E8E93)
                        )
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            items(courses.distinctBy { it.id }, key = { "course_${it.id}" }) { course ->
                                val isSelected = course.id == activeCourseId
                                val courseWords = words.filter { it.courseId == course.id }
                                val courseTotal = courseWords.size
                                val courseKnown = courseWords.count { it.status == "know" }
                                val coursePercent = if (courseTotal > 0) ((courseKnown.toFloat() / courseTotal) * 100).toInt() else 0

                                Surface(
                                    onClick = {
                                        onSelectCourse(course.id)
                                        showCourseDialog = false
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isSelected) IndigoPrimary.copy(alpha = 0.1f) else Color(0xFFF2F2F7),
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
                                                text = course.title,
                                                fontFamily = PoppinsFontFamily,
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (isSelected) IndigoPrimary else Color(0xFF1C1C1E)
                                            )
                                            Text(
                                                text = "$courseKnown / $courseTotal words ($coursePercent%)",
                                                fontFamily = PoppinsFontFamily,
                                                fontSize = 11.sp,
                                                color = Color(0xFF8E8E93)
                                            )
                                        }
                                        RadioButton(
                                            selected = isSelected,
                                            onClick = {
                                                onSelectCourse(course.id)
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
                            containerColor = IndigoPrimary.copy(alpha = 0.10f),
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
        // Course Card with clear layout (no text/button collision)
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = palette.surface,
                shadowElevation = 0.5.dp,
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
                                    .background(IndigoPrimary.copy(alpha = 0.10f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.School,
                                    contentDescription = null,
                                    tint = IndigoPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = selectedCourse?.title ?: "No Course Selected",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (selectedCourse != null) "${activeWords.size} words" else "Tap to browse active courses",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 11.5.sp,
                                    color = palette.textMuted
                                )
                            }
                        }
                    }

                    // Subtle gradient primary CTA button on its own clean line to prevent collision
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
                                if (courses.isEmpty()) {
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
                                if (courses.isEmpty()) Icons.Outlined.CloudDownload else Icons.Outlined.Folder,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (courses.isEmpty()) "Browse Courses" else "Select Course",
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

        // 5 Progress Rings (Thinner rings, smaller labels)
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
                    textColor = Color(0xFF1C1C1E),
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectStatus("unrated") }
                )
            }
        }

        // Quick Practice Section (Unified soft accent tint #4F46E5 with low alpha)
        item {
            Text(
                text = "Quick Practice",
                fontFamily = PoppinsFontFamily,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFF1C1C1E),
                modifier = Modifier.padding(top = 4.dp)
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
                        modifier = Modifier
                            .weight(1f)
                            .testTag("quick_practice_quiz_test"),
                        onClick = { onNavigate("course_quiz") }
                    )
                    QuickPracticeFlatItem(
                        title = "Question Bank",
                        icon = Icons.Outlined.Quiz,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("quick_practice_question_bank"),
                        onClick = { onNavigate("question_bank") }
                    )
                    QuickPracticeFlatItem(
                        title = "Read Article",
                        icon = Icons.AutoMirrored.Outlined.MenuBook,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("quick_practice_read_article"),
                        onClick = { onNavigate("article_reader") }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QuickPracticeFlatItem(
                        title = "Confusion Set",
                        icon = Icons.AutoMirrored.Outlined.CompareArrows,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("quick_practice_confusion_set"),
                        onClick = { onNavigate("confusion_set") }
                    )
                    QuickPracticeFlatItem(
                        title = "Courses",
                        icon = Icons.Outlined.School,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("quick_practice_courses"),
                        onClick = { onNavigate("courses") }
                    )
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }

        // Course Groups Row (Plain list row with thin divider and chevron, collapsible)
        item {
            var isGroupsExpanded by remember { mutableStateOf(false) }
            val groups = activeWords.mapNotNull { it.group?.takeIf { g -> g.isNotBlank() } }.distinct()
                .sortedWith(compareBy({ it.toIntOrNull() ?: Int.MAX_VALUE }, { it }))

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = palette.surface,
                shadowElevation = 0.5.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { isGroupsExpanded = !isGroupsExpanded },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(IndigoPrimary.copy(alpha = 0.1f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.FolderOpen,
                                    contentDescription = null,
                                    tint = IndigoPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Text(
                                text = "Course Groups (${groups.size})",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary
                            )
                        }

                        Icon(
                            imageVector = if (isGroupsExpanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                            contentDescription = if (isGroupsExpanded) "Collapse" else "Expand",
                            tint = palette.textMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    if (isGroupsExpanded) {
                        Spacer(modifier = Modifier.height(10.dp))
                        HorizontalDivider(color = palette.border, thickness = 0.5.dp)
                        Spacer(modifier = Modifier.height(10.dp))

                        if (groups.isNotEmpty()) {
                            val groupChunks = groups.chunked(5)
                            Column(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("home_groups_circles_container")
                            ) {
                                groupChunks.forEach { rowGroups ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        rowGroups.forEach { grp ->
                                            val grpWords = activeWords.filter { it.group == grp }
                                            val grpKnow = grpWords.count { it.status == "know" }
                                            val grpPercent = if (grpWords.isNotEmpty()) (grpKnow * 100 / grpWords.size) else 0
                                            val displayGrpName = if (grp.isNotBlank() && grp.all { it.isDigit() }) "Grp $grp" else grp

                                            GroupCircle(
                                                title = displayGrpName,
                                                percentage = grpPercent,
                                                progress = if (grpWords.isNotEmpty()) grpKnow.toFloat() / grpWords.size else 0f,
                                                strokeColor = IndigoPrimary,
                                                textColor = Color(0xFF1C1C1E),
                                                modifier = Modifier.weight(1f),
                                                onClick = {
                                                    onSelectGroup(grp)
                                                    onNavigate("flashcard")
                                                }
                                            )
                                        }
                                        repeat(5 - rowGroups.size) {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        } else {
                            Text(
                                text = "No groups available for this course.",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 12.sp,
                                color = Color(0xFF8E8E93)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatCircle(
    title: String,
    count: Int,
    percentage: Int,
    progress: Float,
    strokeColor: Color,
    textColor: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(vertical = 4.dp, horizontal = 1.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(52.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeWidthPx = 3.dp.toPx()
                val radius = (size.minDimension - strokeWidthPx) / 2f
                val centerOffset = center

                val innerRadius = radius - (strokeWidthPx / 2f) + 0.5f
                drawCircle(
                    color = Color.White,
                    radius = maxOf(0f, innerRadius),
                    center = centerOffset
                )

                drawCircle(
                    color = strokeColor.copy(alpha = 0.15f),
                    radius = radius,
                    center = centerOffset,
                    style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round)
                )

                if (progress > 0f) {
                    val sweepAngle = (progress.coerceIn(0f, 1f)) * 360f
                    drawArc(
                        color = strokeColor,
                        startAngle = -90f,
                        sweepAngle = sweepAngle,
                        useCenter = false,
                        style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round)
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = count.toString(),
                    fontFamily = PoppinsFontFamily,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = textColor
                )
                Text(
                    text = "$percentage%",
                    fontFamily = PoppinsFontFamily,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = strokeColor.copy(alpha = 0.85f)
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = title,
            fontFamily = PoppinsFontFamily,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            color = Color(0xFF48484A),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun QuickPracticeFlatItem(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(vertical = 6.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(IndigoPrimary.copy(alpha = 0.1f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = IndigoPrimary,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = title,
            fontFamily = PoppinsFontFamily,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = Color(0xFF48484A),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun GroupCircle(
    title: String,
    percentage: Int,
    progress: Float,
    strokeColor: Color,
    textColor: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(vertical = 2.dp, horizontal = 1.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(48.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeWidthPx = 3.dp.toPx()
                val radius = (size.minDimension - strokeWidthPx) / 2f
                val centerOffset = center

                val innerRadius = radius - (strokeWidthPx / 2f) + 0.5f
                drawCircle(
                    color = Color.White,
                    radius = maxOf(0f, innerRadius),
                    center = centerOffset
                )

                drawCircle(
                    color = strokeColor.copy(alpha = 0.15f),
                    radius = radius,
                    center = centerOffset,
                    style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round)
                )

                if (progress > 0f) {
                    val sweepAngle = (progress.coerceIn(0f, 1f)) * 360f
                    drawArc(
                        color = strokeColor,
                        startAngle = -90f,
                        sweepAngle = sweepAngle,
                        useCenter = false,
                        style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round)
                    )
                }
            }

            Text(
                text = "$percentage%",
                fontFamily = PoppinsFontFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = textColor
            )
        }

        Spacer(modifier = Modifier.height(3.dp))

        Text(
            text = title,
            fontFamily = PoppinsFontFamily,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Medium,
            color = Color(0xFF48484A),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}
