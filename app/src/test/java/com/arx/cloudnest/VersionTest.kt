package com.arx.cloudnest

import org.junit.Assert.assertEquals
import org.junit.Test

class VersionTest {
    @Test
    fun versionCodeIs240() {
        assertEquals(240, BuildConfig.VERSION_CODE)
    }

    @Test
    fun versionNameIs240() {
        assertEquals("2.4.0", BuildConfig.VERSION_NAME)
    }
}
