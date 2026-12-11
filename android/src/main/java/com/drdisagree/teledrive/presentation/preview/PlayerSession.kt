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
}
