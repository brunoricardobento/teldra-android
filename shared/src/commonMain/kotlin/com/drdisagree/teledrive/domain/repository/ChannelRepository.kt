package com.drdisagree.teledrive.domain.repository

import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.domain.model.DriveChannel
import kotlinx.coroutines.flow.Flow

interface ChannelRepository {

    fun observeChannels(): Flow<List<DriveChannel>>

    suspend fun refresh(): AppResult<List<DriveChannel>>

    suspend fun refreshKnown(): AppResult<Unit>

    /** True only when the active drive's channel is confirmed gone. */
    suspend fun activeDriveMissing(): Boolean

    suspend fun pruneDeleted(): AppResult<Int>

    suspend fun create(label: String): AppResult<DriveChannel>

    /** [index] false lets onboarding defer indexing to the pass it runs at the end of setup. */
    suspend fun switchTo(chatId: Long, index: Boolean = true): AppResult<Unit>

    /**
     * Teldra: liga ou desliga um disco Telegram nas vistas por tipo (Galeria, Música,
     * Procurar). Vários podem estar ligados ao mesmo tempo; o principal continua a ser
     * o dos envios. Ligar um disco ainda não lido lê-o primeiro.
     */
    suspend fun setShown(chatId: Long, shown: Boolean): AppResult<Unit> = AppResult.Success(Unit)

    /** Teldra: reescreve os avisos de todos os discos na língua da app (ao mudar a língua). */
    suspend fun protectAll() {}

    suspend fun rename(chatId: Long, label: String): AppResult<Unit>

    suspend fun setPhoto(chatId: Long, imagePath: String?): AppResult<Unit>

    suspend fun setGeneratedPhoto(chatId: Long, pixels: IntArray, size: Int): AppResult<Unit>

    suspend fun deleteRemotely(chatId: Long): AppResult<Unit>

    suspend fun backupFolders(chatId: Long): Set<String>

    suspend fun setBackupFolders(chatId: Long, folders: Set<String>)

    suspend fun activeBackupFolders(chatId: Long): Set<String>

    suspend fun setBackupFolderPaused(chatId: Long, folder: String, paused: Boolean)
}
