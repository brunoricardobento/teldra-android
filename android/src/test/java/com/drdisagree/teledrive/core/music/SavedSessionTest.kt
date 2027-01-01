package com.drdisagree.teledrive.core.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class SavedSessionTest {
    private val film = MusicTrack("http://192.168.1.20:40001/token/7f3c.mkv", "Film.2025.1080p.mkv")
    private val photo = MusicTrack("tv:3", "tv:3")
    private val a = MusicTrack("a1", "/Music/A.mp3")
    private val b = MusicTrack("gd:b2", "/Music/B.mp3")

    private fun saved(index: Int, vararg tracks: MusicTrack) = SavedSession(tracks.toList(), index, 5_000, false, RepeatMode.OFF)

    @Test
    fun `a film left by the TV is not a list to resume`() = assertNull(saved(0, film).onlyMusic())

    @Test
    fun `a list of music stays as it was`() = saved(1, a, b).let { assertSame(it, it.onlyMusic()) }

    @Test
    fun `the song and its place are kept when something else is taken out`() {
        val out = saved(2, film, photo, b, a).onlyMusic()!!
        assertEquals(listOf(b, a), out.tracks)
        assertEquals(0, out.index)
        assertEquals(5_000, out.positionMs)
    }

    @Test
    fun `on something else, it starts at the first song`() {
        val out = saved(1, a, film).onlyMusic()!!
        assertEquals(0, out.index)
        assertEquals(0, out.positionMs)
    }
}
