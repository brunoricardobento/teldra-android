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

internal fun isMkv(name: String): Boolean = name.endsWith(".mkv", ignoreCase = true)

/**
 * Whether a Chromecast can play an .mkv exactly as it is, with the same rules as the PC version.
 * It plays the first audio track of the file, so that is the one that counts.
 */
internal fun mkvFitsCast(videoMime: String?, videoCodecs: String?, audioMime: String?, model: String): Boolean {
    val picture = when (videoMime) {
        MimeTypes.VIDEO_H264 -> videoCodecs == null || !AVC_DEEP.containsMatchIn(videoCodecs)
        MimeTypes.VIDEO_VP8 -> true
        MimeTypes.VIDEO_H265, MimeTypes.VIDEO_VP9 -> HEVC_DEVICES.containsMatchIn(model)
        else -> false
    }
    return picture && (audioMime == null || audioMime in CAST_AUDIO)
}

internal fun Tracks.mkvFitsCast(model: String): Boolean {
    fun first(type: Int) = groups.firstOrNull { it.type == type && it.length > 0 }?.getTrackFormat(0)
    val video = first(C.TRACK_TYPE_VIDEO)
    return mkvFitsCast(video?.sampleMimeType, video?.codecs, first(C.TRACK_TYPE_AUDIO)?.sampleMimeType, model)
}
