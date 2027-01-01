package com.arx.cloudnest

import org.junit.Assert.assertEquals
import org.junit.Test

class VersionTest {
    @Test
    fun versionCodeIs200() {
        assertEquals(200, BuildConfig.VERSION_CODE)
    }

    @Test
    fun versionNameIs200() {
        assertEquals("2.0.0", BuildConfig.VERSION_NAME)
    }
}
