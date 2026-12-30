package com.keyora.ime.data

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
        "auto_capitals" to Type.BOOLEAN,
        "auto_correct" to Type.BOOLEAN,
        "avro" to Type.BOOLEAN,
        "bangla_layout" to Type.STRING,
        "bangla_split" to Type.BOOLEAN,
        "banglish" to Type.BOOLEAN,
        "bg_photo" to Type.BOOLEAN,
        "bottom_lift_dp" to Type.FLOAT,
        "clip_on_strip" to Type.BOOLEAN,
        "clip_retention_hours" to Type.INT,
        "custom_accent" to Type.INT,
        "custom_backdrop" to Type.INT,
        "custom_key_style" to Type.INT,
        "double_space_period" to Type.BOOLEAN,
        "emoji_suggestions" to Type.BOOLEAN,
        "follow_dev_font" to Type.BOOLEAN,
        "glide_typing" to Type.BOOLEAN,
        "haptic_enabled" to Type.BOOLEAN,
        "haptic_level" to Type.INT,
        "haptic_ms" to Type.INT,
        "hold_delay" to Type.INT,
        "incognito" to Type.BOOLEAN,
        "inline_calc" to Type.BOOLEAN,
        "key_font_scale" to Type.FLOAT,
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
        "learned_words" to Type.STRING_SET,
        "onboarding_done" to Type.BOOLEAN,
        "one_hand" to Type.INT,
        "probhat" to Type.BOOLEAN,
        "recent_emoji" to Type.STRING,
        "screenshot_on_strip" to Type.BOOLEAN,
        "show_hints" to Type.BOOLEAN,
        "show_num_row" to Type.BOOLEAN,
        "skin_tone" to Type.INT,
        "skip_otp" to Type.BOOLEAN,
        "smartbar_pinned" to Type.STRING,
        "split_wide" to Type.BOOLEAN,
        "text_shortcuts" to Type.STRING,
        "theme_charms" to Type.BOOLEAN,
        "theme_id" to Type.STRING,
        "update_alerts" to Type.BOOLEAN,
        "word_suggestions" to Type.BOOLEAN,
    )

    /** Letter layouts per language are saved as "layout_" and the language code. */
    private const val LAYOUT_PREFIX = "layout_"

    fun typeOf(key: String): Type? = TYPES[key] ?: if (key.startsWith(LAYOUT_PREFIX)) Type.STRING else null

    /**
     * The entries that are safe to write: a known setting only with the type it is read with. Settings this version
     * doesn't know (from a newer one, say) are kept as before, since nothing here reads them.
     */
    fun restorable(entries: Map<String, Any>): Map<String, Any> =
        entries.filter { (key, value) -> typeOf(key)?.matches(value) ?: true }
}
