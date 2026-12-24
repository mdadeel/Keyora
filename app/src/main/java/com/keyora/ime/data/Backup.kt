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
        val edit = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear()
        prefs.keys().forEach { key ->
            val v = prefs.getJSONObject(key)
            when {
                v.has("b") -> edit.putBoolean(key, v.getBoolean("b"))
                v.has("i") -> edit.putInt(key, v.getInt("i"))
                v.has("l") -> edit.putLong(key, v.getLong("l"))
                v.has("f") -> edit.putFloat(key, v.getDouble("f").toFloat())
                v.has("s") -> edit.putString(key, v.getString("s"))
                v.has("set") -> v.getJSONArray("set").let { a -> edit.putStringSet(key, (0 until a.length()).map(a::getString).toSet()) }
            }
        }
        edit.apply()
        UserModel.shared(context).import(root.optString("words"))
        // Copied text is added to what is already here, never replacing it
        root.optJSONArray("clips")?.let { clips ->
            ClipboardVaultDb(context).use { db ->
                for (i in 0 until clips.length()) {
                    val c = clips.getJSONObject(i)
                    val item = db.save(c.optString("text"), skipOtp = false) ?: continue
                    if (c.optBoolean("pinned")) db.togglePin(item.id, true)
                }
            }
        }
    }

    private const val PREFS = "keyora_prefs"
}
