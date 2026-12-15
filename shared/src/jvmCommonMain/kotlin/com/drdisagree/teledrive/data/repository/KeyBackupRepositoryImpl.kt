package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.crypto.KeyRing

import com.drdisagree.teledrive.core.common.AppError
import com.drdisagree.teledrive.core.files.AppStoragePaths
import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.crypto.CryptoKeys
import com.drdisagree.teledrive.core.crypto.KeyBackupCodec
import com.drdisagree.teledrive.core.crypto.KeyUnavailableException
import com.drdisagree.teledrive.core.crypto.WrappedKeyRepository
import com.drdisagree.teledrive.core.telegram.RemoteDocument
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramDownloadEvent
import com.drdisagree.teledrive.core.telegram.TelegramException
import com.drdisagree.teledrive.core.telegram.TelegramUploadEvent
import com.drdisagree.teledrive.domain.repository.KeyBackupRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.first
import java.io.File

class KeyBackupRepositoryImpl(
    private val storagePaths: AppStoragePaths,
    private val telegramClient: TelegramClient,
    private val keyBackupCodec: KeyBackupCodec,
    private val wrappedKeyRepository: WrappedKeyRepository,
    private val settingsRepository: SettingsRepository
) : KeyBackupRepository {

    override suspend fun createBackup(
        passphrase: CharArray,
        hint: String?
    ): AppResult<Unit> = runTelegram {
        val chatId = storageChatId()
        val previous = existingBackup(chatId)
        if (previous != null && !wrappedKeyRepository.exists(CryptoKeys.CONTENT)) {
            return@runTelegram AppResult.Failure(
                AppError.UnsupportedOperation(
                    "This channel already holds a key backup, and this device has no " +
                            "key yet. Restore the existing backup with its passphrase first, " +
                            "or files encrypted with the old key can never be decrypted."
                )
            )
        }
        val contentKey = wrappedKeyRepository.getOrCreate(CryptoKeys.CONTENT)
        val blob = keyBackupCodec.encode(contentKey, passphrase, hint)

        previous?.let {
            telegramClient.deleteMessages(chatId, listOf(it.messageId))
        }

        val staging = File(storagePaths.cacheDir, KeyBackupCodec.BACKUP_FILE_NAME)
        staging.writeBytes(blob)
        try {
            telegramClient.uploadDocument(
                chatId = chatId,
                localPath = staging.absolutePath,
                fileName = KeyBackupCodec.BACKUP_FILE_NAME,
                mimeType = "application/octet-stream",
                caption = BACKUP_MARKER
            ).collect { event ->
                if (event is TelegramUploadEvent.Completed) Unit
            }
        } finally {
            staging.delete()
        }
        AppResult.Success(Unit)
    }

    /**
     * Como no Teldra do PC: lê TODAS as cópias de chaves dos discos ligados (a do TeleDrive,
     * «#teledrive-keybackup», e as Chaves Teldra, «#teldra-keybackup», incluindo cópias
     * antigas) e guarda todas as que a frase abre. A frase é experimentada como foi escrita
     * e, se nada abrir, com as diferenças típicas do teclado (espaços, maiúscula, acentos).
     */
    override suspend fun restore(passphrase: CharArray): AppResult<Boolean> = runTelegram {
        val prefs = settingsRepository.preferences.first()
        val chats = (listOf(storageChatId()) + prefs.extraActiveChats).distinct()
        val copies = chats.flatMap { chat -> allBackups(chat).map { chat to it } }
        if (copies.isEmpty()) return@runTelegram AppResult.Failure(AppError.NotFound)
        val blobs = copies.mapNotNull { (chat, doc) -> download(doc)?.let { Triple(chat, doc, it) } }
        var opened = 0
        val tryPhrases = listOf(passphrase) + variants(passphrase).filterNot { it.contentEquals(passphrase) }
        for ((index, phrase) in tryPhrases.withIndex()) {
            // Mais recentes primeiro: a cópia mais nova de cada tipo é a chave em uso.
            for ((chat, doc, blob) in blobs.sortedByDescending { it.second.messageId }) {
                val key = keyBackupCodec.decode(blob, phrase) ?: continue
                val teldra = doc.fileName.equals(TELDRA_FILE, ignoreCase = true) || doc.caption.startsWith(TELDRA_MARKER)
                if (isTeleDriveDriveKey(doc, blob)) {
                    // Chave própria de um disco do TeleDrive 1.8: nunca passa a ser a chave
                    // partilhada; este disco passa a escrever «tdk1:» com ela, como o PC.
                    KeyRing.setTeleDriveDiskKey(chat, key)
                } else {
                    KeyRing.learn(key, teleDrive = !teldra, chatId = chat)
                }
                opened++
            }
            if (opened > 0 || index >= MAX_VARIANTS) break
        }
        AppResult.Success(opened > 0)
    }

    /** As cópias de chaves de um disco (todas, mais recentes primeiro). */
    private suspend fun allBackups(chatId: Long): List<RemoteDocument> {
        val out = ArrayList<RemoteDocument>()
        var fromMessageId = 0L
        var pages = 0
        while (pages++ < MAX_PAGES) {
            val page = telegramClient.fetchDocuments(chatId, fromMessageId, PAGE_SIZE)
            out += page.documents.filter {
                it.fileName.equals(KeyBackupCodec.BACKUP_FILE_NAME, true) || it.caption.startsWith(BACKUP_MARKER) ||
                    it.fileName.equals(TELDRA_FILE, true) || it.caption.startsWith(TELDRA_MARKER)
            }
            if (page.nextFromMessageId == 0L) break
            fromMessageId = page.nextFromMessageId
        }
        return out
    }

    private suspend fun download(document: RemoteDocument): ByteArray? {
        var localPath: String? = null
        runCatching {
            telegramClient.downloadDocument(document.remoteFileId).collect { event ->
                if (event is TelegramDownloadEvent.Completed) localPath = event.localPath
            }
        }
        return localPath?.let(::File)?.takeIf { it.exists() }?.readBytes()
    }

    /** As mesmas formas da frase que o PC experimenta (cifra.js, variantesFrase). */
    private fun variants(phrase: CharArray): List<CharArray> {
        val f = String(phrase)
        val out = LinkedHashSet<String>()
        fun flip(x: String): String {
            if (x.isEmpty()) return x
            val first = x.substring(0, x.offsetByCodePoints(0, 1))
            val up = first.uppercase(java.util.Locale("pt")); val low = first.lowercase(java.util.Locale("pt"))
            return (if (first == up) low else up) + x.substring(first.length)
        }
        val bases = listOf(f, f.trim(), f.trim().replace(Regex("\\s+"), " "))
        bases.forEach { out += it }
        bases.forEach { out += java.text.Normalizer.normalize(it, java.text.Normalizer.Form.NFC); out += java.text.Normalizer.normalize(it, java.text.Normalizer.Form.NFD) }
        out.toList().forEach { out += flip(it) }
        val t = f.trim().replace(Regex("\\s+"), " ")
        out += "$t "; out += flip(t) + " "
        return out.filter { it.isNotEmpty() }.take(12).map { it.toCharArray() }
    }

    override suspend fun backupHint(): AppResult<String?> = runTelegram {
        val blob = downloadBackupBlob()
            ?: return@runTelegram AppResult.Failure(AppError.NotFound)
        AppResult.Success(keyBackupCodec.readInfo(blob)?.hint)
    }

    private suspend fun downloadBackupBlob(): ByteArray? {
        val chatId = storageChatId()
        val document = existingBackup(chatId) ?: return null
        var localPath: String? = null
        telegramClient.downloadDocument(document.remoteFileId).collect { event ->
            if (event is TelegramDownloadEvent.Completed) localPath = event.localPath
        }
        return localPath?.let(::File)?.takeIf { it.exists() }?.readBytes()
    }

    private suspend fun existingBackup(chatId: Long): RemoteDocument? {
        var fromMessageId = 0L
        var pages = 0
        while (pages++ < MAX_PAGES) {
            val page = telegramClient.fetchDocuments(chatId, fromMessageId, PAGE_SIZE)
            page.documents.firstOrNull {
                (it.fileName == KeyBackupCodec.BACKUP_FILE_NAME ||
                        it.caption.startsWith(BACKUP_MARKER)) && !it.caption.contains(DRIVE_KEY_MARKER)
            }?.let { return it }
            if (page.nextFromMessageId == 0L) return null
            fromMessageId = page.nextFromMessageId
        }
        return null
    }

    private suspend fun storageChatId(): Long {
        val prefs = settingsRepository.preferences.first()
        val chatId = telegramClient.ensureStorageChat(prefs.storageChatId)
        if (chatId != prefs.storageChatId) {
            settingsRepository.update { it.copy(storageChatId = chatId) }
        }
        return chatId
    }

    private suspend fun <T> runTelegram(block: suspend () -> AppResult<T>): AppResult<T> = try {
        block()
    } catch (e: TelegramException) {
        AppResult.Failure(
            if (e.isRateLimit) AppError.RateLimited(e.retryAfterSeconds ?: 0)
            else AppError.TelegramError(e.code, e.message)
        )
    } catch (_: KeyUnavailableException) {
        AppResult.Failure(AppError.KeyUnreadable)
    }

    /** Cópia «#drivekey» do TeleDrive 1.8 (legenda) ou TDKB v2 com âmbito de disco. */
    private fun isTeleDriveDriveKey(doc: RemoteDocument, blob: ByteArray): Boolean =
        doc.caption.contains(DRIVE_KEY_MARKER) || keyBackupCodec.isDriveKey(blob)

    companion object {
        private const val DRIVE_KEY_MARKER = "#drivekey"
        private const val BACKUP_MARKER = "#teledrive-keybackup"
        private const val TELDRA_MARKER = "#teldra-keybackup"
        private const val TELDRA_FILE = "teldra.keybackup"
        /** Cada forma da frase custa ~1 s por cópia no telemóvel (PBKDF2 310 000). */
        private const val MAX_VARIANTS = 6
        private const val PAGE_SIZE = 100
        private const val MAX_PAGES = 200
    }
}
