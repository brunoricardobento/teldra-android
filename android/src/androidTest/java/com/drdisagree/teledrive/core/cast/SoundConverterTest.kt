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

    private fun convert(name: String, audio: Int, atMs: Long, out: String) {
        assumeTrue(assets.list("")!!.contains(name))
        val film = File(context.filesDir, name)
        assets.open(name).use { i -> film.outputStream().use { i.copyTo(it) } }
        val converter = SoundConverter(FileDataSource.Factory(), Uri.fromFile(film), audio)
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

    @Test fun aFilmWithoutThatTrackIsRefused() {
        assumeTrue(assets.list("")!!.contains("dts.mkv"))
        val film = File(context.filesDir, "one.mkv")
        assets.open("dts.mkv").use { i -> film.outputStream().use { i.copyTo(it) } }
        assertEquals(true, runCatching { SoundConverter(FileDataSource.Factory(), Uri.fromFile(film), 3).startUs(0) }.isFailure)
    }
}
