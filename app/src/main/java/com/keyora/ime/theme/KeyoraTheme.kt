package com.keyora.ime.theme

import com.keyora.ime.features.Language
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import androidx.core.graphics.ColorUtils
import com.keyora.ime.features.KeyFeedback

data class KeyoraTheme(
    val id: String,
    val name: String,
    val bg: Int,
    val keyBg: Int,
    val keyFnBg: Int,
    val keyText: Int,
    val keySub: Int,
    val keyShadow: Int,
    val keyBorder: Int,
    val keyActive: Int,
    val accent: Int,
    val accentFg: Int,
    val divider: Int,
    /** Bottom colour of the background gradient; same as [bg] for a flat background. */
    val bg2: Int = bg,
    /** Hairline highlight along the top edge of keys; transparent for none. */
    val sheen: Int = Color.TRANSPARENT,
    /** Middle colour of a three-colour diagonal background; 0 for a plain top-to-bottom gradient. */
    val bgMid: Int = 0,
    /** Keys lit from above like glass: a lighter top fading into the key colour. */
    val glass: Boolean = false,
    /** A different colour per key, cycled through the keyboard; null for one key colour. */
    val palette: IntArray? = null,
    /** Width of the key outline in dp, drawn in [keyBorder]. */
    val borderDp: Float = 0.8f,
    /** Shift, delete, emoji and the like as circles. */
    val roundFn: Boolean = false,
    /** Drawn decoration by name: a backdrop, corner charms or both; see KeyDecor. */
    val decor: String? = null,
    /** Every few keys get gingham and stripes in the accent colour. */
    val patterned: Boolean = false,
    /** A smiling face on the space bar. */
    val face: Boolean = false,
    /** Bottom lip thickness in dp for a tactile/mechanical keycap feel; 0 for flat keys. */
    val bevelDp: Float = 0f,
    /** Explicit lip colour for [bevelDp]; 0 auto-derives a darker shade of each key's face. */
    val bevelColor: Int = 0,
    /** Fill Shift with the accent colour on one-shot Shift too (not just Caps Lock). */
    val accentShift: Boolean = false,
    /** Hand-drawn dashed outline on keys using [keyBorder]. */
    val dashedBorder: Boolean = false,
    /** Extra-rounded capsule corners for soft, playful keycaps. */
    val pillKeys: Boolean = false,
    /** Width of the sloped sides of a tall keycap in dp; needs [bevelDp]. */
    val sideDp: Float = 0f,
    /** One key colour per row, top to bottom; null for the same in every row. */
    val rows: IntArray? = null,
    /** Shift, 123 and the like on the keyboard itself, when [keyFnBg] is too light for the look; 0 for [keyFnBg]. */
    val capFn: Int = 0,
    /** The plate the keys sit in, behind the keys only; 0 for none. */
    val board: Int = 0,
    /** The space bar in the accent colour. */
    val accentSpace: Boolean = false,
    /** Procedural overlay drawn on each keycap face: "plush", "jelly", "doodle", "crumb" or "cat". */
    val keyTexture: String? = null,
    /** The key sound that suits this theme; offered in the theme picker, never set by itself. */
    val sound: String? = null
) {
    /** Drawn as a lit keycap with walls and a dished top. */
    val keycap: Boolean get() = board != 0

    /** Background colours in order, for gradients drawn anywhere. */
    val bgColors: IntArray get() = if (bgMid != 0) intArrayOf(bg, bgMid, bg2) else intArrayOf(bg, bg2)

    /** Accent for text and icons on [bg]; falls back to the key text colour when the accent is too pale to read. */
    val accentText: Int get() = if (ColorUtils.calculateContrast(accent, bg) >= 3.0) accent else keyText
    val isDark: Boolean by lazy { ColorUtils.calculateLuminance(bg) < 0.3 }

    private val inks = HashMap<Int, Int>()

    /** Letters on a key coloured [face]: [keyText], or white where a row or function key is too dark for it. */
    fun inkOn(face: Int): Int = if (rows == null && capFn == 0) keyText else inks.getOrPut(face) {
        val solid = ColorUtils.setAlphaComponent(face, 255)
        if (ColorUtils.calculateContrast(keyText, solid) >= ColorUtils.calculateContrast(Color.WHITE, solid)) keyText else Color.WHITE
    }

    // IntArray compares by identity; themes compare by id so a re-read theme counts as the same
    override fun equals(other: Any?) = other is KeyoraTheme && other.id == id && other.accent == accent && other.bg == bg && other.keyBg == keyBg
    override fun hashCode() = id.hashCode()
}

/** Figtree, bundled so the keyboard looks the same on every phone. */
object KeyoraType {
    private val cache = HashMap<Int, Typeface>()

    fun of(context: Context, weight: Int = 500): Typeface = cache.getOrPut(weight) {
        Typeface.Builder(context.assets, "figtree.ttf").setFontVariationSettings("'wght' $weight").build() ?: Typeface.DEFAULT
    }
}

object KeyoraThemes {
    // Plain Kotlin rather than Color.parseColor, so unit tests can read the themes
    private fun c(hex: String): Int = hex.drop(1).toLong(16).let { if (hex.length == 7) it or 0xFF000000 else it }.toInt()

    const val AUTO = "auto"

    // Ids stay stable so a saved choice survives renames
    val DAY = KeyoraTheme("keyora-day", "Keyora Day", c("#E3E8E5"), c("#FDFEFD"), c("#C9D3CE"), c("#12211D"), c("#8512211D"), c("#2412211D"), Color.TRANSPARENT, c("#BCC8C2"), c("#F6B02C"), c("#1B1503"), c("#1A12211D"), bg2 = c("#D6DDD9"), sheen = c("#FFFFFFFF"), accentShift = true)
    val NIGHT = KeyoraTheme("keyora-night", "Keyora Night", c("#121C19"), c("#24332E"), c("#192420"), c("#EAF2EE"), c("#8CEAF2EE"), c("#70000000"), Color.TRANSPARENT, c("#3A4D47"), c("#FFBE45"), c("#1B1503"), c("#1AEAF2EE"), bg2 = c("#0B1210"), sheen = c("#14FFFFFF"), accentShift = true)

    val ALL: List<KeyoraTheme> = listOf(
        DAY,
        NIGHT,
        // Light
        KeyoraTheme("ios-light", "Porcelain", c("#DADDE4"), c("#FFFFFF"), c("#B6BCC8"), c("#101521"), c("#5A101521"), c("#40101521"), Color.TRANSPARENT, c("#E1E4EA"), c("#3D6BF5"), c("#FFFFFF"), c("#18101521"), bg2 = c("#CDD1D9"), sheen = c("#FFFFFFFF"), bevelDp = 1.5f, accentShift = true),
        KeyoraTheme("silk-white", "Pearl", c("#F3F1EE"), c("#FFFFFF"), c("#E3DFD9"), c("#1C1A18"), c("#521C1A18"), c("#1A3B2F20"), c("#0F3B2F20"), c("#F1EEEA"), c("#1C1A18"), c("#FFFFFF"), c("#143B2F20"), bg2 = c("#E7E3DD"), bevelDp = 1.5f, accentShift = true),
        KeyoraTheme("warm-linen", "Champagne", c("#EFE6D6"), c("#FFFBF3"), c("#DCCBAE"), c("#2B2216"), c("#5A2B2216"), c("#352B2216"), Color.TRANSPARENT, c("#F1E7D5"), c("#C08E4E"), c("#24180A"), c("#182B2216"), bg2 = c("#E2D3BA"), sheen = c("#FFFFFFFF"), bevelDp = 1.5f, accentShift = true),
        KeyoraTheme("sage-mist", "Eucalyptus", c("#DCE5DE"), c("#F8FBF8"), c("#BCCBC0"), c("#17271E"), c("#5A17271E"), c("#3517271E"), Color.TRANSPARENT, c("#E1EBE3"), c("#2E6B4F"), c("#FFFFFF"), c("#1817271E"), bg2 = c("#CCD8CF"), sheen = c("#FFFFFFFF"), bevelDp = 1.5f, accentShift = true),
        KeyoraTheme("blush-cloud", "Rosé Quartz", c("#F0E2E4"), c("#FFFAFA"), c("#DDC5CA"), c("#30191F"), c("#5A30191F"), c("#3330191F"), Color.TRANSPARENT, c("#F4E6E9"), c("#B05570"), c("#FFFFFF"), c("#1830191F"), bg2 = c("#E4D0D6"), sheen = c("#FFFFFFFF"), bevelDp = 1.5f, accentShift = true),
        KeyoraTheme("sky-frost", "Glacier", c("#DEE8F0"), c("#F8FBFE"), c("#BCCDDA"), c("#102233"), c("#5A102233"), c("#33102233"), Color.TRANSPARENT, c("#E2ECF4"), c("#2F74B5"), c("#FFFFFF"), c("#18102233"), bg2 = c("#CCDAE6"), sheen = c("#FFFFFFFF"), bevelDp = 1.5f, accentShift = true),
        KeyoraTheme("liquid-glass", "Prism", c("#E4EAFF"), c("#B8FFFFFF"), c("#7AFFFFFF"), c("#141833"), c("#66141833"), Color.TRANSPARENT, c("#99FFFFFF"), c("#F2FFFFFF"), c("#5B5BF0"), c("#FFFFFF"), c("#1A141833"), bg2 = c("#F1E4FA"), sheen = c("#FFFFFFFF")),
        // Dark
        KeyoraTheme("ios-dark", "Graphite", c("#242427"), c("#434347"), c("#2E2E32"), c("#F4F4F6"), c("#66FFFFFF"), c("#80000000"), Color.TRANSPARENT, c("#5C5C61"), c("#5E9BFF"), c("#FFFFFF"), c("#18FFFFFF"), bg2 = c("#18181A"), sheen = c("#1AFFFFFF"), bevelDp = 1.5f, accentShift = true),
        KeyoraTheme("oled-pure", "Void", c("#000000"), c("#121214"), c("#09090B"), c("#F4F4F5"), c("#52FFFFFF"), Color.TRANSPARENT, c("#1CFFFFFF"), c("#232327"), c("#F4F4F5"), c("#09090B"), c("#18FFFFFF")),
        KeyoraTheme("obsidian", "Midnight Ink", c("#0E1426"), c("#1D2540"), c("#151C33"), c("#E8ECFA"), c("#55E8ECFA"), c("#80000000"), Color.TRANSPARENT, c("#2C3758"), c("#7FA4FF"), c("#0A1024"), c("#15FFFFFF"), bg2 = c("#080B17"), sheen = c("#16FFFFFF"), bevelDp = 1.5f, accentShift = true),
        KeyoraTheme("midnight-plum", "Amethyst", c("#1D1429"), c("#2E2240"), c("#231A32"), c("#F3EDFB"), c("#55F3EDFB"), c("#80000000"), Color.TRANSPARENT, c("#40315A"), c("#C6A8FF"), c("#1A0F2B"), c("#15FFFFFF"), bg2 = c("#110B19"), sheen = c("#16FFFFFF"), bevelDp = 1.5f, accentShift = true),
        KeyoraTheme("nord-slate", "Titanium", c("#2C2D31"), c("#47494F"), c("#36383D"), c("#EEEDEA"), c("#5CEEEDEA"), c("#80000000"), Color.TRANSPARENT, c("#5E6068"), c("#D9C3A0"), c("#231B10"), c("#16FFFFFF"), bg2 = c("#1D1E21"), sheen = c("#22FFFFFF"), bevelDp = 1.5f, accentShift = true),
        KeyoraTheme("espresso", "Espresso", c("#211B17"), c("#352C26"), c("#29221D"), c("#F5EDE3"), c("#55F5EDE3"), c("#80000000"), Color.TRANSPARENT, c("#463B33"), c("#E3A869"), c("#22160A"), c("#15FFFFFF"), bg2 = c("#15110E"), sheen = c("#14FFFFFF"), bevelDp = 1.5f, accentShift = true),
        // Glass and expressive
        KeyoraTheme("liquid-glass-2", "Liquid Glass", c("#E4E7ED"), c("#DCFFFFFF"), c("#94FFFFFF"), c("#111318"), c("#66111318"), c("#2010141E"), c("#F0FFFFFF"), c("#FFFFFFFF"), c("#007AFF"), c("#FFFFFF"), c("#16111318"), bg2 = c("#DDE1E8"), sheen = c("#FFFFFFFF"), glass = true, borderDp = 1f, accentShift = true),
        KeyoraTheme("liquid-glass-dark", "Liquid Glass Dark", c("#16171A"), c("#36FFFFFF"), c("#1EFFFFFF"), c("#F5F7FA"), c("#80F5F7FA"), c("#60000000"), c("#38FFFFFF"), c("#54FFFFFF"), c("#0A84FF"), c("#FFFFFF"), c("#1AFFFFFF"), bg2 = c("#111215"), sheen = c("#4DFFFFFF"), glass = true, borderDp = 1f, accentShift = true),
        KeyoraTheme("neon-tokyo", "Neon Tokyo", c("#0A0614"), c("#120B22"), c("#0C0718"), c("#F8E9FF"), c("#80F8E9FF"), Color.TRANSPARENT, c("#80FF2D95"), c("#2A1846"), c("#00F0FF"), c("#001417"), c("#1FFF2D95"), bg2 = c("#050310"), bgMid = c("#140A2A")),
        KeyoraTheme("paper", "Paper", c("#F2EBD9"), c("#FCF8EF"), c("#E3D8C2"), c("#28221B"), c("#8028221B"), c("#2228221B"), c("#3028221B"), c("#EAE0CB"), c("#2B251D"), c("#FCF8EF"), c("#2028221B"), bg2 = c("#EAE1CC"), sheen = c("#A8FFFFFF"), borderDp = 0.9f, decor = "paper", bevelDp = 1.6f, bevelColor = c("#D5C8B0"), accentShift = true, sound = "typewriter"),
        KeyoraTheme("high-contrast", "High Contrast", c("#000000"), c("#000000"), c("#262626"), c("#FFFFFF"), c("#FFFFFF"), Color.TRANSPARENT, c("#FFFFFF"), c("#5A5A5A"), c("#FFE600"), c("#000000"), c("#66FFFFFF"), borderDp = 1.4f, accentShift = true),
        KeyoraTheme("terminal", "Terminal", c("#050805"), c("#0B140B"), c("#081008"), c("#39FF7A"), c("#6639FF7A"), Color.TRANSPARENT, c("#3339FF7A"), c("#143214"), c("#39FF7A"), c("#021006"), c("#1A39FF7A"), sound = "mechanical"),
        // From Bangladesh
        KeyoraTheme("shapla", "Shapla", c("#FBE9EF"), c("#FFFDFE"), c("#EBC4D1"), c("#3A1424"), c("#5A3A1424"), c("#2E3A1424"), Color.TRANSPARENT, c("#F5DCE5"), c("#2E7D4F"), c("#FFFFFF"), c("#183A1424"), bg2 = c("#F3D3DE"), sheen = c("#FFFFFFFF"), bevelDp = 1.5f, accentShift = true),
        KeyoraTheme("padma", "Padma", c("#0E3B4A"), c("#1B5163"), c("#134352"), c("#E6F6F8"), c("#66E6F6F8"), c("#70000000"), Color.TRANSPARENT, c("#2A6A7E"), c("#F4C95D"), c("#2A1E00"), c("#18FFFFFF"), bg2 = c("#072530"), sheen = c("#1AFFFFFF"), bevelDp = 1.5f, accentShift = true, sound = "drop"),
        KeyoraTheme("krishnachura", "Krishnachura", c("#3A0F0A"), c("#5A1E14"), c("#451710"), c("#FFEDE6"), c("#66FFEDE6"), c("#70000000"), Color.TRANSPARENT, c("#7A2C1E"), c("#FF5A36"), c("#FFFFFF"), c("#18FFFFFF"), bg2 = c("#1F0705"), sheen = c("#1FFFFFFF"), bevelDp = 1.5f, accentShift = true),
        // Keycaps: tall keys set in a plate. Letters are the lightest, modifiers a step away, the accent is for Enter
        KeyoraTheme("ivory-typist", "Ivory Typist", c("#E3E0D6"), c("#FBF8EE"), c("#D3CDBC"), c("#2B2A24"), c("#A62B2A24"), c("#59000000"), Color.TRANSPARENT, c("#E6E1D1"), c("#2F5148"), c("#FFFFFF"), c("#1A2B2A24"), bg2 = c("#D3CFC2"),
            bevelDp = 5f, sideDp = 3f, capFn = c("#CBC4B0"), board = c("#57564E"), accentShift = true, sound = "typewriter"),
        KeyoraTheme("tangerine-noir", "Tangerine Noir", c("#ECECEE"), c("#F7F5F1"), c("#D6D6DA"), c("#232326"), c("#A6232326"), c("#73000000"), Color.TRANSPARENT, c("#DFDCD5"), c("#F4742B"), c("#1E0E04"), c("#1A29292C"), bg2 = c("#DADADE"),
            bevelDp = 4.5f, sideDp = 2.5f, capFn = c("#3A3A40"), board = c("#151517"), accentSpace = true, accentShift = true, sound = "mechanical"),
        KeyoraTheme("indigo-festival", "Indigo Festival", c("#E8ECF9"), c("#FFFBF1"), c("#F6DCA0"), c("#74142A"), c("#A674142A"), c("#66060C33"), Color.TRANSPARENT, c("#F3E7D3"), c("#C22A3F"), c("#FFFFFF"), c("#1A74142A"), bg2 = c("#D3DBF3"),
            bevelDp = 4.5f, sideDp = 2.5f, capFn = c("#F2B03C"), board = c("#2B3A8F"), accentShift = true, sound = "mechanical"),
        KeyoraTheme("slate-fade", "Slate Fade", c("#E9EBEE"), c("#F8F9FB"), c("#CBD2DD"), c("#1F2530"), c("#A61F2530"), c("#66000000"), Color.TRANSPARENT, c("#DDE1E8"), c("#8DB4F5"), c("#0F1B30"), c("#1A262B35"), bg2 = c("#D9DDE3"),
            bevelDp = 4f, sideDp = 2f, rows = intArrayOf(c("#F8F9FB"), c("#C3CCDA"), c("#5A667C"), c("#3B4456")), board = c("#1A1E27"), accentShift = true, sound = "mechanical"),
        KeyoraTheme("cotton-candy", "Cotton Candy", c("#FDEBF3"), c("#FFF7FA"), c("#D9CCF3"), c("#3B2A3D"), c("#A63B2A3D"), c("#407A3060"), Color.TRANSPARENT, c("#F8E4EE"), c("#F0699F"), c("#3A0A22"), c("#1A3B2A3D"), bg2 = c("#F6D6E5"),
            bevelDp = 4f, sideDp = 2f, rows = intArrayOf(c("#FBC6DC"), c("#FFF7FA"), c("#BFE4F7"), c("#FFF7FA")), capFn = c("#D3C3F2"), board = c("#E3AFCB"), accentShift = true),
        KeyoraTheme("biscuit-tin", "Biscuit Tin", c("#FBEEE2"), c("#F9D08B"), c("#E8B77A"), c("#4C2409"), c("#B34C2409"), c("#596B3610"), c("#80A8641F"), c("#FFE3B2"), c("#BF3A3C"), c("#FFFFFF"), c("#1A56290A"), bg2 = c("#F3D9C3"),
            bevelDp = 3.5f, borderDp = 0.8f, capFn = c("#6B3A1C"), roundFn = true, board = c("#E2B27C"), keyTexture = "crumb", accentShift = true),
        KeyoraTheme("mochi-cat", "Mochi Cat", c("#FAF1F3"), c("#FFFDFC"), c("#F9CFDA"), c("#3E2D33"), c("#A63E2D33"), c("#407A3A4E"), Color.TRANSPARENT, c("#FBE7EC"), c("#EE7F9C"), c("#36101B"), c("#1A3E3437"), bg2 = c("#F1DFE4"),
            bevelDp = 4f, sideDp = 1.5f, capFn = c("#F8C8D5"), board = c("#D3A5B2"), pillKeys = true, keyTexture = "cat", face = true, accentShift = true),
        // Playful: a colour per key, bold outlines, stickers
        KeyoraTheme("candy-pastel", "Candy Pastel", c("#FBF0F2"), c("#FFF1B0"), c("#FFD6DC"), c("#4A3838"), c("#994A3838"), Color.TRANSPARENT, c("#4A3838"), c("#F2E3C8"), c("#FF9FB6"), c("#3A1F27"), c("#1A4A3838"), bg2 = c("#FFF7F2"),
            palette = intArrayOf(c("#BFEADB"), c("#FFF1B0"), c("#FFC9D3"), c("#FFCBA8"), c("#CFE3EA"), c("#C9DDB2"), c("#FCE0E4")), borderDp = 1.6f, roundFn = true, decor = "sweet"),
        KeyoraTheme("bubblegum", "Bubblegum", c("#FDF2F6"), c("#FCD1E1"), c("#F6BED6"), c("#3A182B"), c("#803A182B"), c("#228C3260"), c("#66D1729F"), c("#F9DFEC"), c("#D62F7B"), c("#FFFFFF"), c("#1A3A182B"), bg2 = c("#F4E1EE"),
            palette = intArrayOf(c("#FCD1E1"), c("#FFE0D4"), c("#F5C7E8"), c("#FFEBF2"), c("#E4DCF7"), c("#F8BBD4")),
            sheen = c("#E6FFFFFF"), glass = true, borderDp = 1.1f, pillKeys = true, decor = "clouds", keyTexture = "jelly", face = true, accentShift = true),
        KeyoraTheme("blue-ribbon", "Blue Ribbon", c("#FFFFFF"), c("#D8ECFF"), c("#A9D3F0"), c("#14253A"), c("#9914253A"), Color.TRANSPARENT, c("#1B2733"), c("#BFDDF5"), c("#2F6FD6"), c("#FFFFFF"), c("#1A14253A"), bg2 = c("#F2F8FF"),
            palette = intArrayOf(c("#D8ECFF"), c("#A9D3F0"), c("#E9F5FF"), c("#BFE0F7")), borderDp = 1.5f, decor = "ribbon", patterned = true),
        KeyoraTheme("clover-jelly", "Clover Jelly", c("#F9FCF5"), c("#CCE8B5"), c("#B2DDA2"), c("#1E3824"), c("#801E3824"), c("#203F6E42"), c("#8073AB6D"), c("#DDF2CC"), c("#83C47E"), c("#132B19"), c("#1A1E3824"), bg2 = c("#EAF4E2"),
            palette = intArrayOf(c("#C4E6AD"), c("#DCEFC2"), c("#B5E2C3"), c("#E6F2C6"), c("#C8E8D4"), c("#D5ECC0")),
            sheen = c("#E6FFFFFF"), glass = true, borderDp = 1.1f, roundFn = true, pillKeys = true, decor = "clover", keyTexture = "jelly", accentShift = true),
        KeyoraTheme("comic-doodle", "Comic Doodle", c("#FBF8F3"), c("#FFFDF9"), c("#FBE8EE"), c("#1F1C24"), c("#8C1F1C24"), c("#1A1F1C24"), c("#1F1C24"), c("#F1ECE3"), c("#F7A8BE"), c("#1F1C24"), c("#181F1C24"), bg2 = c("#F2ECE2"),
            palette = intArrayOf(c("#FFFDF9"), c("#FFFDF9"), c("#FFFDF9"), c("#FCE7EE"), c("#FFFDF9"), c("#E5F1FC"), c("#FFFDF9"), c("#FFF4CC"), c("#FFFDF9"), c("#E6F4EC")),
            sheen = c("#B0FFFFFF"), borderDp = 1.45f, dashedBorder = true, pillKeys = true, decor = "doodle", keyTexture = "doodle", bevelDp = 2.0f, bevelColor = c("#1F1C24"), accentShift = true),
        KeyoraTheme("plush-pink", "Plush Pink", c("#F7D8DE"), c("#FCEBEF"), c("#F4CDD6"), c("#3D272C"), c("#803D272C"), c("#298C4A58"), c("#26FFFFFF"), c("#F1D0D8"), c("#F0A3B6"), c("#3D272C"), c("#183D272C"), bg2 = c("#EBC4CC"),
            palette = intArrayOf(c("#FCE9EC"), c("#F9DCE2"), c("#FDF1EB"), c("#F8D5DD"), c("#FAECEF")),
            sheen = c("#CCFFFFFF"), borderDp = 0.8f, roundFn = true, pillKeys = true, decor = "plush", keyTexture = "plush", bevelDp = 1.4f, bevelColor = c("#DEB2BC"), accentShift = true),
        // Bangladeshi craft and nature. The ids are from the themes these replaced, so a saved choice keeps working
        KeyoraTheme("crimson-web", "Jamdani", c("#1E1116"), c("#EB38222B"), c("#EB4C2833"), c("#F8EBDD"), c("#9EF8EBDD"), Color.TRANSPARENT, c("#40E9B66B"), c("#6B3442"), c("#C8324A"), c("#FFFFFF"), c("#1AF8EBDD"), bg2 = c("#140A0E"),
            sheen = c("#1FFFFFFF"), decor = "jamdani", accentShift = true),
        KeyoraTheme("arc-armor", "Rickshaw", c("#55C2B5"), c("#FFF3D6"), c("#F7BE3B"), c("#3A120C"), c("#A63A120C"), c("#333A120C"), c("#C93A22"), c("#FFDF9E"), c("#C93A22"), c("#FFFFFF"), c("#263A120C"), bg2 = c("#3FAFA4"),
            borderDp = 1.3f, decor = "rickshaw", accentShift = true),
        KeyoraTheme("steel-sovereign", "Sundarban", c("#12261D"), c("#EB234435"), c("#EB2F5742"), c("#EAF3E6"), c("#99EAF3E6"), Color.TRANSPARENT, c("#1FEAF3E6"), c("#3F7259"), c("#E6A93C"), c("#241803"), c("#1AEAF3E6"), bg2 = c("#0A1711"),
            sheen = c("#24FFFFFF"), decor = "mangrove", accentShift = true),
        KeyoraTheme("matcha-night", "Aurora", c("#0D1F24"), c("#2A1E3A4A"), c("#1A0E2A33"), c("#E9FBF8"), c("#5CE9FBF8"), Color.TRANSPARENT, c("#1FFFFFFF"), c("#3A5E7A8A"), c("#5EEAD4"), c("#04201C"), c("#18FFFFFF"), bg2 = c("#17122F"), sheen = c("#26FFFFFF"))
    )

    /** The theme picker's sections, by theme id; every theme is in exactly one. */
    val GROUPS: List<Pair<String, List<String>>> = listOf(
        "Signature" to listOf("keyora-day", "keyora-night", "shapla", "padma", "krishnachura", "crimson-web", "arc-armor", "steel-sovereign", "paper", "terminal"),
        "Keycaps" to listOf("ivory-typist", "tangerine-noir", "indigo-festival", "slate-fade", "cotton-candy", "biscuit-tin", "mochi-cat"),
        "Light" to listOf("ios-light", "silk-white", "warm-linen", "sage-mist", "blush-cloud", "sky-frost"),
        "Dark" to listOf("high-contrast", "ios-dark", "oled-pure", "obsidian", "midnight-plum", "nord-slate", "espresso"),
        "Glass and glow" to listOf("liquid-glass", "liquid-glass-2", "liquid-glass-dark", "neon-tokyo", "matcha-night"),
        "Playful" to listOf("candy-pastel", "bubblegum", "blue-ribbon", "clover-jelly", "comic-doodle", "plush-pink")
    )

    /** The theme after [id] when cycling from the keyboard; ends back at "follow the phone". */
    fun next(id: String): String = if (id == AUTO) ALL.first().id else ALL.getOrNull(ALL.indexOfFirst { it.id == id } + 1)?.id ?: AUTO

    fun byId(id: String): KeyoraTheme = ALL.firstOrNull { it.id == id } ?: DAY

    const val CUSTOM = "custom"

    /** Backgrounds for "Make your own": top, middle, bottom. */
    val BACKDROPS: List<Triple<Int, Int, Int>> = listOf(
        Triple(c("#C9E7FF"), c("#E8D5FF"), c("#FFE3EC")), Triple(c("#101B3D"), c("#2A1450"), c("#0B2E3A")),
        Triple(c("#0F2027"), c("#203A43"), c("#2C5364")), Triple(c("#FFECD2"), c("#FCCFB4"), c("#FCB69F")),
        Triple(c("#E3F9D8"), c("#C6F0C2"), c("#A8E6CF")), Triple(c("#0F0C29"), c("#302B63"), c("#24243E")),
        Triple(c("#F6D5C9"), c("#EFC2B6"), c("#E3A89A")), Triple(c("#0B3D2E"), c("#134E3A"), c("#1E5945")),
        Triple(c("#F5F5F7"), c("#EDEDF0"), c("#E2E2E7")), Triple(c("#000000"), c("#0F0F14"), c("#1C1C24"))
    )
    val ACCENTS: List<Int> = listOf("#0A84FF", "#34C759", "#FF9F0A", "#FF375F", "#BF5AF2", "#64D2FF", "#FFD60A", "#F6B02C", "#F2F2F7", "#1C1C1E").map(::c)
    val KEY_STYLES = listOf("Solid", "Glass", "Outline")

    /** A theme built from the user's picks; text and key colours follow from how light the background is. */
    fun custom(backdrop: Int, accent: Int, style: Int): KeyoraTheme {
        val (top, mid, bottom) = BACKDROPS.getOrElse(backdrop) { BACKDROPS[0] }
        val avg = ColorUtils.blendARGB(ColorUtils.blendARGB(top, bottom, 0.5f), mid, 0.34f)
        val dark = ColorUtils.calculateLuminance(avg) < 0.4
        val text = if (dark) c("#F4F6FA") else c("#10131A")
        fun ink(alpha: Int) = ColorUtils.setAlphaComponent(text, alpha)
        val white = Color.WHITE
        val key = when (style) {
            1 -> if (dark) c("#2EFFFFFF") else c("#99FFFFFF")
            2 -> Color.TRANSPARENT
            else -> if (dark) ColorUtils.blendARGB(avg, white, 0.16f) else white
        }
        val fn = when (style) {
            1 -> if (dark) c("#17FFFFFF") else c("#55FFFFFF")
            2 -> Color.TRANSPARENT
            else -> ColorUtils.blendARGB(key, avg, 0.5f)
        }
        val accentFg = if (ColorUtils.calculateContrast(Color.WHITE, accent) >= 2.6) Color.WHITE else c("#10131A")
        return KeyoraTheme(
            CUSTOM, "My theme", top, key, fn, text, ink(0x70),
            if (style == 0) (if (dark) c("#70000000") else c("#30000000")) else Color.TRANSPARENT,
            when (style) { 1 -> if (dark) c("#33FFFFFF") else c("#B3FFFFFF"); 2 -> ink(0x55); else -> Color.TRANSPARENT },
            if (style == 2) ink(0x22) else ColorUtils.blendARGB(if (key == Color.TRANSPARENT) avg else key, text, 0.14f),
            accent, accentFg, ink(0x1A),
            bg2 = bottom, sheen = if (style == 2) 0 else if (dark) c("#33FFFFFF") else white, bgMid = mid, glass = style == 1
        )
    }
}

class KeyoraPrefs(private val context: Context) {
    private val sp = context.getSharedPreferences("keyora_prefs", Context.MODE_PRIVATE)

    /** The theme to draw now; "auto" follows the phone's light/dark setting. */
    val theme: KeyoraTheme
        get() = chosenTheme.let { t ->
            if (!keyBorders || t.keyBorder != 0) t else t.copy(keyBorder = ColorUtils.setAlphaComponent(t.keyText, 0x99), borderDp = 1f)
        }

    private val chosenTheme: KeyoraTheme
        get() = when {
            themeId == KeyoraThemes.CUSTOM -> KeyoraThemes.custom(customBackdrop, customAccent, customKeyStyle)
            themeId != KeyoraThemes.AUTO -> KeyoraThemes.byId(themeId)
            context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES -> KeyoraThemes.NIGHT
            else -> KeyoraThemes.DAY
        }

    var themeId: String
        get() = sp.getString("theme_id", KeyoraThemes.AUTO) ?: KeyoraThemes.AUTO
        set(v) = sp.edit().putString("theme_id", v).apply()

    var customBackdrop: Int
        get() = sp.getInt("custom_backdrop", 1)
        set(v) = sp.edit().putInt("custom_backdrop", v).apply()

    var customAccent: Int
        get() = sp.getInt("custom_accent", KeyoraThemes.ACCENTS[5])
        set(v) = sp.edit().putInt("custom_accent", v).apply()

    /** 0 solid, 1 glass, 2 outline. */
    var customKeyStyle: Int
        get() = sp.getInt("custom_key_style", 1).coerceIn(0, 2)
        set(v) = sp.edit().putInt("custom_key_style", v).apply()

    // ===== Size and place: upright, sideways and games each keep their own =====

    /** The app being typed in is one the user marked as a game; set by the keyboard, not saved. */
    var gameMode = false

    /** The settings screen edits one of [SLOTS] whichever way the phone is held; null follows the phone. */
    var editSlot: String? = null

    private val slot: String
        get() = editSlot ?: ((if (gameMode) "_game" else "") + if (context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) "_land" else "")
    val landscape: Boolean get() = slot.endsWith("_land")
    private val game: Boolean get() = slot.startsWith("_game")

    private fun slotFloat(key: String, default: Float, range: ClosedFloatingPointRange<Float>) = sp.getFloat(key + slot, default).coerceIn(range)
    private fun putSlotFloat(key: String, v: Float) = sp.edit().putFloat(key + slot, v).apply()

    var keyHeightDp: Float
        get() = slotFloat("key_height_dp", if (game) 38f else sp.getFloat("key_height_dp", DEFAULT_KEY_HEIGHT_DP), MIN_KEY_HEIGHT_DP..MAX_KEY_HEIGHT_DP)
        set(v) = putSlotFloat("key_height_dp", v.coerceIn(MIN_KEY_HEIGHT_DP, MAX_KEY_HEIGHT_DP))

    /** Between the keys, both ways. */
    var keyGapDp: Float
        get() = slotFloat("key_gap_dp", DEFAULT_KEY_GAP_DP, MIN_KEY_GAP_DP..MAX_KEY_GAP_DP)
        set(v) = putSlotFloat("key_gap_dp", v.coerceIn(MIN_KEY_GAP_DP, MAX_KEY_GAP_DP))

    /** One of [LAYOUTS]. */
    var layoutMode: String
        get() = sp.getString("kb_mode$slot", null)?.takeIf { it in LAYOUTS } ?: defaultLayout(
            game, landscape, sp.getInt("one_hand", 0),
            // That setting never split an upright phone
            sp.getBoolean("split_wide", false) && (landscape || context.resources.configuration.smallestScreenWidthDp >= 600)
        )
        set(v) = sp.edit().putString("kb_mode$slot", v).apply()

    /** One-handed keyboard: 0 off, 1 docked left, 2 docked right. */
    val oneHand: Int get() = when (layoutMode) { LEFT -> 1; RIGHT -> 2; else -> 0 }

    /** Share of the width the keys take when docked to the hand in use. */
    var handWidth: Float
        get() = slotFloat("hand_width_${layoutMode}", 0.8f, minHandWidth..MAX_HAND_WIDTH)
        set(v) = putSlotFloat("hand_width_${layoutMode}", v.coerceIn(minHandWidth, MAX_HAND_WIDTH))

    /** Sideways a hand's keyboard can be much narrower and still have big keys. */
    val minHandWidth: Float get() = if (landscape) 0.4f else 0.6f

    /** Share of the width left empty in the middle of a split keyboard. */
    var splitGap: Float
        get() = slotFloat("split_gap", 0.22f, 0f..MAX_SPLIT_GAP)
        set(v) = putSlotFloat("split_gap", v.coerceIn(0f, MAX_SPLIT_GAP))

    /** A split keyboard has a space bar in each half instead of one across the gap. */
    var splitSpace: Boolean
        get() = sp.getBoolean("split_space$slot", false)
        set(v) = sp.edit().putBoolean("split_space$slot", v).apply()

    /** The switches among the tools that this file knows the state of. */
    fun toolOn(id: String): Boolean = when (id) {
        "one_hand" -> oneHand != 0
        "float" -> layoutMode == FLOAT
        "game" -> gameMode
        else -> false
    }

    var floatWidthDp: Float
        get() = slotFloat("float_width_dp", if (landscape) 400f else 320f, MIN_FLOAT_DP..MAX_FLOAT_DP)
        set(v) = putSlotFloat("float_width_dp", v.coerceIn(MIN_FLOAT_DP, MAX_FLOAT_DP))

    /** Where the floating keyboard is, as a share of the free space around it, so it is on screen however that changes. */
    var floatX: Float
        get() = slotFloat("float_x", 0.5f, 0f..1f)
        set(v) = putSlotFloat("float_x", v.coerceIn(0f, 1f))
    var floatY: Float
        get() = slotFloat("float_y", 1f, 0f..1f)
        set(v) = putSlotFloat("float_y", v.coerceIn(0f, 1f))

    /** How solid the floating keyboard is. */
    var floatAlpha: Float
        get() = slotFloat("float_alpha", 1f, 0.4f..1f)
        set(v) = putSlotFloat("float_alpha", v.coerceIn(0.4f, 1f))

    /** The toolbar: 0 across the keyboard, 1 together on the left, 2 hidden (a small arrow brings it back; holding ?123 opens the tools). */
    var barMode: Int
        get() = sp.getInt("bar_mode$slot", if (landscape) 1 else 0).coerceIn(0, 2)
        set(v) = sp.edit().putInt("bar_mode$slot", v).apply()

    /** Back to the normal size and place for the way the phone is held now; the others keep theirs. */
    fun resetSize() {
        val edit = sp.edit()
        SLOT_KEYS.forEach { edit.remove(it + slot) }
        if (slot.isEmpty()) edit.remove("one_hand")
        // Without these the old settings would come straight back
        edit.putString("kb_mode$slot", if (game) FLOAT else FULL)
        if (slot == "_land") edit.putFloat("key_height_dp_land", DEFAULT_KEY_HEIGHT_DP).putBoolean("show_num_row_land", false)
        edit.apply()
    }

    /** Tools beside a one-handed keyboard; empty for none. */
    var sideTools: List<String>
        get() = (sp.getString("side_tools", null) ?: "vault,voice").split(',').filter { it in SIDE_TOOLS }
        set(v) = sp.edit().putString("side_tools", v.joinToString(",")).apply()

    /** In landscape, keep the app on screen instead of Android's full-screen text box. */
    var showAppBehind: Boolean
        get() = sp.getBoolean("show_app_behind", false)
        set(v) = sp.edit().putBoolean("show_app_behind", v).apply()

    /** Package names of the apps the user turned Game mode on in. */
    var gameApps: Set<String>
        get() = sp.getStringSet("game_apps", emptySet()).orEmpty().toSet()
        set(v) = sp.edit().putStringSet("game_apps", v).apply()

    /** Quick chat for games, one tap each while the box is empty. */
    var gamePhrases: List<String>
        get() = (sp.getString("game_phrases", null) ?: DEFAULT_PHRASES).split(',').map { it.trim() }.filter { it.isNotEmpty() }
        set(v) = sp.edit().putString("game_phrases", v.joinToString(",")).apply()

    // ===== Typing =====

    /** Go back to the language last used in each app. */
    var perAppLanguage: Boolean
        get() = sp.getBoolean("per_app_language", true)
        set(v) {
            sp.edit().putBoolean("per_app_language", v).apply()
            if (!v) sp.edit().remove("app_languages").apply()
        }

    fun languageFor(app: String): String? = appLanguages().firstOrNull { it.first == app }?.second?.takeIf { it in languages }

    /** The newest 60 apps are kept. */
    fun rememberLanguage(app: String, language: String) = sp.edit()
        .putString("app_languages", (listOf(app to language) + appLanguages().filter { it.first != app }).take(60).joinToString(" ") { "${it.first}=${it.second}" }).apply()

    private fun appLanguages(): List<Pair<String, String>> =
        sp.getString("app_languages", "").orEmpty().split(' ').filter { '=' in it }.map { it.substringBefore('=') to it.substringAfter('=') }

    /** Sliding along the space bar moves the cursor. */
    var spaceCursor: Boolean
        get() = sp.getBoolean("space_cursor", true)
        set(v) = sp.edit().putBoolean("space_cursor", v).apply()

    /** Sliding left from backspace takes whole words instead of letters. */
    var backspaceWords: Boolean
        get() = sp.getBoolean("backspace_words", false)
        set(v) = sp.edit().putBoolean("backspace_words", v).apply()

    /** How fast a held backspace deletes: 0 slow, 1 normal, 2 fast. */
    var backspaceSpeed: Int
        get() = sp.getInt("backspace_speed", 1).coerceIn(0, 2)
        set(v) = sp.edit().putInt("backspace_speed", v).apply()

    /** An outline around every key, in themes that have none. */
    var keyBorders: Boolean
        get() = sp.getBoolean("key_borders", false)
        set(v) = sp.edit().putBoolean("key_borders", v).apply()

    /** Autocorrect also guesses before the sentence has shown it is in English. */
    var strongCorrect: Boolean
        get() = sp.getBoolean("strong_correct", false)
        set(v) = sp.edit().putBoolean("strong_correct", v).apply()

    /** Offer an emoji on the strip for the word being typed ("love" → ❤️). */
    var emojiSuggestions: Boolean
        get() = sp.getBoolean("emoji_suggestions", true)
        set(v) = sp.edit().putBoolean("emoji_suggestions", v).apply()

    /** Latin letters of English and Avro: qwerty, qwertz or azerty. Other languages have their own, see [layoutOf]. */
    var latinLayout: String
        get() = sp.getString("latin_layout", "qwerty")?.takeIf { it in LATIN_LAYOUTS } ?: "qwerty"
        set(v) = sp.edit().putString("latin_layout", v).apply()

    /** Your own photo behind the keys (saved as keyboard_bg.jpg in the app's files). */
    var bgPhoto: Boolean
        get() = sp.getBoolean("bg_photo", false)
        set(v) = sp.edit().putBoolean("bg_photo", v).apply()

    var bottomLiftDp: Float
        get() = slotFloat("bottom_lift_dp", 0f, 0f..MAX_LIFT_DP)
        set(v) = putSlotFloat("bottom_lift_dp", v.coerceIn(0f, MAX_LIFT_DP))

    var keyFontScale: Float
        get() = sp.getFloat("key_font_scale", 1.0f).coerceIn(0.8f, 1.3f)
        set(v) = sp.edit().putFloat("key_font_scale", v.coerceIn(0.8f, 1.3f)).apply()

    var followDeviceFontClamped: Boolean
        get() = sp.getBoolean("follow_dev_font", false)
        set(v) = sp.edit().putBoolean("follow_dev_font", v).apply()

    var showNumberRow: Boolean
        get() = sp.getBoolean("show_num_row$slot", false)
        set(v) = sp.edit().putBoolean("show_num_row$slot", v).apply()

    var showShortcutHints: Boolean
        get() = sp.getBoolean("show_hints", true)
        set(v) = sp.edit().putBoolean("show_hints", v).apply()

    var skipOtp: Boolean
        get() = sp.getBoolean("skip_otp", true)
        set(v) = sp.edit().putBoolean("skip_otp", v).apply()

    var incognito: Boolean
        get() = sp.getBoolean("incognito", false)
        set(v) = sp.edit().putBoolean("incognito", v).apply()

    var hapticEnabled: Boolean
        get() = sp.getBoolean("haptic_enabled", true)
        set(v) = sp.edit().putBoolean("haptic_enabled", v).apply()

    /** 0 = the phone's own keyboard tap, 1..3 = light, medium, strong. */
    var hapticLevel: Int
        get() = sp.getInt("haptic_level", KeyFeedback.levelFromMs(sp.getInt("haptic_ms", 18))).coerceIn(0, 3)
        set(v) = sp.edit().putInt("haptic_level", v.coerceIn(0, 3)).apply()

    /** Hours to keep unpinned clipboard items; 0 = never auto-delete. */
    var clipRetentionHours: Int
        get() = sp.getInt("clip_retention_hours", 0).let { if (it in RETENTION_OPTIONS) it else 0 }
        set(v) = sp.edit().putInt("clip_retention_hours", if (v in RETENTION_OPTIONS) v else 0).apply()

    var autoCorrect: Boolean
        get() = sp.getBoolean("auto_correct", true)
        set(v) = sp.edit().putBoolean("auto_correct", v).apply()

    var autoCapitals: Boolean
        get() = sp.getBoolean("auto_capitals", true)
        set(v) = sp.edit().putBoolean("auto_capitals", v).apply()

    /** Suggest Banglish words in English sentences and never autocorrect them. */
    val banglish: Boolean get() = "banglish" in languages

    /** The languages the user picked, in the order swiping the space bar goes through them: "en", "banglish", "bn" and codes from languages.txt. */
    var languages: List<String>
        get() {
            splitBanglaOnce()
            return savedLanguages()
        }
        set(v) = sp.edit().putString("languages", v.joinToString(" ")).putBoolean("banglish", "banglish" in v).apply()

    private fun savedLanguages(): List<String> =
        sp.getString("languages", null)?.split(' ')?.filter { it.isNotEmpty() }?.ifEmpty { null }.let { saved ->
            val picked = saved ?: listOf("en", "bn")
            // Before 1.6.0 Banglish was a switch, on unless turned off, and not in the list
            if ("banglish" in picked || !sp.getBoolean("banglish", true)) picked
            else (picked.indexOf("en") + 1).let { picked.take(it) + "banglish" + picked.drop(it) }
        }

    /** The one being typed now. */
    var language: String
        get() = languages.let { picked -> sp.getString("language", null)?.takeIf { it in picked } ?: picked.first() }
        set(v) = sp.edit().putString("language", v).apply()

    /** Up to 1.6.0 বাংলা was typed with Avro unless a "probhat" switch was on; settings from then, also in backups, are moved once. */
    private fun splitBanglaOnce() {
        if (sp.getBoolean("bangla_split", false)) return
        val picked = savedLanguages()
        // Before 1.6.0 "avro" said whether বাংলা was in use
        val inUse = (sp.getString("language", null) ?: if (sp.getBoolean("avro", false)) "bn" else "en").takeIf { it in picked } ?: picked.first()
        val (languages, language) = splitBangla(picked, inUse, sp.getBoolean("probhat", false))
        sp.edit().putString("languages", languages.joinToString(" ")).putString("language", language)
            .putBoolean("bangla_split", true).remove("probhat").remove("avro").apply()
    }

    /** Banglish: English letters on the keys, বাংলা in the text ("ami" is আমি), the Avro way. */
    val avro: Boolean get() = language == "banglish"

    /** বাংলা: Bangla letters on the keys (Probhat or Unijoy). */
    val probhat: Boolean get() = language == "bn"

    /** Direct Bangla key layout: "probhat" or "unijoy". */
    var banglaLayout: String
        get() = sp.getString("bangla_layout", null)?.takeIf { it in BANGLA_LAYOUTS } ?: "probhat"
        set(v) = sp.edit().putString("bangla_layout", v).apply()

    /** What is typed now comes out in Bangla letters. */
    val bangla: Boolean get() = language in BANGLA

    /** The letter layout for [language]; null is English, Banglish or বাংলা. */
    fun layoutOf(language: Language?): String =
        if (language == null) latinLayout else sp.getString("layout_${language.code}", null)?.takeIf { it in LATIN_LAYOUTS } ?: language.layout

    fun setLayout(language: Language?, layout: String) {
        if (language == null) latinLayout = layout else sp.edit().putString("layout_${language.code}", layout).apply()
    }

    /** Swipe across the letters to type a word. */
    var glideTyping: Boolean
        get() = sp.getBoolean("glide_typing", true)
        set(v) = sp.edit().putBoolean("glide_typing", v).apply()

    var keySound: Boolean
        get() = sp.getBoolean("key_sound", false)
        set(v) = sp.edit().putBoolean("key_sound", v).apply()

    /** One of [KeyFeedback.SOUNDS]. */
    var keySoundName: String
        get() = sp.getString("key_sound_name", null)?.takeIf { it in KeyFeedback.SOUNDS } ?: "soft"
        set(v) = sp.edit().putString("key_sound_name", v).apply()

    var keySoundVolume: Int
        get() = sp.getInt("key_sound_volume", 50).coerceIn(5, 100)
        set(v) = sp.edit().putInt("key_sound_volume", v.coerceIn(5, 100)).apply()

    /** Offer words on the strip while typing. */
    var wordSuggestions: Boolean
        get() = sp.getBoolean("word_suggestions", true)
        set(v) = sp.edit().putBoolean("word_suggestions", v).apply()

    /** Learn new words and what follows them; words already learned stay in use. */
    var learnWords: Boolean
        get() = sp.getBoolean("learn_words", true)
        set(v) = sp.edit().putBoolean("learn_words", v).apply()

    /** Show the letter above the finger while a key is down. */
    var keyPopup: Boolean
        get() = sp.getBoolean("key_popup", true)
        set(v) = sp.edit().putBoolean("key_popup", v).apply()

    /** Answer sums like 24*15= on the strip. */
    var inlineCalc: Boolean
        get() = sp.getBoolean("inline_calc", true)
        set(v) = sp.edit().putBoolean("inline_calc", v).apply()

    /** Offer what was just copied on the strip. */
    var clipOnStrip: Boolean
        get() = sp.getBoolean("clip_on_strip", true)
        set(v) = sp.edit().putBoolean("clip_on_strip", v).apply()

    /** Offer each new screenshot on the strip; off until the user turns it on and allows photos. */
    var screenshotOnStrip: Boolean
        get() = sp.getBoolean("screenshot_on_strip", false)
        set(v) = sp.edit().putBoolean("screenshot_on_strip", v).apply()

    /** Keyora's own voice typing, still a test. While off, or until its models are here, the phone's speech service listens. */
    var voiceTest: Boolean
        get() = sp.getBoolean("voice_test", false)
        set(v) = sp.edit().putBoolean("voice_test", v).apply()

    /** True once, for telling the user about [screenshotOnStrip] while it is off. */
    fun takeScreenshotTip(): Boolean {
        if (screenshotOnStrip || sp.getBoolean("screenshot_tip", false)) return false
        sp.edit().putBoolean("screenshot_tip", true).apply()
        return true
    }

    /** When the last clipboard change was handled, so restarts and field changes never offer it again. */
    var lastClipCopyAt: Long
        get() = sp.getLong("last_clip_copy_at", 0L)
        set(v) = sp.edit().putLong("last_clip_copy_at", v).apply()

    /** Opt-in: check GitHub about once a day and notify when a new release is out. */
    var updateAlerts: Boolean
        get() = sp.getBoolean("update_alerts", false)
        set(v) = sp.edit().putBoolean("update_alerts", v).apply()

    /** Last release version already announced, so one update notifies only once. */
    var lastNotifiedUpdate: String
        get() = sp.getString("last_notified_update", "").orEmpty()
        set(v) = sp.edit().putString("last_notified_update", v).apply()

    /** True once the user finishes or skips the guided first-open onboarding steps. */
    var onboardingDone: Boolean
        get() = sp.getBoolean("onboarding_done", false)
        set(v) = sp.edit().putBoolean("onboarding_done", v).apply()

    /** Last app versionCode seen on Settings Home; used to show a one-time What's new card after upgrades. */
    var lastSeenVersionCode: Int
        get() = sp.getInt("last_seen_version_code", 0)
        set(v) = sp.edit().putInt("last_seen_version_code", v).apply()

    /** Stickers on the keys and faces on the space bar, in themes that have them. */
    var themeCharms: Boolean
        get() = sp.getBoolean("theme_charms", true)
        set(v) = sp.edit().putBoolean("theme_charms", v).apply()

    /** How long to hold a key for its extra characters: 0 short, 1 medium, 2 long. */
    var holdDelay: Int
        get() = sp.getInt("hold_delay", 1).coerceIn(0, 2)
        set(v) = sp.edit().putInt("hold_delay", v.coerceIn(0, 2)).apply()

    val holdDelayMs: Long get() = longArrayOf(240L, 330L, 500L)[holdDelay]

    /** Typed shortcut (lowercase) to the text it stands for, e.g. "addr" to a home address. */
    var textShortcuts: Map<String, String>
        get() = runCatching {
            val o = org.json.JSONObject(sp.getString("text_shortcuts", "{}") ?: "{}")
            o.keys().asSequence().associateWith { o.getString(it) }
        }.getOrDefault(emptyMap())
        set(v) = sp.edit().putString("text_shortcuts", org.json.JSONObject(v).toString()).apply()

    var doubleSpacePeriod: Boolean
        get() = sp.getBoolean("double_space_period", true)
        set(v) = sp.edit().putBoolean("double_space_period", v).apply()

    /** 0 = default yellow, 1..5 = light to dark. */
    var skinTone: Int
        get() = sp.getInt("skin_tone", 0).coerceIn(0, 5)
        set(v) = sp.edit().putInt("skin_tone", v).apply()

    var recentEmoji: List<String>
        get() = sp.getString("recent_emoji", "").orEmpty().split(" ").filter { it.isNotEmpty() }
        set(v) = sp.edit().putString("recent_emoji", v.take(40).joinToString(" ")).apply()

    /** Words the user kept after an autocorrect; never "fixed" again. */
    var learnedWords: Set<String>
        get() = sp.getStringSet("learned_words", emptySet()).orEmpty().toSet()
        set(v) = sp.edit().putStringSet("learned_words", v).apply()

    /** The toolbar from left to right. Always holds "tools", which can be moved but not taken off. */
    var smartbarPinned: List<String>
        get() = sp.getString("smartbar_pinned", null)?.let { cleanSmartbar(it.split(',')) } ?: DEFAULT_SMARTBAR_PINNED
        set(v) = sp.edit().putString("smartbar_pinned", cleanSmartbar(v).joinToString(",")).apply()

    fun resetLayoutDefaults() {
        val edit = sp.edit()
            .putFloat("key_font_scale", 1.0f)
            .putBoolean("follow_dev_font", false)
            .putBoolean("show_hints", true)
            .putBoolean("key_popup", true)
            .putBoolean("theme_charms", true)
            .putString("bangla_layout", "probhat")
            .putInt("hold_delay", 1)
            .remove("one_hand").remove("split_wide").remove("side_tools").remove("key_borders")
        sp.all.keys.filter { it.startsWith("layout_") }.forEach { edit.remove(it) }
        for (s in SLOTS) SLOT_KEYS.forEach { edit.remove(it + s) }
        edit.remove("smartbar_pinned").apply()
    }

    fun effectiveFontScale(context: Context): Float {
        val base = keyFontScale
        if (!followDeviceFontClamped) return base
        val sys = context.resources.configuration.fontScale.coerceIn(0.85f, 1.22f)
        return (base * sys).coerceIn(0.8f, 1.28f)
    }

    companion object {
        const val MAX_LIFT_DP = 120f
        const val MAX_HAND_WIDTH = 0.85f
        const val MIN_KEY_HEIGHT_DP = 32f
        const val MAX_KEY_HEIGHT_DP = 68f
        const val DEFAULT_KEY_HEIGHT_DP = 47f
        val RETENTION_OPTIONS = listOf(0, 1, 24, 168)
        /** Each picked language keeps its word list in memory; Banglish and বাংলা share the English one. */
        const val MAX_LANGUAGES = 7
        val LATIN_LAYOUTS = listOf("qwerty", "qwertz", "azerty")
        val BANGLA_LAYOUTS = listOf("probhat", "unijoy")
        const val PHOTO_FILE = "keyboard_bg.jpg"
        /** Besides the Tools button. */
        const val MAX_SMARTBAR_PINNED = 5
        val DEFAULT_SMARTBAR_PINNED = listOf("tools", "vault", "avro", "edit_pad", "ai", "voice")
        private val ALLOWED_SMARTBAR_IDS = setOf(
            "vault", "voice", "avro", "switch_kb", "ctrl", "edit_pad", "ai", "emoji",
            "num_row", "adjust", "theme", "hints", "undo", "incog", "settings", "one_hand", "float", "game"
        )

        const val FULL = "full"
        const val SPLIT = "split"
        const val LEFT = "left"
        const val RIGHT = "right"
        const val FLOAT = "float"
        val LAYOUTS = listOf(FULL, SPLIT, LEFT, RIGHT, FLOAT)
        /** Endings of the settings in [SLOT_KEYS]: upright, sideways, and the same two in games. */
        val SLOTS = listOf("", "_land", "_game", "_game_land")
        internal val SLOT_KEYS = listOf(
            "kb_mode", "key_height_dp", "key_gap_dp", "bottom_lift_dp", "show_num_row", "hand_width_left", "hand_width_right",
            "split_gap", "split_space", "float_width_dp", "float_x", "float_y", "float_alpha", "bar_mode"
        )
        const val MAX_SPLIT_GAP = 0.45f
        /** Narrower than this and the letters are too small to hit. */
        const val MIN_FLOAT_DP = 240f
        const val MAX_FLOAT_DP = 700f
        const val DEFAULT_KEY_GAP_DP = 5f
        const val MIN_KEY_GAP_DP = 2f
        const val MAX_KEY_GAP_DP = 8f
        val SIDE_TOOLS = listOf("vault", "emoji", "voice", "settings")
        const val DEFAULT_PHRASES = "gg, help, push, wait, rush, thanks bhai"

        /** Until the user picks one. [oneHand] and [split] are the settings from before layouts, when split was on unless turned off. */
        internal fun defaultLayout(game: Boolean, landscape: Boolean, oneHand: Int, split: Boolean): String = when {
            game -> FLOAT
            !landscape && oneHand == 1 -> LEFT
            !landscape && oneHand == 2 -> RIGHT
            split -> SPLIT
            else -> FULL
        }

        /** The languages that write Bangla letters. */
        val BANGLA = setOf("banglish", "bn")

        /** Whoever typed বাংলা with Avro finds it under Banglish; with [probhat] keys on, nothing moves. */
        internal fun splitBangla(picked: List<String>, language: String, probhat: Boolean): Pair<List<String>, String> {
            if (probhat) return picked to language
            fun moved(code: String) = if (code == "bn") "banglish" else code
            return (if ("banglish" in picked) picked else picked.map(::moved)) to moved(language)
        }

        /** Drops unknown and repeated tools and any past the limit. Bars saved before Tools could move start with it. */
        internal fun cleanSmartbar(ids: List<String>): List<String> {
            val picked = ids.map { it.trim() }.filter { it == "tools" || it in ALLOWED_SMARTBAR_IDS }.distinct()
            val fits = (picked - "tools").take(MAX_SMARTBAR_PINNED)
            return if ("tools" in picked) picked.filter { it == "tools" || it in fits } else listOf("tools") + fits
        }

        /** Moves [id] to [toIndex], or adds it there. Null if the bar is full. */
        internal fun placeSmartbar(current: List<String>, id: String, toIndex: Int): List<String>? {
            val rest = current - id
            if (id !in current && rest.size > MAX_SMARTBAR_PINNED) return null
            return rest.toMutableList().apply { add(toIndex.coerceIn(0, size), id) }
        }

        /** True only for returning users upgrading from an older versionCode (never on fresh install). */
        internal fun shouldShowWhatsNew(lastSeen: Int, current: Int): Boolean = lastSeen in 1 until current
    }
}
