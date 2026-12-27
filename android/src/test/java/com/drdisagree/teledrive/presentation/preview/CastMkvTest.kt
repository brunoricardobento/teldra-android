package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Test

class CastMkvTest {
    private fun plan(video: String?, codecs: String?, audio: String?, model: String = "Chromecast", name: String = "a.mkv", index: Int = 0, channels: Int = 2) =
        castPlan(name, video, codecs, audio, index, model, channels)

    @Test
    fun `h264 with aac goes as it is`() {
        assertEquals(CastPlan.DIRECT, plan("video/avc", "avc1.640028", "audio/mp4a-latm"))
        assertEquals(CastPlan.DIRECT, plan("video/avc", null, null))
        assertEquals(CastPlan.DIRECT, plan("video/avc", null, "audio/mp4a-latm", name = "a.mp4"))
    }

    @Test
    fun `only the sound is converted when only the sound is the problem`() {
        for (audio in listOf("audio/ac3", "audio/eac3", "audio/eac3-joc", "audio/vnd.dts", "audio/true-hd")) {
            assertEquals(audio, CastPlan.SOUND, plan("video/avc", "avc1.640028", audio))
        }
    }

    @Test
    fun `sound with more than two channels is converted`() =
        assertEquals(CastPlan.SOUND, plan("video/avc", null, "audio/mp4a-latm", channels = 6))

    @Test
    fun `tracks go in the order of the file`() {
        assertEquals(listOf("1", "2", "10"), listOf("10", "2", "1").sortedWith(::compareFileOrder))
        assertEquals("abc", externalSubtitleFile("1:abc#0"))
        assertEquals("local~1", externalSubtitleFile("local~1#-500"))
        assertEquals("x:y~z", externalSubtitleFile("2:x:y~z#0"))
        assertEquals(null, externalSubtitleFile("0:3"))
        assertEquals(null, externalSubtitleFile(null))
        assertEquals(listOf("0:1", "0:2", "1:0"), listOf("1:0", "0:2", "0:1").sortedWith(::compareFileOrder))
    }

    @Test
    fun `another sound track goes by itself`() {
        assertEquals(CastPlan.SOUND, plan("video/avc", null, "audio/mp4a-latm", index = 1))
        assertEquals(CastPlan.VLC, plan("video/hevc", null, "audio/mp4a-latm", index = 1, name = "a.mp4"))
    }

    @Test
    fun `a picture the Chromecast cannot play goes through VLC`() {
        assertEquals(CastPlan.VLC, plan("video/avc", "avc1.6E0028", "audio/mp4a-latm"))
        assertEquals(CastPlan.VLC, plan("video/hevc", "hvc1.1.6.L120", "audio/mp4a-latm"))
        assertEquals(CastPlan.VLC, plan(null, null, "audio/mp4a-latm"))
        assertEquals(CastPlan.DIRECT, plan("video/hevc", "hvc1.1.6.L120", "audio/mp4a-latm", "Chromecast Ultra"))
    }

    @Test
    fun `outside mkv the TV is asked first`() =
        assertEquals(CastPlan.DIRECT, plan("video/hevc", null, "audio/mp4a-latm", name = "a.mp4"))
}
