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
    chatId: Long?,
    recovery: KeyRecoveryCenter
): UiText = when (val result = keyBackupRepository.restore(passphrase.toCharArray(), chatId)) {
    is AppResult.Success -> if (result.value) {
        if (chatId == null) settingsRepository.update { it.copy(keyBackupCreated = true) }
        // 20/12: relê de raiz os discos em causa e, se ficarem ficheiros fechados (outra chave,
        // outra frase), diz quantos e abre logo «Recuperar a chave».
        checkStillLocked(syncRepository, settingsRepository, recovery, chatId)
        UiText.Resource(Res.string.message_key_restored)
    } else {
        // Frase errada: as outras formas de recuperar a chave, logo ali (pedido do Bruno, 20/12).
        recovery.open(RecoverPrompt(chatId, UiText.Resource(Res.string.message_wrong_passphrase)))
        UiText.Resource(Res.string.message_wrong_passphrase)
    }
    is AppResult.Failure ->
        if (result.error is AppError.NotFound) {
            recovery.open(RecoverPrompt(chatId, UiText.Resource(Res.string.disk_key_no_copy)))
            UiText.Resource(Res.string.disk_key_no_copy)
        } else result.error.toUiText()
}
