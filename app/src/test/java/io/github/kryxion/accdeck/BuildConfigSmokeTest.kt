package io.github.kryxion.accdeck

import org.junit.Assert.assertEquals
import org.junit.Test

class BuildConfigSmokeTest {

    @Test
    fun applicationId_matchesAccDeckPackage() {
        assertEquals("io.github.kryxion.accdeck", BuildConfig.APPLICATION_ID)
    }
}
