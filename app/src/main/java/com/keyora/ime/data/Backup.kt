package com.keyora.ime.data

import android.content.Context
import com.keyora.ime.features.UserModel
import org.json.JSONArray
import org.json.JSONObject

/**
 * One file with the settings (theme, layout, typing, text shortcuts) and everything Keyora learned.
 * Copied text goes in only when asked ([withClips]); copied photos and the AI key always stay on this phone.
 */
object Backup {
    private const val FORMAT = 1

    fun export(context: Context, withClips: Boolean = false): String {
        val prefs = JSONObject()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all.forEach { (key, value) ->
            // The custom background photo file isn't bundled in the backup JSON
            if (key == "bg_photo") {
                prefs.put(key, JSONObject().put("b", false))
                return@forEach
            }
            prefs.put(key, JSONObject().apply {
                when (value) {
                    is Boolean -> put("b", value)
                    is Int -> put("i", value)
                    is Long -> put("l", value)
                    is Float -> put("f", value.toDouble())
                    is String -> put("s", value)
                    is Set<*> -> put("set", JSONArray(value.map { it.toString() }))
                }
            })
        }
        return JSONObject()
            .put("keyora_backup", FORMAT)
            .put("prefs", prefs)
            .put("words", UserModel.shared(context).export())
            .apply {
                if (withClips) put("clips", JSONArray().apply {
                    ClipboardVaultDb(context).use { db ->
                        db.list(limit = Int.MAX_VALUE).filter { !it.isImage }.forEach { put(JSONObject().put("text", it.text).put("pinned", it.pinned)) }
                    }
                })
            }
            .toString(1)
    }

    /** Restores a file made by [export]. Throws IllegalArgumentException for anything else, changing nothing. */
    fun restore(context: Context, text: String) {
        val root = runCatching { JSONObject(text) }.getOrNull()
        require(root != null && root.optInt("keyora_backup") in 1..FORMAT) { "This isn't a Keyora backup" }
        val prefs = root.optJSONObject("prefs") ?: throw IllegalArgumentException("Backup is missing settings")
        // Read the whole file before changing anything, so a damaged part can't leave a half-restored keyboard.
        // Entries that can't be read, or that have another type than the setting is read with, are skipped
        val values = BackupPrefs.restorable(
            prefs.keys().asSequence().mapNotNull { key -> decode(prefs.optJSONObject(key))?.let { key to it } }.toMap()
        )
        // Restoring without this would wipe everything Keyora learned
        val words = root.opt("words") as? String ?: throw IllegalArgumentException("Backup is missing learned words")
        val clips = root.optJSONArray("clips")?.let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { it.optString("text") to it.optBoolean("pinned") }
        }
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val localLastClipAt = sp.getLong("last_clip_copy_at", 0L)
        val edit = sp.edit().clear()
        values.forEach { (key, value) ->
            if (key == "last_clip_copy_at") return@forEach
            when (value) {
                is Boolean -> edit.putBoolean(key, value)
                is Int -> edit.putInt(key, value)
                is Long -> edit.putLong(key, value)
                is Float -> edit.putFloat(key, value)
                is String -> edit.putString(key, value)
                is Set<*> -> edit.putStringSet(key, value.filterIsInstance<String>().toSet())
            }
        }
        if (localLastClipAt > 0L) edit.putLong("last_clip_copy_at", localLastClipAt)
        edit.apply()
        UserModel.shared(context).import(words)
        // Copied text is added to what is already here, never replacing it
        clips?.let { list ->
            ClipboardVaultDb(context).use { db ->
                list.forEach { (clipText, pinned) ->
                    val item = db.save(clipText, skipOtp = false) ?: return@forEach
                    if (pinned) db.togglePin(item.id, true)
                }
            }
        }
    }

    /** One setting as [export] wrote it, or null for an entry that isn't one. */
    private fun decode(v: JSONObject?): Any? {
        if (v == null) return null
        return runCatching {
            when {
                v.has("b") -> v.getBoolean("b")
                v.has("i") -> v.getInt("i")
                v.has("l") -> v.getLong("l")
                v.has("f") -> v.getDouble("f").toFloat()
                v.has("s") -> v.getString("s")
                v.has("set") -> v.getJSONArray("set").let { a -> (0 until a.length()).map(a::getString).toSet() }
                else -> null
            }
        }.getOrNull()
    }

    private const val PREFS = "keyora_prefs"
}
