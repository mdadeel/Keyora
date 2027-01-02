package com.keyora.ime.settings

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.keyora.ime.ai.ByokAiClient
import com.keyora.ime.data.Backup
import com.keyora.ime.data.ClipboardVaultDb
import com.keyora.ime.features.KeyFeedback
import com.keyora.ime.features.Languages
import com.keyora.ime.features.UserModel
import com.keyora.ime.theme.KeyoraPrefs
import com.keyora.ime.theme.KeyoraThemes
import com.keyora.ime.theme.KeyoraType
import com.keyora.ime.updates.UpdateInfo
import com.keyora.ime.updates.UpdateInstaller
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class SettingsRoute(val key: String, val title: String) {
    HOME("home", "Keyora"),
    THEME("theme", "Theme"),
    PREFERENCES("preferences", "Layout"),
    KEYS("keys", "Keys"),
    GAMES("games", "Games"),
    TYPING("typing", "Typing"),
    GESTURES("gestures", "Gestures & shortcuts"),
    VOICE("voice", "Voice typing"),
    LANGUAGES("languages", "Languages"),
    WORDS("words", "Your words"),
    FEEDBACK("feedback", "Sound & vibration"),
    VAULT("vault", "Clipboard"),
    AI("ai", "Quiet AI"),
    BACKUP("backup", "Backup"),
    PRIVACY("privacy", "Privacy"),
    ABOUT("about", "About");

    companion object {
        fun fromKey(raw: String?): SettingsRoute =
            entries.firstOrNull { it.key.equals(raw, ignoreCase = true) } ?: HOME
    }
}

class KeyoraSettingsActivity : AppCompatActivity() {

    /** Whether the next saved backup carries the copied text. */
    internal var backupClips = false

    /** Update waiting for the "install unknown apps" permission before downloading. */
    internal var pendingUpdate: UpdateInfo? = null
    internal var updateDownload: Job? = null
    internal var updateSheet: UpdateSheet? = null

    internal val saveBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@registerForActivityResult
        val withClips = backupClips
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openOutputStream(uri)?.use { it.write(Backup.export(applicationContext, withClips).toByteArray()) }
                }.isSuccess
            }
            if (ok) Toast.makeText(this@KeyoraSettingsActivity, "Backup saved", Toast.LENGTH_SHORT).show()
            else Toast.makeText(this@KeyoraSettingsActivity, "Couldn't save the backup", Toast.LENGTH_LONG).show()
        }
    }

    internal val exportWords = registerForActivityResult(ActivityResultContracts.CreateDocument("text/tab-separated-values")) { uri ->
        uri ?: return@registerForActivityResult
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openOutputStream(uri)?.use { it.write(UserModel.shared(applicationContext).export().toByteArray(Charsets.UTF_8)) }
                }.isSuccess
            }
            if (ok) Toast.makeText(this@KeyoraSettingsActivity, "Words exported", Toast.LENGTH_SHORT).show()
            else Toast.makeText(this@KeyoraSettingsActivity, "Couldn't export words", Toast.LENGTH_LONG).show()
        }
    }

    internal val importWords = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@registerForActivityResult
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val text = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: error("Couldn't open that file")
                    UserModel.shared(applicationContext).mergeImport(text)
                }
            }
            result.onSuccess { count ->
                val msg = if (count > 0) "Imported $count word${if (count == 1) "" else "s"}" else "No valid words found in that file"
                Toast.makeText(this@KeyoraSettingsActivity, msg, Toast.LENGTH_SHORT).show()
                if (currentRoute == SettingsRoute.WORDS) renderRoute()
            }.onFailure {
                Toast.makeText(this@KeyoraSettingsActivity, it.message ?: "Couldn't read that file", Toast.LENGTH_LONG).show()
            }
        }
    }

    internal val askPhotos = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) {
            prefs.screenshotOnStrip = false
            Toast.makeText(this, "Screenshots stay off without access to photos", Toast.LENGTH_LONG).show()
            recreate()
        }
    }

    internal val pickPhoto = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri ?: return@registerForActivityResult
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { savePhoto(uri) } }
            result.onSuccess {
                prefs.bgPhoto = true
                renderRoute()
            }.onFailure { Toast.makeText(this@KeyoraSettingsActivity, "Couldn't use that picture", Toast.LENGTH_LONG).show() }
        }
    }

    /** Saves the picked picture at most 1600 px on its long side, so the keyboard decodes it fast. */
    private fun savePhoto(uri: android.net.Uri) {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)!!.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2
        val bmp = contentResolver.openInputStream(uri)!!.use {
            android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: error("not an image")
        val file = java.io.File(filesDir, KeyoraPrefs.PHOTO_FILE)
        val tmp = java.io.File(file.path + ".tmp")
        tmp.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) }
        tmp.renameTo(file)
    }

    internal val openBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@registerForActivityResult
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val text = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: error("Couldn't open that file")
                    Backup.restore(applicationContext, text)
                    UserModel.applyPacks(applicationContext, KeyoraPrefs(applicationContext).banglish)
                }
            }
            result.onSuccess {
                if (prefs.bgPhoto && !java.io.File(filesDir, KeyoraPrefs.PHOTO_FILE).exists()) prefs.bgPhoto = false
                syncUpdateAlerts()
                syncAutoUpdate()
                Toast.makeText(this@KeyoraSettingsActivity, "Restored", Toast.LENGTH_SHORT).show()
                recreate()
            }.onFailure {
                Toast.makeText(this@KeyoraSettingsActivity, it.message ?: "Couldn't read that file", Toast.LENGTH_LONG).show()
            }
        }
    }

    internal val requestNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            setUpdateAlerts(true)
        } else {
            setUpdateAlerts(false)
            Toast.makeText(this, "Allow notifications to get update alerts", Toast.LENGTH_LONG).show()
        }
        if (currentRoute == SettingsRoute.ABOUT) renderRoute()
    }

    internal val installPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val pending = pendingUpdate
        if (pending == null) {
            // Asked for by the automatic updates switch
            setAutoUpdate(UpdateInstaller.canInstall(this))
            if (!prefs.autoUpdate) Toast.makeText(this, "Allow installs from Keyora to update automatically", Toast.LENGTH_LONG).show()
            if (currentRoute == SettingsRoute.ABOUT) renderRoute()
            return@registerForActivityResult
        }
        if (UpdateInstaller.canInstall(this)) {
            downloadUpdate(pending)
        } else {
            pendingUpdate = null
            Toast.makeText(this, "Allow installs from Keyora to update", Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        const val EXTRA_ROUTE = "keyora_route"
        const val EXTRA_INSTALL_UPDATE = "keyora_install_update"
        private const val STATE_UPDATE_TAG = "keyora_update_tag"
        private const val STATE_UPDATE_VERSION = "keyora_update_version"
        private const val STATE_UPDATE_NOTES = "keyora_update_notes"
        private const val STATE_UPDATE_RELEASE_URL = "keyora_update_release_url"
        private const val STATE_UPDATE_APK_URL = "keyora_update_apk_url"
        private const val STATE_ROUTE = "keyora_settings_route"
        private const val STATE_BACKSTACK = "keyora_settings_backstack"

        fun createIntent(context: Context, route: String? = null): Intent =
            Intent(context, KeyoraSettingsActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                if (!route.isNullOrBlank()) putExtra(EXTRA_ROUTE, route)
            }
    }

    internal lateinit var prefs: KeyoraPrefs
    internal lateinit var ai: ByokAiClient
    internal lateinit var vault: ClipboardVaultDb
    internal val feedback by lazy { KeyFeedback(this, prefs) }
    private lateinit var hostContainer: FrameLayout

    private val backStack = ArrayDeque<SettingsRoute>()
    private var currentRoute: SettingsRoute = SettingsRoute.HOME
    private var renderedRoute: SettingsRoute? = null
    /** Deletes the clip that still offers Undo. Leaving the page or the app must not keep it. */
    internal var finishDelete: (() -> Unit)? = null
    /** Increments whenever the page is rebuilt, so slow background queries from an old page are dropped. */
    internal var routeGeneration = 0

    internal var isDark = false
    internal var bg = 0
    internal var cardBg = 0
    internal var cardStroke = 0
    internal var textMain = 0
    internal var textMuted = 0
    internal var inputBg = 0
    internal var secondaryBg = 0
    internal var accent = 0
    internal var accentFg = 0
    /** Green for words you can tap. The marigold [accent] is kept for what is on, chosen or the main button. */
    internal var accentInk = 0
    internal val success = Color.parseColor("#22C55E")
    internal var danger = Color.parseColor("#C81E1E")

    internal var showingSetup = false
    private var insetTop = 0
    private var insetBottom = 0

    private val density get() = resources.displayMetrics.density
    internal fun dp(v: Int): Int = (v * density).toInt()
    internal fun dpF(v: Float): Float = v * density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = KeyoraPrefs(this)
        pendingUpdate = restorePendingUpdate(savedInstanceState)
        if (prefs.updateAlerts) syncUpdateAlerts()
        if (prefs.autoUpdate) syncAutoUpdate()
        ai = ByokAiClient(this)
        vault = ClipboardVaultDb(this)

        isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val look = if (isDark) KeyoraThemes.NIGHT else KeyoraThemes.DAY
        accent = look.accent
        accentFg = look.accentFg
        accentInk = Color.parseColor(if (isDark) "#7CCFB0" else "#1F6B54")
        danger = Color.parseColor(if (isDark) "#F87171" else "#C81E1E")
        bg = Color.parseColor(if (isDark) "#0B1311" else "#EDF1EF")
        cardBg = Color.parseColor(if (isDark) "#15201D" else "#FCFDFC")
        cardStroke = Color.parseColor(if (isDark) "#22302C" else "#DDE4E0")
        textMain = look.keyText
        textMuted = Color.parseColor(if (isDark) "#93A39D" else "#5A6A64")
        inputBg = bg
        secondaryBg = Color.parseColor(if (isDark) "#22302C" else "#E1E8E4")

        hostContainer = FrameLayout(this).apply { setBackgroundColor(bg) }
        ViewCompat.setOnApplyWindowInsetsListener(hostContainer) { _, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            insetTop = sys.top
            insetBottom = max(sys.bottom, ime.bottom)
            applyCurrentInsets()
            insets
        }
        setContentView(hostContainer)
        WindowCompat.getInsetsController(window, hostContainer).apply {
            isAppearanceLightStatusBars = !isDark
            isAppearanceLightNavigationBars = !isDark
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (backStack.isNotEmpty()) {
                    currentRoute = backStack.removeLast()
                    renderRoute()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        val savedRoute = savedInstanceState?.getString(STATE_ROUTE)?.let { SettingsRoute.fromKey(it) }
        if (savedRoute != null) {
            currentRoute = savedRoute
            savedInstanceState.getStringArrayList(STATE_BACKSTACK).orEmpty().forEach { backStack.addLast(SettingsRoute.fromKey(it)) }
        } else {
            val initialRoute = SettingsRoute.fromKey(intent?.getStringExtra(EXTRA_ROUTE))
            if (initialRoute != SettingsRoute.HOME) {
                backStack.addLast(SettingsRoute.HOME)
            }
            currentRoute = initialRoute
        }
        renderRoute()
        maybeHandleUpdateIntent()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val requested = SettingsRoute.fromKey(intent.getStringExtra(EXTRA_ROUTE))
        if (requested == SettingsRoute.HOME) {
            backStack.clear()
        } else if (currentRoute != requested) {
            if (backStack.isEmpty()) backStack.addLast(SettingsRoute.HOME)
        }
        currentRoute = requested
        renderRoute()
        maybeHandleUpdateIntent()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_ROUTE, currentRoute.key)
        outState.putStringArrayList(STATE_BACKSTACK, ArrayList(backStack.map { it.key }))
        pendingUpdate?.let { info ->
            outState.putString(STATE_UPDATE_TAG, info.tag)
            outState.putString(STATE_UPDATE_VERSION, info.version)
            outState.putString(STATE_UPDATE_NOTES, info.notes)
            outState.putString(STATE_UPDATE_RELEASE_URL, info.releaseUrl)
            outState.putString(STATE_UPDATE_APK_URL, info.apkUrl)
        }
    }

    override fun onResume() {
        super.onResume()
        // Someone typing in the Try it box, e.g. back from the microphone question: redrawing would empty it
        if (currentFocus is EditText) return
        // Keep IME status, vault count, and prefs synced when returning from system settings or IME drawers
        if (currentRoute == SettingsRoute.HOME || currentRoute == SettingsRoute.VAULT || currentRoute == SettingsRoute.THEME) {
            renderRoute()
        }
    }

    // The keyboard picker is a dialog, so choosing Keyora there only changes window focus
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && currentRoute == SettingsRoute.HOME && showingSetup && isKeyoraEnabled() && isKeyoraSelected()) renderRoute()
    }

    override fun onStop() {
        finishDelete?.invoke()
        super.onStop()
    }

    override fun onDestroy() {
        updateDownload?.cancel()
        updateSheet?.dismiss()
        feedback.release()
        super.onDestroy()
    }

    internal fun navigateTo(route: SettingsRoute) {
        if (route == currentRoute) return
        backStack.addLast(currentRoute)
        currentRoute = route
        renderRoute()
    }

    internal fun navigateBack() {
        onBackPressedDispatcher.onBackPressed()
    }

    private fun applyCurrentInsets() {
        val page = hostContainer.getChildAt(0) as? LinearLayout ?: return
        val maxContentW = dp(560)
        val screenW = resources.displayMetrics.widthPixels
        val sidePad = maxOf(dp(16), (screenW - maxContentW) / 2)
        val topBar = page.getChildAt(0)
        topBar?.setPadding(sidePad, insetTop + dp(10), sidePad, dp(10))
        // The Theme and Layout pages insert a pinned preview card between the top bar and the scroll view
        val pinned = (1 until page.childCount).firstOrNull { page.getChildAt(it) !is ScrollView }?.let { page.getChildAt(it) }
        (pinned?.layoutParams as? LinearLayout.LayoutParams)?.apply {
            leftMargin = sidePad
            rightMargin = sidePad
        }
        val scroll = (0 until page.childCount)
            .firstOrNull { page.getChildAt(it) is ScrollView }
            ?.let { page.getChildAt(it) as ScrollView } ?: return
        val content = scroll.getChildAt(0)
        content?.setPadding(sidePad, dp(6), sidePad, insetBottom + dp(24))
    }

    /** Applies the brand font wherever a view did not choose a weight itself. */
    internal fun applyFont(view: View) {
        if (view is TextView && (view.typeface == null || view.typeface == Typeface.DEFAULT)) view.typeface = KeyoraType.of(this, 500)
        if (view is ViewGroup) for (i in 0 until view.childCount) applyFont(view.getChildAt(i))
    }

    internal fun renderRoute() {
        finishDelete?.invoke()
        finishDelete = null
        val sameRoute = renderedRoute == currentRoute
        val savedScrollY = if (sameRoute) pageScroll()?.scrollY ?: 0 else 0
        val switching = renderedRoute != null && !sameRoute
        renderedRoute = currentRoute
        routeGeneration++
        prefs.editSlot = slotShown.takeIf { currentRoute == SettingsRoute.PREFERENCES }
        hostContainer.removeAllViews()
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val topBar = if (currentRoute == SettingsRoute.HOME) {
            buildHomeHeader()
        } else {
            buildSubpageHeader(currentRoute.title)
        }

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        // Pages with a preview keep it pinned above the list, so a change never means scrolling back up
        val preview: View? = when (currentRoute) {
            SettingsRoute.THEME -> buildThemeRoute(content)
            SettingsRoute.PREFERENCES -> buildLayoutRoute(content)
            SettingsRoute.KEYS -> buildKeysRoute(content)
            else -> {
                when (currentRoute) {
                    SettingsRoute.HOME -> buildHomeRoute(content)
                    SettingsRoute.GAMES -> buildGamesRoute(content)
                    SettingsRoute.TYPING -> buildTypingRoute(content)
                    SettingsRoute.GESTURES -> buildGesturesRoute(content)
                    SettingsRoute.VOICE -> buildVoiceRoute(content)
                    SettingsRoute.LANGUAGES -> buildLanguagesRoute(content)
                    SettingsRoute.WORDS -> buildWordsRoute(content)
                    SettingsRoute.FEEDBACK -> buildFeedbackRoute(content)
                    SettingsRoute.VAULT -> buildVaultRoute(content)
                    SettingsRoute.AI -> buildAiRoute(content)
                    SettingsRoute.BACKUP -> buildBackupRoute(content)
                    SettingsRoute.PRIVACY -> buildPrivacyRoute(content)
                    else -> buildAboutRoute(content)
                }
                null
            }
        }
        // A short screen, such as a phone held sideways, has no room to pin it
        val pinned = preview.takeIf { resources.configuration.screenHeightDp >= 600 }
        if (pinned == null && preview != null) content.addView(preview, 0,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) })

        scroll.addView(content)
        page.addView(topBar)
        if (pinned != null) page.addView(pinned)
        page.addView(scroll)
        applyFont(page)
        hostContainer.addView(page)
        applyCurrentInsets()
        if (savedScrollY > 0) scroll.post { scroll.scrollTo(0, savedScrollY) }
        if (switching && android.animation.ValueAnimator.areAnimatorsEnabled()) {
            page.alpha = 0f
            page.animate().alpha(1f).setDuration(140L).start()
        }
    }


    internal fun isKeyoraEnabled(): Boolean {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        return imm.enabledInputMethodList.any { it.packageName == packageName }
    }

    internal fun isKeyoraSelected(): Boolean {
        val active = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
        return active.startsWith("$packageName/")
    }

    /** Theme pictures already drawn, and the settings they were drawn with. */
    internal val thumbs = HashMap<String, Bitmap>()
    internal var thumbLook = ""

    /** Fold cards the user opened; kept while the page redraws itself. */
    internal val openFolds = HashSet<String>()

    /** Which of [KeyoraPrefs.SLOTS] the page is changing; null for the way the phone is held. */
    internal var slotShown: String? = null

    /** The language whose word list is being downloaded. */
    internal var adding: String? = null

    internal fun redraw(route: SettingsRoute) {
        if (currentRoute != route) return
        val y = pageScroll()?.scrollY ?: 0
        renderRoute()
        pageScroll()?.let { it.post { it.scrollTo(0, y) } }
    }

    private fun pageScroll(): ScrollView? =
        (hostContainer.getChildAt(0) as? ViewGroup)?.let { page -> (0 until page.childCount).firstNotNullOfOrNull { page.getChildAt(it) as? ScrollView } }

    internal fun currentVersion(): String =
        runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull().orEmpty()

    @Suppress("DEPRECATION")
    internal fun currentVersionCode(): Int = runCatching {
        val info = packageManager.getPackageInfo(packageName, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode.toInt() else info.versionCode
    }.getOrDefault(0)

    private fun restorePendingUpdate(state: Bundle?): UpdateInfo? {
        val tag = state?.getString(STATE_UPDATE_TAG) ?: return null
        return UpdateInfo(
            tag = tag,
            version = state.getString(STATE_UPDATE_VERSION).orEmpty(),
            notes = state.getString(STATE_UPDATE_NOTES).orEmpty(),
            releaseUrl = state.getString(STATE_UPDATE_RELEASE_URL).orEmpty(),
            apkUrl = state.getString(STATE_UPDATE_APK_URL).orEmpty()
        )
    }
}
