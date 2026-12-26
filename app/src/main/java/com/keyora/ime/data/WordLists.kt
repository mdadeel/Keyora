package com.keyora.ime.data

import android.content.Context
import com.keyora.ime.features.Language
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/**
 * Word lists of the languages the user added. Each is downloaded once from Keyora's GitHub repository, checked
 * against the checksum in languages.txt and kept in private storage; after that typing never needs the internet.
 */
object WordLists {
    // shortcut: a list already on the phone isn't replaced when a new app version has a better one; compare checksums then
    private const val BASE = "https://raw.githubusercontent.com/mdadeel/Keyora/words-1/languages/"

    fun has(context: Context, language: Language): Boolean = file(dir(context), language).exists()

    fun open(context: Context, language: Language): BufferedReader = read(file(dir(context), language))

    fun remove(context: Context, language: Language) {
        file(dir(context), language).delete()
    }

    fun download(context: Context, language: Language): Result<Unit> = fetch(dir(context), language)

    private fun dir(context: Context) = File(context.filesDir, "languages")

    internal fun file(dir: File, language: Language) = File(dir, "${language.code}.txt.gz")

    internal fun read(file: File): BufferedReader = GZIPInputStream(file.inputStream()).bufferedReader()

    /** Fails with [IOException] when there is no connection, anything else when the file isn't the expected one. */
    internal fun fetch(dir: File, language: Language, base: String = BASE): Result<Unit> = runCatching {
        val target = file(dir, language)
        val temp = File(dir, "${target.name}.part")
        val conn = (URL(base + target.name).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", "Keyora-Android")
        }
        try {
            check(conn.responseCode == 200) { "GitHub returned ${conn.responseCode}" }
            // One byte more than expected is enough to know it's the wrong file
            val bytes = ByteArray(language.bytes + 1)
            var size = 0
            conn.inputStream.use { while (size < bytes.size) size += it.read(bytes, size, bytes.size - size).takeIf { n -> n > 0 } ?: break }
            val sha = MessageDigest.getInstance("SHA-256").apply { update(bytes, 0, size) }.digest().joinToString("") { "%02x".format(it) }
            check(sha == language.sha256) { "Wrong checksum" }
            dir.mkdirs()
            temp.outputStream().use { it.write(bytes, 0, size) }
            if (!temp.renameTo(target)) throw IllegalStateException("Couldn't save the list")
        } finally {
            conn.disconnect()
            temp.delete()
        }
    }
}
