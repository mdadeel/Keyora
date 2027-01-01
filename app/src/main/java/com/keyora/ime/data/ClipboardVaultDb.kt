package com.keyora.ime.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri

data class ClipItem(
    val id: Long,
    val text: String,
    val type: String,
    val pinned: Boolean,
    val createdAt: Long,
    /** Stored image name for [ClipImages]; null for text. */
    val file: String? = null,
    val mime: String? = null
) {
    val isImage: Boolean get() = file != null
    val label: String get() = if (isImage) "Photo" else text
}

/**
 * Permanent Clipboard Vault — never auto-deletes or caps items.
 * Users explicitly pin, search, or manually delete entries.
 */
class ClipboardVaultDb(context: Context) : SQLiteOpenHelper(context, "keyora_vault.db", null, 2) {

    val images = ClipImages(context)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS clips (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                text TEXT NOT NULL UNIQUE,
                type TEXT NOT NULL DEFAULT 'text',
                pinned INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                file TEXT,
                mime TEXT
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE clips ADD COLUMN file TEXT")
            db.execSQL("ALTER TABLE clips ADD COLUMN mime TEXT")
        }
    }

    /** Saves copied text; returns null when it is blank, too large for SQLite's CursorWindow, or looks sensitive. */
    fun save(raw: String, skipOtp: Boolean): ClipItem? {
        val text = raw.trim()
        if (!canSave(text, skipOtp)) return null
        return upsert(text, detectType(text), null, null)
    }

    fun saveImage(file: String, mime: String): ClipItem? = upsert("image:$file", "image", file, mime)

    /** Imports and saves a copied image under one lock, so orphan cleanup can't delete a file awaiting its row. */
    fun saveImageFrom(uri: Uri, mimeHint: String?): ClipItem? = synchronized(imageLock) {
        val imported = images.import(uri, mimeHint) ?: return null
        images.thumbnail(imported.file.name)
        saveImage(imported.file.name, imported.mime)
    }

    /** Removes copied image files left behind by a crash before their database row was written. */
    fun deleteOrphanImages() {
        synchronized(imageLock) {
            val referenced = query("WHERE file IS NOT NULL", emptyArray()).mapNotNull { it.file }.toSet()
            images.deleteOrphans(referenced)
        }
    }

    /** Copying something again moves it to the top but keeps its pin. */
    private fun upsert(text: String, type: String, file: String?, mime: String?): ClipItem? {
        val values = ContentValues().apply {
            put("text", text)
            put("type", type)
            put("created_at", System.currentTimeMillis())
            put("file", file)
            put("mime", mime)
        }
        val db = writableDatabase
        db.beginTransaction()
        try {
            if (db.update("clips", values, "text = ?", arrayOf(text)) == 0) {
                // Ignore a concurrent insert of the same text; the follow-up update applies our values
                db.insertWithOnConflict("clips", null, values, SQLiteDatabase.CONFLICT_IGNORE)
                db.update("clips", values, "text = ?", arrayOf(text))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return query("WHERE text = ?", arrayOf(text)).firstOrNull()
    }

    fun count(): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM clips", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    /** The clip copied last, pinned or not. */
    fun latest(): ClipItem? = query("ORDER BY created_at DESC LIMIT 1", emptyArray()).firstOrNull()

    /** The image copied last, pinned or not, without scanning text clips. */
    fun latestImage(): ClipItem? = query("WHERE file IS NOT NULL ORDER BY created_at DESC LIMIT 1", emptyArray()).firstOrNull()

    /** [filter] is "all", "pinned", or a clip type. */
    fun list(query: String = "", limit: Int = 200, filter: String = "all"): List<ClipItem> {
        val where = mutableListOf<String>()
        val args = mutableListOf<String>()
        if (query.isNotBlank()) {
            where += "((file IS NULL AND text LIKE ?) OR (file IS NOT NULL AND 'photo image picture' LIKE ?))"
            repeat(2) { args += "%$query%" }
        }
        when (filter) {
            "all" -> Unit
            "pinned" -> where += "pinned = 1"
            "text" -> where += "type IN ('text', 'code')"
            else -> { where += "type = ?"; args += filter }
        }
        val clause = if (where.isEmpty()) "" else "WHERE " + where.joinToString(" AND ")
        return query("$clause ORDER BY pinned DESC, created_at DESC LIMIT $limit", args.toTypedArray())
    }

    private fun query(tail: String, args: Array<String>): List<ClipItem> {
        val items = mutableListOf<ClipItem>()
        readableDatabase.rawQuery("SELECT id, text, type, pinned, created_at, file, mime FROM clips $tail", args).use { c ->
            while (c.moveToNext()) {
                items += ClipItem(
                    id = c.getLong(0),
                    text = c.getString(1),
                    type = c.getString(2),
                    pinned = c.getInt(3) == 1,
                    createdAt = c.getLong(4),
                    file = c.getString(5),
                    mime = c.getString(6)
                )
            }
        }
        return items
    }

    fun togglePin(id: Long, pinned: Boolean) {
        val values = ContentValues().apply { put("pinned", if (pinned) 1 else 0) }
        writableDatabase.update("clips", values, "id = ?", arrayOf(id.toString()))
    }

    fun delete(id: Long) {
        query("WHERE id = ?", arrayOf(id.toString())).firstOrNull()?.file?.let(images::delete)
        writableDatabase.delete("clips", "id = ?", arrayOf(id.toString()))
    }

    fun clearAll() {
        writableDatabase.delete("clips", null, null)
        images.deleteAll()
    }

    /** Deletes unpinned clips older than [cutoffMs]. Returns how many were removed. */
    fun pruneOlderThan(cutoffMs: Long): Int {
        val expired = query("WHERE pinned = 0 AND created_at < ?", arrayOf(cutoffMs.toString()))
        if (expired.isEmpty()) return 0
        expired.forEach { it.file?.let(images::delete) }
        return writableDatabase.delete("clips", "pinned = 0 AND created_at < ?", arrayOf(cutoffMs.toString()))
    }

    private fun detectType(text: String): String = when {
        URL_REGEX.containsMatchIn(text) -> "link"
        CODE_REGEX.containsMatchIn(text) -> "code"
        else -> "text"
    }

    companion object {
        /** Serializes image imports with orphan cleanup across vault instances. */
        private val imageLock = Any()
        private val URL_REGEX = Regex("^https?://", RegexOption.IGNORE_CASE)
        private val CODE_REGEX = Regex("[{};=<>]|\\bgit |\\bnpm |\\bSELECT ", RegexOption.IGNORE_CASE)
        private val DIGITS_REGEX = Regex("^(\\d{4,8}|\\d{3}[- ]\\d{3})$")
        private val OTP_REGEX = Regex("""(?i)\b(?:code|otp|pin|passcode|verification)(?:\s+is)?\s*[:#-]?\s*\d{4,8}\b|\b\d{4,8}\s+is\s+your\b.{0,40}\b(?:code|otp|pin|passcode)\b""")
        private val SECRET_REGEX = Regex(
            """(?i)password|\botp\b|secret|-----BEGIN [A-Z ]*PRIVATE KEY-----|""" +
                """\bbearer\s+[a-z0-9._\-]{20,}|""" +
                """\b(?:sk|pk|rk|gsk)_(?:live_|test_)?[a-z0-9]{16,}|\bsk-[a-z0-9_\-]{20,}|""" +
                """\b(?:ghp|gho|ghu|ghs|ghr)_[a-z0-9]{20,}|\bgithub_pat_[a-z0-9_]{20,}|""" +
                """\bglpat-[a-z0-9_\-]{20,}|\bAKIA[0-9A-Z]{16}\b|\bAIza[a-z0-9_\-]{30,}|\bxox[a-z]-[a-z0-9\-]{10,}|""" +
                """\beyJ[a-z0-9_\-]{8,}\.[a-z0-9_\-]{8,}\.[a-z0-9_\-]{8,}"""
        )

        fun isOtpCode(text: String): Boolean {
            val trimmed = text.trim()
            return OTP_REGEX.containsMatchIn(trimmed) || DIGITS_REGEX.matches(trimmed)
        }

        /** Keeps rows well under Android SQLite's 2 MB CursorWindow limit. */
        const val MAX_CLIP_CHARS = 100_000

        internal fun canSave(trimmed: String, skipOtp: Boolean): Boolean =
            trimmed.isNotEmpty() && trimmed.length <= MAX_CLIP_CHARS && !(skipOtp && isSensitive(trimmed))

        internal fun isSensitive(text: String): Boolean =
            isOtpCode(text) || SECRET_REGEX.containsMatchIn(text)
    }
}
