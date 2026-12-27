package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Test

class CastMkvTest {
    private fun plan(video: String?, codecs: String?, audio: String?, model: String = "Chromecast", name: String = "a.mkv", index: Int = 0) =
        castPlan(name, video, codecs, audio, index, model)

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
