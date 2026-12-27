package com.drdisagree.teledrive.core.cast

import android.media.MediaFormat
import android.net.Uri
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.inspector.MediaExtractorCompat
import java.nio.ByteBuffer
import java.util.TreeMap

/** One line of a subtitle, in film time. */
data class Cue(val startMs: Long, val endMs: Long, val text: String)

/** The parts of the film already read, in milliseconds. */
class Cover {
    private val parts = ArrayList<LongRange>()

    @Synchronized fun add(from: Long, to: Long) {
        if (to <= from) return
        val touching = parts.filter { it.first <= to && it.last >= from }
        parts.removeAll(touching.toSet())
        parts += minOf(from, touching.minOfOrNull { it.first } ?: from)..maxOf(to, touching.maxOfOrNull { it.last } ?: to)
    }

    /** How far it is read without a gap from [at]; [at] itself when that point was not read. */
    @Synchronized fun endFrom(at: Long): Long = parts.firstOrNull { at in it }?.last ?: at

    @Synchronized fun copy(): Cover = Cover().also { it.parts += parts }
}

/** The kinds of subtitle inside a film that can be sent as text (pictures, like PGS, cannot). */
internal val INSIDE_TEXT = setOf(
    MimeTypes.APPLICATION_SUBRIP, MimeTypes.TEXT_SSA, MimeTypes.TEXT_VTT, MimeTypes.APPLICATION_TX3G,
)

private val CLOCK = Regex("(\\d+):(\\d{2}):(\\d{2})[.,:](\\d{2,3})")

/**
 * The text of one sample, as the extractor gives it: a small file of its own, whose times count from
 * the sample's. Null when there is nothing to show.
 */
internal fun cueOf(mime: String, sample: String, timeMs: Long): Cue? {
    val clean = sample.trimEnd('\u0000')
    val times = CLOCK.findAll(clean).take(2).toList()
    if (times.size < 2) return null
    val (h, m, s, part) = times[1].destructured
    val length = (h.toLong() * 3600 + m.toLong() * 60 + s.toLong()) * 1000 + part.toLong() * (if (part.length == 2) 10 else 1)
    val rest = clean.substring(times[1].range.last + 1)
    val text = if (mime == MimeTypes.TEXT_SSA) {
        // ReadOrder, Layer, Style, Name, three margins, Effect, Text.
        val fields = rest.removePrefix(",").split(",", limit = 9)
        fields.getOrNull(8).orEmpty()
            .replace(Regex("\\{[^}]*\\}"), "").replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " ")
            .replace("&", "&amp;").replace("<", "&lt;")
    } else rest
    return tidy(text)?.let { Cue(timeMs, timeMs + length.coerceAtLeast(500), it) }
}

/** An empty line would end the subtitle there, and an arrow would look like a time. */
private fun tidy(text: String): String? =
    text.replace("\r", "").replace("-->", "->").lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n").ifEmpty { null }

internal fun vttOf(cues: Collection<Cue>): String = buildString {
    append("WEBVTT\n\n")
    fun clock(ms: Long) = "%02d:%02d:%02d.%03d".format(java.util.Locale.ROOT, ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, ms % 1000)
    cues.forEach { append(clock(it.startMs)).append(" --> ").append(clock(it.endMs)).append('\n').append(it.text).append("\n\n") }
}

/**
 * Reads the text of subtitle track [trackId] out of a film. The film has to be read for that, so it
 * comes little by little: [cover] says which parts are known.
 */
@UnstableApi
class InsideText(private val source: DataSource.Factory, private val uri: Uri, val trackId: Int) {
    private val cues = TreeMap<Long, MutableList<Cue>>()
    val cover = Cover()
    @Volatile private var run = 0

    @Synchronized private fun add(cue: Cue) {
        val same = cues.getOrPut(cue.startMs) { ArrayList(1) }
        if (cue !in same) same += cue
    }

    @Synchronized fun vtt(): String = vttOf(cues.values.flatten())

    fun stop() { run++ }

    /** Reads from [fromMs] to the end, or until [stop] or another call. Off the main thread. */
    fun read(fromMs: Long) {
        val mine = synchronized(this) { ++run }
        // The samples have to come as they are in the file, not already turned into pictures of text.
        val extractor = MediaExtractorCompat(DefaultExtractorsFactory().setTextTrackTranscodingEnabled(false), source)
        try {
            extractor.setDataSource(uri, 0)
            val track = (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).trackId() == trackId } ?: return
            val mime = extractor.getTrackFormat(track).getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime !in INSIDE_TEXT) return
            extractor.selectTrack(track)
            // The picture tells how far the reading is when nobody speaks for a while.
            val video = (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/") }
            if (video != null) extractor.selectTrack(video)
            if (fromMs > 0) extractor.seekTo(fromMs * 1000, MediaExtractorCompat.SEEK_TO_PREVIOUS_SYNC)
            var buffer = ByteBuffer.allocate(16 * 1024)
            var open: Cue? = null
            var last = fromMs
            while (run == mine && extractor.sampleTrackIndex >= 0) {
                val time = extractor.sampleTime / 1000
                if (extractor.sampleTrackIndex == track) {
                    val size = extractor.sampleSize.toInt()
                    if (buffer.capacity() < size) buffer = ByteBuffer.allocate(size)
                    val n = extractor.readSampleData(buffer, 0).coerceAtLeast(0)
                    val bytes = buffer.array().copyOf(n)
                    if (mime == MimeTypes.APPLICATION_TX3G) {
                        // Here each text lasts until the next one, which may be empty.
                        open?.let { add(it.copy(endMs = time)) }
                        val length = if (n >= 2) ((bytes[0].toInt() and 255) shl 8 or (bytes[1].toInt() and 255)).coerceAtMost(n - 2) else 0
                        open = tidy(String(bytes, 2.coerceAtMost(n), length, Charsets.UTF_8))?.let { Cue(time, time + 5_000, it) }
                    } else cueOf(mime, String(bytes, Charsets.UTF_8), time)?.let(::add)
                }
                // Frames are stored a little out of order: what counts is what is surely behind.
                if (time - 1_000 > last) { cover.add(fromMs, time - 1_000); last = time - 1_000 }
                if (!extractor.advance()) break
            }
            open?.let(::add)
            if (run == mine) finished = last
        } finally {
            extractor.release()
        }
    }

    /** Where the last complete reading stopped: the end of the film, unless Telegram failed. */
    @Volatile var finished = -1L
        private set

    /** The film is read up to its end from [fromMs] on. */
    fun complete(fromMs: Long) = cover.add(fromMs, Long.MAX_VALUE - 1)
}

/** The number the file gives to a track, or 0 when it has none. */
internal fun MediaFormat.trackId(): Int = if (containsKey(MediaFormat.KEY_TRACK_ID)) getInteger(MediaFormat.KEY_TRACK_ID) else 0
