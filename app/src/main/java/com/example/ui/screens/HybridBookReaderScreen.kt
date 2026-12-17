package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.NightlightRound
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.model.*
import com.example.data.search.BookSearchEngine
import com.example.ui.components.MinimalBottomSheet
import com.example.ui.components.MinimalChip
import com.example.ui.components.MinimalPrimaryButton
import com.example.ui.components.MinimalSecondaryButton
import com.example.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HybridBookReaderScreen(
    book: BookEntity,
    pages: List<BookPageEntity>,
    tocEntries: List<BookTocEntity>,
    bookmarks: List<BookBookmarkEntity>,
    highlights: List<BookHighlightEntity>,
    notes: List<BookNoteEntity>,
    initialTarget: BookReaderTarget,
    ebookPreferences: EbookReaderPreferences,
    onUpdateEbookPreferences: (EbookReaderPreferences) -> Unit,
    onUpdateReadingProgress: (bookId: String, page: Int) -> Unit,
    onToggleBookmark: (bookId: String, page: Int, title: String, snippet: String) -> Unit,
    onDeleteBookmark: (String) -> Unit,
    onAddHighlight: (bookId: String, page: Int, selectedText: String, colorHex: String) -> Unit,
    onDeleteHighlight: (String) -> Unit,
    onSaveNote: (bookId: String, page: Int, noteText: String, selectedText: String, existingId: String?) -> Unit,
    onDeleteNote: (String) -> Unit,
    onSearchInBook: suspend (bookId: String, query: String) -> List<BookPassageMatch>,
    onReindexBook: (bookId: String) -> Unit = {},
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val totalPages = maxOf(book.totalPages, pages.size, 1)
    val cleanBookTitle = remember(book.title) {
        BookHtmlDocumentBuilder.cleanDisplayBookTitle(book.title)
    }

    var currentPage by remember(initialTarget.bookId) {
        mutableIntStateOf(initialTarget.pageNumber.coerceIn(1, totalPages))
    }
    var jumpTargetPage by remember(initialTarget.bookId) {
        mutableIntStateOf(initialTarget.pageNumber.coerceIn(1, totalPages))
    }
    var jumpRevision by remember(initialTarget.bookId) { mutableIntStateOf(0) }
    var activeHighlightQuery by remember(initialTarget.bookId) {
        mutableStateOf(initialTarget.highlightQuery?.takeIf { it.isNotBlank() })
    }
    var activeHighlightParagraph by remember(initialTarget.bookId) {
        mutableStateOf(initialTarget.highlightParagraph?.takeIf { it.isNotBlank() })
    }
    var activeHighlightPage by remember(initialTarget.bookId) {
        mutableStateOf(
            if (!initialTarget.highlightQuery.isNullOrBlank() || !initialTarget.highlightParagraph.isNullOrBlank()) {
                initialTarget.pageNumber.coerceIn(1, totalPages)
            } else null
        )
    }

    fun navigateToPage(target: Int) {
        val clamped = target.coerceIn(1, totalPages)
        currentPage = clamped
        jumpTargetPage = clamped
        jumpRevision++
    }

    LaunchedEffect(
        initialTarget.pageNumber,
        initialTarget.highlightQuery,
        initialTarget.highlightParagraph
    ) {
        val clamped = initialTarget.pageNumber.coerceIn(1, totalPages)
        currentPage = clamped
        jumpTargetPage = clamped
        jumpRevision++
        if (!initialTarget.highlightQuery.isNullOrBlank() || !initialTarget.highlightParagraph.isNullOrBlank()) {
            activeHighlightQuery = initialTarget.highlightQuery?.takeIf { it.isNotBlank() }
            activeHighlightParagraph = initialTarget.highlightParagraph?.takeIf { it.isNotBlank() }
            activeHighlightPage = clamped
        }
    }

    val latestCurrentPage by rememberUpdatedState(currentPage)
    LaunchedEffect(book.id, currentPage) {
        delay(450L)
        onUpdateReadingProgress(book.id, currentPage)
    }
    DisposableEffect(book.id) {
        onDispose {
            onUpdateReadingProgress(book.id, latestCurrentPage)
        }
    }

    BackHandler {
        onBack()
    }

    var showContentsSheet by remember { mutableStateOf(false) }
    var showSearchSheet by remember { mutableStateOf(false) }
    var showReaderSettingsSheet by remember { mutableStateOf(false) }
    var showJumpPageSheet by remember { mutableStateOf(false) }
    var showPageNotesSheet by remember { mutableStateOf(false) }
    var annotatePrefillText by remember { mutableStateOf<String?>(null) }
    var editingNote by remember { mutableStateOf<BookNoteEntity?>(null) }

    // Remember last light paper theme so the 1-tap Moon/Sun toggle restores Sepia/Mist/Paper seamlessly
    var lastLightThemeKey by remember {
        mutableStateOf(if (ebookPreferences.themeKey == "dark") "paper" else ebookPreferences.themeKey)
    }
    LaunchedEffect(ebookPreferences.themeKey) {
        if (ebookPreferences.themeKey != "dark") {
            lastLightThemeKey = ebookPreferences.themeKey
        }
    }

    // Automatically upgrade previously imported books that predate rich HTML storage
    var autoReindexTriggered by remember(book.id) { mutableStateOf(false) }
    LaunchedEffect(book.id, pages.size, book.indexStatus) {
        if (!autoReindexTriggered &&
            pages.isNotEmpty() &&
            pages.all { it.htmlContent.isBlank() } &&
            book.indexStatus != "indexing" &&
            book.localFilePath.isNotBlank() &&
            File(book.localFilePath).exists()
        ) {
            autoReindexTriggered = true
            onReindexBook(book.id)
        }
    }

    val currentPageEntity = remember(pages, currentPage) {
        pages.find { it.pageNumber == currentPage }
    }
    val pageText = currentPageEntity?.textContent.orEmpty()
    val pageHtml = currentPageEntity?.htmlContent.orEmpty()
    val chapterTitle = currentPageEntity?.chapterTitle.orEmpty()
    val isCurrentBookmarked = remember(bookmarks, currentPage) {
        bookmarks.any { it.pageNumber == currentPage }
    }
    val currentPageHighlights = remember(highlights, currentPage) {
        highlights.filter { it.pageNumber == currentPage }
    }
    val currentPageNotes = remember(notes, currentPage) {
        notes.filter { it.pageNumber == currentPage }
    }

    // Word count & estimated reading time for the Editorial Running Header (prefer precomputed DB wordCount)
    val pageWordCount = remember(currentPageEntity?.pageNumber, currentPageEntity?.wordCount, pageText) {
        val stored = currentPageEntity?.wordCount ?: 0
        if (stored > 0) stored else pageText.trim().split(Regex("\\s+")).count { it.isNotBlank() }
    }
    val estReadingMinutes = remember(pageWordCount) {
        maxOf(1, (pageWordCount / 180f).roundToInt())
    }

    // Audio Reading (Text-To-Speech) — initialized lazily on first tap so book opens & scrolls instantaneously
    var ttsEngine by remember { mutableStateOf<TextToSpeech?>(null) }
    var isTtsInitializing by remember { mutableStateOf(false) }
    var pendingSpeakText by remember { mutableStateOf<String?>(null) }
    var isSpeaking by remember { mutableStateOf(false) }

    fun speakPageText(engine: TextToSpeech, rawText: String) {
        val spokenText = rawText.trim()
        if (spokenText.isBlank()) return
        val targetLocale = if (isBengaliText(spokenText)) Locale("bn", "BD") else Locale.US
        val langResult = engine.setLanguage(targetLocale)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            engine.setLanguage(Locale.getDefault())
        }
        val chunks = chunkTextForTts(spokenText, maxChars = 3200)
        chunks.forEachIndexed { idx, chunk ->
            val queueMode = if (idx == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val uttId = if (idx == chunks.lastIndex) "book_tts_last" else "book_tts_$idx"
            engine.speak(chunk, queueMode, null, uttId)
        }
        isSpeaking = true
    }

    DisposableEffect(context) {
        onDispose {
            runCatching {
                ttsEngine?.stop()
                ttsEngine?.shutdown()
            }
            ttsEngine = null
            pendingSpeakText = null
            isTtsInitializing = false
            isSpeaking = false
        }
    }

    LaunchedEffect(currentPage, book.id) {
        if (isSpeaking) {
            ttsEngine?.stop()
            isSpeaking = false
        }
        pendingSpeakText = null
    }

    fun toggleAudioReading() {
        if (isSpeaking) {
            ttsEngine?.stop()
            isSpeaking = false
            pendingSpeakText = null
            return
        }
        val spokenText = pageText.trim()
        if (spokenText.isBlank()) return
        val readyEngine = ttsEngine
        if (readyEngine != null) {
            speakPageText(readyEngine, spokenText)
            return
        }
        pendingSpeakText = spokenText
        if (!isTtsInitializing) {
            isTtsInitializing = true
            var created: TextToSpeech? = null
            created = TextToSpeech(context) { status ->
                isTtsInitializing = false
                val ready = created
                if (status == TextToSpeech.SUCCESS && ready != null) {
                    ready.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}
                        override fun onDone(utteranceId: String?) {
                            if (utteranceId == "book_tts_last") {
                                isSpeaking = false
                            }
                        }
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            isSpeaking = false
                        }
                        override fun onError(utteranceId: String?, errorCode: Int) {
                            isSpeaking = false
                        }
                    })
                    ttsEngine = ready
                    val queued = pendingSpeakText
                    pendingSpeakText = null
                    if (!queued.isNullOrBlank()) {
                        speakPageText(ready, queued)
                    }
                } else {
                    pendingSpeakText = null
                }
            }
        }
    }

    fun toggleNightMode() {
        val nextKey = if (ebookPreferences.themeKey == "dark") lastLightThemeKey else "dark"
        onUpdateEbookPreferences(ebookPreferences.copy(themeKey = nextKey))
    }

    fun toggleCurrentPageBookmark() {
        val snippet = pageText.lineSequence().firstOrNull { it.isNotBlank() }?.take(120) ?: ""
        val title = chapterTitle.takeIf { it.isNotBlank() } ?: "Page $currentPage"
        onToggleBookmark(book.id, currentPage, title, snippet)
    }

    val readerTheme = remember(ebookPreferences.themeKey) {
        ReaderThemes.resolve(ebookPreferences.themeKey)
    }
    val isNightMode = readerTheme.isDark

    // Exact ArticleReaderScreen editorial palette mapping across all 4 book themes
    val deskBg = when (readerTheme.key) {
        "dark" -> Color(0xFF0F172A)
        "sepia" -> Color(0xFFEAE0CC)
        "mist" -> Color(0xFFE2E8F0)
        else -> Color(0xFFF1F5F9)
    }
    val paperBg = when (readerTheme.key) {
        "dark" -> Color(0xFF1E293B)
        "sepia" -> Color(0xFFFBF4E4)
        "mist" -> Color(0xFFF8FAFC)
        else -> Color.White
    }
    val toolbarBg = paperBg
    val subtleMuted = when (readerTheme.key) {
        "dark" -> Color(0xFF94A3B8)
        "sepia" -> Color(0xFF7A6248)
        else -> Color(0xFF64748B)
    }
    val hairlineColor = when (readerTheme.key) {
        "dark" -> Color(0xFF334155)
        "sepia" -> Color(0xFFE5D4B3)
        else -> Color(0xFFE2E8F0)
    }
    val paperBorderColor = when (readerTheme.key) {
        "dark" -> Color(0xFF334155)
        "sepia" -> Color(0xFFDCC8A0)
        else -> Color(0xFFCBD5E1)
    }
    val pillBg = when (readerTheme.key) {
        "dark" -> Color(0xFF334155)
        "sepia" -> Color(0xFFF2E6CE)
        else -> Color(0xFFF1F5F9)
    }
    val pillTextColor = when (readerTheme.key) {
        "dark" -> Color(0xFFE2E8F0)
        "sepia" -> Color(0xFF433422)
        else -> SlateText
    }
    val accentBlue = if (isNightMode) Color(0xFF818CF8) else readerTheme.accent

    val isTargetPageForHighlight = activeHighlightPage == null || activeHighlightPage == currentPage
    val activeSearchQueryForPage = if (isTargetPageForHighlight) activeHighlightQuery else null
    val activeParagraphForPage = if (isTargetPageForHighlight) activeHighlightParagraph else null
    val showHighlightBanner = !activeSearchQueryForPage.isNullOrBlank() || !activeParagraphForPage.isNullOrBlank()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(deskBg)
    ) {
        // 1. Minimal Single-Row Top Reader Toolbar (1:1 match with ArticleReaderScreen)
        Surface(
            color = toolbarBg,
            shadowElevation = 0.dp,
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.statusBarsPadding()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("reader_back_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = subtleMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    // Compact Page Pill (← 1 / 64 →), tapping opens Contents & Chapters
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = pillBg,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { showContentsSheet = true }
                            .testTag("reader_page_pill")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            if (totalPages > 1 && currentPage > 1) {
                                IconButton(
                                    onClick = { navigateToPage(currentPage - 1) },
                                    modifier = Modifier
                                        .size(28.dp)
                                        .testTag("reader_prev_page_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "Previous page",
                                        tint = pillTextColor,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            } else {
                                Spacer(modifier = Modifier.width(8.dp))
                            }

                            Text(
                                text = "$currentPage / $totalPages",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = pillTextColor,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )

                            if (totalPages > 1 && currentPage < totalPages) {
                                IconButton(
                                    onClick = { navigateToPage(currentPage + 1) },
                                    modifier = Modifier
                                        .size(28.dp)
                                        .testTag("reader_next_page_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                        contentDescription = "Next page",
                                        tint = pillTextColor,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            } else {
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                        }
                    }

                    // 4 Calm Quick-Action Icons (Headphones TTS, Night Mode, Search, Reader Settings)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(0.dp)
                    ) {
                        IconButton(
                            onClick = { toggleAudioReading() },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("reader_tts_btn")
                        ) {
                            Icon(
                                imageVector = if (isSpeaking) Icons.Default.VolumeUp else Icons.Default.Headphones,
                                contentDescription = if (isSpeaking) "Stop Audio Reading" else "Listen to Page",
                                tint = if (isSpeaking) IndigoPrimary else subtleMuted,
                                modifier = Modifier.size(19.dp)
                            )
                        }

                        IconButton(
                            onClick = { toggleNightMode() },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("reader_theme_toggle_btn")
                        ) {
                            Icon(
                                imageVector = if (isNightMode) Icons.Default.WbSunny else Icons.Default.NightlightRound,
                                contentDescription = "Toggle Day/Night Mode",
                                tint = if (isNightMode) Color(0xFFFDE047) else subtleMuted,
                                modifier = Modifier.size(19.dp)
                            )
                        }

                        IconButton(
                            onClick = { showSearchSheet = true },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("reader_search_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "Search Inside Book",
                                tint = if (showHighlightBanner) accentBlue else subtleMuted,
                                modifier = Modifier.size(19.dp)
                            )
                        }

                        IconButton(
                            onClick = { showReaderSettingsSheet = true },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("reader_settings_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Tune,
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

        // 2. Crisp PDF-Style Elevated Editorial Paper Sheet Card (1:1 match with ArticleReaderScreen)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 10.dp, vertical = 10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(4.dp),
                color = paperBg,
                shadowElevation = 4.dp,
                border = BorderStroke(0.8.dp, paperBorderColor),
                modifier = Modifier.fillMaxSize()
            ) {
                val contentHPad = ebookPreferences.horizontalMarginDp.toInt().coerceIn(12, 28).dp
                Column(modifier = Modifier.fillMaxSize()) {
                    // A. Subtle Editorial Running Header
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = contentHPad, end = contentHPad, top = 10.dp, bottom = 2.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = cleanBookTitle,
                                fontFamily = selectFontForText(cleanBookTitle),
                                fontSize = 10.5.sp,
                                fontStyle = FontStyle.Italic,
                                color = subtleMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp)
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "${estReadingMinutes}m • $pageWordCount w",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 10.5.sp,
                                    fontStyle = FontStyle.Italic,
                                    color = subtleMuted
                                )
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .clickable { toggleCurrentPageBookmark() }
                                        .testTag("reader_bookmark_btn"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (isCurrentBookmarked) Icons.Filled.Bookmark else Icons.Default.BookmarkBorder,
                                        contentDescription = "Toggle Bookmark",
                                        tint = if (isCurrentBookmarked) Color(0xFFD97706) else subtleMuted.copy(alpha = 0.7f),
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        HorizontalDivider(thickness = 0.6.dp, color = hairlineColor)
                    }

                    // Optional slim indexing status strip
                    if (book.indexStatus == "indexing") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(accentBlue.copy(alpha = 0.08f))
                                .padding(horizontal = contentHPad, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(13.dp),
                                strokeWidth = 1.8.dp,
                                color = accentBlue
                            )
                            Text(
                                text = "Loading full Word formatting...",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 11.sp,
                                color = subtleMuted
                            )
                        }
                    }

                    // Optional slim matched-text highlight banner
                    if (showHighlightBanner) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(accentBlue.copy(alpha = 0.09f))
                                .padding(start = contentHPad, end = 6.dp, top = 2.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.FindInPage,
                                    contentDescription = null,
                                    tint = accentBlue,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Matched text highlighted",
                                    fontFamily = PoppinsFontFamily,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = accentBlue,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = {
                                    activeHighlightQuery = null
                                    activeHighlightParagraph = null
                                    activeHighlightPage = null
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "Clear highlight",
                                    tint = accentBlue,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    // B. Continuously Scrollable Rich Word Content inside the Paper Card
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        RichWordPageContent(
                            bookId = book.id,
                            bookTitle = cleanBookTitle,
                            pages = pages,
                            jumpTargetPage = jumpTargetPage,
                            jumpRevision = jumpRevision,
                            fallbackPageNumber = currentPage,
                            fallbackChapterTitle = chapterTitle,
                            fallbackPageHtml = pageHtml,
                            fallbackPageText = pageText,
                            ebookPrefs = ebookPreferences,
                            readerTheme = readerTheme,
                            paperBackgroundColor = paperBg,
                            allHighlights = highlights,
                            searchHighlightPage = activeHighlightPage,
                            searchHighlightQuery = activeHighlightQuery,
                            highlightParagraph = activeHighlightParagraph,
                            onVisiblePageChanged = { visiblePage ->
                                if (visiblePage != currentPage && visiblePage in 1..totalPages) {
                                    currentPage = visiblePage
                                }
                            }
                        )
                    }

                    // C. Subtle Centered Paper Page Footer (exact match to ArticleReaderScreen)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showJumpPageSheet = true }
                            .padding(horizontal = contentHPad, vertical = 8.dp)
                            .testTag("reader_page_footer")
                    ) {
                        Text(
                            text = "Page $currentPage of $totalPages",
                            fontFamily = FontFamily.Serif,
                            fontSize = 11.5.sp,
                            color = subtleMuted,
                            letterSpacing = 0.4.sp,
                            modifier = Modifier.align(Alignment.Center)
                        )

                        if (currentPageNotes.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = pillBg,
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { showPageNotesSheet = true }
                                    .testTag("reader_page_notes_pill")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.EditNote,
                                        contentDescription = "View Page Notes",
                                        tint = accentBlue,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = "${currentPageNotes.size}",
                                        fontFamily = PoppinsFontFamily,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = pillTextColor
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showReaderSettingsSheet) {
        EbookControlsBottomSheet(
            bookTitle = cleanBookTitle,
            chapterTitle = chapterTitle,
            currentPage = currentPage,
            totalPages = totalPages,
            isSpeaking = isSpeaking,
            isBookmarked = isCurrentBookmarked,
            prefs = ebookPreferences,
            readerTheme = readerTheme,
            canReindex = book.localFilePath.isNotBlank() && File(book.localFilePath).exists(),
            onToggleAudio = { toggleAudioReading() },
            onToggleNightMode = { toggleNightMode() },
            onToggleBookmark = { toggleCurrentPageBookmark() },
            onOpenContents = {
                showReaderSettingsSheet = false
                showContentsSheet = true
            },
            onOpenAnnotate = {
                showReaderSettingsSheet = false
                annotatePrefillText = activeHighlightQuery ?: pageText.trim().take(180)
            },
            onOpenJumpPage = {
                showReaderSettingsSheet = false
                showJumpPageSheet = true
            },
            onPageScrub = { target ->
                navigateToPage(target)
            },
            onReindex = {
                showReaderSettingsSheet = false
                onReindexBook(book.id)
            },
            onChangePrefs = onUpdateEbookPreferences,
            onDismiss = { showReaderSettingsSheet = false }
        )
    }

    if (showContentsSheet) {
        BookContentsSheet(
            tocEntries = tocEntries,
            bookmarks = bookmarks,
            highlights = highlights,
            notes = notes,
            readerTheme = readerTheme,
            onJumpToPage = { page, highlightSnippet ->
                navigateToPage(page)
                if (!highlightSnippet.isNullOrBlank()) {
                    activeHighlightQuery = highlightSnippet
                    activeHighlightParagraph = highlightSnippet
                    activeHighlightPage = page.coerceIn(1, totalPages)
                }
                showContentsSheet = false
            },
            onDeleteBookmark = onDeleteBookmark,
            onDeleteHighlight = onDeleteHighlight,
            onDeleteNote = onDeleteNote,
            onDismiss = { showContentsSheet = false }
        )
    }

    if (showSearchSheet) {
        InBookSearchSheet(
            bookTitle = cleanBookTitle,
            readerTheme = readerTheme,
            onSearch = { query -> onSearchInBook(book.id, query) },
            onSelectResult = { match ->
                val targetPage = match.pageNumber.coerceIn(1, totalPages)
                activeHighlightQuery = match.bestLine.ifBlank {
                    match.matchedTerms.firstOrNull() ?: match.passageSnippet.take(80)
                }
                activeHighlightParagraph = match.passageSnippet
                activeHighlightPage = targetPage
                navigateToPage(targetPage)
                showSearchSheet = false
            },
            onDismiss = { showSearchSheet = false }
        )
    }

    if (showJumpPageSheet) {
        JumpToPageSheet(
            currentPage = currentPage,
            totalPages = totalPages,
            readerTheme = readerTheme,
            onJump = { page ->
                navigateToPage(page)
                showJumpPageSheet = false
            },
            onDismiss = { showJumpPageSheet = false }
        )
    }

    if (annotatePrefillText != null || editingNote != null) {
        AnnotateNoteSheet(
            currentPage = currentPage,
            editingNote = editingNote,
            prefillText = annotatePrefillText.orEmpty(),
            readerTheme = readerTheme,
            onSave = { snippet, noteText, saveHighlight, colorHex ->
                if (editingNote != null) {
                    if (noteText.isNotBlank()) {
                        onSaveNote(book.id, currentPage, noteText, snippet, editingNote?.id)
                    }
                } else {
                    if (saveHighlight && snippet.isNotBlank()) {
                        onAddHighlight(book.id, currentPage, snippet, colorHex)
                    }
                    if (noteText.isNotBlank()) {
                        onSaveNote(book.id, currentPage, noteText, snippet, null)
                    }
                }
                annotatePrefillText = null
                editingNote = null
            },
            onDismiss = {
                annotatePrefillText = null
                editingNote = null
            }
        )
    }

    if (showPageNotesSheet) {
        PageNotesBottomSheet(
            pageNumber = currentPage,
            pageNotes = currentPageNotes,
            readerTheme = readerTheme,
            onAddNote = {
                showPageNotesSheet = false
                annotatePrefillText = pageText.trim().take(180)
            },
            onEditNote = { note ->
                showPageNotesSheet = false
                editingNote = note
            },
            onDeleteNote = onDeleteNote,
            onDismiss = { showPageNotesSheet = false }
        )
    }
}

private fun chunkTextForTts(text: String, maxChars: Int = 3200): List<String> {
    if (text.length <= maxChars) return listOf(text)
    val result = mutableListOf<String>()
    var remaining = text
    while (remaining.length > maxChars) {
        val cut = remaining.lastIndexOfAny(charArrayOf('।', '.', '!', '?', '\n'), startIndex = maxChars)
            .takeIf { it > maxChars / 3 }
            ?: remaining.lastIndexOf(' ', startIndex = maxChars).takeIf { it > 0 }
            ?: maxChars
        result.add(remaining.substring(0, cut + 1).trim())
        remaining = remaining.substring(cut + 1).trim()
    }
    if (remaining.isNotBlank()) result.add(remaining)
    return result
}

@SuppressLint("ClickableViewAccessibility")
@Composable
private fun RichWordPageContent(
    bookId: String,
    bookTitle: String,
    pages: List<BookPageEntity>,
    jumpTargetPage: Int,
    jumpRevision: Int,
    fallbackPageNumber: Int,
    fallbackChapterTitle: String,
    fallbackPageHtml: String,
    fallbackPageText: String,
    ebookPrefs: EbookReaderPreferences,
    readerTheme: ReaderThemePalette,
    paperBackgroundColor: Color,
    allHighlights: List<BookHighlightEntity>,
    searchHighlightPage: Int?,
    searchHighlightQuery: String?,
    highlightParagraph: String?,
    onVisiblePageChanged: (Int) -> Unit
) {
    val sortedPages = remember(pages) { pages.sortedBy { it.pageNumber } }
    // Keep a stable 120-page window anchor so scrolling or jumping inside the loaded window NEVER rebuilds HTML or reloads the WebView.
    var windowAnchorPage by remember(bookId) { mutableIntStateOf(jumpTargetPage) }
    val visibleWindowPages = remember(sortedPages, windowAnchorPage) {
        when {
            sortedPages.isEmpty() -> emptyList()
            sortedPages.size <= 160 -> sortedPages
            else -> {
                val targetIdx = sortedPages.indexOfFirst { it.pageNumber == windowAnchorPage }.coerceAtLeast(0)
                val startIdx = (targetIdx - 40).coerceAtLeast(0)
                val endIdx = (startIdx + 120).coerceAtMost(sortedPages.size)
                sortedPages.subList(startIdx, endIdx)
            }
        }
    }
    val windowStartPage = visibleWindowPages.firstOrNull()?.pageNumber ?: fallbackPageNumber
    val windowEndPage = visibleWindowPages.lastOrNull()?.pageNumber ?: fallbackPageNumber

    LaunchedEffect(jumpTargetPage, sortedPages.size, windowStartPage, windowEndPage) {
        if (sortedPages.size > 160 && (jumpTargetPage < windowStartPage || jumpTargetPage > windowEndPage)) {
            windowAnchorPage = jumpTargetPage
        }
    }

    val highlightsByPage = remember(allHighlights) { allHighlights.groupBy { it.pageNumber } }
    val continuousCacheKey = remember(
        bookId,
        bookTitle,
        visibleWindowPages,
        ebookPrefs,
        readerTheme,
        paperBackgroundColor,
        highlightsByPage,
        searchHighlightPage,
        searchHighlightQuery,
        highlightParagraph
    ) {
        if (visibleWindowPages.isNotEmpty()) {
            BookHtmlDocumentBuilder.buildContinuousCacheKey(
                bookId = bookId,
                pages = visibleWindowPages,
                ebookPrefs = ebookPrefs,
                readerTheme = readerTheme,
                highlightsByPage = highlightsByPage,
                searchHighlightPage = searchHighlightPage,
                searchHighlightQuery = searchHighlightQuery,
                highlightParagraph = highlightParagraph,
                paperBackgroundColor = paperBackgroundColor,
                bookTitle = bookTitle
            )
        } else {
            ""
        }
    }

    // Build continuous multi-page HTML off the main thread; passive page-to-page scrolling NEVER triggers recomputation!
    val fullHtml by produceState<String?>(
        initialValue = if (visibleWindowPages.isNotEmpty()) {
            BookHtmlDocumentBuilder.peekCachedContinuousHtml(continuousCacheKey)
        } else null,
        key1 = continuousCacheKey,
        key2 = if (visibleWindowPages.isEmpty()) Triple(fallbackPageNumber, fallbackPageHtml.hashCode(), fallbackChapterTitle) else Unit,
        key3 = if (visibleWindowPages.isEmpty()) Triple(ebookPrefs, readerTheme.key, paperBackgroundColor.toArgb()) else Unit
    ) {
        if (visibleWindowPages.isNotEmpty()) {
            BookHtmlDocumentBuilder.peekCachedContinuousHtml(continuousCacheKey)?.let { cached ->
                value = cached
                return@produceState
            }
        }
        value = withContext(Dispatchers.Default) {
            if (visibleWindowPages.isNotEmpty()) {
                BookHtmlDocumentBuilder.buildContinuousBookHtml(
                    pages = visibleWindowPages,
                    ebookPrefs = ebookPrefs,
                    readerTheme = readerTheme,
                    highlightsByPage = highlightsByPage,
                    searchHighlightPage = searchHighlightPage,
                    searchHighlightQuery = searchHighlightQuery,
                    highlightParagraph = highlightParagraph,
                    topInsetPx = 12,
                    bottomInsetPx = 32,
                    paperBackgroundColor = paperBackgroundColor,
                    bookTitle = bookTitle
                )
            } else {
                BookHtmlDocumentBuilder.buildPageHtml(
                    pageNumber = fallbackPageNumber,
                    chapterTitle = fallbackChapterTitle,
                    rawHtmlContent = fallbackPageHtml,
                    plainTextFallback = fallbackPageText,
                    ebookPrefs = ebookPrefs,
                    readerTheme = readerTheme,
                    userHighlights = highlightsByPage[fallbackPageNumber].orEmpty(),
                    searchHighlightQuery = searchHighlightQuery,
                    highlightParagraph = highlightParagraph,
                    topInsetPx = 12,
                    bottomInsetPx = 32,
                    paperBackgroundColor = paperBackgroundColor,
                    bookTitle = bookTitle
                )
            }
        }
    }

    val latestBookId by rememberUpdatedState(bookId)
    val latestSearchQuery by rememberUpdatedState(searchHighlightQuery)
    val latestOnVisiblePageChanged by rememberUpdatedState(onVisiblePageChanged)
    val latestWindowStart by rememberUpdatedState(windowStartPage)
    val latestWindowEnd by rememberUpdatedState(windowEndPage)

    var lastLoadedSignature by remember { mutableStateOf("") }
    var lastHandledJumpRevision by remember { mutableIntStateOf(-1) }
    var lastAppliedBgArgb by remember { mutableIntStateOf(Int.MIN_VALUE) }
    val resolvedHtml = fullHtml
    val contentSignature = remember(bookId, windowStartPage, windowEndPage, resolvedHtml) {
        if (resolvedHtml == null) "" else "${bookId}_${windowStartPage}_${windowEndPage}_${resolvedHtml.hashCode()}"
    }

    val htmlRef = remember { java.util.concurrent.atomic.AtomicReference("") }
    val loadRevisionRef = remember { java.util.concurrent.atomic.AtomicInteger(0) }
    val suppressScrollSyncUntilMs = remember { java.util.concurrent.atomic.AtomicLong(0L) }
    val lastReportedScrollPage = remember { java.util.concurrent.atomic.AtomicInteger(-1) }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .testTag("rich_word_webview"),
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    setBackgroundColor(paperBackgroundColor.toArgb())
                    isVerticalScrollBarEnabled = true
                    isScrollbarFadingEnabled = true
                    isHorizontalScrollBarEnabled = false
                    isNestedScrollingEnabled = true
                    overScrollMode = WebView.OVER_SCROLL_IF_CONTENT_SCROLLS

                    // Ensure Compose ancestors never intercept vertical scroll drags meant for the book WebView
                    setOnTouchListener { v, _ ->
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        false
                    }

                    // Sync the page pill gently as the reader scrolls through the continuous book
                    setOnScrollChangeListener { view, _, scrollY, _, _ ->
                        val now = android.os.SystemClock.uptimeMillis()
                        if (now < suppressScrollSyncUntilMs.get()) return@setOnScrollChangeListener
                        val wv = view as? WebView ?: return@setOnScrollChangeListener
                        val startP = latestWindowStart
                        val endP = latestWindowEnd
                        val pageSpan = (endP - startP).coerceAtLeast(0)
                        if (pageSpan <= 0) return@setOnScrollChangeListener
                        @Suppress("DEPRECATION")
                        val contentPx = (wv.contentHeight * wv.scale).toInt()
                        val maxScroll = (contentPx - wv.height).coerceAtLeast(1)
                        if (maxScroll > 40) {
                            val fraction = (scrollY.toFloat() / maxScroll.toFloat()).coerceIn(0f, 1f)
                            val approxPage = (startP + (fraction * pageSpan).roundToInt()).coerceIn(startP, endP)
                            if (lastReportedScrollPage.getAndSet(approxPage) != approxPage) {
                                latestOnVisiblePageChanged(approxPage)
                            }
                        }
                    }

                    settings.apply {
                        // Strict sandbox: zero JavaScript, zero file/content/geo access
                        javaScriptEnabled = false
                        allowFileAccess = false
                        allowContentAccess = false
                        @Suppress("DEPRECATION")
                        allowFileAccessFromFileURLs = false
                        @Suppress("DEPRECATION")
                        allowUniversalAccessFromFileURLs = false
                        databaseEnabled = false
                        domStorageEnabled = false
                        setGeolocationEnabled(false)
                        loadsImagesAutomatically = true
                        blockNetworkLoads = false
                        cacheMode = WebSettings.LOAD_DEFAULT
                        builtInZoomControls = true
                        displayZoomControls = false
                        useWideViewPort = true
                        loadWithOverviewMode = false
                        setSupportZoom(true)
                        defaultTextEncodingName = "utf-8"
                    }

                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): WebResourceResponse? {
                            val uri = request?.url ?: return BookHtmlDocumentBuilder.interceptLocalAssetRequest(
                                ctx,
                                latestBookId,
                                Uri.EMPTY
                            )
                            if (uri.scheme.equals("https", ignoreCase = true) &&
                                uri.host.equals(BookHtmlDocumentBuilder.ASSET_HOST, ignoreCase = true) &&
                                uri.path?.startsWith("/page/") == true
                            ) {
                                return BookHtmlDocumentBuilder.buildLocalHtmlResponse(htmlRef.get())
                            }
                            return BookHtmlDocumentBuilder.interceptLocalAssetRequest(ctx, latestBookId, uri)
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): Boolean {
                            val uri = request?.url ?: return true
                            val scheme = uri.scheme?.lowercase().orEmpty()
                            // Allow only safe external http/https/mailto links via Android chooser; block all other schemes
                            if (scheme == "https" || scheme == "http" || scheme == "mailto") {
                                if (uri.host.equals(BookHtmlDocumentBuilder.ASSET_HOST, ignoreCase = true)) {
                                    return !(uri.path?.startsWith("/page/") == true && !uri.fragment.isNullOrBlank())
                                }
                                runCatching {
                                    val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    ctx.startActivity(intent)
                                }
                            }
                            return true
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            val q = latestSearchQuery?.trim().orEmpty()
                            if (q.length >= 2) {
                                view?.findAllAsync(q)
                            } else {
                                view?.clearMatches()
                            }
                        }
                    }
                }
            },
            update = { webView ->
                val targetBgArgb = paperBackgroundColor.toArgb()
                if (lastAppliedBgArgb != targetBgArgb) {
                    lastAppliedBgArgb = targetBgArgb
                    webView.setBackgroundColor(targetBgArgb)
                }
                if (resolvedHtml == null || contentSignature.isEmpty()) return@AndroidView

                val needsReload = lastLoadedSignature != contentSignature
                val needsAnchorJump = lastHandledJumpRevision != jumpRevision

                if (needsReload) {
                    lastLoadedSignature = contentSignature
                    lastHandledJumpRevision = jumpRevision
                    val rev = loadRevisionRef.incrementAndGet()
                    htmlRef.set(resolvedHtml)
                    lastReportedScrollPage.set(-1)
                    suppressScrollSyncUntilMs.set(android.os.SystemClock.uptimeMillis() + 700L)
                    val anchor = when {
                        !searchHighlightQuery.isNullOrBlank() || !highlightParagraph.isNullOrBlank() -> "#search-target"
                        jumpTargetPage > windowStartPage -> "#page-$jumpTargetPage"
                        else -> ""
                    }
                    webView.loadUrl("${BookHtmlDocumentBuilder.BASE_URL}page/$windowStartPage?rev=$rev$anchor")
                } else if (needsAnchorJump) {
                    lastHandledJumpRevision = jumpRevision
                    suppressScrollSyncUntilMs.set(android.os.SystemClock.uptimeMillis() + 500L)
                    val rev = loadRevisionRef.get()
                    val anchor = if (jumpTargetPage <= windowStartPage) "" else "#page-$jumpTargetPage"
                    if (anchor.isEmpty()) {
                        webView.scrollTo(0, 0)
                    } else {
                        webView.loadUrl("${BookHtmlDocumentBuilder.BASE_URL}page/$windowStartPage?rev=$rev$anchor")
                    }
                }
            },
            onRelease = { webView ->
                webView.stopLoading()
                webView.destroy()
            }
        )

        if (resolvedHtml == null) {
            CircularProgressIndicator(
                color = IndigoPrimary,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(28.dp)
            )
        }
    }
}

@Composable
private fun PageNotesBottomSheet(
    pageNumber: Int,
    pageNotes: List<BookNoteEntity>,
    readerTheme: ReaderThemePalette,
    onAddNote: () -> Unit,
    onEditNote: (BookNoteEntity) -> Unit,
    onDeleteNote: (String) -> Unit,
    onDismiss: () -> Unit
) {
    MinimalBottomSheet(
        title = "Page $pageNumber Notes",
        subtitle = "${pageNotes.size} saved",
        onDismiss = onDismiss,
        containerColor = readerTheme.chromeBg,
        titleColor = readerTheme.chromeText,
        mutedColor = readerTheme.chromeMuted,
        borderColor = readerTheme.chromeBorder
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 380.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.Sm)
        ) {
            pageNotes.forEach { note ->
                Surface(
                    shape = AppShapes.Medium,
                    color = readerTheme.subtleSurface,
                    shadowElevation = AppElevation.None,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(AppSpacing.Md),
                        verticalArrangement = Arrangement.spacedBy(AppSpacing.Xs)
                    ) {
                        if (note.selectedText.isNotBlank()) {
                            Text(
                                text = "\"${note.selectedText}\"",
                                fontFamily = selectFontForText(note.selectedText),
                                fontSize = AppTypeSize.Micro,
                                color = readerTheme.chromeMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = note.noteText,
                            fontFamily = selectFontForText(note.noteText),
                            fontSize = AppTypeSize.Body,
                            fontWeight = FontWeight.Medium,
                            color = readerTheme.ink
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(onClick = { onEditNote(note) }) {
                                Text("Edit", fontSize = AppTypeSize.Caption, color = readerTheme.accent)
                            }
                            TextButton(onClick = { onDeleteNote(note.id) }) {
                                Text("Delete", fontSize = AppTypeSize.Caption, color = RoseError)
                            }
                        }
                    }
                }
            }
        }
        MinimalPrimaryButton(
            text = "Add Note",
            onClick = onAddNote,
            accentColor = IndigoPrimary,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/**
 * Unified Article-Reader-style Controls Bottom Sheet:
 * Circular quick-action bar (TTS, Day/Night, Bookmark, Contents/TOC, Highlight/Note),
 * Chapter & Page Scrubber, Quick Text Size pills, Font Style, Line Spacing, Margins, and Paper Themes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EbookControlsBottomSheet(
    bookTitle: String,
    chapterTitle: String,
    currentPage: Int,
    totalPages: Int,
    isSpeaking: Boolean,
    isBookmarked: Boolean,
    prefs: EbookReaderPreferences,
    readerTheme: ReaderThemePalette,
    canReindex: Boolean,
    onToggleAudio: () -> Unit,
    onToggleNightMode: () -> Unit,
    onToggleBookmark: () -> Unit,
    onOpenContents: () -> Unit,
    onOpenAnnotate: () -> Unit,
    onOpenJumpPage: () -> Unit,
    onPageScrub: (Int) -> Unit,
    onReindex: () -> Unit,
    onChangePrefs: (EbookReaderPreferences) -> Unit,
    onDismiss: () -> Unit
) {
    val isNight = readerTheme.isDark
    val sheetBg = if (isNight) Color(0xFF1E293B) else readerTheme.chromeBg
    val controlBg = if (isNight) Color(0xFF334155) else Color(0xFFF1F5F9)
    val cardBg = if (isNight) Color(0xFF334155) else Color(0xFFF8FAFC)
    val borderCol = if (isNight) Color(0xFF475569) else Color(0xFFE2E8F0)
    val iconTint = if (isNight) Color(0xFFE2E8F0) else Color(0xFF475569)
    val titleCol = if (isNight) Color(0xFFE2E8F0) else Color(0xFF0F172A)
    val mutedCol = if (isNight) Color(0xFF94A3B8) else Color(0xFF64748B)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = sheetBg,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 8.dp)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(if (isNight) Color(0xFF475569) else Color(0xFFCBD5E1))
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
            // 1. Top Circular Quick-Action Buttons (Exact ArticleReaderScreen Rhythm)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Headphones (Audio Reading / TTS)
                IconButton(
                    onClick = onToggleAudio,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(if (isSpeaking) IndigoPrimary else controlBg)
                        .testTag("sheet_tts_btn")
                ) {
                    Icon(
                        imageVector = if (isSpeaking) Icons.Default.VolumeUp else Icons.Default.Headphones,
                        contentDescription = "Audio Reading",
                        tint = if (isSpeaking) Color.White else iconTint,
                        modifier = Modifier.size(22.dp)
                    )
                }

                // Day / Night Mode
                IconButton(
                    onClick = onToggleNightMode,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(if (isNight) Color(0xFF312E81) else controlBg)
                        .testTag("sheet_theme_toggle_btn")
                ) {
                    Icon(
                        imageVector = if (isNight) Icons.Default.WbSunny else Icons.Default.NightlightRound,
                        contentDescription = "Toggle Day/Night Mode",
                        tint = if (isNight) Color(0xFFFDE047) else iconTint,
                        modifier = Modifier.size(22.dp)
                    )
                }

                // Bookmark Page
                IconButton(
                    onClick = onToggleBookmark,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(if (isBookmarked) Color(0xFFFEF3C7) else controlBg)
                        .testTag("sheet_bookmark_btn")
                ) {
                    Icon(
                        imageVector = if (isBookmarked) Icons.Filled.Bookmark else Icons.Default.BookmarkBorder,
                        contentDescription = "Bookmark Page",
                        tint = if (isBookmarked) Color(0xFFD97706) else iconTint,
                        modifier = Modifier.size(22.dp)
                    )
                }

                // Contents / TOC & Notes
                IconButton(
                    onClick = onOpenContents,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(controlBg)
                        .testTag("reader_contents_btn")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Toc,
                        contentDescription = "Contents & Notes",
                        tint = iconTint,
                        modifier = Modifier.size(22.dp)
                    )
                }

                // Add Highlight / Note
                IconButton(
                    onClick = onOpenAnnotate,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(controlBg)
                        .testTag("reader_annotate_btn")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.EditNote,
                        contentDescription = "Add Highlight or Note",
                        tint = iconTint,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            // 2. Chapters & Page Navigation Box (matching ArticleReaderScreen's Chapters selector)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Chapters & Pages",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = titleCol
                    )
                    Text(
                        text = "Jump to Page",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = readerTheme.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onOpenJumpPage)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(cardBg)
                        .border(1.dp, borderCol, RoundedCornerShape(12.dp))
                        .clickable(onClick = onOpenContents)
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val displaySection = chapterTitle.ifBlank { bookTitle }
                        Text(
                            text = "$currentPage   $displaySection",
                            fontFamily = selectFontForText(displaySection),
                            fontSize = 13.5.sp,
                            color = if (isNight) Color.White else Color(0xFF1E293B),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = "Open Contents",
                            tint = mutedCol
                        )
                    }
                }

                if (totalPages > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "p.$currentPage",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = mutedCol
                        )
                        Slider(
                            value = currentPage.toFloat(),
                            onValueChange = { onPageScrub(it.roundToInt()) },
                            valueRange = 1f..totalPages.toFloat(),
                            modifier = Modifier.weight(1f),
                            colors = SliderDefaults.colors(
                                thumbColor = IndigoPrimary,
                                activeTrackColor = IndigoPrimary,
                                inactiveTrackColor = borderCol
                            )
                        )
                        Text(
                            text = "$totalPages",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 11.5.sp,
                            color = mutedCol
                        )
                    }
                }
            }

            // 3. Text Size (Segmented A | A | A + Fine Slider, matching ArticleReaderScreen)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Text Size",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = mutedCol
                    )
                    Text(
                        text = "${prefs.fontSizeSp.toInt()} sp",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = readerTheme.accent
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(controlBg)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(14f, 17f, 21f).forEach { sz ->
                        val isSelected = kotlin.math.abs(prefs.fontSizeSp - sz) < 1.5f
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSelected) (if (isNight) Color(0xFF1E293B) else Color.White) else Color.Transparent)
                                .clickable { onChangePrefs(prefs.copy(fontSizeSp = sz)) }
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "A",
                                fontFamily = FontFamily.Serif,
                                fontSize = (sz * 0.9f).sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                color = if (isSelected) IndigoPrimary else iconTint
                            )
                        }
                    }
                }

                Slider(
                    value = prefs.fontSizeSp,
                    onValueChange = { onChangePrefs(prefs.copy(fontSizeSp = it.roundToInt().toFloat())) },
                    valueRange = 12f..28f,
                    colors = SliderDefaults.colors(
                        thumbColor = IndigoPrimary,
                        activeTrackColor = IndigoPrimary,
                        inactiveTrackColor = borderCol
                    )
                )
            }

            // 4. Font Style
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
                Text(
                    text = "Font Style",
                    fontFamily = PoppinsFontFamily,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = mutedCol
                )
                val fontOptions = listOf(
                    "auto" to "Auto",
                    "aikya" to "Aikya",
                    "kalpurush" to "Kalpurush",
                    "poppins" to "Poppins",
                    "serif" to "Serif",
                    "sans" to "Sans",
                    "mono" to "Mono"
                )
                Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
                    fontOptions.chunked(4).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm)
                        ) {
                            rowItems.forEach { (key, label) ->
                                MinimalChip(
                                    label = label,
                                    selected = prefs.fontFamilyKey == key,
                                    onClick = { onChangePrefs(prefs.copy(fontFamilyKey = key)) },
                                    accentColor = readerTheme.accent,
                                    surfaceColor = readerTheme.subtleSurface,
                                    textColor = readerTheme.chromeText,
                                    borderColor = readerTheme.chromeBorder,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            repeat(4 - rowItems.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            // 5. Line Spacing
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
                Text(
                    text = "Line Spacing",
                    fontFamily = PoppinsFontFamily,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = mutedCol
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm)
                ) {
                    listOf(
                        1.45f to "Tight",
                        1.65f to "Normal",
                        1.85f to "Relaxed",
                        2.05f to "Wide"
                    ).forEach { (valF, label) ->
                        MinimalChip(
                            label = label,
                            selected = kotlin.math.abs(prefs.lineSpacingMultiplier - valF) < 0.08f,
                            onClick = { onChangePrefs(prefs.copy(lineSpacingMultiplier = valF)) },
                            accentColor = readerTheme.accent,
                            surfaceColor = readerTheme.subtleSurface,
                            textColor = readerTheme.chromeText,
                            borderColor = readerTheme.chromeBorder,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // 6. Page Margins
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
                Text(
                    text = "Page Margins",
                    fontFamily = PoppinsFontFamily,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = mutedCol
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm)
                ) {
                    listOf(
                        14f to "Narrow",
                        20f to "Medium",
                        28f to "Wide"
                    ).forEach { (valM, label) ->
                        MinimalChip(
                            label = label,
                            selected = kotlin.math.abs(prefs.horizontalMarginDp - valM) < 2f,
                            onClick = { onChangePrefs(prefs.copy(horizontalMarginDp = valM)) },
                            accentColor = readerTheme.accent,
                            surfaceColor = readerTheme.subtleSurface,
                            textColor = readerTheme.chromeText,
                            borderColor = readerTheme.chromeBorder,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // 7. Paper Theme
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.Sm)) {
                Text(
                    text = "Paper Theme",
                    fontFamily = PoppinsFontFamily,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = mutedCol
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm)
                ) {
                    ReaderThemes.All.forEach { themeOption ->
                        MinimalChip(
                            label = themeOption.label,
                            selected = prefs.themeKey == themeOption.key,
                            onClick = { onChangePrefs(prefs.copy(themeKey = themeOption.key)) },
                            accentColor = readerTheme.accent,
                            surfaceColor = readerTheme.subtleSurface,
                            textColor = readerTheme.chromeText,
                            borderColor = readerTheme.chromeBorder,
                            leadingDotColor = themeOption.background,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (canReindex) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.Center
                ) {
                    TextButton(onClick = onReindex) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = null,
                            tint = mutedCol,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Re-index Book Formatting",
                            fontFamily = PoppinsFontFamily,
                            fontSize = 12.sp,
                            color = mutedCol
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}


@Composable
private fun BookContentsSheet(
    tocEntries: List<BookTocEntity>,
    bookmarks: List<BookBookmarkEntity>,
    highlights: List<BookHighlightEntity>,
    notes: List<BookNoteEntity>,
    readerTheme: ReaderThemePalette,
    onJumpToPage: (page: Int, highlightSnippet: String?) -> Unit,
    onDeleteBookmark: (String) -> Unit,
    onDeleteHighlight: (String) -> Unit,
    onDeleteNote: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf(
        "TOC (${tocEntries.size})",
        "Bookmarks (${bookmarks.size})",
        "Highlights (${highlights.size})",
        "Notes (${notes.size})"
    )

    MinimalBottomSheet(
        title = "Contents & Notes",
        onDismiss = onDismiss,
        containerColor = readerTheme.chromeBg,
        titleColor = readerTheme.chromeText,
        mutedColor = readerTheme.chromeMuted,
        borderColor = readerTheme.chromeBorder
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.Sm)
        ) {
            tabs.chunked(2).forEachIndexed { rowIdx, rowTabs ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm)
                ) {
                    rowTabs.forEachIndexed { colIdx, label ->
                        val idx = rowIdx * 2 + colIdx
                        MinimalChip(
                            label = label,
                            selected = selectedTab == idx,
                            onClick = { selectedTab = idx },
                            accentColor = readerTheme.accent,
                            surfaceColor = readerTheme.subtleSurface,
                            textColor = readerTheme.chromeText,
                            borderColor = readerTheme.chromeBorder,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    repeat(2 - rowTabs.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 240.dp, max = 460.dp),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.Sm)
        ) {
            when (selectedTab) {
                0 -> {
                    if (tocEntries.isEmpty()) {
                        item {
                            Text(
                                text = "No Table of Contents entries extracted.",
                                color = readerTheme.chromeMuted,
                                fontSize = AppTypeSize.Body,
                                modifier = Modifier.padding(vertical = AppSpacing.Lg)
                            )
                        }
                    } else {
                        items(tocEntries, key = { it.id }) { entry ->
                            Surface(
                                onClick = { onJumpToPage(entry.pageNumber, null) },
                                shape = AppShapes.Medium,
                                color = readerTheme.subtleSurface,
                                shadowElevation = AppElevation.None,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(AppSpacing.Md),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = entry.title,
                                        fontFamily = selectFontForText(entry.title),
                                        fontSize = AppTypeSize.Body,
                                        fontWeight = if (entry.level == 1) FontWeight.SemiBold else FontWeight.Normal,
                                        color = readerTheme.chromeText,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(start = ((entry.level - 1) * 12).dp)
                                    )
                                    Text(
                                        text = "p.${entry.pageNumber}",
                                        fontSize = AppTypeSize.Micro,
                                        fontWeight = FontWeight.SemiBold,
                                        color = readerTheme.accent
                                    )
                                }
                            }
                        }
                    }
                }
                1 -> {
                    if (bookmarks.isEmpty()) {
                        item {
                            Text(
                                text = "No bookmarks saved yet.",
                                color = readerTheme.chromeMuted,
                                fontSize = AppTypeSize.Body,
                                modifier = Modifier.padding(vertical = AppSpacing.Lg)
                            )
                        }
                    } else {
                        items(bookmarks, key = { it.id }) { bm ->
                            Surface(
                                onClick = { onJumpToPage(bm.pageNumber, null) },
                                shape = AppShapes.Medium,
                                color = readerTheme.subtleSurface,
                                shadowElevation = AppElevation.None,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(AppSpacing.Md),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Page ${bm.pageNumber} • ${bm.title}",
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = AppTypeSize.Body,
                                            color = readerTheme.chromeText
                                        )
                                        if (bm.snippet.isNotBlank()) {
                                            Text(
                                                text = bm.snippet,
                                                fontSize = AppTypeSize.Caption,
                                                color = readerTheme.chromeMuted,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { onDeleteBookmark(bm.id) },
                                        modifier = Modifier.size(AppSpacing.TouchMin)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.DeleteOutline,
                                            contentDescription = "Remove Bookmark",
                                            tint = RoseError,
                                            modifier = Modifier.size(AppIconSize.Inline)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                2 -> {
                    if (highlights.isEmpty()) {
                        item {
                            Text(
                                text = "No highlights saved yet. Tap any paragraph to highlight.",
                                color = readerTheme.chromeMuted,
                                fontSize = AppTypeSize.Body,
                                modifier = Modifier.padding(vertical = AppSpacing.Lg)
                            )
                        }
                    } else {
                        items(highlights, key = { it.id }) { hl ->
                            Surface(
                                onClick = { onJumpToPage(hl.pageNumber, hl.selectedText) },
                                shape = AppShapes.Medium,
                                color = readerTheme.subtleSurface,
                                shadowElevation = AppElevation.None,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(AppSpacing.Md),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.Md)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(12.dp)
                                            .clip(AppShapes.Pill)
                                            .background(ReaderThemes.parseHighlightColor(hl.colorHex))
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Page ${hl.pageNumber}",
                                            fontSize = AppTypeSize.Micro,
                                            fontWeight = FontWeight.SemiBold,
                                            color = readerTheme.accent
                                        )
                                        Text(
                                            text = hl.selectedText,
                                            fontSize = AppTypeSize.Caption,
                                            color = readerTheme.chromeText,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(
                                        onClick = { onDeleteHighlight(hl.id) },
                                        modifier = Modifier.size(AppSpacing.TouchMin)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.DeleteOutline,
                                            contentDescription = "Delete Highlight",
                                            tint = RoseError,
                                            modifier = Modifier.size(AppIconSize.Inline)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                else -> {
                    if (notes.isEmpty()) {
                        item {
                            Text(
                                text = "No notes saved yet.",
                                color = readerTheme.chromeMuted,
                                fontSize = AppTypeSize.Body,
                                modifier = Modifier.padding(vertical = AppSpacing.Lg)
                            )
                        }
                    } else {
                        items(notes, key = { it.id }) { note ->
                            Surface(
                                onClick = { onJumpToPage(note.pageNumber, note.selectedText.ifBlank { null }) },
                                shape = AppShapes.Medium,
                                color = readerTheme.subtleSurface,
                                shadowElevation = AppElevation.None,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(AppSpacing.Md),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = "Page ${note.pageNumber}",
                                            fontSize = AppTypeSize.Micro,
                                            fontWeight = FontWeight.SemiBold,
                                            color = readerTheme.accent
                                        )
                                        Text(
                                            text = note.noteText,
                                            fontSize = AppTypeSize.Body,
                                            fontWeight = FontWeight.Medium,
                                            color = readerTheme.chromeText
                                        )
                                        if (note.selectedText.isNotBlank()) {
                                            Text(
                                                text = "\"${note.selectedText}\"",
                                                fontSize = AppTypeSize.Micro,
                                                color = readerTheme.chromeMuted,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { onDeleteNote(note.id) },
                                        modifier = Modifier.size(AppSpacing.TouchMin)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.DeleteOutline,
                                            contentDescription = "Delete Note",
                                            tint = RoseError,
                                            modifier = Modifier.size(AppIconSize.Inline)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InBookSearchSheet(
    bookTitle: String,
    readerTheme: ReaderThemePalette,
    onSearch: suspend (String) -> List<BookPassageMatch>,
    onSelectResult: (BookPassageMatch) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var isSearching by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<BookPassageMatch>>(emptyList()) }

    MinimalBottomSheet(
        title = "Search Inside Book",
        subtitle = bookTitle,
        onDismiss = onDismiss,
        containerColor = readerTheme.chromeBg,
        titleColor = readerTheme.chromeText,
        mutedColor = readerTheme.chromeMuted,
        borderColor = readerTheme.chromeBorder
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Keywords or phrase...", fontSize = AppTypeSize.Caption) },
                singleLine = true,
                shape = AppShapes.Medium,
                colors = readerTextFieldColors(readerTheme),
                modifier = Modifier
                    .weight(1f)
                    .testTag("inbook_search_input")
            )
            MinimalPrimaryButton(
                text = "Find",
                onClick = {
                    scope.launch {
                        isSearching = true
                        results = onSearch(query)
                        isSearching = false
                    }
                },
                enabled = query.trim().length >= 2 && !isSearching,
                accentColor = IndigoPrimary,
                modifier = Modifier.testTag("inbook_search_go_btn")
            )
        }

        if (isSearching) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = readerTheme.accent)
            }
        } else if (results.isEmpty() && query.trim().length >= 2) {
            Text(
                text = "Tap Find to search, or try different keywords.",
                fontSize = AppTypeSize.Caption,
                color = readerTheme.chromeMuted,
                modifier = Modifier.padding(vertical = AppSpacing.Md)
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.Sm)
            ) {
                items(results) { match ->
                    Surface(
                        onClick = { onSelectResult(match) },
                        shape = AppShapes.Medium,
                        color = readerTheme.subtleSurface,
                        border = BorderStroke(AppBorder.Hairline, readerTheme.chromeBorder),
                        shadowElevation = AppElevation.None,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(AppSpacing.Md),
                            verticalArrangement = Arrangement.spacedBy(AppSpacing.Xs)
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = AppShapes.Small,
                                    color = readerTheme.accent.copy(alpha = 0.12f)
                                ) {
                                    Text(
                                        text = "Page ${match.pageNumber}",
                                        fontSize = AppTypeSize.Micro,
                                        fontWeight = FontWeight.SemiBold,
                                        color = readerTheme.accent,
                                        modifier = Modifier.padding(horizontal = AppSpacing.Sm, vertical = 2.dp)
                                    )
                                }
                                if (match.chapterTitle.isNotBlank()) {
                                    Text(
                                        text = match.chapterTitle,
                                        fontSize = AppTypeSize.Micro,
                                        color = readerTheme.chromeMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            val previewBestLine = remember(match.passageSnippet, match.bestLine, query) {
                                match.bestLine.ifBlank {
                                    BookSearchEngine.findBestMatchingLine(match.passageSnippet, query)
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(IntrinsicSize.Min)
                                    .clip(AppShapes.Small)
                                    .background(readerTheme.accent.copy(alpha = 0.05f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(2.5.dp)
                                        .fillMaxHeight()
                                        .background(readerTheme.accent.copy(alpha = 0.7f))
                                )
                                Text(
                                    text = buildEbookParagraphText(
                                        text = match.passageSnippet,
                                        userHighlights = emptyList(),
                                        bestLine = previewBestLine,
                                        accentColor = readerTheme.accent,
                                        inkColor = readerTheme.chromeText
                                    ),
                                    fontFamily = selectFontForText(match.passageSnippet),
                                    fontSize = AppTypeSize.Caption,
                                    color = readerTheme.chromeText.copy(alpha = 0.85f),
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = AppSpacing.Md, vertical = AppSpacing.Sm)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun JumpToPageSheet(
    currentPage: Int,
    totalPages: Int,
    readerTheme: ReaderThemePalette,
    onJump: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    var pageInput by remember { mutableStateOf(currentPage.toString()) }

    MinimalBottomSheet(
        title = "Jump to Page",
        subtitle = "Page 1 - $totalPages",
        onDismiss = onDismiss,
        containerColor = readerTheme.chromeBg,
        titleColor = readerTheme.chromeText,
        mutedColor = readerTheme.chromeMuted,
        borderColor = readerTheme.chromeBorder
    ) {
        OutlinedTextField(
            value = pageInput,
            onValueChange = { v -> if (v.all { it.isDigit() }) pageInput = v },
            label = { Text("Page Number", fontSize = AppTypeSize.Caption) },
            singleLine = true,
            shape = AppShapes.Medium,
            colors = readerTextFieldColors(readerTheme),
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm)
        ) {
            MinimalSecondaryButton(
                text = "Cancel",
                onClick = onDismiss,
                textColor = readerTheme.chromeMuted,
                borderColor = readerTheme.chromeBorder,
                modifier = Modifier.weight(1f)
            )
            MinimalPrimaryButton(
                text = "Go",
                onClick = {
                    val p = pageInput.toIntOrNull()
                    if (p != null) onJump(p) else onDismiss()
                },
                accentColor = IndigoPrimary,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun AnnotateNoteSheet(
    currentPage: Int,
    editingNote: BookNoteEntity?,
    prefillText: String,
    readerTheme: ReaderThemePalette,
    onSave: (snippet: String, noteText: String, saveHighlight: Boolean, colorHex: String) -> Unit,
    onDismiss: () -> Unit
) {
    val initialSnippet = editingNote?.selectedText ?: prefillText
    var snippetInput by remember { mutableStateOf(initialSnippet) }
    var noteInput by remember { mutableStateOf(editingNote?.noteText.orEmpty()) }
    var selectedColorHex by remember { mutableStateOf(ReaderThemes.HighlightSwatches.first().hex) }
    var saveAsHighlight by remember { mutableStateOf(editingNote == null) }

    MinimalBottomSheet(
        title = if (editingNote != null) "Edit Note" else "Highlight & Note",
        subtitle = "Page $currentPage",
        onDismiss = onDismiss,
        containerColor = readerTheme.chromeBg,
        titleColor = readerTheme.chromeText,
        mutedColor = readerTheme.chromeMuted,
        borderColor = readerTheme.chromeBorder
    ) {
        OutlinedTextField(
            value = snippetInput,
            onValueChange = { snippetInput = it },
            label = { Text("Passage / Selected Text", fontSize = AppTypeSize.Caption) },
            maxLines = 4,
            shape = AppShapes.Medium,
            colors = readerTextFieldColors(readerTheme),
            modifier = Modifier.fillMaxWidth()
        )

        if (editingNote == null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm)
            ) {
                Checkbox(
                    checked = saveAsHighlight,
                    onCheckedChange = { saveAsHighlight = it },
                    colors = CheckboxDefaults.colors(
                        checkedColor = readerTheme.accent,
                        checkmarkColor = readerTheme.chromeBg,
                        uncheckedColor = readerTheme.chromeMuted
                    )
                )
                Text(
                    text = "Highlight",
                    fontSize = AppTypeSize.Body,
                    fontWeight = FontWeight.Medium,
                    color = readerTheme.chromeText
                )
                Spacer(modifier = Modifier.weight(1f))
                ReaderThemes.HighlightSwatches.forEach { swatch ->
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(AppShapes.Pill)
                            .background(swatch.color)
                            .border(
                                width = if (selectedColorHex == swatch.hex) 2.dp else AppBorder.Hairline,
                                color = if (selectedColorHex == swatch.hex) readerTheme.accent else readerTheme.chromeBorder,
                                shape = AppShapes.Pill
                            )
                            .clickable {
                                selectedColorHex = swatch.hex
                                saveAsHighlight = true
                            }
                    )
                }
            }
        }

        OutlinedTextField(
            value = noteInput,
            onValueChange = { noteInput = it },
            label = { Text("Your Note (optional if highlighting)", fontSize = AppTypeSize.Caption) },
            maxLines = 4,
            shape = AppShapes.Medium,
            colors = readerTextFieldColors(readerTheme),
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.Sm)
        ) {
            MinimalSecondaryButton(
                text = "Cancel",
                onClick = onDismiss,
                textColor = readerTheme.chromeMuted,
                borderColor = readerTheme.chromeBorder,
                modifier = Modifier.weight(1f)
            )
            MinimalPrimaryButton(
                text = "Save",
                onClick = { onSave(snippetInput, noteInput, saveAsHighlight, selectedColorHex) },
                enabled = (saveAsHighlight && snippetInput.isNotBlank()) || noteInput.isNotBlank(),
                accentColor = IndigoPrimary,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun readerTextFieldColors(readerTheme: ReaderThemePalette) = OutlinedTextFieldDefaults.colors(
    focusedTextColor = readerTheme.chromeText,
    unfocusedTextColor = readerTheme.chromeText,
    cursorColor = readerTheme.accent,
    focusedBorderColor = readerTheme.accent,
    unfocusedBorderColor = readerTheme.chromeBorder,
    focusedLabelColor = readerTheme.accent,
    unfocusedLabelColor = readerTheme.chromeMuted,
    focusedPlaceholderColor = readerTheme.chromeMuted,
    unfocusedPlaceholderColor = readerTheme.chromeMuted
)

private fun buildEbookParagraphText(
    text: String,
    userHighlights: List<BookHighlightEntity>,
    bestLine: String,
    accentColor: Color,
    inkColor: Color
) = buildAnnotatedString {
    append(text)
    val lower = text.lowercase()

    for (hl in userHighlights) {
        val target = hl.selectedText.trim()
        if (target.length < 2) continue
        val idx = lower.indexOf(target.lowercase())
        if (idx >= 0) {
            val end = (idx + target.length).coerceAtMost(text.length)
            addStyle(
                SpanStyle(
                    background = ReaderThemes.parseHighlightColor(hl.colorHex).copy(alpha = 0.55f),
                    fontWeight = FontWeight.Medium
                ),
                idx,
                end
            )
        }
    }

    val lineClean = bestLine.trim()
    if (lineClean.length >= 2) {
        val fullIdx = lower.indexOf(lineClean.lowercase())
        if (fullIdx >= 0) {
            val end = (fullIdx + lineClean.length).coerceAtMost(text.length)
            addStyle(
                SpanStyle(
                    background = accentColor.copy(alpha = 0.16f),
                    color = inkColor,
                    fontWeight = FontWeight.SemiBold
                ),
                fullIdx,
                end
            )
        }
    }
}
