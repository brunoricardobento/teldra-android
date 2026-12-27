package com.drdisagree.teledrive.core.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CastRemoteTest {
    @Test
    fun `the device is the same with the model VLC adds`() {
        assertTrue(isSameCastDevice("Living room (Chromecast)", "Living room"))
        assertTrue(isSameCastDevice("Living room", "living room"))
        assertFalse(isSameCastDevice("Living room 2 (Chromecast)", "Living room"))
    }

    @Test
    fun `only the model is removed`() = assertEquals("TV (upstairs)", castFriendlyName("TV (upstairs) (Chromecast Ultra)"))
}
