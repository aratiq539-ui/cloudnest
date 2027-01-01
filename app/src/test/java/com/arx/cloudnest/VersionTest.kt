package com.arx.cloudnest

import org.junit.Assert.assertEquals
import org.junit.Test

class VersionTest {
    @Test
    fun versionCodeIs210() {
        assertEquals(210, BuildConfig.VERSION_CODE)
    }

    @Test
    fun versionNameIs210() {
        assertEquals("2.1.0", BuildConfig.VERSION_NAME)
    }
}
