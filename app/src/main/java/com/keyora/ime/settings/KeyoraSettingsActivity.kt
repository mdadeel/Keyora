package com.keyora.ime.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.keyora.ime.voice.VoiceModels
import com.keyora.ime.R
import com.keyora.ime.ai.ByokAiClient
import com.keyora.ime.data.ClipboardVaultDb
import com.keyora.ime.data.Backup
import com.keyora.ime.data.ScreenshotWatcher
import com.keyora.ime.data.WordLists
import com.keyora.ime.features.Letters
import com.keyora.ime.features.KeyFeedback
import com.keyora.ime.features.Languages
import com.keyora.ime.features.UserModel
import androidx.activity.result.contract.ActivityResultContracts
import com.keyora.ime.theme.KeyoraPrefs
import com.keyora.ime.theme.KeyoraTheme
import com.keyora.ime.theme.KeyoraThemes
import com.keyora.ime.theme.KeyoraType
import com.keyora.ime.updates.UpdateCheck
import com.keyora.ime.updates.UpdateChecker
import com.keyora.ime.updates.UpdateInfo
import com.keyora.ime.updates.UpdateInstaller
import com.keyora.ime.updates.UpdateNotifier
import com.keyora.ime.updates.UpdateScheduler
import com.keyora.ime.updates.UpdateVerificationException
import com.keyora.ime.updates.notificationsAllowed
import com.keyora.ime.ui.KeyoraIcons
import com.keyora.ime.ui.KeyoraKeyboardListener
import com.keyora.ime.ui.KeyoraKeyboardView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

enum class SettingsRoute(val key: String) {
    HOME("home"),
    THEME("theme"),
    PREFERENCES("preferences"),
    TYPING("typing"),
    LANGUAGES("languages"),
    WORDS("words"),
    FEEDBACK("feedback"),
    VAULT("vault"),
    AI("ai"),
    PRIVACY("privacy"),
    ABOUT("about");

    companion object {
        fun fromKey(raw: String?): SettingsRoute =
            entries.firstOrNull { it.key.equals(raw, ignoreCase = true) } ?: HOME
    }
}

class KeyoraSettingsActivity : AppCompatActivity() {

    /** Whether the next saved backup carries the copied text. */
    private var backupClips = false

    /** Update waiting for the "install unknown apps" permission before downloading. */
    private var pendingUpdate: UpdateInfo? = null
    private var updateDownload: Job? = null
    private var updateSheet: UpdateSheet? = null

    private val saveBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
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

    private val exportWords = registerForActivityResult(ActivityResultContracts.CreateDocument("text/tab-separated-values")) { uri ->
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

    private val importWords = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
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

    private val askPhotos = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) {
            prefs.screenshotOnStrip = false
            Toast.makeText(this, "Screenshots stay off without access to photos", Toast.LENGTH_LONG).show()
            recreate()
        }
    }

    private val pickPhoto = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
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

    private val openBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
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
                Toast.makeText(this@KeyoraSettingsActivity, "Restored", Toast.LENGTH_SHORT).show()
                recreate()
            }.onFailure {
                Toast.makeText(this@KeyoraSettingsActivity, it.message ?: "Couldn't read that file", Toast.LENGTH_LONG).show()
            }
        }
    }

    private val requestNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            setUpdateAlerts(true)
        } else {
            setUpdateAlerts(false)
            Toast.makeText(this, "Allow notifications to get update alerts", Toast.LENGTH_LONG).show()
        }
        if (currentRoute == SettingsRoute.ABOUT) renderRoute()
    }

    private val installPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val pending = pendingUpdate
        if (pending == null) return@registerForActivityResult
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
        private const val WORDS_SHOWN = 100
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

    private lateinit var prefs: KeyoraPrefs
    private lateinit var ai: ByokAiClient
    private lateinit var vault: ClipboardVaultDb
    private val feedback by lazy { KeyFeedback(this, prefs) }
    private lateinit var hostContainer: FrameLayout

    private val backStack = ArrayDeque<SettingsRoute>()
    private var currentRoute: SettingsRoute = SettingsRoute.HOME
    /** Increments whenever the page is rebuilt, so slow background queries from an old page are dropped. */
    private var routeGeneration = 0

    private var isDark = false
    private var bg = 0
    private var cardBg = 0
    private var cardStroke = 0
    private var textMain = 0
    private var textMuted = 0
    private var inputBg = 0
    private var secondaryBg = 0
    private var accent = 0
    /** Accent for words; the marigold fill is too pale to read on white. */
    private var accentInk = 0
    private val success = Color.parseColor("#22C55E")
    private val danger = Color.parseColor("#EF4444")

    private var showingSetup = false
    private var insetTop = 0
    private var insetBottom = 0

    private val density get() = resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density).toInt()
    private fun dpF(v: Float): Float = v * density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = KeyoraPrefs(this)
        pendingUpdate = restorePendingUpdate(savedInstanceState)
        if (prefs.updateAlerts) syncUpdateAlerts()
        ai = ByokAiClient(this)
        vault = ClipboardVaultDb(this)

        isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val look = if (isDark) KeyoraThemes.NIGHT else KeyoraThemes.DAY
        accent = look.accent
        accentInk = if (isDark) look.accent else Color.parseColor("#1F6B54")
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

    override fun onDestroy() {
        updateDownload?.cancel()
        updateSheet?.dismiss()
        feedback.release()
        super.onDestroy()
    }

    private fun navigateTo(route: SettingsRoute) {
        if (route == currentRoute) return
        backStack.addLast(currentRoute)
        currentRoute = route
        renderRoute()
    }

    private fun navigateBack() {
        onBackPressedDispatcher.onBackPressed()
    }

    private fun applyCurrentInsets() {
        val page = hostContainer.getChildAt(0) as? LinearLayout ?: return
        val topBar = page.getChildAt(0)
        topBar?.setPadding(dp(16), insetTop + dp(10), dp(16), dp(10))
        // The Theme page inserts a pinned preview card between the top bar and the scroll view
        val scroll = (0 until page.childCount)
            .firstOrNull { page.getChildAt(it) is ScrollView }
            ?.let { page.getChildAt(it) as ScrollView } ?: return
        val content = scroll.getChildAt(0)
        content?.setPadding(dp(16), dp(6), dp(16), insetBottom + dp(24))
    }

    /** Applies the brand font wherever a view did not choose a weight itself. */
    private fun applyFont(view: View) {
        if (view is TextView && (view.typeface == null || view.typeface == Typeface.DEFAULT)) view.typeface = KeyoraType.of(this, 500)
        if (view is ViewGroup) for (i in 0 until view.childCount) applyFont(view.getChildAt(i))
    }

    private fun renderRoute() {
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
            buildSubpageHeader(routeTitle(currentRoute))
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

        // On the Theme page the preview stays pinned above the list: pick a theme without scrolling back to the top
        val pinned: View? = when (currentRoute) {
            SettingsRoute.THEME -> buildThemeRoute(content)
            else -> {
                when (currentRoute) {
                    SettingsRoute.HOME -> buildHomeRoute(content)
                    SettingsRoute.PREFERENCES -> buildPreferencesRoute(content)
                    SettingsRoute.TYPING -> buildTypingRoute(content)
                    SettingsRoute.LANGUAGES -> buildLanguagesRoute(content)
                    SettingsRoute.WORDS -> buildWordsRoute(content)
                    SettingsRoute.FEEDBACK -> buildFeedbackRoute(content)
                    SettingsRoute.VAULT -> buildVaultRoute(content)
                    SettingsRoute.AI -> buildAiRoute(content)
                    SettingsRoute.PRIVACY -> buildPrivacyRoute(content)
                    else -> buildAboutRoute(content)
                }
                null
            }
        }

        scroll.addView(content)
        page.addView(topBar)
        if (pinned != null) page.addView(pinned)
        page.addView(scroll)
        applyFont(page)
        hostContainer.addView(page)
        applyCurrentInsets()
    }

    private fun routeTitle(route: SettingsRoute): String = when (route) {
        SettingsRoute.HOME -> "Keyora"
        SettingsRoute.THEME -> "Theme"
        SettingsRoute.PREFERENCES -> "Layout"
        SettingsRoute.TYPING -> "Typing"
        SettingsRoute.LANGUAGES -> "Languages"
        SettingsRoute.WORDS -> "Your words"
        SettingsRoute.FEEDBACK -> "Sound & vibration"
        SettingsRoute.VAULT -> "Clipboard"
        SettingsRoute.AI -> "Quiet AI"
        SettingsRoute.PRIVACY -> "Privacy"
        SettingsRoute.ABOUT -> "About"
    }

    // ===== Shared UI Primitives =====

    private fun rounded(fill: Int, radiusDp: Float, strokeColor: Int = 0, strokeDp: Float = 0f): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dpF(radiusDp)
            if (strokeColor != 0 && strokeDp > 0f) {
                setStroke(dpF(strokeDp).toInt().coerceAtLeast(1), strokeColor)
            }
        }

    private fun buildHomeHeader(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(bg)
        addView(ImageView(context).apply {
            setImageResource(R.mipmap.ic_launcher)
            contentDescription = "Keyora icon"
            clipToOutline = true
            background = rounded(Color.parseColor("#11151B"), 12f)
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { rightMargin = dp(12) }
        })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(context).apply {
                text = "Keyora"
                textSize = 22f
                typeface = KeyoraType.of(context, 700)
                setTextColor(textMain)
            })
            addView(TextView(context).apply {
                text = "Your keyboard, set your way"
                textSize = 12f
                setTextColor(textMuted)
            })
        })
    }

    private fun buildSubpageHeader(title: String): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(bg)
        addView(KeyoraIcons.ToolIconView(context, "prev", textMain).apply {
            contentDescription = "Back"
            // Looks 38dp wide but answers over the full 48dp
            background = android.graphics.drawable.InsetDrawable(rounded(secondaryBg, 99f), dp(5))
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply { leftMargin = -dp(5); rightMargin = dp(7) }
            setOnClickListener { navigateBack() }
        })
        addView(TextView(context).apply {
            text = title
            textSize = 20f
            typeface = KeyoraType.of(context, 700)
            setTextColor(textMain)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
    }

    private fun card(padH: Int = 16, padV: Int = 14): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(cardBg, 18f, cardStroke, 1f)
        setPadding(dp(padH), dp(padV), dp(padH), dp(padV))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) }
    }

    private fun divider(): View = View(this).apply {
        setBackgroundColor(cardStroke)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
            leftMargin = dp(52)
        }
    }

    private fun fullDivider(): View = View(this).apply {
        setBackgroundColor(cardStroke)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
    }

    private fun sectionLabel(text: String) = TextView(this).apply {
        this.text = text
        textSize = 13f
        typeface = KeyoraType.of(context, 600)
        setTextColor(textMuted)
        setPadding(dp(4), dp(4), dp(4), dp(8))
    }

    private fun fieldLabel(text: String) = TextView(this).apply {
        this.text = text
        textSize = 12f
        typeface = KeyoraType.of(context, 600)
        setTextColor(textMuted)
        setPadding(dp(2), dp(4), 0, dp(4))
    }

    private fun pillButton(label: String, primary: Boolean, fillOverride: Int? = null, onClick: () -> Unit) =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 13.5f
            typeface = KeyoraType.of(context, 600)
            setTextColor(if (primary) KeyoraThemes.DAY.accentFg else textMain)
            background = rounded(fillOverride ?: if (primary) accent else secondaryBg, 12f)
            stateListAnimator = null
            setPadding(dp(14), dp(11), dp(14), dp(11))
            minimumHeight = 0
            setOnClickListener { onClick() }
        }

    private fun makeInput(hintText: String, value: String, password: Boolean = false) = EditText(this).apply {
        hint = hintText
        setText(value)
        textSize = 13.5f
        setTextColor(textMain)
        setHintTextColor(textMuted)
        background = rounded(inputBg, 10f, cardStroke, 1f)
        setPadding(dp(12), dp(11), dp(12), dp(11))
        isSingleLine = true
        inputType = if (password) {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        } else {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) }
    }

    /** High-contrast, accessible toggle pill (avoids muted Android Switch track alpha). */
    private fun makeToggleRow(
        title: String,
        subtitle: String? = null,
        initial: Boolean,
        onToggle: (Boolean) -> Unit
    ): LinearLayout {
        var checked = initial
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setPadding(dp(4), dp(10), dp(4), dp(10))
        }

        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = dp(12)
            }
            addView(TextView(context).apply {
                text = title
                textSize = 14.5f
                setTextColor(textMain)
            })
            if (!subtitle.isNullOrBlank()) {
                addView(TextView(context).apply {
                    text = subtitle
                    textSize = 12f
                    setTextColor(textMuted)
                    setPadding(0, dp(2), 0, 0)
                })
            }
        }

        val track = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(28))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val thumb = View(this).apply {
            background = rounded(Color.WHITE, 99f)
            elevation = dpF(1f)
            layoutParams = FrameLayout.LayoutParams(dp(22), dp(22)).apply {
                gravity = Gravity.CENTER_VERTICAL
            }
        }
        track.addView(thumb)

        fun renderState() {
            val offColor = Color.parseColor(if (isDark) "#3A4D47" else "#BFCBC5")
            track.background = rounded(if (checked) accent else offColor, 99f)
            val lp = thumb.layoutParams as FrameLayout.LayoutParams
            lp.marginStart = if (checked) dp(23) else dp(3)
            thumb.layoutParams = lp
            row.contentDescription = "$title, ${if (checked) "on" else "off"}"
        }
        renderState()

        row.addView(textCol)
        row.addView(track)
        row.setOnClickListener {
            checked = !checked
            renderState()
            onToggle(checked)
        }
        return row
    }

    private fun makeSliderRow(
        title: String,
        subtitle: String? = null,
        initialText: String,
        max: Int,
        progress: Int,
        onProgress: (Int, TextView) -> Unit
    ): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(4), dp(8), dp(4), dp(8))
        val valueView = TextView(context).apply {
            text = initialText
            textSize = 13f
            typeface = KeyoraType.of(context, 600)
            setTextColor(accentInk)
        }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(context).apply {
                    text = title
                    textSize = 14.5f
                    setTextColor(textMain)
                })
                if (!subtitle.isNullOrBlank()) {
                    addView(TextView(context).apply {
                        text = subtitle
                        textSize = 12f
                        setTextColor(textMuted)
                    })
                }
            })
            addView(valueView)
        })
        addView(SeekBar(context).apply {
            this.max = max
            this.progress = progress
            contentDescription = title
            progressTintList = ColorStateList.valueOf(accent)
            thumbTintList = ColorStateList.valueOf(accent)
            setPadding(dp(4), dp(10), dp(4), dp(2))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    onProgress(p, valueView)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                override fun onStopTrackingTouch(sb: SeekBar?) = Unit
            })
        })
    }

    private fun makeNavRow(
        icon: String,
        title: String,
        subtitle: String,
        onClick: () -> Unit
    ): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        isClickable = true
        isFocusable = true
        contentDescription = "$title, $subtitle"
        setPadding(dp(14), dp(13), dp(14), dp(13))
        setOnClickListener { onClick() }

        addView(KeyoraIcons.ToolIconView(context, icon, accentInk).apply {
            background = rounded(secondaryBg, 11f)
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { rightMargin = dp(12) }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        })

        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(context).apply {
                text = title
                textSize = 15f
                typeface = KeyoraType.of(context, 600)
                setTextColor(textMain)
            })
            addView(TextView(context).apply {
                text = subtitle
                textSize = 12.5f
                setTextColor(textMuted)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(1), 0, 0)
            })
        })

        addView(KeyoraIcons.ToolIconView(context, "next", textMuted).apply {
            layoutParams = LinearLayout.LayoutParams(dp(16), dp(16)).apply { leftMargin = dp(8) }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        })
    }

    private fun isKeyoraEnabled(): Boolean {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        return imm.enabledInputMethodList.any { it.packageName == packageName }
    }

    private fun isKeyoraSelected(): Boolean {
        val active = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
        return active.startsWith("$packageName/")
    }

    // ===== Route 1: HOME =====

    private fun buildHomeRoute(root: LinearLayout) {
        val enabled = isKeyoraEnabled()
        val selected = isKeyoraSelected()
        val versionCode = currentVersionCode()
        val lastSeen = prefs.lastSeenVersionCode
        val clips = vault.count()
        val learnedCount = UserModel.shared(this).learnedCount()

        if (!(enabled && selected)) {
            showingSetup = true
            return buildSetup(root, enabled)
        }

        // Returning users who already set up Keyora before guided onboarding existed skip straight to Home
        if (lastSeen == 0 && (learnedCount > 0 || clips > 0)) prefs.onboardingDone = true
        // 1.6.0 and older didn't note their version, but Android knows an update from a first install
        val updated = lastSeen == 0 && runCatching { packageManager.getPackageInfo(packageName, 0).run { lastUpdateTime > firstInstallTime } }.getOrDefault(false)
        if (lastSeen == 0 && !updated && versionCode > 0) prefs.lastSeenVersionCode = versionCode
        val showWhatsNew = updated || KeyoraPrefs.shouldShowWhatsNew(lastSeen, versionCode)
        if (showWhatsNew) prefs.onboardingDone = true

        showingSetup = !prefs.onboardingDone
        if (showingSetup) return buildOnboardingFinish(root)

        if (showWhatsNew) {
            root.addView(card(16, 14).apply {
                addView(sectionLabel("Updated to ${currentVersion()}"))
                addView(TextView(context).apply {
                    text = "Your learned words ($learnedCount), clipboard pins, theme and settings stayed intact."
                    textSize = 13.5f
                    setTextColor(textMain)
                    setPadding(dp(4), dp(2), dp(4), dp(8))
                })
                listOf(
                    "Drag any corner or side of the keyboard to resize it, upright, sideways, split or floating",
                    "New layouts: Full, Split, Left, Right and Float, remembered for upright, sideways and games",
                    "Game mode: a small floating keyboard with quick chat phrases",
                    "Banglish is never autocorrected, and English corrections are smoother",
                    "Optional: new screenshots wait above the keys, one tap from pasted, in Clipboard",
                    "Test: new voice typing that hears which language you speak. Turn it on in Typing"
                ).forEach { line ->
                    addView(TextView(context).apply {
                        text = "•  $line"
                        textSize = 12.5f
                        setTextColor(textMuted)
                        setPadding(dp(4), dp(2), dp(4), dp(2))
                    })
                }
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(10), 0, 0)
                    addView(pillButton("Dismiss", true) {
                        prefs.lastSeenVersionCode = versionCode
                        renderRoute()
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
                    addView(pillButton("Your words", false) {
                        prefs.lastSeenVersionCode = versionCode
                        navigateTo(SettingsRoute.WORDS)
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                })
            })
        }

        root.addView(card(14, 12).apply {
            addView(sectionLabel("Try it"))
            addView(makeInput("Type here, or paste a photo in a chat app", "").apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            })
        })

        // Grouped navigation cards in Keyora's default design language
        val typingStatus = buildList {
            add(if (prefs.autoCorrect) "Autocorrect on" else "Autocorrect off")
            add(if (prefs.glideTyping) "Swipe on" else "Swipe off")
        }.joinToString(" · ")
        val soundStatus = listOf(
            if (prefs.keySound) KeyFeedback.SOUNDS.getValue(prefs.keySoundName) + " sound" else "Sound off",
            if (prefs.hapticEnabled) "Vibration on" else "Vibration off"
        ).joinToString(" · ")
        val groups = listOf(
            listOf(
                Triple("theme", SettingsRoute.THEME, if (prefs.themeId == KeyoraThemes.AUTO) "Follows your phone" else prefs.theme.name),
                Triple("num_row", SettingsRoute.PREFERENCES, if (prefs.showNumberRow) "Number row on" else "Number row off"),
                Triple("sound", SettingsRoute.FEEDBACK, soundStatus)
            ),
            listOf(
                Triple("avro", SettingsRoute.LANGUAGES, prefs.languages.joinToString(" · ") { Languages.name(this, it) }),
                Triple("edit_pad", SettingsRoute.TYPING, typingStatus),
                Triple("words", SettingsRoute.WORDS, learnedCount.let { if (prefs.learnWords) "$it learned" else "Learning off, $it kept" }),
                Triple("vault", SettingsRoute.VAULT, if (prefs.incognito) "Paused, $clips saved" else "$clips saved")
            ),
            listOf(
                Triple("ai", SettingsRoute.AI, if (ai.isConfigured) "Ready" else "Needs your API key")
            ),
            listOf(
                Triple("incog", SettingsRoute.PRIVACY, "Offline · No ads · No tracking"),
                Triple("keyboard", SettingsRoute.ABOUT,
                    if (UpdateChecker.isNewer(prefs.lastNotifiedUpdate, currentVersion())) "Update ${prefs.lastNotifiedUpdate} is available" else "Version, updates and licences")
            )
        )
        groups.forEach { rows ->
            root.addView(card(0, 4).apply {
                rows.forEachIndexed { i, (icon, route, status) ->
                    if (i > 0) addView(divider())
                    addView(makeNavRow(icon, routeTitle(route), status) { navigateTo(route) })
                }
            })
        }
    }

    private fun buildSetup(root: LinearLayout, enabled: Boolean) {
        root.addView(TextView(this).apply {
            text = "Type Bangla and English without fighting autocorrect"
            textSize = 26f
            typeface = KeyoraType.of(context, 700)
            setTextColor(textMain)
            setPadding(dp(4), dp(12), dp(4), dp(8))
        })
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), 0, dp(4), dp(14))
            listOf("Offline", "No ads", "No account").forEachIndexed { i, label ->
                addView(TextView(context).apply {
                    text = label
                    textSize = 12f
                    typeface = KeyoraType.of(context, 600)
                    setTextColor(accentInk)
                    background = rounded(secondaryBg, 99f)
                    setPadding(dp(12), dp(5), dp(12), dp(5))
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (i > 0) marginStart = dp(8)
                })
            }
        })
        root.addView(card(8, 8).apply { addView(keyboardPreview()) })

        fun step(done: Boolean, current: Boolean, title: String, detail: String, button: String, run: () -> Unit) = card(18, 16).apply {
            alpha = if (current || done) 1f else 0.5f
            addView(TextView(context).apply {
                text = if (done) "✓  $title" else title
                textSize = 17f
                typeface = KeyoraType.of(context, 700)
                setTextColor(if (done) accentInk else textMain)
            })
            if (done) return@apply
            addView(TextView(context).apply {
                text = detail
                textSize = 14f
                setTextColor(textMuted)
                setPadding(0, dp(6), 0, dp(14))
            })
            addView(pillButton(button, current, onClick = run).apply { isEnabled = current })
        }
        root.addView(step(enabled, !enabled, "Turn on Keyora", "Android shows a standard warning for every keyboard you add. Keyora keeps what you type on this phone.", "Open keyboard settings") {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        })
        root.addView(step(false, enabled, "Choose Keyora", "Pick Keyora from the list to start typing with it.", "Choose keyboard") {
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        })
    }

    private fun buildOnboardingFinish(root: LinearLayout) {
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(8), dp(4), dp(10))
            addView(TextView(context).apply {
                text = "You are set"
                textSize = 26f
                typeface = KeyoraType.of(context, 700)
                setTextColor(textMain)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(context).apply {
                text = "Skip"
                textSize = 14f
                typeface = KeyoraType.of(context, 600)
                setTextColor(accentInk)
                setPadding(dp(12), dp(8), dp(4), dp(8))
                setOnClickListener {
                    prefs.onboardingDone = true
                    renderRoute()
                }
            })
        })

        root.addView(card(14, 12).apply {
            addView(sectionLabel("Try mixed typing"))
            addView(TextView(context).apply {
                text = "On the English keyboard, mix in Bangla in English letters. Try “ami kal office e jabo, meeting ta importnat”: only the English typo is fixed, and one backspace undoes it."
                textSize = 13f
                setTextColor(textMuted)
                setPadding(dp(4), 0, dp(4), dp(8))
            })
            addView(makeInput("Tap here to test Keyora", "").apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            })
        })

        root.addView(card(14, 12).apply {
            addView(sectionLabel("Type in Bangla"))
            addView(TextView(context).apply {
                text = "Banglish: English letters, type ami for আমি (Avro). বাংলা: Bangla letters on the keys (Probhat). Hold the space bar to switch."
                textSize = 12.5f
                setTextColor(textMuted)
                setPadding(dp(4), 0, dp(4), dp(8))
            })
        })

        root.addView(card(12, 12).apply {
            addView(sectionLabel("Pick a theme"))
            val preview = keyboardPreview()
            addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })
            val starterIds = listOf(KeyoraThemes.AUTO, "keyora-day", "liquid-glass-dark", "shapla", "arc-armor", "clover-jelly")
            addView(HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    starterIds.forEachIndexed { i, id ->
                        val label = if (id == KeyoraThemes.AUTO) "Auto" else KeyoraThemes.byId(id).name
                        val selected = prefs.themeId == id
                        addView(TextView(context).apply {
                            text = label
                            textSize = 12.5f
                            typeface = KeyoraType.of(context, if (selected) 700 else 500)
                            setTextColor(if (selected) accentInk else textMain)
                            background = rounded(if (selected) secondaryBg else cardBg, 99f, if (selected) accent else cardStroke, 1f)
                            setPadding(dp(12), dp(7), dp(12), dp(7))
                            setOnClickListener {
                                prefs.themeId = id
                                renderRoute()
                            }
                        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            if (i > 0) marginStart = dp(6)
                        })
                    }
                })
            })
        })

        root.addView(pillButton("Finish & open settings", true) {
            prefs.onboardingDone = true
            renderRoute()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(8)
        })

        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(pillButton("Your words", false) {
                prefs.onboardingDone = true
                navigateTo(SettingsRoute.WORDS)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
            addView(pillButton("Why it's private", false) {
                prefs.onboardingDone = true
                navigateTo(SettingsRoute.PRIVACY)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        })
    }

    /** The real keyboard, drawn with the current settings but not touchable. */
    private fun keyboardPreview(sample: KeyoraTheme? = null): KeyoraKeyboardView {
        // Never called in preview mode, so a do-nothing stand-in is enough
        val unused = java.lang.reflect.Proxy.newProxyInstance(classLoader, arrayOf(KeyoraKeyboardListener::class.java)) { _, _, _ -> null }
        return KeyoraKeyboardView(this, prefs, unused as KeyoraKeyboardListener, preview = true, sample = sample).apply {
            clipToOutline = true
            background = rounded(bg, 14f)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }

    /** Theme pictures already drawn, and the settings they were drawn with. */
    private val thumbs = HashMap<String, Bitmap>()
    private var thumbLook = ""

    /** The real keyboard in [theme], drawn small at [width] pixels. */
    private fun themeThumb(theme: KeyoraTheme, width: Int): Bitmap {
        val full = resources.displayMetrics.run { minOf(widthPixels, heightPixels) }
        val view = keyboardPreview(theme).apply {
            measure(View.MeasureSpec.makeMeasureSpec(full, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
            layout(0, 0, measuredWidth, measuredHeight)
        }
        val scale = width / full.toFloat()
        return Bitmap.createBitmap(width, (view.measuredHeight * scale).toInt(), Bitmap.Config.ARGB_8888).also {
            view.draw(Canvas(it).apply { scale(scale, scale) })
        }
    }

    /** Fills the theme tiles one picture at a time while the page is idle, so scrolling stays smooth. */
    private fun fillThumbs(tiles: List<Pair<KeyoraTheme, ImageView>>, width: Int) {
        val look = with(prefs) { "$width $showNumberRow $keyHeightDp $themeCharms $language $languages ${effectiveFontScale(this@KeyoraSettingsActivity)}" }
        if (look != thumbLook) { thumbs.clear(); thumbLook = look }
        val left = ArrayDeque(tiles)
        android.os.Looper.myQueue().addIdleHandler {
            val (theme, image) = left.removeFirstOrNull() ?: return@addIdleHandler false
            // The page was closed or redrawn; the new one fills its own tiles
            if (!image.isAttachedToWindow) return@addIdleHandler false
            image.setImageBitmap(thumbs.getOrPut(theme.id) { themeThumb(theme, width) })
            left.isNotEmpty()
        }
    }

    // ===== Route 2: THEME =====

    /** Parts of the Theme page the user opened; kept while the page redraws itself. */
    private val openThemeParts = HashSet<String>()

    /** A card that shows [title] and [peek] until tapped, then [body], which is built the first time it opens. */
    private fun foldCard(title: String, note: String?, peek: View?, body: LinearLayout.() -> Unit): LinearLayout = card(12, 6).apply {
        val chevron = TextView(context).apply { text = "▾"; textSize = 16f; gravity = Gravity.CENTER; setTextColor(textMuted) }
        val inside = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val header = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            isClickable = true
            isFocusable = true
            addView(TextView(context).apply {
                text = title
                textSize = 15f
                typeface = KeyoraType.of(context, 600)
                setTextColor(textMain)
                setPadding(dp(4), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            note?.let { addView(TextView(context).apply { text = it; textSize = 12.5f; setTextColor(textMuted) }) }
            addView(chevron, LinearLayout.LayoutParams(dp(32), dp(40)))
        }
        fun show(open: Boolean) {
            if (open && inside.childCount == 0) inside.body()
            inside.visibility = if (open) View.VISIBLE else View.GONE
            peek?.visibility = if (open) View.GONE else View.VISIBLE
            chevron.rotation = if (open) 180f else 0f
            header.contentDescription = "$title, ${if (open) "expanded" else "collapsed"}"
        }
        header.setOnClickListener {
            val open = openThemeParts.add(title)
            if (!open) openThemeParts.remove(title)
            show(open)
        }
        addView(header)
        peek?.let { addView(it) }
        addView(inside)
        show(title in openThemeParts)
    }

    private fun buildThemeRoute(root: LinearLayout): View {
        val preview = keyboardPreview()
        // Pinned above the scrolling theme list, so changing themes never means scrolling back to the top
        val pinned = card(10, 10).apply {
            addView(sectionLabel("Preview"))
            addView(preview)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dp(16), dp(2), dp(16), dp(12)) }
        }

        // Two tiles a row, inside the page's and the tiles' own margins
        val thumbW = (resources.displayMetrics.run { minOf(widthPixels, heightPixels) } - dp(72)) / 2
        val thumbViews = mutableListOf<Pair<KeyoraTheme, ImageView>>()
        var followRow: View? = null
        val swatchCards = mutableListOf<Pair<String, LinearLayout>>()

        fun refreshSelection() {
            swatchCards.forEach { (id, v) ->
                val selected = id == prefs.themeId
                v.background = rounded(
                    cardBg,
                    14f,
                    if (selected) accent else cardStroke,
                    if (selected) 2.5f else 1f
                )
                val check = v.findViewWithTag<TextView>("check")
                check?.visibility = if (selected) View.VISIBLE else View.INVISIBLE
                v.isSelected = selected
                val sound = KeyoraThemes.byId(id).sound
                v.findViewWithTag<TextView>("sound")?.visibility =
                    if (selected && !(prefs.keySound && prefs.keySoundName == sound)) View.VISIBLE else View.GONE
            }
            preview.refreshAppearance()
        }

        root.addView(card(14, 4).apply {
            addView(makeToggleRow("Follow my phone", "Keyora Day in light mode, Keyora Night in dark mode", prefs.themeId == KeyoraThemes.AUTO) { on ->
                prefs.themeId = if (on) KeyoraThemes.AUTO else prefs.theme.id
                refreshSelection()
            }.also { followRow = it })
        })

        // Every picture has the same shape, so measure once and keep the page from jumping as they arrive
        val thumbH = keyboardPreview(KeyoraThemes.DAY).run {
            val full = resources.displayMetrics.run { minOf(widthPixels, heightPixels) }
            measure(View.MeasureSpec.makeMeasureSpec(full, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
            measuredHeight * thumbW / full
        }

        fun choose(theme: KeyoraTheme) {
            if (prefs.themeId == KeyoraThemes.AUTO) followRow?.performClick()
            prefs.themeId = theme.id
            refreshSelection()
        }

        /** The section's themes as a sideways row of little keyboards, each one tap away. */
        fun themePeek(items: List<KeyoraTheme>) = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(LinearLayout(context).apply {
                setPadding(0, 0, 0, dp(8))
                items.forEach { theme ->
                    val tile = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        isClickable = true
                        isFocusable = true
                        contentDescription = "${theme.name} theme"
                        setPadding(dp(5), dp(5), dp(5), dp(4))
                        addView(ImageView(context).apply {
                            background = rounded(theme.bg, 8f)
                            clipToOutline = true
                            scaleType = ImageView.ScaleType.FIT_XY
                            thumbViews += theme to this
                        }, LinearLayout.LayoutParams(dp(100), thumbH * dp(100) / thumbW))
                        addView(TextView(context).apply {
                            text = theme.name
                            textSize = 11f
                            maxLines = 1
                            ellipsize = android.text.TextUtils.TruncateAt.END
                            gravity = Gravity.CENTER
                            setTextColor(textMuted)
                        }, LinearLayout.LayoutParams(dp(100), ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3) })
                        setOnClickListener { choose(theme) }
                    }
                    swatchCards += theme.id to tile
                    addView(tile, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(6) })
                }
            })
        }

        fun themeGrid(into: LinearLayout, items: List<KeyoraTheme>) {
            val shown = mutableListOf<Pair<KeyoraTheme, ImageView>>()
            val grid = GridLayout(this).apply {
                columnCount = 2
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
            }
            items.forEach { theme ->
                val tile = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    isClickable = true
                    isFocusable = true
                    contentDescription = "${theme.name} theme"
                    setPadding(dp(10), dp(10), dp(10), dp(10))
                    layoutParams = GridLayout.LayoutParams().apply {
                        width = 0
                        columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                        setMargins(dp(4), dp(4), dp(4), dp(4))
                    }
                    addView(ImageView(context).apply {
                        // The theme's own colour until its picture is drawn
                        background = rounded(theme.bg, 10f)
                        clipToOutline = true
                        adjustViewBounds = true
                        shown += theme to this
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, thumbH).apply { bottomMargin = dp(6) }
                    })
                    // Label + checkmark row
                    addView(LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        addView(TextView(context).apply {
                            text = theme.name
                            textSize = 13f
                            typeface = KeyoraType.of(context, 600)
                            setTextColor(textMain)
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        })
                        addView(TextView(context).apply {
                            tag = "check"
                            text = "✓"
                            textSize = 13f
                            typeface = KeyoraType.of(context, 700)
                            setTextColor(accentInk)
                        })
                    })
                    theme.sound?.let { sound ->
                        addView(TextView(context).apply {
                            tag = "sound"
                            text = "Use ${KeyFeedback.SOUNDS.getValue(sound)} sound"
                            textSize = 12f
                            typeface = KeyoraType.of(context, 600)
                            setTextColor(accentInk)
                            gravity = Gravity.CENTER_VERTICAL
                            minHeight = dp(38)
                            setOnClickListener {
                                prefs.keySound = true
                                prefs.keySoundName = sound
                                feedback.preview()
                                refreshSelection()
                            }
                        })
                    }
                    setOnClickListener { choose(theme) }
                }
                swatchCards += theme.id to tile
                grid.addView(tile)
            }
            into.addView(grid)
            refreshSelection()
            into.post { fillThumbs(shown, thumbW) }
        }

        KeyoraThemes.GROUPS.forEach { (title, ids) ->
            val items = ids.map(KeyoraThemes::byId)
            root.addView(foldCard(title, "${items.size}", themePeek(items)) { themeGrid(this, items) })
        }

        // ===== Your photo =====
        root.addView(foldCard("Your photo", if (prefs.bgPhoto) "in use" else null, null) {
            addView(TextView(context).apply {
                text = "Put a picture of your own behind the keys. It works with any theme; the theme gives the keys their colour."
                textSize = 12.5f
                setTextColor(textMuted)
                setPadding(dp(4), 0, dp(4), dp(8))
            })
            addView(actionRow(if (prefs.bgPhoto) "Choose another photo" else "Choose a photo", true, accentInk) { pickPhoto.launch("image/*") })
            if (prefs.bgPhoto) {
                addView(fullDivider())
                addView(actionRow("Remove photo", true) {
                    prefs.bgPhoto = false
                    java.io.File(filesDir, KeyoraPrefs.PHOTO_FILE).delete()
                    renderRoute()
                })
            }
        })

        // ===== Make your own =====
        val mine = prefs.themeId == KeyoraThemes.CUSTOM
        root.addView(foldCard("Make your own", if (mine) "in use" else null, null) {
            fun pick(change: () -> Unit) {
                if (prefs.themeId == KeyoraThemes.AUTO) followRow?.performClick()
                change()
                prefs.themeId = KeyoraThemes.CUSTOM
                renderRoute()
            }
            fun swatchRow(count: Int, selected: Int, draw: (Int) -> GradientDrawable, spoken: (Int) -> String, onPick: (Int) -> Unit) =
                HorizontalScrollView(context).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(LinearLayout(context).apply {
                        setPadding(dp(2), dp(4), dp(2), dp(10))
                        repeat(count) { i ->
                            addView(View(context).apply {
                                background = draw(i).apply {
                                    shape = GradientDrawable.OVAL
                                    val on = mine && i == selected
                                    setStroke(dp(if (on) 3 else 1), if (on) accent else cardStroke)
                                }
                                contentDescription = spoken(i)
                                setOnClickListener { pick { onPick(i) } }
                            }, LinearLayout.LayoutParams(dp(38), dp(38)).apply { rightMargin = dp(10) })
                        }
                    })
                }
            addView(TextView(context).apply { text = "Background"; textSize = 12.5f; setTextColor(textMuted); setPadding(dp(4), 0, 0, 0) })
            addView(swatchRow(KeyoraThemes.BACKDROPS.size, prefs.customBackdrop, { i ->
                val (t, m, b) = KeyoraThemes.BACKDROPS[i]
                GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(t, m, b))
            }, { "Background ${it + 1}" }) { prefs.customBackdrop = it })
            addView(TextView(context).apply { text = "Accent"; textSize = 12.5f; setTextColor(textMuted); setPadding(dp(4), 0, 0, 0) })
            addView(swatchRow(KeyoraThemes.ACCENTS.size, KeyoraThemes.ACCENTS.indexOf(prefs.customAccent), { i ->
                GradientDrawable().apply { setColor(KeyoraThemes.ACCENTS[i]) }
            }, { "Accent ${it + 1}" }) { prefs.customAccent = KeyoraThemes.ACCENTS[it] })
            addView(TextView(context).apply { text = "Keys"; textSize = 12.5f; setTextColor(textMuted); setPadding(dp(4), 0, 0, dp(6)) })
            addView(choiceRow(KeyoraThemes.KEY_STYLES, { if (mine) prefs.customKeyStyle else -1 }) { i -> pick { prefs.customKeyStyle = i } }.first)
        })

        refreshSelection()
        root.post { fillThumbs(thumbViews, thumbW) }
        return pinned
    }

    // ===== Route 3: PREFERENCES =====

    /** Which of [KeyoraPrefs.SLOTS] the page is changing; null for the way the phone is held. */
    private var slotShown: String? = null

    private fun cardNote(note: String) = TextView(this).apply {
        text = note
        textSize = 12.5f
        setTextColor(textMuted)
        setPadding(dp(4), dp(2), dp(4), dp(8))
    }

    private fun rowTitle(title: String) = TextView(this).apply {
        text = title
        textSize = 14.5f
        setTextColor(textMain)
        setPadding(dp(4), dp(10), dp(4), 0)
    }

    private fun editGamePhrases() {
        val input = EditText(this).apply { setText(prefs.gamePhrases.joinToString(", ")); hint = "gg, help, push"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE }
        val box = FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(input) }
        AlertDialog.Builder(this)
            .setTitle("Quick chat, separated by commas")
            .setMessage("Put the ones you use most first: only as many show as fit above the keys.")
            .setView(box)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                prefs.gamePhrases = input.text.toString().replace('\n', ' ').split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                renderRoute()
            }
            .show()
    }

    private fun buildPreferencesRoute(root: LinearLayout) {
        val preview = keyboardPreview()
        root.addView(card(10, 10).apply {
            addView(sectionLabel("Preview"))
            addView(preview)
        })

        root.addView(card().apply {
            addView(sectionLabel("Size and layout"))
            addView(cardNote("Upright, sideways and games each keep their own. While typing, the Adjust tool does this by dragging: pull a corner or side, or move the middle."))
            val sideways = prefs.landscape
            val games = slotShown?.startsWith("_game") == true
            fun choose(sideways: Boolean, games: Boolean) {
                slotShown = (if (games) "_game" else "") + if (sideways) "_land" else ""
                renderRoute()
            }
            addView(choiceRow(listOf("Upright", "Sideways"), { if (sideways) 1 else 0 }) { choose(it == 1, games) }.first)
            addView(choiceRow(listOf("Normal", "In games"), { if (games) 1 else 0 }) { choose(sideways, it == 1) }.first)
            addView(fullDivider())

            val layouts = KeyoraPrefs.LAYOUTS.filter { it != KeyoraPrefs.SPLIT || sideways || resources.configuration.smallestScreenWidthDp >= 480 }
            addView(choiceRow(layouts.map { it.replaceFirstChar(Char::uppercaseChar) }, { layouts.indexOf(prefs.layoutMode) }) { prefs.layoutMode = layouts[it]; renderRoute() }.first)
            fun percent(title: String, note: String?, value: Float, from: Int, to: Int, set: (Float) -> Unit) =
                addView(makeSliderRow(title, note, "${(value * 100).roundToInt()}%", to - from, (value * 100).roundToInt() - from) { p, tv ->
                    set((from + p) / 100f)
                    tv.text = "${from + p}%"
                    preview.refreshAppearance()
                })
            when (prefs.layoutMode) {
                KeyoraPrefs.SPLIT -> {
                    percent("Gap in the middle", null, prefs.splitGap, 0, (KeyoraPrefs.MAX_SPLIT_GAP * 100).toInt()) { prefs.splitGap = it }
                    addView(makeToggleRow("Space bar in each half", "Off: one space bar across the gap", prefs.splitSpace) { prefs.splitSpace = it; preview.refreshAppearance() })
                }
                KeyoraPrefs.LEFT, KeyoraPrefs.RIGHT -> {
                    percent("Width", null, prefs.handWidth, (prefs.minHandWidth * 100).roundToInt(), 85) { prefs.handWidth = it }
                    KeyoraPrefs.SIDE_TOOLS.forEach { id ->
                        val name = if (id == "vault") "Clipboard" else id.replaceFirstChar(Char::uppercaseChar)
                        addView(makeToggleRow("$name button beside the keys", null, id in prefs.sideTools) { on ->
                            prefs.sideTools = KeyoraPrefs.SIDE_TOOLS.filter { if (it == id) on else it in prefs.sideTools }
                            preview.refreshAppearance()
                        })
                    }
                }
                KeyoraPrefs.FLOAT -> {
                    addView(makeSliderRow("Width", "Drag the bar under the keys to move it, its corner to resize it", "${prefs.floatWidthDp.toInt()}dp",
                        (KeyoraPrefs.MAX_FLOAT_DP - KeyoraPrefs.MIN_FLOAT_DP).toInt(), (prefs.floatWidthDp - KeyoraPrefs.MIN_FLOAT_DP).toInt()) { p, tv ->
                        prefs.floatWidthDp = KeyoraPrefs.MIN_FLOAT_DP + p
                        tv.text = "${prefs.floatWidthDp.toInt()}dp"
                    })
                    percent("Solidness", "Lower shows the app through the keyboard", prefs.floatAlpha, 40, 100) { prefs.floatAlpha = it }
                }
            }
            addView(fullDivider())
            addView(makeToggleRow("Number row", "Always show 1–0 above letters", prefs.showNumberRow) {
                prefs.showNumberRow = it
                preview.refreshAppearance()
            })
            addView(fullDivider())
            addView(rowTitle("Toolbar"))
            addView(choiceRow(listOf("Wide", "On the left", "Hidden"), { prefs.barMode }) { prefs.barMode = it; preview.refreshAppearance() }.first)
            addView(cardNote("Hidden also hides suggestions. Tap the small arrow above the keys to bring the toolbar back until the keyboard closes, or hold 123 for the tools."))
            addView(fullDivider())
            if (prefs.layoutMode != KeyoraPrefs.FLOAT) addView(makeSliderRow(
                "Keyboard position",
                "Move the keyboard up from the bottom edge",
                "${prefs.bottomLiftDp.toInt()}dp",
                KeyoraPrefs.MAX_LIFT_DP.toInt(),
                prefs.bottomLiftDp.toInt()
            ) { p, tv ->
                prefs.bottomLiftDp = p.toFloat()
                tv.text = "${p}dp"
                preview.refreshAppearance()
            })
            addView(makeSliderRow(
                "Key height",
                if (sideways) "Kept low enough to leave room for the app" else null,
                "${prefs.keyHeightDp.toInt()}dp",
                (KeyoraPrefs.MAX_KEY_HEIGHT_DP - KeyoraPrefs.MIN_KEY_HEIGHT_DP).toInt(),
                (prefs.keyHeightDp - KeyoraPrefs.MIN_KEY_HEIGHT_DP).toInt()
            ) { p, tv ->
                val v = KeyoraPrefs.MIN_KEY_HEIGHT_DP.toInt() + p
                prefs.keyHeightDp = v.toFloat()
                tv.text = "${v}dp"
                preview.refreshAppearance()
            })
            addView(makeSliderRow(
                "Space between keys",
                null,
                "${prefs.keyGapDp.roundToInt()}dp",
                (KeyoraPrefs.MAX_KEY_GAP_DP - KeyoraPrefs.MIN_KEY_GAP_DP).toInt(),
                (prefs.keyGapDp - KeyoraPrefs.MIN_KEY_GAP_DP).roundToInt()
            ) { p, tv ->
                prefs.keyGapDp = KeyoraPrefs.MIN_KEY_GAP_DP + p
                tv.text = "${prefs.keyGapDp.roundToInt()}dp"
                preview.refreshAppearance()
            })
            addView(fullDivider())
            addView(actionRow("Reset ${if (games) "games, " else ""}${if (sideways) "sideways" else "upright"}", true, accentInk) { prefs.resetSize(); renderRoute() })
        })

        root.addView(card().apply {
            addView(sectionLabel("Games and landscape"))
            addView(cardNote("Open a game's chat, then tap Game mode in Keyora's tools. That app then gets a small floating keyboard with its own size and place, the game stays on screen, and your quick chat is one tap away."))
            addView(actionRow("Quick chat: ${prefs.gamePhrases.joinToString(", ").ifEmpty { "none" }}", true, accentInk) { editGamePhrases() })
            addView(fullDivider())
            val count = prefs.gameApps.size
            addView(actionRow(if (count == 0) "Game mode isn't on in any app" else "On in $count ${if (count == 1) "app" else "apps"}. Turn off everywhere", count > 0) { prefs.gameApps = emptySet(); renderRoute() })
            addView(fullDivider())
            addView(makeToggleRow("Keep the app on screen sideways", "Android covers it with a full-screen text box otherwise", prefs.showAppBehind) { prefs.showAppBehind = it })
        })

        root.addView(card().apply {
            addView(sectionLabel("Text on the keys"))
            addView(makeSliderRow(
                "Key font size",
                null,
                "${(prefs.keyFontScale * 100).toInt()}%",
                50,
                ((prefs.keyFontScale - 0.8f) * 100f).toInt()
            ) { p, tv ->
                val pct = 80 + p
                prefs.keyFontScale = pct / 100f
                tv.text = "$pct%"
                preview.refreshAppearance()
            })
            addView(fullDivider())
            addView(makeToggleRow(
                "Follow device font",
                "Clamped so keys never overflow",
                prefs.followDeviceFontClamped
            ) {
                prefs.followDeviceFontClamped = it
                preview.refreshAppearance()
            })
        })

        root.addView(card().apply {
            addView(sectionLabel("Keys"))
            addView(makeToggleRow("Popup on press", "Show the letter above your finger", prefs.keyPopup) { prefs.keyPopup = it })
            addView(fullDivider())
            addView(makeToggleRow("Key hints", "Small hints on the keys, showing what holding them gives", prefs.showShortcutHints) { prefs.showShortcutHints = it; preview.refreshAppearance() })
            addView(fullDivider())
            addView(makeToggleRow("Key borders", "An outline around every key, in themes that have none", prefs.keyBorders) { prefs.keyBorders = it; preview.refreshAppearance() })
            addView(fullDivider())
            addView(makeToggleRow("Theme charms", "Stickers and faces, in themes that have them", prefs.themeCharms) { prefs.themeCharms = it; preview.refreshAppearance() })
            addView(fullDivider())
            addView(TextView(context).apply {
                text = "Hold a key for more characters"
                textSize = 14.5f
                setTextColor(textMain)
                setPadding(dp(4), dp(10), dp(4), 0)
            })
            addView(choiceRow(listOf("Short", "Medium", "Long"), { prefs.holdDelay }) { prefs.holdDelay = it }.first)
        })

        root.addView(pillButton("Reset layout defaults", false) {
            prefs.resetLayoutDefaults()
            renderRoute()
            Toast.makeText(this, "Layout defaults restored", Toast.LENGTH_SHORT).show()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        })
    }

    // ===== Route 4: TYPING & SHORTCUTS =====

    private fun buildTypingRoute(root: LinearLayout) {
        root.addView(card().apply {
            addView(sectionLabel("Writing help"))
            addView(rowTitle("Autocorrect"))
            addView(choiceRow(listOf("Off", "Gentle", "Strong"), { if (!prefs.autoCorrect) 0 else if (prefs.strongCorrect) 2 else 1 }) {
                prefs.autoCorrect = it > 0
                prefs.strongCorrect = it == 2
            }.first)
            addView(cardNote("Gentle fixes sure slips like “teh”, and guesses only once a sentence is clearly English. Banglish is never changed, only offered. Press delete right after a fix to undo it."))
            addView(fullDivider())
            addView(makeToggleRow("Word suggestions", "Offer words above the keys while you type. Swipe typing and Avro still show their choices", prefs.wordSuggestions) { prefs.wordSuggestions = it })
            addView(fullDivider())
            addView(makeToggleRow("Emoji suggestions", "Type love and ❤️ waits on the strip; tap it to add it after the word", prefs.emojiSuggestions) { prefs.emojiSuggestions = it })
            addView(fullDivider())
            addView(makeToggleRow("Swipe typing", "Slide across the letters to type a word; delete takes back the whole word", prefs.glideTyping) { prefs.glideTyping = it })
            addView(fullDivider())
            addView(makeToggleRow("Auto-capitals", "Start sentences with a capital letter", prefs.autoCapitals) { prefs.autoCapitals = it })
            addView(fullDivider())
            addView(makeToggleRow("Double-space full stop", "Tap space twice to end a sentence", prefs.doubleSpacePeriod) { prefs.doubleSpacePeriod = it })
            addView(fullDivider())
            addView(makeToggleRow("Calculator", "Type a sum ending in =, like 24*15=, and the answer waits on the strip", prefs.inlineCalc) { prefs.inlineCalc = it })
            addView(fullDivider())
            addView(makeToggleRow("Remember the language per app", "Each app opens in the language you last used there. The list stays on this phone and in your backups", prefs.perAppLanguage) { prefs.perAppLanguage = it })
            addView(fullDivider())
            addView(makeToggleRow("Slide on space moves the cursor", null, prefs.spaceCursor) { prefs.spaceCursor = it })
            addView(fullDivider())
            addView(makeToggleRow("Slide on delete takes whole words", "Off: letter by letter", prefs.backspaceWords) { prefs.backspaceWords = it })
            addView(fullDivider())
            addView(rowTitle("Speed of a held delete"))
            addView(choiceRow(listOf("Slow", "Normal", "Fast"), { prefs.backspaceSpeed }) { prefs.backspaceSpeed = it }.first)
            addView(fullDivider())
            addView(actionRow("Avro typing guide", true, accentInk) { showAvroGuide() })
        })

        if (VoiceModels.supported(this)) root.addView(card().apply {
            addView(sectionLabel("Voice typing"))
            addView(makeToggleRow("New voice typing (Test)", "Hears which language you speak and writes the punctuation, all on this phone. Off: Voice uses your phone's own speech service", prefs.voiceTest) {
                prefs.voiceTest = it
                if (it) VoiceModels.fetchMissing(context) else VoiceModels.remove(context)
                redraw(SettingsRoute.TYPING)
            })
            if (prefs.voiceTest) addView(cardNote(
                if (VoiceModels.ready(context)) "Ready. Tap Voice above the keys and speak Bangla, English, Hindi and more."
                else "Downloads about 106 MB by itself, once, on Wi-Fi. Until then Voice uses your phone's own speech service."
            ))
        })

        root.addView(card().apply {
            val shortcuts = prefs.textShortcuts
            addView(sectionLabel("Text shortcuts (${shortcuts.size})"))
            addView(TextView(context).apply {
                text = "Type a short word and its full text appears first on the strip, e.g. “addr” for your address."
                textSize = 12.5f
                setTextColor(textMuted)
                setPadding(dp(4), 0, dp(4), dp(8))
            })
            shortcuts.toSortedMap().forEach { (key, value) ->
                addView(actionRow("$key → ${value.replace('\n', ' ')}", true) {
                    AlertDialog.Builder(this@KeyoraSettingsActivity)
                        .setTitle("Delete “$key”?")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Delete") { _, _ ->
                            prefs.textShortcuts = prefs.textShortcuts - key
                            renderRoute()
                        }
                        .show()
                })
                addView(fullDivider())
            }
            addView(actionRow("Add a shortcut", true, accentInk) { showAddShortcut() })
        })

        root.addView(card().apply {
            addView(sectionLabel("Backup"))
            addView(TextView(context).apply {
                text = "One file with your settings, shortcuts and learned words, for a new phone. Copied text goes in only if you choose; copied photos and the AI key never do."
                textSize = 12.5f
                setTextColor(textMuted)
                setPadding(dp(4), 0, dp(4), dp(8))
            })
            addView(actionRow("Save a backup", true, accentInk) { backupClips = false; saveBackup.launch("keyora-backup.json") })
            addView(fullDivider())
            addView(actionRow("Save a backup with copied text", true, accentInk) {
                AlertDialog.Builder(this@KeyoraSettingsActivity)
                    .setTitle("Include copied text?")
                    .setMessage("Everything in your clipboard history goes into the file as plain text, including anything private you copied. Keep the file somewhere safe. Copied photos aren't included.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Include it") { _, _ -> backupClips = true; saveBackup.launch("keyora-backup.json") }
                    .show()
            })
            addView(fullDivider())
            addView(actionRow("Restore from a backup", true) {
                AlertDialog.Builder(this@KeyoraSettingsActivity)
                    .setTitle("Restore a backup?")
                    .setMessage("Your current settings, shortcuts and learned words are replaced by the ones in the file. Any copied text in it is added to your clipboard.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Choose file") { _, _ -> openBackup.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
                    .show()
            })
        })

        root.addView(card().apply {
            addView(sectionLabel("Gestures"))
            val rows = listOf(
                "Hold a key" to "Numbers and symbols. Z, X, C, V and A also offer undo, cut, copy, paste and select all",
                "Spacebar slide" to "Slide left or right to move the cursor",
                "Hold the spacebar, then slide" to "Shows your languages above the bar. Slide to one and let go to switch",
                "Backspace drag" to "Slide left from backspace to select what to delete, slide back to select less, lift to delete. Undo brings it back",
                "Hold ?123" to "Opens the tools, also while the toolbar is hidden",
                "Hold a toolbar icon" to "Lifts it so you can drag it. Move it along the bar, or drop it below to take it off",
                "Hold a suggestion" to "Forgets a word Keyora learned, like a typo that keeps coming back"
            )
            rows.forEachIndexed { idx, (key, desc) ->
                if (idx > 0) addView(fullDivider())
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(4), dp(10), dp(4), dp(10))
                    addView(TextView(context).apply {
                        text = key
                        textSize = 14f
                        typeface = KeyoraType.of(context, 600)
                        setTextColor(textMain)
                    })
                    addView(TextView(context).apply {
                        text = desc
                        textSize = 12.5f
                        setTextColor(textMuted)
                        setPadding(0, dp(2), 0, 0)
                    })
                })
            }
        })
    }

    /** Offline mini reference for Banglish (Avro); lives under Writing help beside the typing toggles. */
    private fun showAvroGuide() {
        val guide = """
            Banglish (Avro) turns Latin letters into বাংলা as you type. বাংলা types letters directly (Probhat).

            Consonants (capital letters matter)
            k ক · kh খ · g গ · gh ঘ · Ng ঙ · c চ · ch ছ · j জ · jh ঝ · NG ঞ
            T ট · Th ঠ · D ড · Dh ঢ · N ণ · t ত · th থ · d দ · dh ধ · n ন · p প · ph/f ফ · b ব · bh/v ভ · m ম
            z য · r র · l ল · sh/S শ · Sh ষ · R ড় · Rh ঢ় · y/Y য়

            Vowels (alone → vowel, after a consonant → kar)
            o অ · a আ/া · i ই/ি · I, ee ঈ/ী · u, oo উ/ু · U ঊ/ূ · rri ঋ/ৃ · e এ/ে · OI ঐ/ৈ · O ও/ো · OU ঔ/ৌ
            o after a consonant is usually silent: kemon → কেমন

            Joining and signs
            kkh or kx → ক্ষ · gg → জ্ঞ · ng → ং · ^ → ঁ · : → ঃ · $ → ৳ · t`` → ৎ · ,, → ্‌
            Consonant + r → র-ফলা (kri → ক্রি) · + y → য-ফলা (kya → ক্যা) · rr after a vowel → রেফ (korrmo → কর্ম)
            Clusters join automatically: onto → অন্ত, sk → স্ক, bondhu → বন্ধু. The offline word list picks real spellings: amra → আমরা, bhalo → ভালো, ag`lano → আগলানো.

            Escaping and symbols
            After a consonant, ` makes the next vowel stand alone: ek`i → একই, k`i → কই, am`ra → আমরা
            ` also gives a literal symbol: :` → :, ^` → ^, .` → .
            On the keyboard, tap 123 → More symbols for `, or hold ' and slide to `.

            Numbers
            0–9 → ০–৯. A full stop between digits stays . (1.5 → ১.৫).

            Everything here works offline, and the suggestion you pick is remembered on this phone.
        """.trimIndent()
        AlertDialog.Builder(this)
            .setTitle("Avro typing guide")
            .setMessage(guide)
            .setPositiveButton("Close", null)
            .show()
    }

    // ===== YOUR WORDS =====

    // ===== Route: LANGUAGES =====

    /** The language whose word list is being downloaded. */
    private var adding: String? = null

    private fun buildLanguagesRoute(root: LinearLayout) {
        fun note(words: String) = TextView(this).apply {
            text = words
            textSize = 12.5f
            setTextColor(textMuted)
            setPadding(dp(4), 0, dp(4), dp(8))
        }
        val picked = prefs.languages
        root.addView(card().apply {
            addView(sectionLabel("Your languages"))
            if (picked.size > 1) addView(note("Hold the space bar, then slide to a language and let go."))
            picked.forEachIndexed { i, code ->
                if (i > 0) addView(fullDivider())
                val language = Languages.of(context, code)
                val missing = language != null && !WordLists.has(context, language)
                addView(when {
                    missing && adding == code -> languageRow(Languages.name(context, code), "Word list missing", "Adding…", null)
                    missing -> languageRow(Languages.name(context, code), "Word list missing", "Download") { addLanguage(code) }
                    else -> languageRow(Languages.name(context, code), if (language == null) builtIn(code) else "On this phone, works offline", "Remove", if (picked.size > 1) ({ removeLanguage(code) }) else null)
                })
            }
        })

        root.addView(card().apply {
            addView(sectionLabel("Letters"))
            addView(actionRow("Letter layout", true) { pickLayoutLanguage() })
        })

        root.addView(card().apply {
            addView(sectionLabel("Add a language"))
            addView(note("Keyora downloads its word list from GitHub once, then it works offline. These languages are in beta: tell us on GitHub what reads wrong."))
            val rest = listOf("en", "banglish", "bn").map { Triple(it, Languages.name(context, it), builtIn(it)) } +
                Languages.all(context).map { Triple(it.code, it.name, "${it.english} · ${it.bytes / 1000} KB") }
            rest.filter { it.first !in picked }.forEachIndexed { i, (code, name, detail) ->
                if (i > 0) addView(fullDivider())
                addView(if (adding == code) languageRow(name, detail, "Adding…", null) else languageRow(name, detail, "Add") { addLanguage(code) })
            }
        })
    }

    private fun builtIn(code: String) = when (code) {
        "banglish" -> "English letters, writes Bangla (Avro): ami is আমি · Built in"
        "bn" -> "Bangla letters on the keys (${layoutName(prefs.banglaLayout)}) · Built in"
        else -> "Built in"
    }

    private fun languageRow(name: String, detail: String, action: String, onTap: (() -> Unit)?) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), dp(10), dp(4), dp(10))
        contentDescription = if (action == "Adding…" || onTap != null) "$action $name, $detail" else "$name, $detail"
        isFocusable = true
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(context).apply { text = name; textSize = 14.5f; setTextColor(textMain) })
            addView(TextView(context).apply { text = detail; textSize = 12f; setTextColor(textMuted); setPadding(0, dp(2), 0, 0) })
        })
        if (onTap != null || action == "Adding…") addView(TextView(context).apply {
            text = action
            textSize = 14f
            typeface = KeyoraType.of(context, 600)
            setTextColor(if (action == "Remove" || onTap == null) textMuted else accentInk)
            setPadding(dp(12), dp(6), 0, dp(6))
        })
        onTap?.let { tap -> setOnClickListener { tap() } }
    }

    private fun addLanguage(code: String) {
        if (adding != null) return
        if (code !in prefs.languages && prefs.languages.size >= KeyoraPrefs.MAX_LANGUAGES) {
            Toast.makeText(this, "Up to ${KeyoraPrefs.MAX_LANGUAGES} languages. Remove one first", Toast.LENGTH_SHORT).show()
            return
        }
        val language = Languages.of(this, code)
        if (language == null || WordLists.has(this, language)) return languageAdded(code)
        adding = code
        redrawLanguages()
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { WordLists.download(applicationContext, language) }
            adding = null
            result.onSuccess { languageAdded(code) }.onFailure {
                Log.w("Keyora", "Couldn't download $code", it)
                redrawLanguages()
                val why = if (it is java.io.IOException) "Connect to the internet to add ${language.name}" else "${language.name} didn't download. Try again later"
                Toast.makeText(this@KeyoraSettingsActivity, why, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun languageAdded(code: String) {
        prefs.languages = (prefs.languages + code).distinct()
        UserModel.applyPacks(this, prefs.banglish)
        redrawLanguages()
        Toast.makeText(this, "${Languages.name(this, code)} added", Toast.LENGTH_SHORT).show()
    }

    private fun removeLanguage(code: String) {
        val language = Languages.of(this, code)
        val name = Languages.name(this, code)
        AlertDialog.Builder(this)
            .setTitle("Remove $name?")
            .setMessage(if (language == null) "You can add it back any time." else "Its word list is deleted from this phone. Words Keyora learned from you stay, and you can add it back any time.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Remove") { _, _ ->
                prefs.languages = prefs.languages - code
                // If the active language was removed, persist the fallback the getter picked
                prefs.language = prefs.language
                UserModel.applyPacks(this, prefs.banglish)
                language?.let { WordLists.remove(this, it) }
                redrawLanguages()
            }
            .show()
    }

    /** Shows the page again without losing the place in it. */
    private fun redrawLanguages() = redraw(SettingsRoute.LANGUAGES)

    private fun redraw(route: SettingsRoute) {
        if (currentRoute != route) return
        val y = pageScroll()?.scrollY ?: 0
        renderRoute()
        pageScroll()?.let { it.post { it.scrollTo(0, y) } }
    }

    private fun pageScroll(): ScrollView? =
        (hostContainer.getChildAt(0) as? ViewGroup)?.let { page -> (0 until page.childCount).firstNotNullOfOrNull { page.getChildAt(it) as? ScrollView } }

    private fun pickLayoutLanguage() {
        // Banglish types on the English letters; বাংলা chooses between Probhat and Unijoy
        val codes = prefs.languages.ifEmpty { listOf("en") }.map { if (it == "bn") "bn" else if (Languages.of(this, it) == null) "en" else it }.distinct()
        if (codes.size == 1) return pickLayout(codes[0])
        AlertDialog.Builder(this)
            .setTitle("Letter layout for")
            .setItems(codes.map { code ->
                val current = if (code == "bn") prefs.banglaLayout else prefs.layoutOf(Languages.of(this, code))
                "${Languages.name(this, code)}: ${layoutName(current)}"
            }.toTypedArray()) { _, i -> pickLayout(codes[i]) }
            .show()
    }

    private fun pickLayout(code: String) {
        if (code == "bn") {
            val options = KeyoraPrefs.BANGLA_LAYOUTS
            AlertDialog.Builder(this)
                .setTitle("বাংলা layout")
                .setSingleChoiceItems(options.map(::layoutName).toTypedArray(), options.indexOf(prefs.banglaLayout)) { d, i ->
                    prefs.banglaLayout = options[i]
                    d.dismiss()
                    redrawLanguages()
                }
                .show()
            return
        }
        val language = Languages.of(this, code)
        val options = (listOfNotNull(language?.layout) + KeyoraPrefs.LATIN_LAYOUTS).distinct()
        AlertDialog.Builder(this)
            .setTitle("${Languages.name(this, code)} letters")
            .setSingleChoiceItems(options.map(::layoutName).toTypedArray(), options.indexOf(prefs.layoutOf(language))) { d, i ->
                prefs.setLayout(language, options[i])
                d.dismiss()
                redrawLanguages()
            }
            .show()
    }

    private fun layoutName(layout: String) = if (layout in KeyoraPrefs.LATIN_LAYOUTS) layout.uppercase() else layout.replaceFirstChar(Char::uppercaseChar)

    private fun buildWordsRoute(root: LinearLayout) {
        val model = UserModel.shared(this)
        var learned = model.learned()
        root.addView(card(14, 12).apply {
            addView(sectionLabel("Learning"))
            addView(makeToggleRow("Learn new words", "Off: words already learned stay, nothing new is added", prefs.learnWords) { prefs.learnWords = it })
            addView(TextView(context).apply {
                text = "Everything stays on this phone and stops in password fields and private tabs. Hold a suggestion above the keys to forget it."
                textSize = 12.5f
                setTextColor(textMuted)
                setPadding(dp(4), dp(8), dp(4), dp(4))
            })
            addView(TextView(context).apply {
                text = "Words: ${learned.size} · Word pairs: ${model.pairCount()}"
                textSize = 13.5f
                typeface = KeyoraType.of(context, 600)
                setTextColor(accentInk)
                setPadding(dp(4), dp(10), dp(4), dp(2))
            })
        })

        root.addView(card(14, 12).apply {
            addView(sectionLabel("Words"))
            val search = makeInput("Search your words…", "")
            val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            fun populate() {
                list.removeAllViews()
                val q = search.text.toString().trim().lowercase()
                val matches = learned.filter { q.isEmpty() || q in it.first.lowercase() }
                matches.take(WORDS_SHOWN).forEachIndexed { i, (word, count) ->
                    if (i > 0) list.addView(fullDivider())
                    list.addView(LinearLayout(context).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        addView(TextView(context).apply {
                            text = word
                            textSize = 14.5f
                            setTextColor(textMain)
                            setPadding(dp(4), dp(10), dp(4), dp(10))
                        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                        addView(TextView(context).apply {
                            text = "$count×"
                            textSize = 12.5f
                            setTextColor(textMuted)
                        })
                        addView(KeyoraIcons.ToolIconView(context, "close", textMuted).apply {
                            contentDescription = "Forget $word"
                            setOnClickListener {
                                model.forget(word)
                                model.save()
                                prefs.learnedWords = prefs.learnedWords - word.lowercase()
                                learned = model.learned()
                                populate()
                            }
                        }, LinearLayout.LayoutParams(dp(44), dp(44)))
                    })
                }
                val note = when {
                    matches.isEmpty() && q.isEmpty() -> "Nothing learned yet. Type with Keyora and your words appear here."
                    matches.isEmpty() -> "No matches for “$q”."
                    matches.size > WORDS_SHOWN -> "And ${matches.size - WORDS_SHOWN} more. Search to find them."
                    else -> return
                }
                list.addView(TextView(context).apply {
                    text = note
                    textSize = 12.5f
                    setTextColor(textMuted)
                    setPadding(dp(4), dp(10), dp(4), dp(4))
                })
            }
            search.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = populate()
                override fun afterTextChanged(s: Editable?) = Unit
            })
            addView(actionRow("Add a word", true, accentInk) { showAddWord() })
            addView(actionRow("Export words", learned.isNotEmpty(), accentInk) { exportWords.launch("keyora-words.tsv") })
            addView(actionRow("Import words", true) { importWords.launch(arrayOf("text/tab-separated-values", "text/plain", "application/octet-stream")) })
            if (learned.isNotEmpty()) addView(search.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(8); bottomMargin = dp(4)
                }
            })
            populate()
            addView(list)
        })
        if (learned.isNotEmpty()) root.addView(pillButton("Forget everything learned", false) { confirmForget() })
    }

    private fun showAddWord() {
        val input = EditText(this).apply { hint = "A name, place or word"; isSingleLine = true; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS }
        val box = FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(input) }
        AlertDialog.Builder(this)
            .setTitle("Add a word")
            .setView(box)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Add") { _, _ ->
                val model = UserModel.shared(this)
                if (model.add(input.text.toString().trim())) {
                    prefs.learnedWords = prefs.learnedWords + Letters.lower(input.text.toString().trim())
                    model.save()
                    renderRoute()
                } else Toast.makeText(this, "Add one word, letters only", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun confirmForget() {
        AlertDialog.Builder(this)
            .setTitle("Forget learned words?")
            .setMessage("Keyora forgets every word and phrase it learned from your typing. This can't be undone.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Forget") { _, _ ->
                UserModel.shared(this).apply { forgetAll(); save() }
                prefs.learnedWords = emptySet()
                renderRoute()
            }
            .show()
    }

    // ===== SOUND & VIBRATION =====

    private fun buildFeedbackRoute(root: LinearLayout) {
        // First, so the keyboard never covers it
        root.addView(card().apply {
            addView(sectionLabel("Try it"))
            addView(makeInput("Type here to hear and feel it", ""))
        })

        root.addView(card().apply {
            addView(sectionLabel("Sound"))
            addView(makeToggleRow("Sound on keypress", "Stays quiet while your phone is on silent", prefs.keySound) {
                prefs.keySound = it
                if (it) feedback.preview()
                renderRoute()
            })
            if (!prefs.keySound) return@apply
            addView(fullDivider())
            val names = KeyFeedback.SOUNDS.keys.toList()
            // Two rows, so the names stay readable on narrow phones
            val rows = names.chunked(3)
            val refreshers = mutableListOf<() -> Unit>()
            rows.forEach { row ->
                val (view, refresh) = choiceRow(row.map { KeyFeedback.SOUNDS.getValue(it) }, { row.indexOf(prefs.keySoundName) }) {
                    prefs.keySoundName = row[it]
                    refreshers.forEach { r -> r() }
                    feedback.preview()
                }
                refreshers += refresh
                addView(view)
            }
            addView(fullDivider())
            addView(makeSliderRow("Volume", null, "${prefs.keySoundVolume}%", 19, prefs.keySoundVolume / 5 - 1) { p, tv ->
                val v = (p + 1) * 5
                prefs.keySoundVolume = v
                tv.text = "$v%"
                feedback.preview()
            })
        })

        root.addView(card().apply {
            addView(sectionLabel("Vibration"))
            addView(makeToggleRow("Vibrate on keypress", "A tap you can feel for each key", prefs.hapticEnabled) {
                prefs.hapticEnabled = it
                feedback.buzz(root)
                renderRoute()
            })
            if (!prefs.hapticEnabled) return@apply
            addView(fullDivider())
            addView(choiceRow(listOf("Phone", "Light", "Medium", "Strong"), { prefs.hapticLevel }) {
                prefs.hapticLevel = it
                feedback.buzz(root)
            }.first)
            addView(TextView(context).apply {
                text = "Phone uses the keyboard tap set in your phone's own settings."
                textSize = 12f
                setTextColor(textMuted)
                setPadding(dp(4), 0, dp(4), dp(6))
            })
        })
    }

    /** Buttons side by side with one chosen. Returns the row and a function that redraws which one is chosen. */
    private fun choiceRow(labels: List<String>, selected: () -> Int, onPick: (Int) -> Unit): Pair<LinearLayout, () -> Unit> {
        val buttons = labels.map { label ->
            TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                textSize = 13f
                maxLines = 1
                typeface = KeyoraType.of(context, 600)
                minHeight = dp(44)
            }
        }
        val refresh = {
            buttons.forEachIndexed { i, b ->
                val on = i == selected()
                b.setTextColor(if (on) KeyoraThemes.DAY.accentFg else textMain)
                b.background = rounded(if (on) accent else cardBg, 10f, if (on) 0 else cardStroke, 1f)
                b.contentDescription = if (on) "${b.text}, selected" else b.text
            }
        }
        refresh()
        val row = LinearLayout(this).apply {
            setPadding(dp(4), dp(8), dp(4), dp(8))
            buttons.forEachIndexed { i, b ->
                b.setOnClickListener { onPick(i); refresh() }
                addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i < buttons.lastIndex) rightMargin = dp(8) })
            }
        }
        return row to refresh
    }

    /** A tappable text row inside a card. */
    private fun actionRow(label: String, enabled: Boolean, color: Int = textMain, onTap: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 14f
        typeface = KeyoraType.of(context, 600)
        setTextColor(color)
        alpha = if (enabled) 1f else 0.4f
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(4), dp(12), dp(4), dp(12))
        if (enabled) setOnClickListener { onTap() }
    }

    private fun showAddShortcut() {
        val key = EditText(this).apply { hint = "Shortcut, e.g. addr"; isSingleLine = true; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS }
        val value = EditText(this).apply { hint = "Full text"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(key)
            addView(value)
        }
        AlertDialog.Builder(this)
            .setTitle("New text shortcut")
            .setView(box)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                // Only letters: the strip matches the word being typed
                val k = key.text.toString().trim().lowercase().filter { it.isLetter() || it == '\'' }
                val v = value.text.toString().trim()
                if (k.isEmpty() || v.isEmpty()) return@setPositiveButton Toast.makeText(this, "Add both a shortcut and its text", Toast.LENGTH_SHORT).show()
                prefs.textShortcuts = prefs.textShortcuts + (k to v)
                renderRoute()
            }
            .show()
    }

    // ===== Route 5: CLIPBOARD VAULT =====

    private fun buildVaultRoute(root: LinearLayout) {
        val generation = routeGeneration
        root.addView(card().apply {
            addView(sectionLabel("Privacy"))
            addView(cardNote("In password boxes Keyora offers no words, learns nothing and saves nothing you copy. Your clipboard never leaves this phone unless you put it in a backup."))
            addView(makeToggleRow(
                "Skip codes and passwords",
                "Ignore 4–8 digit codes and anything that mentions a password",
                prefs.skipOtp
            ) { prefs.skipOtp = it })
            addView(fullDivider())
            addView(makeToggleRow("Offer what I just copied", "Show it above the keys for one-tap pasting", prefs.clipOnStrip) { prefs.clipOnStrip = it })
            addView(fullDivider())
            addView(makeToggleRow(
                "Paste new screenshots",
                "Copies each screenshot you take and shows it above the keys, ready to paste. Needs access to photos",
                prefs.screenshotOnStrip && ScreenshotWatcher.hasPermission(this@KeyoraSettingsActivity)
            ) { on ->
                prefs.screenshotOnStrip = on
                if (on && !ScreenshotWatcher.hasPermission(this@KeyoraSettingsActivity)) askPhotos.launch(ScreenshotWatcher.PERMISSION)
            })
            addView(fullDivider())
            addView(makeToggleRow(
                "Pause clipboard",
                "Stop saving what you copy until you turn this off",
                prefs.incognito
            ) { prefs.incognito = it })
            addView(fullDivider())
            val retentionLabel = when (prefs.clipRetentionHours) {
                1 -> "Auto-clear unpinned: 1 hour"
                24 -> "Auto-clear unpinned: 24 hours"
                168 -> "Auto-clear unpinned: 7 days"
                else -> "Auto-clear unpinned: Never"
            }
            addView(actionRow(retentionLabel, true) {
                val options = KeyoraPrefs.RETENTION_OPTIONS
                val labels = arrayOf("Never", "After 1 hour", "After 24 hours", "After 7 days")
                AlertDialog.Builder(this@KeyoraSettingsActivity)
                    .setTitle("Auto-clear unpinned clips")
                    .setSingleChoiceItems(labels, options.indexOf(prefs.clipRetentionHours).coerceAtLeast(0)) { d, i ->
                        prefs.clipRetentionHours = options[i]
                        val hours = options[i]
                        d.dismiss()
                        lifecycleScope.launch {
                            if (hours > 0) {
                                val cutoff = System.currentTimeMillis() - hours * 3_600_000L
                                withContext(Dispatchers.IO) { vault.pruneOlderThan(cutoff) }
                            }
                            renderRoute()
                        }
                    }
                    .show()
            })
        })

        val clipsCard = card()
        val listHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val countLabel = sectionLabel("Saved clips")

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(countLabel.apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            val clearBtn = TextView(context).apply {
                text = "Clear all"
                textSize = 12.5f
                typeface = KeyoraType.of(context, 600)
                setTextColor(danger)
                setPadding(dp(8), dp(4), dp(4), dp(8))
                setOnClickListener {
                    lifecycleScope.launch {
                        val count = withContext(Dispatchers.IO) { vault.count() }
                        if (count == 0) return@launch
                        AlertDialog.Builder(this@KeyoraSettingsActivity)
                            .setTitle("Clear clipboard?")
                            .setMessage("This permanently deletes every saved clip and photo, including pinned ones.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Clear all") { _, _ ->
                                lifecycleScope.launch {
                                    withContext(Dispatchers.IO) { vault.clearAll() }
                                    renderRoute()
                                }
                            }
                            .show()
                    }
                }
            }
            addView(clearBtn)
        }
        clipsCard.addView(headerRow)

        val searchBox = makeInput("Search saved clips…", "")
        val owner = this
        var populateJob: Job? = null
        fun populate(query: String, debounceMs: Long = 0) {
            populateJob?.cancel()
            populateJob = lifecycleScope.launch {
                if (debounceMs > 0) delay(debounceMs)
                val (items, total) = withContext(Dispatchers.IO) {
                    vault.list(query = query, limit = 100) to vault.count()
                }
                if (!isActive || generation != routeGeneration) return@launch
                listHost.removeAllViews()
                countLabel.text = "Saved clips ($total)"
                if (items.isEmpty()) {
                    listHost.addView(TextView(owner).apply {
                        text = if (query.isBlank()) "No saved clips yet.\nCopy text or a photo anywhere and it stays here until you delete it."
                        else "No clips match \"$query\"."
                        textSize = 13f
                        gravity = Gravity.CENTER
                        setTextColor(textMuted)
                        setPadding(dp(12), dp(22), dp(12), dp(18))
                    })
                    return@launch
                }
                items.forEachIndexed { idx, clip ->
                    if (idx > 0) listHost.addView(fullDivider())
                    val row = LinearLayout(owner).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(2), dp(10), dp(2), dp(10))
                    }
                    clip.file?.let { name ->
                        row.addView(ImageView(owner).apply {
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            background = rounded(secondaryBg, 10f)
                            clipToOutline = true
                            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56)).apply { rightMargin = dp(12) }
                            lifecycleScope.launch {
                                withContext(Dispatchers.IO) { vault.images.thumbnail(name) }?.let(::setImageBitmap)
                            }
                        })
                    }
                    row.addView(LinearLayout(owner).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        addView(TextView(context).apply {
                            text = clip.label
                            textSize = 13.5f
                            maxLines = 3
                            ellipsize = TextUtils.TruncateAt.END
                            setTextColor(textMain)
                        })
                        addView(TextView(context).apply {
                            text = if (clip.pinned) "Pinned · ${clip.type}" else clip.type
                            textSize = 11f
                            setTextColor(if (clip.pinned) accentInk else textMuted)
                            setPadding(0, dp(2), 0, 0)
                        })
                    })
                    row.addView(KeyoraIcons.ToolIconView(owner, if (clip.pinned) "unpin" else "pin", if (clip.pinned) accentInk else textMuted).apply {
                        contentDescription = if (clip.pinned) "Unpin clip" else "Pin clip"
                        setOnClickListener {
                            owner.lifecycleScope.launch {
                                withContext(Dispatchers.IO) { vault.togglePin(clip.id, !clip.pinned) }
                                populate(searchBox.text.toString())
                            }
                        }
                    }, LinearLayout.LayoutParams(dp(44), dp(44)))
                    row.addView(KeyoraIcons.ToolIconView(owner, "trash", textMuted).apply {
                        contentDescription = "Delete clip"
                        setOnClickListener {
                            owner.lifecycleScope.launch {
                                withContext(Dispatchers.IO) { vault.delete(clip.id) }
                                populate(searchBox.text.toString())
                            }
                        }
                    }, LinearLayout.LayoutParams(dp(44), dp(44)))
                    listHost.addView(row)
                }
            }
        }

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                populate(s?.toString().orEmpty(), 180)
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        clipsCard.addView(searchBox)
        clipsCard.addView(listHost)
        populate("")
        root.addView(clipsCard)
    }

    // ===== Route 6: QUIET AI =====

    private fun buildAiRoute(root: LinearLayout) {
        val statusCard = card(14, 12).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(View(context).apply {
                background = rounded(if (ai.isConfigured) success else textMuted, 99f)
                layoutParams = LinearLayout.LayoutParams(dp(9), dp(9)).apply { rightMargin = dp(10) }
            })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(context).apply {
                    text = if (ai.isConfigured) "API key saved securely" else "No API key configured"
                    textSize = 14f
                    typeface = KeyoraType.of(context, 600)
                    setTextColor(textMain)
                })
                addView(TextView(context).apply {
                    text = "Direct HTTPS · Encrypted with Android Keystore"
                    textSize = 12f
                    setTextColor(textMuted)
                })
            })
        }
        root.addView(statusCard)

        root.addView(card().apply {
            addView(sectionLabel("Where your text goes"))
            addView(TextView(context).apply {
                text = "Straight from this phone to the provider you choose below, with your own key. There is no Keyora server in between.\n\n" +
                    "The keyboard shows you the text first and sends it only when you tap a style. After that, the provider's own privacy policy applies."
                textSize = 13f
                setTextColor(textMuted)
                setLineSpacing(0f, 1.2f)
            })
        })

        val formCard = card()
        formCard.addView(sectionLabel("Provider"))
        val baseUrlInput = makeInput("https://openrouter.ai/api/v1", ai.baseUrl)
        val modelInput = makeInput("openai/gpt-4o-mini", ai.model)
        val apiKeyInput = makeInput("Paste API key", ai.apiKey, password = true)

        val presets = listOf(
            Triple("OpenRouter", "https://openrouter.ai/api/v1", "openai/gpt-4o-mini"),
            Triple("OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
            Triple("Groq", "https://api.groq.com/openai/v1", "llama-3.1-8b-instant")
        )
        val chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        presets.forEach { (label, url, mdl) ->
            chipRow.addView(TextView(this).apply {
                text = label
                textSize = 12.5f
                typeface = KeyoraType.of(context, 600)
                setTextColor(textMain)
                background = rounded(secondaryBg, 99f)
                setPadding(dp(12), dp(7), dp(12), dp(7))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = dp(8) }
                setOnClickListener {
                    baseUrlInput.setText(url)
                    modelInput.setText(mdl)
                }
            })
        }
        formCard.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
            addView(chipRow)
        })

        formCard.addView(fieldLabel("Base URL (OpenAI-compatible)"))
        formCard.addView(baseUrlInput)
        formCard.addView(fieldLabel("Model ID"))
        formCard.addView(modelInput)
        formCard.addView(fieldLabel("API Key"))
        formCard.addView(apiKeyInput)

        var showKey = false
        formCard.addView(TextView(this).apply {
            text = "Show API Key"
            textSize = 12.5f
            typeface = KeyoraType.of(context, 600)
            setTextColor(accentInk)
            setPadding(dp(2), dp(2), dp(2), dp(12))
            setOnClickListener {
                showKey = !showKey
                apiKeyInput.inputType = if (showKey) {
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                } else {
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                }
                apiKeyInput.setSelection(apiKeyInput.text.length)
                text = if (showKey) "Hide API Key" else "Show API Key"
            }
        })

        formCard.addView(pillButton("Save AI Settings", true) {
            val url = baseUrlInput.text.toString().trim().trimEnd('/')
            if (!ByokAiClient.isHttpsUrl(url)) {
                Toast.makeText(this, "Base URL must start with https://", Toast.LENGTH_SHORT).show()
                return@pillButton
            }
            ai.baseUrl = url
            ai.model = modelInput.text.toString()
            ai.apiKey = apiKeyInput.text.toString()
            Toast.makeText(this, "AI settings saved", Toast.LENGTH_SHORT).show()
            renderRoute()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = if (ai.isConfigured) dp(8) else 0 }
        })

        if (ai.isConfigured) {
            formCard.addView(pillButton("Clear API Key", false) {
                ai.apiKey = ""
                Toast.makeText(this, "API key cleared", Toast.LENGTH_SHORT).show()
                renderRoute()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            })
        }
        root.addView(formCard)
    }

    // ===== Route 7: ABOUT & PRIVACY =====

    private fun buildAboutRoute(root: LinearLayout) {
        val version = currentVersion()
        fun wide() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
        root.addView(card().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(20), dp(16), dp(20))
            addView(ImageView(context).apply {
                setImageResource(R.mipmap.ic_launcher)
                contentDescription = "Keyora icon"
                clipToOutline = true
                background = rounded(Color.parseColor("#11151B"), 16f)
                layoutParams = LinearLayout.LayoutParams(dp(56), dp(56)).apply { bottomMargin = dp(10) }
            })
            addView(TextView(context).apply {
                text = "Keyora Keyboard"
                gravity = Gravity.CENTER
                textSize = 18f
                typeface = KeyoraType.of(context, 700)
                setTextColor(textMain)
            })
            addView(TextView(context).apply {
                text = "Version $version"
                gravity = Gravity.CENTER
                textSize = 12.5f
                setTextColor(textMuted)
                setPadding(0, dp(2), 0, 0)
            })
        })

        root.addView(card().apply {
            addView(sectionLabel("Updates"))
            val status = TextView(context).apply {
                text = "Keyora checks the public GitHub release page for new versions."
                textSize = 13f
                setTextColor(textMuted)
                setPadding(dp(4), 0, dp(4), dp(8))
            }
            addView(status)
            var checkButton: Button? = null
            checkButton = pillButton("Check for updates", true) {
                val button = checkButton ?: return@pillButton
                button.isEnabled = false
                button.text = "Checking…"
                status.text = "Checking GitHub…"
                lifecycleScope.launch {
                    val result = withContext(Dispatchers.IO) { UpdateChecker.check(version) }
                    if (isFinishing || isDestroyed) return@launch
                    button.isEnabled = true
                    button.text = "Check for updates"
                    when (result) {
                        is UpdateCheck.Available -> {
                            status.text = "Keyora ${result.info.version} is available."
                            updateSheet(result.info).showAvailable()
                        }
                        UpdateCheck.UpToDate -> {
                            status.text = "You're up to date (version $version)."
                            Toast.makeText(this@KeyoraSettingsActivity, "Keyora is up to date", Toast.LENGTH_SHORT).show()
                        }
                        UpdateCheck.Failed -> {
                            status.text = "Couldn't check right now. Check your connection and try again."
                            Toast.makeText(this@KeyoraSettingsActivity, "Couldn't check for updates", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            addView(checkButton, wide())
            addView(makeToggleRow(
                "Notify me about updates",
                "Checks GitHub about once a day and shows a notification when a new version is out.",
                prefs.updateAlerts
            ) { toggleUpdateAlerts(it) })
        })

        root.addView(card(0, 4).apply {
            addView(makeNavRow("incog", "Why Keyora is private", "Offline · No ads · No tracking") { navigateTo(SettingsRoute.PRIVACY) })
        })

        root.addView(pillButton("Open-source licences", false) {
            AlertDialog.Builder(this)
                .setTitle("Open-source licences")
                .setMessage(assets.open("licenses.txt").bufferedReader().readText())
                .setPositiveButton("Close", null)
                .show()
        }, wide())
        root.addView(pillButton("Open system keyboard settings", false) {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        })

        root.addView(pillButton("Reset settings", false) {
            AlertDialog.Builder(this)
                .setTitle("Reset preferences?")
                .setMessage("Restores the theme, layout and typing defaults. Your clipboard and API key are kept.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Reset") { _, _ ->
                    prefs.themeId = KeyoraThemes.AUTO
                    prefs.autoCorrect = true
                    prefs.autoCapitals = true
                    prefs.doubleSpacePeriod = true
                    prefs.emojiSuggestions = true
                    prefs.glideTyping = true
                    prefs.languages = listOf("en", "banglish", "bn")
                    prefs.language = "en"
                    prefs.latinLayout = "qwerty"
                    prefs.keySound = false
                    prefs.resetLayoutDefaults()
                    prefs.hapticEnabled = true
                    prefs.hapticLevel = 2
                    prefs.keySoundName = "soft"
                    prefs.keySoundVolume = 50
                    prefs.wordSuggestions = true
                    prefs.learnWords = true
                    prefs.inlineCalc = true
                    prefs.clipOnStrip = true
                    prefs.clipRetentionHours = 0
                    prefs.banglaLayout = "probhat"
                    prefs.skinTone = 0
                    prefs.skipOtp = true
                    prefs.incognito = false
                    prefs.bgPhoto = false
                    runCatching { java.io.File(filesDir, KeyoraPrefs.PHOTO_FILE).delete() }
                    UserModel.applyPacks(this, prefs.banglish)
                    Toast.makeText(this, "Preferences reset", Toast.LENGTH_SHORT).show()
                    renderRoute()
                }
                .show()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        })
    }

    // ===== Dedicated Privacy Summary =====

    private fun buildPrivacyRoute(root: LinearLayout) {
        fun bullets(items: List<String>, target: LinearLayout) {
            items.forEach { bullet ->
                target.addView(TextView(target.context).apply {
                    text = "•  $bullet"
                    textSize = 13.5f
                    setTextColor(textMain)
                    setLineSpacing(0f, 1.18f)
                    setPadding(dp(4), dp(4), dp(4), dp(4))
                })
            }
        }

        root.addView(card(14, 12).apply {
            addView(sectionLabel("Why Keyora is private"))
            bullets(listOf(
                "Core typing (English, Banglish, বাংলা, swipe, autocorrect) works 100% offline",
                "No ads, no account, no analytics, and no Keyora servers",
                "Open source under GPL-3.0 so anyone can inspect the code",
                "Android cloud backup is turned off for Keyora data"
            ), this)
        })

        root.addView(card(14, 12).apply {
            addView(sectionLabel("What stays on this phone"))
            bullets(listOf(
                "Learned words and Avro choices stay in a local file you can export or delete",
                "Learning stops in password fields, private tabs, and when paused",
                "Copied text and photos stay on this phone until you delete them",
                "One-time codes, passwords and API keys it recognises aren't saved to the clipboard, unless you turn that off"
            ), this)
        })

        root.addView(card(14, 12).apply {
            addView(sectionLabel("Optional network uses"))
            bullets(listOf(
                "Downloading an extra language word list from GitHub (SHA-256 verified, then offline)",
                "Checking GitHub for updates when you tap Check for updates or turn on update alerts",
                "Voice typing, which uses your phone's speech service only after you tap Voice",
                "Downloading the models for the new voice typing test from Hugging Face (SHA-256 verified), only if you turn it on; with it your voice stays on this phone",
                "Quiet AI, which shows your text first and sends it directly to your provider with your encrypted API key"
            ), this)
            addView(TextView(context).apply {
                text = "Keyora only uses the internet when you trigger one of the optional actions above."
                textSize = 12.5f
                setTextColor(textMuted)
                setPadding(dp(4), dp(8), dp(4), dp(2))
            })
        })

        root.addView(card(0, 4).apply {
            addView(sectionLabel("Manage").apply { setPadding(dp(16), dp(14), dp(16), dp(2)) })
            addView(makeNavRow("words", "Your words", "Export, import or forget learned words") { navigateTo(SettingsRoute.WORDS) })
            addView(divider())
            addView(makeNavRow("vault", "Clipboard", "Retention, OTP skipping and clearing") { navigateTo(SettingsRoute.VAULT) })
            addView(divider())
            addView(makeNavRow("ai", "Quiet AI", "BYOK API key and provider URL") { navigateTo(SettingsRoute.AI) })
            addView(divider())
            addView(makeNavRow("keyboard", "About", "Version, updates and licences") { navigateTo(SettingsRoute.ABOUT) })
        })
    }

    private fun currentVersion(): String =
        runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull().orEmpty()

    @Suppress("DEPRECATION")
    private fun currentVersionCode(): Int = runCatching {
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

    /** Notification taps open About with this extra and start the update right away. */
    private fun maybeHandleUpdateIntent() {
        val currentIntent = intent ?: return
        if (!currentIntent.getBooleanExtra(EXTRA_INSTALL_UPDATE, false)) return
        currentIntent.removeExtra(EXTRA_INSTALL_UPDATE)
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { UpdateChecker.check(currentVersion()) }
            if (isFinishing || isDestroyed) return@launch
            when (result) {
                is UpdateCheck.Available -> beginUpdateInstall(result.info)
                UpdateCheck.UpToDate ->
                    Toast.makeText(this@KeyoraSettingsActivity, "Keyora is up to date", Toast.LENGTH_SHORT).show()
                UpdateCheck.Failed ->
                    Toast.makeText(this@KeyoraSettingsActivity, "Couldn't check for updates", Toast.LENGTH_LONG).show()
            }
        }
    }

    /** The sheet for [info]; the one already open stays, so a download and its result share it. */
    private fun updateSheet(info: UpdateInfo): UpdateSheet =
        updateSheet?.takeIf { it.isShowing && it.info == info } ?: UpdateSheet(
            this, info, currentVersion(), if (isDark) KeyoraThemes.NIGHT else KeyoraThemes.DAY, cardBg, secondaryBg, textMuted,
            onUpdate = { beginUpdateInstall(info) },
            onCancelDownload = { updateDownload?.cancel() },
            onOpenRelease = { openRelease(info.releaseUrl) }
        ).also {
            updateSheet?.dismiss()
            updateSheet = it
        }

    private fun beginUpdateInstall(info: UpdateInfo) {
        pendingUpdate = info
        if (UpdateInstaller.canInstall(this)) {
            downloadUpdate(info)
        } else {
            Toast.makeText(this, "Allow installs from Keyora, then come back", Toast.LENGTH_LONG).show()
            runCatching { installPermission.launch(UpdateInstaller.installPermissionIntent(this)) }
                .onFailure {
                    pendingUpdate = null
                    openRelease(info.releaseUrl)
                }
        }
    }

    private fun downloadUpdate(info: UpdateInfo) {
        if (updateDownload?.isActive == true) return
        pendingUpdate = null
        val sheet = updateSheet(info)
        sheet.showProgress(0, 0)
        val cancelled = updateDownload
        updateDownload = lifecycleScope.launch {
            cancelled?.join() // it may still be clearing the file this one writes
            val result = withContext(Dispatchers.IO) {
                var shown = -1L
                UpdateInstaller.download(this@KeyoraSettingsActivity, info) { done, total ->
                    ensureActive()
                    // One screen update per percent, or per quarter megabyte when the size is unknown
                    val step = if (total > 0) done * 100 / total else done / 262_144
                    if (step != shown) {
                        shown = step
                        launch(Dispatchers.Main) { sheet.showProgress(done, total) }
                    }
                }
            }
            updateDownload = null
            result.onSuccess { apk ->
                val install = {
                    runCatching { UpdateInstaller.install(this@KeyoraSettingsActivity, apk) }.onFailure {
                        sheet.showFailed("Couldn't open the installer", "You can install the update from the release page.", retry = false)
                    }
                    Unit
                }
                sheet.showReady(install)
                install()
            }.onFailure { error ->
                if (error is UpdateVerificationException) {
                    sheet.showFailed("Couldn't verify the update", "This download can't be installed over the current app. You can install it by hand from the release page.", retry = false)
                } else {
                    sheet.showFailed("Couldn't download the update", "Check your connection and try again.", retry = true)
                }
            }
        }
    }

    private fun toggleUpdateAlerts(enabled: Boolean) {
        if (!enabled) {
            setUpdateAlerts(false)
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            setUpdateAlerts(true)
        }
    }

    /** Keeps WorkManager and the saved setting in line with notification permission. */
    private fun syncUpdateAlerts() {
        val enabled = prefs.updateAlerts && notificationsAllowed(this)
        if (prefs.updateAlerts && !enabled) {
            prefs.updateAlerts = false
            prefs.lastNotifiedUpdate = ""
        }
        UpdateScheduler.sync(this, enabled)
        if (!enabled) UpdateNotifier.cancel(this)
    }

    private fun setUpdateAlerts(enabled: Boolean) {
        prefs.updateAlerts = enabled
        if (enabled) {
            UpdateScheduler.sync(this, true)
            UpdateScheduler.checkNow(this)
        } else {
            prefs.lastNotifiedUpdate = ""
            UpdateScheduler.sync(this, false)
            UpdateNotifier.cancel(this)
        }
    }

    private fun openRelease(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { Toast.makeText(this, "Couldn't open the release page", Toast.LENGTH_SHORT).show() }
    }
}
