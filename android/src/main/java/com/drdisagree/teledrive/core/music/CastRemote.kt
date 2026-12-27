package com.drdisagree.teledrive.core.music

import android.content.Context
import com.drdisagree.teledrive.core.cast.CastFilm
import com.drdisagree.teledrive.core.dlna.DlnaCast
import com.drdisagree.teledrive.core.dlna.DlnaState
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession

/** What the TV is showing, whichever way the video got there. */
class CastNowPlaying(val title: String, val playing: Boolean, val positionMs: Long, val durationMs: Long)

/** The VLC player while it casts: it has its own connection to the TV. */
interface VlcRemote {
    fun now(): CastNowPlaying
    fun togglePlay()
    fun seekTo(ms: Long)
    fun stop()
}

/**
 * The remote control of the video on the TV, outside the player's screen: the notification, the
 * lock screen and the volume keys. Everything here runs on the main thread.
 */
object CastRemote {
    /** Volume steps of a Chromecast. */
    const val VOLUME_STEPS = 20

    @Volatile var vlc: VlcRemote? = null

    /** The person asked to stop: the video goes on on the phone, whatever code the connection ends with. */
    @Volatile var stopping = false

    private fun session(): CastSession? = runCatching {
        CastContext.getSharedInstance()?.sessionManager?.currentCastSession?.takeIf { it.isConnected }
    }.getOrNull()

    private val tv get() = DlnaCast.now.value

    fun now(): CastNowPlaying? {
        tv?.let { t ->
            val s = t.player.status.value
            return CastNowPlaying(t.title, s.state == DlnaState.PLAYING || s.state == DlnaState.LOADING, s.positionMs, s.durationMs)
        }
        vlc?.let { return it.now() }
        val client = session()?.remoteMediaClient ?: return null
        if (!client.hasMediaSession()) return null
        return CastNowPlaying(
            client.mediaInfo?.metadata?.getString(MediaMetadata.KEY_TITLE).orEmpty(),
            client.playerState == MediaStatus.PLAYER_STATE_PLAYING || client.playerState == MediaStatus.PLAYER_STATE_BUFFERING,
            CastFilm.positionMs(client) ?: client.approximateStreamPosition,
            (CastFilm.on(client)?.totalMs?.takeIf { it > 0 } ?: client.streamDuration).coerceAtLeast(0),
        )
    }

    fun togglePlay() {
        val t = tv
        val v = vlc
        when {
            t != null -> t.player.togglePlay()
            v != null -> v.togglePlay()
            else -> session()?.remoteMediaClient?.togglePlayback()
        }
    }

    fun seekTo(ms: Long) {
        val end = now()?.durationMs?.takeIf { it > 0 } ?: Long.MAX_VALUE
        val to = ms.coerceIn(0, end)
        val t = tv
        val v = vlc
        when {
            t != null -> t.player.seek(to)
            v != null -> v.seekTo(to)
            else -> session()?.remoteMediaClient?.let {
                if (!CastFilm.seek(it, to)) it.seek(MediaSeekOptions.Builder().setPosition(to).build())
            }
        }
    }

    fun seekBy(delta: Long) { now()?.let { seekTo(it.positionMs + delta) } }

    fun stop(context: Context) {
        val v = vlc
        when {
            tv != null -> DlnaCast.stop(context)
            v != null -> v.stop()
            else -> endSession()
        }
    }

    /** Ends the Chromecast connection because the person asked for it. */
    fun endSession() {
        stopping = true
        runCatching { CastContext.getSharedInstance()?.sessionManager?.endCurrentSession(true) }
    }

    /** The TV's volume can be changed from here (casting through VLC there is no way to). */
    val hasVolume: Boolean get() = tv != null || (vlc == null && session() != null)

    /** The volume of the Chromecast in steps, or null when it is not known (DLNA). */
    fun volume(): Int? = if (tv != null) null else session()?.let { s -> runCatching { Math.round(s.volume * VOLUME_STEPS).toInt() }.getOrNull() }

    fun setVolume(step: Int) { runCatching { session()?.volume = (step.toDouble() / VOLUME_STEPS).coerceIn(0.0, 1.0) } }

    fun changeVolume(up: Boolean) {
        val t = tv
        if (t != null) t.player.changeVolume(if (up) 2 else -2)
        else volume()?.let { setVolume(it + if (up) 1 else -1) }
    }
}

/** VLC names a Chromecast "Name (model)"; Google's list only has the name. */
internal fun castFriendlyName(vlcName: String): String = vlcName.replace(Regex(" \\([^()]*\\)$"), "")

internal fun isSameCastDevice(vlcName: String, name: String): Boolean =
    vlcName.equals(name, ignoreCase = true) || castFriendlyName(vlcName).equals(name, ignoreCase = true)
