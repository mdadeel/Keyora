package com.keyora.ime

import com.keyora.ime.settings.SettingsRoute
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsRouteTest {
    /** The keyboard, notifications and saved state all name pages by key. */
    @Test fun everyPageOpensByItsOwnKey() {
        SettingsRoute.entries.forEach { assertEquals(it, SettingsRoute.fromKey(it.key)) }
        assertEquals(SettingsRoute.VAULT, SettingsRoute.fromKey("vault"))
        assertEquals(SettingsRoute.PREFERENCES, SettingsRoute.fromKey("preferences"))
        assertEquals(SettingsRoute.HOME, SettingsRoute.fromKey("gone"))
    }
}
