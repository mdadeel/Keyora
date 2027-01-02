package com.keyora.ime

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.text.InputType
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.EditText
import android.widget.TextView
import com.keyora.ime.settings.KeyoraSettingsActivity
import com.keyora.ime.testing.TestGameActivity
import com.keyora.ime.theme.KeyoraPrefs
import com.keyora.ime.ui.KeyoraDrawerOverlay
import com.keyora.ime.ui.KeyoraIcons
import com.keyora.ime.ui.KeyoraKeyboardView
import java.io.File
import kotlin.random.Random

/**
 * Uses the real keyboard on an emulator, with real touches: every key, every tool, sideways, in a game and under
 * stress. It runs in the keyboard's own process, so a crash anywhere ends the run. It wipes Keyora's settings, so it
 * refuses to run on a phone. Run it with tools/test_on_device.sh.
 */
class DeviceTests : Instrumentation() {
    private var only: String? = null
    private lateinit var app: Context
    private val sp get() = app.getSharedPreferences("keyora_prefs", Context.MODE_PRIVATE)
    private var where = ""
    private var steps = 30

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        only = arguments?.getString("only")
        steps = arguments?.getString("steps")?.toInt() ?: 30
        start()
    }

    override fun onStart() {
        app = targetContext
        val failed = mutableListOf<String>()
        if (Build.HARDWARE !in setOf("ranchu", "goldfish")) return finish(1, Bundle().apply { putString("result", "Refused: only for an emulator, it wipes Keyora's settings") })
        val old = sp.all
        shell("ime enable $IME")
        shell("ime set $IME")
        shell("settings put secure show_ime_with_hard_keyboard 1")
        shell("pm grant com.keyora.ime android.permission.RECORD_AUDIO")
        val wanted = TESTS.filter { only == null || it.first in only!!.split(',') }
        for ((name, test) in wanted) {
            val began = SystemClock.uptimeMillis()
            where = ""
            val error = runCatching { fresh(); this.test() }.exceptionOrNull()
            if (error != null) failed += name
            say("${if (error == null) "PASS" else "FAIL"} $name (${SystemClock.uptimeMillis() - began} ms)" +
                error?.let { " $where: $it\n    " + it.stackTrace.filter { f -> "DeviceTests" in f.className }.take(4).joinToString("\n    ") }.orEmpty())
        }
        sp.edit().clear().apply { old.forEach { (k, v) -> put(k, v!!) } }.commit()
        finish(if (failed.isEmpty()) Activity.RESULT_OK else 1, Bundle().apply { putString("result", "${wanted.size - failed.size} of ${wanted.size} passed. Failed: $failed") })
    }

    private fun say(line: String) = sendStatus(0, Bundle().apply { putString("t", line) })
    private fun check(ok: Boolean, what: String) { if (!ok) throw AssertionError(what) }
    private fun same(want: Any?, got: Any?, what: String = "") = check(want == got, "$what wanted <$want>, got <$got>")

    // ===== The device =====

    private fun shell(cmd: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(uiAutomation.executeShellCommand(cmd)).use { it.readBytes().decodeToString() }

    private fun <T> main(block: () -> T): T {
        var out: Result<T>? = null
        runOnMainSync { out = runCatching(block) }
        return out!!.getOrThrow()
    }

    private fun until(what: String, ms: Long = 5000, ok: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + ms
        while (!main(ok)) {
            check(SystemClock.uptimeMillis() < end, "Waited too long for: $what")
            SystemClock.sleep(15)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun android.content.SharedPreferences.Editor.put(k: String, v: Any) = when (v) {
        is Boolean -> putBoolean(k, v)
        is Int -> putInt(k, v)
        is Long -> putLong(k, v)
        is Float -> putFloat(k, v)
        is Set<*> -> putStringSet(k, v as Set<String>)
        else -> putString(k, v.toString())
    }

    /** Known settings: English, Banglish and বাংলা, no autocorrect or capitals getting in the way. */
    private fun fresh(vararg more: Pair<String, Any>) {
        main { TestGameActivity.current?.finish() }
        settings(*more)
    }

    private fun settings(vararg more: Pair<String, Any>) {
        sp.edit().clear().apply {
            (mapOf<String, Any>(
                "languages" to "en banglish bn", "language" to "en", "banglish" to true, "bangla_split" to true, "onboarding_done" to true,
                "screenshot_tip" to true, "last_seen_version_code" to 999, "auto_correct" to false, "auto_capitals" to false,
                "clip_on_strip" to false, "theme_id" to "day", "per_app_language" to false, "last_clip_copy_at" to sp.getLong("last_clip_copy_at", 0L)
            ) + more).forEach { (k, v) -> put(k, v) }
        }.commit()
    }

    private val act get() = TestGameActivity.current ?: error("The test screen is closed")

    private fun open(sideways: Boolean = false, input: Int? = null, action: Int? = null, overLock: Boolean = false): TestGameActivity {
        main { TestGameActivity.current?.finish() }
        until("the old screen to close") { TestGameActivity.current == null }
        app.startActivity(Intent(app, TestGameActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK).putExtra(TestGameActivity.SIDEWAYS, sideways).putExtra(TestGameActivity.OVER_LOCK, overLock).apply {
            input?.let { putExtra(TestGameActivity.INPUT, it) }
            action?.let { putExtra(TestGameActivity.ACTION, it) }
        })
        until("the keyboard to open", 10000) {
            TestGameActivity.current?.hasWindowFocus() == true && board()?.isShown == true && board()!!.width > 0 &&
                (act.resources.configuration.screenWidthDp > act.resources.configuration.screenHeightDp) == sideways && (board()!!.resources.configuration.screenWidthDp > board()!!.resources.configuration.screenHeightDp) == sideways
        }
        settle(350)
        return act
    }

    private fun settle(ms: Long = 120) { SystemClock.sleep(ms); waitForIdleSync() }

    // ===== The keyboard =====

    private fun <T : View> find(root: View, type: Class<T>): T? {
        if (type.isInstance(root) && root.isShown) return type.cast(root)
        if (root is ViewGroup) for (i in 0 until root.childCount) find(root.getChildAt(i), type)?.let { return it }
        return null
    }

    private fun board(): KeyoraKeyboardView? = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { r -> find(r, KeyoraKeyboardView::class.java)?.takeIf { it.importantForAccessibility != View.IMPORTANT_FOR_ACCESSIBILITY_NO } }
    private fun drawer(): KeyoraDrawerOverlay? = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { find(it, KeyoraDrawerOverlay::class.java) }

    /** A key or strip button as a screen reader sees it. [box] is in the keyboard, [x] and [y] on the screen. */
    private class Cell(val name: String, val box: Rect, val on: Boolean?, val x: Float, val y: Float)

    @Suppress("DEPRECATION")
    private fun cells(): List<Cell> = main {
        val v = board() ?: error("No keyboard on screen")
        val at = IntArray(2).also(v::getLocationOnScreen)
        generateSequence(0) { it + 1 }.map { v.accessibilityNodeProvider.createAccessibilityNodeInfo(it) }
            .map { n -> Rect().also(n!!::getBoundsInParent).let { Cell(n.contentDescription.toString(), it, if (n.isCheckable) n.isChecked else null, at[0] + it.exactCenterX(), at[1] + it.exactCenterY()) } }
            .takeWhile { it.box != Rect(0, 0, 1, 1) }.toList()
    }

    private fun key(name: String) = cells().let { all -> all.lastOrNull { it.name == name } ?: error("No key “$name” among ${all.map { it.name }}") }
    private fun strip(name: String) = cells().let { all -> all.firstOrNull { it.name == name } ?: error("No “$name” on the strip: ${all.map { it.name }.take(12)}") }
    private fun has(name: String) = cells().any { it.name == name }
    private fun space() = cells().first { it.name.startsWith("Space") }

    private fun clipboard() = app.getSystemService(android.content.ClipboardManager::class.java)

    private var downAt = 0L
    private fun send(action: Int, vararg at: Triple<Int, Float, Float>) {
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) downAt = now
        val e = MotionEvent.obtain(downAt, now, action, at.size,
            Array(at.size) { i -> MotionEvent.PointerProperties().apply { id = at[i].first; toolType = MotionEvent.TOOL_TYPE_FINGER } },
            Array(at.size) { i -> MotionEvent.PointerCoords().apply { x = at[i].second; y = at[i].third; pressure = 1f; size = 1f } },
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        uiAutomation.injectInputEvent(e, true)
        e.recycle()
    }

    private fun tap(x: Float, y: Float, hold: Long = 0) {
        send(MotionEvent.ACTION_DOWN, Triple(0, x, y))
        if (hold > 0) SystemClock.sleep(hold)
        send(MotionEvent.ACTION_UP, Triple(0, x, y))
    }
    private fun tap(c: Cell, hold: Long = 0) = tap(c.x, c.y, hold)

    private fun drag(x0: Float, y0: Float, x1: Float, y1: Float, steps: Int = 12, holdFirst: Long = 0) {
        send(MotionEvent.ACTION_DOWN, Triple(0, x0, y0))
        if (holdFirst > 0) SystemClock.sleep(holdFirst)
        for (i in 1..steps) { send(MotionEvent.ACTION_MOVE, Triple(0, x0 + (x1 - x0) * i / steps, y0 + (y1 - y0) * i / steps)); SystemClock.sleep(8) }
        send(MotionEvent.ACTION_UP, Triple(0, x1, y1))
    }

    private fun text() = main { act.chat.text.toString() }
    private fun set(text: String, from: Int = text.length, to: Int = from) {
        main { act.chat.setText(text); act.chat.setSelection(from, to) }
        settle()
    }

    /** Types on whatever letters are on the keys; the keys don't move while typing on one page. */
    private fun type(text: String) {
        val now = cells().associateBy { it.name }
        val bar = space()
        for (c in text) tap(if (c == ' ') bar else now[c.toString()] ?: error("No key for “$c”"))
        settle()
    }

    private fun expect(want: String, what: String = "") = runCatching { until("text") { act.chat.text.toString() == want } }.let { same(want, text(), what) }

    // ===== Buttons on the panels =====

    private fun buttons(root: View): List<View> = buildList {
        fun walk(v: View) {
            if (v.visibility != View.VISIBLE) return
            if (v.isClickable && v.isShown) add(v)
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
    }
    private fun name(v: View) = v.contentDescription?.toString() ?: (v as? TextView)?.text?.toString().orEmpty()
    private fun panel(): List<String> = main { drawer()?.let { d -> buttons(d).map(::name).filter(String::isNotEmpty) }.orEmpty() }

    private fun press(label: String) {
        until("“$label” on the panel") { drawer()?.let { d -> buttons(d).any { name(it) == label } } == true }
        settle(180)
        val (x, y) = main {
            val v = buttons(drawer()!!).first { name(it) == label }
            // Bring it into view, as a finger would by scrolling
            v.requestRectangleOnScreen(Rect(0, 0, v.width, v.height), true)
            val at = IntArray(2).also(v::getLocationOnScreen)
            at[0] + v.width / 2f to at[1] + v.height / 2f
        }
        tap(x, y)
        settle()
    }

    private fun holdButton(label: String, ms: Long) {
        val (x, y) = main { buttons(drawer()!!).first { name(it) == label }.let { v -> val at = IntArray(2).also(v::getLocationOnScreen); at[0] + v.width / 2f to at[1] + v.height / 2f } }
        tap(x, y, hold = ms); settle()
    }

    private fun closePanel() { main { drawer() }?.let { press(if ("Back to keyboard" in panel()) "Back to keyboard" else "Letters") } }

    // ===== Tests =====

    /** Where every key is and what the keyboard looks like, in every mode: compared before and after moving code around. */
    private fun picture() {
        val out = StringBuilder()
        /** Changes the settings under the open keyboard, which is much quicker than opening it again. */
        fun change(vararg to: Pair<String, Any>) {
            val shown = TestGameActivity.current
            settings(*to)
            main { check(shown === act, "The test screen closed"); board()!!.apply { startField("Send", ",", numeric = false, latinOnly = false); (parent.parent as View).requestLayout() } }
        }
        fun record(name: String) {
            settle(160)
            // The first drawing ends any animation, the second is compared
            val sum = main {
                val v = board()!!
                val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
                v.draw(Canvas(b)); SystemClock.sleep(20); b.eraseColor(0); v.draw(Canvas(b))
                val px = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
                px.contentHashCode()
            }
            out.append("== $name $sum\n")
            cells().forEach { out.append("${it.name} ${it.box.toShortString()} ${it.on}\n") }
        }
        for (side in listOf(false, true)) {
            val s = if (side) "_land" else ""
            val way = if (side) "side" else "up"
            fresh("show_app_behind" to true); open(side)
            for (lang in listOf("en", "banglish", "bn")) for (mode in KeyoraPrefs.LAYOUTS) {
                change("language" to lang, "kb_mode$s" to mode); record("$way $lang $mode")
                if (mode == "full") {
                    tap(key("Shift")); settle(400); record("$way $lang shift")
                    tap(key("Numbers and symbols")); settle(400); record("$way $lang sym1")
                    tap(key("More symbols")); settle(400); record("$way $lang sym2")
                }
            }
            for (mode in KeyoraPrefs.LAYOUTS) for (bar in 0..2) {
                change("kb_mode$s" to mode, "bar_mode$s" to bar, "show_num_row$s" to true, "split_space$s" to true); record("$way row $mode bar$bar")
                if (bar == 0) { main { board()!!.startAdjust() }; record("$way adjust $mode") }
            }
            fresh("show_app_behind" to true); open(side, InputType.TYPE_CLASS_PHONE); record("$way phone")
            open(side, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS); record("$way email")
            open(side, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD); record("$way password")
            fresh("game_apps" to setOf(app.packageName)); open(side); record("$way game")
        }
        fresh(); open()
        for (theme in com.keyora.ime.theme.KeyoraThemes.ALL) { change("theme_id" to theme.id); record("theme ${theme.id}") }
        File(app.filesDir, "picture.txt").writeText(out.toString())
    }

    /** Every key on every page types what it shows. */
    private fun everyKey() {
        open()
        fun page(name: String, skip: Set<String> = emptySet()) {
            val all = cells().filter { it.box.top > strip("All tools").box.bottom && it.name.length <= 2 && it.name !in skip }
            check(all.size >= 26, "$name has only ${all.size} keys")
            for (c in all) { where = "$name “${c.name}”"; set(""); tap(c); expect(c.name) }
        }
        page("letters")
        // Something else happening on the strip must not undo a shift just pressed
        set(""); settle(400); tap(key("Shift")); main { clipboard().setPrimaryClip(android.content.ClipData.newPlainText(null, "x")) }; settle(300); check(has("Q"), "A copy undid Shift"); tap(key("Shift on"))
        settle(400); tap(key("Numbers and symbols")); page("symbols")
        tap(key("More symbols")); page("more symbols")
        tap(space()); expect("${text().dropLast(1)} ")
        check(has("q"), "Space goes back to letters")
        set(""); tap(key("Shift")); tap(key("Q")); tap(key("q")); expect("Qq", "Shift is for one letter")
        set(""); settle(400); tap(key("Shift")); tap(key("Shift on")); type("QW"); expect("QW", "Caps lock"); tap(key("Caps lock on"))
        fresh("language" to "bn"); open(); page("বাংলা")
        set(""); tap(key("।")); expect("।")
        fresh("show_num_row" to true); open(); page("number row")
        fresh(); open(input = InputType.TYPE_CLASS_PHONE)
        for (d in "0123456789") { set(""); tap(key("$d")); expect("$d") }
    }

    /** The word list of [code], which tools/test_on_device.sh puts on the emulator. */
    private fun addList(code: String) {
        val bytes = ParcelFileDescriptor.AutoCloseInputStream(uiAutomation.executeShellCommand("cat /data/local/tmp/keyora-lists/$code.txt.gz")).use { it.readBytes() }
        check(bytes.size > 1000, "No word list for $code on the emulator")
        File(app.filesDir, "languages").apply { mkdirs() }.resolve("$code.txt.gz").writeBytes(bytes)
    }

    private fun screenshot(name: String) {
        settle(400)
        val dir = File(app.filesDir, "shots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Every key of these languages types what it says, with and without shift, and passwords get Latin keys. */
    private fun scripts(vararg codes: String) {
        for (code in codes) {
            addList(code)
            fresh("languages" to "en $code", "language" to code); open()
            fun page(shift: Boolean) {
                val top = strip("All tools").box.bottom
                fun now() = cells().filter { it.box.top > top && it.name.length <= 3 || it.name == "Half space" }
                if (shift) { tap(key("Shift")); tap(key("Shift on")); settle(60); check(has("Caps lock on"), "$code: no caps lock") }
                val all = now()
                check(all.size >= 26, "$code has only ${all.size} keys")
                screenshot("$code${if (shift) "-shift" else ""}")
                for (c in all) {
                    where = "$code shift $shift “${c.name}”"; main { act.chat.setText("") }; settle(25)
                    tap(c); expect(if (c.name == "Half space") "\u200C" else c.name)
                }
                if (shift) {
                    tap(key("Caps lock on")); settle(400); set("")
                    val first = cells().first { it.box.top > top }.name
                    tap(key("Shift")); tap(cells().first { it.box.top > top }); settle(60)
                    same(first, cells().first { it.box.top > top }.name, "$code: shift is for one letter")
                }
            }
            page(false); page(true)
            where = "$code symbols"
            set(""); tap(key("Numbers and symbols")); settle(300); screenshot("$code-symbols"); tap(key("Letters"))
            where = "$code password"
            open(input = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD); type("qwerty"); expect("qwerty")
        }
    }

    /** Korean syllables, Telex, the accents that come back, and full stops. */
    private fun composing() {
        for (c in listOf("ko", "vi", "ru", "ar", "hi", "fa")) addList(c)
        fun start(code: String) { where = code; fresh("languages" to "en $code", "language" to code, "auto_correct" to true); open(); settle(900) }
        start("ko")
        type("ㅇㅏㄴㄴㅕㅇㅎㅏㅅㅔㅇㅛ"); expect("안녕하세요")
        tap(key("Delete")); expect("안녕하세ㅇ"); tap(key("Delete")); expect("안녕하세"); tap(key("Delete")); expect("안녕하", "a finished syllable goes whole")
        set(""); type("ㅇㅏㄴ"); tap(space()); type("ㄴㅕ"); expect("안 녀")
        set(""); type("ㅇㅏㄴㄴㅕ"); until("안녕 on the strip") { board() != null }; settle(300); check(cells().any { it.name.startsWith("안녕") }, "안녕 isn't offered: ${cells().take(8).map { it.name }}"); screenshot("ko-typing")
        start("vi")
        type("tieengs vieejt"); expect("tiếng việt"); tap(key("Delete")); expect("tiếng việ")
        set(""); type("nguwowif "); expect("người "); type("dduwowngf"); expect("người đường"); screenshot("vi-typing")
        start("ru")
        type("прмвет "); expect("привет "); tap(key("Delete")); expect("прмвет ")
        set("привет"); tap(space()); tap(space()); expect("привет. ")
        set(""); type("спа"); settle(300); check(cells().any { it.name == "спасибо" }, "спасибо isn't offered"); screenshot("ru-typing")
        start("ar")
        type("انا "); expect("أنا "); tap(key("،")); expect("أنا ،")
        start("hi")
        type("नम"); tap(key("।")); expect("नम।")
        set(""); type("कि"); tap(key("Delete")); expect("क")
        set("नमस्"); type("त"); settle(300); check(cells().any { it.name == "नमस्ते" }, "नमस्ते isn't offered: ${cells().take(8).map { it.name }}"); screenshot("hi-typing")
        start("fa")
        set(""); type("میخوا"); settle(300); check(cells().any { '\u200C' in it.name }, "No half space word: ${cells().take(8).map { it.name }}"); screenshot("fa-typing")
    }

    /** Slips in other languages are fixed from the first word on, Delete undoes one for good, and a doubtful word is only offered. */
    private fun autocorrect() {
        for ((code, typed, fixed) in listOf(
            Triple("es", "holaa porqeu manana ", "hola porque mañana "), Triple("pt-BR", "obrigaod voce tambme ", "obrigado você também "),
            Triple("ru", "привте спосиба ", "привет спасибо "), Triple("de", "dankee muter ", "danke Mutter ")
        )) {
            where = code; addList(code); fresh("languages" to "en $code", "language" to code, "auto_correct" to true); open(); settle(900)
            type(typed); expect(fixed); screenshot("$code-fixed")
            val last = typed.trim().substringAfterLast(' ')
            val undone = fixed.trim().substringBeforeLast(' ') + " $last "
            tap(key("Delete")); expect(undone, "Undo"); type("$last "); expect("$undone$last ", "Undone once, left alone")
        }
        where = "de doubtful"; set(""); type("kindr"); settle(300)
        check(cells().any { it.name == "Kinder" }, "Kinder isn't offered: ${cells().take(8).map { it.name }}")
        tap(space()); expect("kindr ")
    }

    /** Holding a key offers its other characters. */
    private fun holding() {
        open()
        for ((k, want) in listOf("q" to "1", "p" to "0", "g" to "g", "m" to "m", "." to "?")) { set(""); where = "hold $k"; tap(key(k), 700); expect(want) }
        // Slide to the second choice
        set(""); val dot = key("."); val step = -42f * app.resources.displayMetrics.density
        drag(dot.x, dot.y, dot.x + step, dot.y, holdFirst = 600); expect("!")
        for ((k, check) in listOf<Pair<String, () -> Boolean>>("a" to { act.chat.selectionEnd - act.chat.selectionStart == 5 })) { set("hello"); tap(key(k), 700); until("hold $k", ok = check) }
        set("hello"); tap(key("Delete"), 900); check(text().length < 4, "Holding delete repeats: ${text()}")
        tap(key("Numbers and symbols"), 700); until("tools from holding ?123") { drawer() != null }; closePanel()
        // Hold space, slide to the next language
        val bar = space(); drag(bar.x, bar.y, bar.x + 50 * app.resources.displayMetrics.density, bar.y, holdFirst = 700)
        until("Banglish") { sp.getString("language", "") == "banglish" }
    }

    private fun gestures() {
        open()
        set("one two three"); val bar = space(); drag(bar.x, bar.y, bar.x - bar.box.width() * 0.4f, bar.y)
        until("the cursor to move") { act.chat.selectionStart < 13 }; same("one two three", text())
        set("one two three"); val del = key("Delete"); drag(del.x, del.y, del.x - 60 * app.resources.displayMetrics.density, del.y); settle()
        check(text().length in 1..12 && "one two three".startsWith(text()), "Slide on delete: ${text()}")
        set(""); val path = "hello".map { key("$it") }
        send(MotionEvent.ACTION_DOWN, Triple(0, path[0].x, path[0].y))
        for ((a, b) in path.zipWithNext()) for (i in 1..10) { send(MotionEvent.ACTION_MOVE, Triple(0, a.x + (b.x - a.x) * i / 10, a.y + (b.y - a.y) * i / 10)); SystemClock.sleep(6) }
        send(MotionEvent.ACTION_UP, Triple(0, path.last().x, path.last().y)); expect("hello ", "Swipe typing")
    }

    /** Every tool, from the toolbar and from the Tools panel. */
    private fun everyTool() {
        val ids = KeyoraIcons.PINNABLE_TOOLS.map { it.id to it.label }
        same(18, ids.size, "tools")
        for (viaPanel in listOf(false, true)) for ((id, label) in ids) {
            where = "$id ${if (viaPanel) "in the panel" else "on the bar"}"
            // From the panel the tool must be off the bar, and the other way round
            fresh("smartbar_pinned" to if (viaPanel) "tools" else "tools,$id"); open()
            set("hello world"); type("x"); expect("hello worldx")
            val before = main { Triple(board()!!.width, board()!!.height, sp.all.toMap()) }
            if (viaPanel) { tap(strip("All tools")); press(label) } else tap(cells()[1])
            settle(250)
            fun flips(key: String, default: Boolean) = until("$key to change") { sp.getBoolean(key, default) != ((before.third[key] as Boolean?) ?: default) }
            when (id) {
                "vault" -> { until("Clipboard") { drawer() != null }; check("Search clipboard" in panel(), "${panel()}") }
                "voice" -> until("voice to answer") { TestGameActivity.current?.hasWindowFocus() == false || cells0().any { "Stop and keep" in it || "speech" in it || "Voice" in it || "hear" in it } }
                "avro" -> until("the next language") { sp.getString("language", "") == "banglish" }
                "switch_kb" -> { until("Android's picker") { !act.hasWindowFocus() || true }; shell("input keyevent 4") }
                "ctrl" -> { tap(key("a")); until("select all") { act.chat.selectionEnd - act.chat.selectionStart == 12 } }
                "edit_pad" -> { until("Edit") { drawer() != null }; check("Select all" in panel(), "${panel()}") }
                "ai" -> { until("AI") { drawer() != null }; check("Add API key" in panel(), "${panel()}") }
                "emoji" -> { until("Emoji") { drawer() != null }; check("Search emoji" in panel(), "${panel()}") }
                "num_row" -> { flips("show_num_row", false); if (viaPanel) closePanel(); check(cells().count { it.name == "1" } > 0, "No number row") }
                "adjust" -> { check(has("Drag to resize: top"), "No resize frame"); tap(key("Done")); settle(); check(!has("Drag to resize: top"), "Done didn't close it") }
                "one_hand" -> { check(has("Full width keyboard"), "Not one-handed"); tap(key("Full width keyboard")); settle(); check(!has("Full width keyboard"), "Not full width again") }
                "float" -> { until("a narrower keyboard") { board()!!.width < before.first }; tap(key("Dock the keyboard at the bottom")); until("docked again") { board()!!.width == before.first } }
                "game" -> until("Game mode") { app.packageName in sp.getStringSet("game_apps", null).orEmpty() }
                "theme" -> until("another theme") { sp.getString("theme_id", "") != "day" }
                "hints" -> flips("show_hints", true)
                "undo" -> { }
                "incog" -> flips("incognito", false)
                "settings" -> { until("Settings") { TestGameActivity.current?.hasWindowFocus() != true }; settle(500); shell("input keyevent 4"); settle(300) }
                else -> error("Untested tool $id")
            }
        }
        where = "undo brings back deleted text"
        fresh("smartbar_pinned" to "tools,undo"); open(); set("hello world"); tap(key("Delete")); tap(key("Delete")); expect("hello wor"); tap(cells()[1]); expect("hello world")
    }
    private fun cells0() = board()?.let { v -> (0..12).map { v.accessibilityNodeProvider.createAccessibilityNodeInfo(it)?.contentDescription.toString() } }.orEmpty()

    /** Every button of the Edit panel, with Select on and off. */
    private fun editPanel() {
        fresh("smartbar_pinned" to "tools,edit_pad"); open()
        fun on(start: String, from: Int, to: Int = from, button: String, want: String, s: Int, e: Int = s) {
            where = button
            set(start, from, to); if (main { drawer() } == null) tap(cells()[1])
            press(button)
            until("$button: wanted <$want> $s..$e, got <${text()}> ${main { act.chat.selectionStart }}..${main { act.chat.selectionEnd }}", 2500) {
                act.chat.text.toString() == want && act.chat.selectionStart == s && act.chat.selectionEnd == e }
        }
        val t = "one two three"
        on(t, 13, button = "Select all", want = t, s = 0, e = 13)
        on(t, 0, 4, "Cut", "two three", 0)
        on("", 0, button = "Paste", want = "one ", s = 4)
        on(t, 4, 7, "Copy", t, 4, 7)
        on("a ", 2, button = "Paste", want = "a two", s = 5)
        on(t, 5, button = "Line start", want = t, s = 0)
        on(t, 5, button = "Line end", want = t, s = 13)
        on(t, 5, button = "Left", want = t, s = 4)
        on(t, 5, button = "Right", want = t, s = 6)
        on(t, 13, button = "Word left", want = t, s = 8)
        on(t, 0, button = "Word right", want = t, s = 3)
        on(t, 13, button = "Delete", want = "one two thre", s = 12)
        on("up\ndown", 7, button = "Delete line", want = "up\n", s = 3)
        press("Undo"); expect("up\ndown", "Undo of Delete line")
        press("Redo"); expect("up\n", "Redo of Delete line")

        where = "undo further back"
        set(""); closePanel(); type("one"); tap(strip("All tools")); press("Edit"); press("Delete"); press("Delete"); expect("o")
        press("Undo"); expect("one"); press("Undo"); expect("", "Second undo"); press("Undo"); expect("", "Nothing left to undo")
        press("Redo"); expect("one", "Redo"); press("Redo"); expect("o", "Second redo")
        where = "undo of cut"
        set(t, 0, 4); press("Cut"); expect("two three"); press("Undo"); expect(t, "Undo of Cut")

        fun selected(a: Int, b: Int) = until("$where: wanted $a..$b selected, got ${main { act.chat.selectionStart }}..${main { act.chat.selectionEnd }}", 2500) {
            minOf(act.chat.selectionStart, act.chat.selectionEnd) == a && maxOf(act.chat.selectionStart, act.chat.selectionEnd) == b }
        where = "Select and the arrows"
        set(t, 4); press("Select"); press("Right"); press("Right"); selected(4, 6)
        press("Left"); press("Left"); press("Left"); selected(3, 4)
        press("Word left"); selected(0, 4); press("Word right"); press("Word right"); selected(4, 7); press("Line end"); selected(4, 13); press("Line start"); selected(0, 4)
        press("Cut"); expect("two three"); set(t, 4); press("Right"); selected(5, 5)
        where = "Select off lets go"
        set(t, 4, 7); press("Right"); selected(7, 7); set(t, 4, 7); press("Left"); selected(4, 4)
        where = "holding"
        set(t, 5); holdButton("Select", 700); selected(4, 7); press("Right"); selected(4, 8); press("Select")
        set(t, 13); holdButton("Left", 900); until("the cursor to run left") { act.chat.selectionStart < 10 }
        set(t, 13); holdButton("Delete", 900); check(text().length < 10, "Holding Delete: ${text()}")
        where = "up and down"
        main { act.chat.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE }; settle(400)
        if (main { drawer() } == null) tap(cells()[1])
        set("abc\ndef\nghi", 5); press("Up"); selected(1, 1); press("Down"); press("Down"); selected(9, 9)
        press("Select"); press("Up"); selected(5, 9); press("Up"); press("Up"); selected(0, 9); press("Up"); press("Up"); check(main { act.chat.hasFocus() }, "Up left the text box")
        press("Select")
        press("Clipboard"); check("Search clipboard" in panel(), "Clipboard from Edit: ${panel()}"); closePanel()
    }

    /** Tools dragged around their pages, onto the bar and off it. */
    private fun arrangeTools() {
        fun middle(name: String) = main { buttons(drawer()!!).first { name(it).startsWith(name) }.let { v -> val at = IntArray(2).also(v::getLocationOnScreen); at[0] + v.width / 2f to at[1] + v.height / 2f } }
        fun carry(from: String, to: Pair<Float, Float>) { val (x, y) = middle(from); drag(x, y, to.first, to.second, holdFirst = 600); settle(400) }
        fun order() = sp.getString("tool_order", "")!!.split(',') - sp.getString("smartbar_pinned", "")!!.split(',').toSet()
        fresh("smartbar_pinned" to "tools,vault,avro"); open()
        tap(strip("All tools")); press("Customize the bar"); settle(400)
        where = "within the list"; carry("Edit", middle("Voice")); same("edit_pad", order()[0]); same("voice", order()[1])
        where = "with Undo"; carry("Clipboard", middle("Voice")); same(listOf("edit_pad", "vault", "voice"), order().take(3)); same("tools,avro", sp.getString("smartbar_pinned", ""))
        press("Undo"); same("tools,vault,avro", sp.getString("smartbar_pinned", "")); same(listOf("edit_pad", "voice"), order().take(2))
        where = "onto the bar"; carry("Voice", middle("Language")); check("voice" in sp.getString("smartbar_pinned", "")!!.split(','), "${sp.getString("smartbar_pinned", "")}")
        where = "down to the next page"
        val (x, y) = middle("Edit"); val low = main { val at = IntArray(2).also(drawer()!!::getLocationOnScreen); at[1] + drawer()!!.height - drawer()!!.paddingBottom - 20f }
        send(MotionEvent.ACTION_DOWN, Triple(0, x, y)); SystemClock.sleep(600)
        for (i in 1..12) { send(MotionEvent.ACTION_MOVE, Triple(0, x, y + (low - y) * i / 12)); SystemClock.sleep(8) }
        SystemClock.sleep(1200); send(MotionEvent.ACTION_UP, Triple(0, x, low)); settle(400)
        check(order().indexOf("edit_pad") >= 8, "Still on page 1: ${order()}")
        where = "kept"; press("Done"); closePanel(); tap(strip("All tools")); settle()
        same(order().map { id -> KeyoraIcons.PINNABLE_TOOLS.first { it.id == id }.label }, panel().filter { n -> KeyoraIcons.PINNABLE_TOOLS.any { it.label == n && it.id in order() } })
    }

    private fun emojiAndClipboard() {
        fresh("smartbar_pinned" to "tools,emoji,vault"); open()
        tap(key("Emoji")); until("emoji", 8000) { drawer() != null && act.chat.isShown }
        until("the emoji to load", 10000) { drawer()?.let { d -> buttons(d).any { v -> (v as? TextView)?.text?.any(Char::isSurrogate) == true } } == true }
        press(main { buttons(drawer()!!).first { v -> (v as? TextView)?.text?.any(Char::isSurrogate) == true }.let(::name) })
        check(text().isNotEmpty(), "Tapping an emoji typed nothing")
        press("symbols"); set(""); press("→"); expect("→"); press("kaomoji"); set(""); press("(T_T)"); expect("(T_T)")
        press("Delete"); expect("(T_T"); press("emoji"); press("Search emoji"); type("dog")
        check(cells().any { it.name.any(Char::isSurrogate) }, "No emoji found for dog"); set("")
        tap(cells().first { it.name.any(Char::isSurrogate) }); settle(); check(text().isNotEmpty(), "Search result typed nothing"); tap(strip("Close search")); settle()
        set(""); type("copied words"); where = "clipboard"
        main { clipboard().setPrimaryClip(android.content.ClipData.newPlainText(null, "copied words")) }; settle(500)
        set(""); tap(cells().first { it.name == "Clipboard" }); press("Paste copied words"); expect("copied words")
    }

    /** What a stranger with the locked phone, a password box and another app's link must not get. */
    private fun privacy() {
        fun refused(tool: String, why: String) { tap(strip(tool)); settle(300); check(main { drawer() } == null, "$tool opened"); check(cells().any { it.name.startsWith(why) }, "Not told why: ${cells().take(8).map { it.name }}") }
        where = "links"
        val own = File(app.filesDir, "own.png").apply { outputStream().use { android.graphics.Bitmap.createBitmap(8, 8, android.graphics.Bitmap.Config.ARGB_8888).compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
        val images = com.keyora.ime.data.ClipImages(app)
        check(images.import(android.net.Uri.fromFile(own), "image/png") == null, "Took a file of ours from a link")
        val shared = File(app.filesDir, "clips/own.png").also { own.copyTo(it, overwrite = true); own.delete() }
        val kept = images.import(images.shareUri(shared), "image/png"); shared.delete()
        check(kept != null, "Refused a content link"); kept!!.file.delete()

        where = "password box"
        fresh("clip_on_strip" to true); open(input = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        refused("Quiet AI", "Quiet AI is off")

        where = "unlocked"
        open(); main { clipboard().setPrimaryClip(android.content.ClipData.newPlainText(null, "garden party")) }; settle(600)
        check(cells().any { "garden party" in it.name }, "The strip doesn't offer the copy"); type("x"); set("")
        tap(strip("Clipboard")); until("the clipboard") { drawer() != null }; settle(300); check("Paste garden party" in panel(), "${panel()}"); closePanel()
        main { clipboard().setPrimaryClip(android.content.ClipData.newPlainText(null, "garden party 2")) }; settle(600)

        where = "locked"
        val guard = app.getSystemService(android.app.KeyguardManager::class.java)
        try {
            shell("locksettings set-password 1234a"); shell("input keyevent 223"); settle(1000); shell("input keyevent 224")
            until("the lock", 8000) { guard.isDeviceLocked }
            open(overLock = true); check(guard.isDeviceLocked, "It unlocked itself")
            check(cells().none { "garden" in it.name }, "The strip shows the copy")
            refused("Clipboard", "Unlock your phone"); settle(4600); refused("Quiet AI", "Unlock your phone"); settle(4600)
            tap(strip("Text editing")); press("Paste"); settle(300); expect("", "Pasted while locked"); closePanel(); settle(4600)
            type("hel"); settle(400); expect("hel", "Typing while locked"); check(cells().none { it.name.startsWith("hel") }, "Suggestions while locked")
        } finally {
            shell("locksettings clear --old 1234a"); shell("wm dismiss-keyguard"); settle(800)
        }
        check(!guard.isDeviceLocked, "Still locked")
    }

    /** Autocorrect, suggestions, Banglish, sums, double space and Undo of a correction. */
    private fun typingHelp() {
        fresh("auto_correct" to true, "auto_capitals" to true); open(); settle(1500)
        tap(key("I")); type(" am in teh house"); expect("I am in the house", "Autocorrect")
        set("");  tap(key("H")); type("ello  "); expect("Hello. ", "Double space")
        fresh(); open(); set(""); type("hel"); settle(300)
        val word = cells().first { it.name.startsWith("hel") && it.name.length > 3 }
        tap(word); expect("${word.name} ", "Suggestion")
        set(""); tap(key("Numbers and symbols")); for (c in "12+3") tap(key("$c")); tap(key("More symbols")); tap(key("=")); settle(300)
        tap(strip("Insert 15")); settle(); check(text().trim().endsWith("15"), "Sum: ${text()}")
        fresh("language" to "banglish"); open(); settle(1200)
        type("ami "); expect("আমি ", "Banglish"); type("tumi"); expect("আমি তুমি"); tap(key("Delete")); tap(key("Delete")); tap(key("Delete")); tap(key("Delete")); expect("আমি ", "Delete while composing")
        type("bhalo achi "); expect("আমি ভালো আছি ")
    }

    /** Sideways: everything on screen, the app visible, big enough keys, in every layout. */
    private fun sideways() {
        for (mode in KeyoraPrefs.LAYOUTS) {
            where = mode
            fresh("kb_mode_land" to mode, "show_app_behind" to true); open(sideways = true)
            val screen = main { act.window.decorView.let { it.width to it.height } }
            val all = cells()
            val at = main { IntArray(2).also(board()!!::getLocationOnScreen) }
            check(all.all { at[0] + it.box.left >= 0 && at[0] + it.box.right <= screen.first && at[1] + it.box.bottom <= screen.second }, "Keys off the screen")
            check(at[1] > screen.second * 0.25f || mode == "float", "The keyboard covers the app: it starts at ${at[1]} of ${screen.second}")
            type("hello side"); expect("hello side")
            tap(strip("All tools")); until("tools") { drawer() != null }; closePanel()
            tap(key("Emoji")); until("emoji") { drawer() != null }; closePanel()
        }
        where = "turning the phone while typing"
        fresh("show_app_behind" to true); open()
        repeat(6) { i ->
            type("ab")
            main { act.requestedOrientation = if (i % 2 == 0) 0 else 1 }
            until("the turn", 8000) { (board()?.let { b -> b.isShown && b.width > 0 && b.resources.configuration.let { it.screenWidthDp > it.screenHeightDp } } == true) == (i % 2 == 0) && (act.window.decorView.width > act.window.decorView.height) == (i % 2 == 0) }
            settle(600)
        }
        expect("ab".repeat(6))
    }

    /** Chatting in a game: the game stays playable around the keyboard, even with a thumb held on it. */
    private fun game() {
        for (side in listOf(true, false)) {
            where = "sideways=$side"
            fresh("game_apps" to setOf(app.packageName)); val a = open(side)
            check(main { board()!!.width < a.window.decorView.width }, "In a game the keyboard should float")
            // Quick chat: one tap, then Send
            tap(strip("gg")); expect("gg "); tap(key("Send")); until("the message to go") { a.sent.lastOrNull()?.trim() == "gg" }
            until("quick chat again") { "gg" in cells0() }
            tap(strip("push")); check(text().isNotEmpty(), "Quick chat typed nothing"); set("")
            // The phrases that don't fit are behind the arrow, and it comes round again
            settle(300); val seen = HashSet<String>()
            repeat(4) { seen += cells().filter { it.box.top < strip("All tools").box.bottom }.map { it.name }; tap(strip("More phrases")); settle(200) }
            check(seen.containsAll(KeyoraPrefs(app).gamePhrases), "Not every phrase can be reached: $seen")
            type("need heal"); expect("need heal"); tap(key("Send")); until("the typed message") { a.sent.last() == "need heal" }
            // The game under and around the keyboard
            val at = main { IntArray(2).also(board()!!::getLocationOnScreen) }
            val size = main { a.window.decorView.let { it.width to it.height } }
            val out = if (side) 60f to size.second * 0.6f else size.first * 0.5f to at[1] - 120f
            val touches = a.gameTouches
            repeat(5) { tap(out.first, out.second) }
            until("the game to get the taps") { a.gameTouches == touches + 5 }
            check(main { board()?.isShown == true }, "Playing closed the keyboard")
            // A thumb stays on the joystick while the other types
            val h = key("h"); val i = key("i")
            send(MotionEvent.ACTION_DOWN, Triple(0, out.first, out.second))
            for (k in listOf(h, i)) {
                send(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), Triple(0, out.first, out.second), Triple(1, k.x, k.y))
                check(main { a.gameHeld }, "Typing let go of the joystick")
                send(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), Triple(0, out.first, out.second), Triple(1, k.x, k.y))
            }
            check(main { a.gameHeld }, "Typing let go of the joystick")
            send(MotionEvent.ACTION_UP, Triple(0, out.first, out.second)); expect("hi", "Typing with a thumb on the game")
            // Out of the way: drag it by its bar, then type again
            val grip = cells().first { it.name.startsWith("Drag to move the keyboard. Double") }
            drag(grip.x, grip.y, grip.x - 200, grip.y - 150); settle(300)
            val moved = main { IntArray(2).also(board()!!::getLocationOnScreen) }
            check(moved[1] < at[1] - 40, "The keyboard didn't move: ${at.toList()} to ${moved.toList()}")
            set(""); type("gl"); expect("gl")
        }
    }

    /** Two thumbs, each landing before the other lifts, as fast as touches can be sent. */
    private fun fastThumbs() {
        for (side in listOf(false, true)) for (lang in listOf("en", "banglish")) {
            where = "$lang sideways=$side"
            fresh("language" to lang, "word_suggestions" to true, "show_app_behind" to true); open(side); settle(900)
            val now = cells().associateBy { it.name }
            val line = "thequickbrownfoxjumpsoverthelazydog".repeat(if (lang == "en") 8 else 1)
            val began = SystemClock.uptimeMillis()
            for (p in line.chunked(2)) {
                val a = now.getValue(p.take(1)); val b = now.getValue(p.takeLast(1))
                if (p.length == 1 || a === b) { p.forEach { tap(now.getValue("$it")) }; continue }
                send(MotionEvent.ACTION_DOWN, Triple(0, a.x, a.y))
                send(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), Triple(0, a.x, a.y), Triple(1, b.x, b.y))
                send(MotionEvent.ACTION_POINTER_UP, Triple(0, a.x, a.y), Triple(1, b.x, b.y))
                send(MotionEvent.ACTION_UP, Triple(1, b.x, b.y))
            }
            say("     $where: ${line.length} letters, ${(SystemClock.uptimeMillis() - began) / line.length} ms each")
            settle(300)
            if (lang == "en") expect(line) else check(text().isNotEmpty() && text().none { it in 'a'..'z' }, "Banglish: ${text()}")
        }
    }

    /** Careless touches in every layout, [steps] in each (`-e steps 220` takes eight minutes); afterwards the keyboard must still type. */
    private fun monkey() {
        val seed = 20261231
        var worst = 0L
        for ((n, mode) in (KeyoraPrefs.LAYOUTS + "game").withIndex()) for (side in listOf(false, true)) {
            where = "seed $seed $mode sideways=$side"
            val r = Random(seed + n * 2 + if (side) 1 else 0)
            val s = if (side) "_land" else ""
            fresh("kb_mode$s" to mode, "auto_correct" to true, "clip_on_strip" to true, "show_app_behind" to true, *(if (mode == "game") arrayOf("game_apps" to setOf<String>(app.packageName)) else emptyArray()))
            open(side)
            repeat(steps) { step ->
                if (TestGameActivity.current?.let { main { it.hasWindowFocus() } } != true || main { board() } == null) {
                    // It pressed Settings, the picker or Voice: come back as a person would
                    shell("input keyevent 4"); shell("ime set $IME"); settle(300)
                    if (TestGameActivity.current?.let { main { it.hasWindowFocus() } } != true || main { board() } == null) open(side)
                }
                val (x0, y0, w, h) = main { board()!!.let { b -> IntArray(2).also(b::getLocationOnScreen).let { listOf(it[0], it[1], b.width, b.height) } } }
                fun x() = x0 + r.nextFloat() * w
                fun y() = y0 + r.nextFloat() * h * 0.93f
                when (r.nextInt(10)) {
                    in 0..5 -> tap(x(), y())
                    6 -> tap(x(), y(), r.nextLong(250, 700))
                    7 -> drag(x(), y(), x(), y(), 5)
                    8 -> { val a = x() to y(); val b = x() to y()
                        send(MotionEvent.ACTION_DOWN, Triple(0, a.first, a.second))
                        send(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), Triple(0, a.first, a.second), Triple(1, b.first, b.second))
                        send(MotionEvent.ACTION_MOVE, Triple(0, x(), y()), Triple(1, x(), y()))
                        send(MotionEvent.ACTION_CANCEL, Triple(0, a.first, a.second), Triple(1, b.first, b.second)) }
                    else -> if (step % 5 == 0) main { TestGameActivity.current?.chat?.setText(if (r.nextBoolean()) "" else "ক্ষ😀 hello@") }
                }
                val t = SystemClock.uptimeMillis(); main { }; worst = maxOf(worst, SystemClock.uptimeMillis() - t)
            }
            // Whatever it changed, a new text box must type again
            sp.edit().putString("language", "en").putBoolean("auto_correct", false).putBoolean("auto_capitals", false).commit()
            // The last touch may have hit the phone's own keyboard switch
            val now = android.provider.Settings.Secure.getString(app.contentResolver, "default_input_method")
            if (now != IME) say("     $where ended on $now")
            shell("input keyevent 4"); shell("ime set $IME"); settle(300)
            open(side); set(""); type("still ok"); expect("still ok")
        }
        say("     longest wait for the keyboard: $worst ms")
        check(worst < 1000, "The keyboard froze for $worst ms")
    }

    /** Open and close 60 times; memory must not keep growing. */
    private fun openAndClose() {
        open()
        fun used(): Long { repeat(3) { Runtime.getRuntime().gc(); System.runFinalization(); SystemClock.sleep(80) }; return Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() } / 1024 }
        repeat(10) { open(it % 2 == 0) }
        val before = used()
        repeat(50) { open(it % 2 == 0); if (it % 5 == 0) type("abc") }
        val after = used()
        say("     $before KB, then $after KB after 50 more")
        check(after - before < 12_000, "Memory grew from $before to $after KB")
    }

    companion object {
        const val IME = "com.keyora.ime/.KeyoraImeService"
        private val TESTS: List<Pair<String, DeviceTests.() -> Unit>> = listOf(
            "everyKey" to { everyKey() }, "holding" to { holding() }, "gestures" to { gestures() }, "everyTool" to { everyTool() }, "editPanel" to { editPanel() }, "arrangeTools" to { arrangeTools() }, "privacy" to { privacy() },
            "emojiAndClipboard" to { emojiAndClipboard() }, "typingHelp" to { typingHelp() }, "sideways" to { sideways() }, "game" to { game() },
            "fastThumbs" to { fastThumbs() }, "monkey" to { monkey() }, "openAndClose" to { openAndClose() }, "picture" to { picture() },
            "cyrillic" to { scripts("ru", "uk") }, "indic" to { scripts("hi", "mr", "ta", "te") }, "arabic" to { scripts("ar", "ur", "fa") }, "korean" to { scripts("ko") }, "composing" to { composing() }, "autocorrect" to { autocorrect() }
        )
    }
}
