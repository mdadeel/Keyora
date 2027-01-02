package com.keyora.ime.theme

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import androidx.core.graphics.ColorUtils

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
        KeyoraTheme("ios-light", "Porcelain", c("#DADDE4"), c("#FFFFFF"), c("#B6BCC8"), c("#101521"), c("#7A101521"), c("#40101521"), Color.TRANSPARENT, c("#E1E4EA"), c("#3D6BF5"), c("#FFFFFF"), c("#18101521"), bg2 = c("#CDD1D9"), sheen = c("#FFFFFFFF"), bevelDp = 1.5f, accentShift = true),
        KeyoraTheme("silk-white", "Pearl", c("#F3F1EE"), c("#FFFFFF"), c("#E3DFD9"), c("#1C1A18"), c("#7D1C1A18"), c("#1A3B2F20"), c("#0F3B2F20"), c("#F1EEEA"), c("#1C1A18"), c("#FFFFFF"), c("#143B2F20"), bg2 = c("#E7E3DD"), bevelDp = 1.5f, accentShift = true),
        KeyoraTheme("warm-linen", "Champagne", c("#EFE6D6"), c("#FFFBF3"), c("#DCCBAE"), c("#2B2216"), c("#822B2216"), c("#352B2216"), Color.TRANSPARENT, c("#F1E7D5"), c("#C08E4E"), c("#24180A"), c("#182B2216"), bg2 = c("#E2D3BA"), sheen = c("#FFFFFFFF"), bevelDp = 1.5f, accentShift = true),
        KeyoraTheme("sage-mist", "Eucalyptus", c("#DCE5DE"), c("#F8FBF8"), c("#BCCBC0"), c("#17271E"), c("#8217271E"), c("#3517271E"), Color.TRANSPARENT, c("#E1EBE3"), c("#2E6B4F"), c("#FFFFFF"), c("#1817271E"), bg2 = c("#CCD8CF"), sheen = c("#FFFFFFFF"), bevelDp = 1.5f, accentShift = true),
        KeyoraTheme("blush-cloud", "Rosé Quartz", c("#F0E2E4"), c("#FFFAFA"), c("#DDC5CA"), c("#30191F"), c("#8030191F"), c("#3330191F"), Color.TRANSPARENT, c("#F4E6E9"), c("#B05570"), c("#FFFFFF"), c("#1830191F"), bg2 = c("#E4D0D6"), sheen = c("#FFFFFFFF"), bevelDp = 1.5f, accentShift = true),
        KeyoraTheme("sky-frost", "Glacier", c("#DEE8F0"), c("#F8FBFE"), c("#BCCDDA"), c("#102233"), c("#80102233"), c("#33102233"), Color.TRANSPARENT, c("#E2ECF4"), c("#2F74B5"), c("#FFFFFF"), c("#18102233"), bg2 = c("#CCDAE6"), sheen = c("#FFFFFFFF"), bevelDp = 1.5f, accentShift = true),
        KeyoraTheme("liquid-glass", "Prism", c("#E4EAFF"), c("#B8FFFFFF"), c("#7AFFFFFF"), c("#141833"), c("#7D141833"), Color.TRANSPARENT, c("#99FFFFFF"), c("#F2FFFFFF"), c("#5B5BF0"), c("#FFFFFF"), c("#1A141833"), bg2 = c("#F1E4FA"), sheen = c("#FFFFFFFF")),
        // Dark
        KeyoraTheme("ios-dark", "Graphite", c("#242427"), c("#434347"), c("#2E2E32"), c("#F4F4F6"), c("#6CFFFFFF"), c("#80000000"), Color.TRANSPARENT, c("#5C5C61"), c("#5E9BFF"), c("#0A1024"), c("#18FFFFFF"), bg2 = c("#18181A"), sheen = c("#1AFFFFFF"), bevelDp = 1.5f, accentShift = true),
        KeyoraTheme("oled-pure", "Void", c("#000000"), c("#121214"), c("#09090B"), c("#F4F4F5"), c("#59FFFFFF"), Color.TRANSPARENT, c("#1CFFFFFF"), c("#232327"), c("#F4F4F5"), c("#09090B"), c("#18FFFFFF")),
        KeyoraTheme("obsidian", "Midnight Ink", c("#0E1426"), c("#1D2540"), c("#151C33"), c("#E8ECFA"), c("#64E8ECFA"), c("#80000000"), Color.TRANSPARENT, c("#2C3758"), c("#7FA4FF"), c("#0A1024"), c("#15FFFFFF"), bg2 = c("#080B17"), sheen = c("#16FFFFFF"), bevelDp = 1.5f, accentShift = true),
        KeyoraTheme("midnight-plum", "Amethyst", c("#1D1429"), c("#2E2240"), c("#231A32"), c("#F3EDFB"), c("#63F3EDFB"), c("#80000000"), Color.TRANSPARENT, c("#40315A"), c("#C6A8FF"), c("#1A0F2B"), c("#15FFFFFF"), bg2 = c("#110B19"), sheen = c("#16FFFFFF"), bevelDp = 1.5f, accentShift = true),
        KeyoraTheme("nord-slate", "Titanium", c("#2C2D31"), c("#47494F"), c("#36383D"), c("#EEEDEA"), c("#7EEEEDEA"), c("#80000000"), Color.TRANSPARENT, c("#5E6068"), c("#D9C3A0"), c("#231B10"), c("#16FFFFFF"), bg2 = c("#1D1E21"), sheen = c("#22FFFFFF"), bevelDp = 1.5f, accentShift = true),
        KeyoraTheme("espresso", "Espresso", c("#211B17"), c("#352C26"), c("#29221D"), c("#F5EDE3"), c("#66F5EDE3"), c("#80000000"), Color.TRANSPARENT, c("#463B33"), c("#E3A869"), c("#22160A"), c("#15FFFFFF"), bg2 = c("#15110E"), sheen = c("#14FFFFFF"), bevelDp = 1.5f, accentShift = true),
        // Glass and expressive
        KeyoraTheme("liquid-glass-2", "Liquid Glass", c("#E4E7ED"), c("#DCFFFFFF"), c("#94FFFFFF"), c("#111318"), c("#79111318"), c("#2010141E"), c("#F0FFFFFF"), c("#FFFFFFFF"), c("#0066DB"), c("#FFFFFF"), c("#16111318"), bg2 = c("#DDE1E8"), sheen = c("#FFFFFFFF"), glass = true, borderDp = 1f, accentShift = true),
        KeyoraTheme("liquid-glass-dark", "Liquid Glass Dark", c("#16171A"), c("#36FFFFFF"), c("#1EFFFFFF"), c("#F5F7FA"), c("#80F5F7FA"), c("#60000000"), c("#38FFFFFF"), c("#54FFFFFF"), c("#0A84FF"), c("#0A1024"), c("#1AFFFFFF"), bg2 = c("#111215"), sheen = c("#4DFFFFFF"), glass = true, borderDp = 1f, accentShift = true),
        KeyoraTheme("neon-tokyo", "Neon Tokyo", c("#0A0614"), c("#120B22"), c("#0C0718"), c("#F8E9FF"), c("#80F8E9FF"), Color.TRANSPARENT, c("#80FF2D95"), c("#2A1846"), c("#00F0FF"), c("#001417"), c("#1FFF2D95"), bg2 = c("#050310"), bgMid = c("#140A2A")),
        KeyoraTheme("paper", "Paper", c("#F2EBD9"), c("#FCF8EF"), c("#E3D8C2"), c("#28221B"), c("#8328221B"), c("#2228221B"), c("#3028221B"), c("#EAE0CB"), c("#2B251D"), c("#FCF8EF"), c("#2028221B"), bg2 = c("#EAE1CC"), sheen = c("#A8FFFFFF"), borderDp = 0.9f, decor = "paper", bevelDp = 1.6f, bevelColor = c("#D5C8B0"), accentShift = true, sound = "typewriter"),
        KeyoraTheme("high-contrast", "High Contrast", c("#000000"), c("#000000"), c("#262626"), c("#FFFFFF"), c("#FFFFFF"), Color.TRANSPARENT, c("#FFFFFF"), c("#5A5A5A"), c("#FFE600"), c("#000000"), c("#66FFFFFF"), borderDp = 1.4f, accentShift = true),
        KeyoraTheme("terminal", "Terminal", c("#050805"), c("#0B140B"), c("#081008"), c("#39FF7A"), c("#6839FF7A"), Color.TRANSPARENT, c("#3339FF7A"), c("#143214"), c("#39FF7A"), c("#021006"), c("#1A39FF7A"), sound = "mechanical"),
        // From Bangladesh
        KeyoraTheme("shapla", "Shapla", c("#FBE9EF"), c("#FFFDFE"), c("#EBC4D1"), c("#3A1424"), c("#7F3A1424"), c("#2E3A1424"), Color.TRANSPARENT, c("#F5DCE5"), c("#2E7D4F"), c("#FFFFFF"), c("#183A1424"), bg2 = c("#F3D3DE"), sheen = c("#FFFFFFFF"), bevelDp = 1.5f, accentShift = true),
        KeyoraTheme("padma", "Padma", c("#0E3B4A"), c("#1B5163"), c("#134352"), c("#E6F6F8"), c("#7EE6F6F8"), c("#70000000"), Color.TRANSPARENT, c("#2A6A7E"), c("#F4C95D"), c("#2A1E00"), c("#18FFFFFF"), bg2 = c("#072530"), sheen = c("#1AFFFFFF"), bevelDp = 1.5f, accentShift = true, sound = "drop"),
        KeyoraTheme("krishnachura", "Krishnachura", c("#3A0F0A"), c("#5A1E14"), c("#451710"), c("#FFEDE6"), c("#6BFFEDE6"), c("#70000000"), Color.TRANSPARENT, c("#7A2C1E"), c("#FF5A36"), c("#1F0705"), c("#18FFFFFF"), bg2 = c("#1F0705"), sheen = c("#1FFFFFFF"), bevelDp = 1.5f, accentShift = true),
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
        KeyoraTheme("bubblegum", "Bubblegum", c("#FDF2F6"), c("#FCD1E1"), c("#F6BED6"), c("#3A182B"), c("#8A3A182B"), c("#228C3260"), c("#66D1729F"), c("#F9DFEC"), c("#D62F7B"), c("#FFFFFF"), c("#1A3A182B"), bg2 = c("#F4E1EE"),
            palette = intArrayOf(c("#FCD1E1"), c("#FFE0D4"), c("#F5C7E8"), c("#FFEBF2"), c("#E4DCF7"), c("#F8BBD4")),
            sheen = c("#E6FFFFFF"), glass = true, borderDp = 1.1f, pillKeys = true, decor = "clouds", keyTexture = "jelly", face = true, accentShift = true),
        KeyoraTheme("blue-ribbon", "Blue Ribbon", c("#FFFFFF"), c("#D8ECFF"), c("#A9D3F0"), c("#14253A"), c("#9914253A"), Color.TRANSPARENT, c("#1B2733"), c("#BFDDF5"), c("#2F6FD6"), c("#FFFFFF"), c("#1A14253A"), bg2 = c("#F2F8FF"),
            palette = intArrayOf(c("#D8ECFF"), c("#A9D3F0"), c("#E9F5FF"), c("#BFE0F7")), borderDp = 1.5f, decor = "ribbon", patterned = true),
        KeyoraTheme("clover-jelly", "Clover Jelly", c("#F9FCF5"), c("#CCE8B5"), c("#B2DDA2"), c("#1E3824"), c("#951E3824"), c("#203F6E42"), c("#8073AB6D"), c("#DDF2CC"), c("#83C47E"), c("#132B19"), c("#1A1E3824"), bg2 = c("#EAF4E2"),
            palette = intArrayOf(c("#C4E6AD"), c("#DCEFC2"), c("#B5E2C3"), c("#E6F2C6"), c("#C8E8D4"), c("#D5ECC0")),
            sheen = c("#E6FFFFFF"), glass = true, borderDp = 1.1f, roundFn = true, pillKeys = true, decor = "clover", keyTexture = "jelly", accentShift = true),
        KeyoraTheme("comic-doodle", "Comic Doodle", c("#FBF8F3"), c("#FFFDF9"), c("#FBE8EE"), c("#1F1C24"), c("#8C1F1C24"), c("#1A1F1C24"), c("#1F1C24"), c("#F1ECE3"), c("#F7A8BE"), c("#1F1C24"), c("#181F1C24"), bg2 = c("#F2ECE2"),
            palette = intArrayOf(c("#FFFDF9"), c("#FFFDF9"), c("#FFFDF9"), c("#FCE7EE"), c("#FFFDF9"), c("#E5F1FC"), c("#FFFDF9"), c("#FFF4CC"), c("#FFFDF9"), c("#E6F4EC")),
            sheen = c("#B0FFFFFF"), borderDp = 1.45f, dashedBorder = true, pillKeys = true, decor = "doodle", keyTexture = "doodle", bevelDp = 2.0f, bevelColor = c("#1F1C24"), accentShift = true),
        KeyoraTheme("plush-pink", "Plush Pink", c("#F7D8DE"), c("#FCEBEF"), c("#F4CDD6"), c("#3D272C"), c("#8B3D272C"), c("#298C4A58"), c("#26FFFFFF"), c("#F1D0D8"), c("#F0A3B6"), c("#3D272C"), c("#183D272C"), bg2 = c("#EBC4CC"),
            palette = intArrayOf(c("#FCE9EC"), c("#F9DCE2"), c("#FDF1EB"), c("#F8D5DD"), c("#FAECEF")),
            sheen = c("#CCFFFFFF"), borderDp = 0.8f, roundFn = true, pillKeys = true, decor = "plush", keyTexture = "plush", bevelDp = 1.4f, bevelColor = c("#DEB2BC"), accentShift = true),
        // Bangladeshi craft and nature. The ids are from the themes these replaced, so a saved choice keeps working
        KeyoraTheme("crimson-web", "Jamdani", c("#1E1116"), c("#EB38222B"), c("#EB4C2833"), c("#F8EBDD"), c("#9EF8EBDD"), Color.TRANSPARENT, c("#40E9B66B"), c("#6B3442"), c("#C8324A"), c("#FFFFFF"), c("#1AF8EBDD"), bg2 = c("#140A0E"),
            sheen = c("#1FFFFFFF"), decor = "jamdani", accentShift = true),
        KeyoraTheme("arc-armor", "Rickshaw", c("#55C2B5"), c("#FFF3D6"), c("#F7BE3B"), c("#3A120C"), c("#A63A120C"), c("#333A120C"), c("#C93A22"), c("#FFDF9E"), c("#C93A22"), c("#FFFFFF"), c("#263A120C"), bg2 = c("#3FAFA4"),
            borderDp = 1.3f, decor = "rickshaw", accentShift = true),
        KeyoraTheme("steel-sovereign", "Sundarban", c("#12261D"), c("#EB234435"), c("#EB2F5742"), c("#EAF3E6"), c("#99EAF3E6"), Color.TRANSPARENT, c("#1FEAF3E6"), c("#3F7259"), c("#E6A93C"), c("#241803"), c("#1AEAF3E6"), bg2 = c("#0A1711"),
            sheen = c("#24FFFFFF"), decor = "mangrove", accentShift = true),
        KeyoraTheme("matcha-night", "Aurora", c("#0D1F24"), c("#2A1E3A4A"), c("#1A0E2A33"), c("#E9FBF8"), c("#5DE9FBF8"), Color.TRANSPARENT, c("#1FFFFFFF"), c("#3A5E7A8A"), c("#5EEAD4"), c("#04201C"), c("#18FFFFFF"), bg2 = c("#17122F"), sheen = c("#26FFFFFF"))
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
        val darkInk = c("#10131A")
        val accentFg = if (ColorUtils.calculateContrast(Color.WHITE, accent) >= ColorUtils.calculateContrast(darkInk, accent)) Color.WHITE else darkInk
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
