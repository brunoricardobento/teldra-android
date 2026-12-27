package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CastMkvTest {
    private fun fits(video: String?, codecs: String?, audio: String?, model: String = "Chromecast") =
        mkvFitsCast(video, codecs, audio, model)

    @Test
    fun `h264 with aac goes as it is`() {
        assertTrue(fits("video/avc", "avc1.640028", "audio/mp4a-latm"))
        assertTrue(fits("video/avc", null, null))
    }

    @Test
    fun `sound the Chromecast cannot play needs converting`() {
        for (audio in listOf("audio/ac3", "audio/eac3", "audio/vnd.dts", "audio/true-hd")) {
            assertFalse(audio, fits("video/avc", "avc1.640028", audio))
        }
    }

    @Test
    fun `10 bit h264 needs converting`() = assertFalse(fits("video/avc", "avc1.6E0028", "audio/mp4a-latm"))

    @Test
    fun `hevc only goes to devices known to play it`() {
        assertFalse(fits("video/hevc", "hvc1.1.6.L120", "audio/mp4a-latm"))
        assertTrue(fits("video/hevc", "hvc1.1.6.L120", "audio/mp4a-latm", "Chromecast Ultra"))
    }

    @Test
    fun `unknown picture needs converting`() = assertFalse(fits(null, null, "audio/mp4a-latm"))
}
