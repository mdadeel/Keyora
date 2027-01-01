package com.keyora.ime

import com.keyora.ime.data.BackupPrefs
import com.keyora.ime.theme.KeyoraPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BackupPrefsTest {
    @Test fun skipsSettingsSavedWithAnotherType() {
        val restored = BackupPrefs.restorable(
            mapOf(
                "key_height_dp" to "48",
                "auto_correct" to 1,
                "haptic_level" to 2.5f,
                "learned_words" to "teh",
                "theme_id" to "night",
                "key_font_scale" to 1.1f,
                "show_num_row" to true,
                "hold_delay" to 2,
                "learned_words_unused" to 3,
            )
        )
        assertEquals(
            mapOf("theme_id" to "night", "key_font_scale" to 1.1f, "show_num_row" to true, "hold_delay" to 2, "learned_words_unused" to 3),
            restored
        )
    }

    @Test fun keepsAWholeGoodBackupAsItIs() {
        val good = mapOf(
            "languages" to "en banglish bn",
            "key_height_dp" to 52f,
            "last_clip_copy_at" to 1_700_000_000_000L,
            "learned_words" to setOf("keyora", "ami"),
            "clip_retention_hours" to 24,
            "incognito" to false,
        )
        assertEquals(good, BackupPrefs.restorable(good))
    }

    @Test fun layoutsPerLanguageMustBeText() {
        val restored = BackupPrefs.restorable(mapOf("layout_de" to "qwertz", "layout_fr" to 3))
        assertEquals(mapOf("layout_de" to "qwertz"), restored)
    }

    @Test fun aWordSetMustHoldOnlyText() {
        assertFalse(BackupPrefs.Type.STRING_SET.matches(setOf("ami", 2)))
        assertTrue(BackupPrefs.Type.STRING_SET.matches(emptySet<String>()))
        // An Int is never taken for a Long, or a Float for an Int
        assertFalse(BackupPrefs.Type.LONG.matches(5))
        assertFalse(BackupPrefs.Type.INT.matches(5f))
    }

    @Test fun sizesAreCheckedForEveryWayThePhoneIsHeld() {
        for (key in KeyoraPrefs.SLOT_KEYS) for (slot in KeyoraPrefs.SLOTS)
            assertTrue(key + slot, BackupPrefs.typeOf(key + slot) != null)
        assertEquals(mapOf("key_height_dp_land" to 40f), BackupPrefs.restorable(mapOf("key_height_dp_land" to 40f, "bar_mode_game" to "1")))
    }

    // A setting added to KeyoraPrefs without a type here would be restored unchecked
    @Test fun knowsTheTypeOfEverySettingKeyoraReads() {
        val source = File("src/main/java/com/keyora/ime/theme/KeyoraPrefs.kt").readText()
        val reads = Regex("""sp\.get(Boolean|Int|Long|Float|StringSet|String)\("([a-z0-9_]+)"""").findAll(source).toList()
        assertTrue("found no settings in KeyoraPrefs.kt", reads.size > 40)
        val types = mapOf(
            "Boolean" to BackupPrefs.Type.BOOLEAN,
            "Int" to BackupPrefs.Type.INT,
            "Long" to BackupPrefs.Type.LONG,
            "Float" to BackupPrefs.Type.FLOAT,
            "String" to BackupPrefs.Type.STRING,
            "StringSet" to BackupPrefs.Type.STRING_SET,
        )
        for (read in reads) {
            val (type, key) = read.destructured
            assertEquals(key, types.getValue(type), BackupPrefs.typeOf(key))
        }
    }
}
