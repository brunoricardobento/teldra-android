package com.drdisagree.teledrive.core.cast

import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A film whose sound is being converted for the Chromecast, from [startUs] on. */
class ConvertedFilm(val fileId: String, val audio: Int, val startUs: Long, val totalMs: Long, val url: String) {
    /** Film time minus stream time. */
    val offsetMs: Long get() = startUs / 1000 - FragmentedMp4.LEAD_MS
}

/**
 * The converted film on the TV. The TV only knows the stream it is getting, which starts where the
 * last jump did: here its clock becomes the film's, and a jump becomes a new stream. It works
 * with the video's screen closed, for the notification.
 */
object CastFilm {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null

    @Volatile var film: ConvertedFilm? = null
        private set
    /** Where a jump is going, until the TV plays there. */
    @Volatile var target: Long? = null
        private set
    private var loader: (suspend (Long) -> Boolean)? = null

    fun started(film: ConvertedFilm, atMs: Long, loader: suspend (Long) -> Boolean) {
        this.film = film
        this.loader = loader
        target = atMs
    }

    fun clear() { job?.cancel(); film = null; loader = null; target = null }

    /** The film, if that is what the TV has. */
    fun on(client: RemoteMediaClient?): ConvertedFilm? = film?.takeIf { client?.mediaInfo?.contentId == it.url }

    /** Null when the TV is not playing a converted film. */
    fun positionMs(client: RemoteMediaClient): Long? {
        val film = film ?: return null
        val mine = on(client) != null
        if (!mine) return target
        val there = client.approximateStreamPosition
        if (client.playerState == MediaStatus.PLAYER_STATE_PLAYING && job?.isActive != true) target = null
        return target ?: (there + film.offsetMs).coerceAtLeast(0)
    }

    /** False when the TV can do the jump by itself. */
    fun seek(client: RemoteMediaClient?, ms: Long): Boolean {
        if (target == null && on(client) == null) return false
        val load = loader ?: return false
        target = ms
        job?.cancel()
        // Several taps on +10 s are one jump.
        job = scope.launch { delay(500); runCatching { load(ms) } }
        return true
    }
}
