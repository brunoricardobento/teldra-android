package com.drdisagree.teledrive.rig

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import com.drdisagree.teledrive.core.music.MusicController
import com.drdisagree.teledrive.core.music.MusicItems
import com.drdisagree.teledrive.core.music.MusicStore
import com.drdisagree.teledrive.core.music.RepeatMode
import com.drdisagree.teledrive.core.music.SavedSession
import com.drdisagree.teledrive.core.music.TeldraCastConverter
import com.drdisagree.teledrive.core.video.VideoQueueControls
import com.drdisagree.teledrive.core.video.VideoSessionService
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaQueueItem
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import org.koin.core.context.GlobalContext

/** Temporary: drives the media cards from adb. Not for main. */
@OptIn(UnstableApi::class)
class CardRig : Activity() {
    private val koin get() = GlobalContext.get()

    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); run(intent) }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); run(intent) }

    private fun run(intent: Intent) {
        val what = intent.getStringExtra("do")
        Log.i("RIG", "do $what")
        when (what) {
            "seed" -> seed()
            "open" -> open(intent.getStringExtra("title") ?: "Regresso ao Futuro 1.mp4")
            "music" -> {
                val wav = File(filesDir, "rig.wav").also(::tone)
                val dao = koin.get<com.drdisagree.teledrive.data.local.dao.FileDao>()
                kotlinx.coroutines.runBlocking {
                    dao.upsert(com.drdisagree.teledrive.data.local.entity.FileEntity(
                        id = "rig-song", folderId = null, name = "Cancao.wav", sizeBytes = wav.length(), mimeType = "audio/wav",
                        category = com.drdisagree.teledrive.domain.model.FileCategory.AUDIO, localPath = wav.absolutePath, contentHash = null,
                        chatId = null, messageId = null, remoteFileId = null, remoteUniqueId = null,
                        backupState = com.drdisagree.teledrive.domain.model.BackupState.NONE, durationMs = 900_000, createdAt = 1, modifiedAt = 1, addedAt = 1))
                }
                koin.get<MusicController>().playTracks(listOf(com.drdisagree.teledrive.core.music.MusicTrack("rig-song", "/Cancao.wav")), null)
            }
            "close" -> { VideoSessionService.close(session); player?.release(); player = null; koin.get<MusicController>().videoCastScreen(false) }
        }
    }

    /** The film as the video player sends it to the TV, read back by the music player's converter. */
    private fun seed() {
        val url = "http://192.168.1.20:40001/token/7f3c.mkv"
        val meta = com.google.android.gms.cast.MediaMetadata(com.google.android.gms.cast.MediaMetadata.MEDIA_TYPE_MOVIE)
        meta.putString(com.google.android.gms.cast.MediaMetadata.KEY_TITLE, "Filme.K-pop.2025.1080p.WEB-DL.DUAL.5.1.mkv")
        val info = MediaInfo.Builder(url).setContentUrl(url).setContentType("video/mp4").setStreamType(MediaInfo.STREAM_TYPE_BUFFERED).setMetadata(meta).build()
        val item = TeldraCastConverter(koin.get()).toMediaItem(MediaQueueItem.Builder(info).build())
        val track = MusicItems.trackOf(item)
        Log.i("RIG", "film read back as music: id=${track.id} title=${track.title}")
        koin.get<MusicStore>().saveSession(SavedSession(listOf(track), 0, 1000, false, RepeatMode.OFF))
    }

    private fun open(title: String) {
        val wav = File(filesDir, "rig.wav").also(::tone)
        koin.get<MusicController>().videoCastScreen(true)
        val p = ExoPlayer.Builder(applicationContext).build()
        p.setMediaItem(MediaItem.Builder().setUri(android.net.Uri.fromFile(wav)).setMediaMetadata(MediaMetadata.Builder().setTitle(title).build()).build())
        p.prepare(); p.play()
        player = p
        session = VideoSessionService.open(this, p, VideoQueueControls({ false }, { true }, {}, {}, { Log.i("RIG", "queue.close") }))
    }

    private fun tone(f: File) {
        val n = 8000 * 900
        DataOutputStream(FileOutputStream(f).buffered()).use { o ->
            fun i32(v: Int) = o.writeInt(Integer.reverseBytes(v))
            fun i16(v: Int) = o.writeShort(java.lang.Short.reverseBytes(v.toShort()).toInt())
            o.writeBytes("RIFF"); i32(36 + n); o.writeBytes("WAVEfmt "); i32(16); i16(1); i16(1); i32(8000); i32(8000); i16(1); i16(8)
            o.writeBytes("data"); i32(n); o.write(ByteArray(n) { 128.toByte() })
        }
    }

    companion object { var session: MediaSession? = null; var player: ExoPlayer? = null }
}

/** Clears the app's cards the way a swipe does: the system refuses the ones it holds in place. */
class CardRigListener : NotificationListenerService() {
    override fun onListenerConnected() { now = this }
    override fun onListenerDisconnected() { now = null }
    companion object { var now: CardRigListener? = null }
}

class CardRigDismiss : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val nm = context.getSystemService(android.app.NotificationManager::class.java)
        nm.activeNotifications.forEach {
            Log.i("RIG", "dismiss id=${it.id} ongoing=${it.isOngoing} flags=${it.notification.flags.toString(16)}")
            // What the system does with a swipe: takes it out (if it may) and sends its intent.
            if (!it.isOngoing) nm.cancel(it.id)
            it.notification.deleteIntent.send()
        }
    }
}
