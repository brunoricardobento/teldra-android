package com.drdisagree.teledrive.domain.repository

import com.drdisagree.teledrive.core.common.AppError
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

    // ---- Teldra (20/12): esqueci-me da frase ----

    /**
     * Código de recuperação novo para a chave de `chatId` (a Chave Teldra dele, se este aparelho a
     * tiver; senão a Chave TeleDrive). O código anterior dessa chave deixa de servir.
     */
    suspend fun createRecoveryCode(chatId: Long? = null): AppResult<String> =
        AppResult.Failure(AppError.UnsupportedOperation())

    /** Código de 10 minutos para outro aparelho receber a chave de `chatId` sem a frase. */
    suspend fun createTransferCode(chatId: Long? = null): AppResult<TransferCode> =
        AppResult.Failure(AppError.UnsupportedOperation())

    /** Apaga já um código de passagem que ainda não foi usado. */
    suspend fun cancelTransferCode(code: TransferCode) {}

    /** Abre uma chave com o código de recuperação (24) ou o código de outro aparelho (8). */
    suspend fun useCode(code: String): AppResult<CodeOutcome> =
        AppResult.Failure(AppError.UnsupportedOperation())

    /**
     * Mudar a frase da Chave Teldra de um disco sem saber a antiga (este aparelho já tem a chave).
     * Com `removeOld`, as cópias antigas da frase saem do canal.
     */
    suspend fun changeDiskPassphrase(chatId: Long, passphrase: CharArray, hint: String?, removeOld: Boolean): AppResult<Unit> =
        AppResult.Failure(AppError.UnsupportedOperation())
}

data class TransferCode(val code: String, val expiresAtMillis: Long, val chatId: Long, val messageId: Long)

sealed interface CodeOutcome {
    data class Opened(val teldraKey: Boolean, val chatId: Long) : CodeOutcome
    /** Nem 24 nem 8 caracteres. */
    data object Incomplete : CodeOutcome
    /** Código de outro aparelho com mais de 10 minutos. */
    data object Expired : CodeOutcome
    data object WrongCode : CodeOutcome
}
