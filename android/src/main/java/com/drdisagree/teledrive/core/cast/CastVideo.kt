package com.drdisagree.teledrive.core.cast

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.util.UnstableApi
import com.drdisagree.teledrive.core.music.CastStreamServer
import com.drdisagree.teledrive.core.video.SubtitleStyle
import com.drdisagree.teledrive.core.video.placeWebVtt
import com.drdisagree.teledrive.core.video.shiftWebVtt
import com.drdisagree.teledrive.presentation.preview.CastLog
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.MediaTrack
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A subtitle that can go to the Chromecast: a file ([fileId]) or a track inside the film ([track]). */
data class CastSubtitle(val fileId: String?, val track: Int, val label: String, val language: String?)

/**
 * The video on the Chromecast, apart from its screen: where it is and which subtitle it shows.
 *
 * Changing a subtitle uses a free text track declared when the video was loaded. The first
 * Chromecasts do not show a track changed that way: there the video loads again at the same point.
 */
@androidx.annotation.OptIn(UnstableApi::class)
object CastVideo {
    private const val SLOTS = 24
    /** Text to have before a subtitle from inside the film goes to the TV. */
    private const val FIRST_MS = 90_000L
    private const val MARGIN_MS = 6_000L
    private const val MAX_TRIES = 6

    private class Slot(@Volatile var text: String) { @Volatile var read = false }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val lock = Mutex()
    private val slots = ConcurrentHashMap<String, Slot>()
    private val noSwitch = HashSet<String>()

    /** The video sent to the TV; null when casting stopped. */
    var videoId: String? = null
        private set
    /** The last point known of [videoId]. */
    var lastMs = 0L
    private var changingUntil = 0L
    /** The video is loading again at the same point. */
    val changing: Boolean get() = System.currentTimeMillis() < changingUntil
    /** The subtitle on the TV (null: none). */
    var subtitle by mutableStateOf<CastSubtitle?>(null)
        private set

    private var context: Context? = null
    private var server: CastStreamServer? = null
    private var client: (() -> RemoteMediaClient?)? = null
    private var reload: (suspend (Long) -> Boolean)? = null
    private var device = ""
    private var delayMs = 0L
    private var line = SubtitleStyle.DEFAULT_LINE
    private var offsetMs = 0L
    private var load = 0
    private var fileText: Pair<String, String>? = null

    private var inside: InsideText? = null
    private var reading: Job? = null
    private var onTv = Cover()

    /** A video goes to the TV. [reload] sends it again from another point. */
    fun begin(context: Context, server: CastStreamServer, videoId: String, device: String, model: String, delayMs: Long, line: Int, client: () -> RemoteMediaClient?, reload: suspend (Long) -> Boolean) {
        if (this.videoId != videoId) { stopReading(); inside = null; subtitle = null; lastMs = 0; onTv = Cover() }
        this.context = context.applicationContext
        this.server = server
        this.videoId = videoId
        this.device = device
        this.delayMs = delayMs
        this.line = line
        this.client = client
        this.reload = reload
        // The first three generations all say just "Chromecast".
        if (model.equals("Chromecast", ignoreCase = true)) noSwitch += device
    }

    /** What to show in the load that follows; it does not touch the TV. */
    fun select(choice: CastSubtitle?) { subtitle = choice; onTv = Cover(); if (choice?.fileId != null || choice == null) stopReading() }

    /** Casting stopped, or something else took the TV. */
    fun end() {
        stopReading()
        inside = null; subtitle = null; videoId = null; reload = null; client = null
        fileText = null; slots.clear(); showing?.cancel(); changingUntil = 0
    }

    /** The text tracks of a new load that starts at [offsetMs] of the film, and the one to show. */
    suspend fun tracks(offsetMs: Long): Pair<List<MediaTrack>, LongArray> {
        val server = server ?: return emptyList<MediaTrack>() to longArrayOf()
        this.offsetMs = offsetMs
        val n = ++load
        slots.clear()
        val text = text()
        val out = ArrayList<MediaTrack>()
        fun declare(index: Int, content: String) {
            val key = "$n-$index"
            val url = server.slotUrlFor(key) ?: return
            slots[key] = Slot(content)
            out += MediaTrack.Builder(index.toLong(), MediaTrack.TYPE_TEXT)
                .setName("${subtitle?.label ?: "Teldra"} ($index)").setSubtype(MediaTrack.SUBTYPE_SUBTITLES)
                .setContentId(url).setContentType("text/vtt").setLanguage(subtitle?.language ?: "und").build()
        }
        if (text != null) declare(1, text)
        if (device !in noSwitch) for (i in 2..SLOTS) declare(i, EMPTY)
        return out to if (text != null) longArrayOf(1) else longArrayOf()
    }

    /** The TV asks for a text track. */
    fun slot(key: String): String? = slots[key]?.let { it.read = true; it.text }

    /** The chosen subtitle as it goes to the TV now; null when there is nothing to show yet. */
    private suspend fun text(): String? {
        val choice = subtitle ?: return null
        val server = server ?: return null
        val shift = delayMs - offsetMs
        val at = line
        return withContext(Dispatchers.IO) {
            val raw = if (choice.fileId != null) {
                fileText?.takeIf { it.first == choice.fileId }?.second
                    ?: runCatching { server.webVttOf(choice.fileId) }.getOrNull()?.also { fileText = choice.fileId to it }
            } else inside?.takeIf { it.trackId == choice.track }?.let { reader ->
                onTv = reader.cover.copy()
                reader.vtt()
            }
            raw?.takeIf { it.contains("-->") }?.let { placeWebVtt(shiftWebVtt(it, shift), at) }
        }
    }

    /** Another subtitle, or none, with the video on the TV. */
    fun choose(choice: CastSubtitle?) {
        if (choice == subtitle) return
        val shown = subtitle != null
        select(choice)
        when {
            choice == null -> if (shown) scope.launch { lock.withLock { runCatching { client?.invoke()?.setActiveMediaTracks(longArrayOf()) } } }
            choice.fileId != null -> show()
            else -> tick()
        }
    }

    /** Another delay or height. With no subtitle on the TV there is nothing to send. */
    fun look(delayMs: Long, line: Int) {
        if (delayMs == this.delayMs && line == this.line) return
        this.delayMs = delayMs
        this.line = line
        if (subtitle != null) show()
    }

    private var showing: Job? = null

    private fun show() {
        showing?.cancel()
        showing = scope.launch {
            // Several taps count as one.
            delay(700)
            lock.withLock { send() }
        }
    }

    private suspend fun send() {
        val choice = subtitle ?: return
        val client = client?.invoke() ?: return
        val text = text() ?: return
        if (choice != subtitle) return
        val free = if (device in noSwitch) null else (2..SLOTS).firstNotNullOfOrNull { i ->
            slots["$load-$i"]?.takeIf { !it.read && it.text === EMPTY }?.let { i to it }
        }
        if (free != null) {
            free.second.text = text
            runCatching { client.setActiveMediaTracks(longArrayOf(free.first.toLong())) }
            repeat(30) { if (free.second.read) return; delay(100) }
        }
        if (device !in noSwitch) {
            noSwitch += device
            context?.let { CastLog.i(it, "a TV não troca de legenda a meio; passo a recarregar no mesmo ponto") }
        }
        lastMs = CastFilm.positionMs(client) ?: lastMs
        changingUntil = System.currentTimeMillis() + 15_000
        if (reload?.invoke(lastMs) != true) changingUntil = 0
    }

    /** Once a second while casting, with or without the video's screen. */
    fun tick() {
        val client = client?.invoke() ?: return
        val video = videoId ?: return
        val server = server ?: return
        // A photo or music took its place on the TV.
        val address = client.mediaInfo?.contentId
        if (address != null && !server.isUrlOf(address, video)) return
        if (client.hasMediaSession() && client.playerState != MediaStatus.PLAYER_STATE_IDLE) {
            val now = CastFilm.positionMs(client) ?: client.approximateStreamPosition
            // While it loads again the TV answers 0 for a moment.
            if (client.playerState == MediaStatus.PLAYER_STATE_PLAYING) { lastMs = now; if (now > 0) changingUntil = 0 }
            else if (client.playerState == MediaStatus.PLAYER_STATE_PAUSED && !changing) lastMs = now
        } else if (client.idleReason == MediaStatus.IDLE_REASON_FINISHED) lastMs = 0
        val choice = subtitle?.takeIf { it.fileId == null } ?: return
        val at = lastMs
        val reader = inside?.takeIf { it.trackId == choice.track } ?: server.insideTextOf(video, choice.track).also { inside = it }
        val known = reader.cover.endFrom(at)
        // One reading at a time, and it has to be on its way to this point.
        val front = if (readingFrom >= 0) reader.cover.endFrom(readingFrom) else -1
        val useful = reading?.isActive == true && at >= readingFrom && at <= front + 30_000
        if (!useful && known < Long.MAX_VALUE - 1) startReading(reader, known)
        val given = onTv.endFrom(at)
        val enough = known == Long.MAX_VALUE - 1 || known > given + FIRST_MS
        if (given < at + MARGIN_MS && enough && known > given && showing?.isActive != true) show()
    }

    private var readingFrom = -1L
    private var lastRestart = 0L
    private var sameStart = 0

    private fun startReading(reader: InsideText, fromMs: Long) {
        val now = System.currentTimeMillis()
        if (now - lastRestart < 5_000) return
        lastRestart = now
        // Always stopping at the same place: this track cannot be read.
        sameStart = if (fromMs == readingFrom) sameStart + 1 else 0
        if (sameStart > MAX_TRIES) return
        readingFrom = fromMs
        reading?.cancel()
        reading = scope.launch(Dispatchers.IO) {
            runCatching { reader.read(fromMs) }.onFailure { e ->
                context?.let { CastLog.i(it, "leitura da legenda parou: ${e.javaClass.simpleName} ${e.message.orEmpty()}") }
            }.onSuccess {
                // The end of the reading only counts as the end of the film near it.
                val end = totalMs
                if (reader.finished >= fromMs && (end <= 0 || reader.finished > end - 30_000)) reader.complete(fromMs)
            }
        }
    }

    /** Length of the film, 0 when it is not known. */
    @Volatile var totalMs = 0L

    private fun stopReading() { inside?.stop(); reading?.cancel(); reading = null; readingFrom = -1; sameStart = 0; lastRestart = 0 }

    private const val EMPTY = "WEBVTT\n\n"
}
