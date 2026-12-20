package com.drdisagree.teledrive.domain.repository

import com.drdisagree.teledrive.core.common.AppResult

interface KeyBackupRepository {

    suspend fun createBackup(passphrase: CharArray, hint: String?): AppResult<Unit>

    /**
     * Lê as cópias de chaves e guarda as que a frase abre. `chatId` = só esse disco
     * (desbloquear um disco com Chave Teldra); null = todos os discos ligados.
     */
    suspend fun restore(passphrase: CharArray, chatId: Long? = null): AppResult<Boolean>

    /**
     * Stored in plaintext, so it can be read without the passphrase. Com `chatId`, a dica da
     * Chave Teldra desse disco (se a tiver), senão a da Chave TeleDrive.
     */
    suspend fun backupHint(chatId: Long? = null): AppResult<String?>
}
