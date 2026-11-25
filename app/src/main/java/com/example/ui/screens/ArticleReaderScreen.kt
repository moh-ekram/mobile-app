package com.example.ui.screens

import android.net.Uri
import android.provider.OpenableColumns
import android.speech.tts.TextToSpeech
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.model.ArticleBookGroupEntity
import com.example.data.model.ArticleEntity
import com.example.data.model.CourseEntity
import com.example.data.model.VocabularyWordEntity
import com.example.data.parser.ArticleParser
import com.example.data.parser.ParsedArticleItem
import com.example.data.pdf.ArticleRichContentParser
import com.example.ui.components.MinimalAllToggleTile
import com.example.ui.components.MinimalOptionGrid
import com.example.ui.components.MinimalStatusIconButton
import com.example.ui.theme.*
import java.util.Locale
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import coil.compose.AsyncImage
import com.example.data.pdf.ArticleContentBlock
import java.net.URI
import org.json.JSONObject
import org.json.JSONArray
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ArticleReaderScreen(
    articles: List<ArticleEntity>,
    activeArticle: ArticleEntity?,
    words: List<VocabularyWordEntity>,
    courses: List<CourseEntity> = emptyList(),
    bookGroups: List<ArticleBookGroupEntity> = emptyList(),
    isSyncing: Boolean = false,
    syncUrl: String = "",
    pendingSharedTextOrUrl: String? = null,
    onClearPendingShared: () -> Unit = {},
    onSync: (String) -> Unit = {},
    onSetSyncUrl: (String) -> Unit = {},
    onSelectArticle: (ArticleEntity?) -> Unit,
    onSaveArticle: (title: String, content: String, author: String, id: String?) -> Unit,
    onSaveParsedArticle: (ParsedArticleItem) -> Unit = { item ->
        onSaveArticle(item.title, item.content, item.author, null)
    },
    onSaveArticlesBatch: (List<Triple<String, String, String>>) -> Unit = { list ->
        list.forEach { (t, c, a) -> onSaveArticle(t, c, a, null) }
    },
    onSaveParsedArticlesBatch: (List<ParsedArticleItem>) -> Unit = { items ->
        onSaveArticlesBatch(items.map { Triple(it.title, it.content, it.author) })
    },
    onDeleteArticle: (String) -> Unit,
    onRateWord: (wordId: String, status: String) -> Unit,
    onSaveBookGroup: (title: String, subtitle: String, articleIds: List<String>, existingId: String?) -> Unit = { _, _, _, _ -> },
    onDeleteBookGroup: (String) -> Unit = {},
    onAddSampleData: () -> Unit = {},
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showReaderSettingsDialog by remember { mutableStateOf(false) }

    BackHandler {
        if (activeArticle != null) {
            onSelectArticle(null)
        } else {
            onBack()
        }
    }

    Scaffold(
        topBar = {
            if (activeArticle == null) {
                TopAppBar(
                    title = {
                        Text(
                            text = "Articles",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = SlateText
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = SlateText)
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { showReaderSettingsDialog = true },
                            modifier = Modifier.testTag("articles_settings_button")
                        ) {
                            if (isSyncing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = IndigoPrimary
                                )
                            } else {
                                Icon(Icons.Default.Settings, contentDescription = "Articles Settings", tint = SlateText)
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White)
                )
            }
        }
    ) { innerPadding ->
        ArticleReaderView(
            articles = articles,
            activeArticle = activeArticle,
            words = words,
            courses = courses,
            bookGroups = bookGroups,
            isSyncing = isSyncing,
            syncUrl = syncUrl,
            pendingSharedTextOrUrl = pendingSharedTextOrUrl,
            onClearPendingShared = onClearPendingShared,
            onSync = onSync,
            onSetSyncUrl = onSetSyncUrl,
            onSelectArticle = onSelectArticle,
            onSaveArticle = onSaveArticle,
            onSaveParsedArticle = onSaveParsedArticle,
            onSaveArticlesBatch = onSaveArticlesBatch,
            onSaveParsedArticlesBatch = onSaveParsedArticlesBatch,
            onDeleteArticle = onDeleteArticle,
            onRateWord = onRateWord,
            onSaveBookGroup = onSaveBookGroup,
            onDeleteBookGroup = onDeleteBookGroup,
            onAddSampleData = onAddSampleData,
            showReaderSettingsFromParent = showReaderSettingsDialog,
            onDismissReaderSettings = { showReaderSettingsDialog = false },
            showInlineSettingsButton = false,
            modifier = if (activeArticle == null) Modifier.padding(innerPadding) else Modifier.statusBarsPadding()
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ArticleReaderView(
    articles: List<ArticleEntity>,
    activeArticle: ArticleEntity?,
    words: List<VocabularyWordEntity>,
    courses: List<CourseEntity> = emptyList(),
    bookGroups: List<ArticleBookGroupEntity> = emptyList(),
    isSyncing: Boolean = false,
    syncUrl: String = "",
    pendingSharedTextOrUrl: String? = null,
    onClearPendingShared: () -> Unit = {},
    onSync: (String) -> Unit = {},
    onSetSyncUrl: (String) -> Unit = {},
    onSelectArticle: (ArticleEntity?) -> Unit,
    onSaveArticle: (title: String, content: String, author: String, id: String?) -> Unit,
    onSaveParsedArticle: (ParsedArticleItem) -> Unit = { item ->
        onSaveArticle(item.title, item.content, item.author, null)
    },
    onSaveArticlesBatch: (List<Triple<String, String, String>>) -> Unit = { list ->
        list.forEach { (t, c, a) -> onSaveArticle(t, c, a, null) }
    },
    onSaveParsedArticlesBatch: (List<ParsedArticleItem>) -> Unit = { items ->
        onSaveArticlesBatch(items.map { Triple(it.title, it.content, it.author) })
    },
    onDeleteArticle: (String) -> Unit,
    onRateWord: (wordId: String, status: String) -> Unit,
    onSaveBookGroup: (title: String, subtitle: String, articleIds: List<String>, existingId: String?) -> Unit = { _, _, _, _ -> },
    onDeleteBookGroup: (String) -> Unit = {},
    onAddSampleData: () -> Unit = {},
    showAddDialogFromParent: Boolean = false,
    initialAddDialogTabFromParent: Int = 0,
    onDismissAddDialog: () -> Unit = {},
    showSyncDialogFromParent: Boolean = false,
    onDismissSyncDialog: () -> Unit = {},
    showReaderSettingsFromParent: Boolean = false,
    onDismissReaderSettings: () -> Unit = {},
    showBookStudioFromParent: Boolean = false,
    onDismissBookStudio: () -> Unit = {},
    showInlineSettingsButton: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showAddDialog by remember { mutableStateOf(false) }
    var localAddDialogTab by remember { mutableIntStateOf(0) }
    var showEditDialog by remember { mutableStateOf(false) }
    var showSyncDialog by remember { mutableStateOf(false) }
    var showLocalReaderSettings by remember { mutableStateOf(false) }
    var showCourseFilterDialog by remember { mutableStateOf(false) }
    var articlePendingDelete by remember { mutableStateOf<ArticleEntity?>(null) }
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedBookArticleIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var showLocalBookStudio by remember { mutableStateOf(false) }
    var studioInitialSelectedIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var pdfPreviewRequest by remember { mutableStateOf<Triple<String, String, List<ArticleEntity>>?>(null) }
    val readerScope = rememberCoroutineScope()
    var isExtractingSharedArticle by remember { mutableStateOf(false) }
    var sharedArticleError by remember { mutableStateOf<String?>(null) }

    // Course selection persistence
    val coursePrefs = remember { context.getSharedPreferences("reader_course_prefs", Context.MODE_PRIVATE) }
    var selectedCourseIds by remember {
        mutableStateOf<Set<String>>(coursePrefs.getStringSet("selected_courses", emptySet()) ?: emptySet())
    }

    // Blocked words persistence
    val blockedWordsPrefs = remember { context.getSharedPreferences("reader_blocked_words_prefs", Context.MODE_PRIVATE) }
    var blockedWordsSet by remember {
        mutableStateOf<Set<String>>(blockedWordsPrefs.getStringSet("blocked_words", emptySet()) ?: emptySet())
    }
    var wordToBlockConfirmation by remember { mutableStateOf<VocabularyWordEntity?>(null) }

    // Matched words for popup (supports sequential multi-course matches)
    var matchedWordsForPopup by remember { mutableStateOf<List<VocabularyWordEntity>>(emptyList()) }
    var popupWordIndex by remember { mutableIntStateOf(0) }
    val selectedWordForDetails = matchedWordsForPopup.getOrNull(popupWordIndex)

    val isAdding = showAddDialog || showAddDialogFromParent
    val isSyncingDialogVisible = showSyncDialog || showSyncDialogFromParent
    val isReaderSettingsVisible = showLocalReaderSettings || showReaderSettingsFromParent

    // Reader Display Settings State (Persisted in SharedPreferences)
    val readerPrefs = remember { context.getSharedPreferences("reader_display_prefs", Context.MODE_PRIVATE) }
    var readerFontSize by remember { mutableFloatStateOf(readerPrefs.getFloat("reader_font_size", 16f)) }
    var readerPaddingDp by remember { mutableIntStateOf(readerPrefs.getInt("reader_padding_dp", 8)) }
    var readerLineSpacing by remember { mutableFloatStateOf(readerPrefs.getFloat("reader_line_spacing", 1.6f)) }
    var readerFontFamily by remember { mutableStateOf(readerPrefs.getString("reader_font_family", "serif") ?: "serif") }
    var readerHighlightBold by remember { mutableStateOf(readerPrefs.getString("reader_highlight_bold", "bold") ?: "bold") }
    var readerJustify by remember { mutableStateOf(readerPrefs.getBoolean("reader_justify", false)) }
    var isReaderNightMode by remember { mutableStateOf(readerPrefs.getBoolean("reader_night_mode", false)) }
    var isContinuousScroll by remember { mutableStateOf(readerPrefs.getBoolean("reader_continuous_scroll", true)) }
    var isBookmarked by remember { mutableStateOf(false) }
    var isSpeaking by remember { mutableStateOf(false) }
    var showReadingControlsSheet by remember { mutableStateOf(false) }
    var showChaptersDropdown by remember { mutableStateOf(false) }

    // Word Match Filter State (Persisted in SharedPreferences)
    // matchMode: "full" (পূর্ণ শব্দ) vs "partial" (শব্দাংশ)
    var readerMatchMode by remember {
        mutableStateOf(readerPrefs.getString("reader_match_mode", "full") ?: "full")
    }
    // minWordLength: "3", "4", "5", "5+"
    var readerMinWordLength by remember {
        mutableStateOf(readerPrefs.getString("reader_min_word_length", "3") ?: "3")
    }
    var showWordMatchFilterDialog by remember { mutableStateOf(false) }

    // TTS engine for audio pronunciation
    var tts: TextToSpeech? by remember { mutableStateOf(null) }
    DisposableEffect(Unit) {
        val engine = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                // Initialized
            }
        }
        engine.language = Locale.US
        tts = engine
        onDispose {
            engine.stop()
            engine.shutdown()
        }
    }

    val currentArticle = activeArticle

    // Intercept back button when reading an article or dismiss popup if open
    LaunchedEffect(currentArticle?.id) {
        matchedWordsForPopup = emptyList()
        popupWordIndex = 0
    }

    BackHandler(enabled = currentArticle != null || matchedWordsForPopup.isNotEmpty() || isSelectionMode) {
        if (matchedWordsForPopup.isNotEmpty()) {
            matchedWordsForPopup = emptyList()
            popupWordIndex = 0
        } else if (currentArticle != null) {
            onSelectArticle(null)
        } else if (isSelectionMode) {
            isSelectionMode = false
            selectedBookArticleIds = emptyList()
        }
    }

    fun getPlace1(w: VocabularyWordEntity): String {
        if (!w.customPlacesJson.isNullOrBlank()) {
            try {
                val json = JSONObject(w.customPlacesJson)
                val keys = json.keys()
                val entries = mutableListOf<Pair<String, String>>()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = json.optString(k, "").trim()
                    if (v.isNotBlank()) entries.add(k to v)
                }
                for ((k, v) in entries) {
                    val kClean = k.lowercase().replace("_", "").replace(" ", "").replace("-", "")
                    if (kClean == "place1" || kClean.startsWith("place1") || kClean == "word") {
                        return v
                    }
                }
                if (entries.isNotEmpty()) {
                    return entries[0].second
                }
            } catch (_: Exception) {}
        }
        return w.word.trim()
    }

    fun getPlace2(w: VocabularyWordEntity): String {
        if (!w.customPlacesJson.isNullOrBlank()) {
            try {
                val json = JSONObject(w.customPlacesJson)
                val keys = json.keys()
                val entries = mutableListOf<Pair<String, String>>()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = json.optString(k, "").trim()
                    if (v.isNotBlank()) entries.add(k to v)
                }
                for ((k, v) in entries) {
                    val kClean = k.lowercase().replace("_", "").replace(" ", "").replace("-", "")
                    if (kClean == "place2" || kClean.startsWith("place2") ||
                        kClean.contains("meaning") || kClean.contains("definition") || kClean.contains("translation")
                    ) {
                        return v
                    }
                }
                if (entries.size >= 2) {
                    return entries[1].second
                }
            } catch (_: Exception) {}
        }
        return w.meaning.trim()
    }

    fun getPlace3(w: VocabularyWordEntity): String {
        if (!w.customPlacesJson.isNullOrBlank()) {
            try {
                val json = JSONObject(w.customPlacesJson)
                val keys = json.keys()
                val entries = mutableListOf<Pair<String, String>>()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = json.optString(k, "").trim()
                    if (v.isNotBlank()) entries.add(k to v)
                }
                // 1. Explicit key: place3 or place 3
                for ((k, v) in entries) {
                    val kClean = k.lowercase().replace("_", "").replace(" ", "").replace("-", "")
                    if (kClean == "place3" || kClean.startsWith("place3")) {
                        return v
                    }
                }
                // 2. Semantic key: synonym, example, sentence
                for ((k, v) in entries) {
                    val kLower = k.lowercase()
                    if (kLower.contains("synonym") || kLower.contains("example") || kLower.contains("sentence")) {
                        return v
                    }
                }
                // 3. Positional fallback: 3rd column
                if (entries.size >= 3) {
                    return entries[2].second
                }
            } catch (_: Exception) {}
        }
        // Entity fields fallback
        return (w.synonyms?.ifBlank { null } ?: w.example?.ifBlank { null } ?: w.extraMeaning ?: "").trim()
    }

    fun getPlaceLabelAndValue(w: VocabularyWordEntity, placeNumber: Int, course: CourseEntity?): Pair<String, String> {
        var courseHeaderLabel: String? = null
        if (!course?.columnHeadersJson.isNullOrBlank()) {
            try {
                val arr = JSONArray(course.columnHeadersJson)
                for (i in 0 until arr.length()) {
                    val h = arr.getString(i).trim()
                    val hClean = h.lowercase().replace("_", "").replace(" ", "").replace("-", "")
                    if (hClean.startsWith("place$placeNumber")) {
                        courseHeaderLabel = h
                        break
                    }
                }
                if (courseHeaderLabel == null && placeNumber - 1 in 0 until arr.length()) {
                    courseHeaderLabel = arr.getString(placeNumber - 1).trim()
                }
            } catch (_: Exception) {}
        }

        var rawKey: String? = null
        var foundVal: String? = null

        if (!w.customPlacesJson.isNullOrBlank()) {
            try {
                val json = JSONObject(w.customPlacesJson)
                val entries = mutableListOf<Pair<String, String>>()
                val keys = json.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = json.optString(k, "").trim()
                    if (v.isNotBlank()) entries.add(k to v)
                }

                // 1. Explicit key match for place$placeNumber
                for ((k, v) in entries) {
                    val kClean = k.lowercase().replace("_", "").replace(" ", "").replace("-", "")
                    if (kClean.startsWith("place$placeNumber")) {
                        rawKey = k
                        foundVal = v
                        break
                    }
                }

                // 2. Semantic key match
                if (foundVal == null) {
                    for ((k, v) in entries) {
                        val kLower = k.lowercase()
                        val match = when (placeNumber) {
                            1 -> kLower == "word" || kLower.contains("term") || kLower.contains("vocabulary") || kLower.contains("headword")
                            2 -> kLower.contains("meaning") || kLower.contains("definition") || kLower.contains("translation") || kLower.contains("bangla") || kLower.contains("অর্থ")
                            3 -> kLower.contains("synonym") || kLower.contains("example") || kLower.contains("sentence") || kLower.contains("notes")
                            else -> false
                        }
                        if (match) {
                            rawKey = k
                            foundVal = v
                            break
                        }
                    }
                }

                // 3. Positional fallback from customPlacesJson entries
                if (foundVal == null && placeNumber - 1 in entries.indices) {
                    rawKey = entries[placeNumber - 1].first
                    foundVal = entries[placeNumber - 1].second
                }
            } catch (_: Exception) {}
        }

        val finalValue = if (!foundVal.isNullOrBlank()) {
            foundVal
        } else {
            when (placeNumber) {
                1 -> w.word.trim()
                2 -> w.meaning.trim()
                3 -> (w.synonyms?.ifBlank { null } ?: w.example?.ifBlank { null } ?: w.extraMeaning ?: "").trim()
                else -> ""
            }
        }

        val effectiveRawLabel = rawKey ?: courseHeaderLabel ?: ""
        val defaultFallbackLabel = when (placeNumber) {
            1 -> "Word"
            2 -> "Meaning"
            3 -> if (!w.synonyms.isNullOrBlank()) "Synonyms" else if (!w.example.isNullOrBlank()) "Example" else "Synonyms"
            else -> "Place $placeNumber"
        }

        val finalLabel = run {
            var cl = effectiveRawLabel.trim()
            if (cl.contains(":")) {
                cl = cl.substringAfter(":").trim()
            }
            cl = cl.replace(Regex("""(?i)^place\s*\d+\s*[-_:]?\s*"""), "").trim()
            cl = cl.replace(Regex("""(?i)\s*\(place\s*\d+\)"""), "").trim()
            if (cl.isBlank() || cl.equals("place$placeNumber", ignoreCase = true)) {
                defaultFallbackLabel
            } else {
                cl
            }
        }

        return finalLabel to finalValue
    }

    // Filter vocabulary words based on selected courses AND blocked words
    val activeWords = remember(words, selectedCourseIds, blockedWordsSet) {
        val courseFiltered = if (selectedCourseIds.isEmpty()) {
            words
        } else {
            words.filter { selectedCourseIds.contains(it.courseId) }
        }
        courseFiltered.filter { w ->
            val w1 = w.word.trim().lowercase(Locale.ROOT)
            val p1 = getPlace1(w).trim().lowercase(Locale.ROOT)
            val p2 = getPlace2(w).trim().lowercase(Locale.ROOT)
            val p3 = getPlace3(w).trim().lowercase(Locale.ROOT)
            !blockedWordsSet.contains(w1) && !blockedWordsSet.contains(p1) &&
            !blockedWordsSet.contains(p2) && !blockedWordsSet.contains(p3)
        }
    }

    // Multi-map for Place1 (Word) - stores all matching words across selected courses
    val place1MultiMap = remember(activeWords) {
        val map = mutableMapOf<String, MutableList<VocabularyWordEntity>>()
        activeWords.forEach { w ->
            val wKey = w.word.trim().lowercase(Locale.ROOT)
            if (wKey.isNotBlank()) {
                val list = map.getOrPut(wKey) { mutableListOf() }
                if (list.none { it.id == w.id }) list.add(w)
            }
            val p1 = getPlace1(w)
            val p1Key = p1.trim().lowercase(Locale.ROOT)
            if (p1Key.isNotBlank()) {
                val list = map.getOrPut(p1Key) { mutableListOf() }
                if (list.none { it.id == w.id }) list.add(w)

                val parts = p1Key.split("[,;/]+".toRegex()).map { it.trim() }.filter { it.isNotBlank() }
                parts.forEach { part ->
                    val pList = map.getOrPut(part) { mutableListOf() }
                    if (pList.none { it.id == w.id }) pList.add(w)
                }
            }
        }
        map
    }

    // Multi-map for Place2 (Meaning) - stores all matching words across selected courses
    val place2MultiMap = remember(activeWords) {
        val map = mutableMapOf<String, MutableList<VocabularyWordEntity>>()
        activeWords.forEach { w ->
            if (w.meaning.isNotBlank()) {
                val trimmedMeaning = w.meaning.trim().lowercase(Locale.ROOT)
                val list = map.getOrPut(trimmedMeaning) { mutableListOf() }
                if (list.none { it.id == w.id }) list.add(w)

                val parts = trimmedMeaning.split("[,;/|।]+".toRegex()).map { it.trim() }.filter { it.isNotBlank() }
                parts.forEach { part ->
                    val pList = map.getOrPut(part) { mutableListOf() }
                    if (pList.none { it.id == w.id }) pList.add(w)
                }
            }
            val p2 = getPlace2(w)
            if (p2.isNotBlank()) {
                val trimmedP2 = p2.trim().lowercase(Locale.ROOT)
                val list = map.getOrPut(trimmedP2) { mutableListOf() }
                if (list.none { it.id == w.id }) list.add(w)

                val parts = trimmedP2.split("[,;/|।]+".toRegex()).map { it.trim() }.filter { it.isNotBlank() }
                parts.forEach { part ->
                    val pList = map.getOrPut(part) { mutableListOf() }
                    if (pList.none { it.id == w.id }) pList.add(w)
                }
            }
        }
        map
    }

    // Multi-map for Place3 (Synonyms / Example / Custom Place3) - stores all matching words across selected courses
    val place3MultiMap = remember(activeWords) {
        val map = mutableMapOf<String, MutableList<VocabularyWordEntity>>()
        activeWords.forEach { w ->
            val p3 = getPlace3(w)
            if (p3.isNotBlank()) {
                val trimmedP3 = p3.trim().lowercase(Locale.ROOT)
                val list = map.getOrPut(trimmedP3) { mutableListOf() }
                if (list.none { it.id == w.id }) list.add(w)

                val parts = trimmedP3.split("[,;/|।]+".toRegex()).map { it.trim() }.filter { it.isNotBlank() }
                parts.forEach { part ->
                    val pList = map.getOrPut(part) { mutableListOf() }
                    if (pList.none { it.id == w.id }) pList.add(w)
                }
            }
            if (!w.synonyms.isNullOrBlank()) {
                val synTrimmed = w.synonyms.trim().lowercase(Locale.ROOT)
                val synParts = synTrimmed.split("[,;/|।]+".toRegex()).map { it.trim() }.filter { it.isNotBlank() }
                synParts.forEach { part ->
                    val pList = map.getOrPut(part) { mutableListOf() }
                    if (pList.none { it.id == w.id }) pList.add(w)
                }
            }
        }
        map
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SlateBg)
    ) {
        if (currentArticle == null) {
            // Android Share link card (System 4)
            if (pendingSharedTextOrUrl != null) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = IndigoLight),
                    border = BorderStroke(1.dp, IndigoPrimary.copy(alpha = 0.35f))
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.Share,
                                contentDescription = null,
                                tint = IndigoPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Shared via Android",
                                fontFamily = PoppinsFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = IndigoPrimary
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = pendingSharedTextOrUrl.take(160),
                            fontFamily = PoppinsFontFamily,
                            fontSize = 12.sp,
                            color = SlateText,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (sharedArticleError != null) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = sharedArticleError ?: "",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 11.sp,
                                color = RoseError
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = {
                                    sharedArticleError = null
                                    onClearPendingShared()
                                },
                                enabled = !isExtractingSharedArticle
                            ) {
                                Text("Dismiss", fontFamily = PoppinsFontFamily, color = SlateMuted, fontSize = 12.sp)
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    val text = pendingSharedTextOrUrl.trim()
                                    val urlRegex = Regex("""https?://\S+""")
                                    val foundUrl = urlRegex.find(text)?.value
                                    isExtractingSharedArticle = true
                                    sharedArticleError = null
                                    readerScope.launch {
                                        if (foundUrl != null) {
                                            val fetchResult = ArticleParser.fetchWebArticle(foundUrl)
                                            isExtractingSharedArticle = false
                                            fetchResult.fold(
                                                onSuccess = { item ->
                                                    onSaveParsedArticle(item)
                                                    onClearPendingShared()
                                                },
                                                onFailure = { err ->
                                                    sharedArticleError = err.message ?: "Failed to import shared link"
                                                }
                                            )
                                        } else {
                                            isExtractingSharedArticle = false
                                            val parsed = ArticleParser.parseArticles(text)
                                            if (parsed.size > 1) {
                                                onSaveParsedArticlesBatch(parsed)
                                            } else if (parsed.size == 1) {
                                                onSaveParsedArticle(parsed.first())
                                            } else {
                                                onSaveArticle("Shared Article", text, "Shared via Android", null)
                                            }
                                            onClearPendingShared()
                                        }
                                    }
                                },
                                enabled = !isExtractingSharedArticle,
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary)
                            ) {
                                if (isExtractingSharedArticle) {
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = Color.White)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Importing...", fontFamily = PoppinsFontFamily, fontSize = 12.sp)
                                } else {
                                    Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Import & Read", fontFamily = PoppinsFontFamily, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }

            // LIST VIEW: Minimal articles list (No secondary header, only Articles header at top)
            if (articles.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = androidx.compose.ui.graphics.SolidColor(SlateBorder)
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(IndigoLight),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.MenuBook,
                                    contentDescription = null,
                                    tint = IndigoPrimary,
                                    modifier = Modifier.size(28.dp)
                                )
                            }

                            Text(
                                text = "No Articles Available",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                color = SlateText
                            )

                            Text(
                                text = "Add or upload an article to start reading",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 13.sp,
                                color = SlateMuted,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = onAddSampleData,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary)
                                ) {
                                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Load Sample Content", fontFamily = PoppinsFontFamily, fontWeight = FontWeight.SemiBold)
                                }

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            localAddDialogTab = 0
                                            showAddDialog = true
                                        },
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp), tint = IndigoPrimary)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Add Article", fontFamily = PoppinsFontFamily, fontWeight = FontWeight.SemiBold, color = IndigoPrimary)
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            localAddDialogTab = 1
                                            showAddDialog = true
                                        },
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Icon(Icons.Default.Language, contentDescription = null, modifier = Modifier.size(18.dp), tint = IndigoPrimary)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Import URL", fontFamily = PoppinsFontFamily, fontWeight = FontWeight.SemiBold, color = IndigoPrimary)
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Left: Article count & Course Selector chip
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Surface(
                                    color = Color.White,
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, SlateBorder)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.MenuBook,
                                            contentDescription = null,
                                            modifier = Modifier.size(13.dp),
                                            tint = IndigoPrimary
                                        )
                                        Text(
                                            text = "${articles.size}",
                                            fontFamily = PoppinsFontFamily,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = SlateText
                                        )
                                    }
                                }

                                // Course filter chip
                                Surface(
                                    color = if (selectedCourseIds.isNotEmpty()) IndigoLight else Color.White,
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (selectedCourseIds.isNotEmpty()) IndigoPrimary.copy(alpha = 0.5f) else SlateBorder
                                    ),
                                    modifier = Modifier.clickable { showCourseFilterDialog = true }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.School,
                                            contentDescription = "Select Courses",
                                            modifier = Modifier.size(13.dp),
                                            tint = if (selectedCourseIds.isNotEmpty()) IndigoPrimary else SlateMuted
                                        )
                                        val courseLabel = when {
                                            courses.isEmpty() -> "Courses"
                                            selectedCourseIds.isEmpty() || selectedCourseIds.size == courses.size -> "All Courses"
                                            selectedCourseIds.size == 1 -> courses.firstOrNull { it.id == selectedCourseIds.first() }?.title?.take(10) ?: "1 Course"
                                            else -> "${selectedCourseIds.size} Courses"
                                        }
                                        Text(
                                            text = courseLabel,
                                            fontFamily = PoppinsFontFamily,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (selectedCourseIds.isNotEmpty()) IndigoPrimary else SlateText,
                                            maxLines = 1
                                        )
                                        Icon(
                                            Icons.Default.ArrowDropDown,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp),
                                            tint = if (selectedCourseIds.isNotEmpty()) IndigoPrimary else SlateMuted
                                        )
                                    }
                                }
                            }

                            // Right: Single minimal Settings button only when TopAppBar settings isn't shown
                            if (showInlineSettingsButton) {
                                Surface(
                                    color = Color.White,
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, SlateBorder),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("inline_articles_settings_button")
                                ) {
                                    IconButton(
                                        onClick = { showLocalReaderSettings = true },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        if (isSyncing) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(15.dp),
                                                strokeWidth = 2.dp,
                                                color = IndigoPrimary
                                            )
                                        } else {
                                            Icon(
                                                Icons.Default.Settings,
                                                contentDescription = "Articles Settings",
                                                modifier = Modifier.size(17.dp),
                                                tint = SlateText
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    items(articles, key = { it.id }) { art ->
                        val isSelectedForBook = art.id in selectedBookArticleIds
                        val cleanPreview = remember(art.content) {
                            ArticleRichContentParser.toCleanReaderText(art.content)
                                .take(140)
                                .replace("\n", " ")
                        }
                        val websiteDisplay = remember(art) {
                            ArticleRichContentParser.deriveWebsiteName(art)
                        }
                        val dateDisplay = remember(art) {
                            ArticleRichContentParser.derivePublishedDate(art)
                        }

                        val dismissState = rememberSwipeToDismissBoxState(
                            confirmValueChange = { value ->
                                if (isSelectionMode) return@rememberSwipeToDismissBoxState false
                                when (value) {
                                    SwipeToDismissBoxValue.EndToStart -> {
                                        articlePendingDelete = art
                                        false
                                    }
                                    SwipeToDismissBoxValue.StartToEnd -> {
                                        onSelectArticle(art)
                                        showEditDialog = true
                                        false
                                    }
                                    SwipeToDismissBoxValue.Settled -> false
                                }
                            }
                        )

                        SwipeToDismissBox(
                            state = dismissState,
                            enableDismissFromStartToEnd = !isSelectionMode,
                            enableDismissFromEndToStart = !isSelectionMode,
                            backgroundContent = {
                                val isDelete = dismissState.targetValue == SwipeToDismissBoxValue.EndToStart || dismissState.dismissDirection == SwipeToDismissBoxValue.EndToStart
                                val isEdit = dismissState.targetValue == SwipeToDismissBoxValue.StartToEnd || dismissState.dismissDirection == SwipeToDismissBoxValue.StartToEnd
                                val bgColor = when {
                                    isDelete -> RoseError
                                    isEdit -> IndigoPrimary
                                    else -> Color.Transparent
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(bgColor)
                                        .padding(horizontal = 16.dp),
                                    contentAlignment = if (isDelete) Alignment.CenterEnd else Alignment.CenterStart
                                ) {
                                    if (isDelete) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text("Delete", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Icon(Icons.Default.DeleteOutline, contentDescription = "Delete", tint = Color.White, modifier = Modifier.size(18.dp))
                                        }
                                    } else if (isEdit) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Default.Edit, contentDescription = "Edit", tint = Color.White, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Edit", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        ) {
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .combinedClickable(
                                        onClick = {
                                            if (isSelectionMode) {
                                                selectedBookArticleIds = if (isSelectedForBook) {
                                                    selectedBookArticleIds - art.id
                                                } else {
                                                    selectedBookArticleIds + art.id
                                                }
                                            } else {
                                                onSelectArticle(art)
                                            }
                                        },
                                        onLongClick = {
                                            isSelectionMode = true
                                            if (!isSelectedForBook) {
                                                selectedBookArticleIds = selectedBookArticleIds + art.id
                                            }
                                        }
                                    ),
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isSelectedForBook) IndigoLight.copy(alpha = 0.55f) else Color.White
                                ),
                                border = BorderStroke(
                                    width = if (isSelectedForBook) 1.5.dp else 1.dp,
                                    color = if (isSelectedForBook) IndigoPrimary else SlateBorder
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = art.title,
                                            fontFamily = selectArticleFontForText(art.title),
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = SlateText,
                                            modifier = Modifier.fillMaxWidth()
                                        )

                                        val metaLine = buildString {
                                            if (art.author.isNotBlank() && !art.author.equals("Anonymous Author", ignoreCase = true)) {
                                                append("By ${art.author}")
                                            }
                                            if (websiteDisplay.isNotBlank() && websiteDisplay != "Saved Article") {
                                                if (isNotEmpty()) append(" • ")
                                                append(websiteDisplay)
                                            }
                                            if (dateDisplay.isNotBlank()) {
                                                if (isNotEmpty()) append(" • ")
                                                append(dateDisplay)
                                            }
                                        }
                                        if (metaLine.isNotBlank()) {
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = metaLine,
                                                fontFamily = PoppinsFontFamily,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = SlateMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }

                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = cleanPreview + if (art.content.length > 140) "..." else "",
                                            fontFamily = selectArticleFontForText(cleanPreview),
                                            fontSize = 12.5.sp,
                                            lineHeight = 18.sp,
                                            color = SlateText.copy(alpha = 0.8f),
                                            maxLines = 2
                                        )
                                    }

                                    if (isSelectionMode) {
                                        val orderNum = selectedBookArticleIds.indexOf(art.id)
                                        Box(
                                            modifier = Modifier
                                                .size(26.dp)
                                                .clip(CircleShape)
                                                .background(if (isSelectedForBook) IndigoPrimary else SlateLight)
                                                .border(1.dp, if (isSelectedForBook) IndigoPrimary else SlateBorder, CircleShape),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (orderNum >= 0) {
                                                Text(
                                                    text = "${orderNum + 1}",
                                                    color = Color.White,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            } else {
                                                Icon(
                                                    Icons.Default.Add,
                                                    contentDescription = "Select",
                                                    tint = SlateMuted,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Multi-Select Book Builder Action Bar
                AnimatedVisibility(
                    visible = isSelectionMode,
                    enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                    exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
                ) {
                    Surface(
                        color = Color.White,
                        shadowElevation = 10.dp,
                        border = BorderStroke(1.dp, SlateBorder.copy(alpha = 0.7f)),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    text = "${selectedBookArticleIds.size} selected",
                                    fontFamily = PoppinsFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = SlateText
                                )
                                Text(
                                    text = "Tap cards to add in chapter order",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 10.5.sp,
                                    color = SlateMuted
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                TextButton(
                                    onClick = {
                                        isSelectionMode = false
                                        selectedBookArticleIds = emptyList()
                                    }
                                ) {
                                    Text("Cancel", fontFamily = PoppinsFontFamily, fontSize = 12.sp, color = SlateMuted)
                                }

                                Button(
                                    onClick = {
                                        studioInitialSelectedIds = selectedBookArticleIds
                                        showLocalBookStudio = true
                                    },
                                    enabled = selectedBookArticleIds.isNotEmpty(),
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                                    modifier = Modifier.testTag("build_pdf_from_selected_button")
                                ) {
                                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Create Book", fontFamily = PoppinsFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                // Delete Confirmation Dialog
                if (articlePendingDelete != null) {
                    val artToDelete = articlePendingDelete!!
                    Dialog(
                        onDismissRequest = { articlePendingDelete = null },
                        properties = DialogProperties(usePlatformDefaultWidth = false)
                    ) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 28.dp, vertical = 24.dp)
                                .widthIn(max = 380.dp),
                            shape = RoundedCornerShape(24.dp),
                            color = Color.White,
                            shadowElevation = 16.dp,
                            border = BorderStroke(1.dp, SlateBorder.copy(alpha = 0.5f))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFFFE4E6)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.DeleteOutline,
                                        contentDescription = null,
                                        tint = RoseError,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }

                                Spacer(modifier = Modifier.height(14.dp))

                                Text(
                                    text = "Delete Article?",
                                    fontFamily = PoppinsFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 17.sp,
                                    color = SlateText,
                                    textAlign = TextAlign.Center
                                )

                                Spacer(modifier = Modifier.height(8.dp))

                                Text(
                                    text = "Are you sure you want to delete \"${artToDelete.title}\"? This action cannot be undone.",
                                    fontFamily = selectArticleFontForText(artToDelete.title),
                                    fontSize = 13.sp,
                                    color = SlateMuted,
                                    textAlign = TextAlign.Center
                                )

                                Spacer(modifier = Modifier.height(20.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { articlePendingDelete = null },
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, SlateBorder.copy(alpha = 0.8f)),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = SlateMuted),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Cancel", fontFamily = PoppinsFontFamily, fontSize = 13.sp)
                                    }

                                    Button(
                                        onClick = {
                                            onDeleteArticle(artToDelete.id)
                                            articlePendingDelete = null
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = RoseError),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Delete", fontFamily = PoppinsFontFamily, fontWeight = FontWeight.Bold, color = Color.White, fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Editorial PDF-inspired paper reading layout with cover/inline images and interactive vocabulary highlights
            val uriHandler = LocalUriHandler.current
            val currentIndex = articles.indexOfFirst { it.id == currentArticle.id }.coerceAtLeast(0)
            val pageBg = if (isReaderNightMode) Color(0xFF0F172A) else Color(0xFFF1F5F9)
            val paperBg = if (isReaderNightMode) Color(0xFF1E293B) else Color.White
            val toolbarBg = if (isReaderNightMode) Color(0xFF1E293B) else Color.White
            val textColor = if (isReaderNightMode) Color(0xFFE2E8F0) else Color(0xFF1E293B)
            val subtleMuted = if (isReaderNightMode) Color(0xFF94A3B8) else Color(0xFF64748B)
            val hairlineColor = if (isReaderNightMode) Color(0xFF334155) else Color(0xFFE2E8F0)
            val paperBorderColor = if (isReaderNightMode) Color(0xFF334155) else Color(0xFFCBD5E1)
            val accentBlue = if (isReaderNightMode) Color(0xFF818CF8) else Color(0xFF6366F1)

            val selectedLatinFont = when (readerFontFamily) {
                "monospace" -> FontFamily.Monospace
                "sans" -> PoppinsFontFamily
                else -> TinosFontFamily
            }

            val readableContent = remember(currentArticle.content) {
                ArticleRichContentParser.toCleanReaderText(currentArticle.content)
            }
            val parsedBlocks = remember(currentArticle.content) {
                ArticleRichContentParser.parseBlocks(currentArticle.content)
            }
            val websiteDisplay = remember(currentArticle) {
                ArticleRichContentParser.deriveWebsiteName(currentArticle)
            }
            val dateDisplay = remember(currentArticle) {
                ArticleRichContentParser.derivePublishedDate(currentArticle)
            }
            val authorDisplay = remember(currentArticle.author) {
                currentArticle.author.trim().takeIf {
                    it.isNotBlank() && !it.equals("Anonymous Author", ignoreCase = true)
                } ?: "Editorial Desk"
            }
            val faviconUrlCandidate = remember(currentArticle.faviconUrl, currentArticle.sourceUrl) {
                currentArticle.faviconUrl.ifBlank {
                    val host = try { URI(currentArticle.sourceUrl).host } catch (_: Exception) { null }
                    if (!host.isNullOrBlank()) "https://www.google.com/s2/favicons?domain=$host&sz=64" else ""
                }
            }
            val blockImageUrls = remember(parsedBlocks) {
                parsedBlocks.filterIsInstance<ArticleContentBlock.ImageBlock>().map { it.url }.toSet()
            }
            val coverImageCandidate = remember(currentArticle.coverImageUrl, blockImageUrls) {
                currentArticle.coverImageUrl.takeIf { it.isNotBlank() && it !in blockImageUrls }
            }

            val wordCount = remember(readableContent) {
                readableContent.split(Regex("""\s+""")).count { it.isNotBlank() }
            }
            val estReadingMinutes = (wordCount / 180).coerceAtLeast(1)
            val isExtraBold = (readerHighlightBold == "extra_bold")

            val tokenToWordsMap = remember(currentArticle.id, currentArticle.content, place1MultiMap, place2MultiMap, place3MultiMap, readerMatchMode, readerMinWordLength) {
                mutableMapOf<String, List<VocabularyWordEntity>>()
            }

            val renderedBlocks = remember(
                parsedBlocks,
                place1MultiMap,
                place2MultiMap,
                place3MultiMap,
                readerMatchMode,
                readerMinWordLength,
                isExtraBold,
                isReaderNightMode,
                selectedLatinFont
            ) {
                tokenToWordsMap.clear()
                val seenKeys = mutableSetOf<String>()
                fun highlightCell(raw: String, weight: FontWeight) = buildPlaceHighlightedAnnotatedString(
                    content = raw,
                    place1MultiMap = place1MultiMap,
                    place2MultiMap = place2MultiMap,
                    place3MultiMap = place3MultiMap,
                    matchMode = readerMatchMode,
                    minWordLengthSetting = readerMinWordLength,
                    isExtraBold = isExtraBold,
                    isNightMode = isReaderNightMode,
                    latinFontFamily = selectedLatinFont,
                    baseFontWeight = weight,
                    seenKeys = seenKeys,
                    parseInlineLinks = true,
                    tokenToWordsMap = tokenToWordsMap
                )

                parsedBlocks.map { block ->
                    when (block) {
                        is ArticleContentBlock.Heading -> RenderedReaderBlock(
                            block = block,
                            text = highlightCell(block.text, FontWeight.Bold)
                        )
                        is ArticleContentBlock.BulletItem -> RenderedReaderBlock(
                            block = block,
                            text = highlightCell(block.text, FontWeight.Normal)
                        )
                        is ArticleContentBlock.Blockquote -> RenderedReaderBlock(
                            block = block,
                            text = highlightCell(block.text, FontWeight.Normal)
                        )
                        is ArticleContentBlock.Paragraph -> RenderedReaderBlock(
                            block = block,
                            text = highlightCell(block.text, FontWeight.Normal)
                        )
                        is ArticleContentBlock.TableBlock -> RenderedReaderBlock(
                            block = block,
                            tableHeaders = block.headers.map { highlightCell(it, FontWeight.Bold) },
                            tableRows = block.rows.map { row ->
                                row.map { cell -> highlightCell(cell, FontWeight.Normal) }
                            }
                        )
                        is ArticleContentBlock.ImageBlock,
                        is ArticleContentBlock.CodeBlock,
                        is ArticleContentBlock.DividerBlock -> RenderedReaderBlock(block = block)
                    }
                }
            }

            fun handleRichTextTap(annotated: AnnotatedString, offset: Int) {
                val vocabAnn = annotated.getStringAnnotations(
                    tag = "VOCAB_MATCH",
                    start = offset,
                    end = offset
                ).firstOrNull()
                if (vocabAnn != null) {
                    val key = vocabAnn.item.lowercase(Locale.ROOT)
                    val matchedList = tokenToWordsMap[key]
                        ?: place1MultiMap[key]
                        ?: place2MultiMap[key]
                        ?: place3MultiMap[key]
                        ?: emptyList()
                    if (matchedList.isNotEmpty()) {
                        matchedWordsForPopup = matchedList
                        popupWordIndex = 0
                    }
                    return
                }
                annotated.getStringAnnotations(
                    tag = "LINK_URL",
                    start = offset,
                    end = offset
                ).firstOrNull()?.let { linkAnn ->
                    try {
                        uriHandler.openUri(linkAnn.item)
                    } catch (_: Exception) {}
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(pageBg)
            ) {
                Column(
                    modifier = Modifier.fillMaxSize()
                ) {
                // Top Reader Toolbar
                Surface(
                    color = toolbarBg,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            IconButton(
                                onClick = { onSelectArticle(null) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back",
                                    tint = subtleMuted,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            // Compact Chapter Pill (Prev, 1/X, Next)
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isReaderNightMode) Color(0xFF334155) else Color(0xFFF1F5F9),
                                modifier = Modifier.clickable { showChaptersDropdown = true }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    if (articles.size > 1 && currentIndex > 0) {
                                        IconButton(
                                            onClick = { onSelectArticle(articles[currentIndex - 1]) },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(
                                                Icons.AutoMirrored.Filled.ArrowBack,
                                                contentDescription = "Previous article",
                                                tint = if (isReaderNightMode) Color(0xFFCBD5E1) else SlateText,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    } else {
                                        Spacer(modifier = Modifier.width(6.dp))
                                    }

                                    Text(
                                        text = "${currentIndex + 1} / ${articles.size}",
                                        fontFamily = PoppinsFontFamily,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isReaderNightMode) Color(0xFFE2E8F0) else SlateText,
                                        modifier = Modifier.padding(horizontal = 4.dp)
                                    )

                                    if (articles.size > 1 && currentIndex < articles.size - 1) {
                                        IconButton(
                                            onClick = { onSelectArticle(articles[currentIndex + 1]) },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(
                                                Icons.AutoMirrored.Filled.ArrowForward,
                                                contentDescription = "Next article",
                                                tint = if (isReaderNightMode) Color(0xFFCBD5E1) else SlateText,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    } else {
                                        Spacer(modifier = Modifier.width(6.dp))
                                    }
                                }
                            }

                            // Quick Action Icons (TTS, Night Mode, Word Match Filter, Reader Settings)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(0.dp)
                            ) {
                                IconButton(
                                    onClick = {
                                        if (isSpeaking) {
                                            tts?.stop()
                                            isSpeaking = false
                                        } else {
                                            tts?.speak(readableContent, TextToSpeech.QUEUE_FLUSH, null, "article_tts")
                                            isSpeaking = true
                                        }
                                    },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        if (isSpeaking) Icons.Default.VolumeUp else Icons.Default.Headphones,
                                        contentDescription = "Listen to Article",
                                        tint = if (isSpeaking) IndigoPrimary else subtleMuted,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }

                                IconButton(
                                    onClick = {
                                        isReaderNightMode = !isReaderNightMode
                                        readerPrefs.edit().putBoolean("reader_night_mode", isReaderNightMode).apply()
                                    },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        if (isReaderNightMode) Icons.Default.WbSunny else Icons.Default.NightlightRound,
                                        contentDescription = "Toggle Theme",
                                        tint = if (isReaderNightMode) Color(0xFFFDE047) else subtleMuted,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }

                                IconButton(
                                    onClick = { showWordMatchFilterDialog = true },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        Icons.Default.FilterAlt,
                                        contentDescription = "Word Match Filter",
                                        tint = if (readerMatchMode == "partial" || readerMinWordLength != "3") IndigoPrimary else subtleMuted,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }

                                IconButton(
                                    onClick = { showReadingControlsSheet = true },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        Icons.Default.Tune,
                                        contentDescription = "Reader Settings",
                                        tint = subtleMuted,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                        }
                        HorizontalDivider(thickness = 0.6.dp, color = hairlineColor)
                    }
                }

                // Crisp PDF-Style Paper Sheet
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = paperBg,
                        shadowElevation = 4.dp,
                        border = BorderStroke(0.8.dp, paperBorderColor),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        val contentHPad = readerPaddingDp.coerceIn(12, 28).dp
                        Column(modifier = Modifier.fillMaxSize()) {
                            // Subtle Editorial Running Header
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = contentHPad, end = contentHPad, top = 12.dp, bottom = 4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = websiteDisplay,
                                        fontFamily = selectedLatinFont,
                                        fontSize = 10.5.sp,
                                        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                                        color = subtleMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "${estReadingMinutes}m • $wordCount w",
                                        fontFamily = selectedLatinFont,
                                        fontSize = 10.5.sp,
                                        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                                        color = subtleMuted
                                    )
                                }
                                Spacer(modifier = Modifier.height(5.dp))
                                HorizontalDivider(thickness = 0.6.dp, color = hairlineColor)
                            }

                            // Scrollable Rich Article Content
                            LazyColumn(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                contentPadding = PaddingValues(
                                    start = contentHPad,
                                    end = contentHPad,
                                    top = 10.dp,
                                    bottom = 16.dp
                                ),
                                verticalArrangement = Arrangement.spacedBy(9.dp)
                            ) {
                                // Article Header: Title + Website Favicon Badge + Metadata + Indigo Accent Bar
                                item(key = "article_header") {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            verticalAlignment = Alignment.Top
                                        ) {
                                            val isTitleBengali = isBengaliText(currentArticle.title)
                                            Text(
                                                text = currentArticle.title,
                                                fontFamily = if (isTitleBengali) AikyaFontFamily else selectedLatinFont,
                                                fontSize = (readerFontSize * 1.32f).coerceIn(19f, 26f).sp,
                                                fontWeight = FontWeight.Bold,
                                                color = textColor,
                                                lineHeight = ((readerFontSize * 1.32f).coerceIn(19f, 26f) * 1.24f).sp,
                                                modifier = Modifier.weight(1f)
                                            )

                                            // Website Favicon / Monogram Badge (PDF layout match)
                                            val monogram = websiteDisplay.firstOrNull()?.uppercaseChar()?.toString() ?: "A"
                                            var faviconLoadFailed by remember(faviconUrlCandidate) { mutableStateOf(false) }
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = if (isReaderNightMode) Color(0xFF312E81) else Color(0xFFEEF2FF),
                                                border = BorderStroke(
                                                    0.8.dp,
                                                    if (isReaderNightMode) Color(0xFF4338CA) else Color(0xFFC7D2FE)
                                                ),
                                                modifier = Modifier
                                                    .padding(top = 2.dp)
                                                    .size(28.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    if (faviconUrlCandidate.isNotBlank() && !faviconLoadFailed) {
                                                        AsyncImage(
                                                            model = faviconUrlCandidate,
                                                            contentDescription = "$websiteDisplay icon",
                                                            contentScale = ContentScale.Fit,
                                                            onError = { faviconLoadFailed = true },
                                                            modifier = Modifier
                                                                .size(18.dp)
                                                                .clip(RoundedCornerShape(3.dp))
                                                        )
                                                    } else {
                                                        Text(
                                                            text = monogram,
                                                            fontFamily = selectedLatinFont,
                                                            fontWeight = FontWeight.Bold,
                                                            fontSize = 13.sp,
                                                            color = if (isReaderNightMode) Color(0xFFA5B4FC) else Color(0xFF4338CA)
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        val metaText = listOfNotNull(
                                            authorDisplay.takeIf { it.isNotBlank() },
                                            dateDisplay.takeIf { it.isNotBlank() },
                                            websiteDisplay.takeIf { it.isNotBlank() }
                                        ).joinToString("  •  ")
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = metaText,
                                            fontFamily = if (isBengaliText(metaText)) AikyaFontFamily else selectedLatinFont,
                                            fontSize = (readerFontSize * 0.72f).coerceIn(10.5f, 13f).sp,
                                            color = subtleMuted
                                        )

                                        Spacer(modifier = Modifier.height(8.dp))
                                        Box(
                                            modifier = Modifier
                                                .width(72.dp)
                                                .height(1.5.dp)
                                                .background(accentBlue)
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                    }
                                }

                                // Cover Image from Article / Link
                                if (coverImageCandidate != null) {
                                    item(key = "article_cover_image") {
                                        ArticleReaderImageCard(
                                            url = coverImageCandidate,
                                            caption = "",
                                            captionFontFamily = selectedLatinFont,
                                            captionColor = subtleMuted,
                                            borderColor = hairlineColor
                                        )
                                    }
                                }

                                // Rich Structured Blocks (Headings, Images, Blockquotes, Bullets, Paragraphs)
                                if (renderedBlocks.isEmpty()) {
                                    item(key = "empty_fallback") {
                                        val fallbackAnnotated = buildPlaceHighlightedAnnotatedString(
                                            content = readableContent,
                                            place1MultiMap = place1MultiMap,
                                            place2MultiMap = place2MultiMap,
                                            place3MultiMap = place3MultiMap,
                                            matchMode = readerMatchMode,
                                            minWordLengthSetting = readerMinWordLength,
                                            isExtraBold = isExtraBold,
                                            isNightMode = isReaderNightMode,
                                            latinFontFamily = selectedLatinFont,
                                            parseInlineLinks = false,
                                            tokenToWordsMap = tokenToWordsMap
                                        )
                                        ClickableText(
                                            text = fallbackAnnotated,
                                            style = TextStyle(
                                                fontSize = readerFontSize.sp,
                                                lineHeight = (readerFontSize * readerLineSpacing).sp,
                                                color = textColor,
                                                fontFamily = if (isBengaliText(readableContent)) AikyaFontFamily else selectedLatinFont,
                                                textAlign = if (readerJustify) TextAlign.Justify else TextAlign.Start
                                            ),
                                            onClick = { offset -> handleRichTextTap(fallbackAnnotated, offset) },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                } else {
                                    items(
                                        count = renderedBlocks.size,
                                        key = { idx -> "block_$idx" }
                                    ) { idx ->
                                        val item = renderedBlocks[idx]
                                        val block = item.block
                                        val blockAnnotated = item.text
                                        when (block) {
                                            is ArticleContentBlock.Heading -> {
                                                val hFactor = if (block.level <= 2) 1.18f else 1.08f
                                                val hSize = (readerFontSize * hFactor).sp
                                                ClickableText(
                                                    text = blockAnnotated,
                                                    style = TextStyle(
                                                        fontSize = hSize,
                                                        lineHeight = (readerFontSize * hFactor * 1.26f).sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = textColor,
                                                        fontFamily = if (isBengaliText(block.text)) AikyaFontFamily else selectedLatinFont
                                                    ),
                                                    onClick = { offset -> handleRichTextTap(blockAnnotated, offset) },
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(top = 4.dp)
                                                )
                                            }

                                            is ArticleContentBlock.BulletItem -> {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(start = 6.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    verticalAlignment = Alignment.Top
                                                ) {
                                                    Text(
                                                        text = block.marker,
                                                        fontFamily = selectedLatinFont,
                                                        fontSize = readerFontSize.sp,
                                                        lineHeight = (readerFontSize * readerLineSpacing).sp,
                                                        color = textColor
                                                    )
                                                    ClickableText(
                                                        text = blockAnnotated,
                                                        style = TextStyle(
                                                            fontSize = readerFontSize.sp,
                                                            lineHeight = (readerFontSize * readerLineSpacing).sp,
                                                            color = textColor,
                                                            fontFamily = if (isBengaliText(block.text)) AikyaFontFamily else selectedLatinFont
                                                        ),
                                                        onClick = { offset -> handleRichTextTap(blockAnnotated, offset) },
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                }
                                            }

                                            is ArticleContentBlock.Blockquote -> {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(IntrinsicSize.Min)
                                                        .padding(vertical = 2.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .width(2.5.dp)
                                                            .fillMaxHeight()
                                                            .background(accentBlue, RoundedCornerShape(2.dp))
                                                    )
                                                    ClickableText(
                                                        text = blockAnnotated,
                                                        style = TextStyle(
                                                            fontSize = (readerFontSize * 0.96f).sp,
                                                            lineHeight = (readerFontSize * 0.96f * readerLineSpacing).sp,
                                                            fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                                                            color = subtleMuted,
                                                            fontFamily = if (isBengaliText(block.text)) AikyaFontFamily else selectedLatinFont
                                                        ),
                                                        onClick = { offset -> handleRichTextTap(blockAnnotated, offset) },
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                }
                                            }

                                            is ArticleContentBlock.ImageBlock -> {
                                                ArticleReaderImageCard(
                                                    url = block.url,
                                                    caption = block.caption,
                                                    captionFontFamily = if (isBengaliText(block.caption)) AikyaFontFamily else selectedLatinFont,
                                                    captionColor = subtleMuted,
                                                    borderColor = hairlineColor
                                                )
                                            }

                                            is ArticleContentBlock.TableBlock -> {
                                                ArticleReaderTableCard(
                                                    table = block,
                                                    headerCells = item.tableHeaders,
                                                    rowCells = item.tableRows,
                                                    fontSizeSp = readerFontSize,
                                                    lineSpacing = readerLineSpacing,
                                                    latinFontFamily = selectedLatinFont,
                                                    textColor = textColor,
                                                    accentColor = accentBlue,
                                                    borderColor = hairlineColor,
                                                    isNightMode = isReaderNightMode,
                                                    onCellTap = { cellText, offset -> handleRichTextTap(cellText, offset) }
                                                )
                                            }

                                            is ArticleContentBlock.CodeBlock -> {
                                                ArticleReaderCodeCard(
                                                    language = block.language,
                                                    code = block.code,
                                                    fontSizeSp = readerFontSize,
                                                    textColor = textColor,
                                                    mutedColor = subtleMuted,
                                                    borderColor = hairlineColor,
                                                    isNightMode = isReaderNightMode
                                                )
                                            }

                                            is ArticleContentBlock.DividerBlock -> {
                                                HorizontalDivider(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(vertical = 8.dp, horizontal = 24.dp),
                                                    thickness = 0.75.dp,
                                                    color = hairlineColor
                                                )
                                            }

                                            is ArticleContentBlock.Paragraph -> {
                                                ClickableText(
                                                    text = blockAnnotated,
                                                    style = TextStyle(
                                                        fontSize = readerFontSize.sp,
                                                        lineHeight = (readerFontSize * readerLineSpacing).sp,
                                                        color = textColor,
                                                        fontFamily = if (isBengaliText(block.text)) AikyaFontFamily else selectedLatinFont,
                                                        textAlign = if (readerJustify) TextAlign.Justify else TextAlign.Start
                                                    ),
                                                    onClick = { offset -> handleRichTextTap(blockAnnotated, offset) },
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // Subtle Centered Paper Page Footer
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showReadingControlsSheet = true }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Page ${currentIndex + 1} of ${articles.size}",
                                    fontFamily = selectedLatinFont,
                                    fontSize = 11.5.sp,
                                    color = subtleMuted,
                                    letterSpacing = 0.4.sp
                                )
                            }
                        }
                    }
                }
            }

                // Touch outside to dismiss popup modal (touches on main screen close popup)
                if (selectedWordForDetails != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                matchedWordsForPopup = emptyList()
                                popupWordIndex = 0
                            }
                    )
                }

                // Minimal Light & Soft Vocabulary Popup Modal (strictly scoped to the reader view)
                androidx.compose.animation.AnimatedVisibility(
                    visible = selectedWordForDetails != null,
                    enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(),
                    exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 22.dp, vertical = 12.dp)
                ) {
                    val word = selectedWordForDetails
                    if (word != null) {
                        val cardBgColor = if (isReaderNightMode) Color(0xFF1E293B) else Color(0xFFFFFFFF)
                        val cardBorder = if (isReaderNightMode) Color(0xFF334155) else Color(0xFFE2E8F0)
                        val primaryTextColor = if (isReaderNightMode) Color(0xFFF8FAFC) else Color(0xFF0F172A)
                        val meaningTextColor = if (isReaderNightMode) Color(0xFF34D399) else Color(0xFF0D9488)
                        val secondaryTextColor = if (isReaderNightMode) Color(0xFF94A3B8) else Color(0xFF64748B)
                        val badgeBg = if (isReaderNightMode) Color(0xFF334155) else Color(0xFFF1F5F9)
                        val badgeText = if (isReaderNightMode) Color(0xFF94A3B8) else Color(0xFF64748B)

                        // Latest status from active words list
                        val latestStatus = words.firstOrNull { it.id == word.id }?.status ?: word.status
                        val currentCourse = courses.firstOrNull { it.id == word.courseId }

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 440.dp)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { /* Consume clicks inside card so outside dismiss is not triggered */ },
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = cardBgColor),
                            border = BorderStroke(1.dp, cardBorder.copy(alpha = 0.7f)),
                            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                            ) {
                                val (p1Label, p1Value) = getPlaceLabelAndValue(word, 1, currentCourse)
                                val (p2Label, p2Value) = getPlaceLabelAndValue(word, 2, currentCourse)
                                val (p3Label, p3Value) = getPlaceLabelAndValue(word, 3, currentCourse)
                                val courseTitle = currentCourse?.title ?: courses.firstOrNull { it.id == word.courseId }?.title ?: ""

                                // Header: Small Course Name badge (No group name), Match Navigator & Actions
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    // Left: Course Name in small font (group name is NOT displayed)
                                    if (courseTitle.isNotBlank()) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = if (isReaderNightMode) Color(0xFF312E81).copy(alpha = 0.45f) else Color(0xFFEEF2FF)
                                        ) {
                                            Text(
                                                text = courseTitle,
                                                fontFamily = PoppinsFontFamily,
                                                fontSize = 10.5.sp,
                                                color = if (isReaderNightMode) Color(0xFFA5B4FC) else IndigoPrimary,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.5.dp)
                                            )
                                        }
                                    } else {
                                        Spacer(modifier = Modifier.width(1.dp))
                                    }

                                    // Right: Multi-match switcher + Block + Close
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        if (matchedWordsForPopup.size > 1) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(if (isReaderNightMode) Color(0xFF334155) else Color(0xFFF1F5F9))
                                                    .padding(horizontal = 2.dp)
                                            ) {
                                                IconButton(
                                                    onClick = { if (popupWordIndex > 0) popupWordIndex-- },
                                                    enabled = popupWordIndex > 0,
                                                    modifier = Modifier.size(20.dp)
                                                ) {
                                                    Icon(
                                                        Icons.AutoMirrored.Filled.ArrowBack,
                                                        contentDescription = "Prev match",
                                                        tint = if (popupWordIndex > 0) IndigoPrimary else secondaryTextColor.copy(alpha = 0.4f),
                                                        modifier = Modifier.size(11.dp)
                                                    )
                                                }
                                                Text(
                                                    text = "${popupWordIndex + 1}/${matchedWordsForPopup.size}",
                                                    fontFamily = PoppinsFontFamily,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = IndigoPrimary
                                                )
                                                IconButton(
                                                    onClick = { if (popupWordIndex < matchedWordsForPopup.size - 1) popupWordIndex++ },
                                                    enabled = popupWordIndex < matchedWordsForPopup.size - 1,
                                                    modifier = Modifier.size(20.dp)
                                                ) {
                                                    Icon(
                                                        Icons.AutoMirrored.Filled.ArrowForward,
                                                        contentDescription = "Next match",
                                                        tint = if (popupWordIndex < matchedWordsForPopup.size - 1) IndigoPrimary else secondaryTextColor.copy(alpha = 0.4f),
                                                        modifier = Modifier.size(11.dp)
                                                    )
                                                }
                                            }
                                        }

                                        IconButton(
                                            onClick = { wordToBlockConfirmation = word },
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Block,
                                                contentDescription = "Block word",
                                                tint = RoseError.copy(alpha = 0.8f),
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }

                                        IconButton(
                                            onClick = {
                                                matchedWordsForPopup = emptyList()
                                                popupWordIndex = 0
                                            },
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Close,
                                                contentDescription = "Close",
                                                tint = secondaryTextColor,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(4.dp))

                                // Place 1: e.g. Word: Protect (with TTS speak button)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 2.dp)
                                ) {
                                    Text(
                                        text = "$p1Label: ",
                                        fontFamily = PoppinsFontFamily,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isReaderNightMode) Color(0xFF94A3B8) else Color(0xFF475569)
                                    )
                                    Text(
                                        text = p1Value,
                                        fontFamily = selectArticleFontForText(p1Value),
                                        fontSize = 16.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = primaryTextColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    IconButton(
                                        onClick = { tts?.speak(p1Value, TextToSpeech.QUEUE_FLUSH, null, "tts_article") },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.VolumeUp,
                                            contentDescription = "Pronounce word",
                                            tint = IndigoPrimary,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                }

                                // Place 2: e.g. Meaning: রক্ষা করা
                                Row(
                                    verticalAlignment = Alignment.Top,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 2.dp)
                                ) {
                                    Text(
                                        text = "$p2Label: ",
                                        fontFamily = PoppinsFontFamily,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isReaderNightMode) Color(0xFF94A3B8) else Color(0xFF475569)
                                    )
                                    Text(
                                        text = p2Value,
                                        fontFamily = selectArticleFontForText(p2Value),
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = meaningTextColor
                                    )
                                }

                                // Place 3: e.g. Synonyms: [place3 column data]
                                val displayP3 = if (p3Value.isNotBlank()) {
                                    p3Value
                                } else if (!currentCourse?.columnHeadersJson.isNullOrBlank() || !word.customPlacesJson.isNullOrBlank()) {
                                    "—"
                                } else {
                                    null
                                }
                                if (displayP3 != null) {
                                    Row(
                                        verticalAlignment = Alignment.Top,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = "$p3Label: ",
                                            fontFamily = PoppinsFontFamily,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isReaderNightMode) Color(0xFF94A3B8) else Color(0xFF475569)
                                        )
                                        Text(
                                            text = displayP3,
                                            fontFamily = selectArticleFontForText(displayP3),
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = if (isReaderNightMode) Color(0xFFFBBF24) else Color(0xFFD97706)
                                        )
                                    }
                                }

                                // Rating Action Buttons: Minimal Icons Only (Know, Confusion, Don't Know)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    val popupUnselectedBg = if (isReaderNightMode) Color(0xFF1E293B) else Color.White
                                    val popupUnselectedBorder = if (isReaderNightMode) Color(0xFF334155) else Color(0xFFE2E8F0)

                                    fun advanceOrClose() {
                                        if (popupWordIndex < matchedWordsForPopup.size - 1) {
                                            popupWordIndex++
                                        } else {
                                            matchedWordsForPopup = emptyList()
                                            popupWordIndex = 0
                                        }
                                    }

                                    // 1. Know
                                    MinimalStatusIconButton(
                                        icon = Icons.Default.CheckCircle,
                                        contentDescription = "Know",
                                        brandColor = EmeraldSuccess,
                                        isSelected = latestStatus.equals("know", ignoreCase = true),
                                        onClick = {
                                            onRateWord(word.id, "know")
                                            advanceOrClose()
                                        },
                                        height = 44.dp,
                                        unselectedContainerColor = popupUnselectedBg,
                                        unselectedBorderColor = popupUnselectedBorder,
                                        modifier = Modifier.weight(1f)
                                    )

                                    // 2. Confusion / Review
                                    MinimalStatusIconButton(
                                        icon = Icons.Default.Psychology,
                                        contentDescription = "Confusion",
                                        brandColor = AmberWarning,
                                        isSelected = latestStatus.equals("confusion", ignoreCase = true),
                                        onClick = {
                                            onRateWord(word.id, "confusion")
                                            advanceOrClose()
                                        },
                                        height = 44.dp,
                                        unselectedContainerColor = popupUnselectedBg,
                                        unselectedBorderColor = popupUnselectedBorder,
                                        modifier = Modifier.weight(1f)
                                    )

                                    // 3. Don't Know
                                    MinimalStatusIconButton(
                                        icon = Icons.Default.Cancel,
                                        contentDescription = "Don't Know",
                                        brandColor = RoseError,
                                        isSelected = latestStatus.equals("dont_know", ignoreCase = true),
                                        onClick = {
                                            onRateWord(word.id, "dont_know")
                                            advanceOrClose()
                                        },
                                        height = 44.dp,
                                        unselectedContainerColor = popupUnselectedBg,
                                        unselectedBorderColor = popupUnselectedBorder,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Add / Upload Article Dialog (Editable Title and Author name by default, supports Option 1 format & Google Docs)
    if (isAdding) {
        ArticleEditorDialog(
            initialTitle = "Daily Reading Passage",
            initialAuthor = "Anonymous Author",
            initialContent = "",
            isEditing = false,
            initialTab = if (showAddDialogFromParent) initialAddDialogTabFromParent else localAddDialogTab,
            onDismiss = {
                showAddDialog = false
                onDismissAddDialog()
            },
            onSaveSingle = { title, content, author ->
                onSaveArticle(title, content, author, null)
                showAddDialog = false
                onDismissAddDialog()
            },
            onSaveSingleParsed = { parsed ->
                onSaveParsedArticle(parsed)
                showAddDialog = false
                onDismissAddDialog()
            },
            onSaveBatch = { parsedArticles ->
                if (parsedArticles.size == 1) {
                    onSaveParsedArticle(parsedArticles.first())
                } else {
                    onSaveParsedArticlesBatch(parsedArticles)
                }
                showAddDialog = false
                onDismissAddDialog()
            }
        )
    }

    // Multi-Article Book & PDF Studio Dialog
    if (showLocalBookStudio || showBookStudioFromParent) {
        ArticleBookStudioDialog(
            articles = articles,
            bookGroups = bookGroups,
            initialSelectedIds = studioInitialSelectedIds,
            onSaveBookGroup = onSaveBookGroup,
            onDeleteBookGroup = onDeleteBookGroup,
            onOpenPdfPreview = { title, subtitle, ordered ->
                showLocalBookStudio = false
                onDismissBookStudio()
                isSelectionMode = false
                selectedBookArticleIds = emptyList()
                pdfPreviewRequest = Triple(title, subtitle, ordered)
            },
            onDismiss = {
                showLocalBookStudio = false
                onDismissBookStudio()
            }
        )
    }

    // Live A4 PDF Preview & Download Dialog
    val activePreview = pdfPreviewRequest
    if (activePreview != null) {
        PdfBookPreviewDialog(
            bookTitle = activePreview.first,
            bookSubtitle = activePreview.second,
            articles = activePreview.third,
            onDismiss = { pdfPreviewRequest = null }
        )
    }

    // Edit Current Article Dialog (Title & Author & Content editable)
    if (showEditDialog && currentArticle != null) {
        ArticleEditorDialog(
            initialTitle = currentArticle.title,
            initialAuthor = currentArticle.author,
            initialContent = currentArticle.content,
            isEditing = true,
            onDismiss = { showEditDialog = false },
            onSaveSingle = { title, content, author ->
                onSaveArticle(title, content, author, currentArticle.id)
                showEditDialog = false
            },
            onSaveBatch = { parsedArticles ->
                if (parsedArticles.isNotEmpty()) {
                    val single = parsedArticles.first()
                    onSaveArticle(single.title, single.content, single.author, currentArticle.id)
                }
                showEditDialog = false
            }
        )
    }

    // Block Word Confirmation Dialog
    if (wordToBlockConfirmation != null) {
        val wordToBlock = wordToBlockConfirmation!!
        val wordLabel = getPlace1(wordToBlock).ifBlank { wordToBlock.word }
        Dialog(
            onDismissRequest = { wordToBlockConfirmation = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp, vertical = 24.dp)
                    .widthIn(max = 380.dp),
                shape = RoundedCornerShape(24.dp),
                color = Color.White,
                shadowElevation = 16.dp,
                border = BorderStroke(1.dp, SlateBorder.copy(alpha = 0.5f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFFFE4E6)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Block,
                            contentDescription = null,
                            tint = RoseError,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = "Block Word?",
                        fontFamily = PoppinsFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        color = SlateText,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = "Are you sure you want to block \"$wordLabel\"? This word will no longer be highlighted or matched in articles.",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 13.sp,
                        color = SlateMuted,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(20.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { wordToBlockConfirmation = null },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, SlateBorder.copy(alpha = 0.8f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = SlateMuted),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Cancel", fontFamily = PoppinsFontFamily, fontSize = 13.sp)
                        }

                        Button(
                            onClick = {
                                val wRaw = wordToBlock.word.trim().lowercase(Locale.ROOT)
                                val p1Raw = getPlace1(wordToBlock).trim().lowercase(Locale.ROOT)
                                val updatedBlocked = blockedWordsSet.toMutableSet().apply {
                                    if (wRaw.isNotBlank()) add(wRaw)
                                    if (p1Raw.isNotBlank()) add(p1Raw)
                                }
                                blockedWordsSet = updatedBlocked
                                blockedWordsPrefs.edit().putStringSet("blocked_words", updatedBlocked).apply()
                                matchedWordsForPopup = emptyList()
                                popupWordIndex = 0
                                wordToBlockConfirmation = null
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = RoseError),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Block", fontFamily = PoppinsFontFamily, fontWeight = FontWeight.Bold, color = Color.White, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }

    // Article Sync Dialog
    if (isSyncingDialogVisible) {
        var inputUrl by remember(syncUrl) { mutableStateOf(syncUrl) }
        val clipboardManager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager

        Dialog(
            onDismissRequest = {
                showSyncDialog = false
                onDismissSyncDialog()
            },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp, vertical = 24.dp)
                    .widthIn(max = 420.dp),
                shape = RoundedCornerShape(24.dp),
                color = Color.White,
                shadowElevation = 16.dp,
                border = BorderStroke(1.dp, SlateBorder.copy(alpha = 0.5f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(IndigoLight),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Sync, contentDescription = null, tint = IndigoPrimary, modifier = Modifier.size(17.dp))
                            }
                            Text(
                                text = "Synchronize Articles",
                                fontFamily = PoppinsFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 17.sp,
                                color = SlateText
                            )
                        }

                        IconButton(
                            onClick = {
                                showSyncDialog = false
                                onDismissSyncDialog()
                            },
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(SlateLight)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Close", tint = SlateMuted, modifier = Modifier.size(15.dp))
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = "Sync articles from your Google Doc or source text. Matching titles will be updated, new articles will be added, and deleted articles will never be re-synced.",
                        fontSize = 12.sp,
                        color = SlateMuted
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    OutlinedTextField(
                        value = inputUrl,
                        onValueChange = { inputUrl = it },
                        label = { Text("Google Doc Link or Raw Text") },
                        placeholder = { Text("https://docs.google.com/document/d/...") },
                        trailingIcon = {
                            IconButton(onClick = {
                                try {
                                    val clip = clipboardManager?.primaryClip
                                    if (clip != null && clip.itemCount > 0) {
                                        val pasteText = clip.getItemAt(0).text?.toString() ?: ""
                                        if (pasteText.isNotBlank()) {
                                            inputUrl = pasteText
                                        }
                                    }
                                } catch (_: Exception) {}
                            }) {
                                Icon(Icons.Default.ContentPaste, contentDescription = "Paste Link", tint = IndigoPrimary)
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(18.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                showSyncDialog = false
                                onDismissSyncDialog()
                            },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, SlateBorder.copy(alpha = 0.8f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = SlateMuted),
                            modifier = Modifier.weight(0.8f)
                        ) {
                            Text("Cancel", fontFamily = PoppinsFontFamily, fontSize = 13.sp)
                        }

                        Button(
                            onClick = {
                                if (inputUrl.isNotBlank()) {
                                    onSetSyncUrl(inputUrl.trim())
                                    onSync(inputUrl.trim())
                                    showSyncDialog = false
                                    onDismissSyncDialog()
                                }
                            },
                            enabled = inputUrl.isNotBlank() && !isSyncing,
                            colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1.2f)
                        ) {
                            if (isSyncing) {
                                CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = Color.White)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Syncing...", fontSize = 13.sp)
                            } else {
                                Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Sync Now", fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    // Reader Controls Bottom Sheet (Matches the minimalist aesthetic in user reference)
    if (showReadingControlsSheet && currentArticle != null) {
        val currentIndex = articles.indexOfFirst { it.id == currentArticle.id }.coerceAtLeast(0)
        ModalBottomSheet(
            onDismissRequest = { showReadingControlsSheet = false },
            containerColor = if (isReaderNightMode) Color(0xFF1E293B) else Color.White,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            dragHandle = {
                Box(
                    modifier = Modifier
                        .padding(top = 10.dp, bottom = 8.dp)
                        .width(40.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(if (isReaderNightMode) Color(0xFF475569) else Color(0xFFCBD5E1))
                )
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 1. Top Circular/Pill Action Buttons (Headphones, Theme, Bookmark, Font, Filter)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Headphones (Audio Reading / TTS)
                    IconButton(
                        onClick = {
                            if (isSpeaking) {
                                tts?.stop()
                                isSpeaking = false
                            } else {
                                tts?.speak(currentArticle.content, TextToSpeech.QUEUE_FLUSH, null, "article_tts")
                                isSpeaking = true
                            }
                        },
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(if (isSpeaking) IndigoPrimary else (if (isReaderNightMode) Color(0xFF334155) else Color(0xFFF1F5F9)))
                    ) {
                        Icon(
                            Icons.Default.Headphones,
                            contentDescription = "Audio Reading",
                            tint = if (isSpeaking) Color.White else (if (isReaderNightMode) Color(0xFFE2E8F0) else Color(0xFF475569)),
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    // Night / Paper Mode
                    IconButton(
                        onClick = {
                            isReaderNightMode = !isReaderNightMode
                            readerPrefs.edit().putBoolean("reader_night_mode", isReaderNightMode).apply()
                        },
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(if (isReaderNightMode) Color(0xFF312E81) else Color(0xFFF1F5F9))
                    ) {
                        Icon(
                            if (isReaderNightMode) Icons.Default.WbSunny else Icons.Default.NightlightRound,
                            contentDescription = "Toggle Theme",
                            tint = if (isReaderNightMode) Color(0xFFFDE047) else Color(0xFF475569),
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    // Bookmark
                    IconButton(
                        onClick = { isBookmarked = !isBookmarked },
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(if (isBookmarked) Color(0xFFFEF3C7) else (if (isReaderNightMode) Color(0xFF334155) else Color(0xFFF1F5F9)))
                    ) {
                        Icon(
                            if (isBookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                            contentDescription = "Bookmark",
                            tint = if (isBookmarked) Color(0xFFD97706) else (if (isReaderNightMode) Color(0xFFE2E8F0) else Color(0xFF475569)),
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    // Font Style (Serif vs Sans)
                    IconButton(
                        onClick = {
                            readerFontFamily = if (readerFontFamily == "serif") "sans" else "serif"
                            readerPrefs.edit().putString("reader_font_family", readerFontFamily).apply()
                        },
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(if (readerFontFamily == "serif") IndigoLight else (if (isReaderNightMode) Color(0xFF334155) else Color(0xFFF1F5F9)))
                    ) {
                        Icon(
                            Icons.Default.FontDownload,
                            contentDescription = "Toggle Font",
                            tint = if (readerFontFamily == "serif") IndigoPrimary else (if (isReaderNightMode) Color(0xFFE2E8F0) else Color(0xFF475569)),
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    // Word Match Filter (Full vs Partial, Min length: 3, 4, 5, 5+)
                    IconButton(
                        onClick = { showWordMatchFilterDialog = true },
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(if (readerMatchMode == "partial" || readerMinWordLength != "3") IndigoLight else (if (isReaderNightMode) Color(0xFF334155) else Color(0xFFF1F5F9)))
                    ) {
                        Icon(
                            Icons.Default.FilterAlt,
                            contentDescription = "Word Match Filter",
                            tint = if (readerMatchMode == "partial" || readerMinWordLength != "3") IndigoPrimary else (if (isReaderNightMode) Color(0xFFE2E8F0) else Color(0xFF475569)),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                // 2. Chapters Section
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Chapters",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isReaderNightMode) Color(0xFFE2E8F0) else Color(0xFF0F172A)
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isReaderNightMode) Color(0xFF334155) else Color(0xFFF8FAFC))
                            .border(1.dp, if (isReaderNightMode) Color(0xFF475569) else Color(0xFFE2E8F0), RoundedCornerShape(12.dp))
                            .clickable { showChaptersDropdown = true }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${currentIndex + 1}   ${currentArticle.title}",
                                fontFamily = FontFamily.Serif,
                                fontSize = 13.5.sp,
                                color = if (isReaderNightMode) Color.White else Color(0xFF1E293B),
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                Icons.Default.KeyboardArrowDown,
                                contentDescription = null,
                                tint = if (isReaderNightMode) Color(0xFF94A3B8) else Color(0xFF64748B)
                            )
                        }

                        DropdownMenu(
                            expanded = showChaptersDropdown,
                            onDismissRequest = { showChaptersDropdown = false },
                            modifier = Modifier.widthIn(max = 320.dp)
                        ) {
                            articles.forEachIndexed { idx, art ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = "${idx + 1}. ${art.title}",
                                            fontFamily = FontFamily.Serif,
                                            fontSize = 13.sp,
                                            fontWeight = if (idx == currentIndex) FontWeight.Bold else FontWeight.Normal,
                                            color = if (idx == currentIndex) IndigoPrimary else Color.Unspecified
                                        )
                                    },
                                    onClick = {
                                        onSelectArticle(art)
                                        showChaptersDropdown = false
                                    }
                                )
                            }
                        }
                    }
                }

                // 3. Text Size & Scrolling Section
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Left Column: Text Size
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Text Size",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (isReaderNightMode) Color(0xFF94A3B8) else Color(0xFF64748B)
                        )

                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isReaderNightMode) Color(0xFF334155) else Color(0xFFF1F5F9))
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            val sizes = listOf(14f, 17f, 21f)
                            sizes.forEach { sz ->
                                val isSelected = kotlin.math.abs(readerFontSize - sz) < 1.5f
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (isSelected) (if (isReaderNightMode) Color(0xFF1E293B) else Color.White) else Color.Transparent)
                                        .clickable {
                                            readerFontSize = sz
                                            readerPrefs.edit().putFloat("reader_font_size", sz).apply()
                                        }
                                        .padding(vertical = 6.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "A",
                                        fontFamily = FontFamily.Serif,
                                        fontSize = (sz * 0.9f).sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isSelected) IndigoPrimary else (if (isReaderNightMode) Color(0xFFCBD5E1) else Color(0xFF475569))
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.width(20.dp))

                    // Right Column: Scrolling
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Scrolling",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (isReaderNightMode) Color(0xFF94A3B8) else Color(0xFF64748B)
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isReaderNightMode) Color(0xFF334155) else Color(0xFFF1F5F9))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (isContinuousScroll) "Continuous" else "Paged",
                                fontSize = 11.5.sp,
                                color = if (isReaderNightMode) Color(0xFFE2E8F0) else Color(0xFF334155)
                            )
                            Switch(
                                checked = isContinuousScroll,
                                onCheckedChange = {
                                    isContinuousScroll = it
                                    readerPrefs.edit().putBoolean("reader_continuous_scroll", it).apply()
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = IndigoPrimary
                                )
                            )
                        }
                    }
                }

                // 3.5 Word Match Filter Section (Place 1, 2, 3 / Full vs Partial / Min Length: 3, 4, 5, 5+)
                WordMatchFilterSection(
                    matchMode = readerMatchMode,
                    minWordLength = readerMinWordLength,
                    isNightMode = isReaderNightMode,
                    onMatchModeChange = { newMode ->
                        readerMatchMode = newMode
                        readerPrefs.edit().putString("reader_match_mode", newMode).apply()
                    },
                    onMinWordLengthChange = { newLen ->
                        readerMinWordLength = newLen
                        readerPrefs.edit().putString("reader_min_word_length", newLen).apply()
                    }
                )

                // 4. Fine-tuning Slider with Sun and Moon icons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        Icons.Default.WbSunny,
                        contentDescription = null,
                        tint = if (isReaderNightMode) Color(0xFF94A3B8) else Color(0xFF64748B),
                        modifier = Modifier.size(16.dp)
                    )

                    Slider(
                        value = readerFontSize,
                        onValueChange = {
                            readerFontSize = it
                            readerPrefs.edit().putFloat("reader_font_size", it).apply()
                        },
                        valueRange = 13f..26f,
                        modifier = Modifier.weight(1f),
                        colors = SliderDefaults.colors(
                            thumbColor = IndigoPrimary,
                            activeTrackColor = IndigoPrimary,
                            inactiveTrackColor = if (isReaderNightMode) Color(0xFF334155) else Color(0xFFE2E8F0)
                        )
                    )

                    Icon(
                        Icons.Default.NightlightRound,
                        contentDescription = null,
                        tint = if (isReaderNightMode) Color(0xFF94A3B8) else Color(0xFF64748B),
                        modifier = Modifier.size(16.dp)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }

    // Unified Articles & Reader Settings Dialog
    if (isReaderSettingsVisible) {
        ReaderSettingsDialog(
            fontSize = readerFontSize,
            paddingDp = readerPaddingDp,
            lineSpacing = readerLineSpacing,
            fontFamily = readerFontFamily,
            highlightBold = readerHighlightBold,
            isJustified = readerJustify,
            isSelectionMode = isSelectionMode,
            isSyncing = isSyncing,
            onAddManual = {
                showLocalReaderSettings = false
                onDismissReaderSettings()
                localAddDialogTab = 0
                showAddDialog = true
            },
            onImportWebUrl = {
                showLocalReaderSettings = false
                onDismissReaderSettings()
                localAddDialogTab = 1
                showAddDialog = true
            },
            onOpenSync = {
                showLocalReaderSettings = false
                onDismissReaderSettings()
                showSyncDialog = true
            },
            onToggleSelectionMode = {
                showLocalReaderSettings = false
                onDismissReaderSettings()
                if (isSelectionMode) {
                    isSelectionMode = false
                    selectedBookArticleIds = emptyList()
                } else {
                    isSelectionMode = true
                }
            },
            onOpenBookStudio = {
                showLocalReaderSettings = false
                onDismissReaderSettings()
                studioInitialSelectedIds = selectedBookArticleIds
                showLocalBookStudio = true
            },
            onSave = { newSize, newPadding, newSpacing, newFont, newBold, newJust ->
                readerFontSize = newSize
                readerPaddingDp = newPadding
                readerLineSpacing = newSpacing
                readerFontFamily = newFont
                readerHighlightBold = newBold
                readerJustify = newJust
                readerPrefs.edit()
                    .putFloat("reader_font_size", newSize)
                    .putInt("reader_padding_dp", newPadding)
                    .putFloat("reader_line_spacing", newSpacing)
                    .putString("reader_font_family", newFont)
                    .putString("reader_highlight_bold", newBold)
                    .putBoolean("reader_justify", newJust)
                    .apply()
            },
            onDismiss = {
                showLocalReaderSettings = false
                onDismissReaderSettings()
            }
        )
    }

    // Course Selection Filter Dialog for Word Matching
    if (showCourseFilterDialog) {
        CourseFilterDialog(
            courses = courses,
            selectedCourseIds = selectedCourseIds,
            words = words,
            onSelectCourses = { newSelection ->
                selectedCourseIds = newSelection
                coursePrefs.edit().putStringSet("selected_courses", newSelection).apply()
            },
            onAddSampleData = onAddSampleData,
            onDismiss = { showCourseFilterDialog = false }
        )
    }

    // Word Match Filter Dialog (Full vs Partial, Min length 3, 4, 5, 5+)
    if (showWordMatchFilterDialog) {
        WordMatchFilterDialog(
            matchMode = readerMatchMode,
            minWordLength = readerMinWordLength,
            isNightMode = isReaderNightMode,
            onMatchModeChange = { newMode ->
                readerMatchMode = newMode
                readerPrefs.edit().putString("reader_match_mode", newMode).apply()
            },
            onMinWordLengthChange = { newLen ->
                readerMinWordLength = newLen
                readerPrefs.edit().putString("reader_min_word_length", newLen).apply()
            },
            onDismiss = { showWordMatchFilterDialog = false }
        )
    }
}

private data class ReaderTokenMatch(
    val place: Int, // 1, 2, or 3
    val words: List<VocabularyWordEntity>
)

/**
 * Builds an AnnotatedString that highlights words matching Place 1 (Word), Place 2 (Meaning), or Place 3 (Synonym/Example).
 * Supports Full Word (পূর্ণ শব্দ) vs Partial Word / Substring (শব্দাংশ) matching.
 * Enforces minimum character count requirement (3, 4, 5, 5+).
 * Normal text with color - no background highlight, no underline. Bolded for high visibility.
 * Prevents duplicate highlighting of the same word in the same article.
 * Uses Aikya font for Bengali text.
 */
private fun buildPlaceHighlightedAnnotatedString(
    content: String,
    place1MultiMap: Map<String, List<VocabularyWordEntity>>,
    place2MultiMap: Map<String, List<VocabularyWordEntity>>,
    place3MultiMap: Map<String, List<VocabularyWordEntity>>,
    matchMode: String = "full", // "full" or "partial"
    minWordLengthSetting: String = "3", // "3", "4", "5", "5+"
    isExtraBold: Boolean = false,
    isNightMode: Boolean = false,
    latinFontFamily: FontFamily = TinosFontFamily,
    baseFontWeight: FontWeight = FontWeight.Normal,
    seenKeys: MutableSet<String> = mutableSetOf(),
    parseInlineLinks: Boolean = false,
    tokenToWordsMap: MutableMap<String, List<VocabularyWordEntity>> = mutableMapOf()
): AnnotatedString {
    val minLen = when (minWordLengthSetting) {
        "3" -> 3
        "4" -> 4
        "5" -> 5
        "5+" -> 6
        else -> 3
    }

    val eligiblePlace1 = if (matchMode == "partial") {
        place1MultiMap.keys.filter { it.length >= minLen }.sortedByDescending { it.length }
    } else emptyList()

    val eligiblePlace2 = if (matchMode == "partial") {
        place2MultiMap.keys.filter { it.length >= minLen }.sortedByDescending { it.length }
    } else emptyList()

    val eligiblePlace3 = if (matchMode == "partial") {
        place3MultiMap.keys.filter { it.length >= minLen }.sortedByDescending { it.length }
    } else emptyList()

    val matchMemo = mutableMapOf<String, ReaderTokenMatch?>()

    fun findMatch(cleanToken: String): ReaderTokenMatch? {
        if (cleanToken.length < minLen) return null
        return matchMemo.getOrPut(cleanToken) {
            if (place1MultiMap.containsKey(cleanToken)) {
                ReaderTokenMatch(1, place1MultiMap[cleanToken] ?: emptyList())
            } else if (place2MultiMap.containsKey(cleanToken)) {
                ReaderTokenMatch(2, place2MultiMap[cleanToken] ?: emptyList())
            } else if (place3MultiMap.containsKey(cleanToken)) {
                ReaderTokenMatch(3, place3MultiMap[cleanToken] ?: emptyList())
            } else if (matchMode == "partial") {
                val p1Key = eligiblePlace1.firstOrNull { k ->
                    cleanToken.contains(k) || k.contains(cleanToken)
                }
                if (p1Key != null) {
                    ReaderTokenMatch(1, place1MultiMap[p1Key] ?: emptyList())
                } else {
                    val p2Key = eligiblePlace2.firstOrNull { k ->
                        cleanToken.contains(k) || k.contains(cleanToken)
                    }
                    if (p2Key != null) {
                        ReaderTokenMatch(2, place2MultiMap[p2Key] ?: emptyList())
                    } else {
                        val p3Key = eligiblePlace3.firstOrNull { k ->
                            cleanToken.contains(k) || k.contains(cleanToken)
                        }
                        if (p3Key != null) {
                            ReaderTokenMatch(3, place3MultiMap[p3Key] ?: emptyList())
                        } else null
                    }
                }
            } else {
                null
            }
        }
    }

    val segments = if (parseInlineLinks) {
        ArticleRichContentParser.parseInlineSegments(content)
    } else {
        listOf(com.example.data.pdf.InlineRichSegment(content, null))
    }

    return buildAnnotatedString {
        val regex = Regex("""[\w\u0980-\u09FF]+|[^\w\s\u0980-\u09FF]+|\s+""")
        val targetWeight = if (isExtraBold) FontWeight.Black else FontWeight.ExtraBold
        val place1Color = if (isNightMode) Color(0xFF60A5FA) else Color(0xFF1D4ED8)
        val place2Color = if (isNightMode) Color(0xFF34D399) else Color(0xFF047857)
        val place3Color = if (isNightMode) Color(0xFFFBBF24) else Color(0xFFD97706)
        val linkColor = if (isNightMode) Color(0xFF60A5FA) else Color(0xFF2563EB)

        val codeBg = if (isNightMode) Color(0xFF1E293B) else Color(0xFFF1F5F9)
        for (seg in segments) {
            val isLink = seg.url != null
            val segWeight = if (seg.isBold) FontWeight.Bold else baseFontWeight
            val segStyle = if (seg.isItalic) androidx.compose.ui.text.font.FontStyle.Italic else androidx.compose.ui.text.font.FontStyle.Normal
            val segDecoration = when {
                isLink && seg.isStrikethrough -> TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
                isLink -> TextDecoration.Underline
                seg.isStrikethrough -> TextDecoration.LineThrough
                else -> TextDecoration.None
            }
            if (isLink) {
                pushStringAnnotation(tag = "LINK_URL", annotation = seg.url!!)
            }

            val matches = regex.findAll(seg.text)
            for (m in matches) {
                val token = m.value
                val cleanToken = token.trim().lowercase(Locale.ROOT)
                val matchInfo = findMatch(cleanToken)
                val isAlreadySeen = seenKeys.contains(cleanToken)

                if (matchInfo != null && !isAlreadySeen) {
                    seenKeys.add(cleanToken)
                    tokenToWordsMap[cleanToken] = matchInfo.words
                    val isBengali = isBengaliText(token)
                    val highlightColor = when (matchInfo.place) {
                        1 -> place1Color
                        2 -> place2Color
                        else -> place3Color
                    }
                    pushStringAnnotation(tag = "VOCAB_MATCH", annotation = cleanToken)
                    withStyle(
                        SpanStyle(
                            color = highlightColor,
                            fontWeight = targetWeight,
                            fontStyle = segStyle,
                            background = if (seg.isCode) codeBg else Color.Unspecified,
                            fontFamily = when {
                                seg.isCode && !isBengali -> FontFamily.Monospace
                                isBengali -> AikyaFontFamily
                                else -> latinFontFamily
                            },
                            textDecoration = segDecoration,
                            fontSynthesis = FontSynthesis.All
                        )
                    ) {
                        append(token)
                    }
                    pop()
                } else {
                    val isBengali = isBengaliText(token)
                    withStyle(
                        SpanStyle(
                            fontFamily = when {
                                seg.isCode && !isBengali -> FontFamily.Monospace
                                isBengali -> AikyaFontFamily
                                else -> latinFontFamily
                            },
                            fontWeight = segWeight,
                            fontStyle = segStyle,
                            background = if (seg.isCode) codeBg else Color.Unspecified,
                            color = if (isLink) linkColor else Color.Unspecified,
                            textDecoration = segDecoration
                        )
                    ) {
                        append(token)
                    }
                }
            }

            if (isLink) {
                pop()
            }
        }
    }
}

@Composable
private fun ArticleReaderImageCard(
    url: String,
    caption: String,
    captionFontFamily: FontFamily,
    captionColor: Color,
    borderColor: Color
) {
    var loadFailed by remember(url) { mutableStateOf(false) }
    if (loadFailed || url.isBlank()) return

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AsyncImage(
            model = url,
            contentDescription = caption.ifBlank { "Article image" },
            contentScale = ContentScale.FillWidth,
            onError = { loadFailed = true },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 260.dp)
                .clip(RoundedCornerShape(4.dp))
                .border(0.7.dp, borderColor, RoundedCornerShape(4.dp))
        )
        if (caption.isNotBlank()) {
            Spacer(modifier = Modifier.height(5.dp))
            Text(
                text = caption,
                fontFamily = captionFontFamily,
                fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                fontSize = 11.sp,
                color = captionColor,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(0.92f)
            )
        }
    }
}

private data class RenderedReaderBlock(
    val block: ArticleContentBlock,
    val text: AnnotatedString = AnnotatedString(""),
    val tableHeaders: List<AnnotatedString> = emptyList(),
    val tableRows: List<List<AnnotatedString>> = emptyList()
)

@Composable
private fun ArticleReaderTableCard(
    table: ArticleContentBlock.TableBlock,
    headerCells: List<AnnotatedString>,
    rowCells: List<List<AnnotatedString>>,
    fontSizeSp: Float,
    lineSpacing: Float,
    latinFontFamily: FontFamily,
    textColor: Color,
    accentColor: Color,
    borderColor: Color,
    isNightMode: Boolean,
    onCellTap: (AnnotatedString, Int) -> Unit
) {
    val colCount = maxOf(table.headers.size, table.rows.maxOfOrNull { it.size } ?: 0).coerceAtLeast(1)
    val allRawRows = buildList {
        if (table.headers.isNotEmpty()) add(table.headers)
        addAll(table.rows)
    }
    if (allRawRows.isEmpty()) return

    val headerBg = if (isNightMode) accentColor.copy(alpha = 0.16f) else Color(0xFFEEF2FF)
    val zebraBg = if (isNightMode) Color.White.copy(alpha = 0.04f) else Color(0xFFF8FAFC)
    val cellFontSp = (fontSizeSp * 0.88f).coerceIn(11f, 18f)
    val cellLineHeightSp = (cellFontSp * lineSpacing.coerceAtMost(1.45f))

    val colWeights = remember(table) {
        (0 until colCount).map { colIdx ->
            val maxLen = allRawRows.maxOfOrNull { it.getOrNull(colIdx).orEmpty().length } ?: 6
            (maxLen / 8f).coerceIn(0.9f, 3.0f)
        }
    }
    val colWidthsDp = remember(table, fontSizeSp) {
        (0 until colCount).map { colIdx ->
            val maxLen = allRawRows.maxOfOrNull { it.getOrNull(colIdx).orEmpty().length } ?: 6
            (maxLen * (cellFontSp * 0.62f) + 24f).coerceIn(92f, 220f).dp
        }
    }

    val useHorizontalScroll = colCount >= 4

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = Color.Transparent,
        border = BorderStroke(0.8.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(RoundedCornerShape(8.dp))
    ) {
        val contentModifier = if (useHorizontalScroll) {
            Modifier.horizontalScroll(rememberScrollState())
        } else {
            Modifier.fillMaxWidth()
        }

        Column(modifier = contentModifier) {
            @Composable
            fun renderTableRow(
                cells: List<AnnotatedString>,
                rawCells: List<String>,
                isHeader: Boolean,
                bgColor: Color,
                showBottomDivider: Boolean
            ) {
                Row(
                    modifier = Modifier
                        .let { if (useHorizontalScroll) it else it.fillMaxWidth() }
                        .height(IntrinsicSize.Min)
                        .background(bgColor)
                ) {
                    for (colIdx in 0 until colCount) {
                        val cellText = cells.getOrElse(colIdx) { AnnotatedString(rawCells.getOrNull(colIdx).orEmpty()) }
                        val rawCell = rawCells.getOrNull(colIdx).orEmpty()
                        val cellModifier = if (useHorizontalScroll) {
                            Modifier.width(colWidthsDp[colIdx])
                        } else {
                            Modifier.weight(colWeights[colIdx])
                        }
                        Box(
                            modifier = cellModifier
                                .fillMaxHeight()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            ClickableText(
                                text = cellText,
                                style = TextStyle(
                                    fontSize = cellFontSp.sp,
                                    lineHeight = cellLineHeightSp.sp,
                                    fontWeight = if (isHeader) FontWeight.Bold else FontWeight.Normal,
                                    color = textColor,
                                    fontFamily = if (isBengaliText(rawCell)) AikyaFontFamily else latinFontFamily
                                ),
                                onClick = { offset -> onCellTap(cellText, offset) }
                            )
                        }
                        if (colIdx < colCount - 1) {
                            Box(
                                modifier = Modifier
                                    .width(0.8.dp)
                                    .fillMaxHeight()
                                    .background(borderColor)
                            )
                        }
                    }
                }
                if (showBottomDivider) {
                    HorizontalDivider(thickness = 0.8.dp, color = borderColor)
                }
            }

            if (table.hasHeaderRow && headerCells.isNotEmpty()) {
                renderTableRow(
                    cells = headerCells,
                    rawCells = table.headers,
                    isHeader = true,
                    bgColor = headerBg,
                    showBottomDivider = rowCells.isNotEmpty()
                )
            }

            rowCells.forEachIndexed { rIdx, rCells ->
                renderTableRow(
                    cells = rCells,
                    rawCells = table.rows.getOrElse(rIdx) { emptyList() },
                    isHeader = false,
                    bgColor = if (rIdx % 2 == 1) zebraBg else Color.Transparent,
                    showBottomDivider = rIdx < rowCells.lastIndex
                )
            }
        }
    }
}

@Composable
private fun ArticleReaderCodeCard(
    language: String,
    code: String,
    fontSizeSp: Float,
    textColor: Color,
    mutedColor: Color,
    borderColor: Color,
    isNightMode: Boolean
) {
    val bgColor = if (isNightMode) Color(0xFF1E293B) else Color(0xFFF8FAFC)
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = bgColor,
        border = BorderStroke(0.8.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            if (language.isNotBlank()) {
                Text(
                    text = language.uppercase(Locale.ROOT),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = mutedColor,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
            }
            Box(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                Text(
                    text = code,
                    fontFamily = FontFamily.Monospace,
                    fontSize = (fontSizeSp * 0.86f).coerceIn(11f, 16f).sp,
                    lineHeight = (fontSizeSp * 1.25f).sp,
                    color = textColor
                )
            }
        }
    }
}

@Composable
private fun ArticleEditorDialog(
    initialTitle: String,
    initialAuthor: String,
    initialContent: String,
    isEditing: Boolean,
    initialTab: Int = 0,
    onDismiss: () -> Unit,
    onSaveSingle: (title: String, content: String, author: String) -> Unit,
    onSaveSingleParsed: (ParsedArticleItem) -> Unit = { item -> onSaveSingle(item.title, item.content, item.author) },
    onSaveBatch: (List<ParsedArticleItem>) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    // 0: Single, 1: Bulk URLs
    var selectedTab by remember { mutableIntStateOf(if (isEditing) 0 else initialTab.coerceIn(0, 1)) }

    // Single / Text states
    var title by remember { mutableStateOf(initialTitle) }
    var author by remember { mutableStateOf(initialAuthor) }
    var content by remember { mutableStateOf(initialContent) }
    var fetchedWebMeta by remember { mutableStateOf<ParsedArticleItem?>(null) }

    // Bulk URLs states
    var bulkUrlsInput by remember { mutableStateOf("") }
    var isBatchImportingBulk by remember { mutableStateOf(false) }
    var bulkImportProgress by remember { mutableStateOf(0 to 0) }
    var bulkErrorMessage by remember { mutableStateOf<String?>(null) }

    val detectedBulkUrls = remember(bulkUrlsInput) {
        val regex = Regex("""https?://[^\s,;"'<>]+""")
        regex.findAll(bulkUrlsInput)
            .map { it.value.trim().trimEnd('.', ',', ';') }
            .distinct()
            .toList()
    }

    // Single Tab: Web URL state
    var singleWebUrl by remember { mutableStateOf("") }
    var isExtractingSingleWeb by remember { mutableStateOf(false) }
    var singleWebErrorMessage by remember { mutableStateOf<String?>(null) }

    // Live parse detection for manual text
    val liveParsedArticles = remember(content, title, author) {
        if (content.isBlank()) emptyList()
        else ArticleParser.parseArticles(content, title, author)
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                var fileName = "Imported Article"
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx != -1 && cursor.moveToFirst()) {
                        fileName = cursor.getString(nameIdx).substringBeforeLast(".")
                    }
                }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val fileText = stream.bufferedReader().readText()
                    val parsed = ArticleParser.parseArticles(fileText, fileName, "Anonymous Author")
                    if (parsed.size == 1 && !fileText.contains("#") && !fileText.contains("---")) {
                        title = parsed.first().title
                        author = parsed.first().author
                        content = parsed.first().content
                    } else {
                        content = fileText
                        if (parsed.size == 1) {
                            title = parsed.first().title
                            author = parsed.first().author
                        }
                    }
                }
            } catch (_: Exception) {}
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp, vertical = 24.dp)
                .widthIn(max = 440.dp),
            shape = RoundedCornerShape(24.dp),
            color = Color.White,
            shadowElevation = 16.dp,
            border = BorderStroke(1.dp, SlateBorder.copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isEditing) "Edit Article" else "Import Article",
                        fontFamily = PoppinsFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        color = SlateText
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(SlateLight)
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Close",
                            tint = SlateMuted,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                if (!isEditing) {
                    // Minimal Segmented Pill Tabs
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFFF1F5F9))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(
                            0 to ("Single" to Icons.Default.Description),
                            1 to ("Bulk" to Icons.Default.FormatListBulleted)
                        ).forEach { (tabIndex, pair) ->
                            val (label, icon) = pair
                            val isSelected = selectedTab == tabIndex
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { selectedTab = tabIndex },
                                color = if (isSelected) Color.White else Color.Transparent,
                                shadowElevation = if (isSelected) 1.5.dp else 0.dp,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(vertical = 7.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        icon,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp),
                                        tint = if (isSelected) IndigoPrimary else SlateMuted
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = label,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isSelected) IndigoPrimary else SlateMuted
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                }

                // Scrollable Content
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when (selectedTab) {
                    1 -> {
                        OutlinedTextField(
                            value = bulkUrlsInput,
                            onValueChange = {
                                bulkUrlsInput = it
                                bulkErrorMessage = null
                            },
                            label = { Text("URLs") },
                            placeholder = { Text("Paste links, one per line...") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(140.dp),
                            maxLines = 8
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (detectedBulkUrls.isNotEmpty()) IndigoLight else SlateLight
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        if (detectedBulkUrls.isNotEmpty()) Icons.Default.CheckCircle else Icons.Default.Link,
                                        contentDescription = null,
                                        modifier = Modifier.size(13.dp),
                                        tint = if (detectedBulkUrls.isNotEmpty()) IndigoPrimary else SlateMuted
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "${detectedBulkUrls.size} URLs",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = if (detectedBulkUrls.isNotEmpty()) IndigoPrimary else SlateMuted
                                    )
                                }
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(
                                    onClick = {
                                        try {
                                            val clipService = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                            val clipText = clipService?.primaryClip?.getItemAt(0)?.text?.toString()
                                            if (!clipText.isNullOrBlank()) {
                                                bulkUrlsInput = if (bulkUrlsInput.isBlank()) clipText.trim()
                                                else bulkUrlsInput.trim() + "\n" + clipText.trim()
                                                bulkErrorMessage = null
                                            }
                                        } catch (_: Exception) {}
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(13.dp), tint = IndigoPrimary)
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text("Paste", fontSize = 11.sp, color = IndigoPrimary)
                                }

                                if (bulkUrlsInput.isNotBlank()) {
                                    TextButton(
                                        onClick = { bulkUrlsInput = "" },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text("Clear", fontSize = 11.sp, color = SlateMuted)
                                    }
                                }
                            }
                        }

                        if (bulkErrorMessage != null) {
                            Text(text = bulkErrorMessage ?: "", color = RoseError, fontSize = 11.sp)
                        }

                        if (isBatchImportingBulk) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = "Importing ${bulkImportProgress.first} of ${bulkImportProgress.second}...",
                                    fontSize = 11.sp,
                                    color = IndigoPrimary
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                LinearProgressIndicator(
                                    progress = {
                                        if (bulkImportProgress.second > 0)
                                            bulkImportProgress.first.toFloat() / bulkImportProgress.second.toFloat()
                                        else 0f
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = IndigoPrimary
                                )
                            }
                        }
                    }

                    0 -> {
                        // Single Article
                        if (!isEditing) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = singleWebUrl,
                                    onValueChange = {
                                        singleWebUrl = it
                                        singleWebErrorMessage = null
                                    },
                                    label = { Text("Link") },
                                    placeholder = { Text("Paste article link") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                    leadingIcon = {
                                        Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(16.dp), tint = SlateMuted)
                                    },
                                    trailingIcon = {
                                        if (isExtractingSingleWeb) {
                                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = IndigoPrimary)
                                        } else if (singleWebUrl.isNotBlank()) {
                                            IconButton(
                                                onClick = {
                                                    isExtractingSingleWeb = true
                                                    singleWebErrorMessage = null
                                                    coroutineScope.launch {
                                                        val fetchResult = ArticleParser.fetchWebArticle(singleWebUrl.trim())
                                                        isExtractingSingleWeb = false
                                                        fetchResult.fold(
                                                            onSuccess = { item ->
                                                                title = item.title
                                                                author = item.author
                                                                content = item.content
                                                                fetchedWebMeta = item
                                                                singleWebUrl = ""
                                                            },
                                                            onFailure = { err ->
                                                                singleWebErrorMessage = err.message ?: "Failed to extract link"
                                                            }
                                                        )
                                                    }
                                                }
                                            ) {
                                                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Fetch", tint = IndigoPrimary, modifier = Modifier.size(18.dp))
                                            }
                                        } else {
                                            IconButton(onClick = {
                                                try {
                                                    val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                    val txt = clip?.primaryClip?.getItemAt(0)?.text?.toString()
                                                    if (!txt.isNullOrBlank()) {
                                                        singleWebUrl = txt.trim()
                                                        singleWebErrorMessage = null
                                                    }
                                                } catch (_: Exception) {}
                                            }) {
                                                Icon(Icons.Default.ContentPaste, contentDescription = "Paste", tint = IndigoPrimary, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                )

                                OutlinedButton(
                                    onClick = { filePickerLauncher.launch(arrayOf("text/plain", "text/*", "*/*")) },
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.height(52.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp)
                                ) {
                                    Icon(Icons.Default.UploadFile, contentDescription = "File", modifier = Modifier.size(17.dp), tint = IndigoPrimary)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("File", fontSize = 11.5.sp, color = IndigoPrimary)
                                }
                            }

                            if (singleWebErrorMessage != null) {
                                Text(singleWebErrorMessage ?: "", color = RoseError, fontSize = 11.sp)
                            }
                        }

                        if (!isEditing && liveParsedArticles.size > 1) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = IndigoLight
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = IndigoPrimary, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("${liveParsedArticles.size} articles found in text", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = IndigoPrimary)
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = title,
                                    onValueChange = { title = it },
                                    label = { Text("Title") },
                                    placeholder = { Text("Title") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1.3f)
                                )

                                OutlinedTextField(
                                    value = author,
                                    onValueChange = { author = it },
                                    label = { Text("Author") },
                                    placeholder = { Text("Author") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        OutlinedTextField(
                            value = content,
                            onValueChange = { content = it },
                            label = { Text("Content *") },
                            placeholder = { Text("Paste or type text...") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp),
                            maxLines = 10
                        )
                    }
                }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

                // Footer Row with Cancel and Primary action
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, SlateBorder.copy(alpha = 0.8f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = SlateMuted),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Cancel", fontSize = 12.sp)
                    }

                    when (selectedTab) {
                        1 -> {
                            Button(
                                onClick = {
                                    if (detectedBulkUrls.isNotEmpty()) {
                                        isBatchImportingBulk = true
                                        bulkErrorMessage = null
                                        bulkImportProgress = 0 to detectedBulkUrls.size
                                        coroutineScope.launch {
                                            val fetched = ArticleParser.fetchBulkWebArticles(detectedBulkUrls) { cur, tot, _ ->
                                                bulkImportProgress = cur to tot
                                            }
                                            isBatchImportingBulk = false
                                            if (fetched.isNotEmpty()) {
                                                onSaveBatch(fetched)
                                            } else {
                                                bulkErrorMessage = "Could not extract articles from the provided links."
                                            }
                                        }
                                    }
                                },
                                enabled = detectedBulkUrls.isNotEmpty() && !isBatchImportingBulk,
                                colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1.2f)
                            ) {
                                Text(
                                    if (isBatchImportingBulk) "Importing..."
                                    else "Import (${detectedBulkUrls.size})",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        else -> {
                            Button(
                                onClick = {
                                    if (content.isNotBlank()) {
                                        val webMeta = fetchedWebMeta
                                        if (webMeta != null && !isEditing) {
                                            onSaveSingleParsed(
                                                webMeta.copy(
                                                    title = title.trim().ifEmpty { webMeta.title },
                                                    author = author.trim().ifEmpty { webMeta.author },
                                                    content = content.trim()
                                                )
                                            )
                                        } else {
                                            val parsed = ArticleParser.parseArticles(content, title, author)
                                            if (parsed.size > 1) {
                                                onSaveBatch(parsed)
                                            } else if (parsed.size == 1) {
                                                val single = parsed.first()
                                                onSaveSingle(single.title, single.content, single.author)
                                            } else {
                                                onSaveSingle(
                                                    title.trim().ifEmpty { "New Article" },
                                                    content.trim(),
                                                    author.trim().ifEmpty { "Anonymous Author" }
                                                )
                                            }
                                        }
                                    }
                                },
                                enabled = content.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1.2f)
                            ) {
                                Text(
                                    if (isEditing) "Save" else "Save & Read",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }

@Composable
private fun ReaderSettingsDialog(
    fontSize: Float,
    paddingDp: Int,
    lineSpacing: Float,
    fontFamily: String,
    highlightBold: String,
    isJustified: Boolean,
    isSelectionMode: Boolean = false,
    isSyncing: Boolean = false,
    onAddManual: () -> Unit = {},
    onImportWebUrl: () -> Unit = {},
    onOpenSync: () -> Unit = {},
    onToggleSelectionMode: () -> Unit = {},
    onOpenBookStudio: () -> Unit = {},
    onSave: (fontSize: Float, paddingDp: Int, lineSpacing: Float, fontFamily: String, highlightBold: String, isJustified: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var tempFontSize by remember { mutableFloatStateOf(fontSize) }
    var tempPaddingDp by remember { mutableIntStateOf(paddingDp) }
    var tempLineSpacing by remember { mutableFloatStateOf(lineSpacing) }
    var tempFontFamily by remember { mutableStateOf(fontFamily) }
    var tempHighlightBold by remember { mutableStateOf(highlightBold) }
    var tempJustified by remember { mutableStateOf(isJustified) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 24.dp)
                .widthIn(max = 420.dp),
            shape = RoundedCornerShape(24.dp),
            color = Color.White,
            shadowElevation = 16.dp,
            border = BorderStroke(1.dp, SlateBorder.copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                // Header with close button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(IndigoLight),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Tune, contentDescription = null, tint = IndigoPrimary, modifier = Modifier.size(17.dp))
                        }
                        Text(
                            text = "Articles & Reader",
                            fontFamily = PoppinsFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                            color = SlateText
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(SlateLight)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = SlateMuted, modifier = Modifier.size(15.dp))
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = 430.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Minimal Article Library Actions
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Library Actions",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = SlateText
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MinimalSettingsActionChip(
                                icon = Icons.Default.Add,
                                label = "New",
                                onClick = onAddManual,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("settings_add_article")
                            )
                            MinimalSettingsActionChip(
                                icon = Icons.Default.Language,
                                label = "Web URL",
                                onClick = onImportWebUrl,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("settings_import_url")
                            )
                            MinimalSettingsActionChip(
                                icon = Icons.Default.Sync,
                                label = if (isSyncing) "Syncing" else "Sync",
                                onClick = onOpenSync,
                                isActive = isSyncing,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("settings_sync_articles")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MinimalSettingsActionChip(
                                icon = if (isSelectionMode) Icons.Default.Close else Icons.Default.Checklist,
                                label = if (isSelectionMode) "Exit Select" else "Select",
                                onClick = onToggleSelectionMode,
                                isActive = isSelectionMode,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("settings_toggle_select")
                            )
                            MinimalSettingsActionChip(
                                icon = Icons.Default.AutoStories,
                                label = "Book PDF",
                                onClick = onOpenBookStudio,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("settings_book_studio")
                            )
                        }
                    }

                    HorizontalDivider(color = SlateBorder.copy(alpha = 0.55f))

                // Font Size Control
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Font Size",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = SlateText
                        )
                        Text(
                            text = "${tempFontSize.toInt()} sp",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = IndigoPrimary
                        )
                    }
                    Slider(
                        value = tempFontSize,
                        onValueChange = { tempFontSize = it },
                        valueRange = 13f..26f,
                        steps = 12,
                        colors = SliderDefaults.colors(
                            thumbColor = IndigoPrimary,
                            activeTrackColor = IndigoPrimary
                        )
                    )
                }

                // Screen Margin / Padding
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Screen Padding",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SlateText
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            Triple("Compact", 4, "4 dp"),
                            Triple("Normal", 10, "10 dp"),
                            Triple("Spacious", 18, "18 dp")
                        ).forEach { (label, padVal, _) ->
                            val isSelected = tempPaddingDp == padVal
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isSelected) IndigoLight else Color(0xFFF1F5F9))
                                    .border(
                                        width = if (isSelected) 1.5.dp else 1.dp,
                                        color = if (isSelected) IndigoPrimary else Color(0xFFCBD5E1),
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .clickable { tempPaddingDp = padVal }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) IndigoPrimary else SlateText
                                )
                            }
                        }
                    }
                }

                // Line Spacing
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Line Spacing",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SlateText
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            Pair("Tight", 1.35f),
                            Pair("Normal", 1.6f),
                            Pair("Relaxed", 1.9f)
                        ).forEach { (label, mult) ->
                            val isSelected = Math.abs(tempLineSpacing - mult) < 0.05f
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isSelected) IndigoLight else Color(0xFFF1F5F9))
                                    .border(
                                        width = if (isSelected) 1.5.dp else 1.dp,
                                        color = if (isSelected) IndigoPrimary else Color(0xFFCBD5E1),
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .clickable { tempLineSpacing = mult }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) IndigoPrimary else SlateText
                                )
                            }
                        }
                    }
                }

                // Text Alignment
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Alignment",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SlateText
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val isLeftSelected = !tempJustified
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isLeftSelected) IndigoLight else Color(0xFFF1F5F9))
                                .border(
                                    width = if (isLeftSelected) 1.5.dp else 1.dp,
                                    color = if (isLeftSelected) IndigoPrimary else Color(0xFFCBD5E1),
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .clickable { tempJustified = false }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Left Align",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 11.5.sp,
                                fontWeight = if (isLeftSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isLeftSelected) IndigoPrimary else SlateText
                            )
                        }

                        val isJustifySelected = tempJustified
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isJustifySelected) IndigoLight else Color(0xFFF1F5F9))
                                .border(
                                    width = if (isJustifySelected) 1.5.dp else 1.dp,
                                    color = if (isJustifySelected) IndigoPrimary else Color(0xFFCBD5E1),
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .clickable { tempJustified = true }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Justify",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 11.5.sp,
                                fontWeight = if (isJustifySelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isJustifySelected) IndigoPrimary else SlateText
                            )
                        }
                    }
                }

                // Word Highlight Boldness Emphasis
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Highlight Boldness",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SlateText
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            Pair("Bold", "bold"),
                            Pair("Extra Bold", "extra_bold")
                        ).forEach { (label, mode) ->
                            val isSelected = tempHighlightBold == mode
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isSelected) IndigoLight else Color(0xFFF1F5F9))
                                    .border(
                                        width = if (isSelected) 1.5.dp else 1.dp,
                                        color = if (isSelected) IndigoPrimary else Color(0xFFCBD5E1),
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .clickable { tempHighlightBold = mode }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) IndigoPrimary else SlateText
                                )
                            }
                        }
                    }
                }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Footer Actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SlateBorder.copy(alpha = 0.8f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = SlateMuted),
                        modifier = Modifier.weight(0.8f)
                    ) {
                        Text("Close", fontFamily = PoppinsFontFamily, fontSize = 13.sp)
                    }
                    Button(
                        onClick = {
                            onSave(tempFontSize, tempPaddingDp, tempLineSpacing, tempFontFamily, tempHighlightBold, tempJustified)
                            onDismiss()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1.2f)
                    ) {
                        Text("Apply", fontFamily = PoppinsFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun MinimalSettingsActionChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    isActive: Boolean = false,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (isActive) IndigoLight else Color(0xFFF8FAFC),
        border = BorderStroke(
            width = if (isActive) 1.5.dp else 1.dp,
            color = if (isActive) IndigoPrimary else SlateBorder
        ),
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (isActive) IndigoPrimary else SlateText,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                fontFamily = PoppinsFontFamily,
                fontSize = 11.5.sp,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                color = if (isActive) IndigoPrimary else SlateText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CourseFilterDialog(
    courses: List<CourseEntity>,
    selectedCourseIds: Set<String>,
    words: List<VocabularyWordEntity>,
    onSelectCourses: (Set<String>) -> Unit,
    onAddSampleData: () -> Unit = {},
    onDismiss: () -> Unit
) {
    var tempSelected by remember { mutableStateOf(selectedCourseIds) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp, vertical = 24.dp)
                .widthIn(max = 420.dp),
            shape = RoundedCornerShape(24.dp),
            color = Color.White,
            shadowElevation = 16.dp,
            border = BorderStroke(1.dp, SlateBorder.copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(IndigoLight),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.School,
                                contentDescription = null,
                                tint = IndigoPrimary,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        Text(
                            text = "Match Courses",
                            fontFamily = PoppinsFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                            color = SlateText
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        TextButton(
                            onClick = {
                                if (tempSelected.size == courses.size) {
                                    tempSelected = emptySet()
                                } else {
                                    tempSelected = courses.map { it.id.toString() }.toSet()
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = if (tempSelected.size == courses.size) "Deselect All" else "Select All",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = IndigoPrimary
                            )
                        }

                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(SlateLight)
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Close",
                                tint = SlateMuted,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Words from selected courses will be matched and highlighted in articles.",
                    fontFamily = PoppinsFontFamily,
                    fontSize = 12.sp,
                    color = SlateMuted,
                    modifier = Modifier.padding(bottom = 12.dp)
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                ) {

                if (courses.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "No courses available",
                            fontSize = 13.sp,
                            color = SlateMuted
                        )
                        Button(
                            onClick = {
                                onAddSampleData()
                                onDismiss()
                            },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary)
                        ) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Load Sample Courses", fontSize = 12.sp)
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val allSelected = tempSelected.size == courses.size
                        MinimalAllToggleTile(
                            label = if (allSelected) "All Courses Selected" else "Select All Courses",
                            selected = allSelected,
                            onClick = {
                                tempSelected = if (allSelected) emptySet() else courses.map { it.id.toString() }.toSet()
                            }
                        )

                        MinimalOptionGrid(
                            items = courses,
                            columns = 2,
                            itemLabel = { it.title },
                            itemSubtitle = { course ->
                                val courseWordCount = words.count { it.courseId == course.id }
                                "$courseWordCount words"
                            },
                            isItemSelected = { tempSelected.contains(it.id.toString()) },
                            onItemClick = { course ->
                                val courseIdStr = course.id.toString()
                                tempSelected = if (tempSelected.contains(courseIdStr)) {
                                    tempSelected - courseIdStr
                                } else {
                                    tempSelected + courseIdStr
                                }
                            },
                            showCheckWhenSelected = true,
                            minTileHeight = 48.dp
                        )
                    }
                }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Footer Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SlateBorder.copy(alpha = 0.8f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = SlateMuted),
                        modifier = Modifier.weight(0.8f)
                    ) {
                        Text("Cancel", fontFamily = PoppinsFontFamily, fontSize = 13.sp)
                    }
                    Button(
                        onClick = {
                            onSelectCourses(tempSelected)
                            onDismiss()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1.2f)
                    ) {
                        Text("Apply", fontFamily = PoppinsFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun WordMatchFilterSection(
    matchMode: String,
    minWordLength: String,
    isNightMode: Boolean,
    onMatchModeChange: (String) -> Unit,
    onMinWordLengthChange: (String) -> Unit,
    showCard: Boolean = true,
    showHeader: Boolean = true
) {
    val cardBg = if (isNightMode) Color(0xFF1E293B) else Color(0xFFF8FAFC)
    val cardBorder = if (isNightMode) Color(0xFF334155) else Color(0xFFE2E8F0)
    val titleColor = if (isNightMode) Color(0xFFF1F5F9) else Color(0xFF0F172A)
    val subColor = if (isNightMode) Color(0xFF94A3B8) else Color(0xFF64748B)

    val content = @Composable {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Optional Header (used when embedded in sheets without an external title)
            if (showHeader) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(if (isNightMode) Color(0xFF312E81) else IndigoLight),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.FilterAlt,
                            contentDescription = null,
                            tint = if (isNightMode) Color(0xFFA5B4FC) else IndigoPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Word Match Filter",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = titleColor
                        )
                        Text(
                            text = "Matches Place 1, 2, or 3",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 11.sp,
                            color = if (isNightMode) Color(0xFFA5B4FC) else IndigoPrimary
                        )
                    }
                }
            }

            // 1. Match Mode: Full Word vs Partial (Iconized & Minimal)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        Icons.Default.Tune,
                        contentDescription = null,
                        tint = subColor,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = "Match Mode",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = subColor
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Full Word
                    val isFull = matchMode == "full"
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isFull) IndigoPrimary else (if (isNightMode) Color(0xFF334155) else Color(0xFFF1F5F9)),
                        border = if (isFull) null else BorderStroke(1.dp, if (isNightMode) Color(0xFF475569) else Color(0xFFE2E8F0)),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onMatchModeChange("full") }
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 10.dp, horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                Icons.Default.TextFields,
                                contentDescription = null,
                                tint = if (isFull) Color.White else subColor,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "Full Word",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 12.5.sp,
                                    fontWeight = if (isFull) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isFull) Color.White else (if (isNightMode) Color(0xFFCBD5E1) else Color(0xFF334155))
                                )
                                Text(
                                    text = "Exact",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 10.sp,
                                    color = if (isFull) Color.White.copy(alpha = 0.8f) else subColor
                                )
                            }
                        }
                    }

                    // Partial Word
                    val isPartial = matchMode == "partial"
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isPartial) IndigoPrimary else (if (isNightMode) Color(0xFF334155) else Color(0xFFF1F5F9)),
                        border = if (isPartial) null else BorderStroke(1.dp, if (isNightMode) Color(0xFF475569) else Color(0xFFE2E8F0)),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onMatchModeChange("partial") }
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 10.dp, horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                Icons.Default.LinearScale,
                                contentDescription = null,
                                tint = if (isPartial) Color.White else subColor,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "Partial",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 12.5.sp,
                                    fontWeight = if (isPartial) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isPartial) Color.White else (if (isNightMode) Color(0xFFCBD5E1) else Color(0xFF334155))
                                )
                                Text(
                                    text = "Substring",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 10.sp,
                                    color = if (isPartial) Color.White.copy(alpha = 0.8f) else subColor
                                )
                            }
                        }
                    }
                }
            }

            // 2. Minimum Word Length: 3, 4, 5, 5+
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        Icons.Default.FormatSize,
                        contentDescription = null,
                        tint = subColor,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = "Min Word Length",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = subColor
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val lengthOptions = listOf(
                        "3" to "3+",
                        "4" to "4+",
                        "5" to "5+",
                        "5+" to "6+"
                    )
                    lengthOptions.forEach { (key, displayLabel) ->
                        val isSelected = minWordLength == key
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) IndigoPrimary else (if (isNightMode) Color(0xFF334155) else Color(0xFFF1F5F9)),
                            border = if (isSelected) null else BorderStroke(1.dp, if (isNightMode) Color(0xFF475569) else Color(0xFFE2E8F0)),
                            modifier = Modifier
                                .weight(1f)
                                .clickable { onMinWordLengthChange(key) }
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 8.dp, horizontal = 2.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = displayLabel,
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSelected) Color.White else (if (isNightMode) Color(0xFFCBD5E1) else Color(0xFF334155))
                                )
                                Text(
                                    text = "chars",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 9.sp,
                                    color = if (isSelected) Color.White.copy(alpha = 0.8f) else subColor
                                )
                            }
                        }
                    }
                }
            }

            // 3. Covered Places Scope (Iconized & Minimal)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isNightMode) Color(0xFF0F172A) else Color(0xFFF1F5F9))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        Icons.Default.Layers,
                        contentDescription = null,
                        tint = subColor,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = "Scope:",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = subColor
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    // Place 1
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (isNightMode) Color(0xFF1E3A8A) else Color(0xFFDBEAFE))
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "P1 Word",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isNightMode) Color(0xFF93C5FD) else Color(0xFF1D4ED8)
                        )
                    }
                    // Place 2
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (isNightMode) Color(0xFF064E3B) else Color(0xFFD1FAE5))
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "P2 Meaning",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isNightMode) Color(0xFF6EE7B7) else Color(0xFF047857)
                        )
                    }
                    // Place 3
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (isNightMode) Color(0xFF78350F) else Color(0xFFFEF3C7))
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "P3 Other",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isNightMode) Color(0xFFFDE68A) else Color(0xFFD97706)
                        )
                    }
                }
            }
        }
    }

    if (showCard) {
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = cardBg),
            border = BorderStroke(1.dp, cardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(modifier = Modifier.padding(14.dp)) {
                content()
            }
        }
    } else {
        content()
    }
}

@Composable
private fun WordMatchFilterDialog(
    matchMode: String,
    minWordLength: String,
    isNightMode: Boolean,
    onMatchModeChange: (String) -> Unit,
    onMinWordLengthChange: (String) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 20.dp)
                .widthIn(max = 380.dp),
            shape = RoundedCornerShape(22.dp),
            color = if (isNightMode) Color(0xFF1E293B) else Color.White,
            shadowElevation = 12.dp,
            border = BorderStroke(1.dp, if (isNightMode) Color(0xFF334155) else Color(0xFFE2E8F0))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Header with icon and Close
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(if (isNightMode) Color(0xFF312E81) else IndigoLight),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.FilterAlt,
                                contentDescription = null,
                                tint = if (isNightMode) Color(0xFFA5B4FC) else IndigoPrimary,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        Text(
                            text = "Word Match Filter",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isNightMode) Color.White else Color(0xFF0F172A)
                        )
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(if (isNightMode) Color(0xFF334155) else SlateLight)
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Close",
                            tint = if (isNightMode) Color(0xFF94A3B8) else SlateMuted,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }

                // Filter options (single container, no nested card, no duplicate header)
                WordMatchFilterSection(
                    matchMode = matchMode,
                    minWordLength = minWordLength,
                    isNightMode = isNightMode,
                    onMatchModeChange = onMatchModeChange,
                    onMinWordLengthChange = onMinWordLengthChange,
                    showCard = false,
                    showHeader = false
                )

                // Apply action button (English, minimal, iconized)
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Apply",
                        fontFamily = PoppinsFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.5.sp
                    )
                }
            }
        }
    }
}

