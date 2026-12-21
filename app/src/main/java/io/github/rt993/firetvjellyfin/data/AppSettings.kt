package io.github.rt993.firetvjellyfin.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableIntStateOf

/**
 * The choices on the Settings page, saved on the device. Read wherever they apply (the player,
 * Home, the splash) - each read goes straight to SharedPreferences, so a change takes effect the
 * next time it's needed with nothing to restart. [init] runs once from the Application.
 *
 * Every read also reads [changes], a Compose snapshot counter bumped on every write, so a screen
 * showing a setting (the Settings page's pills) redraws the moment it changes.
 */
object AppSettings {

    /** Languages offered for audio and subtitles, as Jellyfin's ISO 639-2 codes. */
    val languages: List<Pair<String, String>> = listOf(
        "eng" to "English",
        "ita" to "Italiano",
        "spa" to "Español",
        "fra" to "Français",
        "deu" to "Deutsch",
        "por" to "Português",
        "jpn" to "日本語",
    )

    enum class SubtitleMode { SERVER_DEFAULT, OFF, ALWAYS, FOREIGN_ONLY }
    enum class SkipMode { BUTTON, AUTOMATIC, OFF }
    enum class SeasonalMode { AUTOMATIC, OFF, ON }

    private lateinit var prefs: SharedPreferences
    private val changes = mutableIntStateOf(0)

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
    }

    private fun string(key: String, default: String?): String? {
        changes.intValue // subscribe Compose readers to changes
        return if (::prefs.isInitialized) prefs.getString(key, default) else default
    }

    private fun put(key: String, value: String?) {
        if (::prefs.isInitialized) prefs.edit().putString(key, value).apply()
        changes.intValue++
    }

    private inline fun <reified E : Enum<E>> enumValue(key: String, default: E): E =
        string(key, null)?.let { name -> runCatching { enumValueOf<E>(name) }.getOrNull() } ?: default

    /** Preferred audio language code, or null to keep the file's own default track. */
    var audioLanguage: String?
        get() = string("audio_language", null)
        set(value) = put("audio_language", value)

    var subtitleMode: SubtitleMode
        get() = enumValue("subtitle_mode", SubtitleMode.SERVER_DEFAULT)
        set(value) = put("subtitle_mode", value.name)

    /** Language for subtitles when [subtitleMode] picks them. */
    var subtitleLanguage: String
        get() = string("subtitle_language", null) ?: "eng"
        set(value) = put("subtitle_language", value)

    /** Skip Intro and Skip Recap. */
    var skipIntro: SkipMode
        get() = enumValue("skip_intro", SkipMode.BUTTON)
        set(value) = put("skip_intro", value.name)

    /** Seconds the Up Next card counts down before the next episode starts; 0 = never automatically. */
    var nextEpisodeCountdownSeconds: Int
        get() = string("next_episode_countdown", null)?.toIntOrNull() ?: 10
        set(value) = put("next_episode_countdown", value.toString())

    /** Ask "Delete from server?" when a film, or a show's last episode, finishes. */
    var offerDeleteAfterWatching: Boolean
        get() = string("offer_delete_after_watching", null)?.toBooleanStrictOrNull() ?: false
        set(value) = put("offer_delete_after_watching", value.toString())

    var seasonalThemes: SeasonalMode
        get() = enumValue("seasonal_themes", SeasonalMode.AUTOMATIC)
        set(value) = put("seasonal_themes", value.name)

    /** Jellyfin uses both ISO 639-2 forms for some languages (fre/fra, ger/deu). */
    fun sameLanguage(a: String?, b: String?): Boolean {
        if (a == null || b == null) return false
        fun norm(code: String) = when (code.lowercase()) {
            "fre" -> "fra"; "ger" -> "deu"; "en" -> "eng"; "it" -> "ita"; "es" -> "spa"; "fr" -> "fra"
            "de" -> "deu"; "pt" -> "por"; "ja" -> "jpn"
            else -> code.lowercase()
        }
        return norm(a) == norm(b)
    }
}
