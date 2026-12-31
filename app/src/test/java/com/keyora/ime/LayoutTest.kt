package com.keyora.ime

import com.keyora.ime.theme.KeyoraPrefs
import com.keyora.ime.ui.barCentres
import com.keyora.ime.ui.floatShare
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutTest {
    @Test fun landscapeStartsFullAndOldChoicesAreKept() {
        fun layout(game: Boolean = false, landscape: Boolean = false, oneHand: Int = 0, split: Boolean = false) =
            KeyoraPrefs.defaultLayout(game, landscape, oneHand, split)
        assertEquals(KeyoraPrefs.FULL, layout())
        assertEquals(KeyoraPrefs.FULL, layout(landscape = true))
        assertEquals(KeyoraPrefs.SPLIT, layout(landscape = true, split = true))
        assertEquals(KeyoraPrefs.RIGHT, layout(oneHand = 2))
        assertEquals("one hand stays upright", KeyoraPrefs.FULL, layout(landscape = true, oneHand = 2))
        assertEquals(KeyoraPrefs.FLOAT, layout(game = true, landscape = true, split = true))
    }

    @Test fun floatingKeyboardStaysInTheFreeSpace() {
        assertEquals(0.5f, floatShare(100f, 200f, 10f), 0f)
        assertEquals("snaps to the start", 0f, floatShare(9f, 200f, 10f), 0f)
        assertEquals("snaps to the end", 1f, floatShare(195f, 200f, 10f), 0f)
        assertEquals("dragged past the edge", 1f, floatShare(900f, 200f, 10f), 0f)
        assertEquals("no room to move", 0f, floatShare(50f, 0f, 10f), 0f)
    }

    @Test fun toolbarTogetherStartsAtTheLeft() {
        val centres = barCentres(5, 900f, 24f, 48f, together = true)
        assertEquals(5, centres.size)
        assertEquals(24f, centres[0], 0f)
        assertTrue(centres.zipWithNext().all { (a, b) -> b > a })
        assertTrue("left half only", centres.last() < 450f)
    }
}
