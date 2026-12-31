package com.keyora.ime

import android.Manifest
import android.content.pm.PackageManager
import android.speech.SpeechRecognizer
import android.util.Log
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.SystemClock
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import android.widget.FrameLayout
import androidx.core.view.WindowCompat
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import com.keyora.ime.ai.ByokAiClient
import com.keyora.ime.data.ClipImages
import com.keyora.ime.data.ClipItem
import com.keyora.ime.data.ClipboardVaultDb
import com.keyora.ime.data.ScreenshotWatcher
import com.keyora.ime.data.WordLists
import com.keyora.ime.features.Avro
import com.keyora.ime.features.Dictionary
import com.keyora.ime.features.EmojiData
import com.keyora.ime.features.GlideDecoder
import com.keyora.ime.features.GrammarCheck
import com.keyora.ime.features.Languages
import com.keyora.ime.features.Letters
import com.keyora.ime.features.InlineCalc
import com.keyora.ime.features.KeyFeedback
import com.keyora.ime.features.TextRules
import com.keyora.ime.features.UserModel
import com.keyora.ime.features.WordSuggestions
import com.keyora.ime.settings.KeyoraSettingsActivity
import com.keyora.ime.theme.KeyoraPrefs
import com.keyora.ime.ui.DrawerActions
import com.keyora.ime.voice.MicPermissionActivity
import java.util.Locale
import com.keyora.ime.voice.VoiceEngine
import com.keyora.ime.voice.VoiceInput
import com.keyora.ime.voice.VoiceModels
import com.keyora.ime.ui.DrawerType
import com.keyora.ime.ui.KeyoraDrawerOverlay
import com.keyora.ime.ui.KeyoraKeyboardListener
import com.keyora.ime.ui.KeyboardFrame
import com.keyora.ime.ui.KeyoraKeyboardView
import com.keyora.ime.ui.Strip
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class KeyoraImeService : InputMethodService(), KeyoraKeyboardListener, DrawerActions, VoiceInput.Events {

    private lateinit var prefs: KeyoraPrefs
    private lateinit var vault: ClipboardVaultDb
    private lateinit var clipboard: ClipboardManager
    // Opening the keystore is slow, so wait until Quiet AI is actually used
    private val aiClient by lazy { ByokAiClient(this) }
    private var keyboardView: KeyoraKeyboardView? = null
    private var drawer: KeyoraDrawerOverlay? = null
    private var frame: KeyboardFrame? = null
    /** What panels leave free under them; floating, they cover the drag bar. */
    private val drawerClearPx: Int get() = if (frame?.floating == true) 0 else keyboardView?.bottomClearPx ?: 0

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val feedback by lazy { KeyFeedback(this, prefs) }
    private var suggestJob: Job? = null
    private var noticeJob: Job? = null
    private var searchJob: Job? = null
    /** The word list of the language in use; English while typing বাংলা. */
    private var dictionary: Dictionary? = null
    /** Word lists of the picked languages, by [wordsCode]. */
    private val dictionaries: MutableMap<String, Dictionary> = java.util.concurrent.ConcurrentHashMap()
    private var dictionaryJob: Job? = null
    /** What [applyLanguage] last worked with. */
    private var applied: List<Any>? = null
    private var bangla: Dictionary? = null
    private var nextWords: Map<String, String> = emptyMap()
    private var emoji: EmojiData? = null
    private var model: UserModel? = null
    /** Avro: the Latin letters of the word being composed, shown as বাংলা until it ends. */
    private var avroBuf = ""
    /** The Bangla text last put in the field for [avroBuf]. */
    private var avroShown = ""
    /** True after setComposingText and before we finish the composition. */
    private var avroComposing = false
    /** True only while the app's selection callback confirms our composing span covers [avroShown]. */
    private var avroSpanActive = false
    /** Guards our own InputConnection edits from being read as a tap/move elsewhere. */
    private var avroUpdating = false
    /** A URL or email token typed in Banglish: kept in Latin letters until the next whitespace. */
    private var rawToken: String? = null

    /** The word just typed by a swipe and the other words it could have been. */
    private class Glided(val word: String, val alternatives: List<String>)
    private var glided: Glided? = null

    /** False in passwords, email, links and fields that ask for no suggestions. */
    private var smartField = false
    /**
     * False when the app sets "no suggestions". Chat apps (Instagram and others) set it only to stop autocorrect,
     * so it turns off automatic fixes, not the strip, বাংলা or learning. Also false in name boxes that don't say they hold text.
     */
    private var correctable = false
    private var notice: String? = null
    /** What tapping the notice does besides closing it. */
    private var noticeTap: (() -> Unit)? = null
    private var search: Search? = null

    private class Search(val type: DrawerType) {
        var query = ""
        var emoji: List<String> = emptyList()
        var clips: List<ClipItem> = emptyList()
    }

    private class FreshClip(val item: ClipItem, val ephemeral: Boolean = false, val screenshot: Boolean = false)

    /** The thing just copied; shown on the strip until the user types or hides the keyboard. */
    private val clipOffer = ClipOffer<FreshClip>()
    /** Offers each new screenshot on the strip, like Gboard; only when the user turned it on and allowed photos. */
    private val screenshots by lazy { ScreenshotWatcher(this, ::onScreenshot) }
    /** Text just pasted from the strip; its Paste button stays for another go while the cursor is right after it. */
    private var pasteAgain: ClipItem? = null
    /** True while the keyboard window is on screen, so hidden refreshes don't use up the clip offer. */
    private var viewShowing = false

    private class Fix(val typed: String, val inserted: String, val separator: String, val previous: String?)

    /** The last autocorrect, while a backspace would still undo it. */
    private var lastFix: Fix? = null
    /** The text before the cursor right after we added a space, so punctuation replaces that space and no other. */
    private var autoSpace: String? = null

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { onClipCopied() }

    override fun onCreate() {
        super.onCreate()
        MicPermissionActivity.onGranted = ::startVoiceIfJustAllowed
        prefs = KeyoraPrefs(this)
        if (prefs.screenshotOnStrip) screenshots.start()
        VoiceModels.fetchMissing(this)
        vault = ClipboardVaultDb(this)
        clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.addPrimaryClipChangedListener(clipListener)
        scope.launch {
            applyLanguage()
            dictionaryJob?.join()
            model = withContext(Dispatchers.IO) { UserModel.applyPacks(this@KeyoraImeService, prefs.banglish) }
            model?.packOn = wordsCode(prefs.language) == "en"
            bangla = withContext(Dispatchers.IO) { Dictionary(assets.open("bangla.txt").bufferedReader()) }
            nextWords = withContext(Dispatchers.IO) { assets.open("next.txt").bufferedReader().useLines(WordSuggestions::readNext) }
            emoji = withContext(Dispatchers.IO) { EmojiData(this@KeyoraImeService) }
        }
        scope.launch(Dispatchers.IO) { runCatching { vault.deleteOrphanImages() } }
    }

    /** The word list [language] types with: English, Banglish and বাংলা are mixed all the time, so they share one. */
    private fun wordsCode(language: String): String = Languages.of(this, language)?.code ?: "en"

    /** The picked languages, the one in use and which word lists are on the phone. */
    private fun languageState(): List<Any> =
        listOf(prefs.languages, prefs.language, prefs.languages.filter { c -> Languages.of(this, c)?.let { WordLists.has(this, it) } == true })

    /** Null when the list isn't on the phone, e.g. after restoring a backup, or can't be read. */
    private fun readDictionary(code: String): Dictionary? {
        val language = Languages.of(this, code) ?: return Dictionary(assets.open("words.txt").bufferedReader(), prefs.learnedWords)
        if (!WordLists.has(this, language)) return null
        return runCatching { Dictionary(WordLists.open(this, language), prefs.learnedWords, code) }
            .onFailure {
                Log.w("Keyora", "Word list $code is damaged", it)
                WordLists.remove(this, language)
            }.getOrNull()
    }

    /** Puts the language in use to work and reads the word lists of the picked ones, the one in use first. */
    private fun applyLanguage() {
        val code = wordsCode(prefs.language)
        applied = languageState()
        Letters.turkish = code == "tr"
        model?.packOn = code == "en"
        dictionary = dictionaries[code]?.also { it.replaceLearned(prefs.learnedWords) }
        val wanted = (listOf(code) + prefs.languages.map(::wordsCode)).distinct()
        dictionaries.keys.retainAll(wanted.toSet())
        dictionaryJob?.cancel()
        dictionaryJob = scope.launch {
            for (c in wanted) if (c !in dictionaries) {
                val list = withContext(Dispatchers.IO) { readDictionary(c) } ?: continue
                dictionaries[c] = list
                if (c == code) {
                    dictionary = list
                    refresh()
                }
            }
        }
    }

    /** The other languages the user picked, whose words aren't mistakes. */
    private fun otherDictionaries(): List<Dictionary> = dictionaries.values.filter { it !== dictionary }

    override fun onCreateInputView(): View {
        val keyboard = KeyoraKeyboardView(this, prefs, this).also { keyboardView = it }
        val overlay = KeyoraDrawerOverlay(this, prefs, vault, { aiClient }, { emoji }, this).apply {
            visibility = View.GONE
        }.also { drawer = it }
        return KeyboardFrame(this, prefs, keyboard, overlay).also { frame = it }
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        // Before the window is shown: games have their own size, place and full-screen rule
        prefs.gameMode = attribute?.packageName?.let { it in prefs.gameApps } == true
    }

    /** Sideways, Android covers the app with a big text box unless told not to; a floating keyboard or a game wants the app. */
    override fun onEvaluateFullscreenMode(): Boolean =
        !prefs.gameMode && !prefs.showAppBehind && frame?.floating != true && prefs.layoutMode != KeyoraPrefs.FLOAT && super.onEvaluateFullscreenMode()

    /** A floating keyboard pushes nothing up, and touches around it go to the app. */
    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val floating = frame?.takeIf { it.floating && it.isShown } ?: return
        val height = window?.window?.decorView?.height ?: return
        outInsets.contentTopInsets = height
        outInsets.visibleTopInsets = height
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        floating.touchable(outInsets.touchableRegion)
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        viewShowing = true
        keyboardView?.restoreAfterMemoryTrim()
        if (prefs.screenshotOnStrip) screenshots.start() else screenshots.stop()
        val type = info.inputType
        val cls = type and InputType.TYPE_MASK_CLASS
        val variation = type and InputType.TYPE_MASK_VARIATION
        val isText = cls == InputType.TYPE_CLASS_TEXT
        smartField = takesWords(type)
        correctable = smartField && isText && type and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS == 0
        val comma = when {
            isText && variation in EMAIL_VARIATIONS -> "@"
            isText && variation == InputType.TYPE_TEXT_VARIATION_URI -> "/"
            else -> ","
        }
        lastFix = null
        autoSpace = null
        finishAvro()
        resetAvroState()
        glided = null
        selectAnchor = -1
        dictionary?.replaceLearned(prefs.learnedWords)
        if (!restarting && prefs.perAppLanguage && smartField) prefs.languageFor(info.packageName.orEmpty())?.let { if (it != prefs.language) prefs.language = it }
        // Picked other languages in Settings
        if (applied != languageState()) applyLanguage()
        pruneExpiredClips()
        feedback.prepare()
        // A restart is the same field changing; keep an open panel or search
        if (!restarting) {
            search = null
            notice = null
            drawer?.hide()
            matchSystemBar()
            keyboardView?.startField(enterLabel(info), comma, cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE || cls == InputType.TYPE_CLASS_DATETIME,
                // Not web addresses: a browser takes searches in the same box
                latinOnly = isText && variation in PLAIN_VARIATIONS && variation != InputType.TYPE_TEXT_VARIATION_URI)
            catchUpOnCopy()
            if (smartField && !prefs.incognito && prefs.takeScreenshotTip()) showNotice("New: paste screenshots from here. Tap to turn on") { onOpenSettings("vault") }
        }
        refresh()
        startVoiceIfJustAllowed()
    }

    override fun onWindowShown() {
        super.onWindowShown()
        viewShowing = true
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        viewShowing = false
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        finishAvro()
        // The microphone is never on without the keyboard on screen
        endVoice()
        viewShowing = false
    }

    /** Picks up something copied while the keyboard wasn't running, when no listener could hear it. */
    private fun catchUpOnCopy() {
        val copiedAt = runCatching { clipboard.primaryClipDescription?.timestamp }.getOrNull() ?: return
        if (copiedAt > 0L && copiedAt != prefs.lastClipCopyAt) onClipCopied()
    }

    /** Keeps the system's hide and switch buttons visible against the theme. */
    private fun matchSystemBar() {
        val window = window?.window ?: return
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightNavigationBars = !prefs.theme.isDark
    }

    override fun onFinishInput() {
        super.onFinishInput()
        finishAvro()
        resetAvroState()
        selectAnchor = -1
        deleted = ""
        model?.let { m -> scope.launch(Dispatchers.IO) { m.save() } }
    }

    /** Banglish: Latin letters composed into Bangla. The বাংলা keys type Bangla directly and skip this. */
    private fun avroOn() = prefs.avro && smartField

    private fun avroBest(): String = WordSuggestions.avroBest(avroBuf, bangla, model)

    private fun resetAvroState() {
        avroBuf = ""
        avroShown = ""
        avroComposing = false
        avroSpanActive = false
        rawToken = null
    }

    private fun avroShownIntact(shown: String): Boolean =
        shown.isNotEmpty() && before(shown.length + 64).endsWith(shown)

    private inline fun <T> whileUpdatingAvro(block: () -> T): T {
        val previous = avroUpdating
        avroUpdating = true
        try {
            return block()
        } finally {
            avroUpdating = previous
        }
    }

    /** Updates the composition to the current best spelling of [avroBuf], replacing our previous display. */
    private fun showAvro() {
        val ic = currentInputConnection ?: return
        val display = avroBest()
        val previous = avroShown
        val wasComposing = avroComposing
        avroShown = display
        avroComposing = true
        whileUpdatingAvro {
            ic.beginBatchEdit()
            try {
                // While composing, setComposingText replaces the active span atomically without delete races
                if (!wasComposing && previous.isNotEmpty() && avroShownIntact(previous)) {
                    ic.deleteSurroundingText(previous.length, 0)
                }
                ic.setComposingText(display, 1)
            } finally {
                ic.endBatchEdit()
            }
        }
    }

    /**
     * Replaces the Bangla preview with the original Latin letters plus [raw] (a trigger like @, : or .) and ends
     * the composition, so a URL or email typed in Banglish stays as typed.
     */
    private fun abandonAvroToLatin(raw: String) {
        val ic = currentInputConnection ?: return
        val shown = avroShown
        val composing = avroComposing
        val span = avroSpanActive
        val intact = shown.isNotEmpty() && avroShownIntact(shown)
        resetAvroState()
        whileUpdatingAvro {
            ic.beginBatchEdit()
            try {
                when {
                    shown.isNotEmpty() && intact -> {
                        if (composing && span) {
                            ic.setComposingText(raw, 1)
                            ic.finishComposingText()
                        } else {
                            ic.deleteSurroundingText(shown.length, 0)
                            ic.commitText(raw, 1)
                            if (composing) ic.finishComposingText()
                        }
                    }
                    else -> {
                        if (composing) ic.finishComposingText()
                        ic.commitText(raw, 1)
                    }
                }
            } finally {
                ic.endBatchEdit()
            }
        }
    }

    /** Removes the composed word from the field and ends the composition. */
    private fun cancelAvro() {
        val ic = currentInputConnection
        val shown = avroShown
        val composing = avroComposing
        val span = avroSpanActive
        val intact = shown.isNotEmpty() && avroShownIntact(shown)
        resetAvroState()
        if (ic == null) return
        whileUpdatingAvro {
            ic.beginBatchEdit()
            try {
                when {
                    composing && span -> {
                        ic.setComposingText("", 1)
                        ic.finishComposingText()
                    }
                    shown.isNotEmpty() && intact -> {
                        ic.deleteSurroundingText(shown.length, 0)
                        if (composing) ic.finishComposingText()
                    }
                    composing -> ic.finishComposingText()
                }
            } finally {
                ic.endBatchEdit()
            }
        }
    }

    /**
     * Keeps the বাংলা word being composed as it is and learns it. [record] is false when the following character
     * will be recorded by [onCommitTextPlain] (space or punctuation), so a word is never counted twice.
     */
    private fun finishAvro(record: Boolean = true) {
        rawToken = null
        if (avroBuf.isEmpty()) return
        val shown = avroShown
        val composing = avroComposing
        val intact = shown.isNotEmpty() && avroShownIntact(shown)
        val beforeAll = before(maxOf(shown.length, 1) + 64)
        resetAvroState()
        val ic = currentInputConnection
        if (ic != null && composing) whileUpdatingAvro { ic.finishComposingText() }
        if (record && intact && mayLearn()) {
            val previous = beforeAll.removeSuffix(shown)
            model?.record(TextRules.previousWord(previous), shown)
        }
    }

    /** The app's selection callback tells us whether our composing span is still live. */
    private fun updateAvroSpan(newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        val shown = avroShown
        if (shown.isEmpty()) {
            avroSpanActive = false
            return
        }
        avroSpanActive = candidatesStart >= 0 && candidatesEnd > candidatesStart &&
            candidatesEnd - candidatesStart == shown.length &&
            newSelStart == newSelEnd && newSelStart == candidatesEnd
    }

    override fun onGlide(path: List<GlideDecoder.Pt>, keys: Map<Char, GlideDecoder.Pt>, keyWidth: Float, shift: Int) {
        if (!prefs.glideTyping) return
        finishAvro()
        scope.launch {
            val found = withContext(Dispatchers.Default) {
                GlideDecoder.decode(path, keys, keyWidth, { c -> dictionary?.wordsStartingWith(c).orEmpty() + model?.glideWords(c).orEmpty() })
            }
            if (found.isEmpty()) return@launch showNotice("No word matched that swipe")
            val words = found.map {
                when (shift) {
                    2 -> Letters.upper(it)
                    1 -> Letters.capital(it)
                    else -> it
                }
            }.distinct()
            // A swipe while searching fills the search box, not the app behind it
            if (search != null) return@launch onCommitText(words[0])
            val ic = currentInputConnection ?: return@launch
            val before = before()
            // A swipe right after a word gets its own space
            val lead = if (before.isNotEmpty() && !before.last().isWhitespace() && before.last() !in OPENERS) " " else ""
            ic.commitText(lead + words[0] + " ", 1)
            lastFix = null
            clipOffer.clear()
            autoSpace = before()
            glided = Glided(words[0], words)
            if (mayLearn()) model?.record(TextRules.previousWord(before + lead), words[0])
            refresh()
        }
    }

    /** The swiped word still sits right before the cursor. */
    private fun liveGlide(before: String = before()): Glided? = glided?.takeIf { before.endsWith(it.word + " ") }

    /** Backspace dragged left: where the cursor was when the drag began. */
    private var selectAnchor = -1
    /** The text when the drag began, so each step of it doesn't ask the app again. */
    private var dragText: CharSequence = ""
    private var dragOffset = 0

    override fun onSelectBack(chars: Int) {
        val ic = currentInputConnection ?: return
        if (selectAnchor < 0) {
            finishAvro()
            clearTypingState()
            val extracted = ic.getExtractedText(ExtractedTextRequest(), 0) ?: return
            dragText = extracted.text ?: return
            dragOffset = extracted.startOffset
            selectAnchor = extracted.selectionEnd.coerceIn(0, dragText.length)
        }
        // Never split a Bangla conjunct/vowel sign or an emoji
        val start = if (prefs.backspaceWords) (0 until chars).fold(selectAnchor) { at, _ -> TextRules.wordLeft(dragText, at) }
            else TextRules.floorGraphemeBoundary(dragText, (selectAnchor - chars).coerceAtLeast(0))
        ic.setSelection(dragOffset + start, dragOffset + selectAnchor)
    }

    override fun onSelectBackDone() {
        if (selectAnchor < 0) return
        selectAnchor = -1
        dragText = ""
        // Dragged back to the start: nothing selected, nothing deleted
        if (hasSelection()) {
            keepSelected()
            currentInputConnection?.commitText("", 1)
        }
        refresh()
    }

    override fun onSwitchLanguage(step: Int) {
        val picked = prefs.languages
        if (picked.size < 2) return showNotice("Only ${Languages.name(this, prefs.language)} is on. Add languages in Keyora's settings")
        useLanguage(picked[(picked.indexOf(prefs.language) + step).mod(picked.size)])
    }

    override fun onSwitchKeyboard() {
        getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
    }

    private fun useLanguage(code: String) {
        finishAvro()
        val wasBangla = prefs.bangla
        prefs.language = code
        currentInputEditorInfo?.packageName?.takeIf { prefs.perAppLanguage && mayLearn() }?.let { prefs.rememberLanguage(it, code) }
        applyLanguage()
        if (prefs.bangla) keyboardView?.clearShift()
        keyboardView?.refreshAppearance()
        if (wasBangla != prefs.bangla) reportLanguage()
        if (!smartField) return refresh()
        val tip = when {
            Languages.of(this, code)?.let { WordLists.has(this, it) } == false -> "Download its words in Settings → Languages"
            prefs.avro -> "Type ami for আমি"
            else -> "Hold space, then slide to change"
        }
        showNotice("${Languages.name(this, code)} on. $tip")
    }

    /** When Keyora last told Android about a switch. Android confirms late, and an old answer must not switch back. */
    private var reportedAt = 0L

    /** Keeps Android's keyboard picker on the language in use; it doesn't call back for one it thinks is already on. */
    @Suppress("DEPRECATION")
    private fun reportLanguage() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val imm = getSystemService(InputMethodManager::class.java)
        val self = imm.enabledInputMethodList.firstOrNull { it.packageName == packageName } ?: return
        imm.getEnabledInputMethodSubtypeList(self, true).firstOrNull { it.locale.startsWith("bn") == prefs.bangla }
            ?.let {
                reportedAt = SystemClock.elapsedRealtime()
                switchInputMethod(self.id, it)
            }
    }

    /** The phone's own language switcher picked English or বাংলা for Keyora; Android doesn't know the other languages. */
    override fun onCurrentInputMethodSubtypeChanged(newSubtype: InputMethodSubtype) {
        super.onCurrentInputMethodSubtypeChanged(newSubtype)
        if (SystemClock.elapsedRealtime() - reportedAt < 1000) return
        @Suppress("DEPRECATION") // languageTag is empty for the subtypes declared with imeSubtypeLocale
        val bangla = newSubtype.locale.startsWith("bn")
        if (bangla != prefs.bangla) prefs.languages.firstOrNull { (it in KeyoraPrefs.BANGLA) == bangla }?.let(::useLanguage)
    }

    /** Holding a learned word on the strip forgets it: typos and names that shouldn't come back. */
    override fun onForgetWord(word: String): Boolean {
        val m = model ?: return false
        if (m.uses(word) == 0 && Letters.lower(word) !in prefs.learnedWords) return false
        m.forget(word)
        prefs.learnedWords = prefs.learnedWords - Letters.lower(word)
        dictionary?.replaceLearned(prefs.learnedWords)
        showNotice("Forgot “$word”")
        return true
    }

    /** Learning is off in passwords and other plain fields, while paused, and where the app asks for none. */
    private fun mayLearn(): Boolean {
        val flags = currentInputEditorInfo?.imeOptions ?: 0
        return smartField && prefs.learnWords && !prefs.incognito && flags and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING == 0
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            keyboardView?.releaseMemory()
            ClipImages.trimMemory()
            VoiceEngine.release()
            search = null
        }
    }

    override fun onDestroy() {
        voice.cancel()
        VoiceEngine.release()
        MicPermissionActivity.onGranted = null
        screenshots.stop()
        clipboard.removePrimaryClipChangedListener(clipListener)
        scope.cancel()
        // The save started in onFinishInput may have just been cancelled; this does nothing when it finished
        model?.let { m -> CoroutineScope(Dispatchers.IO).launch { runCatching { m.save() } } }
        runCatching { vault.close() }
        feedback.release()
        super.onDestroy()
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        // Backspace is being dragged: new suggestions for every letter would make it stutter
        if (selectAnchor >= 0) return
        if (avroUpdating) {
            if (avroBuf.isNotEmpty()) updateAvroSpan(newSelStart, newSelEnd, candidatesStart, candidatesEnd)
            return
        }
        if (avroBuf.isNotEmpty()) {
            val shown = avroShown
            val intact = shown.isEmpty() || avroShownIntact(shown)
            if (newSelStart != newSelEnd || (candidatesStart == -1 && !intact)) {
                // A tap elsewhere, a selection, or the app ended/replaced our composed word
                val composing = avroComposing
                resetAvroState()
                if (composing) whileUpdatingAvro { currentInputConnection?.finishComposingText() }
            } else {
                updateAvroSpan(newSelStart, newSelEnd, candidatesStart, candidatesEnd)
            }
        } else {
            val collapsed = newSelStart == newSelEnd
            if (collapsed && (glided != null || lastFix != null)) {
                // Our own commit/delete callbacks arrive with the cursor right at the end of what we inserted
                val beforeCursor = before(300)
                glided = glided?.takeIf { keepsOwnCommit(beforeCursor, it.word + " ") }
                lastFix = lastFix?.takeIf { keepsOwnCommit(beforeCursor, it.inserted + it.separator) }
            } else {
                glided = null
                lastFix = null
            }
            rawToken?.let { token ->
                // A tap or selection elsewhere ends the URL/email token
                if (!collapsed || !before(token.length + 64).endsWith(token)) rawToken = null
            }
        }
        drawer?.refreshEditPad(newSelStart != newSelEnd)
        refresh()
    }

    // ===== Return key =====

    private fun editorAction(info: EditorInfo?): Int {
        val options = info?.imeOptions ?: return EditorInfo.IME_ACTION_NONE
        if (options and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return EditorInfo.IME_ACTION_NONE
        return options and EditorInfo.IME_MASK_ACTION
    }

    private fun enterLabel(info: EditorInfo?): String = when (editorAction(info)) {
        EditorInfo.IME_ACTION_GO -> "Go"
        EditorInfo.IME_ACTION_SEARCH -> "Search"
        EditorInfo.IME_ACTION_SEND -> "Send"
        EditorInfo.IME_ACTION_NEXT -> "Next"
        EditorInfo.IME_ACTION_DONE -> "Done"
        EditorInfo.IME_ACTION_PREVIOUS -> "Back"
        else -> "Return"
    }

    override fun onEnter() {
        search?.let {
            finishAvro()
            search = null
            showDrawer(it.type, it.query)
            refresh()
            return
        }
        val ic = currentInputConnection ?: run {
            finishAvro()
            return
        }
        val action = editorAction(currentInputEditorInfo)
        when {
            action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED -> {
                rawToken = null
                lastFix = null
                ic.beginBatchEdit()
                try {
                    finishAvro()
                    if (!avroOn()) applyFix("")
                } finally {
                    ic.endBatchEdit()
                }
                ic.performEditorAction(action)
            }
            currentInputEditorInfo?.inputType == InputType.TYPE_NULL -> {
                finishAvro()
                sendKeyChar('\n')
            }
            // Newline goes through onCommitText, which records the finished Avro word exactly once
            else -> onCommitText("\n")
        }
    }

    // ===== Deleted text =====

    /** What the last run of deleting took away, for Undo; only until something else is typed or the field closes. */
    private var deleted = ""
    /** The text before the cursor right after it. */
    private var deletedAt = ""

    /** Call before deleting [text] from the end of [before]. Deletes in a row add up. */
    private fun keepDeleted(text: String, before: String) {
        if (!smartField || text.isEmpty()) return
        deleted = if (deleted.isNotEmpty() && before.takeLast(UNDO_CONTEXT) == deletedAt) text + deleted else text
        deletedAt = before.dropLast(text.length).takeLast(UNDO_CONTEXT)
    }

    private fun keepSelected() {
        val text = runCatching { currentInputConnection?.getSelectedText(0)?.toString() }.getOrNull() ?: return
        // The selection isn't part of the text before the cursor
        if (smartField) { deleted = text; deletedAt = before(UNDO_CONTEXT) }
    }

    /** Puts the last deleted text back if the cursor is still where it was. */
    private fun restoreDeleted(ic: InputConnection): Boolean {
        val text = deleted
        deleted = ""
        if (text.isEmpty() || hasSelection() || before(UNDO_CONTEXT) != deletedAt) return false
        return ic.commitText(text, 1)
    }

    // ===== Typing =====

    private fun before(n: Int = 64): String = currentInputConnection?.getTextBeforeCursor(n, 0)?.toString().orEmpty()

    /** Runs a clipboard-vault query off the main thread; a closed or damaged database yields null instead of crashing. */
    private suspend fun <T> withVault(block: () -> T): T? = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Keyora", "Clipboard vault unavailable", e)
            null
        }
    }

    override fun hasSelection() = runCatching { !currentInputConnection?.getSelectedText(0).isNullOrEmpty() }.getOrDefault(false)

    override fun onCommitText(text: String) {
        search?.let {
            it.query += text
            updateSearch(it)
            return
        }
        val ic = currentInputConnection ?: return
        clipOffer.clear()
        // Someone typing wants suggestions back, not the message
        notice = null
        rawToken?.let { token ->
            if (text.length == 1 && !text[0].isWhitespace()) {
                rawToken = token + text
                lastFix = null
                autoSpace = null
                // Keep URL/email symbols as typed, without Bangla numerals or Dari
                whileUpdatingAvro { onCommitTextPlain(text, raw = true) }
                return
            }
            // Whitespace ends the URL/email token; never learn a URL fragment as a Bangla word
            rawToken = null
            lastFix = null
            autoSpace = null
            whileUpdatingAvro { onCommitTextPlain(text, raw = true, learn = false) }
            return
        }
        if (avroOn()) {
            if (text.length == 1 && avroBuf.isNotEmpty() && Avro.startsRawToken(avroBuf, text[0])) {
                val raw = avroBuf + text
                abandonAvroToLatin(raw)
                rawToken = raw
                lastFix = null
                autoSpace = null
                return refresh()
            }
            if (Avro.isWordKey(text)) {
                lastFix = null
                // A selection is replaced by the new word; a composition the app cleared or replaced is dropped
                if (hasSelection()) {
                    val composing = avroComposing
                    resetAvroState()
                    whileUpdatingAvro {
                        if (composing) ic.finishComposingText()
                        ic.commitText("", 1)
                    }
                } else if (!avroComposing && avroBuf.isNotEmpty() && avroShown.isNotEmpty() && !avroShownIntact(avroShown)) {
                    resetAvroState()
                }
                avroBuf += text
                showAvro()
                return refresh()
            }
            // Space/punctuation records through onCommitTextPlain; other separators are recorded here
            finishAvro(record = text !in WORD_ENDS && text != "।")
        }
        // বাংলা writes the full stop as দাঁড়ি, except between digits (1.5)
        if (prefs.bangla && smartField && text == "." && before(1).lastOrNull()?.isDigit() != true) return onCommitTextPlain("।")
        onCommitTextPlain(text)
    }

    private fun onCommitTextPlain(text: String, raw: Boolean = false, learn: Boolean = true) {
        val ic = currentInputConnection ?: return
        lastFix = null
        // Read cursor context once so autocorrect and learning share the same snapshot
        val beforeSnap = if (!raw && (learn || text in WORD_ENDS || text == "।")) before() else ""
        val ending = if (!raw && learn && (text in WORD_ENDS || text == "।") && mayLearn()) beforeSnap else ""
        ic.beginBatchEdit()
        try {
            when {
                raw -> ic.commitText(text, 1)
                text == " " && prefs.doubleSpacePeriod && smartField && !hasSelection() && TextRules.isDoubleSpace(before(3)) -> {
                    ic.deleteSurroundingText(1, 0)
                    ic.commitText(if (prefs.bangla) "। " else ". ", 1)
                }
                text in CLOSING_PUNCTUATION && autoSpace?.endsWith(' ') == true && autoSpace == before() && !hasSelection() -> {
                    ic.deleteSurroundingText(1, 0)
                    ic.commitText(text, 1)
                }
                text in WORD_ENDS && !prefs.avro && applyFix(text, beforeSnap) -> Unit
                else -> ic.commitText(text, 1)
            }
        } finally {
            ic.endBatchEdit()
        }
        autoSpace = null
        if (!raw && learn) {
            TextRules.trailingWord(ending).takeIf { it.isNotEmpty() }?.let { typed ->
                // Where nothing autocorrects, a typo goes in as typed; it must not become a word of the user's own
                val word = lastFix?.inserted ?: typed.takeUnless { WordSuggestions.isTypo(it, dictionary, model, otherDictionaries()) }
                word?.let { model?.record(TextRules.previousWord(ending), it) }
            }
        }
        refresh()
    }

    /** Autocorrects the word before the cursor and types [separator] after it; false when nothing needed fixing. */
    private fun applyFix(separator: String, snapshot: String? = null): Boolean {
        if (!prefs.autoCorrect || !correctable || hasSelection()) return false
        val ic = currentInputConnection ?: return false
        val before = snapshot ?: before()
        if (!TextRules.isPlainWord(before)) return false
        val typed = TextRules.trailingWord(before)
        val fixed = WordSuggestions.correction(before, dictionary, model, otherDictionaries(), gentle = !prefs.strongCorrect, next = if (prefs.language == "en") nextWords else emptyMap()) ?: return false
        ic.deleteSurroundingText(typed.length, 0)
        ic.commitText(fixed + separator, 1)
        lastFix = Fix(typed, fixed, separator, TextRules.previousWord(before))
        return true
    }

    override fun onBorderTap(hit: String, near: String): Boolean =
        prefs.autoCorrect && correctable && prefs.language == "en" && WordSuggestions.meantNeighbour(before(), hit, near, dictionary, model)

    private fun learn(word: String) {
        dictionary?.learn(word)
        if (mayLearn()) prefs.learnedWords = prefs.learnedWords + Letters.lower(word)
    }

    override fun onBackspace() {
        search?.let {
            if (it.query.isEmpty()) return onDismissStrip()
            it.query = it.query.dropLast(TextRules.lastGraphemeLength(it.query))
            updateSearch(it)
            return
        }
        val ic = currentInputConnection ?: return
        if (rawToken != null && !hasSelection()) {
            rawToken = rawToken?.dropLast(1)?.takeIf { it.isNotEmpty() }
            lastFix = null
            autoSpace = null
            val before = before(256)
            if (before.isEmpty()) sendDownUpKeyEvents(android.view.KeyEvent.KEYCODE_DEL)
            else ic.deleteSurroundingText(TextRules.lastGraphemeLength(before), 0)
            return refresh()
        }
        if (hasSelection()) {
            val composing = avroComposing
            resetAvroState()
            lastFix = null
            autoSpace = null
            keepSelected()
            whileUpdatingAvro {
                if (composing) ic.finishComposingText()
                ic.commitText("", 1)
            }
            return refresh()
        }
        if (!avroComposing && avroBuf.isNotEmpty() && avroShown.isNotEmpty() && !avroShownIntact(avroShown)) {
            resetAvroState()
        }
        if (avroBuf.isNotEmpty()) {
            avroBuf = avroBuf.dropLast(1)
            if (avroBuf.isEmpty()) cancelAvro() else showAvro()
            return refresh()
        }
        val fix = lastFix
        lastFix = null
        autoSpace = null
        // Read enough context for a long Bangla conjunct chain or emoji cluster
        val before = before(256)
        // One delete takes back a whole swiped word
        liveGlide(before)?.let {
            glided = null
            keepDeleted(it.word + " ", before)
            ic.deleteSurroundingText(it.word.length + 1, 0)
            if (mayLearn()) model?.unrecord(TextRules.previousWord(before.dropLast(it.word.length + 1)), it.word)
            return refresh()
        }
        when {
            // Undo the autocorrect and remember the word, so it is never "fixed" again
            fix != null && before.endsWith(fix.inserted + fix.separator) -> {
                ic.beginBatchEdit()
                ic.deleteSurroundingText(fix.inserted.length + fix.separator.length, 0)
                ic.commitText(fix.typed + fix.separator, 1)
                ic.endBatchEdit()
                learn(fix.typed)
                if (mayLearn()) model?.let {
                    it.unrecord(fix.previous, fix.inserted)
                    it.record(fix.previous, fix.typed, UserModel.KNOWN_AFTER)
                }
            }
            // Terminals and games expect a real key press
            before.isEmpty() -> sendDownUpKeyEvents(android.view.KeyEvent.KEYCODE_DEL)
            else -> TextRules.lastGraphemeLength(before).let {
                keepDeleted(before.takeLast(it), before)
                ic.deleteSurroundingText(it, 0)
            }
        }
        refresh()
    }

    override fun onDeleteWord() {
        search?.let {
            it.query = ""
            updateSearch(it)
            return
        }
        lastFix = null
        val ic = currentInputConnection ?: return
        if (hasSelection()) return onBackspace()
        if (!avroComposing && avroBuf.isNotEmpty() && avroShown.isNotEmpty() && !avroShownIntact(avroShown)) {
            resetAvroState()
        }
        if (avroBuf.isNotEmpty()) {
            cancelAvro()
            return refresh()
        }
        val before = before(256)
        val match = LAST_WORD.find(before) ?: return
        rawToken = null
        keepDeleted(match.value, before)
        ic.deleteSurroundingText(match.value.length, 0)
        refresh()
    }

    override fun onMoveCursor(delta: Int) {
        finishAvro()
        val ic = currentInputConnection ?: return
        val extracted = ic.getExtractedText(ExtractedTextRequest(), 0) ?: return
        val text = extracted.text ?: return
        val next = TextRules.moveCursor(text, extracted.selectionStart, delta)
        val at = extracted.startOffset + next
        ic.setSelection(at, at)
    }

    override fun onApplySuggestion(word: String, replaceLength: Int) {
        val ic = currentInputConnection ?: return
        if (avroBuf.isEmpty()) rawToken = null
        if (avroBuf.isNotEmpty()) {
            // Replaces the composed word; the pick is remembered for next time
            val shown = avroShown
            val composing = avroComposing
            val intact = shown.isNotEmpty() && avroShownIntact(shown)
            val beforeAll = before(maxOf(shown.length, 1) + 64)
            val previous = if (intact) beforeAll.removeSuffix(shown) else beforeAll
            val latin = avroBuf
            resetAvroState()
            lastFix = null
            whileUpdatingAvro {
                ic.beginBatchEdit()
                try {
                    when {
                        composing -> ic.commitText("$word ", 1)
                        shown.isNotEmpty() && intact -> {
                            ic.deleteSurroundingText(shown.length, 0)
                            ic.commitText("$word ", 1)
                        }
                        else -> ic.commitText("$word ", 1)
                    }
                } finally {
                    ic.endBatchEdit()
                }
            }
            if (mayLearn()) model?.let {
                it.choose(Avro.fold(latin), word)
                it.record(TextRules.previousWord(previous), word)
            }
            autoSpace = before()
            return refresh()
        }
        // Tapping the word exactly as typed means "leave it alone"
        val before = before()
        val isGlideSwap = liveGlide(before)?.let { replaceLength == it.word.length + 1 } == true
        val safeReplace = if (isGlideSwap) replaceLength else TextRules.replacedBy(before, replaceLength)
        // Swapping a swiped word: take back the one that was typed
        if (isGlideSwap) {
            if (mayLearn()) model?.unrecord(TextRules.previousWord(before.dropLast(safeReplace)), liveGlide(before)!!.word)
        }
        glided = null
        if (TextRules.trailingWord(before) == word && dictionary?.isKnown(word) == false) learn(word)
        // A shortcut expansion is not a word to learn
        if (mayLearn() && ' ' !in word) {
            model?.record(TextRules.previousWord(before.dropLast(safeReplace)), word)
            // Picked over its correction: the user means it
            if (WordSuggestions.isTypo(word, dictionary, model, otherDictionaries())) learn(word)
        }
        ic.beginBatchEdit()
        try {
            if (safeReplace > 0) ic.deleteSurroundingText(safeReplace, 0)
            ic.commitText("$word ", 1)
        } finally {
            ic.endBatchEdit()
        }
        lastFix = null
        autoSpace = before()
        refresh()
    }

    override fun onInsertCalc(result: String) {
        finishAvro()
        currentInputConnection?.commitText("$result ", 1)
        autoSpace = before()
        refresh()
    }

    /** The layout tools: they change the keyboard, not the text. True when [id] was one. */
    private fun switchLayout(id: String): Boolean {
        when (id) {
            "one_hand" -> prefs.layoutMode = if (prefs.oneHand == 0) KeyoraPrefs.RIGHT else KeyoraPrefs.FULL
            "float" -> prefs.layoutMode = if (prefs.layoutMode == KeyoraPrefs.FLOAT) KeyoraPrefs.FULL else KeyoraPrefs.FLOAT
            "game" -> {
                val app = currentInputEditorInfo?.packageName ?: return true
                prefs.gameMode = app !in prefs.gameApps
                prefs.gameApps = if (prefs.gameMode) prefs.gameApps + app else prefs.gameApps - app
            }
            else -> return false
        }
        if (id == "game") notice = if (prefs.gameMode) "Game mode on for this app" else "Game mode off for this app"
        onAppearanceChanged()
        return true
    }

    override fun onShortcut(shortcut: String) {
        finishAvro()
        if (switchLayout(shortcut)) return
        val ic = currentInputConnection ?: return
        when (shortcut) {
            "cut" -> { clearTypingState(); ic.performContextMenuAction(android.R.id.cut) }
            "copy" -> {
                clearTypingState()
                // Never put a whole password box on the clipboard
                if (hasSelection() || !smartField) {
                    ic.performContextMenuAction(android.R.id.copy)
                } else {
                    val all = runCatching { ic.getExtractedText(ExtractedTextRequest(), 0)?.text?.toString() }.getOrNull()
                    if (!all.isNullOrEmpty()) {
                        runCatching { clipboard.setPrimaryClip(ClipData.newPlainText(null, all)) }
                            .onSuccess { if (!prefs.clipOnStrip || prefs.incognito) showNotice("Copied all text") }
                    } else {
                        ic.performContextMenuAction(android.R.id.copy)
                    }
                }
            }
            "paste" -> pasteLatest()
            "undo" -> {
                clearTypingState()
                if (!restoreDeleted(ic) && !ic.performContextMenuAction(android.R.id.undo)) sendUndoKey(ic, redo = false)
            }
            "selectall" -> { clearTypingState(); ic.performContextMenuAction(android.R.id.selectAll) }
            "redo" -> {
                clearTypingState()
                if (!ic.performContextMenuAction(android.R.id.redo)) sendUndoKey(ic, redo = true)
            }
            "home" -> sendDownUpKeyEvents(android.view.KeyEvent.KEYCODE_MOVE_HOME)
            "end" -> sendDownUpKeyEvents(android.view.KeyEvent.KEYCODE_MOVE_END)
            "word_left" -> select { text, start, _ -> TextRules.wordLeft(text, start).let { it to it } }
            "word_right" -> select { text, _, end -> TextRules.wordRight(text, end).let { it to it } }
            "selectword" -> select { text, start, _ -> TextRules.wordAt(text, start)?.let { it.first to it.last + 1 } }
            "delete_word" -> onDeleteWord()
            "delete_line" -> deleteLine(ic)
        }
        refresh()
    }

    private fun clearTypingState() {
        lastFix = null
        autoSpace = null
        glided = null
        rawToken = null
    }

    private fun sendUndoKey(ic: InputConnection, redo: Boolean) {
        val now = SystemClock.uptimeMillis()
        val meta = android.view.KeyEvent.META_CTRL_ON or if (redo) android.view.KeyEvent.META_SHIFT_ON else 0
        ic.sendKeyEvent(android.view.KeyEvent(now, now, android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_Z, 0, meta))
        ic.sendKeyEvent(android.view.KeyEvent(now, now, android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_Z, 0, meta))
    }

    /** Moves the cursor or selection to what [pick] makes of the text and the selection in it; null leaves it. */
    private fun select(pick: (CharSequence, Int, Int) -> Pair<Int, Int>?) {
        val ic = currentInputConnection ?: return
        val extracted = ic.getExtractedText(ExtractedTextRequest(), 0) ?: return
        val text = extracted.text ?: return
        // Selected backwards, the start comes after the end
        val from = minOf(extracted.selectionStart, extracted.selectionEnd).coerceIn(0, text.length)
        val to = maxOf(extracted.selectionStart, extracted.selectionEnd).coerceIn(0, text.length)
        val (start, end) = pick(text, from, to) ?: return
        ic.setSelection(extracted.startOffset + start, extracted.startOffset + end)
    }

    /** Deletes the text between the line breaks around the cursor; on an empty line, the break before it. */
    private fun deleteLine(ic: InputConnection) {
        clearTypingState()
        ic.beginBatchEdit()
        try {
            if (hasSelection()) ic.commitText("", 1)
            // shortcut: 2000 characters each way, a longer line takes a second tap
            val before = before(2000)
            val left = before.substringAfterLast('\n').length
            val right = ic.getTextAfterCursor(2000, 0)?.toString().orEmpty().substringBefore('\n').length
            if (right == 0) keepDeleted(before.takeLast(left), before)
            if (left + right > 0) ic.deleteSurroundingText(left, right)
            else if (before.isNotEmpty()) ic.deleteSurroundingText(1, 0)
        } finally {
            ic.endBatchEdit()
        }
    }

    // ===== Clipboard =====

    private fun onClipCopied() {
        val clip = runCatching { clipboard.primaryClip }.getOrNull() ?: return
        val description = clip.description
        val copiedAt = description.timestamp
        // Remember every change, so a restart or field change never handles the same copy again
        prefs.lastClipCopyAt = copiedAt
        val sensitive = description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true
        // Whatever the strip was offering is no longer the latest copy
        if (description.label != OWN_LABEL) clipOffer.clear()
        // Some apps let a password that is showing be copied
        val fromPassword = viewShowing && currentInputEditorInfo?.inputType?.let(::isPassword) == true
        if (prefs.incognito || sensitive || fromPassword || description.label == OWN_LABEL) return refresh()
        val items = (0 until clip.itemCount).map { clip.getItemAt(it) }
        val uri = items.firstNotNullOfOrNull { it.uri }
        val text = if (uri == null) items.firstOrNull()?.coerceToText(this)?.toString() else items.firstOrNull()?.text?.toString()
        // Offer 4-8 digit OTP codes as a temporary strip pill without ever saving them to SQLite
        if (uri == null && text != null && prefs.skipOtp && ClipboardVaultDb.isOtpCode(text)) {
            val otp = ClipItem(-1L, text.trim(), "otp", false, System.currentTimeMillis())
            clipOffer.offer(FreshClip(otp, ephemeral = true), SystemClock.elapsedRealtime(), OTP_MS)
            return refresh()
        }
        val descImageMime = (0 until description.mimeTypeCount)
            .map { description.getMimeType(it) }
            .firstOrNull { it.startsWith("image/") }
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                try {
                    if (uri != null) {
                        val resolvedMime = runCatching { contentResolver.getType(uri) }.getOrNull()
                        val mimeHint = resolvedMime?.takeIf { it.startsWith("image/") && it != "image/*" }
                            ?: descImageMime
                        val maybeImage = mimeHint?.startsWith("image/") == true ||
                            (uri.scheme == "content" && text.isNullOrBlank())
                        if (maybeImage) {
                            vault.saveImageFrom(uri, mimeHint)
                        } else {
                            text?.let { vault.save(it, prefs.skipOtp) }
                        }
                    } else {
                        text?.let { vault.save(it, prefs.skipOtp) }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // A closed database or a provider failure must never crash the keyboard
                    Log.w("Keyora", "Could not save copied clip", e)
                    null
                }
            }
            if (saved != null) {
                clipOffer.offer(FreshClip(saved), SystemClock.elapsedRealtime(), FRESH_MS)
                drawer?.refreshIfVault()
            }
            refresh()
        }
    }

    private fun onScreenshot(uri: android.net.Uri, mime: String?) {
        if (!prefs.screenshotOnStrip || prefs.incognito) return
        scope.launch {
            val saved = withVault { vault.saveImageFrom(uri, mime) } ?: return@launch
            // On the clipboard too, for apps that only paste from their own menu
            val file = saved.file?.let(vault.images::file)
            if (file != null) runCatching { clipboard.setPrimaryClip(ClipData(OWN_LABEL, arrayOf(saved.mime ?: "image/*"), ClipData.Item(vault.images.shareUri(file)))) }
                .onFailure { Log.w("Keyora", "Could not copy the screenshot", it) }
            clipOffer.offer(FreshClip(saved, screenshot = true), SystemClock.elapsedRealtime(), FRESH_MS)
            drawer?.refreshIfVault()
            refresh()
        }
    }

    private fun pasteLatest() {
        clearTypingState()
        val clip = runCatching { clipboard.primaryClip }.getOrNull()?.takeIf { it.itemCount > 0 }
        val item = clip?.getItemAt(0)
        if (item?.uri != null && item.text.isNullOrEmpty()) {
            // An image: paste our saved copy, which is the newest one unless saving was paused
            val pending = clipOffer.pending?.item
            if (pending != null) {
                if (pending.isImage) onPasteClip(pending)
                else {
                    currentInputConnection?.performContextMenuAction(android.R.id.paste)
                    clipOffer.clear()
                }
                return
            }
            scope.launch {
                val latest = withVault {
                    vault.list(limit = 200).filter { it.isImage }.maxByOrNull { it.createdAt }
                }
                if (latest != null) onPasteClip(latest)
                else currentInputConnection?.performContextMenuAction(android.R.id.paste)
                clipOffer.clear()
            }
        } else {
            val text = item?.coerceToText(this)
            if (!text.isNullOrEmpty()) currentInputConnection?.commitText(text, 1)
            // Android 13+ empties the clipboard after an hour; the last copy is still in ours
            else scope.launch {
                withVault { vault.latest() }?.let(::onPasteClip) ?: showNotice("Nothing copied yet")
            }
            clipOffer.clear()
        }
    }

    override fun onPasteFreshClip() {
        val offered = clipOffer.pending
        val clip = offered?.item ?: pasteAgain ?: return
        pasteAgain = clip.takeIf { !it.isImage && offered?.ephemeral != true }
        onPasteClip(clip)
    }

    override fun onPasteClip(clip: ClipItem) {
        finishAvro()
        clipOffer.clear()
        clearTypingState()
        if (clip.isImage) pasteImage(clip) else currentInputConnection?.commitText(clip.text, 1)
        refresh()
    }

    private fun pasteImage(clip: ClipItem) {
        val name = clip.file ?: return
        val mime = clip.mime ?: return
        val startIc = currentInputConnection ?: return
        val info = currentInputEditorInfo
        val accepted = info?.let { EditorInfoCompat.getContentMimeTypes(it) }.orEmpty()
        fun takes(types: Array<out String>, type: String) = types.any { ClipDescription.compareMimeTypes(type, it) }
        scope.launch {
            val convert = !takes(accepted, mime) && takes(accepted, "image/png")
            val file = withContext(Dispatchers.IO) {
                if (convert) vault.images.asPng(name) else vault.images.file(name).takeIf { it.exists() }
            }
            if (file == null) return@launch showNotice("That photo is no longer available")
            val nowInfo = currentInputEditorInfo
            val ic = currentInputConnection
            if (ic !== startIc || nowInfo == null) {
                return@launch showNotice("The text box changed. Tap the photo again to paste it.")
            }
            val uri = vault.images.shareUri(file)
            val type = if (convert) "image/png" else mime
            val sent = takes(EditorInfoCompat.getContentMimeTypes(nowInfo), type) && InputConnectionCompat.commitContent(
                ic, nowInfo,
                InputContentInfoCompat(uri, ClipDescription("Photo", arrayOf(type)), null),
                InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION,
                null
            )
            if (!sent) {
                clipboard.setPrimaryClip(ClipData(OWN_LABEL, arrayOf(type), ClipData.Item(uri)))
                showNotice("Photos can't go in this box. It's copied for elsewhere.")
            }
        }
    }

    private fun showNotice(text: String, ms: Long = 4500, onTap: (() -> Unit)? = null) {
        notice = text
        noticeTap = onTap
        refresh()
        noticeJob?.cancel()
        noticeJob = scope.launch {
            delay(ms)
            notice = null
            refresh()
        }
    }

    // ===== Live strip =====

    private fun refresh() {
        val view = keyboardView ?: return
        suggestJob?.cancel()
        val ic = currentInputConnection
        val info = currentInputEditorInfo
        // Bangla has no capitals; on Probhat keys shift picks the other letters
        view.setAutoShift(search == null && !(prefs.bangla && smartField) && prefs.autoCapitals && ic != null && info != null && info.inputType != 0 && ic.getCursorCapsMode(info.inputType) != 0)

        search?.let {
            val hint = if (it.type == DrawerType.EMOJI) "Search emoji" else "Search clipboard"
            return view.setStrip(Strip.Search(it.query, hint, if (it.type == DrawerType.EMOJI) it.emoji else it.clips.map(ClipItem::label)))
        }
        voiceState?.let { return view.setStrip(Strip.Voice(it, voiceName(voiceLanguage ?: if (prefs.bangla) "bn" else prefs.language))) }
        notice?.let { return view.setStrip(Strip.Notice(it)) }

        if (avroBuf.isNotEmpty()) {
            val shown = avroShown.ifEmpty { avroBest() }
            val picks = WordSuggestions.avro(avroBuf, bangla, model, TextRules.previousWord(before().removeSuffix(shown)), shown) + Avro.fold(avroBuf)
            return view.setStrip(Strip.Suggestions(picks.distinct(), 0, null))
        }
        // No Bangla suggestions over a URL or email being typed as Latin
        if (rawToken != null) return view.setStrip(Strip.Tools)
        val before = before()
        liveGlide(before)?.let { return view.setStrip(Strip.Suggestions(it.alternatives, it.word.length + 1, null)) }
        glided = null
        if (prefs.inlineCalc) InlineCalc.evaluateIfTriggered(before)?.let { return view.setStrip(Strip.Calc(it)) }
        clipOffer.take(SystemClock.elapsedRealtime(), viewShowing && prefs.clipOnStrip, before)?.let { offered ->
            val it = offered.item
            val thumb = it.file?.let(vault.images::cachedThumbnail)
            val label = when {
                offered.screenshot -> "Screenshot"
                it.isImage -> "Photo copied"
                it.type == "otp" -> "Code: ${it.text}"
                else -> it.text
            }
            return view.setStrip(Strip.Clip(label, thumb))
        }
        pasteAgain?.let {
            if (before.endsWith(it.text.takeLast(64))) return view.setStrip(Strip.Clip(it.text, null))
            pasteAgain = null
        }
        // Quick chat: games often don't say what kind of box they have
        if (prefs.gameMode && before.isBlank() && (smartField || info?.inputType == InputType.TYPE_NULL)) {
            prefs.gamePhrases.takeIf { it.isNotEmpty() }?.let { return view.setStrip(Strip.Suggestions(it, 0, null)) }
        }
        if (!smartField || !prefs.wordSuggestions || before.isBlank()) return view.setStrip(Strip.Tools)
        val code = wordsCode(prefs.language)
        val others = otherDictionaries()
        suggestJob = scope.launch {
            val s = withContext(Dispatchers.Default) {
                // Non-intrusive offline English grammar strip suggestion right after a space (never touches Banglish)
                val grammar = if (code == "en" && correctable && !prefs.bangla && before.endsWith(' ') &&
                    WordSuggestions.isBanglishText(before, dictionary, model) != true
                ) GrammarCheck.check(before) else null
                if (grammar != null) {
                    return@withContext WordSuggestions.SuggestionResult(listOf(grammar.replacement, grammar.original), grammar.replaceLength, null)
                }
                val words = WordSuggestions.suggest(before, dictionary, model, prefs.textShortcuts, next = if (code == "en") nextWords else emptyMap(), bangla = bangla, starters = if (prefs.bangla) WordSuggestions.banglaStarters else Languages.of(this@KeyoraImeService, code)?.starters, others = others, gentle = !prefs.strongCorrect)
                // The word with its emoji takes the third place: tapping it keeps the word and adds the emoji
                val typed = TextRules.trailingWord(before)
                val pick = typed.takeIf { code == "en" && prefs.emojiSuggestions && words.replaceLength > 0 }?.let { emoji?.forWord(it) }
                if (pick == null) words else words.copy(words = words.words.take(2) + "$typed $pick" + words.words.drop(2))
            }
            if (s.words.isEmpty()) return@launch view.setStrip(Strip.Tools)
            view.setStrip(Strip.Suggestions(s.words, s.replaceLength, s.correction.takeIf { prefs.autoCorrect && correctable && TextRules.isPlainWord(before) }))
        }
    }

    override fun onDismissStrip() {
        when {
            search != null -> search = null
            notice != null -> {
                notice = null
                noticeTap?.invoke()
            }
            else -> {
                clipOffer.clear()
                pasteAgain = null
            }
        }
        refresh()
    }

    // ===== Search on the strip =====

    override fun onStartSearch(type: DrawerType) {
        finishAvro()
        drawer?.hide()
        val s = Search(type)
        search = s
        updateSearch(s)
    }

    private fun updateSearch(s: Search) {
        searchJob?.cancel()
        if (s.type == DrawerType.EMOJI) {
            s.emoji = emoji?.search(s.query, 12).orEmpty().map { it.withTone(prefs.skinTone) }
            refresh()
        } else {
            val query = s.query
            s.clips = emptyList()
            refresh()
            if (query.isBlank()) return
            searchJob = scope.launch {
                val found = withVault { vault.list(query, limit = 6) }.orEmpty()
                if (search === s && s.query == query) {
                    s.clips = found
                    refresh()
                }
            }
        }
    }

    override fun onSearchResult(index: Int) {
        val s = search ?: return
        if (s.type == DrawerType.EMOJI) {
            // Stay in search so several can be picked
            s.emoji.getOrNull(index)?.let(::onPickEmoji)
        } else {
            search = null
            s.clips.getOrNull(index)?.let(::onPasteClip)
        }
    }

    override fun onPickEmoji(emoji: String) {
        finishAvro()
        currentInputConnection?.commitText(emoji, 1)
        prefs.recentEmoji = listOf(emoji) + (prefs.recentEmoji - emoji)
    }

    // ===== Quiet AI =====

    override fun getTargetText(): String {
        val ic = currentInputConnection ?: return ""
        val selected = ic.getSelectedText(0)?.toString().orEmpty()
        return selected.ifBlank { before(300) }
    }

    override fun replaceTargetText(newText: String) {
        val ic = currentInputConnection ?: return
        ic.beginBatchEdit()
        try {
            if (!hasSelection()) ic.deleteSurroundingText(before(300).length, 0)
            ic.commitText(newText, 1)
        } finally {
            ic.endBatchEdit()
        }
        lastFix = null
        rawToken = null
        refresh()
    }

    /** Copied like any other text, so it also lands in Keyora's clipboard. */
    override fun onCopyText(text: String) {
        runCatching { clipboard.setPrimaryClip(ClipData.newPlainText("Rewrite", text)) }
    }

    // ===== Panels =====

    private fun showDrawer(type: DrawerType, query: String = "") {
        drawer?.show(type, drawerClearPx, query)
    }

    override fun onOpenTools() = showDrawer(DrawerType.TOOLS)
    override fun onEditBar(id: String?, x: Float, y: Float) {
        drawer?.editBar(drawerClearPx, id, x, y)
    }
    override fun onBarDrag(x: Float, y: Float) { drawer?.dragBar(x, y) }
    override fun onBarDrop(cancelled: Boolean) { drawer?.dropBar(cancelled) }
    override fun onOpenVault() {
        catchUpOnCopy()
        showDrawer(DrawerType.VAULT)
    }
    override fun onOpenEmoji() = showDrawer(DrawerType.EMOJI)
    override fun onOpenEditPad() = showDrawer(DrawerType.EDIT_PAD)
    override fun onOpenAiRewrite() = showDrawer(DrawerType.AI)

    override fun onAppearanceChanged() {
        matchSystemBar()
        keyboardView?.refreshAppearance()
        frame?.requestLayout()
        updateFullscreenMode()
        refresh()
    }

    override fun onActivateCtrl() {
        keyboardView?.activateCtrl()
    }

    override fun onAdjust() {
        keyboardView?.startAdjust()
    }

    override fun onClose() {
        drawer?.hide()
        refresh()
    }

    override fun onOpenSettings(route: String?) {
        startActivity(KeyoraSettingsActivity.createIntent(this, route))
    }

    // ===== Voice typing =====

    private val voice = VoiceInput(this, this)
    /** What the voice wrote so far; still replaceable. */
    private var heard = ""
    /** A space when speaking right after a word. */
    private var voiceLead = ""
    private var voiceCaps = false
    /** What the strip says while the microphone is in use; null when it isn't. */
    private var voiceState: String? = null
    /** What the voice is heard in; null until that is known. */
    private var voiceLanguage: String? = null

    override fun onVoiceInput() {
        when {
            voice.listening -> stopVoice()
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED -> startActivity(MicPermissionActivity.intent(this))
            else -> startVoice()
        }
    }

    private var voiceStart: Job? = null
    private var voiceStopJob: Job? = null

    /** The keyboard restarts, sometimes twice, while Android's question closes, so this waits until that has settled. */
    private fun startVoiceIfJustAllowed() {
        voiceStart?.cancel()
        voiceStart = scope.launch {
            delay(500)
            if (isInputViewShown && MicPermissionActivity.takeGrant()) startVoice()
        }
    }

    private fun startVoice() {
        finishAvro()
        val ic = currentInputConnection ?: return
        // What a cut-off download left; until enough is here the phone's own service listens
        VoiceModels.fetchMissing(this)
        val before = before()
        heard = ""
        voiceLanguage = null
        voiceLead = if (before.isNotEmpty() && !before.last().isWhitespace() && before.last() !in OPENERS) " " else ""
        voiceCaps = prefs.autoCapitals && ic.getCursorCapsMode(currentInputEditorInfo?.inputType ?: 0) != 0
        voiceStopJob?.cancel()
        voiceStopJob = null
        if (!voice.start(voiceTag(), prefs.voiceTest, VoiceModels.languages(prefs))) return voiceUnavailable()
        voiceState = "Starting…"
        notice = null
        refresh()
    }

    private fun voiceTag() = if (prefs.bangla) "bn-BD" else Languages.of(this, prefs.language)?.tag ?: "en-US"

    private fun voiceName(code: String): String =
        Languages.name(this, code).takeIf { it != code } ?: Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH)

    override fun onVoiceLanguage(language: String) {
        voiceLanguage = language
        refresh()
    }

    override fun onVoiceMissing(language: String) {
        val pack = VoiceModels.pack(language) ?: return
        // After onVoiceEnd, which has its own say on the strip
        scope.launch {
            delay(50)
            showNotice("That sounds like ${voiceName(language)}. Tap to add it (${pack.bytes / 1_000_000} MB)", 8000) {
                VoiceModels.fetch(this@KeyoraImeService, pack)
                showNotice("${voiceName(language)} will work in a minute")
            }
        }
    }

    override fun onVoiceReady() {
        voiceState = "Listening"
        refresh()
    }

    override fun onVoiceLevel(level: Float) {
        keyboardView?.setVoiceLevel(level)
    }

    override fun onVoiceStop() {
        if (!voice.listening || voiceState == FINISHING) endVoice() else stopVoice()
    }

    /** Stops listening and takes back what was heard. */
    override fun onVoiceCancel() {
        val ic = currentInputConnection
        if (heard.isNotEmpty() && ic != null) {
            ic.beginBatchEdit()
            try {
                ic.setComposingText("", 1)
            } finally {
                ic.endBatchEdit()
            }
        }
        endVoice()
    }

    private fun stopVoice() {
        voice.stop()
        voiceState = FINISHING
        refresh()
        // Some speech services never answer stopListening(); keep what was heard instead of hanging on "Finishing…"
        voiceStopJob?.cancel()
        voiceStopJob = scope.launch {
            delay(if (voice.onDevice) 6000 else 2500)
            if (voiceState == FINISHING) endVoice()
        }
    }

    /** Keeps what was heard and stops listening, e.g. when the user starts typing. */
    private fun endVoice() {
        val active = voice.listening || voiceState != null
        voiceStopJob?.cancel()
        voiceStopJob = null
        if (!active) return
        voice.cancel()
        currentInputConnection?.finishComposingText()
        voiceState = null
        refresh()
    }

    override fun onVoiceText(text: String, language: String?) {
        val bangla = if (language == null) prefs.bangla else language == "bn"
        // Keyora's own models write the marks themselves
        val formatted = if (language == null) VoiceInput.formatTranscript(text, bangla, english = prefs.language == "en") else text
        val lead = if (formatted.isNotEmpty() && formatted[0] in ",.?!;:।\n") "" else voiceLead
        // The words can go again, when the sentence starts over in another language
        heard = if (formatted.isEmpty()) "" else lead + if (voiceCaps && !bangla) Letters.capital(formatted) else formatted
        currentInputConnection?.setComposingText(heard, 1)
    }

    override fun onVoiceEnd(error: Int) {
        voiceStopJob?.cancel()
        voiceStopJob = null
        voiceState = null
        if (heard.isNotEmpty()) {
            currentInputConnection?.commitText(if (heard.endsWith('\n')) heard else "$heard ", 1)
            autoSpace = before()
            lastFix = null
            return refresh()
        }
        when (error) {
            0, SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> showNotice("Didn't hear anything. Tap Voice to try again")
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> showNotice("Voice typing needs the internet right now")
            SpeechRecognizer.ERROR_AUDIO -> showNotice("Another app is using the microphone")
            else -> voiceUnavailable(error)
        }
    }

    private fun voiceUnavailable(error: Int = 0) {
        Log.w("Keyora", "Voice typing failed, error $error")
        when {
            VoiceInput.googleSpeechOff(this) -> showNotice("Google's speech service is off. Tap to turn it on") { startActivity(MicPermissionActivity.appSettings(VoiceInput.GOOGLE_SPEECH)) }
            error == 0 -> showNotice("This phone has no speech service")
            error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED || error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                showNotice("This phone can't listen in ${Languages.name(this, prefs.language)} yet")
            else -> showNotice("Voice typing didn't work (error $error). Try again")
        }
    }

    override fun onKeySound(action: com.keyora.ime.ui.KeyAction) {
        // Any key takes over from the voice; its own two buttons stop it properly
        if (action != com.keyora.ime.ui.KeyAction.VOICE_STOP && action != com.keyora.ime.ui.KeyAction.VOICE_CANCEL) endVoice()
        feedback.play(action)
    }

    private fun pruneExpiredClips() {
        val hours = prefs.clipRetentionHours
        if (hours <= 0) return
        val cutoff = System.currentTimeMillis() - hours * 3_600_000L
        scope.launch { withVault { vault.pruneOlderThan(cutoff) } }
    }

    override fun onHaptic() = feedback.buzz(keyboardView)

    internal companion object {
        private const val OWN_LABEL = "Keyora"
        const val FRESH_MS = 3 * 60_000L
        const val OTP_MS = 60_000L
        const val FINISHING = "Finishing…"
        const val WORD_ENDS = " .,!?;:)।\n"
        const val CLOSING_PUNCTUATION = ".,!?;:)।"
        const val OPENERS = "([{\"'“‘"
        val LAST_WORD = Regex("\\s*\\S+\\s*$")
        val EMAIL_VARIATIONS = setOf(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS)
        val PLAIN_VARIATIONS = EMAIL_VARIATIONS + setOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, InputType.TYPE_TEXT_VARIATION_URI
        )

        private const val UNDO_CONTEXT = 64

        fun isPassword(inputType: Int): Boolean {
            val variation = inputType and InputType.TYPE_MASK_VARIATION
            return when (inputType and InputType.TYPE_MASK_CLASS) {
                InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
                else -> false
            }
        }

        /** True while the cursor still sits right after the text we just inserted. */
        fun keepsOwnCommit(beforeCursor: String, expected: String): Boolean = beforeCursor.endsWith(expected)

        /** Google Contacts marks its name boxes as names but not as text. Only names: a password box can make the same slip. */
        fun takesWords(inputType: Int): Boolean {
            val variation = inputType and InputType.TYPE_MASK_VARIATION
            return when (inputType and InputType.TYPE_MASK_CLASS) {
                InputType.TYPE_CLASS_TEXT -> variation !in PLAIN_VARIATIONS
                0 -> variation == InputType.TYPE_TEXT_VARIATION_PERSON_NAME
                else -> false
            }
        }
    }
}

/**
 * One-time offer of a freshly copied clip. The strip shows it once while the keyboard is visible,
 * drops it on the following refresh, and never brings it back on later refreshes or restarts.
 * Refreshes while the keyboard is hidden leave it waiting so reopening the keyboard can't use it up unseen.
 */
internal class ClipOffer<T> {
    private var item: T? = null
    private var expiresAt = 0L
    private var shown = false
    private var shownAt = ""

    /** The clip still waiting for a Paste tap, until the user moves on. */
    val pending: T? get() = item

    fun offer(value: T, now: Long, lifetimeMs: Long) {
        item = value
        expiresAt = now + lifetimeMs
        shown = false
    }

    /** [before] is the text before the cursor: once it changes, the user has moved on and the offer ends. */
    fun take(now: Long, visible: Boolean, before: String): T? {
        val value = item ?: return null
        if (now >= expiresAt) {
            clear()
            return null
        }
        if (shown && (!visible || before != shownAt)) {
            clear()
            return null
        }
        if (!visible) return null
        shown = true
        shownAt = before
        return value
    }

    fun clear() {
        item = null
        shown = false
    }
}
