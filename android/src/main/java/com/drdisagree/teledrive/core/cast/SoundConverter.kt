package com.drdisagree.teledrive.core.cast

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.decoder.Decoder
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.decoder.SimpleDecoderOutputBuffer
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.inspector.MediaExtractorCompat
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Makes, as it is read, an MP4 with the film's own H.264 picture and its sound converted to AAC,
 * the same way the PC version does. Only the sound is work for the phone.
 */
@UnstableApi
class SoundConverter(
    private val source: DataSource.Factory,
    private val uri: Uri,
    /** The sound track to send, counting from 0 in the order of the file. */
    private val audioIndex: Int,
    /** The number the file gives to that track; 0 when it has none. It is what counts: the order can differ. */
    private val audioId: Int = 0,
) {

    private class Input(val extractor: MediaExtractorCompat, val video: Int, val audio: Int)

    private fun open(): Input {
        val extractor = MediaExtractorCompat(DefaultExtractorsFactory(), source)
        try {
            extractor.setDataSource(uri, 0)
            val formats = (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
            val mimes = formats.map { it.getString(MediaFormat.KEY_MIME).orEmpty() }
            val video = mimes.indexOfFirst { it.startsWith("video/") }
            val sounds = mimes.indices.filter { mimes[it].startsWith("audio/") }
            val audio = sounds.firstOrNull { audioId > 0 && formats[it].trackId() == audioId }
                // Some tracks are listed twice, once for older decoders.
                ?: sounds.distinctBy { i -> formats[i].trackId().takeIf { it > 0 } ?: -i - 1 }.getOrNull(audioIndex) ?: -1
            if (video < 0 || mimes[video] != MimeTypes.VIDEO_H264 || audio < 0) throw IOException("faixas: ${mimes.joinToString()}")
            extractor.selectTrack(video)
            extractor.selectTrack(audio)
            return Input(extractor, video, audio)
        } catch (e: Throwable) {
            extractor.release()
            throw e
        }
    }

    /** Where the picture can start at or before [atMs], or null when the file cannot jump there. */
    fun startUs(atMs: Long): Long? {
        val input = open()
        try {
            val ex = input.extractor
            if (atMs > 0) ex.seekTo(atMs * 1000, MediaExtractorCompat.SEEK_TO_PREVIOUS_SYNC)
            while (ex.sampleTrackIndex >= 0) {
                if (ex.sampleTrackIndex == input.video && ex.isKey()) {
                    return ex.sampleTime.takeIf { it > (atMs - MAX_BACK_MS) * 1000 }
                }
                if (!ex.advance()) break
            }
            return null
        } finally {
            input.extractor.release()
        }
    }

    private fun MediaExtractorCompat.isKey() = sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0

    /** Writes the film from the picture at [startUs] (see [startUs]) until its end, or until [out] closes. */
    fun write(startUs: Long, totalMs: Long, out: OutputStream) {
        var input = open()
        var sound: SoundTrack? = null
        try {
            val vf = input.extractor.getTrackFormat(input.video)
            val sets = (0..3).mapNotNull { vf.getByteBuffer("csd-$it") }.flatMap { b ->
                splitNals(ByteArray(b.remaining()).also { b.duplicate().get(it) })
            }
            val sps = sets.firstOrNull { it[0].toInt() and 31 == 7 && it.size > 3 } ?: throw IOException("sem SPS")
            val pps = sets.filter { it[0].toInt() and 31 == 8 }.ifEmpty { throw IOException("sem PPS") }
            val track = SoundTrack(input.extractor.getTrackFormat(input.audio), startUs)
            sound = track
            var mp4: FragmentedMp4? = null
            val waiting = ArrayList<Pair<Long, ByteArray>>()
            fun movie(): FragmentedMp4 = mp4 ?: run {
                val left = if (totalMs > 0) (totalMs - startUs / 1000).coerceAtLeast(0) + FragmentedMp4.LEAD_MS else 0L
                FragmentedMp4(vf.getInteger(MediaFormat.KEY_WIDTH), vf.getInteger(MediaFormat.KEY_HEIGHT), sps, pps, track.awaitRate(), BITRATE, left)
                    .also { mp4 = it; out.write(it.header()) }
            }
            // The rate of the sound is only certain once some of it is decoded: frames wait until then.
            class Frame(val ptsUs: Long, val key: Boolean, val data: ByteArray)
            val group = ArrayList<Frame>()
            var groupBytes = 0L
            fun flush() {
                val movie = movie()
                group.forEach { movie.addVideo(it.ptsUs, it.key, it.data) }
                group.clear(); groupBytes = 0
                track.take(waiting)
                waiting.forEach { movie.addAudio(it.first, it.second) }
                waiting.clear()
                out.write(movie.flush())
                out.flush()
            }

            var keyUs = startUs           // where the group being read starts
            var lastSoundUs = Long.MIN_VALUE
            var lastVideoUs = startUs
            var tries = 0
            while (true) {
                val ex = input.extractor
                ex.seekTo(keyUs, MediaExtractorCompat.SEEK_TO_PREVIOUS_SYNC)
                var started = false
                while (ex.sampleTrackIndex >= 0) {
                    val time = ex.sampleTime
                    if (ex.sampleTrackIndex == input.video) {
                        val key = ex.isKey()
                        if (!started && key && time >= keyUs - 1000) started = true
                        // After a jump, frames shown before the first full picture cannot be decoded.
                        if (started && time >= startUs - 1000) {
                            if (key && group.isNotEmpty() || groupBytes > MAX_GROUP) { flush(); if (key) { keyUs = time; tries = 0 } }
                            val data = withLengths(splitNals(ex.sample()))
                            if (data.isNotEmpty()) { group += Frame((time - startUs).coerceAtLeast(0), key, data); groupBytes += data.size }
                            lastVideoUs = maxOf(lastVideoUs, time)
                        }
                    } else if (time >= startUs && time > lastSoundUs) {
                        lastSoundUs = time
                        track.feed(ex.sample(), time)
                    }
                    if (!ex.advance()) break
                }
                // The extractor also "ends" when Telegram fails: only the real end of the film counts.
                if (totalMs <= 0 || lastVideoUs / 1000 > totalMs - END_MARGIN_MS || ++tries > MAX_TRIES) break
                android.util.Log.w("TeldraCast", "leitura parou aos ${lastVideoUs / 1000} ms; nova tentativa $tries")
                group.clear(); groupBytes = 0
                ex.release()
                Thread.sleep(1000L * tries)
                input = open()
            }
            track.finish()
            flush()
        } finally {
            runCatching { sound?.release() }
            runCatching { input.extractor.release() }
        }
    }

    private var scratch = ByteBuffer.allocate(256 * 1024)
    private fun MediaExtractorCompat.sample(): ByteArray {
        val size = sampleSize.toInt()
        if (scratch.capacity() < size) scratch = ByteBuffer.allocate(size + size / 2)
        val n = readSampleData(scratch, 0)
        return if (n <= 0) ByteArray(0) else scratch.array().copyOf(n)
    }

    companion object {
        const val BITRATE = 192_000
        private const val MAX_BACK_MS = 60_000L
        private const val END_MARGIN_MS = 15_000L
        private const val MAX_TRIES = 5
        private const val MAX_GROUP = 32L * 1024 * 1024
    }
}

/** Decodes one sound track and encodes it again as stereo AAC, keeping it in step with the film. */
@UnstableApi
private class SoundTrack(format: MediaFormat, private val startUs: Long) {
    private val decoder: PcmDecoder = PcmDecoder.of(format)
    private val formatRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
    private var rate = 0
    private var encoder: MediaCodec? = null
    private val info = MediaCodec.BufferInfo()

    private val pending = ShortArray(FRAME * 2)
    private var filled = 0
    /** Position of the next sample to be added. */
    private var next = Long.MIN_VALUE
    private var lastFrame = Long.MIN_VALUE
    private val done = ArrayList<Pair<Long, ByteArray>>()
    private var fed = false

    fun feed(data: ByteArray, timeUs: Long) {
        if (data.isEmpty()) return
        fed = true
        while (!decoder.feed(data, timeUs)) { if (!drain()) Thread.sleep(2) }
        drain()
    }

    private fun drain(): Boolean = decoder.drain { pcm, frames, channels, sampleRate, timeUs -> add(toStereo(pcm, frames, channels), frames, sampleRate, timeUs) }

    private fun add(stereo: ShortArray, frames: Int, sampleRate: Int, timeUs: Long) {
        if (rate == 0) startEncoder(sampleRate)
        if (sampleRate != rate) throw IOException("a frequência do som mudou de $rate para $sampleRate")
        val at = Math.round((timeUs - startUs) * rate / 1e6)
        if (next == Long.MIN_VALUE) next = at.coerceAtLeast(0)
        var from = 0
        if (at - next > rate / 10) {
            // A hole in the sound: silence until it comes back.
            val hole = at - next
            if (hole > rate * 5L) {
                if (filled > 0) silence(FRAME - filled)
                next = at
            } else silence(hole.toInt())
        } else if (next - at > rate / 10) {
            from = minOf(next - at, frames.toLong()).toInt()
        }
        var i = from
        while (i < frames) {
            val n = minOf(FRAME - filled, frames - i)
            stereo.copyInto(pending, filled * 2, i * 2, (i + n) * 2)
            filled += n; next += n; i += n
            if (filled == FRAME) encode()
        }
    }

    private fun silence(count: Int) {
        var left = count
        while (left > 0) {
            val n = minOf(FRAME - filled, left)
            pending.fill(0, filled * 2, (filled + n) * 2)
            filled += n; next += n; left -= n
            if (filled == FRAME) encode()
        }
    }

    private fun startEncoder(sampleRate: Int) {
        if (!FragmentedMp4.canWriteRate(sampleRate)) throw IOException("frequência $sampleRate")
        rate = sampleRate
        encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
            configure(
                MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 2).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, SoundConverter.BITRATE)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, FRAME * 8)
                },
                null, null, MediaCodec.CONFIGURE_FLAG_ENCODE,
            )
            start()
        }
    }

    private fun encode() {
        val codec = encoder ?: return
        val at = next - FRAME
        filled = 0
        while (true) {
            val i = codec.dequeueInputBuffer(10_000)
            if (i >= 0) {
                val buffer = codec.getInputBuffer(i)!!
                buffer.clear()
                buffer.order(ByteOrder.nativeOrder()).asShortBuffer().put(pending)
                codec.queueInputBuffer(i, 0, FRAME * 4, at * 1_000_000 / rate, 0)
                break
            }
            collect(0)
        }
        collect(0)
    }

    private fun collect(waitUs: Long): Boolean {
        val codec = encoder ?: return true
        while (true) {
            val i = codec.dequeueOutputBuffer(info, waitUs)
            if (i == MediaCodec.INFO_TRY_AGAIN_LATER) return false
            if (i < 0) continue
            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                val buffer = codec.getOutputBuffer(i)!!
                buffer.position(info.offset).limit(info.offset + info.size)
                val data = ByteArray(info.size).also { buffer.get(it) }
                var frame = Math.round(info.presentationTimeUs * rate / 1e6) - ENCODER_DELAY
                // The clock counts in microseconds: neighbours are exactly one frame apart.
                if (lastFrame != Long.MIN_VALUE && frame < lastFrame + FRAME + 64) frame = lastFrame + FRAME
                if (frame >= -rate / 5) { lastFrame = frame; done += frame to data }
            }
            codec.releaseOutputBuffer(i, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true
        }
    }

    /** The rate of the converted sound. */
    fun awaitRate(): Int {
        var left = 200
        while (rate == 0 && fed && left-- > 0) if (!drain()) Thread.sleep(10)
        if (rate == 0) startEncoder(formatRate)
        return rate
    }

    fun take(into: MutableList<Pair<Long, ByteArray>>) { collect(0); into += done; done.clear() }

    fun finish() {
        var quiet = 0
        while (quiet < 20) if (drain()) quiet = 0 else { quiet++; Thread.sleep(10) }
        val codec = encoder ?: return
        if (filled > 0) silence(FRAME - filled)
        val i = codec.dequeueInputBuffer(500_000)
        if (i < 0) return
        codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        var tries = 0
        while (tries++ < 50 && !collect(10_000)) Unit
    }

    fun release() {
        runCatching { decoder.release() }
        runCatching { encoder?.release() }
    }

    private companion object {
        const val FRAME = 1024
        /** Android's AAC encoder gives the sound back this many samples late (measured). */
        const val ENCODER_DELAY = 2048
    }
}

private typealias PcmSink = (pcm: ShortArray, frames: Int, channels: Int, rate: Int, timeUs: Long) -> Unit

/** AC-3, E-AC-3 and DTS go through FFmpeg, which every phone then has; the rest through Android. */
@UnstableApi
private interface PcmDecoder {
    /** False when it is full: take the sound out first. */
    fun feed(data: ByteArray, timeUs: Long): Boolean
    /** True when some sound came out. */
    fun drain(sink: PcmSink): Boolean
    fun release()

    companion object {
        fun of(format: MediaFormat): PcmDecoder {
            val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
            return FfmpegPcm.create(mime, format) ?: AndroidPcm(mime, format)
        }
    }
}

private fun ByteBuffer.shorts(): ShortArray {
    val view = order(ByteOrder.nativeOrder()).asShortBuffer()
    return ShortArray(view.remaining()).also { view.get(it) }
}

@UnstableApi
private class FfmpegPcm(private val decoder: Decoder<DecoderInputBuffer, SimpleDecoderOutputBuffer, *>) : PcmDecoder {
    private val channels = decoder.javaClass.getMethod("getChannelCount")
    private val rate = decoder.javaClass.getMethod("getSampleRate")

    override fun feed(data: ByteArray, timeUs: Long): Boolean {
        val input = decoder.dequeueInputBuffer() ?: return false
        input.ensureSpaceForWrite(data.size)
        input.data!!.put(data)
        input.timeUs = timeUs
        input.flip()
        decoder.queueInputBuffer(input)
        return true
    }

    override fun drain(sink: PcmSink): Boolean {
        var any = false
        while (true) {
            val out = decoder.dequeueOutputBuffer() ?: return any
            try {
                val count = channels.invoke(decoder) as Int
                val pcm = out.data?.shorts()
                if (pcm != null && pcm.isNotEmpty() && count > 0) sink(pcm, pcm.size / count, count, rate.invoke(decoder) as Int, out.timeUs)
            } finally {
                out.release()
            }
            any = true
        }
    }

    override fun release() = decoder.release()

    companion object {
        private val MIMES = setOf(
            MimeTypes.AUDIO_AC3, MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC,
            MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_EXPRESS,
        )

        /** The decoder is only in the app when it was built with it, so it is looked up by name. */
        fun create(mime: String, format: MediaFormat): PcmDecoder? {
            if (mime !in MIMES) return null
            return runCatching {
                val media = Format.Builder().setSampleMimeType(mime)
                    .setSampleRate(format.getInteger(MediaFormat.KEY_SAMPLE_RATE))
                    .setChannelCount(format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)).build()
                val int = Int::class.javaPrimitiveType
                val made = Class.forName("androidx.media3.decoder.ffmpeg.FfmpegAudioDecoder")
                    .getConstructor(Format::class.java, int, int, int, Boolean::class.javaPrimitiveType)
                    .newInstance(media, 16, 16, 24 * 1024, false)
                @Suppress("UNCHECKED_CAST")
                FfmpegPcm(made as Decoder<DecoderInputBuffer, SimpleDecoderOutputBuffer, *>)
            }.onFailure { android.util.Log.w("TeldraCast", "sem FFmpeg para $mime: $it") }.getOrNull()
        }
    }
}

private class AndroidPcm(mime: String, format: MediaFormat) : PcmDecoder {
    private var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
    private var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
    private val info = MediaCodec.BufferInfo()
    private val codec = MediaCodec.createDecoderByType(mime).apply { configure(format, null, null, 0); start() }

    override fun feed(data: ByteArray, timeUs: Long): Boolean {
        val i = codec.dequeueInputBuffer(0)
        if (i < 0) return false
        val buffer = codec.getInputBuffer(i)!!
        buffer.clear()
        buffer.put(data, 0, minOf(data.size, buffer.capacity()))
        codec.queueInputBuffer(i, 0, buffer.position(), timeUs, 0)
        return true
    }

    override fun drain(sink: PcmSink): Boolean {
        var any = false
        while (true) {
            val i = codec.dequeueOutputBuffer(info, 0)
            if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                rate = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                continue
            }
            if (i == MediaCodec.INFO_TRY_AGAIN_LATER) return any
            if (i < 0) continue
            if (info.size > 0) {
                val buffer = codec.getOutputBuffer(i)!!
                buffer.position(info.offset).limit(info.offset + info.size)
                val pcm = buffer.slice().shorts()
                sink(pcm, pcm.size / channels, channels, rate, info.presentationTimeUs)
                any = true
            }
            codec.releaseOutputBuffer(i, false)
        }
    }

    override fun release() { codec.release() }
}
