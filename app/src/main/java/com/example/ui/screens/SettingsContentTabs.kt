package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.ArticleEntity
import com.example.data.model.BookEntity
import com.example.data.model.CourseEntity
import com.example.data.model.QuestionBankEntity
import com.example.data.model.VocabularyWordEntity
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.IndigoPrimary
import com.example.ui.theme.LocalAppPalette
import com.example.ui.theme.PoppinsFontFamily
import com.example.ui.theme.selectFontForText

// -------------------------------------------------------------------
// Unified Settings Section: Library (Courses, Vocabulary, Q. Bank, Articles, Books)
// -------------------------------------------------------------------
@Composable
fun SettingsContentLibraryTab(
    initialSection: String = "courses",
    courses: List<CourseEntity>,
    activeCourseId: String,
    words: List<VocabularyWordEntity>,
    questions: List<QuestionBankEntity>,
    articles: List<ArticleEntity>,
    books: List<BookEntity>,
    isSyncingDrive: Boolean,
    isSyncingQB: Boolean,
    isSyncingArticles: Boolean,
    onSelectCourse: (String) -> Unit,
    onCreateCourse: (String, String?) -> Unit,
    onUpdateCourse: (String, String, String?) -> Unit,
    onDeleteCourse: (String, Boolean) -> Unit,
    onSyncCourses: () -> Unit,
    onBatchImportClick: () -> Unit,
    onAddWordClick: () -> Unit,
    onEditWordClick: (VocabularyWordEntity) -> Unit,
    onUpdateStatusForWords: (List<String>, String) -> Unit,
    onReportWord: (String, Boolean, String?) -> Unit,
    onDeleteWord: (String) -> Unit,
    onSyncQuestionBank: () -> Unit,
    onImportQBFileClick: () -> Unit,
    onUpdateQuestion: (QuestionBankEntity) -> Unit,
    onUpdateQuestionStatus: (String, String) -> Unit,
    onDeleteQuestion: (String) -> Unit,
    onRenameQuestionBank: (String, String) -> Unit,
    onDeleteQuestionBank: (String) -> Unit,
    onClearAllQB: () -> Unit,
    onSyncArticles: () -> Unit,
    onOpenArticle: (ArticleEntity) -> Unit,
    onDeleteArticle: (String) -> Unit,
    onOpenBook: (BookEntity) -> Unit,
    onReindexBook: (String) -> Unit,
    onDeleteBook: (BookEntity) -> Unit
) {
    val palette = LocalAppPalette.current
    var activeSection by remember(initialSection) { mutableStateOf(initialSection) }
    var vocabularyCourseFilterId by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("settings_library_section")
    ) {
        // Unified Sub-Section Selector Strip (Courses, Vocabulary, Q. Bank, Articles, Books)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SettingsCompactFilterPill(
                label = "Courses (${courses.size})",
                selected = activeSection == "courses",
                onClick = { activeSection = "courses" },
                testTag = "settings_library_pill_courses"
            )
            SettingsCompactFilterPill(
                label = "Vocabulary (${words.size})",
                selected = activeSection == "vocabulary",
                onClick = { activeSection = "vocabulary" },
                testTag = "settings_library_pill_vocabulary"
            )
            SettingsCompactFilterPill(
                label = "Q. Bank (${questions.size})",
                selected = activeSection == "qbank",
                onClick = { activeSection = "qbank" },
                testTag = "settings_library_pill_qbank"
            )
            SettingsCompactFilterPill(
                label = "Articles (${articles.size})",
                selected = activeSection == "articles",
                onClick = { activeSection = "articles" },
                testTag = "settings_library_pill_articles"
            )
            SettingsCompactFilterPill(
                label = "Books (${books.size})",
                selected = activeSection == "books",
                onClick = { activeSection = "books" },
                testTag = "settings_library_pill_books"
            )
        }
        HorizontalDivider(thickness = 0.5.dp, color = palette.border.copy(alpha = 0.45f))

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when (activeSection) {
                "courses" -> SettingsCoursesTab(
                    courses = courses,
                    activeCourseId = activeCourseId,
                    words = words,
                    isSyncingDrive = isSyncingDrive,
                    onSelectCourse = onSelectCourse,
                    onCreateCourse = onCreateCourse,
                    onUpdateCourse = onUpdateCourse,
                    onDeleteCourse = onDeleteCourse,
                    onManageCourseWords = { cId ->
                        onSelectCourse(cId)
                        vocabularyCourseFilterId = cId
                        activeSection = "vocabulary"
                    },
                    onSyncCourses = onSyncCourses,
                    onBatchImportClick = onBatchImportClick
                )

                "vocabulary" -> SettingsVocabularyTab(
                    words = words,
                    courses = courses,
                    initialCourseFilterId = vocabularyCourseFilterId,
                    onCourseFilterChanged = { vocabularyCourseFilterId = it },
                    onAddWordClick = onAddWordClick,
                    onEditWordClick = onEditWordClick,
                    onUpdateWordStatus = { id, status -> onUpdateStatusForWords(listOf(id), status) },
                    onClearWordFlag = { id -> onReportWord(id, false, null) },
                    onDeleteWord = onDeleteWord
                )

                "qbank" -> SettingsQuestionBankTab(
                    questions = questions,
                    isSyncingQB = isSyncingQB,
                    onSyncQuestionBank = onSyncQuestionBank,
                    onImportQBFileClick = onImportQBFileClick,
                    onUpdateQuestion = onUpdateQuestion,
                    onUpdateQuestionStatus = onUpdateQuestionStatus,
                    onDeleteQuestion = onDeleteQuestion,
                    onRenameQuestionBank = onRenameQuestionBank,
                    onDeleteQuestionBank = onDeleteQuestionBank,
                    onClearAllQB = onClearAllQB
                )

                "articles" -> SettingsArticlesTab(
                    articles = articles,
                    isSyncingArticles = isSyncingArticles,
                    onSyncArticles = onSyncArticles,
                    onOpenArticle = onOpenArticle,
                    onDeleteArticle = onDeleteArticle
                )

                "books" -> SettingsBooksTab(
                    books = books,
                    onOpenBook = onOpenBook,
                    onReindexBook = onReindexBook,
                    onDeleteBook = onDeleteBook
                )
            }
        }
    }
}

// -------------------------------------------------------------------
// Settings Sub-Tab: Vocabulary (Excel Table + Word Detail/Edit Popup)
// -------------------------------------------------------------------
@Composable
fun SettingsVocabularyTab(
    words: List<VocabularyWordEntity>,
    courses: List<CourseEntity>,
    initialCourseFilterId: String? = null,
    onCourseFilterChanged: (String?) -> Unit = {},
    onAddWordClick: () -> Unit,
    onEditWordClick: (VocabularyWordEntity) -> Unit,
    onUpdateWordStatus: (String, String) -> Unit,
    onClearWordFlag: (String) -> Unit,
    onDeleteWord: (String) -> Unit
) {
    val palette = LocalAppPalette.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedCourseFilter by remember(initialCourseFilterId) { mutableStateOf(initialCourseFilterId) }
    var statusFilter by remember { mutableStateOf("all") } // all | know | confusion | dont_know | unrated | flagged
    var showCourseDropdown by remember { mutableStateOf(false) }
    var selectedWordId by remember { mutableStateOf<String?>(null) }

    val courseNameById = remember(courses) { courses.associate { it.id to it.title } }
    val flaggedCount = remember(words, selectedCourseFilter) {
        words.count { w ->
            (selectedCourseFilter == null || w.courseId == selectedCourseFilter) && w.isReported
        }
    }

    val filteredWords = remember(words, searchQuery, selectedCourseFilter, statusFilter) {
        words.filter { w ->
            val courseMatch = selectedCourseFilter == null || w.courseId == selectedCourseFilter
            val statusMatch = when (statusFilter) {
                "know" -> w.status == "know"
                "confusion" -> w.status == "confusion"
                "dont_know" -> w.status == "dont_know"
                "unrated" -> w.status == "unrated" || w.status.isBlank()
                "flagged" -> w.isReported
                else -> true
            }
            val queryMatch = searchQuery.isBlank() ||
                w.word.contains(searchQuery, ignoreCase = true) ||
                w.meaning.contains(searchQuery, ignoreCase = true) ||
                w.group.contains(searchQuery, ignoreCase = true) ||
                (w.synonyms?.contains(searchQuery, ignoreCase = true) == true) ||
                (courseNameById[w.courseId]?.contains(searchQuery, ignoreCase = true) == true)
            courseMatch && statusMatch && queryMatch
        }
    }

    val columns = remember {
        listOf(
            ExcelColumnSpec("Word", 144.dp),
            ExcelColumnSpec("Meaning", 172.dp),
            ExcelColumnSpec("Course", 124.dp),
            ExcelColumnSpec("Group", 58.dp, TextAlign.Center),
            ExcelColumnSpec("Status", 76.dp, TextAlign.Center)
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SettingsCompactSearchBar(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = "Search words, meanings, groups...",
                modifier = Modifier.weight(1f)
            )
            SettingsCompactToolbarButton(
                label = "+ Add",
                filled = true,
                onClick = onAddWordClick,
                testTag = "settings_vocab_add_btn"
            )
        }

        // Compact Course Dropdown + Status Filter Pills
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box {
                val activeCourseLabel = selectedCourseFilter?.let { courseNameById[it] } ?: "All Courses"
                Surface(
                    onClick = { showCourseDropdown = true },
                    shape = RoundedCornerShape(8.dp),
                    color = if (selectedCourseFilter != null) IndigoPrimary.copy(alpha = 0.12f) else palette.surface,
                    border = BorderStroke(
                        0.7.dp,
                        if (selectedCourseFilter != null) IndigoPrimary.copy(alpha = 0.45f) else palette.border.copy(alpha = 0.55f)
                    ),
                    modifier = Modifier
                        .height(32.dp)
                        .testTag("settings_vocab_course_filter")
                ) {
                    Row(
                        modifier = Modifier.padding(start = 10.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = activeCourseLabel,
                            fontFamily = PoppinsFontFamily,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selectedCourseFilter != null) IndigoPrimary else palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 124.dp)
                        )
                        Icon(
                            imageVector = Icons.Default.ArrowDropDown,
                            contentDescription = "Filter by course",
                            tint = if (selectedCourseFilter != null) IndigoPrimary else palette.textMuted,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                DropdownMenu(
                    expanded = showCourseDropdown,
                    onDismissRequest = { showCourseDropdown = false },
                    containerColor = palette.surface
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "All Courses (${words.size})",
                                fontSize = 12.sp,
                                fontWeight = if (selectedCourseFilter == null) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selectedCourseFilter == null) IndigoPrimary else palette.textPrimary
                            )
                        },
                        onClick = {
                            selectedCourseFilter = null
                            onCourseFilterChanged(null)
                            showCourseDropdown = false
                        }
                    )
                    courses.forEach { c ->
                        val isChosen = selectedCourseFilter == c.id
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = c.title,
                                    fontSize = 12.sp,
                                    fontWeight = if (isChosen) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isChosen) IndigoPrimary else palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            onClick = {
                                selectedCourseFilter = c.id
                                onCourseFilterChanged(c.id)
                                showCourseDropdown = false
                            }
                        )
                    }
                }
            }

            SettingsCompactFilterPill("All", statusFilter == "all") { statusFilter = "all" }
            SettingsCompactFilterPill("Known", statusFilter == "know") { statusFilter = "know" }
            SettingsCompactFilterPill("Confused", statusFilter == "confusion") { statusFilter = "confusion" }
            SettingsCompactFilterPill("Weak", statusFilter == "dont_know") { statusFilter = "dont_know" }
            SettingsCompactFilterPill("New", statusFilter == "unrated") { statusFilter = "unrated" }
            if (flaggedCount > 0 || statusFilter == "flagged") {
                SettingsCompactFilterPill("Flagged ($flaggedCount)", statusFilter == "flagged") { statusFilter = "flagged" }
            }
        }

        AdminExcelTable(
            columns = columns,
            items = filteredWords,
            itemKey = { it.id },
            cellsForItem = { w ->
                val statusLabel = when {
                    w.isReported -> "Flagged"
                    w.status == "know" -> "Known"
                    w.status == "confusion" -> "Confused"
                    w.status == "dont_know" -> "Weak"
                    else -> "New"
                }
                val statusColor = when {
                    w.isReported -> Color(0xFFDC2626)
                    w.status == "know" -> EmeraldSuccess
                    w.status == "confusion" -> Color(0xFFD97706)
                    w.status == "dont_know" -> Color(0xFFDC2626)
                    else -> palette.textMuted
                }
                listOf(
                    ExcelCellSpec(w.word, fontWeight = FontWeight.SemiBold),
                    ExcelCellSpec(w.meaning, color = palette.textSecondary),
                    ExcelCellSpec(courseNameById[w.courseId] ?: "Default", color = palette.textMuted),
                    ExcelCellSpec(w.group.ifBlank { "1" }, color = palette.textSecondary),
                    ExcelCellSpec(statusLabel, color = statusColor, fontWeight = FontWeight.SemiBold)
                )
            },
            onRowClick = { selectedWordId = it.id },
            emptyMessage = "No vocabulary words match your filters.",
            footerLabel = "${filteredWords.size} of ${words.size} words",
            modifier = Modifier.weight(1f),
            tableTestTag = "settings_vocabulary_table"
        )
    }

    val liveWord = remember(words, selectedWordId) {
        selectedWordId?.let { id -> words.find { it.id == id } }
    }
    if (liveWord != null) {
        SettingsWordDetailPopup(
            word = liveWord,
            courseTitle = courseNameById[liveWord.courseId] ?: "Default Course",
            onDismiss = { selectedWordId = null },
            onEdit = {
                selectedWordId = null
                onEditWordClick(liveWord)
            },
            onUpdateStatus = { newStatus -> onUpdateWordStatus(liveWord.id, newStatus) },
            onClearFlag = { onClearWordFlag(liveWord.id) },
            onDelete = {
                onDeleteWord(liveWord.id)
                selectedWordId = null
            }
        )
    }
}

@Composable
private fun SettingsWordDetailPopup(
    word: VocabularyWordEntity,
    courseTitle: String,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onUpdateStatus: (String) -> Unit,
    onClearFlag: () -> Unit,
    onDelete: () -> Unit
) {
    val palette = LocalAppPalette.current
    var confirmDelete by remember { mutableStateOf(false) }

    val badgeText = when {
        word.isReported -> "Flagged"
        word.status == "know" -> "Known"
        word.status == "confusion" -> "Confused"
        word.status == "dont_know" -> "Weak"
        else -> "New"
    }
    val badgeColor = when {
        word.isReported -> Color(0xFFDC2626)
        word.status == "know" -> EmeraldSuccess
        word.status == "confusion" -> Color(0xFFD97706)
        word.status == "dont_know" -> Color(0xFFDC2626)
        else -> IndigoPrimary
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = word.word,
                        fontFamily = selectFontForText(word.word),
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "$courseTitle • Group ${word.group.ifBlank { "1" }}",
                        fontSize = 11.5.sp,
                        color = palette.textMuted
                    )
                }
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = badgeColor.copy(alpha = 0.12f)
                ) {
                    Text(
                        text = badgeText,
                        fontFamily = PoppinsFontFamily,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = badgeColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = word.meaning,
                    fontFamily = selectFontForText(word.meaning),
                    fontSize = 13.5.sp,
                    color = palette.textPrimary
                )
                if (!word.synonyms.isNullOrBlank()) {
                    Text(
                        text = "Synonyms: ${word.synonyms}",
                        fontFamily = selectFontForText(word.synonyms),
                        fontSize = 12.sp,
                        color = palette.textSecondary
                    )
                }
                if (!word.example.isNullOrBlank()) {
                    Text(
                        text = "Example: ${word.example}",
                        fontFamily = selectFontForText(word.example),
                        fontSize = 12.sp,
                        color = palette.textSecondary
                    )
                }
                if (!word.mnemonic.isNullOrBlank()) {
                    Text(
                        text = "Mnemonic: ${word.mnemonic}",
                        fontFamily = selectFontForText(word.mnemonic),
                        fontSize = 12.sp,
                        color = palette.textSecondary
                    )
                }
                if (word.isReported) {
                    Text(
                        text = "Flagged: ${word.reportReason ?: "Reported"}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFFDC2626)
                    )
                }

                HorizontalDivider(thickness = 0.6.dp, color = palette.border.copy(alpha = 0.45f))

                Text(
                    text = "STATUS",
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
                        val selected = word.status == key
                        Surface(
                            onClick = { onUpdateStatus(key) },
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

                if (confirmDelete) {
                    Text(
                        text = "Delete \"${word.word}\" permanently?",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFFDC2626)
                    )
                }
            }
        },
        confirmButton = {
            if (confirmDelete) {
                Button(
                    onClick = onDelete,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Delete", color = Color.White, fontSize = 12.sp)
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (word.isReported) {
                        OutlinedButton(
                            onClick = {
                                onClearFlag()
                                onDismiss()
                            },
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text("Clear Flag", fontSize = 12.sp, color = IndigoPrimary)
                        }
                    }
                    Button(
                        onClick = onEdit,
                        colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("Edit", color = Color.White, fontSize = 12.sp)
                    }
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (!confirmDelete) {
                    TextButton(onClick = { confirmDelete = true }) {
                        Text("Delete", color = Color(0xFFDC2626), fontSize = 12.sp)
                    }
                }
                TextButton(onClick = { if (confirmDelete) confirmDelete = false else onDismiss() }) {
                    Text(if (confirmDelete) "Cancel" else "Close", color = palette.textMuted, fontSize = 12.sp)
                }
            }
        }
    )
}

// -------------------------------------------------------------------
// Settings Tab: Courses (Excel Table + Row Action Popup)
// -------------------------------------------------------------------
@Composable
fun SettingsCoursesTab(
    courses: List<CourseEntity>,
    activeCourseId: String,
    words: List<VocabularyWordEntity>,
    isSyncingDrive: Boolean,
    onSelectCourse: (String) -> Unit,
    onCreateCourse: (String, String?) -> Unit,
    onUpdateCourse: (String, String, String?) -> Unit,
    onDeleteCourse: (String, Boolean) -> Unit,
    onManageCourseWords: (String) -> Unit,
    onSyncCourses: () -> Unit,
    onBatchImportClick: () -> Unit
) {
    val palette = LocalAppPalette.current
    var searchQuery by remember { mutableStateOf("") }
    var showCreateDialog by remember { mutableStateOf(false) }
    var selectedCourseId by remember { mutableStateOf<String?>(null) }

    val wordStatsByCourse = remember(words) {
        words.groupBy { it.courseId }.mapValues { (_, list) ->
            Triple(
                list.size,
                list.count { it.status == "know" },
                list.count { it.isReported }
            )
        }
    }

    val filteredCourses = remember(courses, searchQuery) {
        if (searchQuery.isBlank()) courses
        else courses.filter {
            it.title.contains(searchQuery, ignoreCase = true) ||
                (it.description?.contains(searchQuery, ignoreCase = true) == true)
        }
    }

    val columns = remember {
        listOf(
            ExcelColumnSpec("Course", 168.dp),
            ExcelColumnSpec("Words", 58.dp, TextAlign.End),
            ExcelColumnSpec("Mastered", 74.dp, TextAlign.End),
            ExcelColumnSpec("Flagged", 64.dp, TextAlign.End),
            ExcelColumnSpec("Status", 72.dp, TextAlign.Center),
            ExcelColumnSpec("Description", 164.dp)
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SettingsCompactSearchBar(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = "Search courses...",
                modifier = Modifier.weight(1f)
            )
            SettingsCompactToolbarButton(
                label = "Import",
                onClick = onBatchImportClick,
                testTag = "settings_import_courses_table_btn"
            )
            SettingsCompactToolbarButton(
                label = if (isSyncingDrive) "..." else "Sync",
                enabled = !isSyncingDrive,
                onClick = onSyncCourses,
                testTag = "settings_sync_courses_table_btn"
            )
            SettingsCompactToolbarButton(
                label = "+ New",
                filled = true,
                onClick = { showCreateDialog = true },
                testTag = "settings_add_course_table_btn"
            )
        }

        AdminExcelTable(
            columns = columns,
            items = filteredCourses,
            itemKey = { it.id },
            cellsForItem = { course ->
                val isActive = course.id == activeCourseId
                val (total, mastered, flagged) = wordStatsByCourse[course.id] ?: Triple(0, 0, 0)
                val pct = if (total > 0) (mastered * 100 / total) else 0

                listOf(
                    ExcelCellSpec(course.title, fontWeight = FontWeight.SemiBold),
                    ExcelCellSpec("$total", fontWeight = FontWeight.Medium),
                    ExcelCellSpec(
                        "$mastered ($pct%)",
                        color = if (mastered > 0) EmeraldSuccess else palette.textMuted
                    ),
                    ExcelCellSpec(
                        "$flagged",
                        color = if (flagged > 0) Color(0xFFDC2626) else palette.textMuted,
                        fontWeight = if (flagged > 0) FontWeight.SemiBold else FontWeight.Normal
                    ),
                    ExcelCellSpec(
                        if (isActive) "Active" else "Idle",
                        color = if (isActive) EmeraldSuccess else palette.textMuted,
                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal
                    ),
                    ExcelCellSpec(course.description.orEmpty(), color = palette.textMuted)
                )
            },
            onRowClick = { selectedCourseId = it.id },
            emptyMessage = "No courses found. Tap Sync or Import to load courses.",
            footerLabel = "${filteredCourses.size} courses • ${words.size} total words",
            modifier = Modifier.weight(1f),
            tableTestTag = "settings_courses_table"
        )
    }

    val liveSelectedCourse = remember(courses, selectedCourseId) {
        selectedCourseId?.let { id -> courses.find { it.id == id } }
    }
    if (liveSelectedCourse != null) {
        val (total, mastered, flagged) = wordStatsByCourse[liveSelectedCourse.id] ?: Triple(0, 0, 0)
        AdminCourseDetailPopup(
            course = liveSelectedCourse,
            isActive = liveSelectedCourse.id == activeCourseId,
            wordCount = total,
            masteredCount = mastered,
            flaggedCount = flagged,
            onDismiss = { selectedCourseId = null },
            onSelectCourse = onSelectCourse,
            onManageWords = onManageCourseWords,
            onUpdateCourse = onUpdateCourse,
            onDeleteCourse = onDeleteCourse
        )
    }

    if (showCreateDialog) {
        SettingsCourseFormDialog(
            onDismiss = { showCreateDialog = false },
            onSave = { title, desc ->
                onCreateCourse(title, desc)
                showCreateDialog = false
            }
        )
    }
}

@Composable
private fun SettingsCourseFormDialog(
    onDismiss: () -> Unit,
    onSave: (title: String, description: String?) -> Unit
) {
    val palette = LocalAppPalette.current
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = {
            Text(
                text = "New Course",
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                color = palette.textPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Course Title", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description (optional)", fontSize = 12.sp) },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanTitle = title.trim()
                    if (cleanTitle.isNotEmpty()) {
                        onSave(cleanTitle, description.trim().ifBlank { null })
                    }
                },
                enabled = title.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text("Create", color = Color.White, fontSize = 12.sp)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = palette.textMuted, fontSize = 12.sp)
            }
        }
    )
}

// -------------------------------------------------------------------
// Settings Tab: Question Bank (Banks + Questions Excel Sheets)
// -------------------------------------------------------------------
@Composable
fun SettingsQuestionBankTab(
    questions: List<QuestionBankEntity>,
    isSyncingQB: Boolean,
    onSyncQuestionBank: () -> Unit,
    onImportQBFileClick: () -> Unit,
    onUpdateQuestion: (QuestionBankEntity) -> Unit,
    onUpdateQuestionStatus: (String, String) -> Unit,
    onDeleteQuestion: (String) -> Unit,
    onRenameQuestionBank: (String, String) -> Unit,
    onDeleteQuestionBank: (String) -> Unit,
    onClearAllQB: () -> Unit
) {
    val palette = LocalAppPalette.current
    var sheetMode by remember { mutableStateOf("banks") } // "banks" | "questions"
    var searchQuery by remember { mutableStateOf("") }
    var activeBankFilter by remember { mutableStateOf<String?>(null) }
    var selectedBankSummary by remember { mutableStateOf<QbBankSummaryRow?>(null) }
    var selectedQuestionId by remember { mutableStateOf<String?>(null) }
    var showClearQbConfirm by remember { mutableStateOf(false) }

    val bankSummaries = remember(questions) {
        questions
            .groupBy { it.bankName.ifBlank { "General QB" } }
            .map { (name, items) ->
                val topCat = items
                    .mapNotNull { it.filter1?.takeIf { f -> f.isNotBlank() } }
                    .groupingBy { it }
                    .eachCount()
                    .maxByOrNull { it.value }
                    ?.key
                    ?: "—"
                QbBankSummaryRow(
                    bankName = name,
                    totalCount = items.size,
                    knownCount = items.count { it.status == "know" },
                    confusionCount = items.count { it.status == "confusion" || it.status == "dont_know" },
                    unratedCount = items.count { it.status == "unrated" || it.status.isBlank() },
                    topCategory = topCat
                )
            }
            .sortedBy { it.bankName }
    }

    val filteredBanks = remember(bankSummaries, searchQuery) {
        if (searchQuery.isBlank()) bankSummaries
        else bankSummaries.filter {
            it.bankName.contains(searchQuery, ignoreCase = true) ||
                it.topCategory.contains(searchQuery, ignoreCase = true)
        }
    }

    val filteredQuestions = remember(questions, searchQuery, activeBankFilter) {
        questions.filter { q ->
            val bankMatch = activeBankFilter == null ||
                q.bankName.ifBlank { "General QB" } == activeBankFilter
            val qMatch = searchQuery.isBlank() ||
                q.question.contains(searchQuery, ignoreCase = true) ||
                q.answer.contains(searchQuery, ignoreCase = true) ||
                q.bankName.contains(searchQuery, ignoreCase = true) ||
                (q.filter1?.contains(searchQuery, ignoreCase = true) == true)
            bankMatch && qMatch
        }
    }

    val bankColumns = remember {
        listOf(
            ExcelColumnSpec("Bank Name", 172.dp),
            ExcelColumnSpec("Total", 56.dp, TextAlign.End),
            ExcelColumnSpec("Known", 58.dp, TextAlign.End),
            ExcelColumnSpec("Weak", 56.dp, TextAlign.End),
            ExcelColumnSpec("New", 54.dp, TextAlign.End),
            ExcelColumnSpec("Top Category", 120.dp)
        )
    }

    val questionColumns = remember {
        listOf(
            ExcelColumnSpec("Question", 210.dp),
            ExcelColumnSpec("Answer", 118.dp),
            ExcelColumnSpec("Bank", 120.dp),
            ExcelColumnSpec("Category", 100.dp),
            ExcelColumnSpec("Status", 76.dp, TextAlign.Center)
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SettingsCompactSearchBar(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = if (sheetMode == "banks") "Search banks..." else "Search questions...",
                modifier = Modifier.weight(1f)
            )
            SettingsCompactToolbarButton(
                label = "File",
                onClick = onImportQBFileClick,
                testTag = "settings_qb_import_file_btn"
            )
            SettingsCompactToolbarButton(
                label = if (isSyncingQB) "..." else "Sync",
                filled = true,
                enabled = !isSyncingQB,
                onClick = onSyncQuestionBank,
                testTag = "settings_qb_sync_btn"
            )
            if (questions.isNotEmpty()) {
                SettingsCompactToolbarButton(
                    label = "Clear",
                    tint = Color(0xFFDC2626),
                    onClick = { showClearQbConfirm = true },
                    testTag = "settings_qb_clear_btn"
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SettingsCompactFilterPill(
                label = "Banks (${bankSummaries.size})",
                selected = sheetMode == "banks",
                onClick = { sheetMode = "banks" }
            )
            SettingsCompactFilterPill(
                label = "Questions (${questions.size})",
                selected = sheetMode == "questions",
                onClick = { sheetMode = "questions" }
            )
            if (sheetMode == "questions" && activeBankFilter != null) {
                Surface(
                    onClick = { activeBankFilter = null },
                    shape = RoundedCornerShape(8.dp),
                    color = IndigoPrimary.copy(alpha = 0.12f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = activeBankFilter!!,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = IndigoPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Clear bank filter",
                            tint = IndigoPrimary,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }
        }

        if (sheetMode == "banks") {
            AdminExcelTable(
                columns = bankColumns,
                items = filteredBanks,
                itemKey = { it.bankName },
                cellsForItem = { b ->
                    listOf(
                        ExcelCellSpec(b.bankName, fontWeight = FontWeight.SemiBold),
                        ExcelCellSpec("${b.totalCount}", fontWeight = FontWeight.Medium),
                        ExcelCellSpec("${b.knownCount}", color = if (b.knownCount > 0) EmeraldSuccess else palette.textMuted),
                        ExcelCellSpec("${b.confusionCount}", color = if (b.confusionCount > 0) Color(0xFFD97706) else palette.textMuted),
                        ExcelCellSpec("${b.unratedCount}", color = palette.textMuted),
                        ExcelCellSpec(b.topCategory, color = palette.textMuted)
                    )
                },
                onRowClick = { selectedBankSummary = it },
                emptyMessage = "No question banks yet. Tap Sync or File to import.",
                footerLabel = "${filteredBanks.size} banks • ${questions.size} questions",
                modifier = Modifier.weight(1f),
                tableTestTag = "settings_qb_banks_table"
            )
        } else {
            AdminExcelTable(
                columns = questionColumns,
                items = filteredQuestions,
                itemKey = { it.id },
                cellsForItem = { q ->
                    val statusLabel = when (q.status) {
                        "know" -> "Known"
                        "confusion" -> "Confused"
                        "dont_know" -> "Weak"
                        else -> "New"
                    }
                    val statusColor = when (q.status) {
                        "know" -> EmeraldSuccess
                        "confusion" -> Color(0xFFD97706)
                        "dont_know" -> Color(0xFFDC2626)
                        else -> palette.textMuted
                    }
                    listOf(
                        ExcelCellSpec(q.question, fontWeight = FontWeight.Medium),
                        ExcelCellSpec(q.answer, color = EmeraldSuccess, fontWeight = FontWeight.SemiBold),
                        ExcelCellSpec(q.bankName.ifBlank { "General QB" }, color = palette.textMuted),
                        ExcelCellSpec(q.filter1.orEmpty(), color = palette.textMuted),
                        ExcelCellSpec(statusLabel, color = statusColor, fontWeight = FontWeight.SemiBold)
                    )
                },
                onRowClick = { selectedQuestionId = it.id },
                emptyMessage = "No matching questions found",
                footerLabel = "${filteredQuestions.size} of ${questions.size} questions",
                modifier = Modifier.weight(1f),
                tableTestTag = "settings_qb_questions_table"
            )
        }
    }

    if (selectedBankSummary != null) {
        val currentBank = bankSummaries.find { it.bankName == selectedBankSummary!!.bankName } ?: selectedBankSummary!!
        AdminBankDetailPopup(
            summary = currentBank,
            onDismiss = { selectedBankSummary = null },
            onViewQuestions = { bankName ->
                activeBankFilter = bankName
                sheetMode = "questions"
            },
            onRenameBank = onRenameQuestionBank,
            onDeleteBank = onDeleteQuestionBank
        )
    }

    val liveSelectedQuestion = remember(questions, selectedQuestionId) {
        selectedQuestionId?.let { id -> questions.find { it.id == id } }
    }
    if (liveSelectedQuestion != null) {
        AdminQuestionDetailPopup(
            question = liveSelectedQuestion,
            onDismiss = { selectedQuestionId = null },
            onUpdateQuestion = onUpdateQuestion,
            onUpdateStatus = onUpdateQuestionStatus,
            onDeleteQuestion = onDeleteQuestion
        )
    }

    if (showClearQbConfirm) {
        AlertDialog(
            onDismissRequest = { showClearQbConfirm = false },
            containerColor = palette.surface,
            title = { Text("Clear Question Bank", fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = palette.textPrimary) },
            text = { Text("Delete all ${questions.size} questions?", fontSize = 12.5.sp, color = palette.textSecondary) },
            confirmButton = {
                Button(
                    onClick = {
                        onClearAllQB()
                        showClearQbConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Clear All", color = Color.White, fontSize = 12.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearQbConfirm = false }) { Text("Cancel", color = palette.textMuted) }
            }
        )
    }
}

// -------------------------------------------------------------------
// Settings Tab: Articles (Excel Table + Open/Delete Popup)
// -------------------------------------------------------------------
@Composable
fun SettingsArticlesTab(
    articles: List<ArticleEntity>,
    isSyncingArticles: Boolean,
    onSyncArticles: () -> Unit,
    onOpenArticle: (ArticleEntity) -> Unit,
    onDeleteArticle: (String) -> Unit
) {
    val palette = LocalAppPalette.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedArticleId by remember { mutableStateOf<String?>(null) }

    val filteredArticles = remember(articles, searchQuery) {
        articles.filter { a ->
            searchQuery.isBlank() ||
                a.title.contains(searchQuery, ignoreCase = true) ||
                a.author.contains(searchQuery, ignoreCase = true) ||
                a.websiteName.contains(searchQuery, ignoreCase = true)
        }
    }

    val cols = remember {
        listOf(
            ExcelColumnSpec("Title", 190.dp),
            ExcelColumnSpec("Source / Author", 130.dp),
            ExcelColumnSpec("Words", 64.dp, TextAlign.End)
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SettingsCompactSearchBar(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = "Search articles...",
                modifier = Modifier.weight(1f)
            )
            SettingsCompactToolbarButton(
                label = if (isSyncingArticles) "..." else "Sync",
                filled = true,
                enabled = !isSyncingArticles,
                onClick = onSyncArticles,
                testTag = "settings_articles_sync_btn"
            )
        }

        AdminExcelTable(
            columns = cols,
            items = filteredArticles,
            itemKey = { it.id },
            cellsForItem = { a ->
                listOf(
                    ExcelCellSpec(a.title, fontWeight = FontWeight.SemiBold),
                    ExcelCellSpec(a.websiteName.ifBlank { a.author }, color = palette.textMuted),
                    ExcelCellSpec("${a.wordCount}", color = palette.textSecondary)
                )
            },
            onRowClick = { selectedArticleId = it.id },
            emptyMessage = "No articles saved yet",
            footerLabel = "${filteredArticles.size} of ${articles.size} articles",
            modifier = Modifier.weight(1f),
            tableTestTag = "settings_articles_table"
        )
    }

    val liveArticle = remember(articles, selectedArticleId) {
        selectedArticleId?.let { id -> articles.find { it.id == id } }
    }
    if (liveArticle != null) {
        AdminArticleDetailPopup(
            article = liveArticle,
            onDismiss = { selectedArticleId = null },
            onOpenArticle = onOpenArticle,
            onDeleteArticle = onDeleteArticle
        )
    }
}

// -------------------------------------------------------------------
// Settings Tab: Books (Excel Table + Open/Re-index/Delete Popup)
// -------------------------------------------------------------------
@Composable
fun SettingsBooksTab(
    books: List<BookEntity>,
    onOpenBook: (BookEntity) -> Unit,
    onReindexBook: (String) -> Unit,
    onDeleteBook: (BookEntity) -> Unit
) {
    val palette = LocalAppPalette.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedBookId by remember { mutableStateOf<String?>(null) }

    val filteredBooks = remember(books, searchQuery) {
        books.filter { b ->
            searchQuery.isBlank() ||
                b.title.contains(searchQuery, ignoreCase = true) ||
                b.author.contains(searchQuery, ignoreCase = true) ||
                b.subject.contains(searchQuery, ignoreCase = true)
        }
    }

    val cols = remember {
        listOf(
            ExcelColumnSpec("Book Title", 180.dp),
            ExcelColumnSpec("Format", 64.dp, TextAlign.Center),
            ExcelColumnSpec("Pages", 56.dp, TextAlign.End),
            ExcelColumnSpec("Status", 78.dp, TextAlign.Center)
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SettingsCompactSearchBar(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = "Search books by title, author, subject...",
            modifier = Modifier.fillMaxWidth()
        )

        AdminExcelTable(
            columns = cols,
            items = filteredBooks,
            itemKey = { it.id },
            cellsForItem = { b ->
                listOf(
                    ExcelCellSpec(BookHtmlDocumentBuilder.cleanDisplayBookTitle(b.title), fontWeight = FontWeight.SemiBold),
                    ExcelCellSpec(b.format.uppercase(), color = IndigoPrimary, fontWeight = FontWeight.Medium),
                    ExcelCellSpec("${b.totalPages}", color = palette.textSecondary),
                    ExcelCellSpec(b.indexStatus.replaceFirstChar { it.uppercase() }, color = palette.textMuted)
                )
            },
            onRowClick = { selectedBookId = it.id },
            emptyMessage = "No offline books found",
            footerLabel = "${filteredBooks.size} of ${books.size} books",
            modifier = Modifier.weight(1f),
            tableTestTag = "settings_books_table"
        )
    }

    val liveBook = remember(books, selectedBookId) {
        selectedBookId?.let { id -> books.find { it.id == id } }
    }
    if (liveBook != null) {
        AdminBookDetailPopup(
            book = liveBook,
            onDismiss = { selectedBookId = null },
            onOpenBook = onOpenBook,
            onReindexBook = onReindexBook,
            onDeleteBook = onDeleteBook
        )
    }
}

// -------------------------------------------------------------------
// Shared Compact Controls (Reused by Settings Content Tabs & Exam Screen)
// -------------------------------------------------------------------
@Composable
fun SettingsCompactSearchBar(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    val palette = LocalAppPalette.current
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = palette.surface,
        border = BorderStroke(0.7.dp, palette.border.copy(alpha = 0.6f)),
        modifier = modifier.height(42.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = "Search",
                tint = palette.textMuted,
                modifier = Modifier.size(16.dp)
            )
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        fontSize = 12.sp,
                        color = palette.textMuted.copy(alpha = 0.7f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = LocalTextStyle.current.copy(
                        fontSize = 12.5.sp,
                        color = palette.textPrimary
                    ),
                    cursorBrush = SolidColor(IndigoPrimary),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (value.isNotEmpty()) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Clear search",
                    tint = palette.textMuted,
                    modifier = Modifier
                        .size(16.dp)
                        .clickable { onValueChange("") }
                )
            }
        }
    }
}

@Composable
fun SettingsCompactToolbarButton(
    label: String,
    onClick: () -> Unit,
    filled: Boolean = false,
    enabled: Boolean = true,
    tint: Color = IndigoPrimary,
    testTag: String = ""
) {
    val mod = Modifier
        .height(42.dp)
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
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
            modifier = mod
        ) {
            Text(label, fontFamily = PoppinsFontFamily, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(0.7.dp, tint.copy(alpha = 0.45f)),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
            modifier = mod
        ) {
            Text(label, fontFamily = PoppinsFontFamily, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = tint)
        }
    }
}

@Composable
fun SettingsCompactFilterPill(
    label: String,
    selected: Boolean,
    testTag: String = "",
    onClick: () -> Unit
) {
    val palette = LocalAppPalette.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (selected) IndigoPrimary else palette.surface,
        border = if (selected) null else BorderStroke(0.7.dp, palette.border.copy(alpha = 0.55f)),
        modifier = Modifier
            .height(34.dp)
            .let { if (testTag.isNotBlank()) it.testTag(testTag) else it }
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                fontFamily = PoppinsFontFamily,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) Color.White else palette.textSecondary
            )
        }
    }
}
