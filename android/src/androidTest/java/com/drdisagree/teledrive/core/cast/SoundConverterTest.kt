package com.drdisagree.teledrive.core.cast

import android.net.Uri
import androidx.media3.datasource.FileDataSource
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Converts the films in the test assets (made by the build with ffmpeg) and leaves the results to be checked. */
@RunWith(AndroidJUnit4::class)
class SoundConverterTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val assets = InstrumentationRegistry.getInstrumentation().context.assets

    private fun convert(name: String, audio: Int, atMs: Long, out: String, id: Int = 0) {
        assumeTrue(assets.list("")!!.contains(name))
        val film = File(context.filesDir, name)
        assets.open(name).use { i -> film.outputStream().use { i.copyTo(it) } }
        val converter = SoundConverter(FileDataSource.Factory(), Uri.fromFile(film), audio, id)
        val start = converter.startUs(atMs)
        assertNotNull(start)
        assertTrue("start $start", start!! <= atMs * 1000 && start > atMs * 1000 - 3_000_000)
        val began = System.currentTimeMillis()
        File(context.filesDir, out).outputStream().use { converter.write(start, 40_000, it) }
        println("TELDRA $out start=$start ms=${System.currentTimeMillis() - began}")
        File(context.filesDir, "$out.start").writeText("$start")
        assertTrue(File(context.filesDir, out).length() > 100_000)
    }

    @Test fun eac3FromTheBeginning() = convert("eac3.mkv", 0, 0, "eac3-0.mp4")
    @Test fun eac3FromTheMiddle() = convert("eac3.mkv", 0, 17_000, "eac3-17.mp4")
    @Test fun dts() = convert("dts.mkv", 0, 9_000, "dts-9.mp4")
    @Test fun secondTrack() = convert("eac3.mkv", 1, 9_000, "aac-9.mp4")

    /** The number of the track counts more than its place. */
    @Test fun secondTrackByNumber() = convert("eac3.mkv", 0, 9_000, "num-9.mp4", id = 3)

    @Test fun subtitlesInsideTheFilm() {
        assumeTrue(assets.list("")!!.contains("eac3.mkv"))
        val film = File(context.filesDir, "text.mkv")
        assets.open("eac3.mkv").use { i -> film.outputStream().use { i.copyTo(it) } }
        for (id in 4..5) {
            val text = InsideText(FileDataSource.Factory(), Uri.fromFile(film), id)
            text.read(0)
            val vtt = text.vtt()
            assertTrue("track $id: $vtt", vtt.contains("00:00:05.000 --> 00:00:06.500\nLinha 1, sim"))
            assertTrue("track $id: $vtt", vtt.contains("00:00:35.000 --> 00:00:36.500\nLinha 7, sim"))
            assertTrue("track $id: ${text.cover.endFrom(0)}", text.cover.endFrom(0) > 36_000)
            // From the middle on: nothing of what is well behind.
            val later = InsideText(FileDataSource.Factory(), Uri.fromFile(film), id)
            later.read(20_000)
            assertTrue(later.vtt().contains("Linha 7, sim"))
            assertTrue(!later.vtt().contains("Linha 1, sim"))
        }
    }

    @Test fun aFilmWithoutThatTrackIsRefused() {
        assumeTrue(assets.list("")!!.contains("dts.mkv"))
        val film = File(context.filesDir, "one.mkv")
        assets.open("dts.mkv").use { i -> film.outputStream().use { i.copyTo(it) } }
        assertEquals(true, runCatching { SoundConverter(FileDataSource.Factory(), Uri.fromFile(film), 3).startUs(0) }.isFailure)
    }
}
