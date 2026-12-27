package com.drdisagree.teledrive.core.cast

import com.drdisagree.teledrive.core.video.StallDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InsideTextTest {
    @Test
    fun `an srt line keeps its text and its length`() {
        val cue = cueOf("application/x-subrip", "1\n00:00:00,000 --> 00:00:02,500\nOlá\n\n<i>mundo</i>\u0000", 60_000)
        assertEquals(Cue(60_000, 62_500, "Olá\n<i>mundo</i>"), cue)
    }

    @Test
    fun `an ssa line loses its codes and keeps its commas`() {
        val cue = cueOf("text/x-ssa", "Dialogue: 0:00:00:00,0:00:01:50,7,0,Default,,0,0,0,,{\\i1}Sim, claro\\Nque sim", 1_000)
        assertEquals(Cue(1_000, 2_500, "Sim, claro\nque sim"), cue)
    }

    @Test
    fun `nothing to show is no line`() {
        assertNull(cueOf("application/x-subrip", "1\n00:00:00,000 --> 00:00:02,500\n  \n", 0))
        assertNull(cueOf("application/x-subrip", "", 0))
    }

    @Test
    fun `lines become webvtt`() =
        assertEquals("WEBVTT\n\n01:00:01.005 --> 01:00:02.000\na\n\n", vttOf(listOf(Cue(3_601_005, 3_602_000, "a"))))

    @Test
    fun `the parts read join when they touch`() {
        val cover = Cover()
        cover.add(0, 10); cover.add(20, 30)
        assertEquals(10, cover.endFrom(5))
        assertEquals(15, cover.endFrom(15))
        cover.add(10, 20)
        assertEquals(30, cover.endFrom(0))
    }

    @Test
    fun `the time asleep is not a stall`() {
        val stall = StallDetector()
        assertFalse(stall.update(1_000, 0, waiting = false, playing = true))
        for (t in 1_500L..9_000L step 500) assertFalse(stall.update(t, t - 1_000, waiting = false, playing = true))
        assertFalse(stall.update(9_500, 8_500, waiting = true, playing = true))
        // The app was closed for a minute: it only counts from now on.
        assertFalse(stall.update(70_000, 8_500, waiting = true, playing = true))
        assertFalse(stall.update(70_500, 8_500, waiting = true, playing = true))
        var stalled = false
        for (t in 71_000L..80_000L step 500) stalled = stalled || stall.update(t, 8_500, waiting = true, playing = true)
        assertTrue(stalled)
    }
}
