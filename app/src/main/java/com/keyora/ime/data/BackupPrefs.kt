package com.keyora.ime.data

import com.keyora.ime.theme.KeyoraPrefs

/**
 * Which settings from a backup may be written back. [com.keyora.ime.theme.KeyoraPrefs] reads every setting with one
 * type, and SharedPreferences throws ClassCastException on each read of a value saved with another, so a damaged or
 * hand-edited backup could otherwise stop the keyboard from opening at all.
 */
internal object BackupPrefs {
    enum class Type {
        BOOLEAN, INT, LONG, FLOAT, STRING, STRING_SET;

        fun matches(value: Any): Boolean = when (this) {
            BOOLEAN -> value is Boolean
            INT -> value is Int
            LONG -> value is Long
            FLOAT -> value is Float
            STRING -> value is String
            STRING_SET -> value is Set<*> && value.all { it is String }
        }
    }

    /** The type KeyoraPrefs reads each setting with. BackupPrefsTest fails when a setting there is missing here. */
    val TYPES: Map<String, Type> = mapOf(
        "app_languages" to Type.STRING,
        "auto_capitals" to Type.BOOLEAN,
        "auto_correct" to Type.BOOLEAN,
        "auto_update" to Type.BOOLEAN,
        "auto_update_refused" to Type.STRING,
        "avro" to Type.BOOLEAN,
        "backspace_speed" to Type.INT,
        "backspace_words" to Type.BOOLEAN,
        "bangla_layout" to Type.STRING,
        "bangla_split" to Type.BOOLEAN,
        "banglish" to Type.BOOLEAN,
        "bar_mode" to Type.INT,
        "bg_photo" to Type.BOOLEAN,
        "bottom_lift_dp" to Type.FLOAT,
        "clip_on_strip" to Type.BOOLEAN,
        "clip_retention_hours" to Type.INT,
        "custom_accent" to Type.INT,
        "custom_backdrop" to Type.INT,
        "custom_key_style" to Type.INT,
        "double_space_period" to Type.BOOLEAN,
        "emoji_suggestions" to Type.BOOLEAN,
        "float_alpha" to Type.FLOAT,
        "float_width_dp" to Type.FLOAT,
        "float_x" to Type.FLOAT,
        "float_y" to Type.FLOAT,
        "follow_dev_font" to Type.BOOLEAN,
        "game_apps" to Type.STRING_SET,
        "game_phrases" to Type.STRING,
        "glide_typing" to Type.BOOLEAN,
        "hand_width_left" to Type.FLOAT,
        "hand_width_right" to Type.FLOAT,
        "haptic_enabled" to Type.BOOLEAN,
        "haptic_level" to Type.INT,
        "haptic_ms" to Type.INT,
        "hold_delay" to Type.INT,
        "incognito" to Type.BOOLEAN,
        "inline_calc" to Type.BOOLEAN,
        "kb_mode" to Type.STRING,
        "key_borders" to Type.BOOLEAN,
        "key_font_scale" to Type.FLOAT,
        "key_gap_dp" to Type.FLOAT,
        "key_height_dp" to Type.FLOAT,
        "key_popup" to Type.BOOLEAN,
        "key_sound" to Type.BOOLEAN,
        "key_sound_name" to Type.STRING,
        "key_sound_volume" to Type.INT,
        "language" to Type.STRING,
        "languages" to Type.STRING,
        "last_clip_copy_at" to Type.LONG,
        "last_notified_update" to Type.STRING,
        "last_seen_version_code" to Type.INT,
        "latin_layout" to Type.STRING,
        "learn_words" to Type.BOOLEAN,
        "languages_offered" to Type.STRING_SET,
        "learned_words" to Type.STRING_SET,
        "onboarding_done" to Type.BOOLEAN,
        "one_hand" to Type.INT,
        "per_app_language" to Type.BOOLEAN,
        "probhat" to Type.BOOLEAN,
        "recent_emoji" to Type.STRING,
        "screenshot_on_strip" to Type.BOOLEAN,
        "screenshot_tip" to Type.BOOLEAN,
        "show_app_behind" to Type.BOOLEAN,
        "show_hints" to Type.BOOLEAN,
        "show_num_row" to Type.BOOLEAN,
        "side_tools" to Type.STRING,
        "skin_tone" to Type.INT,
        "skip_otp" to Type.BOOLEAN,
        "smartbar_pinned" to Type.STRING,
        "space_cursor" to Type.BOOLEAN,
        "split_gap" to Type.FLOAT,
        "split_space" to Type.BOOLEAN,
        "split_wide" to Type.BOOLEAN,
        "strong_correct" to Type.BOOLEAN,
        "text_shortcuts" to Type.STRING,
        "theme_charms" to Type.BOOLEAN,
        "theme_id" to Type.STRING,
        "tool_order" to Type.STRING,
        "update_alerts" to Type.BOOLEAN,
        "voice_offered" to Type.STRING_SET,
        "voice_test" to Type.BOOLEAN,
        "word_suggestions" to Type.BOOLEAN,
    )

    /** Letter layouts per language are saved as "layout_" and the language code. */
    private const val LAYOUT_PREFIX = "layout_"

    fun typeOf(key: String): Type? = TYPES[key] ?: when {
        key.startsWith(LAYOUT_PREFIX) -> Type.STRING
        // Sizes and places are saved again for sideways and for games
        else -> KeyoraPrefs.SLOT_KEYS.firstOrNull { k -> KeyoraPrefs.SLOTS.any { k + it == key } }?.let(TYPES::get)
    }

    /**
     * The entries that are safe to write: a known setting only with the type it is read with. Settings this version
     * doesn't know (from a newer one, say) are kept as before, since nothing here reads them.
     */
    fun restorable(entries: Map<String, Any>): Map<String, Any> =
        entries.filter { (key, value) -> typeOf(key)?.matches(value) ?: true }
}
