package com.keyora.ime.ai

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.KeyStore

/**
 * Direct device-to-provider OpenAI-compatible BYOK client.
 * API keys are stored encrypted with Android Keystore; zero developer middleman servers.
 */
class ByokAiClient(context: Context) {
    private val securePrefs = try {
        open(context)
    } catch (e: Exception) {
        // Some phones lose or damage their Keystore key. Nothing can read the old values then, and without a
        // fresh start Settings would crash every time it opens. The user only has to paste the API key again.
        Log.w("Keyora", "AI settings can't be read; starting over", e)
        context.deleteSharedPreferences(FILE)
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(MasterKey.DEFAULT_MASTER_KEY_ALIAS) }
        open(context)
    }

    private fun open(context: Context): SharedPreferences = EncryptedSharedPreferences.create(
        context,
        FILE,
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    var baseUrl: String
        get() = securePrefs.getString("base_url", "https://openrouter.ai/api/v1") ?: "https://openrouter.ai/api/v1"
        set(v) = securePrefs.edit().putString("base_url", v.trimEnd('/')).apply()

    var model: String
        get() = securePrefs.getString("model", "openai/gpt-4o-mini") ?: "openai/gpt-4o-mini"
        set(v) = securePrefs.edit().putString("model", v.trim()).apply()

    var apiKey: String
        get() = securePrefs.getString("api_key", "") ?: ""
        set(v) = securePrefs.edit().putString("api_key", v.trim()).apply()

    val isConfigured: Boolean
        get() = apiKey.isNotBlank()

    suspend fun rewrite(text: String, instruction: String): Result<String> = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext Result.failure(IllegalStateException("Add an API key in Keyora settings first."))
        if (!isHttpsUrl(baseUrl)) return@withContext Result.failure(IllegalArgumentException("Base URL must start with https://."))
        if (text.isBlank()) return@withContext Result.failure(IllegalArgumentException("No text to rewrite."))

        val body = JSONObject().apply {
            put("model", model)
            put("temperature", 0.3)
            put("messages", JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", "Rewrite the user's text per instruction. Return ONLY the rewritten text."))
                put(JSONObject().put("role", "user").put("content", "Instruction: $instruction\n\nText:\n$text"))
            })
        }

        val conn = (URL("$baseUrl/chat/completions").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = 20_000
            doOutput = true
            instanceFollowRedirects = false
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Content-Type", "application/json")
        }

        return@withContext try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code == 401 || code == 403) {
                Result.failure(KeyRefused("${URL(baseUrl).host} refused your API key (error $code). Check it in Keyora's settings."))
            } else if (code !in 200..299) {
                Result.failure(RuntimeException("AI HTTP $code${if (raw.isNotBlank()) ": ${raw.take(180)}" else ""}"))
            } else {
                val content = JSONObject(raw)
                    .optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    // A JSON null would come out as the word "null"
                    ?.takeUnless { it.isNull("content") }
                    ?.optString("content")
                    ?.trim()
                if (content.isNullOrEmpty()) {
                    Result.failure(RuntimeException("The provider returned an empty reply."))
                } else {
                    Result.success(content)
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            conn.disconnect()
        }
    }

    /** Verifies the URL and API key without sending any typed text. */
    suspend fun testConnection(url: String = baseUrl, key: String = apiKey): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim().trimEnd('/')
        val cleanKey = key.trim()
        if (!isHttpsUrl(cleanUrl)) return@withContext Result.failure(IllegalArgumentException("Base URL must start with https://."))
        if (cleanKey.isBlank()) return@withContext Result.failure(IllegalStateException("Paste an API key first."))
        val conn = (URL(checkUrl(cleanUrl)).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 10_000
            instanceFollowRedirects = false
            setRequestProperty("Authorization", "Bearer $cleanKey")
        }
        try {
            val code = conn.responseCode
            when {
                code in 200..299 -> Result.success(Unit)
                code == 401 || code == 403 -> Result.failure(KeyRefused("${URL(cleanUrl).host} refused your API key (error $code)."))
                else -> Result.failure(RuntimeException("Server returned HTTP $code"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            conn.disconnect()
        }
    }

    /** The provider said no to the key itself, so trying again won't help. */
    class KeyRefused(message: String) : Exception(message)

    companion object {
        private const val FILE = "keyora_ai_secrets"

        /** An address that answers only to a working key. OpenRouter lists its models to anyone. */
        internal fun checkUrl(base: String) = if (URI(base).host.equals("openrouter.ai", ignoreCase = true)) "$base/key" else "$base/models"

        fun isHttpsUrl(url: String): Boolean {
            val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
            return uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
        }
    }
}
