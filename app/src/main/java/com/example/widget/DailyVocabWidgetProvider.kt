package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.data.local.AppDatabase
import kotlinx.coroutines.*

data class WidgetSurfacePalette(
    val isDark: Boolean,
    val surfaceDrawableRes: Int,
    val controlBgRes: Int,
    val titleColor: Int,
    val bodyColor: Int,
    val mutedColor: Int,
    val placeholderColor: Int,
    val chevronTint: Int,
    val dividerColor: Int
)

class DailyVocabWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        if (appWidgetIds.isEmpty()) return
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        widgetScope.launch {
            try {
                startFrequentTickerSuspend(appContext)
                for (appWidgetId in appWidgetIds) {
                    updateAppWidgetSuspend(appContext, appWidgetManager, appWidgetId)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        widgetScope.launch {
            try {
                updateAppWidgetSuspend(appContext, appWidgetManager, appWidgetId)
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        startFrequentTicker(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        stopFrequentTicker()
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action
        val isStandardWidgetBroadcast = action == AppWidgetManager.ACTION_APPWIDGET_UPDATE ||
            action == AppWidgetManager.ACTION_APPWIDGET_ENABLED ||
            action == AppWidgetManager.ACTION_APPWIDGET_DISABLED ||
            action == AppWidgetManager.ACTION_APPWIDGET_DELETED ||
            action == AppWidgetManager.ACTION_APPWIDGET_OPTIONS_CHANGED
        if (isStandardWidgetBroadcast) {
            if (action == AppWidgetManager.ACTION_APPWIDGET_ENABLED ||
                action == AppWidgetManager.ACTION_APPWIDGET_UPDATE
            ) {
                startFrequentTicker(context)
            }
            return
        }
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        widgetScope.launch {
            try {
                when (action) {
                    ACTION_NEXT_WORD -> {
                        updateAllWidgetsSuspend(appContext, direction = 1)
                    }
                    ACTION_PREV_WORD -> {
                        updateAllWidgetsSuspend(appContext, direction = -1)
                    }
                    ACTION_REVEAL_MEANING -> {
                        updateAllWidgetsSuspend(appContext, direction = 0, forceRevealMeaning = true)
                    }
                    else -> {
                        updateAllWidgetsSuspend(appContext)
                    }
                }
                startFrequentTickerSuspend(appContext)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_NEXT_WORD = "com.example.widget.ACTION_NEXT_WORD"
        const val ACTION_PREV_WORD = "com.example.widget.ACTION_PREV_WORD"
        const val ACTION_REVEAL_MEANING = "com.example.widget.ACTION_REVEAL_MEANING"
        const val PREFS_NAME = "widget_prefs"
        const val KEY_WIDGET_COURSE_ID = "widget_course_id"
        const val KEY_WIDGET_COURSE_IDS = "widget_course_ids"
        const val KEY_WIDGET_TAG_FILTER = "widget_tag_filter"
        const val KEY_WIDGET_SIZE = "widget_size"
        const val KEY_WIDGET_FONT_SIZE = "widget_font_size"
        const val KEY_ROTATE_10S = "widget_rotate_10s"
        const val KEY_ROTATE_ON_HOME_RETURN = "widget_rotate_on_home_return"
        const val KEY_LAST_SHOWN_WORD_ID = "last_widget_word_id"
        const val KEY_PLACE2_DELAY_SECONDS = "widget_place2_delay_seconds"
        const val KEY_WIDGET_THEME = "widget_theme" // "auto", "light", "warm", "dark"

        private var place2Job: Job? = null

        fun getWidgetTheme(context: Context): String {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return prefs.getString(KEY_WIDGET_THEME, "auto") ?: "auto"
        }

        fun saveWidgetTheme(context: Context, theme: String) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_WIDGET_THEME, theme)
                .apply()
        }

        fun resolveSurfacePalette(context: Context): WidgetSurfacePalette {
            return resolveSurfacePaletteForTheme(context, getWidgetTheme(context))
        }

        fun resolveSurfacePaletteForTheme(context: Context, themePref: String): WidgetSurfacePalette {
            val systemDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            val effective = when (themePref) {
                "light", "warm", "dark" -> themePref
                else -> if (systemDark) "dark" else "light"
            }
            return when (effective) {
                "dark" -> WidgetSurfacePalette(
                    isDark = true,
                    surfaceDrawableRes = R.drawable.widget_surface_dark,
                    controlBgRes = R.drawable.widget_control_circle_dark,
                    titleColor = Color.parseColor("#F5F5F7"),
                    bodyColor = Color.parseColor("#D1D1D6"),
                    mutedColor = Color.parseColor("#8E8E93"),
                    placeholderColor = Color.parseColor("#636366"),
                    chevronTint = Color.parseColor("#AEAEB2"),
                    dividerColor = Color.parseColor("#1CFFFFFF")
                )
                "warm" -> WidgetSurfacePalette(
                    isDark = false,
                    surfaceDrawableRes = R.drawable.widget_surface_warm,
                    controlBgRes = R.drawable.widget_control_circle_light,
                    titleColor = Color.parseColor("#1F1B18"),
                    bodyColor = Color.parseColor("#443E38"),
                    mutedColor = Color.parseColor("#8B837A"),
                    placeholderColor = Color.parseColor("#B0A89F"),
                    chevronTint = Color.parseColor("#6D655C"),
                    dividerColor = Color.parseColor("#143F3B36")
                )
                else -> WidgetSurfacePalette(
                    isDark = false,
                    surfaceDrawableRes = R.drawable.widget_surface_light,
                    controlBgRes = R.drawable.widget_control_circle_light,
                    titleColor = Color.parseColor("#1C1C1E"),
                    bodyColor = Color.parseColor("#3A3A3C"),
                    mutedColor = Color.parseColor("#8E8E93"),
                    placeholderColor = Color.parseColor("#AEAEB2"),
                    chevronTint = Color.parseColor("#636366"),
                    dividerColor = Color.parseColor("#12000000")
                )
            }
        }

        fun getSelectedCourseIds(context: Context): Set<String> {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val raw = prefs.getString(KEY_WIDGET_COURSE_IDS, null)
            return when {
                raw != null -> {
                    if (raw.isBlank() || raw == "all") emptySet()
                    else raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                }
                else -> {
                    val legacy = prefs.getString(KEY_WIDGET_COURSE_ID, "all") ?: "all"
                    if (legacy == "all" || legacy.isBlank()) emptySet() else setOf(legacy)
                }
            }
        }

        fun saveSelectedCourseIds(context: Context, courseIds: Set<String>) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val joined = if (courseIds.isEmpty()) "all" else courseIds.joinToString(",")
            val single = if (courseIds.size == 1) courseIds.first() else if (courseIds.isEmpty()) "all" else courseIds.first()
            prefs.edit()
                .putString(KEY_WIDGET_COURSE_IDS, joined)
                .putString(KEY_WIDGET_COURSE_ID, single)
                .apply()
        }

        fun getSelectedTagFilters(context: Context): Set<String> {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val raw = prefs.getString(KEY_WIDGET_TAG_FILTER, "all") ?: "all"
            if (raw == "all" || raw.isBlank()) return emptySet()
            return raw.split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        }

        fun saveSelectedTagFilters(context: Context, tags: Set<String>) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val value = if (tags.isEmpty()) "all" else tags.joinToString(",")
            prefs.edit().putString(KEY_WIDGET_TAG_FILTER, value).apply()
        }

        private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private var tickerJob: Job? = null

        private fun hasPinnedWidgets(appContext: Context): Boolean {
            return try {
                val mgr = AppWidgetManager.getInstance(appContext) ?: return false
                val thisWidget = ComponentName(appContext, DailyVocabWidgetProvider::class.java)
                val ids = mgr.getAppWidgetIds(thisWidget)
                ids != null && ids.isNotEmpty()
            } catch (_: Exception) {
                false
            }
        }

        fun startFrequentTicker(context: Context) {
            val appContext = context.applicationContext
            widgetScope.launch {
                startFrequentTickerSuspend(appContext)
            }
        }

        @Synchronized
        private fun startFrequentTickerSuspend(appContext: Context) {
            if (tickerJob?.isActive == true) return
            if (!hasPinnedWidgets(appContext)) return
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (!prefs.getBoolean(KEY_ROTATE_10S, true)) return
            tickerJob = widgetScope.launch {
                while (isActive) {
                    delay(10_000L) // 10 seconds frequency
                    if (!hasPinnedWidgets(appContext)) {
                        tickerJob = null
                        break
                    }
                    val currentPrefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    val is10sEnabled = currentPrefs.getBoolean(KEY_ROTATE_10S, true)
                    if (is10sEnabled) {
                        try {
                            updateAllWidgetsSuspend(appContext, direction = 1)
                        } catch (_: Exception) {}
                    }
                }
            }
        }

        @Synchronized
        fun stopFrequentTicker() {
            tickerJob?.cancel()
            tickerJob = null
        }

        fun updateAllWidgets(
            context: Context,
            direction: Int = 0,
            forceRevealMeaning: Boolean = false
        ) {
            val appContext = context.applicationContext
            widgetScope.launch {
                updateAllWidgetsSuspend(appContext, direction, forceRevealMeaning)
            }
        }

        private suspend fun updateAllWidgetsSuspend(
            context: Context,
            direction: Int = 0,
            forceRevealMeaning: Boolean = false
        ) {
            try {
                val appWidgetManager = AppWidgetManager.getInstance(context) ?: return
                val thisWidget = ComponentName(context, DailyVocabWidgetProvider::class.java)
                val allWidgetIds = appWidgetManager.getAppWidgetIds(thisWidget) ?: return
                if (allWidgetIds.isEmpty()) return
                for (widgetId in allWidgetIds) {
                    updateAppWidgetSuspend(context, appWidgetManager, widgetId, direction, forceRevealMeaning)
                }

                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val delaySec = prefs.getFloat(KEY_PLACE2_DELAY_SECONDS, 1.0f)
                if (!forceRevealMeaning && delaySec > 0f) {
                    place2Job?.cancel()
                    place2Job = widgetScope.launch {
                        delay((delaySec * 1000).toLong())
                        try {
                            val mgr = AppWidgetManager.getInstance(context) ?: return@launch
                            val ids = mgr.getAppWidgetIds(thisWidget) ?: return@launch
                            if (ids.isEmpty()) return@launch
                            for (wid in ids) {
                                updateAppWidgetSuspend(context, mgr, wid, direction = 0, forceRevealMeaning = true)
                            }
                        } catch (_: Exception) {}
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("DailyVocabWidget", "Error updating all widgets", e)
            }
        }

        fun getWordStatusColorInt(rawStatus: String?): Int {
            val normalized = com.example.ui.theme.normalizeWordStatus(rawStatus)
            return when (normalized) {
                "know" -> Color.parseColor("#34C759") // Calm Apple Green
                "almost_learned" -> Color.parseColor("#0EA5E9") // Calm Apple Cyan/Sky
                "dont_know" -> Color.parseColor("#FF453A") // Calm Apple Coral Red
                "confusion" -> Color.parseColor("#FF9F0A") // Calm Apple Amber
                else -> Color.parseColor("#8E8E93") // Quiet Apple Neutral Gray
            }
        }

        private fun extractPlace1AndPlace2(word: com.example.data.model.VocabularyWordEntity?): Pair<String, String> {
            if (word == null) {
                return Pair("Ephemeral", "Lasting for a very short time; fleeting or transient.")
            }
            var place1Val: String? = null
            var place2Val: String? = null

            if (!word.customPlacesJson.isNullOrBlank()) {
                try {
                    val json = org.json.JSONObject(word.customPlacesJson)
                    val keys = json.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = json.optString(k, "").trim()
                        if (v.isNotBlank()) {
                            val placeNum = com.example.ui.components.extractPlaceNumberFromLabel(k)
                            val kClean = k.lowercase().replace("_", "").replace(" ", "").replace("-", "")
                            if (place1Val == null && (placeNum == 1 || kClean.startsWith("place1") || kClean == "word")) {
                                place1Val = v
                            } else if (place2Val == null && (placeNum == 2 || kClean.startsWith("place2") || kClean == "meaning" || kClean == "definition")) {
                                place2Val = v
                            }
                        }
                    }
                } catch (_: Exception) {}
            }

            val finalP1 = place1Val ?: word.word.ifBlank { "Ephemeral" }
            val finalP2 = place2Val ?: word.meaning.ifBlank { "Lasting for a very short time; fleeting or transient." }

            return Pair(
                com.example.ui.components.capitalizeEachWord(finalP1),
                com.example.ui.components.capitalizeEachWord(finalP2)
            )
        }

        data class ResponsiveWidgetConfig(
            val titleSp: Float,
            val meaningSp: Float,
            val exampleSp: Float,
            val courseSp: Float,
            val badgeSp: Float,
            val nextSp: Float,
            val hPadDp: Int,
            val vPadDp: Int,
            val headerBottomPadDp: Int,
            val meaningTopPadDp: Int,
            val exampleTopPadDp: Int,
            val maxTitleLines: Int,
            val maxMeaningLines: Int,
            val maxExampleLines: Int,
            val showExample: Boolean
        )

        private fun calculateResponsiveConfig(
            widthDp: Int,
            heightDp: Int,
            prefWidgetSize: String
        ): ResponsiveWidgetConfig {
            var effW = if (widthDp > 0) widthDp else 240
            var effH = if (heightDp > 0) heightDp else 130

            if (prefWidgetSize == "large") {
                effW = maxOf(effW, 300)
                effH = maxOf(effH, 200)
            } else if (prefWidgetSize == "compact") {
                effW = minOf(effW, 180)
                effH = minOf(effH, 90)
            }

            return when {
                // Jumbo / Full-Screen / Large Tablet / 4x4+ (effH >= 240 && effW >= 240)
                effH >= 240 && effW >= 240 -> ResponsiveWidgetConfig(
                    titleSp = 36f,
                    meaningSp = 20f,
                    exampleSp = 16.5f,
                    courseSp = 14f,
                    badgeSp = 12f,
                    nextSp = 14f,
                    hPadDp = 18,
                    vPadDp = 16,
                    headerBottomPadDp = 8,
                    meaningTopPadDp = 8,
                    exampleTopPadDp = 6,
                    maxTitleLines = 2,
                    maxMeaningLines = 6,
                    maxExampleLines = 3,
                    showExample = true
                )
                // Extra Large / 4x3 / 3x3 / Tall (effH >= 170 || (effH >= 140 && effW >= 280))
                effH >= 170 || (effH >= 140 && effW >= 280) -> ResponsiveWidgetConfig(
                    titleSp = 28f,
                    meaningSp = 17f,
                    exampleSp = 14.5f,
                    courseSp = 12.5f,
                    badgeSp = 11f,
                    nextSp = 12.5f,
                    hPadDp = 15,
                    vPadDp = 12,
                    headerBottomPadDp = 6,
                    meaningTopPadDp = 6,
                    exampleTopPadDp = 5,
                    maxTitleLines = 2,
                    maxMeaningLines = 4,
                    maxExampleLines = 3,
                    showExample = true
                )
                // Wide / Medium (e.g. 4x2 or 3x2) (effW >= 220 && effH >= 100)
                effW >= 220 && effH >= 100 -> ResponsiveWidgetConfig(
                    titleSp = 23f,
                    meaningSp = 15f,
                    exampleSp = 12.5f,
                    courseSp = 11f,
                    badgeSp = 10f,
                    nextSp = 11.5f,
                    hPadDp = 13,
                    vPadDp = 9,
                    headerBottomPadDp = 4,
                    meaningTopPadDp = 4,
                    exampleTopPadDp = 3,
                    maxTitleLines = 2,
                    maxMeaningLines = 3,
                    maxExampleLines = 2,
                    showExample = true
                )
                // Standard 2x2 / 3x1 (effH >= 85)
                effH >= 85 -> ResponsiveWidgetConfig(
                    titleSp = 20f,
                    meaningSp = 13.5f,
                    exampleSp = 11.5f,
                    courseSp = 10f,
                    badgeSp = 9f,
                    nextSp = 10.5f,
                    hPadDp = 11,
                    vPadDp = 8,
                    headerBottomPadDp = 3,
                    meaningTopPadDp = 3,
                    exampleTopPadDp = 2,
                    maxTitleLines = 2,
                    maxMeaningLines = 3,
                    maxExampleLines = 1,
                    showExample = true
                )
                // Very Compact 2x1
                else -> ResponsiveWidgetConfig(
                    titleSp = 17f,
                    meaningSp = 12f,
                    exampleSp = 10.5f,
                    courseSp = 9.5f,
                    badgeSp = 8.5f,
                    nextSp = 9.5f,
                    hPadDp = 9,
                    vPadDp = 6,
                    headerBottomPadDp = 2,
                    meaningTopPadDp = 2,
                    exampleTopPadDp = 2,
                    maxTitleLines = 1,
                    maxMeaningLines = 2,
                    maxExampleLines = 1,
                    showExample = false
                )
            }
        }

        private fun applyResponsiveStyling(
            context: Context,
            views: RemoteViews,
            config: ResponsiveWidgetConfig,
            prefFontSize: String
        ) {
            val fontFactor = when (prefFontSize) {
                "small" -> 0.85f
                "large" -> 1.25f
                "extra_large", "huge" -> 1.5f
                else -> 1.0f
            }

            val finalTitleSp = config.titleSp * fontFactor
            val finalMeaningSp = config.meaningSp * fontFactor
            val finalExampleSp = config.exampleSp * fontFactor
            val finalCourseSp = config.courseSp * (0.65f + fontFactor * 0.35f)

            val density = context.resources.displayMetrics.density
            val hPadPx = ((config.hPadDp + 3) * density).toInt()
            val vPadPx = ((config.vPadDp + 3) * density).toInt()
            views.setViewPadding(R.id.widget_root, hPadPx, vPadPx, hPadPx, vPadPx)

            val headerBottomPx = ((config.headerBottomPadDp + 2) * density).toInt()
            views.setViewPadding(R.id.widget_header, 0, 0, 0, headerBottomPx)

            val meaningTopPx = ((config.meaningTopPadDp + 1) * density).toInt()
            views.setViewPadding(R.id.widget_word_meaning, 0, meaningTopPx, 0, 0)

            val exampleTopPx = ((config.exampleTopPadDp + 2) * density).toInt()
            views.setViewPadding(R.id.widget_word_example, 0, exampleTopPx, 0, 0)

            views.setInt(R.id.widget_word_title, "setMaxLines", config.maxTitleLines)
            views.setInt(R.id.widget_word_meaning, "setMaxLines", config.maxMeaningLines)
            views.setInt(R.id.widget_meaning_placeholder, "setMaxLines", config.maxMeaningLines)
            views.setInt(R.id.widget_word_example, "setMaxLines", config.maxExampleLines)

            views.setTextViewTextSize(R.id.widget_word_title, TypedValue.COMPLEX_UNIT_SP, finalTitleSp)
            views.setTextViewTextSize(R.id.widget_word_meaning, TypedValue.COMPLEX_UNIT_SP, finalMeaningSp)
            views.setTextViewTextSize(R.id.widget_meaning_placeholder, TypedValue.COMPLEX_UNIT_SP, finalMeaningSp)
            views.setTextViewTextSize(R.id.widget_word_example, TypedValue.COMPLEX_UNIT_SP, finalExampleSp)
            views.setTextViewTextSize(R.id.widget_course_title, TypedValue.COMPLEX_UNIT_SP, finalCourseSp)
        }

        private fun applySurfaceTheme(
            views: RemoteViews,
            palette: WidgetSurfacePalette,
            statusDotColor: Int
        ) {
            views.setInt(R.id.widget_root, "setBackgroundResource", palette.surfaceDrawableRes)
            views.setInt(R.id.widget_status_dot, "setColorFilter", statusDotColor)
            views.setTextColor(R.id.widget_course_title, palette.mutedColor)
            views.setTextColor(R.id.widget_word_title, palette.titleColor)
            views.setTextColor(R.id.widget_word_meaning, palette.bodyColor)
            views.setTextColor(R.id.widget_meaning_placeholder, palette.placeholderColor)
            views.setTextColor(R.id.widget_word_example, palette.mutedColor)
            views.setInt(R.id.widget_prev_button, "setBackgroundResource", palette.controlBgRes)
            views.setInt(R.id.widget_next_button, "setBackgroundResource", palette.controlBgRes)
            views.setInt(R.id.widget_prev_button, "setColorFilter", palette.chevronTint)
            views.setInt(R.id.widget_next_button, "setColorFilter", palette.chevronTint)
        }

        fun updateAppWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            direction: Int = 0,
            forceRevealMeaning: Boolean = false
        ) {
            val appContext = context.applicationContext
            widgetScope.launch {
                updateAppWidgetSuspend(appContext, appWidgetManager, appWidgetId, direction, forceRevealMeaning)
            }
        }

        private suspend fun updateAppWidgetSuspend(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            direction: Int = 0,
            forceRevealMeaning: Boolean = false
        ) {
            withContext(Dispatchers.IO) {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val prefFontSize = prefs.getString(KEY_WIDGET_FONT_SIZE, "medium") ?: "medium"
                val prefWidgetSize = prefs.getString(KEY_WIDGET_SIZE, "standard") ?: "standard"

                // Read current widget physical dimensions from launcher options
                val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
                val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                val optMinW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
                val optMaxW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0)
                val optMinH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
                val optMaxH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)

                val rawWidthDp = if (isLandscape) {
                    if (optMaxW > 0) optMaxW else optMinW
                } else {
                    if (optMinW > 0) optMinW else optMaxW
                }

                val rawHeightDp = if (isLandscape) {
                    if (optMinH > 0) optMinH else optMaxH
                } else {
                    if (optMaxH > 0) optMaxH else optMinH
                }

                val resolvedW = maxOf(rawWidthDp, optMinW, optMaxW)
                val resolvedH = maxOf(rawHeightDp, optMinH, optMaxH)

                val config = calculateResponsiveConfig(resolvedW, resolvedH, prefWidgetSize)

                try {
                    val db = AppDatabase.getDatabase(context)
                    val selectedCourseIds = getSelectedCourseIds(context)
                    val selectedTags = getSelectedTagFilters(context)
                    val lastShownWordId = prefs.getString(KEY_LAST_SHOWN_WORD_ID, null)

                    val allCourses = db.courseDao().getAllCoursesList()
                    val courseMap = allCourses.associateBy { it.id }
                    val allWords = com.example.data.firebase.AdminVisibilityPrefsStore.filterAllowedWords(
                        context = context,
                        words = db.vocabularyDao().getAllWordsList()
                    )

                    val courseWords = if (selectedCourseIds.isNotEmpty()) {
                        val filtered = allWords.filter { it.courseId in selectedCourseIds }
                        if (filtered.isNotEmpty()) filtered else allWords
                    } else {
                        allWords
                    }

                    val filteredByTag = if (selectedTags.isNotEmpty()) {
                        courseWords.filter { word ->
                            selectedTags.any { tag ->
                                when (tag) {
                                    "flagged" -> word.isReported
                                    else -> word.status.equals(tag, ignoreCase = true)
                                }
                            }
                        }
                    } else {
                        courseWords
                    }

                    val finalCandidates = when {
                        filteredByTag.isNotEmpty() -> filteredByTag
                        courseWords.isNotEmpty() -> courseWords
                        else -> allWords
                    }

                    // Cycle according to direction (-1 = prev, 1 = next, 0 = keep current / default)
                    val currentIndex = finalCandidates.indexOfFirst { it.id == lastShownWordId }
                    val word = if (finalCandidates.size > 1) {
                        when {
                            direction > 0 -> {
                                if (currentIndex >= 0) finalCandidates[(currentIndex + 1) % finalCandidates.size]
                                else finalCandidates.first()
                            }
                            direction < 0 -> {
                                if (currentIndex > 0) finalCandidates[currentIndex - 1]
                                else finalCandidates.last()
                            }
                            else -> {
                                if (currentIndex >= 0) finalCandidates[currentIndex]
                                else finalCandidates.first()
                            }
                        }
                    } else {
                        finalCandidates.firstOrNull()
                    }

                    if (word != null) {
                        prefs.edit().putString(KEY_LAST_SHOWN_WORD_ID, word.id).apply()
                    }
                    val palette = resolveSurfacePalette(context)
                    val views = RemoteViews(context.packageName, R.layout.widget_daily_vocab)

                    val displayCourse = if (word != null) {
                        com.example.ui.components.capitalizeEachWord(courseMap[word.courseId]?.title ?: "Vocabulary")
                    } else {
                        "Memorizer"
                    }

                    val (displayPlace1, displayPlace2) = if (word != null) {
                        extractPlace1AndPlace2(word)
                    } else {
                        "No Active Course" to "Open Memorizer to enroll in an active Admin course"
                    }
                    val statusDotColor = getWordStatusColorInt(word?.status)

                    // Top: Quiet course label + status dot; status tag badge hidden
                    views.setTextViewText(R.id.widget_course_title, displayCourse)
                    views.setViewVisibility(R.id.widget_badge, View.GONE)

                    // Place 1 (Word): Calm crisp ink typography
                    views.setTextViewText(R.id.widget_word_title, displayPlace1)

                    // Place 2 (Meaning) with gentle fade transition
                    views.setTextViewText(R.id.widget_word_meaning, displayPlace2)
                    val delaySec = prefs.getFloat(KEY_PLACE2_DELAY_SECONDS, 1.0f)
                    val shouldRevealNow = word == null || forceRevealMeaning || delaySec <= 0f

                    if (shouldRevealNow) {
                        views.setDisplayedChild(R.id.widget_meaning_flipper, 1)
                    } else {
                        views.setDisplayedChild(R.id.widget_meaning_flipper, 0)
                    }

                    // Apply minimal iOS palette, typography, paddings & line counts
                    applySurfaceTheme(views, palette, statusDotColor)
                    applyResponsiveStyling(context, views, config, prefFontSize)

                    // Apply Widget Size setting & hide example completely if absent
                    val hasExample = word != null && !word.example.isNullOrBlank() && prefWidgetSize != "compact" && config.showExample
                    if (hasExample) {
                        views.setViewVisibility(R.id.widget_word_example, View.VISIBLE)
                        views.setTextViewText(R.id.widget_word_example, "“${word?.example?.trim()}”")
                    } else {
                        views.setViewVisibility(R.id.widget_word_example, View.GONE)
                    }

                    // Click intent for the whole widget -> open MainActivity
                    val openAppIntent = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                    val openAppPendingIntent = PendingIntent.getActivity(
                        context,
                        0,
                        openAppIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    views.setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent)

                    // Click intent for "Prev" button -> cycles to previous word
                    val prevIntent = Intent(context, DailyVocabWidgetProvider::class.java).apply {
                        action = ACTION_PREV_WORD
                    }
                    val prevPendingIntent = PendingIntent.getBroadcast(
                        context,
                        3,
                        prevIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    views.setOnClickPendingIntent(R.id.widget_prev_button, prevPendingIntent)

                    // Click intent for "Next" button -> cycles to next word
                    val nextIntent = Intent(context, DailyVocabWidgetProvider::class.java).apply {
                        action = ACTION_NEXT_WORD
                    }
                    val nextPendingIntent = PendingIntent.getBroadcast(
                        context,
                        1,
                        nextIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    views.setOnClickPendingIntent(R.id.widget_next_button, nextPendingIntent)

                    // Tapping meaning placeholder opens the app
                    views.setOnClickPendingIntent(R.id.widget_meaning_placeholder, openAppPendingIntent)

                    // Tapping word title advances quietly to next word
                    views.setOnClickPendingIntent(R.id.widget_word_title, nextPendingIntent)

                    appWidgetManager.updateAppWidget(appWidgetId, views)
                } catch (e: Exception) {
                    try {
                        val palette = resolveSurfacePalette(context)
                        val views = RemoteViews(context.packageName, R.layout.widget_daily_vocab)
                        views.setTextViewText(R.id.widget_course_title, "Memorizer")
                        views.setTextViewText(R.id.widget_word_title, "No Active Course")
                        views.setTextViewText(R.id.widget_word_meaning, "Open Memorizer to enroll in an active Admin course")
                        views.setViewVisibility(R.id.widget_badge, View.GONE)
                        views.setDisplayedChild(R.id.widget_meaning_flipper, 1)
                        views.setViewVisibility(R.id.widget_word_example, View.GONE)

                        applySurfaceTheme(views, palette, Color.parseColor("#8E8E93"))
                        applyResponsiveStyling(context, views, config, prefFontSize)

                        appWidgetManager.updateAppWidget(appWidgetId, views)
                    } catch (_: Exception) {}
                }
            }
        }
    }
}

