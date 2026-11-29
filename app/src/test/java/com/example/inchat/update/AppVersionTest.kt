package com.example.inchat.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppVersionTest {
    @Test
    fun comparesNumericComponentsRatherThanText() {
        assertEquals(1, AppVersion.parse("1.10")!!.compareTo(AppVersion.parse("1.9")!!))
        assertEquals(-1, AppVersion.parse("v2.0.0")!!.compareTo(AppVersion.parse("2.1")!!))
    }

    @Test
    fun missingTrailingComponentsAreTreatedAsZero() {
        assertEquals(0, AppVersion.parse("1.2")!!.compareTo(AppVersion.parse("v1.2.0")!!))
    }

    @Test
    fun acceptsStableVersionTagsAndRejectsUnclearTags() {
        assertEquals("1.2.3", AppVersion.parse("v1.2.3")!!.toString())
        assertNull(AppVersion.parse("release-1.2.3"))
        assertNull(AppVersion.parse("1.2.3-beta"))
        assertNull(AppVersion.parse("latest"))
    }
}
