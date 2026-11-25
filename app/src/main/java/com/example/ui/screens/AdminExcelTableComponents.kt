package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.model.*
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.IndigoPrimary
import com.example.ui.theme.LocalAppPalette
import com.example.ui.theme.PoppinsFontFamily
import com.example.ui.theme.selectFontForText
import com.example.ui.viewmodel.MemorizerViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ExcelColumnSpec(
    val title: String,
    val width: Dp,
    val align: TextAlign = TextAlign.Start
)

data class ExcelCellSpec(
    val text: String,
    val color: Color? = null,
    val fontWeight: FontWeight = FontWeight.Normal
)

/**
 * Compact, Excel-inspired tabular sheet with:
 * - Frozen top header row
 * - Serial number (#) gutter column
 * - Crisp horizontal & vertical cell gridlines
 * - Subtle alternating row tinting
 * - Synchronized horizontal scroll + virtualized vertical LazyColumn
 * - Row tap callback opening the detailed action popup
 */
@Composable
fun <T> AdminExcelTable(
    columns: List<ExcelColumnSpec>,
    items: List<T>,
    itemKey: (T) -> Any,
    cellsForItem: (T) -> List<ExcelCellSpec>,
    onRowClick: (T) -> Unit,
    emptyMessage: String,
    footerLabel: String,
    modifier: Modifier = Modifier,
    tableTestTag: String = "admin_excel_table"
) {
    val palette = LocalAppPalette.current
    val isDark = palette.isDark
    val gridLineColor = if (isDark) Color(0xFF334155) else Color(0xFFCBD5E1)
    val outerBorderColor = if (isDark) Color(0xFF475569) else Color(0xFFCBD5E1)
    val headerBg = if (isDark) Color(0xFF1E293B) else Color(0xFFF1F5F9)
    val serialBg = if (isDark) Color(0xFF172033) else Color(0xFFF8FAFC)
    val evenRowBg = if (isDark) Color(0xFF131C2C) else Color(0xFFFAFCFF)
    val oddRowBg = palette.surface
    val footerBg = if (isDark) Color(0xFF182234) else Color(0xFFF8FAFC)

    val serialColWidth = 38.dp
    val totalTableWidth = remember(columns) {
        serialColWidth + columns.fold(0.dp) { acc, col -> acc + col.width }
    }
    val hScroll = rememberScrollState()

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = palette.surface,
        border = BorderStroke(0.8.dp, outerBorderColor),
        shadowElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag(tableTestTag)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Horizontally scrollable sheet area with frozen header + virtualized LazyColumn body
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .horizontalScroll(hScroll)
            ) {
                Column(modifier = Modifier.width(totalTableWidth).fillMaxHeight()) {
                    // Frozen Excel Header Row
                    Row(
                        modifier = Modifier
                            .width(totalTableWidth)
                            .height(34.dp)
                            .background(headerBg),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .width(serialColWidth)
                                .fillMaxHeight(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "#",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.textMuted,
                                textAlign = TextAlign.Center
                            )
                        }
                        VerticalGridDivider(gridLineColor)
                        columns.forEachIndexed { idx, col ->
                            Box(
                                modifier = Modifier
                                    .width(col.width)
                                    .fillMaxHeight()
                                    .padding(horizontal = 8.dp),
                                contentAlignment = when (col.align) {
                                    TextAlign.End -> Alignment.CenterEnd
                                    TextAlign.Center -> Alignment.Center
                                    else -> Alignment.CenterStart
                                }
                            ) {
                                Text(
                                    text = col.title.uppercase(Locale.US),
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.4.sp,
                                    color = palette.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = col.align
                                )
                            }
                            if (idx < columns.lastIndex) {
                                VerticalGridDivider(gridLineColor)
                            }
                        }
                    }

                    HorizontalDivider(thickness = 0.8.dp, color = gridLineColor)

                    if (items.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = emptyMessage,
                                fontFamily = PoppinsFontFamily,
                                fontSize = 12.5.sp,
                                color = palette.textMuted
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .width(totalTableWidth)
                                .weight(1f)
                        ) {
                            itemsIndexed(items, key = { _, item -> itemKey(item) }) { index, item ->
                                val rowCells = cellsForItem(item)
                                val rowBg = if (index % 2 == 0) oddRowBg else evenRowBg

                                Row(
                                    modifier = Modifier
                                        .width(totalTableWidth)
                                        .height(48.dp)
                                        .background(rowBg)
                                        .clickable { onRowClick(item) }
                                        .testTag("${tableTestTag}_row_${index + 1}"),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // Serial Gutter Cell
                                    Box(
                                        modifier = Modifier
                                            .width(serialColWidth)
                                            .fillMaxHeight()
                                            .background(serialBg),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "${index + 1}",
                                            fontFamily = PoppinsFontFamily,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = palette.textMuted,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                    VerticalGridDivider(gridLineColor.copy(alpha = 0.7f))

                                    columns.forEachIndexed { colIdx, col ->
                                        val cell = rowCells.getOrNull(colIdx) ?: ExcelCellSpec("—")
                                        Box(
                                            modifier = Modifier
                                                .width(col.width)
                                                .fillMaxHeight()
                                                .padding(horizontal = 8.dp),
                                            contentAlignment = when (col.align) {
                                                TextAlign.End -> Alignment.CenterEnd
                                                TextAlign.Center -> Alignment.Center
                                                else -> Alignment.CenterStart
                                            }
                                        ) {
                                            Text(
                                                text = cell.text.ifBlank { "—" },
                                                fontFamily = selectFontForText(cell.text),
                                                fontSize = 12.sp,
                                                fontWeight = cell.fontWeight,
                                                color = cell.color ?: palette.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = col.align
                                            )
                                        }
                                        if (colIdx < columns.lastIndex) {
                                            VerticalGridDivider(gridLineColor.copy(alpha = 0.55f))
                                        }
                                    }
                                }
                                HorizontalDivider(thickness = 0.6.dp, color = gridLineColor.copy(alpha = 0.7f))
                            }
                        }
                    }
                }
            }

            // Compact Spreadsheet Status Footer
            HorizontalDivider(thickness = 0.6.dp, color = gridLineColor)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(footerBg)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = footerLabel,
                    fontFamily = PoppinsFontFamily,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textMuted
                )
                Text(
                    text = "Tap row for actions",
                    fontFamily = PoppinsFontFamily,
                    fontSize = 10.5.sp,
                    color = palette.textMuted.copy(alpha = 0.85f)
                )
            }
        }
    }
}

@Composable
private fun VerticalGridDivider(color: Color) {
    Box(
        modifier = Modifier
            .width(0.6.dp)
            .fillMaxHeight()
            .background(color)
    )
}

// =========================================================================
// MINIMAL COMPACT POPUP SHELL & SHARED HELPERS
// =========================================================================

@Composable
private fun AdminCompactDetailDialog(
    title: String,
    subtitle: String? = null,
    badgeText: String? = null,
    badgeColor: Color = IndigoPrimary,
    onDismiss: () -> Unit,
    testTag: String,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalAppPalette.current
    val dividerColor = palette.border.copy(alpha = 0.55f)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 20.dp)
                .widthIn(max = 420.dp)
                .testTag(testTag),
            shape = RoundedCornerShape(14.dp),
            color = palette.surface,
            border = BorderStroke(0.8.dp, dividerColor),
            shadowElevation = 10.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Compact Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = title,
                                fontFamily = selectFontForText(title),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (!badgeText.isNullOrBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = badgeColor.copy(alpha = 0.12f)
                                ) {
                                    Text(
                                        text = badgeText,
                                        fontFamily = PoppinsFontFamily,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = badgeColor,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                        if (!subtitle.isNullOrBlank()) {
                            Text(
                                text = subtitle,
                                fontFamily = selectFontForText(subtitle),
                                fontSize = 11.5.sp,
                                color = palette.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("${testTag}_close")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = palette.textMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                HorizontalDivider(thickness = 0.6.dp, color = dividerColor)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 540.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    content = content
                )
            }
        }
    }
}

@Composable
private fun PopupMetaRow(label: String, value: String, valueColor: Color? = null) {
    val palette = LocalAppPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            fontFamily = PoppinsFontFamily,
            fontSize = 11.5.sp,
            color = palette.textMuted,
            modifier = Modifier.width(96.dp)
        )
        Text(
            text = value.ifBlank { "—" },
            fontFamily = selectFontForText(value),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = valueColor ?: palette.textPrimary,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun PopupStatStrip(items: List<Pair<String, String>>) {
    val palette = LocalAppPalette.current
    val borderCol = palette.border.copy(alpha = 0.5f)
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (palette.isDark) Color(0xFF1E293B) else Color(0xFFF8FAFC),
        border = BorderStroke(0.6.dp, borderCol),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEachIndexed { idx, (label, value) ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = value,
                        fontFamily = PoppinsFontFamily,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary
                    )
                    Text(
                        text = label,
                        fontFamily = PoppinsFontFamily,
                        fontSize = 10.sp,
                        color = palette.textMuted
                    )
                }
                if (idx < items.lastIndex) {
                    Box(
                        modifier = Modifier
                            .width(0.6.dp)
                            .height(26.dp)
                            .background(borderCol)
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactPopupButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    filled: Boolean = false,
    tint: Color = IndigoPrimary,
    enabled: Boolean = true,
    testTag: String = ""
) {
    val baseMod = modifier
        .heightIn(min = 42.dp)
        .let { if (testTag.isNotBlank()) it.testTag(testTag) else it }

    if (filled) {
        FilledTonalButton(
            onClick = onClick,
            enabled = enabled,
            shape = RoundedCornerShape(8.dp),
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = tint.copy(alpha = 0.13f),
                contentColor = tint
            ),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            modifier = baseMod
        ) {
            Text(
                text = label,
                fontFamily = PoppinsFontFamily,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(0.8.dp, tint.copy(alpha = 0.45f)),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            modifier = baseMod
        ) {
            Text(
                text = label,
                fontFamily = PoppinsFontFamily,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = tint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun formatCompactDate(millis: Long): String {
    if (millis <= 0L) return "—"
    return try {
        SimpleDateFormat("dd MMM yy, HH:mm", Locale.US).format(Date(millis))
    } catch (_: Exception) {
        "—"
    }
}

// =========================================================================
// 1. USER DETAIL & ACTION POPUP
// =========================================================================

@Composable
fun AdminUserDetailPopup(
    user: ManagedUserRecord,
    onDismiss: () -> Unit,
    onEditUser: (ManagedUserRecord) -> Unit,
    onToggleRole: (String) -> Unit,
    onToggleSuspended: (String) -> Unit,
    onDeleteUser: (String) -> Unit
) {
    val palette = LocalAppPalette.current
    val isPrimaryAdmin = user.email.equals(MemorizerViewModel.ADMIN_EMAIL, ignoreCase = true)
    var confirmDelete by remember { mutableStateOf(false) }

    val badgeLabel = when {
        isPrimaryAdmin -> "Primary Admin"
        user.isSuspended -> "Suspended"
        user.isAdmin -> "Admin"
        else -> "Active"
    }
    val badgeColor = when {
        user.isSuspended -> Color(0xFFDC2626)
        user.isAdmin -> IndigoPrimary
        else -> EmeraldSuccess
    }

    AdminCompactDetailDialog(
        title = user.displayName,
        subtitle = user.email ?: user.phoneNumber.ifBlank { user.id },
        badgeText = badgeLabel,
        badgeColor = badgeColor,
        onDismiss = onDismiss,
        testTag = "admin_user_detail_popup"
    ) {
        PopupStatStrip(
            items = listOf(
                "Goal" to "${user.dailyWordGoal}/d",
                "Auth" to user.authMethod.replaceFirstChar { it.uppercase() },
                "Role" to if (user.isAdmin) "Admin" else "Learner"
            )
        )

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            PopupMetaRow("Email", user.email.orEmpty())
            PopupMetaRow("Phone", user.phoneNumber)
            PopupMetaRow("Target Exam", user.targetExam)
            PopupMetaRow("Last Active", formatCompactDate(user.lastActiveAt))
            PopupMetaRow("User ID", user.id)
        }

        HorizontalDivider(thickness = 0.6.dp, color = palette.border.copy(alpha = 0.45f))

        if (confirmDelete) {
            Text(
                text = "Remove \"${user.displayName}\" from directory?",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = Color(0xFFDC2626)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CompactPopupButton(
                    label = "Cancel",
                    onClick = { confirmDelete = false },
                    tint = palette.textMuted,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        onDeleteUser(user.id)
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 42.dp)
                ) {
                    Text("Confirm Remove", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CompactPopupButton(
                    label = "Edit Profile",
                    onClick = {
                        onDismiss()
                        onEditUser(user)
                    },
                    filled = true,
                    tint = IndigoPrimary,
                    modifier = Modifier.weight(1f),
                    testTag = "popup_user_edit_btn"
                )
                if (!isPrimaryAdmin) {
                    CompactPopupButton(
                        label = if (user.isAdmin) "Set User" else "Make Admin",
                        onClick = { onToggleRole(user.id) },
                        tint = IndigoPrimary,
                        modifier = Modifier.weight(1f),
                        testTag = "popup_user_role_btn"
                    )
                }
            }
            if (!isPrimaryAdmin) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CompactPopupButton(
                        label = if (user.isSuspended) "Activate" else "Suspend",
                        onClick = { onToggleSuspended(user.id) },
                        tint = if (user.isSuspended) EmeraldSuccess else Color(0xFFD97706),
                        modifier = Modifier.weight(1f),
                        testTag = "popup_user_suspend_btn"
                    )
                    CompactPopupButton(
                        label = "Remove",
                        onClick = { confirmDelete = true },
                        tint = Color(0xFFDC2626),
                        modifier = Modifier.weight(1f),
                        testTag = "popup_user_delete_btn"
                    )
                }
            }
        }
    }
}

// =========================================================================
// 2. COURSE DETAIL & ACTION POPUP (WITH INLINE EDIT & DELETE OPTIONS)
// =========================================================================

@Composable
fun AdminCourseDetailPopup(
    course: CourseEntity,
    isActive: Boolean,
    wordCount: Int,
    masteredCount: Int,
    flaggedCount: Int,
    onDismiss: () -> Unit,
    onSelectCourse: (String) -> Unit,
    onManageWords: (String) -> Unit,
    onUpdateCourse: (String, String, String?) -> Unit,
    onDeleteCourse: (String, Boolean) -> Unit
) {
    val palette = LocalAppPalette.current
    var isEditing by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var editTitle by remember(course.id, course.title) { mutableStateOf(course.title) }
    var editDesc by remember(course.id, course.description) { mutableStateOf(course.description.orEmpty()) }
    val masteryPct = if (wordCount > 0) (masteredCount * 100 / wordCount) else 0

    AdminCompactDetailDialog(
        title = course.title,
        subtitle = if (isEditing) "Editing course details" else "Created ${formatCompactDate(course.createdAt)}",
        badgeText = if (isActive) "Active" else "Idle",
        badgeColor = if (isActive) EmeraldSuccess else palette.textMuted,
        onDismiss = onDismiss,
        testTag = "admin_course_detail_popup"
    ) {
        if (isEditing) {
            OutlinedTextField(
                value = editTitle,
                onValueChange = { editTitle = it },
                label = { Text("Course Title", fontSize = 11.5.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = editDesc,
                onValueChange = { editDesc = it },
                label = { Text("Description (Optional)", fontSize = 11.5.sp) },
                maxLines = 3,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CompactPopupButton(
                    label = "Cancel",
                    onClick = { isEditing = false },
                    tint = palette.textMuted,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        if (editTitle.isNotBlank()) {
                            onUpdateCourse(course.id, editTitle.trim(), editDesc.trim().ifBlank { null })
                            isEditing = false
                            onDismiss()
                        }
                    },
                    enabled = editTitle.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 42.dp)
                ) {
                    Text("Save Changes", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            PopupStatStrip(
                items = listOf(
                    "Words" to "$wordCount",
                    "Mastered" to "$masteredCount ($masteryPct%)",
                    "Flagged" to "$flaggedCount"
                )
            )

            if (!course.description.isNullOrBlank()) {
                Text(
                    text = course.description,
                    fontFamily = selectFontForText(course.description),
                    fontSize = 12.sp,
                    color = palette.textSecondary
                )
            }
            PopupMetaRow("Course ID", course.id)

            HorizontalDivider(thickness = 0.6.dp, color = palette.border.copy(alpha = 0.45f))

            if (confirmDelete) {
                Text(
                    text = "Delete \"${course.title}\"? Choose whether to keep learning progress for future re-import.",
                    fontSize = 12.sp,
                    color = Color(0xFFDC2626)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CompactPopupButton(
                        label = "Keep Progress",
                        onClick = {
                            onDeleteCourse(course.id, true)
                            onDismiss()
                        },
                        filled = true,
                        tint = IndigoPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            onDeleteCourse(course.id, false)
                            onDismiss()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 42.dp)
                    ) {
                        Text("Delete All", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                }
                CompactPopupButton(
                    label = "Cancel",
                    onClick = { confirmDelete = false },
                    tint = palette.textMuted,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CompactPopupButton(
                        label = if (isActive) "Active Course" else "Set Active",
                        onClick = {
                            onSelectCourse(course.id)
                            onDismiss()
                        },
                        filled = !isActive,
                        enabled = !isActive,
                        tint = if (isActive) EmeraldSuccess else IndigoPrimary,
                        modifier = Modifier.weight(1f),
                        testTag = "popup_course_active_btn"
                    )
                    CompactPopupButton(
                        label = "Manage Words",
                        onClick = {
                            onDismiss()
                            onManageWords(course.id)
                        },
                        filled = true,
                        tint = IndigoPrimary,
                        modifier = Modifier.weight(1f),
                        testTag = "popup_course_words_btn"
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CompactPopupButton(
                        label = "Edit / Rename",
                        onClick = { isEditing = true },
                        tint = palette.textPrimary,
                        modifier = Modifier.weight(1f),
                        testTag = "popup_course_edit_btn"
                    )
                    CompactPopupButton(
                        label = "Delete",
                        onClick = { confirmDelete = true },
                        tint = Color(0xFFDC2626),
                        modifier = Modifier.weight(1f),
                        testTag = "popup_course_delete_btn"
                    )
                }
            }
        }
    }
}

// =========================================================================
// 3. QUESTION BANK SUMMARY POPUP (RENAME, FILTER QUESTIONS, DELETE BANK)
// =========================================================================

data class QbBankSummaryRow(
    val bankName: String,
    val totalCount: Int,
    val knownCount: Int,
    val confusionCount: Int,
    val unratedCount: Int,
    val topCategory: String
)

@Composable
fun AdminBankDetailPopup(
    summary: QbBankSummaryRow,
    onDismiss: () -> Unit,
    onViewQuestions: (String) -> Unit,
    onRenameBank: (oldName: String, newName: String) -> Unit,
    onDeleteBank: (String) -> Unit
) {
    val palette = LocalAppPalette.current
    var isRenaming by remember { mutableStateOf(false) }
    var newName by remember(summary.bankName) { mutableStateOf(summary.bankName) }
    var confirmDelete by remember { mutableStateOf(false) }

    AdminCompactDetailDialog(
        title = summary.bankName,
        subtitle = "${summary.totalCount} total questions",
        badgeText = "Bank",
        badgeColor = IndigoPrimary,
        onDismiss = onDismiss,
        testTag = "admin_bank_detail_popup"
    ) {
        if (isRenaming) {
            OutlinedTextField(
                value = newName,
                onValueChange = { newName = it },
                label = { Text("New Bank Name", fontSize = 11.5.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CompactPopupButton(
                    label = "Cancel",
                    onClick = { isRenaming = false },
                    tint = palette.textMuted,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        if (newName.isNotBlank() && newName.trim() != summary.bankName) {
                            onRenameBank(summary.bankName, newName.trim())
                            onDismiss()
                        }
                    },
                    enabled = newName.isNotBlank() && newName.trim() != summary.bankName,
                    colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 42.dp)
                ) {
                    Text("Save Name", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            PopupStatStrip(
                items = listOf(
                    "Total" to "${summary.totalCount}",
                    "Known" to "${summary.knownCount}",
                    "Confused" to "${summary.confusionCount}",
                    "New" to "${summary.unratedCount}"
                )
            )
            PopupMetaRow("Top Category", summary.topCategory)

            HorizontalDivider(thickness = 0.6.dp, color = palette.border.copy(alpha = 0.45f))

            if (confirmDelete) {
                Text(
                    text = "Delete all ${summary.totalCount} questions inside \"${summary.bankName}\"?",
                    fontSize = 12.sp,
                    color = Color(0xFFDC2626)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CompactPopupButton(
                        label = "Cancel",
                        onClick = { confirmDelete = false },
                        tint = palette.textMuted,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            onDeleteBank(summary.bankName)
                            onDismiss()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 42.dp)
                    ) {
                        Text("Delete Bank", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                }
            } else {
                CompactPopupButton(
                    label = "View ${summary.totalCount} Questions in Table",
                    onClick = {
                        onViewQuestions(summary.bankName)
                        onDismiss()
                    },
                    filled = true,
                    tint = IndigoPrimary,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "popup_bank_view_questions_btn"
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CompactPopupButton(
                        label = "Rename Bank",
                        onClick = { isRenaming = true },
                        tint = palette.textPrimary,
                        modifier = Modifier.weight(1f),
                        testTag = "popup_bank_rename_btn"
                    )
                    CompactPopupButton(
                        label = "Delete Bank",
                        onClick = { confirmDelete = true },
                        tint = Color(0xFFDC2626),
                        modifier = Modifier.weight(1f),
                        testTag = "popup_bank_delete_btn"
                    )
                }
            }
        }
    }
}

// =========================================================================
// 4. QUESTION DETAIL & INLINE EDIT POPUP
// =========================================================================

@Composable
fun AdminQuestionDetailPopup(
    question: QuestionBankEntity,
    onDismiss: () -> Unit,
    onUpdateQuestion: (QuestionBankEntity) -> Unit,
    onUpdateStatus: (id: String, status: String) -> Unit,
    onDeleteQuestion: (String) -> Unit
) {
    val palette = LocalAppPalette.current
    var isEditing by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    var qText by remember(question.id) { mutableStateOf(question.question) }
    var opt1 by remember(question.id) { mutableStateOf(question.opt1) }
    var opt2 by remember(question.id) { mutableStateOf(question.opt2) }
    var opt3 by remember(question.id) { mutableStateOf(question.opt3) }
    var opt4 by remember(question.id) { mutableStateOf(question.opt4) }
    var answer by remember(question.id) { mutableStateOf(question.answer) }
    var explanation by remember(question.id) { mutableStateOf(question.explanation.orEmpty()) }
    var bankName by remember(question.id) { mutableStateOf(question.bankName) }

    val statusColor = when (question.status) {
        "know" -> EmeraldSuccess
        "confusion" -> Color(0xFFD97706)
        "dont_know" -> Color(0xFFDC2626)
        else -> palette.textMuted
    }

    AdminCompactDetailDialog(
        title = if (isEditing) "Edit Question" else question.bankName.ifBlank { "Question" },
        subtitle = listOfNotNull(
            question.filter1?.takeIf { it.isNotBlank() },
            question.filter2?.takeIf { it.isNotBlank() },
            question.filter3?.takeIf { it.isNotBlank() }
        ).joinToString(" • ").ifBlank { "Attempts: ${question.timesAnswered}" },
        badgeText = question.status.replace("_", " ").replaceFirstChar { it.uppercase() },
        badgeColor = statusColor,
        onDismiss = onDismiss,
        testTag = "admin_question_detail_popup"
    ) {
        if (isEditing) {
            OutlinedTextField(
                value = qText,
                onValueChange = { qText = it },
                label = { Text("Question", fontSize = 11.5.sp) },
                maxLines = 4,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = opt1,
                onValueChange = { opt1 = it },
                label = { Text("Option A", fontSize = 11.5.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = opt2,
                onValueChange = { opt2 = it },
                label = { Text("Option B", fontSize = 11.5.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = opt3,
                onValueChange = { opt3 = it },
                label = { Text("Option C", fontSize = 11.5.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = opt4,
                onValueChange = { opt4 = it },
                label = { Text("Option D", fontSize = 11.5.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = answer,
                onValueChange = { answer = it },
                label = { Text("Correct Answer", fontSize = 11.5.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = explanation,
                onValueChange = { explanation = it },
                label = { Text("Explanation (Optional)", fontSize = 11.5.sp) },
                maxLines = 4,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = bankName,
                onValueChange = { bankName = it },
                label = { Text("Bank Name", fontSize = 11.5.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CompactPopupButton(
                    label = "Cancel",
                    onClick = { isEditing = false },
                    tint = palette.textMuted,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        if (qText.isNotBlank()) {
                            onUpdateQuestion(
                                question.copy(
                                    question = qText.trim(),
                                    opt1 = opt1.trim(),
                                    opt2 = opt2.trim(),
                                    opt3 = opt3.trim(),
                                    opt4 = opt4.trim(),
                                    answer = answer.trim(),
                                    explanation = explanation.trim().ifBlank { null },
                                    bankName = bankName.trim().ifBlank { "General QB" }
                                )
                            )
                            isEditing = false
                            onDismiss()
                        }
                    },
                    enabled = qText.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 42.dp)
                ) {
                    Text("Save", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            if (!question.stem.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (palette.isDark) Color(0xFF1E293B) else Color(0xFFF8FAFC),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = question.stem,
                        fontFamily = selectFontForText(question.stem),
                        fontSize = 11.5.sp,
                        color = palette.textSecondary,
                        modifier = Modifier.padding(8.dp)
                    )
                }
            }

            Text(
                text = question.question,
                fontFamily = selectFontForText(question.question),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary
            )

            val options = listOfNotNull(
                question.opt1.takeIf { it.isNotBlank() }?.let { "A" to it },
                question.opt2.takeIf { it.isNotBlank() }?.let { "B" to it },
                question.opt3.takeIf { it.isNotBlank() }?.let { "C" to it },
                question.opt4.takeIf { it.isNotBlank() }?.let { "D" to it },
                question.opt5.takeIf { it.isNotBlank() }?.let { "E" to it }
            )
            if (options.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    options.forEach { (letter, optText) ->
                        val isCorrect = optText.equals(question.answer.trim(), ignoreCase = true) ||
                            letter.equals(question.answer.trim(), ignoreCase = true)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (isCorrect) EmeraldSuccess.copy(alpha = 0.12f)
                                    else Color.Transparent
                                )
                                .border(
                                    width = 0.6.dp,
                                    color = if (isCorrect) EmeraldSuccess.copy(alpha = 0.5f) else palette.border.copy(alpha = 0.35f),
                                    shape = RoundedCornerShape(6.dp)
                                )
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "$letter.",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isCorrect) EmeraldSuccess else palette.textMuted
                            )
                            Text(
                                text = optText,
                                fontFamily = selectFontForText(optText),
                                fontSize = 12.sp,
                                fontWeight = if (isCorrect) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isCorrect) EmeraldSuccess else palette.textPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            if (isCorrect) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Correct",
                                    tint = EmeraldSuccess,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }

            PopupMetaRow("Answer", question.answer, valueColor = EmeraldSuccess)
            if (!question.explanation.isNullOrBlank()) {
                Text(
                    text = question.explanation,
                    fontFamily = selectFontForText(question.explanation),
                    fontSize = 11.5.sp,
                    color = palette.textSecondary
                )
            }

            // Compact Status Switcher
            Text(
                text = "SET STATUS",
                fontFamily = PoppinsFontFamily,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textMuted
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    "unrated" to "New",
                    "know" to "Known",
                    "confusion" to "Confused",
                    "dont_know" to "Weak"
                ).forEach { (key, label) ->
                    val selected = question.status == key
                    Surface(
                        onClick = { onUpdateStatus(question.id, key) },
                        shape = RoundedCornerShape(6.dp),
                        color = if (selected) IndigoPrimary.copy(alpha = 0.14f) else Color.Transparent,
                        border = BorderStroke(
                            0.7.dp,
                            if (selected) IndigoPrimary else palette.border.copy(alpha = 0.5f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                            Text(
                                text = label,
                                fontFamily = PoppinsFontFamily,
                                fontSize = 10.5.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) IndigoPrimary else palette.textMuted,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            HorizontalDivider(thickness = 0.6.dp, color = palette.border.copy(alpha = 0.45f))

            if (confirmDelete) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CompactPopupButton(
                        label = "Cancel",
                        onClick = { confirmDelete = false },
                        tint = palette.textMuted,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            onDeleteQuestion(question.id)
                            onDismiss()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 42.dp)
                    ) {
                        Text("Confirm Delete", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CompactPopupButton(
                        label = "Edit Question",
                        onClick = { isEditing = true },
                        filled = true,
                        tint = IndigoPrimary,
                        modifier = Modifier.weight(1f),
                        testTag = "popup_question_edit_btn"
                    )
                    CompactPopupButton(
                        label = "Delete",
                        onClick = { confirmDelete = true },
                        tint = Color(0xFFDC2626),
                        modifier = Modifier.weight(1f),
                        testTag = "popup_question_delete_btn"
                    )
                }
            }
        }
    }
}

// =========================================================================
// 5. COMPACT POPUPS FOR MORE TAB (WORDS, ARTICLES, BOOKS)
// =========================================================================

@Composable
fun AdminWordDetailPopup(
    word: VocabularyWordEntity,
    courseTitle: String,
    onDismiss: () -> Unit,
    onClearFlag: (String) -> Unit,
    onDeleteWord: (String) -> Unit
) {
    val palette = LocalAppPalette.current
    var confirmDelete by remember { mutableStateOf(false) }

    AdminCompactDetailDialog(
        title = word.word,
        subtitle = courseTitle,
        badgeText = if (word.isReported) "Flagged" else word.status.replaceFirstChar { it.uppercase() },
        badgeColor = if (word.isReported) Color(0xFFDC2626) else EmeraldSuccess,
        onDismiss = onDismiss,
        testTag = "admin_word_detail_popup"
    ) {
        PopupMetaRow("Meaning", word.meaning)
        if (!word.synonyms.isNullOrBlank()) PopupMetaRow("Synonyms", word.synonyms)
        if (!word.example.isNullOrBlank()) PopupMetaRow("Example", word.example)
        if (word.isReported) {
            PopupMetaRow("Flag Reason", word.reportReason ?: "Reported", valueColor = Color(0xFFDC2626))
        }
        HorizontalDivider(thickness = 0.6.dp, color = palette.border.copy(alpha = 0.45f))

        if (confirmDelete) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CompactPopupButton("Cancel", onClick = { confirmDelete = false }, tint = palette.textMuted, modifier = Modifier.weight(1f))
                Button(
                    onClick = {
                        onDeleteWord(word.id)
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 42.dp)
                ) {
                    Text("Delete", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (word.isReported) {
                    CompactPopupButton(
                        label = "Clear Flag",
                        onClick = {
                            onClearFlag(word.id)
                            onDismiss()
                        },
                        filled = true,
                        tint = IndigoPrimary,
                        modifier = Modifier.weight(1f)
                    )
                }
                CompactPopupButton(
                    label = "Delete Word",
                    onClick = { confirmDelete = true },
                    tint = Color(0xFFDC2626),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
fun AdminArticleDetailPopup(
    article: ArticleEntity,
    onDismiss: () -> Unit,
    onOpenArticle: (ArticleEntity) -> Unit,
    onDeleteArticle: (String) -> Unit
) {
    val palette = LocalAppPalette.current
    var confirmDelete by remember { mutableStateOf(false) }

    AdminCompactDetailDialog(
        title = article.title,
        subtitle = article.websiteName.ifBlank { article.author },
        badgeText = "${article.wordCount} w",
        badgeColor = IndigoPrimary,
        onDismiss = onDismiss,
        testTag = "admin_article_detail_popup"
    ) {
        PopupMetaRow("Author", article.author)
        PopupMetaRow("Source", article.websiteName)
        PopupMetaRow("Created", formatCompactDate(article.createdAt))
        HorizontalDivider(thickness = 0.6.dp, color = palette.border.copy(alpha = 0.45f))

        if (confirmDelete) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CompactPopupButton("Cancel", onClick = { confirmDelete = false }, tint = palette.textMuted, modifier = Modifier.weight(1f))
                Button(
                    onClick = {
                        onDeleteArticle(article.id)
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 42.dp)
                ) {
                    Text("Delete", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CompactPopupButton(
                    label = "Open Reader",
                    onClick = {
                        onDismiss()
                        onOpenArticle(article)
                    },
                    filled = true,
                    tint = IndigoPrimary,
                    modifier = Modifier.weight(1f)
                )
                CompactPopupButton(
                    label = "Delete",
                    onClick = { confirmDelete = true },
                    tint = Color(0xFFDC2626),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
fun AdminBookDetailPopup(
    book: BookEntity,
    onDismiss: () -> Unit,
    onOpenBook: ((BookEntity) -> Unit)? = null,
    onReindexBook: (String) -> Unit,
    onDeleteBook: (BookEntity) -> Unit
) {
    val palette = LocalAppPalette.current
    var confirmDelete by remember { mutableStateOf(false) }

    AdminCompactDetailDialog(
        title = BookHtmlDocumentBuilder.cleanDisplayBookTitle(book.title),
        subtitle = book.author.ifBlank { "Unknown author" },
        badgeText = book.format.uppercase(Locale.US),
        badgeColor = IndigoPrimary,
        onDismiss = onDismiss,
        testTag = "admin_book_detail_popup"
    ) {
        PopupStatStrip(
            items = listOf(
                "Pages" to "${book.totalPages}",
                "Format" to book.format.uppercase(Locale.US),
                "Status" to book.indexStatus.replaceFirstChar { it.uppercase() }
            )
        )
        PopupMetaRow("Subject", book.subject)
        HorizontalDivider(thickness = 0.6.dp, color = palette.border.copy(alpha = 0.45f))

        if (confirmDelete) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CompactPopupButton("Cancel", onClick = { confirmDelete = false }, tint = palette.textMuted, modifier = Modifier.weight(1f))
                Button(
                    onClick = {
                        onDeleteBook(book)
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 42.dp)
                ) {
                    Text("Delete", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            if (onOpenBook != null) {
                CompactPopupButton(
                    label = "Open Reader",
                    onClick = {
                        onDismiss()
                        onOpenBook(book)
                    },
                    filled = true,
                    tint = IndigoPrimary,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CompactPopupButton(
                    label = "Re-index",
                    onClick = {
                        onReindexBook(book.id)
                        onDismiss()
                    },
                    filled = onOpenBook == null,
                    tint = IndigoPrimary,
                    modifier = Modifier.weight(1f)
                )
                CompactPopupButton(
                    label = "Delete Book",
                    onClick = { confirmDelete = true },
                    tint = Color(0xFFDC2626),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
