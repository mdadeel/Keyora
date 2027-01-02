package com.keyora.ime

import android.app.KeyguardManager
import android.content.ComponentCallbacks2
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.SystemClock
import android.text.InputType
import android.util.Log
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import androidx.core.view.WindowCompat
import com.keyora.ime.ai.ByokAiClient
import com.keyora.ime.data.ClipImages
import com.keyora.ime.data.ClipItem
import com.keyora.ime.data.ClipboardVaultDb
import com.keyora.ime.data.CopyPaste
import com.keyora.ime.data.WordLists
import com.keyora.ime.features.Avro
import com.keyora.ime.features.AvroComposer
import com.keyora.ime.features.Dictionary
import com.keyora.ime.features.EmojiData
import com.keyora.ime.features.GlideDecoder
import com.keyora.ime.features.GrammarCheck
import com.keyora.ime.features.Hangul
import com.keyora.ime.features.InlineCalc
import com.keyora.ime.features.KeyFeedback
import com.keyora.ime.features.Languages
import com.keyora.ime.features.Letters
import com.keyora.ime.features.Telex
import com.keyora.ime.features.TextEdits
import com.keyora.ime.features.TextRules
import com.keyora.ime.features.UserModel
import com.keyora.ime.features.WordSuggestions
import com.keyora.ime.settings.KeyoraSettingsActivity
import com.keyora.ime.theme.KeyoraPrefs
import com.keyora.ime.ui.DrawerActions
import com.keyora.ime.ui.DrawerType
import com.keyora.ime.ui.panelBlock
import com.keyora.ime.ui.KeyTables
import com.keyora.ime.ui.KeyboardFrame
import com.keyora.ime.ui.KeyoraDrawerOverlay
import com.keyora.ime.ui.KeyoraKeyboardListener
import com.keyora.ime.ui.KeyoraKeyboardView
import com.keyora.ime.ui.Strip
import com.keyora.ime.voice.MicPermissionActivity
import com.keyora.ime.voice.VoiceEngine
import com.keyora.ime.voice.VoiceModels
import com.keyora.ime.voice.VoiceTyping
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class KeyoraImeService : InputMethodService(), KeyoraKeyboardListener, DrawerActions {

    private lateinit var prefs: KeyoraPrefs
    private lateinit var vault: ClipboardVaultDb
    private lateinit var clips: CopyPaste
    // Opening the keystore is slow, so wait until Quiet AI is actually used
    private val aiClient by lazy { ByokAiClient(this) }
    private var keyboardView: KeyoraKeyboardView? = null
    private var drawer: KeyoraDrawerOverlay? = null
    private var frame: KeyboardFrame? = null
    /** What panels leave free under them; floating, they cover the drag bar. */
    private val drawerClearPx: Int get() = if (frame?.floating == true) 0 else keyboardView?.bottomClearPx ?: 0

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    /** This service as its parts see it. */
    private val host = object : ImeHost {
        override val context get() = this@KeyoraImeService
        override val prefs get() = this@KeyoraImeService.prefs
        override val scope get() = this@KeyoraImeService.scope
        override val connection: InputConnection? get() = currentInputConnection
        override val editor: EditorInfo? get() = currentInputEditorInfo
        override val smartField get() = this@KeyoraImeService.smartField
        override val showing get() = viewShowing
        override fun before(n: Int) = this@KeyoraImeService.before(n)
        override fun hasSelection() = this@KeyoraImeService.hasSelection()
        override fun refresh() = this@KeyoraImeService.refresh()
        override fun showNotice(text: String, ms: Long, onTap: (() -> Unit)?) = this@KeyoraImeService.showNotice(text, ms, onTap)
        override fun clearNotice() { notice = null }
        override fun finishWord() = finishAvro()
        override fun clearTypingState() = this@KeyoraImeService.clearTypingState()
        override fun addedSpace() { autoSpace = before(); lastFix = null }
    }
    private val edits = TextEdits(host)
    private val voice by lazy { VoiceTyping(host) { keyboardView?.setVoiceLevel(it) } }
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
    private var builtInNext: Map<String, String> = emptyMap()
    private var emoji: EmojiData? = null
    private var model: UserModel? = null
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

    /** True while the keyboard window is on screen, so hidden refreshes don't use up the clip offer. */
    private var viewShowing = false

    private class Fix(val typed: String, val inserted: String, val separator: String, val previous: String?)

    /** The last autocorrect, while a backspace would still undo it. */
    private var lastFix: Fix? = null
    /** The text before the cursor right after we added a space, so punctuation replaces that space and no other. */
    private var autoSpace: String? = null

    override fun onCreate() {
        super.onCreate()
        MicPermissionActivity.onGranted = voice::startIfJustAllowed
        prefs = KeyoraPrefs(this)
        VoiceModels.fetchMissing(this)
        vault = ClipboardVaultDb(this)
        clips = CopyPaste(host, vault) { drawer?.refreshIfVault() }
        clips.start()
        scope.launch {
            applyLanguage()
            dictionaryJob?.join()
            model = withContext(Dispatchers.IO) { UserModel.applyPacks(this@KeyoraImeService, prefs.banglish) }
            model?.packOn = wordsCode(prefs.language) == "en"
            bangla = withContext(Dispatchers.IO) { Dictionary(assets.open("bangla.txt").bufferedReader()) }
            builtInNext = withContext(Dispatchers.IO) { assets.open("next.txt").bufferedReader().useLines(WordSuggestions::readNext) }
            emoji = withContext(Dispatchers.IO) { EmojiData(this@KeyoraImeService) }
        }
        scope.launch(Dispatchers.IO) { runCatching { vault.deleteOrphanImages() } }
    }

    /** The word list [language] types with: English, Banglish and বাংলা are mixed all the time, so they share one. */
    private fun wordsCode(language: String): String = Languages.of(this, language)?.code ?: "en"

    /** What usually follows each word in the language in use. */
    private fun nextWords(): Map<String, String> = if (wordsCode(prefs.language) == "en") builtInNext else dictionary?.next.orEmpty()

    /** The picked languages, the one in use and which word lists are on the phone. */
    private fun languageState(): List<Any> =
        listOf(prefs.languages, prefs.language, prefs.languages.filter { c -> Languages.of(this, c)?.let { WordLists.has(this, it) } == true })

    /** Null when the list isn't on the phone, e.g. after restoring a backup, or can't be read. */
    private fun readDictionary(code: String): Dictionary? {
        val language = Languages.of(this, code) ?: return Dictionary(assets.open("words.txt").bufferedReader(), prefs.learnedWords)
        if (!WordLists.has(this, language)) return null
        return runCatching { Dictionary(WordLists.open(this, language), prefs.learnedWords, code, if (language.latin) null else KeyTables.layout(this, language.layout).first) }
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
            // On its own: starting up waits for the lists, never for the internet
            scope.launch { updateLists(wanted) }
        }
    }

    private suspend fun updateLists(codes: List<String>) {
        for (c in codes) {
            val language = Languages.of(this, c) ?: continue
            val list = withContext(Dispatchers.IO) { if (WordLists.update(this@KeyoraImeService, language)) readDictionary(c) else null } ?: continue
            if (c !in dictionaries) continue
            dictionaries[c] = list
            if (c == wordsCode(prefs.language)) dictionary = list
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
        clips.watchScreenshots()
        val type = info.inputType
        val cls = type and InputType.TYPE_MASK_CLASS
        val variation = type and InputType.TYPE_MASK_VARIATION
        val isText = cls == InputType.TYPE_CLASS_TEXT
        smartField = FieldKind.takesWords(type)
        correctable = smartField && isText && type and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS == 0
        val comma = when {
            isText && variation in FieldKind.EMAIL_VARIATIONS -> "@"
            isText && variation == InputType.TYPE_TEXT_VARIATION_URI -> "/"
            else -> ","
        }
        lastFix = null
        autoSpace = null
        finishAvro()
        avro.reset()
        glided = null
        edits.endDrag()
        dictionary?.replaceLearned(prefs.learnedWords)
        if (!restarting && prefs.perAppLanguage && smartField) prefs.languageFor(info.packageName.orEmpty())?.let { if (it != prefs.language) prefs.language = it }
        // Picked other languages in Settings
        if (applied != languageState()) applyLanguage()
        clips.pruneExpired()
        feedback.prepare()
        // A restart is the same field changing; keep an open panel or search
        if (!restarting) {
            search = null
            notice = null
            drawer?.hide()
            matchSystemBar()
            keyboardView?.startField(enterLabel(info), comma, cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE || cls == InputType.TYPE_CLASS_DATETIME,
                // Not web addresses: a browser takes searches in the same box
                latinOnly = isText && variation in FieldKind.PLAIN_VARIATIONS && variation != InputType.TYPE_TEXT_VARIATION_URI)
            clips.catchUp()
            if (smartField && !prefs.incognito && prefs.takeScreenshotTip()) showNotice("New: paste screenshots from here. Tap to turn on") { onOpenSettings("vault") }
        }
        if (search?.type == DrawerType.VAULT && locked) search = null
        drawer?.hideIfBlocked()
        // The app may have started its text box over with text selected
        drawer?.refreshEditPad()
        refresh()
        voice.startIfJustAllowed()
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
        voice.end()
        viewShowing = false
    }

    /** Keeps the system's hide and switch buttons visible against the theme. */
    private fun matchSystemBar() {
        val window = window?.window ?: return
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightNavigationBars = !prefs.theme.isDark
    }

    override fun onFinishInput() {
        super.onFinishInput()
        finishAvro()
        avro.reset()
        edits.reset()
        model?.let { m -> scope.launch(Dispatchers.IO) { m.save() } }
    }

    /** Banglish: Latin letters composed into Bangla. The বাংলা keys type Bangla directly and skip this. */
    private fun avroOn() = prefs.avro && smartField

    private val avro = AvroComposer({ currentInputConnection }) { WordSuggestions.avroBest(it, bangla, model) }

    /**
     * Keeps the বাংলা word being composed as it is and learns it. [record] is false when the following character
     * will be recorded by [onCommitTextPlain] (space or punctuation), so a word is never counted twice.
     */
    private fun finishAvro(record: Boolean = true) {
        val done = avro.finish() ?: return
        if (record && mayLearn()) model?.record(TextRules.previousWord(done.before), done.word)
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
            clips.clearOffer()
            autoSpace = before()
            glided = Glided(words[0], words)
            if (mayLearn()) model?.record(TextRules.previousWord(before + lead), words[0])
            refresh()
        }
    }

    /** The swiped word still sits right before the cursor. */
    private fun liveGlide(before: String = before()): Glided? = glided?.takeIf { before.endsWith(it.word + " ") }

    override fun onSelectBack(chars: Int) = edits.selectBack(chars)
    override fun onSelectBackDone() = edits.selectBackDone()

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
        if (!hasCapitals) keyboardView?.clearShift()
        keyboardView?.refreshAppearance()
        if (wasBangla != prefs.bangla) reportLanguage()
        if (!smartField) return refresh()
        val tip = when {
            Languages.of(this, code)?.let { WordLists.has(this, it) } == false -> "Download its words in Settings → Languages"
            prefs.avro -> "Type ami for আমি"
            code == "vi" -> "Telex: tieengs is tiếng"
            else -> "Hold space, then slide to change"
        }
        showNotice("${Languages.name(this, code)} on. $tip")
    }

    /** False in Bangla, Hindi, Arabic, Korean and the like, where shift gives other letters. */
    private val hasCapitals get() = !prefs.bangla && Languages.of(this, prefs.language)?.cased != false

    /** What the full stop key writes. */
    private val fullStop get() = if (prefs.bangla) "।" else Languages.of(this, prefs.language)?.fullStop ?: "."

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
        voice.release()
        MicPermissionActivity.onGranted = null
        clips.stop()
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
        if (edits.dragging) return
        if (avro.updating) {
            if (avro.active) avro.onSelection(newSelStart, newSelEnd, candidatesStart, candidatesEnd)
            return
        }
        if (avro.active) {
            avro.onSelection(newSelStart, newSelEnd, candidatesStart, candidatesEnd)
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
            avro.rawToken?.let { token ->
                // A tap or selection elsewhere ends the URL/email token
                if (!collapsed || !before(token.length + 64).endsWith(token)) avro.rawToken = null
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
                avro.rawToken = null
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

    // ===== Typing =====

    private fun before(n: Int = 64): String = currentInputConnection?.getTextBeforeCursor(n, 0)?.toString().orEmpty()

    override fun hasSelection() = runCatching { !currentInputConnection?.getSelectedText(0).isNullOrEmpty() }.getOrDefault(false)

    override fun onCommitText(text: String) {
        search?.let {
            it.query = composed(it.query, text, live = true)?.let { (gone, now) -> it.query.dropLast(gone) + now } ?: (it.query + text)
            updateSearch(it)
            return
        }
        val ic = currentInputConnection ?: return
        clips.clearOffer()
        // Someone typing wants suggestions back, not the message
        notice = null
        avro.rawToken?.let { token ->
            if (text.length == 1 && !text[0].isWhitespace()) {
                avro.rawToken = token + text
                lastFix = null
                autoSpace = null
                // Keep URL/email symbols as typed, without Bangla numerals or Dari
                avro.whileUpdating { onCommitTextPlain(text, raw = true) }
                return
            }
            // Whitespace ends the URL/email token; never learn a URL fragment as a Bangla word
            avro.rawToken = null
            lastFix = null
            autoSpace = null
            avro.whileUpdating { onCommitTextPlain(text, raw = true, learn = false) }
            return
        }
        if (avroOn()) {
            if (avro.type(text, ::hasSelection)) {
                lastFix = null
                if (avro.rawToken != null) autoSpace = null
                return refresh()
            }
            // Space/punctuation records through onCommitTextPlain; other separators are recorded here
            finishAvro(record = text !in WORD_ENDS && text != "।")
        }
        if (smartField && compose(ic, text)) return
        // বাংলা writes the full stop as দাঁড়ি, except between digits (1.5)
        if (fullStop != "." && smartField && text == "." && before(1).lastOrNull()?.isDigit() != true) return onCommitTextPlain(fullStop)
        onCommitTextPlain(text)
    }

    /** The end of the text while its last Korean syllable is being typed; a finished one is left alone. */
    private var openSyllable: String? = null

    /** How many characters before the cursor a Vietnamese or Korean letter changes, and what they become; null for other letters. */
    private fun composed(before: String, text: String, live: Boolean): Pair<Int, String>? {
        val key = text.singleOrNull() ?: return null
        return when (prefs.language) {
            "vi" -> TextRules.trailingWord(before).let { word ->
                val now = Telex.type(word, key)
                val same = word.commonPrefixWith(now).length
                (word.length - same to now.drop(same)).takeIf { now != word + key }
            }
            "ko" -> before.lastOrNull()?.takeIf { live && (Hangul.isSyllable(it) || Hangul.isKey(it)) }.let { last ->
                ((if (last == null) 0 else 1) to Hangul.type(last, key)).takeIf { Hangul.isKey(key) }
            }
            else -> null
        }
    }

    private fun compose(ic: InputConnection, text: String): Boolean {
        if (prefs.language != "vi" && prefs.language != "ko" || hasSelection()) return false
        val before = before()
        val (gone, now) = composed(before, text, live = openSyllable?.let(before::endsWith) == true) ?: return false
        replaceEnd(ic, before, gone, now)
        return true
    }

    private fun replaceEnd(ic: InputConnection, before: String, gone: Int, now: String) {
        ic.beginBatchEdit()
        if (gone > 0) ic.deleteSurroundingText(gone, 0)
        if (now.isNotEmpty()) ic.commitText(now, 1)
        ic.endBatchEdit()
        openSyllable = (before.dropLast(gone) + now).takeLast(8).takeIf { now.isNotEmpty() && prefs.language == "ko" }
        lastFix = null
        autoSpace = null
        glided = null
        refresh()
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
                    ic.commitText("$fullStop ", 1)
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
        val fixed = WordSuggestions.correction(before, dictionary, model, otherDictionaries(), gentle = !prefs.strongCorrect, next = nextWords()) ?: return false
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
        if (avro.rawToken != null && !hasSelection()) {
            avro.rawToken = avro.rawToken?.dropLast(1)?.takeIf { it.isNotEmpty() }
            lastFix = null
            autoSpace = null
            val before = before(256)
            if (before.isEmpty()) sendDownUpKeyEvents(android.view.KeyEvent.KEYCODE_DEL)
            else ic.deleteSurroundingText(TextRules.lastGraphemeLength(before), 0)
            return refresh()
        }
        if (hasSelection()) {
            lastFix = null
            autoSpace = null
            edits.keepSelected()
            avro.replaceSelection()
            return refresh()
        }
        avro.dropIfReplaced()
        if (avro.active) {
            avro.backspace()
            return refresh()
        }
        openSyllable?.let { open ->
            val before = before()
            if (before.endsWith(open)) return replaceEnd(ic, before, 1, Hangul.back(open.last()))
            openSyllable = null
        }
        val fix = lastFix
        lastFix = null
        autoSpace = null
        // Read enough context for a long Bangla conjunct chain or emoji cluster
        val before = before(256)
        // One delete takes back a whole swiped word
        liveGlide(before)?.let {
            glided = null
            edits.keepDeleted(it.word + " ", before)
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
            else -> TextRules.backspaceLength(before).let {
                edits.keepDeleted(before.takeLast(it), before)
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
        avro.dropIfReplaced()
        if (avro.active) {
            avro.cancel()
            return refresh()
        }
        val before = before(256)
        val match = LAST_WORD.find(before) ?: return
        avro.rawToken = null
        edits.keepDeleted(match.value, before)
        ic.deleteSurroundingText(match.value.length, 0)
        refresh()
    }

    override fun onMoveCursor(delta: Int) = edits.moveCursor(delta)
    override fun onEditMove(way: String) = edits.move(way)
    override fun onSelecting(on: Boolean) { edits.selecting = on }

    override fun onApplySuggestion(word: String, replaceLength: Int) {
        val ic = currentInputConnection ?: return
        if (!avro.active) avro.rawToken = null
        if (avro.active) {
            // Replaces the composed word; the pick is remembered for next time
            val was = avro.replaceWith(word)
            lastFix = null
            if (mayLearn()) model?.let {
                it.choose(Avro.fold(was.letters), word)
                it.record(TextRules.previousWord(was.before), word)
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
            "cut" -> {
                clearTypingState()
                if (hasSelection()) ic.performContextMenuAction(android.R.id.cut) else showNotice("Select text first")
            }
            "copy" -> {
                clearTypingState()
                // Never put a whole password box on the clipboard
                if (hasSelection() || !smartField) {
                    ic.performContextMenuAction(android.R.id.copy)
                } else {
                    val all = runCatching { ic.getExtractedText(ExtractedTextRequest(), 0)?.text?.toString() }.getOrNull()
                    if (!all.isNullOrEmpty()) {
                        if (clips.copy(all) && (!prefs.clipOnStrip || prefs.incognito)) showNotice("Copied all text")
                    } else {
                        ic.performContextMenuAction(android.R.id.copy)
                    }
                }
            }
            // The lock screen can show what is in its password box
            "paste" -> if (locked) showNotice(UNLOCK_FIRST) else clips.pasteLatest()
            "undo", "redo" -> { clearTypingState(); edits.undo(ic, redo = shortcut == "redo") }
            "selectall" -> { clearTypingState(); ic.performContextMenuAction(android.R.id.selectAll) }
            "selectword" -> edits.select { text, start, _ -> TextRules.wordAt(text, start)?.let { it.first to it.last + 1 } }
            "delete_line" -> edits.deleteLine(ic)
        }
        refresh()
    }

    private fun clearTypingState() {
        lastFix = null
        autoSpace = null
        glided = null
        avro.rawToken = null
    }

    // ===== Clipboard =====

    override fun onPasteFreshClip() = clips.pasteOffered()
    override fun onPasteClip(clip: ClipItem) = clips.paste(clip)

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
        view.setAutoShift(search == null && (hasCapitals || !smartField) && prefs.autoCapitals && ic != null && info != null && info.inputType != 0 && ic.getCursorCapsMode(info.inputType) != 0)

        search?.let {
            val hint = if (it.type == DrawerType.EMOJI) "Search emoji" else "Search clipboard"
            return view.setStrip(Strip.Search(it.query, hint, if (it.type == DrawerType.EMOJI) it.emoji else it.clips.map(ClipItem::label)))
        }
        voice.state?.let { return view.setStrip(Strip.Voice(it, voice.languageName)) }
        notice?.let { return view.setStrip(Strip.Notice(it)) }

        if (avro.active) {
            val shown = avro.shown
            val picks = WordSuggestions.avro(avro.letters, bangla, model.takeUnless { locked }, TextRules.previousWord(before().removeSuffix(shown)), shown) + Avro.fold(avro.letters)
            return view.setStrip(Strip.Suggestions(picks.distinct(), 0, null))
        }
        // No Bangla suggestions over a URL or email being typed as Latin
        if (avro.rawToken != null) return view.setStrip(Strip.Tools)
        // Copied text, learned words and text shortcuts are nobody else's business
        if (locked) return view.setStrip(Strip.Tools)
        val before = before()
        liveGlide(before)?.let { return view.setStrip(Strip.Suggestions(it.alternatives, it.word.length + 1, null)) }
        glided = null
        if (prefs.inlineCalc) InlineCalc.evaluateIfTriggered(before)?.let { return view.setStrip(Strip.Calc(it)) }
        clips.strip(before)?.let { return view.setStrip(it) }
        // Quick chat: games often don't say what kind of box they have
        if (prefs.gameMode && before.isBlank() && (smartField || info?.inputType == InputType.TYPE_NULL)) {
            prefs.gamePhrases.takeIf { it.isNotEmpty() }?.let { return view.setStrip(Strip.Suggestions(it, 0, null, more = true)) }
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
                val words = WordSuggestions.suggest(before, dictionary, model, prefs.textShortcuts, next = nextWords(), bangla = bangla, starters = if (prefs.bangla) WordSuggestions.banglaStarters else Languages.of(this@KeyoraImeService, code)?.starters, others = others, gentle = !prefs.strongCorrect)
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
                clips.dismiss()
            }
        }
        refresh()
    }

    // ===== Search on the strip =====

    /** Locked with a PIN, pattern or password: whoever is typing may not be the owner. */
    private val locked get() = getSystemService(KeyguardManager::class.java).isDeviceLocked
    private val inPassword get() = FieldKind.isPassword(currentInputEditorInfo?.inputType ?: 0)

    override fun mayOpen(type: DrawerType): Boolean {
        showNotice(panelBlock(type, locked, inPassword) ?: return true)
        return false
    }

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
                val found = clips.withVault { vault.list(query, limit = 6) }.orEmpty()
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
        val ic = currentInputConnection?.takeUnless { inPassword } ?: return ""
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
        avro.rawToken = null
        refresh()
    }

    /** Copied like any other text, so it also lands in Keyora's clipboard. */
    override fun onCopyText(text: String) {
        clips.copy(text, "Rewrite")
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
        clips.catchUp()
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
        if (locked) return showNotice(UNLOCK_FIRST)
        startActivity(KeyoraSettingsActivity.createIntent(this, route))
    }

    override fun onVoiceInput() = voice.toggle()
    override fun onVoiceStop() = voice.stopPressed()
    override fun onVoiceCancel() = voice.cancelPressed()

    override fun onKeySound(action: com.keyora.ime.ui.KeyAction) {
        // Any key takes over from the voice; its own two buttons stop it properly
        if (action != com.keyora.ime.ui.KeyAction.VOICE_STOP && action != com.keyora.ime.ui.KeyAction.VOICE_CANCEL) voice.end()
        feedback.play(action)
    }

    override fun onHaptic() = feedback.buzz(keyboardView)

    internal companion object {
        private const val UNLOCK_FIRST = "Unlock your phone first"
        const val WORD_ENDS = " .,!?;:)।،؟؛۔\n"
        const val CLOSING_PUNCTUATION = ".,!?;:)।،؟؛۔"
        const val OPENERS = "([{\"'“‘"
        val LAST_WORD = Regex("\\s*\\S+\\s*$")
        /** True while the cursor still sits right after the text we just inserted. */
        fun keepsOwnCommit(beforeCursor: String, expected: String): Boolean = beforeCursor.endsWith(expected)


    }
}
