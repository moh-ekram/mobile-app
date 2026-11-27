package com.example.ui.util

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Persists Flashcard Auto Pronunciation settings (master toggle + multi-selectable Place 1..6).
 * - Place 1 auto-pronounces while the front side of the flashcard is visible.
 * - Places 2..6 auto-pronounce sequentially while the back side of the flashcard is visible.
 */
object AutoPronunciationPrefs {
    private const val PREFS_NAME = "general_user_settings"
    private const val KEY_ENABLED = "auto_pronunciation_enabled"
    private const val KEY_PLACES = "auto_pronunciation_places"

    val ALL_PLACES: List<Int> = listOf(1, 2, 3, 4, 5, 6)

    @Volatile
    private var cachedEnabled: Boolean? = null

    @Volatile
    private var cachedPlaces: Set<Int>? = null

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean {
        cachedEnabled?.let { return it }
        val p = prefs(context)
        val value = if (p.contains(KEY_ENABLED)) {
            p.getBoolean(KEY_ENABLED, false)
        } else {
            p.getBoolean("auto_play_audio", false)
        }
        cachedEnabled = value
        return value
    }

    fun getSelectedPlaces(context: Context): Set<Int> {
        cachedPlaces?.let { return it }
        val p = prefs(context)
        val raw = p.getString(KEY_PLACES, null)
        val value = if (raw != null) {
            if (raw.isBlank()) {
                emptySet()
            } else {
                raw.split(",")
                    .mapNotNull { it.trim().toIntOrNull() }
                    .filter { it in 1..6 }
                    .toSet()
            }
        } else {
            // Migrate legacy boolean if user had auto_play_audio turned on previously
            if (p.getBoolean("auto_play_audio", false)) setOf(1) else emptySet()
        }
        cachedPlaces = value
        return value
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        cachedEnabled = enabled
        val editor = prefs(context).edit()
            .putBoolean(KEY_ENABLED, enabled)
            .putBoolean("auto_play_audio", enabled)
        if (enabled && getSelectedPlaces(context).isEmpty()) {
            cachedPlaces = setOf(1)
            editor.putString(KEY_PLACES, "1")
        }
        editor.apply()
    }

    fun setSelectedPlaces(context: Context, places: Set<Int>) {
        val normalized = places.filter { it in 1..6 }.sorted()
        val asSet = normalized.toSet()
        cachedPlaces = asSet
        prefs(context).edit()
            .putString(KEY_PLACES, normalized.joinToString(","))
            .apply()
    }

    fun togglePlace(context: Context, place: Int): Pair<Boolean, Set<Int>> {
        if (place !in 1..6) return isEnabled(context) to getSelectedPlaces(context)
        val currentEnabled = isEnabled(context)
        val currentPlaces = getSelectedPlaces(context).toMutableSet()
        val nextEnabled: Boolean
        if (!currentEnabled) {
            // Tapping any place while disabled enables auto pronunciation with that place selected
            currentPlaces.add(place)
            nextEnabled = true
        } else if (place in currentPlaces) {
            currentPlaces.remove(place)
            nextEnabled = currentPlaces.isNotEmpty()
        } else {
            currentPlaces.add(place)
            nextEnabled = true
        }
        val finalSet = currentPlaces.toSet()
        cachedEnabled = nextEnabled
        cachedPlaces = finalSet
        prefs(context).edit()
            .putBoolean(KEY_ENABLED, nextEnabled)
            .putBoolean("auto_play_audio", nextEnabled)
            .putString(KEY_PLACES, currentPlaces.sorted().joinToString(","))
            .apply()
        return nextEnabled to finalSet
    }
}

class TtsManager(context: Context) : TextToSpeech.OnInitListener {
    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = try {
        TextToSpeech(appContext, this)
    } catch (_: Exception) {
        null
    }
    private var isInitialized = false
    private var isBengaliAvailable = false
    private var pendingSequence: List<String>? = null

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale.US
            applyConfiguredSpeechRate()
            isBengaliAvailable = try {
                val res = tts?.isLanguageAvailable(Locale("bn", "BD")) ?: TextToSpeech.LANG_NOT_SUPPORTED
                res >= TextToSpeech.LANG_AVAILABLE
            } catch (_: Exception) {
                false
            }
            isInitialized = true
            val queued = pendingSequence
            pendingSequence = null
            if (!queued.isNullOrEmpty()) {
                speakSequence(queued)
            }
        }
    }

    private fun applyConfiguredSpeechRate() {
        val ratePref = try {
            appContext.getSharedPreferences("general_user_settings", Context.MODE_PRIVATE)
                .getString("speech_rate", "1.0x") ?: "1.0x"
        } catch (_: Exception) {
            "1.0x"
        }
        val speechRate = when (ratePref) {
            "0.8x" -> 0.72f
            "1.2x" -> 1.12f
            else -> 0.88f
        }
        tts?.setSpeechRate(speechRate)
    }

    fun speak(text: String) {
        speakSequence(listOf(text))
    }

    fun speakSequence(texts: List<String>) {
        val cleaned = texts.map { sanitizeForSpeech(it) }.filter { it.isNotBlank() }
        if (cleaned.isEmpty()) return
        if (!isInitialized) {
            pendingSequence = cleaned
            return
        }
        try {
            val engine = tts ?: return
            applyConfiguredSpeechRate()
            engine.stop()
            val baseId = System.currentTimeMillis()
            cleaned.forEachIndexed { index, segment ->
                selectLocaleForText(engine, segment)
                val queueMode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                if (index > 0) {
                    engine.playSilentUtterance(280L, TextToSpeech.QUEUE_ADD, "memorizer_pause_${baseId}_$index")
                }
                engine.speak(segment, queueMode, null, "memorizer_tts_${baseId}_$index")
            }
        } catch (_: Exception) {}
    }

    fun stop() {
        pendingSequence = null
        try {
            tts?.stop()
        } catch (_: Exception) {}
    }

    private fun selectLocaleForText(engine: TextToSpeech, text: String) {
        try {
            val hasBengali = text.any { it in '\u0980'..'\u09FF' }
            if (hasBengali && isBengaliAvailable) {
                engine.language = Locale("bn", "BD")
            } else {
                engine.language = Locale.US
            }
        } catch (_: Exception) {}
    }

    private fun sanitizeForSpeech(raw: String): String {
        return raw
            .replace(Regex("""\$\$?"""), " ")
            .replace(Regex("""<[^>]+>"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    fun shutdown() {
        pendingSequence = null
        try {
            tts?.stop()
            tts?.shutdown()
            tts = null
        } catch (_: Exception) {}
    }
}
