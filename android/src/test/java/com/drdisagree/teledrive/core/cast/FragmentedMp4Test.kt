package com.drdisagree.teledrive.core.cast

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class FragmentedMp4Test {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
    private fun data(n: Int) = ByteArray(n) { it.toByte() }

    /** The same input as the reference writer, whose files were checked with ffmpeg and Chrome. */
    @Test
    fun `gives the same bytes as the reference`() {
        val mp4 = FragmentedMp4(1920, 804, bytes(0x67, 100, 0, 41, 1, 2, 3), listOf(bytes(0x68, 9, 8)), 48000, 192000, 3_600_000)
        val out = ByteArrayOutputStream()
        out.write(mp4.header())
        listOf(0L, 125000, 42000, 83000, 250000, 167000, 208000).forEachIndexed { i, pts -> mp4.addVideo(pts, i == 0, data(10 + i)) }
        for (i in 0 until 5) mp4.addAudio(i * 1024L + 7, data(20 + i))
        out.write(mp4.flush())
        mp4.addVideo(292000, true, data(3))
        out.write(mp4.flush())
        mp4.addAudio(9000, data(4))
        out.write(mp4.flush())
        assertEquals(1816, out.size())
        val sha = MessageDigest.getInstance("SHA-256").digest(out.toByteArray()).joinToString("") { "%02x".format(it) }
        assertEquals("25ed7b291756504ad51113360511bae7687464f8976b5627e0be84613ef899aa", sha)
    }

    @Test
    fun `start codes become lengths`() {
        val nals = splitNals(bytes(0, 0, 0, 1, 0x67, 5, 0xff, 0, 0, 1, 0x65, 0, 0, 3, 1, 0, 0, 0, 1, 0x41, 0x80))
        assertEquals(3, nals.size)
        assertArrayEquals(bytes(0x65, 0, 0, 3, 1), nals[1])
        assertArrayEquals(bytes(0, 0, 0, 2, 0x41, 0x80), withLengths(nals.drop(2)))
    }

    @Test
    fun `sound is mixed down to two channels`() {
        assertArrayEquals(shortArrayOf(5, 5, 7, 7), toStereo(shortArrayOf(5, 7), 2, 1))
        // Only the voices (centre): the same on both sides. The bass channel is left out.
        val mixed = toStereo(shortArrayOf(0, 0, 10000, 9000, 0, 0), 1, 6)
        assertEquals(mixed[0], mixed[1])
        assertEquals(2929, mixed[0].toInt())
        // Everything at full volume does not overflow.
        near(32767, toStereo(ShortArray(8) { 32767 }, 1, 8)[0].toInt(), 40)
    }

    private fun near(expected: Int, actual: Int, by: Int) = org.junit.Assert.assertEquals(expected.toDouble(), actual.toDouble(), by.toDouble())
}
