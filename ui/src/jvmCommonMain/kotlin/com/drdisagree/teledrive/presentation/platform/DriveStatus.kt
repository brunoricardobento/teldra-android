package com.drdisagree.teledrive.presentation.platform

import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** Teldra: estado do Google Drive (G:) para o Início e a Galeria; só a app Android o tem. */
interface DriveStatus {
    /** Ligado (com sessão iniciada). */
    val connected: Flow<Boolean>
    /** Espaço (usado, limite) em bytes; limite < 0 = sem limite; null = sem ligação. */
    suspend fun quota(): Pair<Long, Long>?
}

object NoDriveStatus : DriveStatus {
    override val connected: Flow<Boolean> = flowOf(false)
    override suspend fun quota(): Pair<Long, Long>? = null
}

val LocalDriveStatus = staticCompositionLocalOf<DriveStatus> { NoDriveStatus }
