package com.drdisagree.teledrive.core.cast

import java.io.ByteArrayOutputStream

/**
 * Writes an MP4 in pieces while it is being made, so the TV can play it as it arrives. The H.264
 * picture goes in untouched and the sound is AAC. Every piece says when it starts, so picture and
 * sound never drift apart, however long the film is.
 *
 * Everything starts [LEAD_MS] late, which leaves room for frames that are stored out of order.
 */
class FragmentedMp4(
    private val width: Int,
    private val height: Int,
    private val sps: ByteArray,
    private val pps: List<ByteArray>,
    private val rate: Int,
    private val bitrate: Int,
    private val durationMs: Long,
) {
    private class Video(val ptsUs: Long, val key: Boolean, val data: ByteArray)
    private class Audio(val frame: Long, val data: ByteArray)

    private val video = ArrayList<Video>()
    private val audio = ArrayList<Audio>()
    private var sequence = 0
    private var lastDts = -1L

    val hasVideo: Boolean get() = video.isNotEmpty()

    /** Bytes waiting for the next piece. */
    var pendingBytes = 0L
        private set

    /** One frame, with each NAL unit behind its 4-byte length. */
    fun addVideo(ptsUs: Long, key: Boolean, data: ByteArray) { video += Video(ptsUs, key, data); pendingBytes += data.size }

    /** One AAC frame; [frame] is the position of its first sample. */
    fun addAudio(frame: Long, data: ByteArray) { audio += Audio(frame, data); pendingBytes += data.size }

    /** Forgets the frames of the piece in progress. */
    fun dropVideo() { pendingBytes -= video.sumOf { it.data.size.toLong() }; video.clear() }

    fun header(): ByteArray {
        val avcC = box(
            "avcC", u8(1, sps[1].toInt(), sps[2].toInt(), sps[3].toInt(), 0xff, 0xe1), u16(sps.size), sps,
            u8(pps.size), *pps.flatMap { listOf(u16(it.size), it) }.toTypedArray(),
        )
        val avc1 = box(
            "avc1", u32(0), u16(0, 1), u32(0, 0, 0, 0), u16(width, height), u32(0x480000, 0x480000, 0), u16(1),
            ByteArray(32), u16(0x18, 0xffff), avcC,
        )
        val rateIndex = RATES.indexOf(rate).also { require(it >= 0) { "sample rate $rate" } }
        val config = (2 shl 11) or (rateIndex shl 7) or (2 shl 3)
        val esds = box(
            "esds", u32(0), u8(3, 25), u16(2), u8(0, 4, 17, 0x40, 0x15, 0, 0, 0), u32(bitrate.toLong(), bitrate.toLong()),
            u8(5, 2), u16(config), u8(6, 1, 2),
        )
        val mp4a = box("mp4a", u32(0), u16(0, 1), u32(0, 0), u16(2, 16, 0, 0), u32(rate * 65536L), esds)
        return join(
            box("ftyp", "iso5".toByteArray(), u32(512), "iso5iso6avc1mp41".toByteArray()),
            box(
                "moov",
                box("mvhd", u32(0, 0, 0, 1000, durationMs, 0x10000), u16(0x100, 0), u32(0, 0), MATRIX, u32(0, 0, 0, 0, 0, 0, 3)),
                track(1, true, VIDEO_SCALE, avc1),
                track(2, false, rate, mp4a),
                box("mvex", box("mehd", u32(0, durationMs)), box("trex", u32(0, 1, 1, 0, 0, 0)), box("trex", u32(0, 2, 1, 0, 0, 0))),
            ),
        )
    }

    private fun track(id: Int, isVideo: Boolean, scale: Int, entry: ByteArray) = box(
        "trak",
        box(
            "tkhd", u32(3, 0, 0, id.toLong(), 0, durationMs, 0, 0), u16(0, 0, if (isVideo) 0 else 0x100, 0), MATRIX,
            u32(if (isVideo) width * 65536L else 0, if (isVideo) height * 65536L else 0),
        ),
        box(
            "mdia",
            // Players take the length of the film from here: without it they show only what already arrived.
            box("mdhd", u32(0, 0, 0, scale.toLong(), (durationMs * scale / 1000).coerceAtMost(0xffffffffL)), u16(0x55c4, 0)),
            box("hdlr", u32(0, 0), (if (isVideo) "vide" else "soun").toByteArray(), u32(0, 0, 0), u8(0)),
            box(
                "minf",
                if (isVideo) box("vmhd", u32(1), u16(0, 0, 0, 0)) else box("smhd", u32(0, 0)),
                box("dinf", box("dref", u32(0, 1), box("url ", u32(1)))),
                box(
                    "stbl", box("stsd", u32(0, 1), entry), box("stts", u32(0, 0)), box("stsc", u32(0, 0)),
                    box("stsz", u32(0, 0, 0)), box("stco", u32(0, 0)),
                ),
            ),
        ),
    )

    /** The piece with everything added since the last one. */
    fun flush(): ByteArray {
        class Run(val id: Long, val base: Long, val flags: Long, val rows: ByteArray, val data: List<ByteArray>)

        val runs = ArrayList<Run>()
        if (video.isNotEmpty()) {
            val pts = video.map { (it.ptsUs * 9 + 50) / 100 + LEAD }
            // The order the frames are shown in gives the times they are decoded at.
            val dts = pts.sorted().map { lastDts = maxOf(it - LEAD, lastDts + 1); lastDts }
            val rows = ByteArrayOutputStream()
            for (i in video.indices) {
                val length = when {
                    i + 1 < video.size -> dts[i + 1] - dts[i]
                    i > 0 -> dts[i] - dts[i - 1]
                    else -> 3750L
                }
                rows.write(u32(length, video[i].data.size.toLong(), if (video[i].key) 0x2000000 else 0x1010000, pts[i] - dts[i]))
            }
            runs += Run(1, dts[0], 0x1000f01, rows.toByteArray(), video.map { it.data })
        }
        if (audio.isNotEmpty()) {
            val rows = ByteArrayOutputStream()
            for (i in audio.indices) {
                val length = if (i + 1 < audio.size) audio[i + 1].frame - audio[i].frame else 1024L
                rows.write(u32(length, audio[i].data.size.toLong()))
            }
            runs += Run(2, audio[0].frame + rate / 5, 0x301, rows.toByteArray(), audio.map { it.data })
        }
        video.clear(); audio.clear(); pendingBytes = 0
        if (runs.isEmpty()) return ByteArray(0)
        sequence++
        val size = 8 + 16 + runs.sumOf { 8 + 16 + 20 + 20 + it.rows.size }
        var at = size + 8L
        val parts = runs.map { r ->
            val offset = at
            at += r.data.sumOf { it.size.toLong() }
            box(
                "traf", box("tfhd", u32(0x20000, r.id)), box("tfdt", u32(0x1000000), u64(r.base)),
                box("trun", u32(r.flags, r.rows.size / (if (r.id == 1L) 16L else 8L), offset), r.rows),
            )
        }
        return join(
            box("moof", box("mfhd", u32(0, sequence.toLong())), *parts.toTypedArray()),
            box("mdat", *runs.flatMap { it.data }.toTypedArray()),
        )
    }

    companion object {
        /** How late the whole stream starts. */
        const val LEAD_MS = 200L
        private const val VIDEO_SCALE = 90_000
        private const val LEAD = LEAD_MS * VIDEO_SCALE / 1000
        private val RATES = listOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000)
        private val MATRIX = u32(0x10000, 0, 0, 0, 0x10000, 0, 0, 0, 0x40000000)

        fun canWriteRate(rate: Int) = rate in RATES

        private fun join(vararg parts: ByteArray): ByteArray {
            val out = ByteArray(parts.sumOf { it.size })
            var at = 0
            for (p in parts) { p.copyInto(out, at); at += p.size }
            return out
        }

        private fun box(type: String, vararg parts: ByteArray): ByteArray =
            join(u32(8L + parts.sumOf { it.size }), type.toByteArray(Charsets.ISO_8859_1), *parts)

        private fun number(size: Int, values: LongArray): ByteArray {
            val out = ByteArray(size * values.size)
            values.forEachIndexed { i, v -> for (b in 0 until size) out[i * size + b] = (v shr (8 * (size - 1 - b))).toByte() }
            return out
        }

        private fun u8(vararg v: Int) = number(1, LongArray(v.size) { v[it].toLong() })
        private fun u16(vararg v: Int) = number(2, LongArray(v.size) { v[it].toLong() })
        private fun u32(vararg v: Long) = number(4, v)
        private fun u64(vararg v: Long) = number(8, v)
    }
}

/** Splits H.264 data with start codes (00 00 01) into its NAL units. */
internal fun splitNals(data: ByteArray, size: Int = data.size): List<ByteArray> {
    val nals = ArrayList<ByteArray>()
    var start = -1
    var i = 0
    while (i + 2 < size) {
        if (data[i + 2] > 1) { i += 3; continue }
        if (data[i].toInt() == 0 && data[i + 1].toInt() == 0 && data[i + 2].toInt() == 1) {
            if (start >= 0) addNal(nals, data, start, i)
            start = i + 3
            i += 3
        } else i++
    }
    if (start >= 0) addNal(nals, data, start, size)
    return nals
}

private fun addNal(nals: MutableList<ByteArray>, data: ByteArray, from: Int, to: Int) {
    var end = to
    while (end > from && data[end - 1].toInt() == 0) end--
    if (end > from) nals += data.copyOfRange(from, end)
}

/** The same NAL units, each behind its 4-byte length, as MP4 stores them. */
internal fun withLengths(nals: List<ByteArray>): ByteArray {
    val out = ByteArray(nals.sumOf { it.size + 4 })
    var at = 0
    for (n in nals) {
        for (b in 0..3) out[at + b] = (n.size shr (8 * (3 - b))).toByte()
        n.copyInto(out, at + 4)
        at += n.size + 4
    }
    return out
}

/** Mixes 16-bit sound with any number of channels (left, right, centre, bass, surrounds) down to two. */
internal fun toStereo(pcm: ShortArray, frames: Int, channels: Int): ShortArray {
    val out = ShortArray(frames * 2)
    if (channels <= 2) {
        for (i in 0 until frames) { out[2 * i] = pcm[i * channels]; out[2 * i + 1] = pcm[i * channels + channels - 1] }
        return out
    }
    val side = 0.7071f
    val centre = channels != 4
    val first = when (channels) { 3 -> 3; 4 -> 2; 5 -> 3; else -> 4 }
    // Pairs of surrounds after the front ones; a lone last channel goes to both sides.
    val rest = channels - first
    val scale = 1f / (1f + (if (centre) side else 0f) + side * ((rest + 1) / 2))
    for (i in 0 until frames) {
        val at = i * channels
        var left = pcm[at].toFloat()
        var right = pcm[at + 1].toFloat()
        if (centre) { val c = pcm[at + 2] * side; left += c; right += c }
        var ch = first
        while (ch < channels) {
            left += pcm[at + ch] * side
            right += pcm[at + minOf(ch + 1, channels - 1)] * side
            ch += 2
        }
        out[2 * i] = (left * scale).toInt().coerceIn(-32768, 32767).toShort()
        out[2 * i + 1] = (right * scale).toInt().coerceIn(-32768, 32767).toShort()
    }
    return out
}
