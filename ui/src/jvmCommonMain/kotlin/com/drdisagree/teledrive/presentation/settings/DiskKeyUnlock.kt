package com.drdisagree.teledrive.presentation.settings

import com.drdisagree.teledrive.core.common.AppError
import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.domain.repository.KeyBackupRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.SyncRepository
import com.drdisagree.teledrive.presentation.common.UiText
import com.drdisagree.teledrive.presentation.common.toUiText
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.disk_key_no_copy
import com.drdisagree.teledrive.resources.message_key_restored
import com.drdisagree.teledrive.resources.message_wrong_passphrase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Uma linha das «Chaves dos discos» (Definições › Segurança). */
data class DiskKeyRow(
    val chatId: Long,
    val name: String,
    /** Ficheiros que nenhuma chave deste aparelho abre. */
    val locked: Int,
    /** Este aparelho tem a Chave Teldra própria deste disco. */
    val teldraKey: Boolean
)

/**
 * Pedido do Bruno (20/12): a app ficava presa quando um disco tinha ficheiros na Chave Teldra.
 * Restaurar (todos os discos, `chatId` null) ou desbloquear um disco, com a mesma resposta
 * no Início e nas Definições. Devolve a mensagem a mostrar.
 */
internal suspend fun unlockWithPassphrase(
    keyBackupRepository: KeyBackupRepository,
    settingsRepository: SettingsRepository,
    syncRepository: SyncRepository,
    passphrase: String,
    chatId: Long?
): UiText = when (val result = keyBackupRepository.restore(passphrase.toCharArray(), chatId)) {
    is AppResult.Success -> if (result.value) {
        if (chatId == null) settingsRepository.update { it.copy(keyBackupCreated = true) }
        // Fora do ecrã: sair das Definições já não interrompe a reconstrução.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { syncRepository.fullResync() }
        UiText.Resource(Res.string.message_key_restored)
    } else {
        UiText.Resource(Res.string.message_wrong_passphrase)
    }
    is AppResult.Failure ->
        if (result.error is AppError.NotFound) UiText.Resource(Res.string.disk_key_no_copy)
        else result.error.toUiText()
}
