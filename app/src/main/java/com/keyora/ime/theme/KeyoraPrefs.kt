package com.keyora.ime.theme

import android.content.Context
import android.content.res.Configuration
import androidx.core.graphics.ColorUtils
import com.keyora.ime.features.KeyFeedback
import com.keyora.ime.features.Language

/** Every setting, saved in the "keyora_prefs" file. */
class KeyoraPrefs(private val context: Context) {
    private val sp = context.getSharedPreferences("keyora_prefs", Context.MODE_PRIVATE)

    /** The theme to draw now; "auto" follows the phone's light/dark setting. */
    val theme: KeyoraTheme
        get() = chosenTheme.let { t ->
            if (!keyBorders || t.keyBorder != 0) t else t.copy(keyBorder = ColorUtils.setAlphaComponent(t.keyText, 0x99), borderDp = 1f)
        }

    private val chosenTheme: KeyoraTheme
        get() = when {
            themeId == KeyoraThemes.CUSTOM -> KeyoraThemes.custom(customBackdrop, customAccent, customKeyStyle)
            themeId != KeyoraThemes.AUTO -> KeyoraThemes.byId(themeId)
            context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES -> KeyoraThemes.NIGHT
            else -> KeyoraThemes.DAY
        }

    var themeId: String
        get() = sp.getString("theme_id", KeyoraThemes.AUTO) ?: KeyoraThemes.AUTO
        set(v) = sp.edit().putString("theme_id", v).apply()

    var customBackdrop: Int
        get() = sp.getInt("custom_backdrop", 1)
        set(v) = sp.edit().putInt("custom_backdrop", v).apply()

    var customAccent: Int
        get() = sp.getInt("custom_accent", KeyoraThemes.ACCENTS[5])
        set(v) = sp.edit().putInt("custom_accent", v).apply()

    /** 0 solid, 1 glass, 2 outline. */
    var customKeyStyle: Int
        get() = sp.getInt("custom_key_style", 1).coerceIn(0, 2)
        set(v) = sp.edit().putInt("custom_key_style", v).apply()

    // ===== Size and place: upright, sideways and games each keep their own =====

    /** The app being typed in is one the user marked as a game; set by the keyboard, not saved. */
    var gameMode = false

    /** The settings screen edits one of [SLOTS] whichever way the phone is held; null follows the phone. */
    var editSlot: String? = null

    private val slot: String
        get() = editSlot ?: ((if (gameMode) "_game" else "") + if (context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) "_land" else "")
    val landscape: Boolean get() = slot.endsWith("_land")
    private val game: Boolean get() = slot.startsWith("_game")

    private fun slotFloat(key: String, default: Float, range: ClosedFloatingPointRange<Float>) = sp.getFloat(key + slot, default).coerceIn(range)
    private fun putSlotFloat(key: String, v: Float) = sp.edit().putFloat(key + slot, v).apply()

    var keyHeightDp: Float
        get() = slotFloat("key_height_dp", if (game) 38f else sp.getFloat("key_height_dp", DEFAULT_KEY_HEIGHT_DP), MIN_KEY_HEIGHT_DP..MAX_KEY_HEIGHT_DP)
        set(v) = putSlotFloat("key_height_dp", v.coerceIn(MIN_KEY_HEIGHT_DP, MAX_KEY_HEIGHT_DP))

    /** Between the keys, both ways. */
    var keyGapDp: Float
        get() = slotFloat("key_gap_dp", DEFAULT_KEY_GAP_DP, MIN_KEY_GAP_DP..MAX_KEY_GAP_DP)
        set(v) = putSlotFloat("key_gap_dp", v.coerceIn(MIN_KEY_GAP_DP, MAX_KEY_GAP_DP))

    /** One of [LAYOUTS]. */
    var layoutMode: String
        get() = sp.getString("kb_mode$slot", null)?.takeIf { it in LAYOUTS } ?: defaultLayout(
            game, landscape, sp.getInt("one_hand", 0),
            // That setting never split an upright phone
            sp.getBoolean("split_wide", false) && (landscape || context.resources.configuration.smallestScreenWidthDp >= 600)
        )
        set(v) = sp.edit().putString("kb_mode$slot", v).apply()

    /** One-handed keyboard: 0 off, 1 docked left, 2 docked right. */
    val oneHand: Int get() = when (layoutMode) { LEFT -> 1; RIGHT -> 2; else -> 0 }

    /** Share of the width the keys take when docked to the hand in use. */
    var handWidth: Float
        get() = slotFloat("hand_width_${layoutMode}", 0.8f, minHandWidth..MAX_HAND_WIDTH)
        set(v) = putSlotFloat("hand_width_${layoutMode}", v.coerceIn(minHandWidth, MAX_HAND_WIDTH))

    /** Sideways a hand's keyboard can be much narrower and still have big keys. */
    val minHandWidth: Float get() = if (landscape) 0.4f else 0.6f

    /** Share of the width left empty in the middle of a split keyboard. */
    var splitGap: Float
        get() = slotFloat("split_gap", 0.22f, 0f..MAX_SPLIT_GAP)
        set(v) = putSlotFloat("split_gap", v.coerceIn(0f, MAX_SPLIT_GAP))

    /** A split keyboard has a space bar in each half instead of one across the gap. */
    var splitSpace: Boolean
        get() = sp.getBoolean("split_space$slot", false)
        set(v) = sp.edit().putBoolean("split_space$slot", v).apply()

    /** The switches among the tools that this file knows the state of. */
    fun toolOn(id: String): Boolean = when (id) {
        "one_hand" -> oneHand != 0
        "float" -> layoutMode == FLOAT
        "game" -> gameMode
        else -> false
    }

    var floatWidthDp: Float
        get() = slotFloat("float_width_dp", if (landscape) 400f else 320f, MIN_FLOAT_DP..MAX_FLOAT_DP)
        set(v) = putSlotFloat("float_width_dp", v.coerceIn(MIN_FLOAT_DP, MAX_FLOAT_DP))

    /** Where the floating keyboard is, as a share of the free space around it, so it is on screen however that changes. */
    var floatX: Float
        get() = slotFloat("float_x", 0.5f, 0f..1f)
        set(v) = putSlotFloat("float_x", v.coerceIn(0f, 1f))
    var floatY: Float
        get() = slotFloat("float_y", 1f, 0f..1f)
        set(v) = putSlotFloat("float_y", v.coerceIn(0f, 1f))

    /** How solid the floating keyboard is. */
    var floatAlpha: Float
        get() = slotFloat("float_alpha", 1f, 0.4f..1f)
        set(v) = putSlotFloat("float_alpha", v.coerceIn(0.4f, 1f))

    /** The toolbar: 0 across the keyboard, 1 together on the left, 2 hidden (a small arrow brings it back; holding ?123 opens the tools). */
    var barMode: Int
        get() = sp.getInt("bar_mode$slot", if (landscape) 1 else 0).coerceIn(0, 2)
        set(v) = sp.edit().putInt("bar_mode$slot", v).apply()

    /** Back to the normal size and place for the way the phone is held now; the others keep theirs. */
    fun resetSize() {
        val edit = sp.edit()
        SLOT_KEYS.forEach { edit.remove(it + slot) }
        if (slot.isEmpty()) edit.remove("one_hand")
        // Without these the old settings would come straight back
        edit.putString("kb_mode$slot", if (game) FLOAT else FULL)
        if (slot == "_land") edit.putFloat("key_height_dp_land", DEFAULT_KEY_HEIGHT_DP).putBoolean("show_num_row_land", false)
        edit.apply()
    }

    /** Tools beside a one-handed keyboard; empty for none. */
    var sideTools: List<String>
        get() = (sp.getString("side_tools", null) ?: "vault,voice").split(',').filter { it in SIDE_TOOLS }
        set(v) = sp.edit().putString("side_tools", v.joinToString(",")).apply()

    /** In landscape, keep the app on screen instead of Android's full-screen text box. */
    var showAppBehind: Boolean
        get() = sp.getBoolean("show_app_behind", false)
        set(v) = sp.edit().putBoolean("show_app_behind", v).apply()

    /** Package names of the apps the user turned Game mode on in. */
    var gameApps: Set<String>
        get() = sp.getStringSet("game_apps", emptySet()).orEmpty().toSet()
        set(v) = sp.edit().putStringSet("game_apps", v).apply()

    /** Quick chat for games, one tap each while the box is empty. */
    var gamePhrases: List<String>
        get() = (sp.getString("game_phrases", null) ?: DEFAULT_PHRASES).split(',').map { it.trim() }.filter { it.isNotEmpty() }
        set(v) = sp.edit().putString("game_phrases", v.joinToString(",")).apply()

    // ===== Typing =====

    /** Go back to the language last used in each app. */
    var perAppLanguage: Boolean
        get() = sp.getBoolean("per_app_language", true)
        set(v) {
            sp.edit().putBoolean("per_app_language", v).apply()
            if (!v) sp.edit().remove("app_languages").apply()
        }

    fun languageFor(app: String): String? = appLanguages().firstOrNull { it.first == app }?.second?.takeIf { it in languages }

    /** The newest 60 apps are kept. */
    fun rememberLanguage(app: String, language: String) = sp.edit()
        .putString("app_languages", (listOf(app to language) + appLanguages().filter { it.first != app }).take(60).joinToString(" ") { "${it.first}=${it.second}" }).apply()

    private fun appLanguages(): List<Pair<String, String>> =
        sp.getString("app_languages", "").orEmpty().split(' ').filter { '=' in it }.map { it.substringBefore('=') to it.substringAfter('=') }

    /** Sliding along the space bar moves the cursor. */
    var spaceCursor: Boolean
        get() = sp.getBoolean("space_cursor", true)
        set(v) = sp.edit().putBoolean("space_cursor", v).apply()

    /** Sliding left from backspace takes whole words instead of letters. */
    var backspaceWords: Boolean
        get() = sp.getBoolean("backspace_words", false)
        set(v) = sp.edit().putBoolean("backspace_words", v).apply()

    /** How fast a held backspace deletes: 0 slow, 1 normal, 2 fast. */
    var backspaceSpeed: Int
        get() = sp.getInt("backspace_speed", 1).coerceIn(0, 2)
        set(v) = sp.edit().putInt("backspace_speed", v).apply()

    /** An outline around every key, in themes that have none. */
    var keyBorders: Boolean
        get() = sp.getBoolean("key_borders", false)
        set(v) = sp.edit().putBoolean("key_borders", v).apply()

    /** Autocorrect also guesses before the sentence has shown it is in English. */
    var strongCorrect: Boolean
        get() = sp.getBoolean("strong_correct", false)
        set(v) = sp.edit().putBoolean("strong_correct", v).apply()

    /** Offer an emoji on the strip for the word being typed ("love" → ❤️). */
    var emojiSuggestions: Boolean
        get() = sp.getBoolean("emoji_suggestions", true)
        set(v) = sp.edit().putBoolean("emoji_suggestions", v).apply()

    /** Latin letters of English and Avro: qwerty, qwertz or azerty. Other languages have their own, see [layoutOf]. */
    var latinLayout: String
        get() = sp.getString("latin_layout", "qwerty")?.takeIf { it in LATIN_LAYOUTS } ?: "qwerty"
        set(v) = sp.edit().putString("latin_layout", v).apply()

    /** Your own photo behind the keys (saved as keyboard_bg.jpg in the app's files). */
    var bgPhoto: Boolean
        get() = sp.getBoolean("bg_photo", false)
        set(v) = sp.edit().putBoolean("bg_photo", v).apply()

    var bottomLiftDp: Float
        get() = slotFloat("bottom_lift_dp", 0f, 0f..MAX_LIFT_DP)
        set(v) = putSlotFloat("bottom_lift_dp", v.coerceIn(0f, MAX_LIFT_DP))

    var keyFontScale: Float
        get() = sp.getFloat("key_font_scale", 1.0f).coerceIn(0.8f, 1.3f)
        set(v) = sp.edit().putFloat("key_font_scale", v.coerceIn(0.8f, 1.3f)).apply()

    var followDeviceFontClamped: Boolean
        get() = sp.getBoolean("follow_dev_font", false)
        set(v) = sp.edit().putBoolean("follow_dev_font", v).apply()

    var showNumberRow: Boolean
        get() = sp.getBoolean("show_num_row$slot", false)
        set(v) = sp.edit().putBoolean("show_num_row$slot", v).apply()

    var showShortcutHints: Boolean
        get() = sp.getBoolean("show_hints", true)
        set(v) = sp.edit().putBoolean("show_hints", v).apply()

    var skipOtp: Boolean
        get() = sp.getBoolean("skip_otp", true)
        set(v) = sp.edit().putBoolean("skip_otp", v).apply()

    var incognito: Boolean
        get() = sp.getBoolean("incognito", false)
        set(v) = sp.edit().putBoolean("incognito", v).apply()

    var hapticEnabled: Boolean
        get() = sp.getBoolean("haptic_enabled", true)
        set(v) = sp.edit().putBoolean("haptic_enabled", v).apply()

    /** 0 = the phone's own keyboard tap, 1..3 = light, medium, strong. */
    var hapticLevel: Int
        get() = sp.getInt("haptic_level", KeyFeedback.levelFromMs(sp.getInt("haptic_ms", 18))).coerceIn(0, 3)
        set(v) = sp.edit().putInt("haptic_level", v.coerceIn(0, 3)).apply()

    /** Hours to keep unpinned clipboard items; 0 = never auto-delete. */
    var clipRetentionHours: Int
        get() = sp.getInt("clip_retention_hours", 0).let { if (it in RETENTION_OPTIONS) it else 0 }
        set(v) = sp.edit().putInt("clip_retention_hours", if (v in RETENTION_OPTIONS) v else 0).apply()

    var autoCorrect: Boolean
        get() = sp.getBoolean("auto_correct", true)
        set(v) = sp.edit().putBoolean("auto_correct", v).apply()

    var autoCapitals: Boolean
        get() = sp.getBoolean("auto_capitals", true)
        set(v) = sp.edit().putBoolean("auto_capitals", v).apply()

    /** Suggest Banglish words in English sentences and never autocorrect them. */
    val banglish: Boolean get() = "banglish" in languages

    /** The languages the user picked, in the order swiping the space bar goes through them: "en", "banglish", "bn" and codes from languages.txt. */
    var languages: List<String>
        get() {
            splitBanglaOnce()
            return savedLanguages()
        }
        set(v) = sp.edit().putString("languages", v.joinToString(" ")).putBoolean("banglish", "banglish" in v).apply()

    private fun savedLanguages(): List<String> =
        sp.getString("languages", null)?.split(' ')?.filter { it.isNotEmpty() }?.ifEmpty { null }.let { saved ->
            val picked = saved ?: listOf("en", "bn")
            // Before 1.6.0 Banglish was a switch, on unless turned off, and not in the list
            if ("banglish" in picked || !sp.getBoolean("banglish", true)) picked
            else (picked.indexOf("en") + 1).let { picked.take(it) + "banglish" + picked.drop(it) }
        }

    /** Languages of the phone that Settings no longer offers: turned down or removed. */
    var languagesOffered: Set<String>
        get() = sp.getStringSet("languages_offered", null).orEmpty()
        set(v) = sp.edit().putStringSet("languages_offered", v).apply()

    /** The one being typed now. */
    var language: String
        get() = languages.let { picked -> sp.getString("language", null)?.takeIf { it in picked } ?: picked.first() }
        set(v) = sp.edit().putString("language", v).apply()

    /** Up to 1.6.0 বাংলা was typed with Avro unless a "probhat" switch was on; settings from then, also in backups, are moved once. */
    private fun splitBanglaOnce() {
        if (sp.getBoolean("bangla_split", false)) return
        val picked = savedLanguages()
        // Before 1.6.0 "avro" said whether বাংলা was in use
        val inUse = (sp.getString("language", null) ?: if (sp.getBoolean("avro", false)) "bn" else "en").takeIf { it in picked } ?: picked.first()
        val (languages, language) = splitBangla(picked, inUse, sp.getBoolean("probhat", false))
        sp.edit().putString("languages", languages.joinToString(" ")).putString("language", language)
            .putBoolean("bangla_split", true).remove("probhat").remove("avro").apply()
    }

    /** Banglish: English letters on the keys, বাংলা in the text ("ami" is আমি), the Avro way. */
    val avro: Boolean get() = language == "banglish"

    /** বাংলা: Bangla letters on the keys (Probhat or Unijoy). */
    val probhat: Boolean get() = language == "bn"

    /** Direct Bangla key layout: "probhat" or "unijoy". */
    var banglaLayout: String
        get() = sp.getString("bangla_layout", null)?.takeIf { it in BANGLA_LAYOUTS } ?: "probhat"
        set(v) = sp.edit().putString("bangla_layout", v).apply()

    /** What is typed now comes out in Bangla letters. */
    val bangla: Boolean get() = language in BANGLA

    /** The letter layout for [language]; null is English, Banglish or বাংলা. */
    fun layoutOf(language: Language?): String =
        if (language == null) latinLayout else sp.getString("layout_${language.code}", null)?.takeIf { it in LATIN_LAYOUTS } ?: language.layout

    fun setLayout(language: Language?, layout: String) {
        if (language == null) latinLayout = layout else sp.edit().putString("layout_${language.code}", layout).apply()
    }

    /** Swipe across the letters to type a word. */
    var glideTyping: Boolean
        get() = sp.getBoolean("glide_typing", true)
        set(v) = sp.edit().putBoolean("glide_typing", v).apply()

    var keySound: Boolean
        get() = sp.getBoolean("key_sound", false)
        set(v) = sp.edit().putBoolean("key_sound", v).apply()

    /** One of [KeyFeedback.SOUNDS]. */
    var keySoundName: String
        get() = sp.getString("key_sound_name", null)?.takeIf { it in KeyFeedback.SOUNDS } ?: "soft"
        set(v) = sp.edit().putString("key_sound_name", v).apply()

    var keySoundVolume: Int
        get() = sp.getInt("key_sound_volume", 50).coerceIn(5, 100)
        set(v) = sp.edit().putInt("key_sound_volume", v.coerceIn(5, 100)).apply()

    /** Offer words on the strip while typing. */
    var wordSuggestions: Boolean
        get() = sp.getBoolean("word_suggestions", true)
        set(v) = sp.edit().putBoolean("word_suggestions", v).apply()

    /** Learn new words and what follows them; words already learned stay in use. */
    var learnWords: Boolean
        get() = sp.getBoolean("learn_words", true)
        set(v) = sp.edit().putBoolean("learn_words", v).apply()

    /** Show the letter above the finger while a key is down. */
    var keyPopup: Boolean
        get() = sp.getBoolean("key_popup", true)
        set(v) = sp.edit().putBoolean("key_popup", v).apply()

    /** Answer sums like 24*15= on the strip. */
    var inlineCalc: Boolean
        get() = sp.getBoolean("inline_calc", true)
        set(v) = sp.edit().putBoolean("inline_calc", v).apply()

    /** Offer what was just copied on the strip. */
    var clipOnStrip: Boolean
        get() = sp.getBoolean("clip_on_strip", true)
        set(v) = sp.edit().putBoolean("clip_on_strip", v).apply()

    /** Offer each new screenshot on the strip; off until the user turns it on and allows photos. */
    var screenshotOnStrip: Boolean
        get() = sp.getBoolean("screenshot_on_strip", false)
        set(v) = sp.edit().putBoolean("screenshot_on_strip", v).apply()

    /** Languages, as the voice models call them, whose model isn't offered any more when Voice is tapped. */
    var voiceOffered: Set<String>
        get() = sp.getStringSet("voice_offered", null).orEmpty()
        set(v) = sp.edit().putStringSet("voice_offered", v).apply()

    /** Keyora's own voice typing. While off, or until its models are here, the phone's speech service listens. */
    var voiceTest: Boolean
        get() = sp.getBoolean("voice_test", false)
        set(v) = sp.edit().putBoolean("voice_test", v).apply()

    /** True once, for telling the user about [screenshotOnStrip] while it is off. */
    fun takeScreenshotTip(): Boolean {
        if (screenshotOnStrip || sp.getBoolean("screenshot_tip", false)) return false
        sp.edit().putBoolean("screenshot_tip", true).apply()
        return true
    }

    /** When the last clipboard change was handled, so restarts and field changes never offer it again. */
    var lastClipCopyAt: Long
        get() = sp.getLong("last_clip_copy_at", 0L)
        set(v) = sp.edit().putLong("last_clip_copy_at", v).apply()

    /** Opt-in: check GitHub about once a day and notify when a new release is out. */
    var updateAlerts: Boolean
        get() = sp.getBoolean("update_alerts", false)
        set(v) = sp.edit().putBoolean("update_alerts", v).apply()

    /** Opt-in: install new releases without asking. */
    var autoUpdate: Boolean
        get() = sp.getBoolean("auto_update", false)
        set(v) = sp.edit().putBoolean("auto_update", v).apply()

    /** The release Android wouldn't install without asking. */
    var autoUpdateRefused: String
        get() = sp.getString("auto_update_refused", "").orEmpty()
        set(v) = sp.edit().putString("auto_update_refused", v).apply()

    /** Last release version already announced, so one update notifies only once. */
    var lastNotifiedUpdate: String
        get() = sp.getString("last_notified_update", "").orEmpty()
        set(v) = sp.edit().putString("last_notified_update", v).apply()

    /** True once the user finishes or skips the guided first-open onboarding steps. */
    var onboardingDone: Boolean
        get() = sp.getBoolean("onboarding_done", false)
        set(v) = sp.edit().putBoolean("onboarding_done", v).apply()

    /** Last app versionCode seen on Settings Home; used to show a one-time What's new card after upgrades. */
    var lastSeenVersionCode: Int
        get() = sp.getInt("last_seen_version_code", 0)
        set(v) = sp.edit().putInt("last_seen_version_code", v).apply()

    /** Stickers on the keys and faces on the space bar, in themes that have them. */
    var themeCharms: Boolean
        get() = sp.getBoolean("theme_charms", true)
        set(v) = sp.edit().putBoolean("theme_charms", v).apply()

    /** How long to hold a key for its extra characters: 0 short, 1 medium, 2 long. */
    var holdDelay: Int
        get() = sp.getInt("hold_delay", 1).coerceIn(0, 2)
        set(v) = sp.edit().putInt("hold_delay", v.coerceIn(0, 2)).apply()

    val holdDelayMs: Long get() = longArrayOf(240L, 330L, 500L)[holdDelay]

    /** Typed shortcut (lowercase) to the text it stands for, e.g. "addr" to a home address. */
    var textShortcuts: Map<String, String>
        get() = runCatching {
            val o = org.json.JSONObject(sp.getString("text_shortcuts", "{}") ?: "{}")
            o.keys().asSequence().associateWith { o.getString(it) }
        }.getOrDefault(emptyMap())
        set(v) = sp.edit().putString("text_shortcuts", org.json.JSONObject(v).toString()).apply()

    var doubleSpacePeriod: Boolean
        get() = sp.getBoolean("double_space_period", true)
        set(v) = sp.edit().putBoolean("double_space_period", v).apply()

    /** 0 = default yellow, 1..5 = light to dark. */
    var skinTone: Int
        get() = sp.getInt("skin_tone", 0).coerceIn(0, 5)
        set(v) = sp.edit().putInt("skin_tone", v).apply()

    var recentEmoji: List<String>
        get() = sp.getString("recent_emoji", "").orEmpty().split(" ").filter { it.isNotEmpty() }
        set(v) = sp.edit().putString("recent_emoji", v.take(40).joinToString(" ")).apply()

    /** Words the user kept after an autocorrect; never "fixed" again. */
    var learnedWords: Set<String>
        get() = sp.getStringSet("learned_words", emptySet()).orEmpty().toSet()
        set(v) = sp.edit().putStringSet("learned_words", v).apply()

    /** The toolbar from left to right. Always holds "tools", which can be moved but not taken off. */
    var smartbarPinned: List<String>
        get() = sp.getString("smartbar_pinned", null)?.let { cleanSmartbar(it.split(',')) } ?: DEFAULT_SMARTBAR_PINNED
        set(v) = sp.edit().putString("smartbar_pinned", cleanSmartbar(v).joinToString(",")).apply()

    /** Every tool in the user's order, for the pages of the Tools panel. */
    var toolOrder: List<String>
        get() = orderTools(sp.getString("tool_order", "").orEmpty().split(','))
        set(v) = sp.edit().putString("tool_order", v.joinToString(",")).apply()

    fun resetLayoutDefaults() {
        val edit = sp.edit()
            .putFloat("key_font_scale", 1.0f)
            .putBoolean("follow_dev_font", false)
            .putBoolean("show_hints", true)
            .putBoolean("key_popup", true)
            .putBoolean("theme_charms", true)
            .putString("bangla_layout", "probhat")
            .putInt("hold_delay", 1)
            .remove("one_hand").remove("split_wide").remove("side_tools").remove("key_borders")
        sp.all.keys.filter { it.startsWith("layout_") }.forEach { edit.remove(it) }
        for (s in SLOTS) SLOT_KEYS.forEach { edit.remove(it + s) }
        edit.remove("smartbar_pinned").remove("tool_order").apply()
    }

    fun effectiveFontScale(context: Context): Float {
        val base = keyFontScale
        if (!followDeviceFontClamped) return base
        val sys = context.resources.configuration.fontScale.coerceIn(0.85f, 1.22f)
        return (base * sys).coerceIn(0.8f, 1.28f)
    }

    companion object {
        const val MAX_LIFT_DP = 120f
        const val MAX_HAND_WIDTH = 0.85f
        const val MIN_KEY_HEIGHT_DP = 32f
        const val MAX_KEY_HEIGHT_DP = 68f
        const val DEFAULT_KEY_HEIGHT_DP = 47f
        val RETENTION_OPTIONS = listOf(0, 1, 24, 168)
        /** Each picked language keeps its word list in memory; Banglish and বাংলা share the English one. */
        const val MAX_LANGUAGES = 7
        val LATIN_LAYOUTS = listOf("qwerty", "qwertz", "azerty")
        val BANGLA_LAYOUTS = listOf("probhat", "unijoy")
        const val PHOTO_FILE = "keyboard_bg.jpg"
        /** Besides the Tools button. */
        const val MAX_SMARTBAR_PINNED = 5
        val DEFAULT_SMARTBAR_PINNED = listOf("tools", "vault", "avro", "edit_pad", "ai", "voice")
        /** Every tool but the Tools button itself, in the order they start in. */
        val TOOLS = listOf(
            "vault", "voice", "avro", "switch_kb", "ctrl", "edit_pad", "ai", "emoji", "num_row",
            "adjust", "one_hand", "float", "game", "theme", "hints", "undo", "incog", "settings"
        )

        const val FULL = "full"
        const val SPLIT = "split"
        const val LEFT = "left"
        const val RIGHT = "right"
        const val FLOAT = "float"
        val LAYOUTS = listOf(FULL, SPLIT, LEFT, RIGHT, FLOAT)
        /** Endings of the settings in [SLOT_KEYS]: upright, sideways, and the same two in games. */
        val SLOTS = listOf("", "_land", "_game", "_game_land")
        internal val SLOT_KEYS = listOf(
            "kb_mode", "key_height_dp", "key_gap_dp", "bottom_lift_dp", "show_num_row", "hand_width_left", "hand_width_right",
            "split_gap", "split_space", "float_width_dp", "float_x", "float_y", "float_alpha", "bar_mode"
        )
        const val MAX_SPLIT_GAP = 0.45f
        /** Narrower than this and the letters are too small to hit. */
        const val MIN_FLOAT_DP = 240f
        const val MAX_FLOAT_DP = 700f
        const val DEFAULT_KEY_GAP_DP = 5f
        const val MIN_KEY_GAP_DP = 2f
        const val MAX_KEY_GAP_DP = 8f
        val SIDE_TOOLS = listOf("vault", "emoji", "voice", "settings")
        const val DEFAULT_PHRASES = "gg, help, push, wait, rush, thanks bhai"

        /** Until the user picks one. [oneHand] and [split] are the settings from before layouts, when split was on unless turned off. */
        internal fun defaultLayout(game: Boolean, landscape: Boolean, oneHand: Int, split: Boolean): String = when {
            game -> FLOAT
            !landscape && oneHand == 1 -> LEFT
            !landscape && oneHand == 2 -> RIGHT
            split -> SPLIT
            else -> FULL
        }

        /** The languages that write Bangla letters. */
        val BANGLA = setOf("banglish", "bn")

        /** Whoever typed বাংলা with Avro finds it under Banglish; with [probhat] keys on, nothing moves. */
        internal fun splitBangla(picked: List<String>, language: String, probhat: Boolean): Pair<List<String>, String> {
            if (probhat) return picked to language
            fun moved(code: String) = if (code == "bn") "banglish" else code
            return (if ("banglish" in picked) picked else picked.map(::moved)) to moved(language)
        }

        /** Drops unknown and repeated tools and any past the limit. Bars saved before Tools could move start with it. */
        internal fun cleanSmartbar(ids: List<String>): List<String> {
            val picked = ids.map { it.trim() }.filter { it == "tools" || it in TOOLS }.distinct()
            val fits = (picked - "tools").take(MAX_SMARTBAR_PINNED)
            return if ("tools" in picked) picked.filter { it == "tools" || it in fits } else listOf("tools") + fits
        }

        /** Moves [id] to [toIndex], or adds it there. Null if the bar is full. */
        internal fun placeSmartbar(current: List<String>, id: String, toIndex: Int): List<String>? {
            val rest = current - id
            if (id !in current && rest.size > MAX_SMARTBAR_PINNED) return null
            return rest.toMutableList().apply { add(toIndex.coerceIn(0, size), id) }
        }

        /** [saved] without unknown or repeated tools; those it doesn't have, new ones say, come last. */
        internal fun orderTools(saved: List<String>): List<String> = (saved.filter { it in TOOLS } + TOOLS).distinct()

        /** [order] with [id] before the tool [next], or last when that is null. */
        internal fun placeTool(order: List<String>, id: String, next: String?): List<String> {
            val rest = order - id
            return rest.toMutableList().apply { add(rest.indexOf(next).takeIf { it >= 0 } ?: rest.size, id) }
        }

        /** True only for returning users upgrading from an older versionCode (never on fresh install). */
        internal fun shouldShowWhatsNew(lastSeen: Int, current: Int): Boolean = lastSeen in 1 until current
    }
}
