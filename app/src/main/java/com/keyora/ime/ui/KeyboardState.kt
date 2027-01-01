package com.keyora.ime.ui

import android.content.Context
import com.keyora.ime.features.Language
import com.keyora.ime.features.Languages
import com.keyora.ime.theme.KeyoraPrefs
import com.keyora.ime.theme.KeyoraTheme
import com.keyora.ime.ui.KeyTables.BANGLA_NUMBERS
import com.keyora.ime.ui.KeyTables.NUMBERS
import com.keyora.ime.ui.KeyTables.PERSIAN_NUMBERS

/** What the keyboard is showing now, and the sizes that follow from it and the settings. */
internal class KeyboardState(val context: Context, val prefs: KeyoraPrefs, val preview: Boolean, val sample: KeyoraTheme?) {
    private val resources get() = context.resources
    var width = 0
    var height = 0
    val density = resources.displayMetrics.density
    fun dp(v: Float): Float = v * density

    var theme = sample ?: prefs.theme
    var shiftState = 0 // 0=off, 1=one, 2=caps
    var symPage = 0    // 0=alpha, 1=sym1, 2=sym2, 3=number pad
    var ctrlActive = false
    var strip: Strip = Strip.Tools
    /** The first of the quick chat phrases on the strip, when they don't all fit. */
    var wordsFrom = 0
    /** While true the strip holds the position and size buttons, above live keys. */
    var adjusting = false
    /** A finger moving or pinching the keyboard while adjusting; null otherwise. */
    var boxDrag: BoxDrag? = null
    var enterLabel = "Return"
    var commaKey = ","
    var numeric = false
    /** Passwords and email addresses are in Latin letters whatever the language. */
    var latinOnly = false
    var navBarInsetPx = 0
    /** A hidden toolbar brought back with its handle; it hides again when the keyboard closes. */
    var barPeek = false

    val floating: Boolean get() = !preview && sample == null && prefs.layoutMode == KeyoraPrefs.FLOAT
    // Sideways there is little height to spare, so the keyboard can't be lifted far
    val maxLiftDp: Float get() = minOf(KeyoraPrefs.MAX_LIFT_DP, resources.configuration.screenHeightDp * 0.25f)
    val liftPx: Int
        get() = if (preview || sample != null || floating) 0 else dp(minOf(prefs.bottomLiftDp, maxLiftDp)).toInt()
    /** Space kept free below the last row for the system gesture bar. */
    val bottomClearPx: Int
        get() = if (floating) dp(FLOAT_BAR_DP).toInt() else (if (preview) dp(4f).toInt() else if (navBarInsetPx > 0) navBarInsetPx else dp(38f).toInt()) + liftPx
    /** The strip stays away while the toolbar is hidden, except when it has something that needs an answer. */
    val stripShown: Boolean
        get() = prefs.barMode != 2 || barPeek || adjusting || strip.let { it is Strip.Search || it is Strip.Voice || it is Strip.Notice }
    val stripH: Float get() = dp(if (stripShown) 46f else BAR_HANDLE_DP)
    val rowGap: Float get() = dp(prefs.keyGapDp + 3.5f)
    /** The chosen key height, reduced on short (sideways) screens so the text box stays visible. */
    val keyHeightDp: Float get() = minOf(prefs.keyHeightDp, tallestKeyDp)
    val tallestKeyDp: Float
        get() {
            val roomDp = (resources.configuration.screenHeightDp * 0.7f) - (stripH + keyRows * rowGap + dp(12f) + bottomClearPx) / density
            return maxOf(roomDp / keyRows, 28f)
        }
    val keyRows: Int get() = if (prefs.showNumberRow) 5 else 4
    val keyGap: Float get() = dp(prefs.keyGapDp)
    val padX = dp(5f)
    /** Bangla letters on the keys (Probhat) rather than Latin ones. */
    val banglaKeys: Boolean get() = prefs.probhat && !numeric && !latinOnly
    val avroKeys: Boolean get() = prefs.avro && !numeric && !latinOnly
    val digits: List<String> get() = if (banglaKeys || avroKeys) BANGLA_NUMBERS else if (script?.code == "fa") PERSIAN_NUMBERS else NUMBERS
    /** The language whose own letters are on the keys; null with Latin or Bangla ones. */
    val script: Language? get() = language?.takeIf { !it.latin && !numeric && !latinOnly }
    /** Shift gives other letters rather than capitals. */
    val twoLayers: Boolean get() = banglaKeys || script?.cased == false
    val layoutName: String get() = if (banglaKeys) prefs.banglaLayout else if (script == null && language?.latin == false) "qwerty" else prefs.layoutOf(language)
    val language: Language? get() = Languages.of(context, prefs.language)
    /** The language, or null in English with only the built-in ones: a theme may draw its face on the space bar then. */
    val languageName: String?
        get() = if (prefs.language != "en" || prefs.languages.any { Languages.of(context, it) != null }) Languages.name(context, prefs.language) else null
    /** Split was picked and the screen has room for two halves. */
    val splitNow: Boolean
        get() = sample == null && prefs.layoutMode == KeyoraPrefs.SPLIT && (resources.configuration.screenWidthDp >= SPLIT_MIN_DP || (preview && prefs.landscape))

    companion object {
        const val NUMPAD = 3
        /** Screens at least this wide (dp) can split the keyboard: any phone held sideways. */
        const val SPLIT_MIN_DP = 480
        /** The bar under a floating keyboard. */
        const val FLOAT_BAR_DP = 34f
        const val BAR_HANDLE_DP = 20f
    }
}
