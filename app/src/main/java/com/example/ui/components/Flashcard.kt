package com.example.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.VocabularyWordEntity
import com.example.ui.theme.*
import com.example.ui.util.AutoPronunciationPrefs
import com.example.ui.util.FlashcardDesignConfig
import com.example.ui.util.FlashcardDesignManager
import com.example.ui.util.HapticHelper
import com.example.ui.util.LatexMathText

@Composable
fun Flashcard(
    word: VocabularyWordEntity,
    status: String = "unrated",
    courseName: String = "",
    isFlipAnimationEnabled: Boolean = true,
    isFocusMode: Boolean = false,
    isHapticEnabled: Boolean = true,
    isAutoAdvanceEnabled: Boolean = false,
    isCurrentCard: Boolean = true,
    designConfig: FlashcardDesignConfig? = null,
    onRate: (String) -> Unit,
    onNext: () -> Unit,
    onSpeak: (String) -> Unit,
    onSpeakSequence: ((List<String>) -> Unit)? = null,
    onStopSpeak: () -> Unit = {},
    onReportClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val palette = LocalAppPalette.current
    val hapticHelper = remember { HapticHelper(context) }
    val effectiveConfig = designConfig ?: remember { FlashcardDesignManager.loadConfig(context) }

    var isFlipped by remember(word.id) { mutableStateOf(false) }
    var hasFlippedCurrentCard by remember(word.id) { mutableStateOf(false) }

    // Auto 10s: After 5 seconds, auto-flip to backside to reveal meaning before advancing to next card
    LaunchedEffect(word.id, isAutoAdvanceEnabled) {
        if (isAutoAdvanceEnabled) {
            delay(5_000L) // Show front for 5s, then flip to back
            if (!isFlipped) {
                if (isHapticEnabled) {
                    hapticHelper.cardFlip()
                }
                isFlipped = true
                hasFlippedCurrentCard = true
            }
        }
    }

    // Auto Pronunciation:
    // - Place 1 auto-pronounces while the front side is visible.
    // - Places 2..6 auto-pronounce sequentially while the back side is visible.
    val autoPronounceEnabled = remember(word.id, isFlipped) { AutoPronunciationPrefs.isEnabled(context) }
    val autoPronouncePlaces = remember(word.id, isFlipped) { AutoPronunciationPrefs.getSelectedPlaces(context) }
    LaunchedEffect(word.id, isFlipped, isCurrentCard, autoPronounceEnabled, autoPronouncePlaces) {
        if (!isCurrentCard) return@LaunchedEffect
        onStopSpeak()
        if (!autoPronounceEnabled || autoPronouncePlaces.isEmpty()) return@LaunchedEffect

        val targetPlaces = if (!isFlipped) {
            if (1 in autoPronouncePlaces) listOf(1) else emptyList()
        } else {
            autoPronouncePlaces.filter { it in 2..6 }.sorted()
        }
        if (targetPlaces.isEmpty()) return@LaunchedEffect

        val textsToSpeak = extractPlaceTextsForWord(word, targetPlaces)
        if (textsToSpeak.isEmpty()) return@LaunchedEffect

        delay(if (!isFlipped) 180L else 220L)
        if (onSpeakSequence != null) {
            onSpeakSequence(textsToSpeak)
        } else {
            onSpeak(textsToSpeak.joinToString(". "))
        }
    }

    // Persistent counter for "Click to Flip" limit (only show first 3 times)
    val prefs = remember { context.getSharedPreferences("flashcard_settings", android.content.Context.MODE_PRIVATE) }
    var flipCount by remember { mutableIntStateOf(prefs.getInt("flip_tutorial_shown_count", 0)) }

    // 3D rotation animation (if flip animation is enabled)
    val rotation by animateFloatAsState(
        targetValue = if (isFlipped) 180f else 0f,
        animationSpec = if (isFlipAnimationEnabled) tween(durationMillis = 460, easing = FastOutSlowInEasing) else tween(durationMillis = 0),
        label = "card_flip_rotation"
    )

    // Pulse animation for the "Click to Flip" indicator
    val infiniteTransition = rememberInfiniteTransition(label = "click_to_flip_pulse")
    val bounceY by infiniteTransition.animateFloat(
        initialValue = -3f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(
            animation = tween(600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bounce_y"
    )

    fun openGoogleSearch(text: String) {
        if (isHapticEnabled) hapticHelper.subtleTick()
        if (text.isBlank()) return
        try {
            val url = "https://www.google.com/search?q=" + Uri.encode("$text meaning")
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            context.startActivity(intent)
        } catch (_: Exception) {}
    }

    val cardBg = effectiveConfig.resolveCardBackgroundColor(palette.cardBackground)
    val cardRadius = effectiveConfig.cornerRadiusDp.dp
    val cardElevation = effectiveConfig.cardElevationDp.dp
    val cardBorderWidth = effectiveConfig.borderWidthDp.dp

    val flipGraphicsMod = if (isFlipAnimationEnabled) {
        when (effectiveConfig.flipAnimationStyle) {
            "flip_3d_v" -> Modifier.graphicsLayer {
                rotationX = rotation
                cameraDistance = 16f * density
            }
            "fade" -> Modifier.graphicsLayer {
                alpha = if (rotation <= 90f) (1f - (rotation / 90f)).coerceIn(0f, 1f) else ((rotation - 90f) / 90f).coerceIn(0f, 1f)
            }
            "zoom" -> Modifier.graphicsLayer {
                rotationY = rotation
                cameraDistance = 16f * density
                val factor = if (rotation <= 90f) 1f - (0.12f * (rotation / 90f)) else 0.88f + (0.12f * ((rotation - 90f) / 90f))
                scaleX = factor
                scaleY = factor
            }
            else -> Modifier.graphicsLayer {
                rotationY = rotation
                cameraDistance = 16f * density
            }
        }
    } else Modifier

    val backRotationMod = if (isFlipAnimationEnabled) {
        when (effectiveConfig.flipAnimationStyle) {
            "flip_3d_v" -> Modifier.graphicsLayer { rotationX = 180f }
            "fade" -> Modifier
            else -> Modifier.graphicsLayer { rotationY = 180f }
        }
    } else Modifier

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = if (isFocusMode) 4.dp else 8.dp)
            .testTag("flashcard_container"),
        contentAlignment = Alignment.Center
    ) {
        // 3D Perspective Card Container
        val cardHeightMod = if (isFocusMode) {
            Modifier.fillMaxWidth().heightIn(min = 520.dp, max = 640.dp)
        } else {
            Modifier.fillMaxWidth().heightIn(min = 470.dp, max = 540.dp)
        }

        Box(
            modifier = cardHeightMod
                .then(flipGraphicsMod)
                .shadow(elevation = if (palette.isDark) 4.dp else cardElevation, shape = RoundedCornerShape(cardRadius), spotColor = Color(0x264F46E5))
                .clip(RoundedCornerShape(cardRadius))
                .background(cardBg)
                .border(cardBorderWidth, if (effectiveConfig.cardStyle == "minimal") IndigoPrimary.copy(alpha = 0.5f) else palette.cardBorder, RoundedCornerShape(cardRadius))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    if (isHapticEnabled) {
                        hapticHelper.cardFlip()
                    }
                    if (flipCount < 3) {
                        flipCount += 1
                        prefs.edit().putInt("flip_tutorial_shown_count", flipCount).apply()
                    }
                    hasFlippedCurrentCard = true
                    isFlipped = !isFlipped
                }
                .padding(if (isFocusMode) 22.dp else 20.dp)
        ) {
            val showFront = if (isFlipAnimationEnabled) rotation <= 90f else !isFlipped
            if (showFront) {
                // ================= FRONT FACE =================
                FrontFaceContent(
                    word = word,
                    status = status,
                    courseName = courseName,
                    isFlipped = isFlipped,
                    hasFlipped = hasFlippedCurrentCard,
                    flipCount = flipCount,
                    bounceY = bounceY,
                    isFocusMode = isFocusMode,
                    designConfig = effectiveConfig,
                    onSearch = { openGoogleSearch(word.word) },
                    onSpeak = {
                        if (isHapticEnabled) hapticHelper.subtleTick()
                        onSpeak(word.word)
                    },
                    onReportClick = {
                        if (isHapticEnabled) hapticHelper.subtleTick()
                        onReportClick()
                    },
                    onRate = onRate,
                    onNext = onNext
                )
            } else {
                // ================= BACK FACE =================
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(backRotationMod)
                ) {
                    BackFaceContent(
                        word = word,
                        status = status,
                        courseName = courseName,
                        isFocusMode = isFocusMode,
                        designConfig = effectiveConfig,
                        onSearch = { openGoogleSearch(word.word) },
                        onSpeak = {
                            if (isHapticEnabled) hapticHelper.subtleTick()
                            onSpeak(word.word)
                        },
                        onReportClick = {
                            if (isHapticEnabled) hapticHelper.subtleTick()
                            onReportClick()
                        },
                        onRate = onRate,
                        onNext = onNext
                    )
                }
            }
        }
    }
}

fun extractPlaceNumberFromLabel(label: String): Int? {
    val clean = label.trim()
    val placeIndexMatch = Regex("""(?i)place[\s_-]*index[\s_.:#]*(\d+)""").find(clean)
    if (placeIndexMatch != null) {
        return placeIndexMatch.groupValues[1].toIntOrNull()
    }
    val englishMatch = Regex("""(?i)place[\s_.:#]*(\d+)""").find(clean)
    if (englishMatch != null) {
        return englishMatch.groupValues[1].toIntOrNull()
    }
    val parenMatch = Regex("""(?i)[\(\[]place[\s_-]*(?:index)?[\s_.:#]*(\d+)[\)\]]""").find(clean)
    if (parenMatch != null) {
        return parenMatch.groupValues[1].toIntOrNull()
    }
    val pMatch = Regex("""(?i)^p[\s_.:#]*(\d+)(?:\b|[:_-])""").find(clean)
    if (pMatch != null) {
        return pMatch.groupValues[1].toIntOrNull()
    }
    val colMatch = Regex("""(?i)^(?:col|column)[\s_.:#]*(\d+)""").find(clean)
    if (colMatch != null) {
        return colMatch.groupValues[1].toIntOrNull()
    }
    val bengaliPlaceIndexMatch = Regex("""(?i)প্লেস[\s_-]*ইনডেক্স[\s_.:#]*([০-৯\d]+)""").find(clean)
    if (bengaliPlaceIndexMatch != null) {
        val digits = bengaliPlaceIndexMatch.groupValues[1].map { if (it in '০'..'৯') '0' + (it - '০') else it }.joinToString("")
        return digits.toIntOrNull()
    }
    val bengaliMatch = Regex("""(?i)প্লেস[\s_.:#]*([০-৯\d]+)""").find(clean)
    if (bengaliMatch != null) {
        val digits = bengaliMatch.groupValues[1].map { if (it in '০'..'৯') '0' + (it - '০') else it }.joinToString("")
        return digits.toIntOrNull()
    }
    val bengaliParenMatch = Regex("""(?i)[\(\[]প্লেস[\s_-]*(?:ইনডেক্স)?[\s_.:#]*([০-৯\d]+)[\)\]]""").find(clean)
    if (bengaliParenMatch != null) {
        val digits = bengaliParenMatch.groupValues[1].map { if (it in '০'..'৯') '0' + (it - '০') else it }.joinToString("")
        return digits.toIntOrNull()
    }
    return null
}

data class CoursePlaceOption(
    val placeNumber: Int,
    val label: String
)

private fun cleanPlaceHeaderLabel(rawHeader: String, placeNum: Int): String {
    var clean = rawHeader.trim()
    if (clean.contains(":")) {
        clean = clean.substringAfter(":").trim()
    }
    clean = clean.replace(Regex("""(?i)^place[\s_-]*index[\s_.:#]*\d*[\s_.:#-]*"""), "").trim()
    clean = clean.replace(Regex("""(?i)^place[\s_.:#]*\d*[\s_.:#-]*"""), "").trim()
    clean = clean.replace(Regex("""(?i)^p[\s_.:#]*\d*[\s_.:#-]*"""), "").trim()
    clean = clean.replace(Regex("""(?i)^(?:col|column)[\s_.:#]*\d*[\s_.:#-]*"""), "").trim()
    clean = clean.replace(Regex("""(?i)\s*[\(\[]place[\s_-]*(?:index)?[\s_.:#]*\d*[\)\]]"""), "").trim()
    clean = clean.replace(Regex("""(?i)^প্লেস[\s_-]*ইনডেক্স[\s_.:#]*[০-৯\d]*[\s_.:#-]*"""), "").trim()
    clean = clean.replace(Regex("""(?i)^প্লেস[\s_.:#]*[০-৯\d]*[\s_.:#-]*"""), "").trim()
    clean = clean.replace(Regex("""(?i)\s*[\(\[]প্লেস[\s_-]*(?:ইনডেক্স)?[\s_.:#]*[০-৯\d]*[\)\]]"""), "").trim()
    clean = clean.replace("_", " ").replace(Regex("""\s+"""), " ").trim()

    if (clean.isBlank() || clean.equals("place", ignoreCase = true) || clean.equals("প্লেস", ignoreCase = true)) {
        return when (placeNum) {
            1 -> "Word"
            2 -> "Meaning"
            3 -> "Example"
            4 -> "Synonyms"
            5 -> "Extra Word"
            6 -> "Extra Meaning"
            else -> "Place $placeNum"
        }
    }
    return clean
}

/**
 * Resolves a Place index (1..6) from an Excel column header or customPlacesJson key,
 * supporting explicit `place#` markers as well as unnumbered column labels (Word, Meaning,
 * Example, Synonyms, Mnemonic, Extra Word, Extra Meaning, etc.).
 */
private fun resolvePlaceNumberFromHeaderOrKey(rawKey: String): Int? {
    val explicit = extractPlaceNumberFromLabel(rawKey)
    if (explicit != null && explicit in 1..6) return explicit

    val kLower = rawKey.lowercase().trim()
    val kClean = kLower.replace("_", "").replace(" ", "").replace("-", "")
    if (kClean.isBlank()) return null

    // Ignore administrative / metadata columns
    if (kClean in setOf("id", "group", "set", "lesson", "unit", "status", "course", "courseid", "serial", "sl", "no", "sn")) {
        return null
    }

    return when {
        kClean.startsWith("place1") || kClean == "word" || kLower == "headword" ||
            kLower == "vocabulary" || kLower == "term" || kLower == "front" || kLower == "শব্দ" -> 1

        (kClean.startsWith("place6") || kClean.contains("extrameaning") ||
            (kLower.contains("extra") && kLower.contains("meaning")) ||
            kLower.contains("explanation") || kLower.contains("ব্যাখ্যা")) -> 6

        (kClean.startsWith("place5") || kLower.contains("mnemonic") || kLower.contains("trick") ||
            kLower.contains("memory") || kLower.contains("hint") || kLower.contains("note") ||
            kClean.contains("extraword") || (kLower.contains("extra") && kLower.contains("word"))) -> 5

        (kClean.startsWith("place4") || kLower.contains("synonym") || kLower.contains("antonym") ||
            kLower.contains("similar") || kLower.contains("সমার্থক")) -> 4

        (kClean.startsWith("place3") || kLower.contains("example") || kLower.contains("sentence") ||
            kLower.contains("usage") || kLower.contains("context") || kLower.contains("উদাহরণ")) -> 3

        (kClean.startsWith("place2") || kLower.contains("meaning") || kLower.contains("definition") ||
            kLower.contains("translation") || kLower.contains("bangla") || kLower.contains("bengali") ||
            kLower.contains("অর্থ")) -> 2

        else -> null
    }
}

/**
 * Resolves only the available Place 1..6 label names for the active course from its
 * Excel column headers (`columnHeadersJson`, e.g. `place1: Word`), word `customPlacesJson`,
 * and populated entity columns (`word`, `meaning`, `example`, `synonyms`, `mnemonic`,
 * `extraWord`, `extraMeaning`) across ALL words in the course.
 */
private val resolvedCoursePlacesCache = java.util.concurrent.ConcurrentHashMap<String, List<CoursePlaceOption>>()

fun resolveAvailablePlacesForCourse(
    course: com.example.data.model.CourseEntity?,
    courseWords: List<VocabularyWordEntity>
): List<CoursePlaceOption> {
    val cacheKey = buildString {
        append(course?.id ?: "_none_")
        append('|')
        append(course?.columnHeadersJson?.hashCode() ?: 0)
        append('|')
        append(courseWords.size)
        append('|')
        append(courseWords.firstOrNull()?.id ?: "")
    }
    resolvedCoursePlacesCache[cacheKey]?.let { return it }

    val labelsByPlace = linkedMapOf<Int, String>()

    // 1. Primary source: Course Excel column headers (place#: label OR unnumbered standard headers)
    val headersJson = course?.columnHeadersJson
    if (!headersJson.isNullOrBlank()) {
        try {
            val arr = org.json.JSONArray(headersJson)
            for (i in 0 until arr.length()) {
                val rawH = arr.optString(i, "").trim()
                if (rawH.isBlank()) continue
                val placeNum = resolvePlaceNumberFromHeaderOrKey(rawH)
                if (placeNum != null && placeNum in 1..6 && !labelsByPlace.containsKey(placeNum)) {
                    labelsByPlace[placeNum] = cleanPlaceHeaderLabel(rawH, placeNum)
                }
            }
        } catch (_: Exception) {}
    }

    // 2. Secondary source: sample customPlacesJson keys across representative course words
    //    (capped at 40 JSON parses to avoid UI lag on multi-thousand-word courses)
    var jsonSamplesChecked = 0
    for (w in courseWords) {
        if (labelsByPlace.size >= 6 || jsonSamplesChecked >= 40) break
        val cpJson = w.customPlacesJson
        if (cpJson.isNullOrBlank()) continue
        jsonSamplesChecked++
        try {
            val obj = org.json.JSONObject(cpJson)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optString(k, "").trim()
                if (v.isBlank()) continue
                val resolvedPlace = resolvePlaceNumberFromHeaderOrKey(k)
                if (resolvedPlace != null && resolvedPlace in 1..6 && !labelsByPlace.containsKey(resolvedPlace)) {
                    labelsByPlace[resolvedPlace] = cleanPlaceHeaderLabel(k, resolvedPlace)
                }
            }
        } catch (_: Exception) {}
    }

    // 3. Detect populated entity columns for any place slot not yet listed
    if (courseWords.isNotEmpty() && labelsByPlace.size < 6) {
        val sampleLimit = minOf(courseWords.size, 80)
        var hasWord = false
        var hasMeaning = false
        var hasExample = false
        var hasSynonyms = false
        var hasMnemonic = false
        var hasExtraWord = false
        var hasExtraMeaning = false
        for (idx in 0 until sampleLimit) {
            val w = courseWords[idx]
            if (!hasWord && w.word.isNotBlank()) hasWord = true
            if (!hasMeaning && w.meaning.isNotBlank()) hasMeaning = true
            if (!hasExample && !w.example.isNullOrBlank()) hasExample = true
            if (!hasSynonyms && !w.synonyms.isNullOrBlank()) hasSynonyms = true
            if (!hasMnemonic && !w.mnemonic.isNullOrBlank()) hasMnemonic = true
            if (!hasExtraWord && !w.extraWord.isNullOrBlank()) hasExtraWord = true
            if (!hasExtraMeaning && !w.extraMeaning.isNullOrBlank()) hasExtraMeaning = true
        }
        if (!labelsByPlace.containsKey(1) && hasWord) labelsByPlace[1] = "Word"
        if (!labelsByPlace.containsKey(2) && hasMeaning) labelsByPlace[2] = "Meaning"
        if (!labelsByPlace.containsKey(3) && hasExample) labelsByPlace[3] = "Example"
        if (!labelsByPlace.containsKey(4) && hasSynonyms) labelsByPlace[4] = "Synonyms"
        if (!labelsByPlace.containsKey(5)) {
            if (hasMnemonic) labelsByPlace[5] = "Mnemonic"
            else if (hasExtraWord) labelsByPlace[5] = "Extra Word"
        }
        if (!labelsByPlace.containsKey(6) && hasExtraMeaning) labelsByPlace[6] = "Extra Meaning"
    }

    val result = if (labelsByPlace.isEmpty()) {
        listOf(
            CoursePlaceOption(1, "Word"),
            CoursePlaceOption(2, "Meaning")
        )
    } else {
        labelsByPlace.entries
            .sortedBy { it.key }
            .map { (num, label) -> CoursePlaceOption(num, label) }
    }
    if (resolvedCoursePlacesCache.size > 64) {
        resolvedCoursePlacesCache.clear()
    }
    resolvedCoursePlacesCache[cacheKey] = result
    return result
}

/**
 * Resolves the text values for requested Place numbers (1..6) from a [VocabularyWordEntity],
 * matching the exact Place mapping used by [FrontFaceContent] (Place 1) and [BackFaceContent] (Places 2..6).
 */
fun extractPlaceTextsForWord(word: VocabularyWordEntity, requestedPlaces: List<Int>): List<String> {
    if (requestedPlaces.isEmpty()) return emptyList()
    val placeValues = mutableMapOf<Int, MutableList<String>>()
    val seenLower = mutableSetOf<String>()

    fun addPlaceValue(placeNum: Int, rawValue: String) {
        val trimmed = rawValue.trim()
        if (trimmed.isBlank()) return
        val key = trimmed.lowercase()
        if (key in seenLower) return
        seenLower.add(key)
        placeValues.getOrPut(placeNum) { mutableListOf() }.add(trimmed)
    }

    // 1. Parse customPlacesJson first (keyed by explicit place# or recognized header alias)
    if (!word.customPlacesJson.isNullOrBlank()) {
        try {
            val json = org.json.JSONObject(word.customPlacesJson)
            val keys = json.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = json.optString(k, "").trim()
                if (v.isBlank()) continue
                val resolvedPlace = resolvePlaceNumberFromHeaderOrKey(k)
                if (resolvedPlace != null && resolvedPlace in 1..6) {
                    addPlaceValue(resolvedPlace, v)
                }
            }
        } catch (_: Exception) {}
    }

    // 2. Fallback to standard entity columns for any place slot not yet populated
    if (placeValues[1].isNullOrEmpty() && word.word.isNotBlank()) {
        addPlaceValue(1, word.word)
    }
    if (placeValues[2].isNullOrEmpty() && word.meaning.isNotBlank()) {
        addPlaceValue(2, word.meaning)
    }
    if (placeValues[3].isNullOrEmpty() && !word.example.isNullOrBlank()) {
        addPlaceValue(3, word.example)
    }
    if (placeValues[4].isNullOrEmpty() && !word.synonyms.isNullOrBlank()) {
        addPlaceValue(4, word.synonyms)
    }
    if (placeValues[5].isNullOrEmpty()) {
        if (!word.mnemonic.isNullOrBlank()) {
            addPlaceValue(5, word.mnemonic)
        } else if (!word.extraWord.isNullOrBlank()) {
            addPlaceValue(5, word.extraWord)
        }
    }
    if (placeValues[6].isNullOrEmpty() && !word.extraMeaning.isNullOrBlank()) {
        addPlaceValue(6, word.extraMeaning)
    }

    val result = mutableListOf<String>()
    requestedPlaces.forEach { placeNum ->
        placeValues[placeNum]?.let { values ->
            result.addAll(values)
        }
    }
    return result
}

/**
 * Capitalizes each word in the provided string (Title Case for each word).
 * e.g., "hello world" -> "Hello World", "eloquent speaker" -> "Eloquent Speaker"
 */
fun capitalizeEachWord(text: String): String {
    if (text.isBlank()) return text
    return text.split(Regex("(?<=\\s)|(?=\\s)"))
        .joinToString("") { token ->
            if (token.isBlank()) token
            else token.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        }
}

@Composable
private fun FrontFaceContent(
    word: VocabularyWordEntity,
    status: String,
    courseName: String = "",
    isFlipped: Boolean,
    hasFlipped: Boolean,
    flipCount: Int = 0,
    bounceY: Float,
    isFocusMode: Boolean = false,
    designConfig: FlashcardDesignConfig = FlashcardDesignConfig(),
    onSearch: () -> Unit,
    onSpeak: () -> Unit,
    onReportClick: () -> Unit = {},
    onRate: (String) -> Unit,
    onNext: () -> Unit
) {
    val context = LocalContext.current
    val palette = LocalAppPalette.current
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top Bar: Report button on top-left, course name on top-right
        TopBarSection(
            isReported = word.isReported,
            courseName = courseName,
            showSpeakButton = false,
            onReportClick = onReportClick,
            onSearch = onSearch,
            onSpeak = onSpeak
        )

        // Center Word Content
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            val (frontWord, frontLabel) = remember(word.customPlacesJson, word.word) {
                if (!word.customPlacesJson.isNullOrBlank()) {
                    try {
                        val json = org.json.JSONObject(word.customPlacesJson)
                        val keys = json.keys()
                        var p1Val: String? = null
                        var p1Key: String? = null
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val placeNum = extractPlaceNumberFromLabel(k)
                            val kClean = k.lowercase().replace("_", "").replace(" ", "").replace("-", "")
                            if (placeNum == 1 || kClean.startsWith("place1") || kClean == "word") {
                                val v = json.optString(k, "").trim()
                                if (v.isNotBlank()) {
                                    p1Val = v
                                    p1Key = k
                                    break
                                }
                            }
                        }
                        val chosenWord = p1Val ?: word.word
                        val cleanHeader = if (p1Key != null) {
                            var clean = if (p1Key.contains(":")) p1Key.substringAfter(":").trim() else p1Key.trim()
                            clean = clean.replace(Regex("""(?i)^place[\s_-]*index[\s_.:#]*\d*[\s_.:#-]*"""), "").trim()
                            clean = clean.replace(Regex("""(?i)^place[\s_.:#]*\d*[\s_.:#-]*"""), "").trim()
                            clean = clean.replace(Regex("""(?i)^p[\s_.:#]*\d*[\s_.:#-]*"""), "").trim()
                            clean = clean.replace(Regex("""(?i)^প্লেস[\s_-]*ইনডেক্স[\s_.:#]*[০-৯\d]*[\s_.:#-]*"""), "").trim()
                            clean = clean.replace(Regex("""(?i)^প্লেস[\s_.:#]*[০-৯\d]*[\s_.:#-]*"""), "").trim()
                            clean = clean.replace("_", " ").replace("-", " ").replace("and", "&", ignoreCase = true).trim()
                            if (clean.isNotBlank() && !clean.equals("place", ignoreCase = true) && !clean.equals("প্লেস", ignoreCase = true)) clean.uppercase() else "WORD"
                        } else "WORD"
                        // Capitalize each word for Place 1
                        Pair(capitalizeEachWord(chosenWord), cleanHeader)
                    } catch (_: Exception) {
                        Pair(capitalizeEachWord(word.word), "WORD")
                    }
                } else {
                    Pair(capitalizeEachWord(word.word), "WORD")
                }
            }

            Text(
                text = frontLabel,
                fontFamily = PoppinsFontFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = palette.textMuted,
                letterSpacing = 1.sp
            )

            Spacer(modifier = Modifier.height(10.dp))

            // The color of place1 word matches its selected status category color
            val wordColor = getWordStatusColor(status, palette.isDark)

            val wordLen = frontWord.length
            val scale = designConfig.place1MaxFontSize.toFloat() / 30f
            val baseSize = when {
                wordLen <= 6 -> if (isFocusMode) 38.sp else 34.sp
                wordLen <= 10 -> if (isFocusMode) 32.sp else 28.sp
                wordLen <= 14 -> if (isFocusMode) 26.sp else 23.sp
                wordLen <= 18 -> if (isFocusMode) 22.sp else 20.sp
                wordLen <= 24 -> if (isFocusMode) 19.sp else 17.sp
                else -> if (isFocusMode) 16.sp else 15.sp
            }
            val dynamicFontSize = (baseSize.value * scale).coerceIn(14f, 44f).sp
            val dynamicLineHeight = (dynamicFontSize.value * 1.25f).sp

            val cardFontFamily = when (designConfig.fontFamilyType) {
                "serif" -> FontFamily.Serif
                "monospace" -> FontFamily.Monospace
                "sans" -> FontFamily.SansSerif
                else -> selectFontForText(frontWord)
            }
            val cardTextAlign = if (designConfig.textAlignment == "start") TextAlign.Start else TextAlign.Center

            // Place 1 Word (Rendered with LatexMathText to support math and formulas)
            LatexMathText(
                text = frontWord,
                fontFamily = cardFontFamily,
                fontSize = dynamicFontSize,
                fontWeight = FontWeight.ExtraBold,
                color = wordColor,
                textAlign = cardTextAlign,
                lineHeight = dynamicLineHeight,
                maxLines = 4,
                softWrap = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
            )

            Spacer(modifier = Modifier.height(18.dp))

            // Action Buttons: Google Search (icon only, searches "{word} meaning") and Pronounce Button side by side (compact size)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.testTag("front_action_buttons_row")
            ) {
                // Google Search Button: Compact icon only, no text on the button, searches "{word} meaning" on click
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(if (palette.isDark) Color(0xFF1E293B) else Color(0xFFF1F5F9))
                        .border(1.dp, if (palette.isDark) Color(0xFF334155) else Color(0xFFCBD5E1), CircleShape)
                        .clickable {
                            val query = "${word.word} meaning"
                            try {
                                val url = "https://www.google.com/search?q=" + Uri.encode(query)
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                context.startActivity(intent)
                            } catch (_: Exception) {}
                        }
                        .testTag("google_search_button"),
                    contentAlignment = Alignment.Center
                ) {
                    GoogleGVectorIcon(modifier = Modifier.size(12.dp))
                }

                // Pronounce Button: Compact size next to Google button
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(if (palette.isDark) Color(0xFF312E81) else IndigoLight)
                        .border(1.dp, if (palette.isDark) Color(0xFF4338CA) else Color(0xFFC7D2FE), CircleShape)
                        .clickable { onSpeak() }
                        .testTag("front_pronounce_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = "Speak word",
                        tint = if (palette.isDark) Color(0xFFA5B4FC) else IndigoPrimary,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }

            // Click to Flip hint shown only for first 3 app launches/flips
            if (flipCount < 3) {
                AnimatedVisibility(
                    visible = !isFlipped && !hasFlipped,
                    enter = fadeIn() + scaleIn(),
                    exit = fadeOut() + scaleOut()
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 14.dp)
                            .offset(y = bounceY.dp)
                            .clip(CircleShape)
                            .background(if (palette.isDark) Color(0xFF312E81) else IndigoLight)
                            .border(1.dp, if (palette.isDark) Color(0xFF4338CA) else Color(0xFFC7D2FE), CircleShape)
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.TouchApp,
                                contentDescription = null,
                                tint = if (palette.isDark) Color(0xFFA5B4FC) else IndigoPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Click to Flip",
                                fontFamily = PoppinsFontFamily,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (palette.isDark) Color(0xFFA5B4FC) else IndigoPrimary
                            )
                        }
                    }
                }
            }
        }

        // Response Rating Buttons Footer
        RatingFooter(
            status = status,
            isFocusMode = isFocusMode,
            onRate = onRate,
            onNext = onNext
        )
    }
}

private data class BackCardDetail(
    val placeNum: Int,
    val label: String,
    val value: String,
    val isPrimaryMeaning: Boolean
)

@Composable
private fun BackFaceContent(
    word: VocabularyWordEntity,
    status: String,
    courseName: String = "",
    isFocusMode: Boolean = false,
    designConfig: FlashcardDesignConfig = FlashcardDesignConfig(),
    onSearch: () -> Unit,
    onSpeak: () -> Unit,
    onReportClick: () -> Unit = {},
    onRate: (String) -> Unit,
    onNext: () -> Unit
) {
    val palette = LocalAppPalette.current
    val customPlacesList: List<Pair<String, String>> = remember(word.customPlacesJson) {
        if (!word.customPlacesJson.isNullOrBlank()) {
            try {
                val json = org.json.JSONObject(word.customPlacesJson)
                val list = mutableListOf<Triple<Int, String, String>>()
                val keys = json.keys()
                var fallbackOrder = 100
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = json.optString(k, "").trim()
                    if (v.isNotBlank()) {
                        val placeNum = extractPlaceNumberFromLabel(k) ?: fallbackOrder++
                        list.add(Triple(placeNum, k, v))
                    }
                }
                list.sortBy { it.first }
                list.map { it.second to it.third }
            } catch (_: Exception) {
                emptyList()
            }
        } else {
            emptyList()
        }
    }

    val wordColor = getWordStatusColor(status, palette.isDark)

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top Bar: Report button on top-left, course name and speak button on top-right
        TopBarSection(
            isReported = word.isReported,
            courseName = courseName,
            onReportClick = onReportClick,
            onSearch = onSearch,
            onSpeak = onSpeak
        )

        // Center Details Section: Displays ALL columns from custom places and all word data
        val backDetailsList = remember(customPlacesList, word) {
            val list = mutableListOf<BackCardDetail>()
            val seenValues = mutableSetOf<String>()
            val wordTrimmed = word.word.trim()
            val frontNormalized = wordTrimmed.filter { it.isLetterOrDigit() }.lowercase()

            // 1. Incorporate custom places from customPlacesJson (excluding Place 1 / primary front word)
            customPlacesList.forEach { (label, value) ->
                val vTrimmed = value.trim()
                if (vTrimmed.isBlank()) return@forEach

                val placeNum = extractPlaceNumberFromLabel(label)
                val labelLower = label.lowercase().trim()
                val labelClean = labelLower.replace("_", "").replace(" ", "").replace("-", "")

                // Place 1 is exclusively shown on the front face
                val isPlace1 = placeNum == 1 ||
                        labelClean.startsWith("place1") ||
                        labelLower.contains("place 1") ||
                        labelLower.contains("place1") ||
                        labelLower.contains("place_1") ||
                        labelLower.contains("(place 1)") ||
                        (placeNum == null && (labelLower == "word" || labelLower == "headword" || labelLower == "vocabulary") &&
                                (vTrimmed.equals(wordTrimmed, ignoreCase = true) || vTrimmed.filter { it.isLetterOrDigit() }.lowercase() == frontNormalized))

                if (isPlace1) return@forEach

                var cleaned = label.trim()
                if (cleaned.contains(":")) cleaned = cleaned.substringAfter(":").trim()
                cleaned = cleaned.replace(Regex("""(?i)^place[\s_-]*index[\s_.:#]*\d*[\s_.:#-]*"""), "").trim()
                cleaned = cleaned.replace(Regex("""(?i)^place[\s_.:#]*\d*[\s_.:#-]*"""), "").trim()
                cleaned = cleaned.replace(Regex("""(?i)^p[\s_.:#]*\d*[\s_.:#-]*"""), "").trim()
                cleaned = cleaned.replace(Regex("""(?i)\s*[\(\[]place[\s_-]*(?:index)?[\s_.:#]*\d*[\)\]]"""), "").trim()
                cleaned = cleaned.replace(Regex("""(?i)^প্লেস[\s_-]*ইনডেক্স[\s_.:#]*[০-৯\d]*[\s_.:#-]*"""), "").trim()
                cleaned = cleaned.replace(Regex("""(?i)^প্লেস[\s_.:#]*[০-৯\d]*[\s_.:#-]*"""), "").trim()
                cleaned = cleaned.replace(Regex("""(?i)\s*[\(\[]প্লেস[\s_-]*(?:ইনডেক্স)?[\s_.:#]*[০-৯\d]*[\)\]]"""), "").trim()

                val isMeaningVal = word.meaning.isNotBlank() && vTrimmed.equals(word.meaning.trim(), ignoreCase = true)
                val isPlace2 = (placeNum == 2) || isMeaningVal ||
                        labelClean.startsWith("place2") ||
                        labelLower.contains("place 2") ||
                        labelLower.contains("place2") ||
                        labelLower.contains("meaning") ||
                        labelLower.contains("definition") ||
                        labelLower.contains("translation") ||
                        labelLower.contains("bangla") ||
                        labelLower.contains("bengali") ||
                        labelLower.contains("অর্থ")

                val displayLabel = if (cleaned.isNotBlank()) {
                    cleaned
                } else if (placeNum != null) {
                    "Place $placeNum"
                } else {
                    label.trim()
                }

                val effectivePlace = placeNum ?: if (isPlace2) 2 else 99
                val finalVal = if (effectivePlace == 2 || effectivePlace == 3) {
                    capitalizeEachWord(vTrimmed)
                } else {
                    vTrimmed
                }
                list.add(BackCardDetail(effectivePlace, displayLabel, finalVal, isPlace2))
                seenValues.add(vTrimmed.lowercase())
            }

            // 2. Also incorporate any entity columns (meaning, example, extraWord, synonyms, extraMeaning, mnemonic)
            // if their content was not already present in customPlacesList
            if (word.meaning.isNotBlank() && !seenValues.contains(word.meaning.trim().lowercase())) {
                list.add(BackCardDetail(2, "Meaning", capitalizeEachWord(word.meaning.trim()), true))
                seenValues.add(word.meaning.trim().lowercase())
            }
            if (!word.example.isNullOrBlank() && !seenValues.contains(word.example.trim().lowercase())) {
                list.add(BackCardDetail(3, "Example Sentence", capitalizeEachWord(word.example.trim()), false))
                seenValues.add(word.example.trim().lowercase())
            }
            if (!word.synonyms.isNullOrBlank() && !seenValues.contains(word.synonyms.trim().lowercase())) {
                list.add(BackCardDetail(4, "Synonyms", word.synonyms.trim(), false))
                seenValues.add(word.synonyms.trim().lowercase())
            }
            if (!word.extraWord.isNullOrBlank() && !seenValues.contains(word.extraWord.trim().lowercase())) {
                list.add(BackCardDetail(5, "Derivative / Forms", word.extraWord.trim(), false))
                seenValues.add(word.extraWord.trim().lowercase())
            }
            if (!word.extraMeaning.isNullOrBlank() && !seenValues.contains(word.extraMeaning.trim().lowercase())) {
                list.add(BackCardDetail(6, "Extra Meaning", word.extraMeaning.trim(), false))
                seenValues.add(word.extraMeaning.trim().lowercase())
            }
            if (!word.mnemonic.isNullOrBlank() && !seenValues.contains(word.mnemonic.trim().lowercase())) {
                list.add(BackCardDetail(7, "Mnemonic / Trick", word.mnemonic.trim(), false))
                seenValues.add(word.mnemonic.trim().lowercase())
            }

            // 3. Sort strictly by placeNum ascending
            list.sortBy { it.placeNum }

            // If none is marked as primary meaning and list is not empty, mark the first item
            if (list.none { it.isPrimaryMeaning } && list.isNotEmpty()) {
                val first = list.removeAt(0)
                list.add(0, first.copy(isPrimaryMeaning = true))
            }

            list
        }

        // Center Details Section (Scrollable so ALL columns are completely visible)
        val scrollState = rememberScrollState()
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(vertical = 4.dp, horizontal = 2.dp)
                .verticalScroll(scrollState),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)
        ) {
            if (backDetailsList.isNotEmpty()) {
                backDetailsList.forEach { detail ->
                    val isBengali = isBengaliText(detail.value)
                    val font = selectFontForText(detail.value)
                    val isMeaning = detail.isPrimaryMeaning

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                    ) {
                        Text(
                            text = detail.label.uppercase(),
                            fontFamily = PoppinsFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = SlateLight,
                            letterSpacing = 1.sp
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        val detailFontSize = if (isMeaning) {
                            designConfig.place2MaxFontSize.sp
                        } else if (detail.placeNum == 3) {
                            designConfig.place3MaxFontSize.sp
                        } else if (isBengali) {
                            (designConfig.place3MaxFontSize * 0.95f).sp
                        } else {
                            (designConfig.place3MaxFontSize * 0.90f).sp
                        }

                        val cardFontFamily = when (designConfig.fontFamilyType) {
                            "serif" -> FontFamily.Serif
                            "monospace" -> FontFamily.Monospace
                            "sans" -> FontFamily.SansSerif
                            else -> font
                        }
                        val cardTextAlign = if (designConfig.textAlignment == "start") TextAlign.Start else TextAlign.Center

                        LatexMathText(
                            text = detail.value,
                            fontFamily = cardFontFamily,
                            fontSize = detailFontSize,
                            fontWeight = if (isMeaning) FontWeight.ExtraBold else FontWeight.Medium,
                            color = if (isMeaning) EmeraldSuccess else SlateText,
                            textAlign = cardTextAlign,
                            lineHeight = (detailFontSize.value * 1.35f).sp,
                            highlightWord = if (!isMeaning) word.word else null,
                            highlightColor = if (!isMeaning) Color(0xFFDC2626) else null
                        )
                    }
                }
            } else {
                Text(
                    text = "No additional details available",
                    fontFamily = PoppinsFontFamily,
                    fontSize = 13.sp,
                    color = SlateLight
                )
            }
        }

        // Response Rating Buttons Footer
        RatingFooter(
            status = status,
            isFocusMode = isFocusMode,
            onRate = onRate,
            onNext = onNext
        )
    }
}

@Composable
private fun TopBarSection(
    isReported: Boolean = false,
    courseName: String = "",
    showSpeakButton: Boolean = true,
    onReportClick: () -> Unit = {},
    onSearch: () -> Unit,
    onSpeak: () -> Unit
) {
    val palette = LocalAppPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Report Button (Replaces group name in top-left corner)
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(if (isReported) (if (palette.isDark) Color(0xFF4C1D24) else RoseLight) else (if (palette.isDark) Color(0xFF1E293B) else Color(0xFFF1F5F9)))
                .border(
                    1.dp,
                    if (isReported) RoseError else (if (palette.isDark) Color(0xFF334155) else Color(0xFFCBD5E1)),
                    CircleShape
                )
                .clickable { onReportClick() }
                .testTag("topbar_report_button"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Flag,
                contentDescription = if (isReported) "Reported word" else "Report word",
                tint = if (isReported) RoseError else palette.textMuted,
                modifier = Modifier.size(19.dp)
            )
        }

        // Actions (Top-right corner)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showSpeakButton) {
                // Speak Word Button
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(IndigoLight)
                        .clickable { onSpeak() }
                        .testTag("topbar_speak_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = "Speak word",
                        tint = IndigoPrimary,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun GoogleGVectorIcon(modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier = modifier) {
        val sizePx = size.minDimension
        val stroke = sizePx * 0.22f
        val radius = (sizePx - stroke) / 2f
        val centerPt = androidx.compose.ui.geometry.Offset(sizePx / 2f, sizePx / 2f)
        val arcRect = androidx.compose.ui.geometry.Rect(
            centerPt.x - radius, centerPt.y - radius,
            centerPt.x + radius, centerPt.y + radius
        )

        // Blue horizontal bar
        drawLine(
            color = Color(0xFF4285F4),
            start = centerPt,
            end = androidx.compose.ui.geometry.Offset(centerPt.x + radius, centerPt.y),
            strokeWidth = stroke,
            cap = androidx.compose.ui.graphics.StrokeCap.Square
        )

        // Blue right arc
        drawArc(
            color = Color(0xFF4285F4),
            startAngle = 0f,
            sweepAngle = 45f,
            useCenter = false,
            topLeft = arcRect.topLeft,
            size = arcRect.size,
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke)
        )

        // Green bottom arc
        drawArc(
            color = Color(0xFF34A853),
            startAngle = 45f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = arcRect.topLeft,
            size = arcRect.size,
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke)
        )

        // Yellow left arc
        drawArc(
            color = Color(0xFFFBBC05),
            startAngle = 135f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = arcRect.topLeft,
            size = arcRect.size,
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke)
        )

        // Red top arc
        drawArc(
            color = Color(0xFFEA4335),
            startAngle = 225f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = arcRect.topLeft,
            size = arcRect.size,
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke)
        )
    }
}

@Composable
private fun RatingFooter(
    status: String,
    isFocusMode: Boolean = false,
    onRate: (String) -> Unit,
    onNext: () -> Unit
) {
    val palette = LocalAppPalette.current
    val normStatus = normalizeWordStatus(status)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = if (isFocusMode) 16.dp else 10.dp, bottom = if (isFocusMode) 8.dp else 0.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(palette.cardBorder)
        )

        Spacer(modifier = Modifier.height(if (isFocusMode) 16.dp else 12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val inactiveBorder = if (palette.isDark) palette.border else palette.cardBorder

            // Don't Know Button
            MinimalStatusIconButton(
                icon = Icons.Default.Cancel,
                contentDescription = "Don't know",
                brandColor = RoseError,
                isSelected = normStatus == "dont_know",
                onClick = { onRate("dont_know") },
                height = 48.dp,
                iconSize = 22.dp,
                unselectedContainerColor = palette.surface,
                unselectedBorderColor = inactiveBorder,
                modifier = Modifier
                    .weight(1f)
                    .testTag("flashcard_rate_dont_know")
            )

            // Confusion Button
            MinimalStatusIconButton(
                icon = Icons.Default.Psychology,
                contentDescription = "Confusion",
                brandColor = AmberWarning,
                isSelected = normStatus == "confusion",
                onClick = { onRate("confusion") },
                height = 48.dp,
                iconSize = 22.dp,
                unselectedContainerColor = palette.surface,
                unselectedBorderColor = inactiveBorder,
                modifier = Modifier
                    .weight(1f)
                    .testTag("flashcard_rate_confusion")
            )

            // Almost Learned Button
            MinimalStatusIconButton(
                icon = Icons.AutoMirrored.Filled.TrendingUp,
                contentDescription = "Almost learned",
                brandColor = TealAlmost,
                isSelected = normStatus == "almost_learned",
                onClick = { onRate("almost_learned") },
                height = 48.dp,
                iconSize = 22.dp,
                unselectedContainerColor = palette.surface,
                unselectedBorderColor = inactiveBorder,
                modifier = Modifier
                    .weight(1f)
                    .testTag("flashcard_rate_almost_learned")
            )

            // Know Button
            MinimalStatusIconButton(
                icon = Icons.Default.CheckCircle,
                contentDescription = "Know",
                brandColor = EmeraldSuccess,
                isSelected = normStatus == "know",
                onClick = { onRate("know") },
                height = 48.dp,
                iconSize = 22.dp,
                unselectedContainerColor = palette.surface,
                unselectedBorderColor = inactiveBorder,
                modifier = Modifier
                    .weight(1f)
                    .testTag("flashcard_rate_know")
            )
        }
    }
}

/**
 * Highlights any occurrence of targetWord in valText in red font
 */
fun formatLineWithRedWord(valText: String, targetWord: String): AnnotatedString {
    if (valText.isBlank()) return AnnotatedString("")
    if (targetWord.isBlank()) return AnnotatedString(valText)

    return buildAnnotatedString {
        val lowerVal = valText.lowercase()
        val lowerTarget = targetWord.lowercase()

        var cursor = 0
        while (cursor < valText.length) {
            val matchIndex = lowerVal.indexOf(lowerTarget, cursor)
            if (matchIndex == -1) {
                append(valText.substring(cursor))
                break
            }

            if (matchIndex > cursor) {
                append(valText.substring(cursor, matchIndex))
            }

            val endMatch = matchIndex + targetWord.length
            pushStyle(
                SpanStyle(
                    color = RoseError, // exact don't know tag color
                    fontWeight = FontWeight.Bold
                )
            )
            append(valText.substring(matchIndex, endMatch))
            pop()

            cursor = endMatch
        }
    }
}
