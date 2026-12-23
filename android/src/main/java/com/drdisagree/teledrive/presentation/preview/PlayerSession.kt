package com.drdisagree.teledrive.presentation.preview

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.drdisagree.teledrive.core.music.SleepTimer

@Stable
class PlayerSession {
    var speed by mutableFloatStateOf(1f)
    var resizeMode by mutableStateOf(PlayerResizeMode.FIT)
    /** Temporizador para desligar (o mesmo da música): segue de um vídeo para o outro. */
    var sleep by mutableStateOf<SleepTimer>(SleepTimer.Off)

    private val localPlayers = mutableListOf<() -> Unit>()

    /** Registers how to pause a player running on this phone; returns how to unregister it. */
    fun onPauseLocal(pause: () -> Unit): () -> Unit {
        localPlayers += pause
        return { localPlayers -= pause }
    }

    /** Pauses what plays on this phone (not on the TV), at once: another app is about to play. */
    fun pauseLocal() = localPlayers.toList().forEach { it() }
}
