package com.drdisagree.teledrive.core.video

import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * The VLC player as Media3 sees a player, so that its videos get the same media card as the others
 * ([VideoSessionService]). VLC does the playing: this only tells how it is and passes the buttons on.
 */
@UnstableApi
class VlcCardPlayer(
    private val position: () -> Long,
    private val onPlay: () -> Unit,
    private val onPause: () -> Unit,
    private val onSeek: (Long) -> Unit,
) : SimpleBasePlayer(Looper.getMainLooper()) {

    private var title = ""
    private var running = false
    private var lengthMs = 0L

    fun update(title: String, running: Boolean, lengthMs: Long) {
        if (title == this.title && running == this.running && lengthMs == this.lengthMs) return
        this.title = title
        this.running = running
        this.lengthMs = lengthMs
        invalidateState()
    }

    override fun getState(): State = State.Builder()
        .setAvailableCommands(COMMANDS)
        .setPlaylist(
            listOf(
                MediaItemData.Builder("vlc")
                    .setMediaItem(MediaItem.Builder().setMediaId("vlc").setMediaMetadata(MediaMetadata.Builder().setTitle(title).build()).build())
                    .setDurationUs(if (lengthMs > 0) lengthMs * 1000 else C.TIME_UNSET)
                    .setIsSeekable(lengthMs > 0)
                    .build()
            )
        )
        .setPlaybackState(Player.STATE_READY)
        .setPlayWhenReady(running, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        .setContentPositionMs(PositionSupplier { position().coerceAtLeast(0) })
        .build()

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (playWhenReady) onPlay() else onPause()
        running = playWhenReady
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        onSeek(if (positionMs == C.TIME_UNSET) 0 else positionMs)
        return Futures.immediateVoidFuture()
    }

    private companion object {
        val COMMANDS: Player.Commands = Player.Commands.Builder()
            .addAll(
                Player.COMMAND_PLAY_PAUSE,
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_DEFAULT_POSITION,
                Player.COMMAND_SEEK_BACK,
                Player.COMMAND_SEEK_FORWARD,
                Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                Player.COMMAND_GET_TIMELINE,
                Player.COMMAND_GET_METADATA,
            )
            .build()
    }
}
