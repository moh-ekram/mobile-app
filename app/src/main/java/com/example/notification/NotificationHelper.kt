package com.example.notification

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.MainActivity
import com.example.data.local.AppDatabase
import com.example.data.model.VocabularyWordEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Calendar

class DailyReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val prefs = context.getSharedPreferences(NotificationHelper.PREFS_NAME, Context.MODE_PRIVATE)
        val isEnabled = prefs.getBoolean(NotificationHelper.KEY_ENABLED, true)
        if (!isEnabled) return

        val showWord = prefs.getBoolean(NotificationHelper.KEY_SHOW_WORD, true)
        val showExample = prefs.getBoolean(NotificationHelper.KEY_SHOW_EXAMPLE, true)
        val silent = prefs.getBoolean(NotificationHelper.KEY_SILENT_DELIVERY, false)
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (showWord) {
                    val payload = NotificationHelper.buildWordNotificationPayload(context, showExample)
                    NotificationHelper.showNotification(
                        context = context,
                        title = payload.title,
                        collapsedText = payload.collapsedText,
                        expandedText = payload.expandedText,
                        subText = payload.subText,
                        silent = silent
                    )
                } else {
                    NotificationHelper.showNotification(
                        context = context,
                        title = "Quiet Review",
                        collapsedText = "A few saved words are ready whenever you have a moment.",
                        expandedText = "A few saved words are ready whenever you have a moment.",
                        subText = "Vocabulary",
                        silent = silent
                    )
                }
            } catch (_: Exception) {
                NotificationHelper.showNotification(
                    context = context,
                    title = "Quiet Review",
                    collapsedText = "A calm moment to revisit your vocabulary.",
                    expandedText = "A calm moment to revisit your vocabulary.",
                    subText = "Vocabulary",
                    silent = silent
                )
            } finally {
                NotificationHelper.rescheduleNext(context)
                pendingResult.finish()
            }
        }
    }
}

object NotificationHelper {
    const val PREFS_NAME = "memorizer_notification_prefs"
    const val KEY_ENABLED = "notifications_enabled"
    const val KEY_HOUR = "notification_hour"
    const val KEY_MINUTE = "notification_minute"
    const val KEY_FREQUENCY = "notification_frequency" // "10m", "15m", "20m", "30m", "45m", "1h", "2h", "3h", "4h", "6h", "8h", "12h", "daily"
    const val KEY_SHOW_WORD = "show_word_meaning"
    const val KEY_SHOW_EXAMPLE = "show_word_example"
    const val KEY_SILENT_DELIVERY = "silent_delivery"
    const val KEY_STREAK_ALERT = "streak_alert_enabled"
    const val KEY_SOUND_ENABLED = "sound_enabled"
    const val KEY_NOTIFICATION_COURSE_IDS = "notification_course_ids"
    const val KEY_NOTIFICATION_TAG_FILTER = "notification_tag_filter"

    private const val CHANNEL_ID = "daily_study_reminders"
    private const val NOTIFICATION_ID = 1001
    private const val ALARM_REQUEST_CODE = 2001

    fun getSelectedCourseIds(context: Context): Set<String> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_NOTIFICATION_COURSE_IDS, "all") ?: "all"
        if (raw.isBlank() || raw == "all") return emptySet()
        return raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    fun saveSelectedCourseIds(context: Context, courseIds: Set<String>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val joined = if (courseIds.isEmpty()) "all" else courseIds.joinToString(",")
        prefs.edit().putString(KEY_NOTIFICATION_COURSE_IDS, joined).apply()
    }

    fun getSelectedTagFilters(context: Context): Set<String> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_NOTIFICATION_TAG_FILTER, "all") ?: "all"
        if (raw.isBlank() || raw == "all") return emptySet()
        return raw.split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
    }

    fun saveSelectedTagFilters(context: Context, tags: Set<String>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val value = if (tags.isEmpty()) "all" else tags.joinToString(",")
        prefs.edit().putString(KEY_NOTIFICATION_TAG_FILTER, value).apply()
    }

    data class WordNotificationPayload(
        val title: String,
        val collapsedText: CharSequence,
        val expandedText: CharSequence,
        val subText: String
    )

    private fun extractWordAndMeaning(word: VocabularyWordEntity): Pair<String, String> {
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

        val finalWord = com.example.ui.components.capitalizeEachWord((place1Val ?: word.word).ifBlank { "Vocabulary Card" })
        val finalMeaning = (place2Val ?: word.meaning)
            .replace("\n", " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .ifBlank { "Tap to view definition." }

        return finalWord to finalMeaning
    }

    private fun formatCalmExpandedBody(meaning: String, example: String?, includeExample: Boolean): CharSequence {
        val cleanExample = example?.replace("\n", " ")?.replace(Regex("""\s+"""), " ")?.trim()
        if (!includeExample || cleanExample.isNullOrBlank()) {
            return meaning
        }
        val clippedExample = if (cleanExample.length > 90) cleanExample.take(87) + "..." else cleanExample
        return SpannableStringBuilder().apply {
            append(meaning)
            append("\n")
            val start = length
            append("“$clippedExample”")
            setSpan(StyleSpan(Typeface.ITALIC), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(0xFF6E7781.toInt()), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    suspend fun buildWordNotificationPayload(context: Context, includeExample: Boolean): WordNotificationPayload {
        return try {
            val db = AppDatabase.getDatabase(context)
            val words = com.example.data.firebase.AdminVisibilityPrefsStore.filterAllowedWords(
                context = context,
                words = db.vocabularyDao().getAllWordsList()
            )
            if (words.isNotEmpty()) {
                val courseMap = db.courseDao().getAllCoursesList().associateBy { it.id }
                val selectedCourses = getSelectedCourseIds(context)
                val selectedTags = getSelectedTagFilters(context)

                val courseFiltered = if (selectedCourses.isNotEmpty()) {
                    val cf = words.filter { it.courseId in selectedCourses }
                    if (cf.isNotEmpty()) cf else words
                } else {
                    words
                }

                val tagFiltered = if (selectedTags.isNotEmpty()) {
                    courseFiltered.filter { w ->
                        selectedTags.any { tag ->
                            if (tag == "flagged") w.isReported
                            else w.status.equals(tag, ignoreCase = true)
                        }
                    }
                } else {
                    courseFiltered
                }

                val candidates = if (tagFiltered.isNotEmpty()) tagFiltered else courseFiltered
                val candidate = candidates.randomOrNull() ?: words.random()
                val (wordTitle, fullMeaning) = extractWordAndMeaning(candidate)
                val shortMeaning = if (fullMeaning.length > 100) fullMeaning.take(97) + "..." else fullMeaning
                val courseLabel = courseMap[candidate.courseId]?.title?.takeIf { it.isNotBlank() }
                    ?.let { com.example.ui.components.capitalizeEachWord(it) }
                    ?: "Vocabulary"

                WordNotificationPayload(
                    title = wordTitle,
                    collapsedText = shortMeaning,
                    expandedText = formatCalmExpandedBody(shortMeaning, candidate.example, includeExample),
                    subText = courseLabel
                )
            } else {
                WordNotificationPayload(
                    title = "No Active Course",
                    collapsedText = "Open Memorizer to enroll in an active course.",
                    expandedText = "Open Memorizer to enroll in an active Admin course.",
                    subText = "Memorizer"
                )
            }
        } catch (_: Exception) {
            WordNotificationPayload(
                title = "Memorizer",
                collapsedText = "Open Memorizer to continue studying.",
                expandedText = "Open Memorizer to continue studying.",
                subText = "Memorizer"
            )
        }
    }

    fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val name = "Vocabulary Reminders"
                val descriptionText = "Calm vocabulary cards and study reminders"
                val importance = NotificationManager.IMPORTANCE_HIGH
                val channel = NotificationChannel(CHANNEL_ID, name, importance).apply {
                    description = descriptionText
                    enableVibration(true)
                    enableLights(false)
                    setShowBadge(false)
                    lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                }
                val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                notificationManager?.createNotificationChannel(channel)
            } catch (e: Exception) {
                android.util.Log.e("NotificationHelper", "Failed to create notification channel", e)
            }
        }
    }

    fun showNotification(
        context: Context,
        title: String = "Ephemeral",
        message: String = "Lasting for a very short time."
    ) {
        val silent = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_SILENT_DELIVERY, false)
        showNotification(
            context = context,
            title = title,
            collapsedText = message,
            expandedText = message,
            subText = "Vocabulary",
            silent = silent
        )
    }

    fun showNotification(
        context: Context,
        title: String,
        collapsedText: CharSequence,
        expandedText: CharSequence,
        subText: String? = "Vocabulary",
        silent: Boolean = false
    ) {
        createNotificationChannel(context)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(com.example.R.drawable.ic_notification)
            .setColor(0xFF475569.toInt()) // Calm iOS slate tint
            .setContentTitle(title)
            .setContentText(collapsedText)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .setBigContentTitle(title)
                    .bigText(expandedText)
            )
            .setPriority(if (silent) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setSilent(silent)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)

        if (!subText.isNullOrBlank()) {
            builder.setSubText(subText)
        }

        if (!silent) {
            builder.setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE)
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (androidx.core.content.ContextCompat.checkSelfPermission(
                        context,
                        android.Manifest.permission.POST_NOTIFICATIONS
                    ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                ) {
                    android.util.Log.w("NotificationHelper", "POST_NOTIFICATIONS permission not granted")
                    return
                }
            }
            val notificationManager = NotificationManagerCompat.from(context)
            notificationManager.notify(NOTIFICATION_ID, builder.build())
        } catch (e: Exception) {
            android.util.Log.e("NotificationHelper", "Error posting notification", e)
        }
    }

    fun scheduleReminder(
        context: Context,
        enabled: Boolean,
        frequency: String,
        hour: Int,
        minute: Int,
        showWordMeaning: Boolean,
        showExample: Boolean = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_SHOW_EXAMPLE, true),
        silentDelivery: Boolean = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_SILENT_DELIVERY, false)
    ) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean(KEY_ENABLED, enabled)
            .putString(KEY_FREQUENCY, frequency)
            .putInt(KEY_HOUR, hour)
            .putInt(KEY_MINUTE, minute)
            .putBoolean(KEY_SHOW_WORD, showWordMeaning)
            .putBoolean(KEY_SHOW_EXAMPLE, showExample)
            .putBoolean(KEY_SILENT_DELIVERY, silentDelivery)
            .apply()

        if (!enabled) {
            cancelDailyReminder(context)
            return
        }

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, DailyReminderReceiver::class.java)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
        )

        val triggerTimeMs = calculateNextTriggerTime(frequency, hour, minute)

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerTimeMs,
                        pendingIntent
                    )
                } else {
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerTimeMs,
                        pendingIntent
                    )
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerTimeMs,
                    pendingIntent
                )
            } else {
                alarmManager.set(
                    AlarmManager.RTC_WAKEUP,
                    triggerTimeMs,
                    pendingIntent
                )
            }
        } catch (_: Exception) {
            try {
                alarmManager.set(AlarmManager.RTC_WAKEUP, triggerTimeMs, pendingIntent)
            } catch (_: Exception) {}
        }
    }

    private fun calculateNextTriggerTime(frequency: String, hour: Int, minute: Int): Long {
        val now = System.currentTimeMillis()
        return when (frequency) {
            "10m" -> now + 10 * 60 * 1000L
            "15m" -> now + 15 * 60 * 1000L
            "20m" -> now + 20 * 60 * 1000L
            "30m" -> now + 30 * 60 * 1000L
            "45m" -> now + 45 * 60 * 1000L
            "1h" -> now + 60 * 60 * 1000L
            "2h" -> now + 2 * 60 * 60 * 1000L
            "3h" -> now + 3 * 60 * 60 * 1000L
            "4h" -> now + 4 * 60 * 60 * 1000L
            "6h" -> now + 6 * 60 * 60 * 1000L
            "8h" -> now + 8 * 60 * 60 * 1000L
            "12h" -> now + 12 * 60 * 60 * 1000L
            else -> { // "daily"
                val calendar = Calendar.getInstance().apply {
                    timeInMillis = now
                    set(Calendar.HOUR_OF_DAY, hour)
                    set(Calendar.MINUTE, minute)
                    set(Calendar.SECOND, 0)
                    if (timeInMillis <= now) {
                        add(Calendar.DAY_OF_YEAR, 1)
                    }
                }
                calendar.timeInMillis
            }
        }
    }

    fun rescheduleNext(context: Context) {
        try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val isEnabled = prefs.getBoolean(KEY_ENABLED, true)
            if (!isEnabled) return
            val frequency = prefs.getString(KEY_FREQUENCY, "2h") ?: "2h"
            val hour = prefs.getInt(KEY_HOUR, 20)
            val minute = prefs.getInt(KEY_MINUTE, 0)
            val showWord = prefs.getBoolean(KEY_SHOW_WORD, true)
            val showExample = prefs.getBoolean(KEY_SHOW_EXAMPLE, true)
            val silent = prefs.getBoolean(KEY_SILENT_DELIVERY, false)
            scheduleReminder(context, true, frequency, hour, minute, showWord, showExample, silent)
        } catch (e: Exception) {
            android.util.Log.e("NotificationHelper", "Failed to rescheduleNext", e)
        }
    }

    fun cancelDailyReminder(context: Context) {
        try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().putBoolean(KEY_ENABLED, false).apply()

            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(context, DailyReminderReceiver::class.java)
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                ALARM_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
            )
            alarmManager.cancel(pendingIntent)
        } catch (_: Exception) {}
    }

    fun triggerInstantSampleNotification(context: Context) {
        CoroutineScope(Dispatchers.IO).launch {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val showWord = prefs.getBoolean(KEY_SHOW_WORD, true)
            val showExample = prefs.getBoolean(KEY_SHOW_EXAMPLE, true)
            val silent = prefs.getBoolean(KEY_SILENT_DELIVERY, false)

            if (showWord) {
                val payload = buildWordNotificationPayload(context, showExample)
                showNotification(
                    context = context,
                    title = payload.title,
                    collapsedText = payload.collapsedText,
                    expandedText = payload.expandedText,
                    subText = payload.subText,
                    silent = silent
                )
            } else {
                showNotification(
                    context = context,
                    title = "Quiet Review",
                    collapsedText = "A few saved words are ready whenever you have a moment.",
                    expandedText = "A few saved words are ready whenever you have a moment.",
                    subText = "Vocabulary",
                    silent = silent
                )
            }
        }
    }

    fun scheduleDailyReminder(context: Context, hour: Int, minute: Int) {
        scheduleReminder(context, true, "daily", hour, minute, true)
    }

    fun getNotificationTime(context: Context): Pair<Int, Int> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val hour = prefs.getInt(KEY_HOUR, 20)
        val minute = prefs.getInt(KEY_MINUTE, 0)
        return Pair(hour, minute)
    }

    fun isNotificationEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_ENABLED, true)
    }

    fun getNotificationSettings(context: Context): NotificationSettings {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return NotificationSettings(
            enabled = prefs.getBoolean(KEY_ENABLED, true),
            frequency = prefs.getString(KEY_FREQUENCY, "2h") ?: "2h",
            hour = prefs.getInt(KEY_HOUR, 20),
            minute = prefs.getInt(KEY_MINUTE, 0),
            showWordMeaning = prefs.getBoolean(KEY_SHOW_WORD, true),
            showExample = prefs.getBoolean(KEY_SHOW_EXAMPLE, true),
            silentDelivery = prefs.getBoolean(KEY_SILENT_DELIVERY, false)
        )
    }
}

data class NotificationSettings(
    val enabled: Boolean,
    val frequency: String,
    val hour: Int,
    val minute: Int,
    val showWordMeaning: Boolean,
    val showExample: Boolean = true,
    val silentDelivery: Boolean = false
)
