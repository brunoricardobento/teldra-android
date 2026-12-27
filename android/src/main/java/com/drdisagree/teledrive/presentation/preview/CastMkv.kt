package com.drdisagree.teledrive.presentation.preview

import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.Tracks

private val CAST_AUDIO = setOf(
    MimeTypes.AUDIO_AAC, MimeTypes.AUDIO_MPEG, MimeTypes.AUDIO_OPUS, MimeTypes.AUDIO_VORBIS, MimeTypes.AUDIO_FLAC,
)
private val HEVC_DEVICES = Regex("ultra|google tv|streamer", RegexOption.IGNORE_CASE)
/** H.264 profiles above 8 bits or 4:2:0 (High 10, 4:2:2 and 4:4:4), as written in "avc1.PPxxLL". */
private val AVC_DEEP = Regex("^avc[13]\\.(6e|7a|f4)", RegexOption.IGNORE_CASE)

private val CAST_FILES = setOf("mp4", "m4v", "mov", "webm", "mkv")

internal fun isMkv(name: String): Boolean = name.endsWith(".mkv", ignoreCase = true)

/** How a video gets to a Chromecast. */
enum class CastPlan {
    /** The file as it is. */
    DIRECT,
    /** The picture as it is and the sound converted, by the app itself. */
    SOUND,
    /** Picture and sound converted, by VLC. */
    VLC,
}

/**
 * The same rules as the PC version: only what the TV cannot play is converted. The receiver always
 * plays the first sound track of a file, so any other one has to be sent by itself.
 */
internal fun castPlan(name: String, videoMime: String?, videoCodecs: String?, audioMime: String?, audioIndex: Int, model: String, channels: Int = 2): CastPlan {
    val h264 = videoMime == MimeTypes.VIDEO_H264 && (videoCodecs == null || !AVC_DEEP.containsMatchIn(videoCodecs))
    val picture = h264 || videoMime == MimeTypes.VIDEO_VP8 ||
        ((videoMime == MimeTypes.VIDEO_H265 || videoMime == MimeTypes.VIDEO_VP9) && HEVC_DEVICES.containsMatchIn(model))
    // More than two channels: the Chromecast refuses the file (seen with AAC 5.1).
    val sound = audioMime == null || (audioMime in CAST_AUDIO && channels <= 2)
    val file = name.substringAfterLast('.', "").lowercase() in CAST_FILES
    return when {
        picture && sound && file && audioIndex <= 0 -> CastPlan.DIRECT
        h264 && audioMime != null -> CastPlan.SOUND
        // Other files with a picture we are not sure about: the TV may know it, and says so if not.
        !picture && sound && audioIndex <= 0 && !isMkv(name) -> CastPlan.DIRECT
        else -> CastPlan.VLC
    }
}

/** What is known of the open file: its picture and the sound track [audio] (or the one being heard). */
internal class CastSource(val videoMime: String?, val videoCodecs: String?, val audioMime: String?, val audio: Int, val audioId: Int = 0, val channels: Int = 2) {
    val h264: Boolean get() = videoMime == MimeTypes.VIDEO_H264 && (videoCodecs == null || !AVC_DEEP.containsMatchIn(videoCodecs))
    fun plan(name: String, model: String) = castPlan(name, videoMime, videoCodecs, audioMime, audio, model, channels)
    override fun toString() = "imagem ${videoMime ?: "?"} ${videoCodecs.orEmpty()}, som ${audioMime ?: "nenhum"} de $channels canais (faixa ${audio + 1}, n.º $audioId)"
}

internal fun Tracks.castSource(audio: Int?): CastSource {
    val video = groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.length > 0 }?.getTrackFormat(0)
    val sounds = inFileOrder(C.TRACK_TYPE_AUDIO).flatMap { g -> (0 until g.length).map { g.getTrackFormat(it) to g.isTrackSelected(it) } }
    val index = (audio ?: sounds.indexOfFirst { it.second }).coerceIn(0, maxOf(0, sounds.size - 1))
    val sound = sounds.getOrNull(index)?.first
    return CastSource(video?.sampleMimeType, video?.codecs, sound?.sampleMimeType, index, sound?.fileTrackId() ?: 0, sound?.channelCount ?: 2)
}

/** The subtitles inside the film that can go to the Chromecast, and which one the phone is showing. */
internal fun Tracks.insideSubtitles(prefix: String): Pair<List<com.drdisagree.teledrive.core.cast.CastSubtitle>, com.drdisagree.teledrive.core.cast.CastSubtitle?> {
    var shown: com.drdisagree.teledrive.core.cast.CastSubtitle? = null
    val all = playerTracks(C.TRACK_TYPE_TEXT, prefix).filter { !it.external }.mapNotNull { t ->
        val format = t.group.getTrackFormat(t.index)
        if (format.fileMime() !in com.drdisagree.teledrive.core.cast.INSIDE_TEXT || format.fileTrackId() <= 0) return@mapNotNull null
        com.drdisagree.teledrive.core.cast.CastSubtitle(null, format.fileTrackId(), t.label, format.language).also { if (t.selected) shown = it }
    }
    return all to shown
}
