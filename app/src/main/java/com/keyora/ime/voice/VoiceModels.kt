package com.keyora.ime.voice

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import android.util.Log
import com.keyora.ime.theme.KeyoraPrefs
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPInputStream

/** One file to download. [bytes] and [sha256] describe the packed download. */
open class VoiceFile(val name: String, val bytes: Long, val sha256: String)

/** A speech model and the languages it writes, by the detector's names for them. */
class VoicePack(name: String, languages: String, bytes: Long, sha256: String) : VoiceFile(name, bytes, sha256) {
    val languages = languages.split(' ')
}

/**
 * Speech models for voice typing on the phone: TinyASR by Telegram (Apache-2.0). The first tap on Voice offers the one for the
 * keyboard's language; it is downloaded once, checked and kept in private storage. Others follow when the user adds them.
 */
object VoiceModels {
    /** One fixed revision, so the files can only be the ones the checksums are for. */
    private const val BASE = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/"
    /** Tells speech from silence; every model needs it. */
    private val VAD = VoiceFile("silero_vad.onnx", 1936861, "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13")
    /** Hears which language is spoken. */
    private val DETECTOR = VoiceFile("tinylid.bin", 3877996, "40237963d6012b31ac8a62a3efe887f0a1a1a07ed6dd99bf0b3e48b739029876")
    val PACKS = listOf(
        VoicePack("bn.tzf", "bn", 35834382, "acf676cdf33b97072f83224a5af7af105f1a4d86d7e448b6a4afc5d387cba791"),
        VoicePack("en-es-it-pt.tzf", "en es it pt", 32201841, "7f2dcfcf16abd076769291aff538afa48ae08697c1ec69b90c7b9896f28b2e20"),
        VoicePack("hi-mr-ur.tzf", "hi mr ur", 31845582, "e3e961db0dfb0fc7508b70015280a1e7aae97d5a458840ca08b7d475e59a94ed"),
        VoicePack("am.tzf", "am", 36730123, "51a75b6df8bdc1b1d220015c5a9849499dfe63b8e1c59b7e9d4fa5777f6bb827"),
        VoicePack("ar.tzf", "ar", 31288180, "ab77dcb6a17fd2b4b0d0ecf1534f6b1147ab28dbabcd6e5a4c4340bdd5eeb4e3"),
        VoicePack("be.tzf", "be", 36771925, "550c75a2e67f7d9a8f9a294a30d174ea3d4e6823035ce7905581f034c406f744"),
        VoicePack("bg-sr-hr-bs-sl-mk.tzf", "bg sr hr bs sl mk", 36792910, "5a0818f88129b4ca15a6e5684901329a056661d9b8b8025d69ac8bb242d9d189"),
        VoicePack("el.tzf", "el", 35845004, "d3f8672c1908d2bcc34c92ee33b32ea89deea0c0e94559b923d5b4a7f3cc2361"),
        VoicePack("en-km.tzf", "km", 30127841, "3c967ecf85208ef859f8610084df306b844f01a82f072aeda1413f960774d590"),
        VoicePack("en-ru-uk.tzf", "ru uk", 33400935, "5215d4e6c90b9c119f1267862d83833ba5b6ea9c28c5df4ebefe4265e26f2f53"),
        VoicePack("fa.tzf", "fa", 35815690, "88dce8f9af55e337f325834222808017fe5764a35e5a8ac52375b4779808e71f"),
        VoicePack("fr-de.tzf", "fr de", 32274593, "bad824503ae2250abab9004e36e863746e540209e01200a2294314e185a6b226"),
        VoicePack("gu-bn-pa-si-or-as.tzf", "gu pa si or as", 38290793, "5199fb8981ed019731d7baa1b078043607814b9c10ee76f0ef741a4583d9c83d"),
        VoicePack("he.tzf", "he", 37799563, "dcda824d137c690816796803af6dfccaab82beb3a1d9387e446803b12aa2d365"),
        VoicePack("hu-fi-et.tzf", "hu fi et", 37774766, "1a9748a89206e1dd0d34111d36e9c26e6ce81118da9258287601adcaaebca353"),
        VoicePack("id-ms.tzf", "id ms", 31307736, "5f4dc3a9a59b4ffbac3dfcef3cbd487c1859cb3967f38c1400e7a85230ae7eac"),
        VoicePack("ja.tzf", "ja", 38764152, "a45ae9ceefd835f445129186d305162ee40a2c7603b2c8bd762e4a51cbb303d7"),
        VoicePack("ka-hy.tzf", "ka hy", 36813389, "28977ea8f4dae34968e1bc8f717dc8c34773fdbad97e5991c4fa369e22e5d73b"),
        VoicePack("kk-ky.tzf", "kk ky", 37766858, "9af0bc3bb49824d7c5e02a9f81118b19d5d8984af75479a8ab18e8e0ccc7bd12"),
        VoicePack("ko.tzf", "ko", 37771646, "90628502ceb88b0d06f7d47a0d01f2a2c5be7ff5df940050c8a58837396a24f0"),
        VoicePack("ku.tzf", "ku-Kurmanji ku-Sorani", 36787158, "142e1985f19571e75761fecd7d40d27d67f6c21090e4245cdebbb28205b08ae8"),
        VoicePack("lt-lv.tzf", "lt lv", 36807639, "908d833e27a77289c20ff114b9567e45836d33eb7b79af037df649906b7d6991"),
        VoicePack("mn.tzf", "mn", 36715471, "4ad0c074a4996f2e7de27a96504b5967fb53dc218b1c701c7c7b34d87f50f295"),
        VoicePack("my.tzf", "my", 35838550, "d0deec7b8c745e5f66424c3b98e745d300b0c5f881372a040216dfcbdffda7ce"),
        VoicePack("nl-sv-no-da-is-af.tzf", "nl sv no da is af", 38278216, "f3953e13b986071c11fc333ae6d9ca973fc0a67e9364fb5203e4ac7082e8d234"),
        VoicePack("pl-cs-sk.tzf", "pl cs sk", 31813763, "66ecf9a7b787e9dc77e8b1eb56357e38f309101ea8c531825b34961f8da891fd"),
        VoicePack("ro-sq.tzf", "ro sq", 36809390, "3ded1e7a2330cf38ebabbf1521d90f91ab6f3c32fbf01be009910fc190546d91"),
        VoicePack("ta-te-kn-ml.tzf", "ta te kn ml", 38749394, "650a602c38c3472f0edc7aed79419fa059dc1b8887dc2e49e2333503add04853"),
        VoicePack("tg.tzf", "tg", 36742394, "362f72d70df36b7c7dfeb78b440165d2c3035468dcb39eed0997aa371ebe2f69"),
        VoicePack("th-lo.tzf", "th lo", 36804870, "0293cfe94a3a344c308365e348570427d6436f7bcc737da961d69eedc4c2b7d8"),
        VoicePack("tk.tzf", "tk", 36778359, "17c8a03f92f6a80f3d20536fea81b685b8fe801f7b2226c767cf0f27fb27c967"),
        VoicePack("tr-az.tzf", "tr az", 31313496, "8c24de3262e4615cb0734a32be7ebf9e48eaddf60d9a9bfd4f95d16bb0691a78"),
        VoicePack("tt-ba.tzf", "tt ba", 37754681, "3417ec872ce7cd9fff0935534a01d788d05b66d5c3e1b6c84f2b46d020442052"),
        VoicePack("uz.tzf", "uz", 34192838, "28593eb4d94907077162a508c3953913e25ee1ae7e1c49888812e86e4a955546"),
        VoicePack("vi.tzf", "vi", 36794068, "57435cb0ccc03aabd571b15fe550dcb5474f7abc75d4e7f541aaa7d5cf6d25fe"),
        VoicePack("yue.tzf", "yue", 39728127, "8e7cce5aed5c546930259bb7f0eb5073b72194c2a403775b5b30e00c32fec29e"),
        VoicePack("zh.tzf", "zh", 37248428, "533cd1ccf30fc6f4e0308dfa81f80f0323bacc51a927c1850a24e7a8e176bb59"),
    )
    /** Bangla, English and Hindi, with the languages that share their models: often mixed into what people say. */
    val EVERYDAY = PACKS.take(3)

    /** What phones sold as 4 GB report at least. */
    private const val ENOUGH_RAM = 3_300_000_000L
    /** A model and the detector take about 80 MB while listening. */
    private const val FREE_RAM = 120_000_000L

    /** Whether this phone is up to it at all; the others keep using their own speech service. */
    fun supported(context: Context): Boolean {
        val am = context.getSystemService(ActivityManager::class.java)
        return Build.SUPPORTED_ABIS.firstOrNull() == "arm64-v8a" && !am.isLowRamDevice && memory(am).totalMem >= ENOUGH_RAM
    }

    /** Whether there is memory to spare right now. */
    fun fits(context: Context): Boolean =
        memory(context.getSystemService(ActivityManager::class.java)).let { !it.lowMemory && it.availMem - it.threshold > FREE_RAM }

    private fun memory(am: ActivityManager) = ActivityManager.MemoryInfo().also(am::getMemoryInfo)

    /** The model that writes [language]. */
    fun pack(language: String): VoicePack? = PACKS.firstOrNull { language in it.languages }

    fun has(context: Context, language: String): Boolean = pack(language)?.let { file(context, it).exists() } == true

    /** A keyboard's [language] as the models call it. */
    fun code(language: String): String = if (language == "banglish") "bn" else if (language.startsWith("pt-")) "pt" else language

    /** Whether someone typing in [language] can speak it to the models that are here; the Bangla one writes English too. */
    fun writes(context: Context, language: String): Boolean =
        ready(context) && (has(context, language) || language == "en" && has(context, "bn"))

    /** Enough is here to listen, in one language at least. */
    fun ready(context: Context): Boolean =
        vad(context).exists() && detector(context).exists() && PACKS.any { file(context, it).exists() }

    /** What is still to download before someone who types in [languages] can speak. Any one model will do, but the বাংলা keyboard needs its own; more are the user's choice. */
    fun missing(context: Context, languages: List<String>): List<VoiceFile> =
        (listOf(VAD, DETECTOR) + if (PACKS.any { file(context, it).exists() } && (languages.first() != "bn" || has(context, "bn"))) emptyList() else listOf(first(languages)))
            .filterNot { file(context, it).exists() }

    /** The language in use, but Bangla before English: its model writes fair English too. */
    internal fun first(languages: List<String>): VoicePack =
        (if (languages.first() == "en" && "bn" in languages) pack("bn") else languages.firstNotNullOfOrNull(::pack)) ?: EVERYDAY[1]

    fun file(context: Context, file: VoiceFile) = File(File(context.filesDir, "voice"), file.name)
    fun vad(context: Context) = file(context, VAD)
    fun detector(context: Context) = file(context, DETECTOR)

    /** The keyboard's languages, as the models call them, the one in use first. */
    fun languages(prefs: KeyoraPrefs): List<String> {
        val all = (listOf(prefs.language) + prefs.languages).map(::code)
        return (if (prefs.bangla) listOf("bn") + all else all).distinct()
    }

    /** The model to offer someone who taps Voice while typing in [language]: null when it is here, coming, already offered, or there is none. */
    fun toOffer(context: Context, prefs: KeyoraPrefs, language: String): VoicePack? =
        pack(language)?.takeIf { language !in prefs.voiceOffered && it.name !in coming && supported(context) && !(prefs.voiceTest && writes(context, language)) }

    /** What [pack] costs to download, with what every model needs. */
    fun bytes(context: Context, pack: VoicePack): Long = listOf(VAD, DETECTOR, pack).filterNot { file(context, it).exists() }.sumOf { it.bytes }

    private val worker by lazy { Executors.newSingleThreadExecutor() }
    private val fetching = AtomicBoolean()
    private val coming = ConcurrentHashMap.newKeySet<String>()

    /** On its way right now. */
    fun isDownloading(pack: VoicePack) = pack.name in coming

    /** Saved on disk and ready. */
    fun isInstalled(context: Context, pack: VoicePack) = file(context, pack).exists()

    /** Here, or on its way. */
    fun added(context: Context, pack: VoicePack) = isDownloading(pack) || isInstalled(context, pack)

    /** Total disk space currently used by downloaded voice models. */
    fun usedBytes(context: Context): Long = File(context.filesDir, "voice").listFiles()?.sumOf { it.length() } ?: 0L

    /** Quietly downloads what is missing while this is on. Waits for Wi-Fi: on mobile data it does nothing until it is called again. */
    fun fetchMissing(context: Context) {
        val app = context.applicationContext
        val prefs = KeyoraPrefs(app)
        if (!prefs.voiceTest || coming.isNotEmpty() || !supported(app) || onMobileData(app)) return
        val files = missing(app, languages(prefs))
        if (files.isEmpty() || !fetching.compareAndSet(false, true)) return
        files.mapTo(coming) { it.name }
        worker.execute {
            try {
                files.all { download(app, prefs, it) }
            } finally {
                coming -= files.map { it.name }.toSet()
                fetching.set(false)
            }
        }
    }

    /** Downloads the model the user asked for and what every model needs, on any connection. */
    fun fetch(context: Context, pack: VoicePack, onDone: ((Boolean) -> Unit)? = null) {
        val app = context.applicationContext
        val prefs = KeyoraPrefs(app)
        coming += pack.name
        worker.execute {
            val done = listOf(VAD, DETECTOR, pack).all { download(app, prefs, it) }
            coming -= pack.name
            // The connection broke: the next tap on Voice offers it again
            if (!done && prefs.voiceTest) prefs.voiceOffered -= pack.languages.toSet()
            onDone?.let { cb -> android.os.Handler(android.os.Looper.getMainLooper()).post { cb(done) } }
        }
    }

    fun remove(context: Context, pack: VoicePack, onDone: (() -> Unit)? = null) {
        val file = file(context, pack)
        worker.execute {
            file.delete()
            onDone?.let { cb -> android.os.Handler(android.os.Looper.getMainLooper()).post(cb) }
        }
    }

    /** Frees the space again. */
    fun remove(context: Context) {
        val dir = File(context.filesDir, "voice")
        worker.execute { dir.deleteRecursively() }
    }

    internal fun onMobileData(context: Context) = context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered

    /** False when it didn't work; the next call tries again. */
    private fun download(context: Context, prefs: KeyoraPrefs, file: VoiceFile): Boolean = runCatching {
        val target = file(context, file)
        if (target.exists()) return@runCatching
        target.parentFile?.mkdirs()
        // Turning this off stops the download too
        fetch(target, file.bytes, file.sha256) { if (!prefs.voiceTest) throw IOException("Turned off") }
    }.onFailure { Log.w("Keyora", "Couldn't download ${file.name}", it) }.isSuccess

    private fun fetch(target: File, bytes: Long, sha256: String, onRead: (Long) -> Unit) {
        val conn = (URL(BASE + target.name + ".gz").openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", "Keyora-Android")
            // Otherwise Android may unpack it before it is checked
            setRequestProperty("Accept-Encoding", "identity")
        }
        try {
            check(conn.responseCode == 200) { "The server returned ${conn.responseCode}" }
            conn.inputStream.use { unpack(it, target, bytes, sha256, onRead) }
        } finally {
            conn.disconnect()
        }
    }

    /** Unpacks the gzip file in [input] into [target], which only appears once all [bytes] of it match [sha256]. */
    internal fun unpack(input: InputStream, target: File, bytes: Long, sha256: String, onRead: (Long) -> Unit = {}) {
        val temp = File(target.path + ".part")
        val digest = MessageDigest.getInstance("SHA-256")
        val counted = object : InputStream() {
            var count = 0L
            override fun read(): Int = input.read().also { if (it >= 0) passed(1) }
            override fun read(b: ByteArray, off: Int, len: Int): Int = input.read(b, off, len).also { if (it > 0) passed(it) }
            private fun passed(n: Int) {
                count += n
                check(count <= bytes) { "The file is too long" }
                onRead(count)
            }
        }
        try {
            val packed = DigestInputStream(counted, digest)
            temp.outputStream().use { GZIPInputStream(packed, 1 shl 16).copyTo(it, 1 shl 16) }
            check(digest.digest().joinToString("") { "%02x".format(it) } == sha256) { "Wrong checksum" }
            check(temp.renameTo(target)) { "Couldn't save the file" }
        } finally {
            temp.delete()
        }
    }
}
