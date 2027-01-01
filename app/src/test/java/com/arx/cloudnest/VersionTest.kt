package com.arx.cloudnest

import org.junit.Assert.assertEquals
import org.junit.Test

class VersionTest {
    @Test
    fun versionCodeIs231() {
        assertEquals(231, BuildConfig.VERSION_CODE)
    }

    @Test
    fun versionNameIs231() {
        assertEquals("2.3.1", BuildConfig.VERSION_NAME)
    }
}
