package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.firebase.AdminVisibilityFilter
import com.example.data.firebase.AdminVisibilityPrefsStore
import com.example.data.firebase.PackageAccessResolver
import com.example.data.firebase.PackageEntitlements
import com.example.data.firebase.RemoteCatalogItem
import com.example.data.firebase.RemotePackageAdItem
import com.example.data.model.CourseEntity
import com.example.data.model.VocabularyWordEntity
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.AppPalette
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.IndigoPrimary
import com.example.ui.theme.LocalAppPalette
import com.example.ui.theme.PoppinsFontFamily
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun CoursesScreen(
    courses: List<CourseEntity>,
    activeCourseId: String?,
    words: List<VocabularyWordEntity>,
    catalogCourses: List<RemoteCatalogItem>,
    packageAds: List<RemotePackageAdItem> = emptyList(),
    packageEntitlements: PackageEntitlements = PackageEntitlements(),
    isRefreshingCatalog: Boolean,
    catalogLoadError: String?,
    isUserSignedIn: Boolean,
    downloadingCourseFileIds: Set<String>,
    onRefreshCatalog: () -> Unit,
    onOpenLogin: () -> Unit = {},
    onDownloadCatalogCourse: (RemoteCatalogItem) -> Unit,
    onSelectCourse: (String) -> Unit,
    onDeleteCourse: (String, Boolean) -> Unit,
    onManageWords: (String) -> Unit = {},
    onBack: () -> Unit
) {
    BackHandler { onBack() }
    val palette = LocalAppPalette.current
    val context = LocalContext.current

    var courseToDelete by remember { mutableStateOf<CourseEntity?>(null) }
    val courseLinks = remember(courses, catalogCourses) {
        AdminVisibilityPrefsStore.loadLinksForModule(context, "course")
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("courses_screen_list"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Top Header Section: Clean title & installed courses count
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
            ) {
                Text(
                    text = "Course Library",
                    fontFamily = PoppinsFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = palette.textPrimary
                )
                Text(
                    text = "${courses.size} enrolled courses",
                    fontFamily = PoppinsFontFamily,
                    fontSize = 11.sp,
                    color = palette.textMuted
                )
            }
        }

        // Section: Enrolled Offline Courses
        if (courses.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = palette.surface,
                    border = BorderStroke(1.dp, palette.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Default.School,
                            contentDescription = null,
                            tint = IndigoPrimary,
                            modifier = Modifier.size(32.dp)
                        )
                        Text(
                            text = "No Enrolled Courses",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = palette.textPrimary
                        )
                        Text(
                            text = "Choose any active Admin course from the catalog below and tap Add to download for offline practice.",
                            fontSize = 11.5.sp,
                            color = palette.textSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            items(courses.distinctBy { it.id }, key = { "course_${it.id}" }) { course ->
                val courseWordCount = words.count { it.courseId == course.id }
                val courseFlaggedCount = words.count { it.courseId == course.id && it.isReported }
                val isActive = course.id == activeCourseId

                CourseSwipeableCard(
                    course = course,
                    isActive = isActive,
                    wordCount = courseWordCount,
                    flaggedCount = courseFlaggedCount,
                    palette = palette,
                    onClick = { onSelectCourse(course.id) },
                    onDelete = { courseToDelete = course }
                )
            }
        }

        // Section: Active Admin Catalog Header
        item {
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Active Course Catalog",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "Published by Admin • Tap Add to enroll",
                        fontSize = 10.5.sp,
                        color = palette.textMuted
                    )
                }

                IconButton(
                    onClick = onRefreshCatalog,
                    enabled = !isRefreshingCatalog,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(palette.surface)
                        .testTag("refresh_admin_courses_button")
                ) {
                    if (isRefreshingCatalog) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = IndigoPrimary
                        )
                    } else {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = "Refresh Catalog",
                            tint = IndigoPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        when {
            catalogLoadError != null && catalogCourses.isEmpty() -> {
                item {
                    CatalogStatusCard(
                        icon = Icons.Default.ErrorOutline,
                        title = "Catalog Unavailable",
                        message = catalogLoadError,
                        palette = palette,
                        actionLabel = "Retry",
                        onAction = onRefreshCatalog
                    )
                }
            }
            isRefreshingCatalog && catalogCourses.isEmpty() -> {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = palette.surface,
                        border = BorderStroke(1.dp, palette.border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = IndigoPrimary)
                            Text("Loading active courses...", fontSize = 12.sp, color = palette.textMuted)
                        }
                    }
                }
            }
            catalogCourses.isEmpty() -> {
                item {
                    val hasPaidPackages = packageAds.any { it.isActive && !it.isFreePackage && it.courseIds.isNotEmpty() }
                    CatalogStatusCard(
                        icon = Icons.Default.School,
                        title = "No Accessible Courses",
                        message = if (hasPaidPackages) {
                            "Only courses in Free or Purchased Packages appear here. Explore Packages on Home to unlock more."
                        } else {
                            "No courses included in active Free or Purchased Packages yet."
                        },
                        palette = palette,
                        actionLabel = "Refresh",
                        onAction = onRefreshCatalog
                    )
                }
            }
            else -> {
                items(catalogCourses.distinctBy { it.id }, key = { "catalog_course_${it.id}" }) { item ->
                    val isDownloading = item.id in downloadingCourseFileIds
                    val downloadedCourse = courses.find { c ->
                        AdminVisibilityFilter.matchesCatalogItem(
                            localId = c.id,
                            localTitle = c.title,
                            localRef = c.description.orEmpty(),
                            linkMeta = courseLinks[c.id],
                            item = item
                        )
                    }
                    val isAlreadyAdded = downloadedCourse != null
                    val wordCountForCourse = if (downloadedCourse != null) {
                        words.count { it.courseId == downloadedCourse.id }
                    } else null
                    val blockingPackage = remember(item, packageAds, packageEntitlements, isAlreadyAdded) {
                        PackageAccessResolver.findBlockingPackageForCourse(
                            item = item,
                            packages = packageAds,
                            entitlements = packageEntitlements,
                            alreadyInstalledLocally = isAlreadyAdded
                        )
                    }

                    AdminCatalogCourseCard(
                        item = item,
                        isAlreadyAdded = isAlreadyAdded,
                        isDownloading = isDownloading,
                        wordCount = wordCountForCourse,
                        blockingPackage = blockingPackage,
                        palette = palette,
                        onAddToList = {
                            if (blockingPackage != null) {
                                if (blockingPackage.actionUrl.isNotBlank()) {
                                    openExternalPackageCheckoutUrl(context, blockingPackage.actionUrl)
                                }
                            } else {
                                onDownloadCatalogCourse(item)
                            }
                        }
                    )
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(30.dp))
        }
    }

    // Dialog: Remove Enrolled Course Confirmation
    if (courseToDelete != null) {
        val course = courseToDelete!!
        AlertDialog(
            onDismissRequest = { courseToDelete = null },
            title = {
                Text("Remove Course", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Remove \"${course.title}\" from offline storage?",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "• Keep Progress: Removes downloaded course words, but preserves your rating history for re-adding.\n• Delete All: Removes the course, words, and progress records.",
                        fontSize = 11.5.sp,
                        color = palette.textSecondary
                    )
                }
            },
            confirmButton = {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            val id = course.id
                            courseToDelete = null
                            onDeleteCourse(id, true)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("Keep Progress", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Button(
                        onClick = {
                            val id = course.id
                            courseToDelete = null
                            onDeleteCourse(id, false)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE11D48)),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("Delete All", fontSize = 11.5.sp, color = Color.White)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { courseToDelete = null }) {
                    Text("Cancel", fontSize = 12.sp)
                }
            }
        )
    }
}

@Composable
private fun CourseSwipeableCard(
    course: CourseEntity,
    isActive: Boolean,
    wordCount: Int,
    flaggedCount: Int,
    palette: AppPalette,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    val offsetX = remember { Animatable(0f) }
    val maxDrag = 140f
    val triggerThreshold = 75f

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
    ) {
        val currentOffset = offsetX.value
        if (currentOffset < 0f) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(Color(0xFFE11D48).copy(alpha = 0.9f))
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("Remove", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Remove", tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
        }

        Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = palette.surface),
            border = BorderStroke(1.dp, if (isActive) IndigoPrimary else palette.border),
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .pointerInput(course.id) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            coroutineScope.launch {
                                val currentVal = offsetX.value
                                offsetX.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                                if (currentVal < -triggerThreshold) {
                                    onDelete()
                                }
                            }
                        },
                        onDragCancel = {
                            coroutineScope.launch {
                                offsetX.animateTo(0f)
                            }
                        },
                        onHorizontalDrag = { _, dragAmount ->
                            coroutineScope.launch {
                                val newOffset = (offsetX.value + dragAmount).coerceIn(-maxDrag, 0f)
                                offsetX.snapTo(newOffset)
                            }
                        }
                    )
                }
                .clickable { onClick() }
                .testTag("enrolled_course_card_${course.id}")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = course.title,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 3.dp)
                    ) {
                        Text(
                            text = "$wordCount words",
                            fontSize = 11.sp,
                            color = palette.textMuted
                        )
                        if (flaggedCount > 0) {
                            Text(
                                text = "🚩 $flaggedCount flagged",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFFE11D48)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminCatalogCourseCard(
    item: RemoteCatalogItem,
    isAlreadyAdded: Boolean,
    isDownloading: Boolean,
    wordCount: Int?,
    blockingPackage: RemotePackageAdItem? = null,
    palette: AppPalette,
    onAddToList: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = palette.surface,
        border = BorderStroke(
            1.dp,
            if (isAlreadyAdded) EmeraldSuccess.copy(alpha = 0.4f) else palette.border
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("catalog_course_card_${item.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = when {
                    wordCount != null -> "$wordCount words • Enrolled"
                    blockingPackage != null -> "Included in ${blockingPackage.title}"
                    item.subtitle.isNotBlank() -> item.subtitle
                    else -> "Active course"
                }
                Text(
                    text = meta,
                    fontSize = 11.sp,
                    color = when {
                        isAlreadyAdded -> EmeraldSuccess
                        blockingPackage != null -> AmberWarning
                        else -> palette.textMuted
                    },
                    modifier = Modifier.padding(top = 2.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (isDownloading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.5.dp,
                    color = IndigoPrimary
                )
            } else if (isAlreadyAdded) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        Icons.Default.CheckCircle,
                        contentDescription = "Added",
                        tint = EmeraldSuccess,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Added",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = EmeraldSuccess
                    )
                }
            } else if (blockingPackage != null) {
                OutlinedButton(
                    onClick = onAddToList,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.65f)),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier
                        .height(32.dp)
                        .testTag("unlock_catalog_course_${item.id}")
                ) {
                    Icon(
                        Icons.Default.Lock,
                        contentDescription = "Requires Package",
                        tint = AmberWarning,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Unlock",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AmberWarning
                    )
                }
            } else {
                Button(
                    onClick = onAddToList,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier
                        .height(30.dp)
                        .testTag("add_catalog_course_${item.id}")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(13.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("Add", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun CatalogStatusCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    message: String,
    palette: AppPalette,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = palette.surface,
        border = BorderStroke(1.dp, palette.border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = null, tint = palette.textMuted, modifier = Modifier.size(26.dp))
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = palette.textPrimary)
            Text(message, fontSize = 11.5.sp, color = palette.textMuted, textAlign = TextAlign.Center)
            if (actionLabel != null && onAction != null) {
                OutlinedButton(
                    onClick = onAction,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)
                ) {
                    Text(actionLabel, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = IndigoPrimary)
                }
            }
        }
    }
}
