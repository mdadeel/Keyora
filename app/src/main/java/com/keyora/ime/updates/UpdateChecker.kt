package com.keyora.ime.updates

import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import javax.xml.parsers.DocumentBuilderFactory

internal data class UpdateInfo(
    val tag: String,
    val version: String,
    val notes: String,
    val releaseUrl: String,
    val apkUrl: String = "",
    /** Milliseconds; 0 when the feed doesn't say. */
    val publishedAt: Long = 0
)

internal sealed interface UpdateCheck {
    data class Available(val info: UpdateInfo) : UpdateCheck
    data object UpToDate : UpdateCheck
    data object Failed : UpdateCheck
}

/**
 * Checks Keyora's public GitHub release Atom feed. The Atom feed has no API rate limit,
 * so update checks keep working on shared mobile IPs.
 */
internal object UpdateChecker {
    private const val FEED_URL = "https://github.com/mdadeel/Keyora/releases.atom"
    private const val ATOM_NS = "http://www.w3.org/2005/Atom"
    private const val RELEASE_PREFIX = "https://github.com/mdadeel/Keyora/releases/tag/"
    private const val DOWNLOAD_PREFIX = "https://github.com/mdadeel/Keyora/releases/download/"
    /** "v1.3.0", not "v1.3.0-beta1". */
    private val STABLE_TAG = Regex("""[vV]?\d+(\.\d+)*""")
    private val VERSION_PREFIX = Regex("""^[vV]?(\d+(?:\.\d+)*)""")
    private val MANY_SPACES = Regex("\\s+")
    private val INSTALL_HEADING = Regex("(?i)<h[1-6][^>]*>\\s*Install\\b.*")
    private val LINE_BREAK = Regex("(?i)<br\\s*/?>")
    private val PARAGRAPH_TAG = Regex("(?i)<(p|h[1-6])\\b[^>]*>")
    private val LIST_ITEM = Regex("(?i)<li\\b[^>]*>")
    private val HTML_TAG = Regex("<[^>]+>")
    private val EXTRA_NEWLINES = Regex("\n{3,}")

    fun check(currentVersion: String): UpdateCheck {
        val info = fetch()?.let(::parse) ?: return UpdateCheck.Failed
        return if (isNewer(info.tag, currentVersion)) UpdateCheck.Available(info) else UpdateCheck.UpToDate
    }

    internal fun parse(feed: String): UpdateInfo? = runCatching {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            isExpandEntityReferences = false
        }
        val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(feed)))
        val entries = doc.getElementsByTagNameNS(ATOM_NS, "entry")
        // The feed is sorted by date and also lists test releases, so pick the highest finished version
        (0 until entries.length).mapNotNull { release(entries.item(it) as Element) }
            .reduceOrNull { best, next -> if (isNewer(next.tag, best.tag)) next else best }
    }.getOrNull()

    private fun release(entry: Element): UpdateInfo? {
        val links = entry.getElementsByTagNameNS(ATOM_NS, "link")
        val link = (0 until links.length).map { links.item(it) as Element }.firstOrNull { element ->
            val rel = element.getAttribute("rel")
            rel.isEmpty() || rel == "alternate"
        } ?: return null
        val href = link.getAttribute("href").trim()
        if (!href.startsWith(RELEASE_PREFIX)) return null
        val tag = href.removePrefix(RELEASE_PREFIX).substringBefore("/").substringBefore("?").trim()
        if (!STABLE_TAG.matches(tag)) return null
        val content = entry.getElementsByTagNameNS(ATOM_NS, "content").item(0)?.textContent
            ?: entry.getElementsByTagNameNS(ATOM_NS, "summary").item(0)?.textContent.orEmpty()
        val version = tag.removePrefix("v").removePrefix("V")
        return UpdateInfo(
            tag = tag,
            version = version,
            notes = plainText(content),
            releaseUrl = href,
            apkUrl = "$DOWNLOAD_PREFIX$tag/keyora-$version.apk",
            publishedAt = runCatching {
                java.time.Instant.parse(entry.getElementsByTagNameNS(ATOM_NS, "updated").item(0).textContent.trim()).toEpochMilli()
            }.getOrDefault(0)
        )
    }

    internal fun isNewer(latestTag: String, currentVersion: String): Boolean {
        val latest = versionParts(latestTag) ?: return false
        val current = versionParts(currentVersion) ?: return false
        for (i in 0 until maxOf(latest.size, current.size)) {
            val l = latest.getOrElse(i) { 0 }
            val c = current.getOrElse(i) { 0 }
            if (l != c) return l > c
        }
        return false
    }

    private fun versionParts(raw: String): List<Int>? {
        val match = VERSION_PREFIX.find(raw.trim()) ?: return null
        return match.groupValues[1].split('.').map { it.toIntOrNull() ?: return null }
    }

    private fun plainText(html: String): String = html
        .replace(MANY_SPACES, " ")
        // How to install by hand is only for people reading the release page
        .replace(INSTALL_HEADING, "")
        .replace(LINE_BREAK, "\n")
        .replace(PARAGRAPH_TAG, "\n\n")
        .replace(LIST_ITEM, "\n• ")
        .replace(HTML_TAG, "")
        .replace("&nbsp;", " ")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&amp;", "&")
        .lineSequence().joinToString("\n") { it.trim() }.replace(EXTRA_NEWLINES, "\n\n").trim()

    private fun fetch(): String? = runCatching {
        val conn = (URL(FEED_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("Accept", "application/atom+xml")
            setRequestProperty("User-Agent", "Keyora-Android")
        }
        try {
            if (conn.responseCode in 200..299) conn.inputStream.bufferedReader().use { it.readText() } else null
        } finally {
            conn.disconnect()
        }
    }.getOrNull()
}
