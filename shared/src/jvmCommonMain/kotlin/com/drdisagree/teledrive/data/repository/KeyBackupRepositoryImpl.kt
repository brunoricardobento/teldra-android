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
import com.drdisagree.teledrive.core.telegram.RemoteKeyText
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramDownloadEvent
import com.drdisagree.teledrive.core.telegram.TelegramException
import com.drdisagree.teledrive.core.telegram.TelegramUploadEvent
import com.drdisagree.teledrive.core.crypto.KeyCodes
import com.drdisagree.teledrive.domain.repository.CodeOutcome
import com.drdisagree.teledrive.domain.repository.KeyBackupRepository
import com.drdisagree.teledrive.domain.repository.TransferCode
import com.drdisagree.teledrive.domain.repository.IncomingKeyRequest
import com.drdisagree.teledrive.domain.repository.KeyRequestState
import com.drdisagree.teledrive.domain.repository.KeyRequestTicket
import com.drdisagree.teledrive.core.crypto.KeyRequest
import java.security.KeyPair
import java.security.interfaces.ECPrivateKey
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.io.encoding.Base64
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
     *
     * 20/12 (pedido do Bruno): a Chave Teldra que o PC cria é uma MENSAGEM DE TEXTO
     * («#teldra-keybackup» + Base64), não um documento. Antes só se liam documentos, por isso
     * os ficheiros na Chave Teldra ficavam fechados para sempre no telemóvel.
     */
    override suspend fun restore(passphrase: CharArray, chatId: Long?): AppResult<Boolean> = runTelegram {
        val chats = if (chatId != null) listOf(chatId) else activeChats()
        val copies = chats.flatMap { chat -> allCopies(chat) }
        if (copies.isEmpty()) return@runTelegram AppResult.Failure(AppError.NotFound)
        // A disk's newest Teldra copy holds the key in use; older ones may hold retired keys.
        val newestTeldra = copies.filter { it.teldra }.groupBy { it.chatId }
            .mapValues { (_, list) -> list.maxOf { it.messageId } }
        var opened = 0
        val tryPhrases = listOf(passphrase) + variants(passphrase).filterNot { it.contentEquals(passphrase) }
        for ((index, phrase) in tryPhrases.withIndex()) {
            // Mais recentes primeiro: a cópia mais nova de cada tipo é a chave em uso.
            for (copy in copies.sortedByDescending { it.messageId }) {
                val key = keyBackupCodec.decode(copy.blob, phrase) ?: continue
                if (copy.teleDriveDiskKey) {
                    // Chave própria de um disco do TeleDrive 1.8: nunca passa a ser a chave
                    // partilhada; este disco passa a escrever «tdk1:» com ela, como o PC.
                    KeyRing.setTeleDriveDiskKey(copy.chatId, key)
                } else {
                    KeyRing.learn(
                        key,
                        teleDrive = !copy.teldra,
                        chatId = copy.chatId,
                        current = copy.teldra && newestTeldra[copy.chatId] == copy.messageId
                    )
                }
                opened++
            }
            if (opened > 0 || index >= MAX_VARIANTS) break
        }
        AppResult.Success(opened > 0)
    }

    private class Copy(
        val chatId: Long,
        val messageId: Long,
        val blob: ByteArray,
        val teldra: Boolean,
        val teleDriveDiskKey: Boolean
    )

    private suspend fun activeChats(): List<Long> {
        val prefs = settingsRepository.preferences.first()
        return (listOf(storageChatId()) + prefs.extraActiveChats).distinct()
    }

    /** Todas as cópias de chaves de um disco: documentos e mensagens de texto. */
    private suspend fun allCopies(chatId: Long): List<Copy> {
        val (documents, texts) = allBackups(chatId)
        val fromDocs = documents.mapNotNull { doc ->
            val blob = download(doc) ?: return@mapNotNull null
            val teldra = doc.fileName.equals(TELDRA_FILE, ignoreCase = true) || doc.caption.startsWith(TELDRA_MARKER)
            Copy(chatId, doc.messageId, blob, teldra, !teldra && isTeleDriveDriveKey(doc.caption, blob))
        }
        // Só as cópias da frase: os códigos (#teldra-recovery / #teldra-keytransfer) não abrem com ela.
        val fromTexts = texts.filter { it.text.startsWith(TELDRA_MARKER) }.mapNotNull { t ->
            val blob = t.blob() ?: return@mapNotNull null
            Copy(chatId, t.messageId, blob, teldra = true, teleDriveDiskKey = false)
        }
        return fromDocs + fromTexts
    }

    /** As cópias de chaves de um disco (todas, mais recentes primeiro). */
    private suspend fun allBackups(chatId: Long): Pair<List<RemoteDocument>, List<RemoteKeyText>> {
        val out = ArrayList<RemoteDocument>()
        val texts = ArrayList<RemoteKeyText>()
        var fromMessageId = 0L
        var pages = 0
        while (pages++ < MAX_PAGES) {
            val page = telegramClient.fetchDocuments(chatId, fromMessageId, PAGE_SIZE)
            out += page.documents.filter {
                it.fileName.equals(KeyBackupCodec.BACKUP_FILE_NAME, true) || it.caption.startsWith(BACKUP_MARKER) ||
                    it.fileName.equals(TELDRA_FILE, true) || it.caption.startsWith(TELDRA_MARKER)
            }
            texts += page.keyTexts
            if (page.nextFromMessageId == 0L) break
            fromMessageId = page.nextFromMessageId
        }
        return out to texts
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

    /**
     * 20/12 (pedido do Bruno): «A ler a dica…» ficava preso. Lia o canal inteiro (até 20 000
     * mensagens, e descarregava cada cópia) sem limite de tempo, muitas vezes enquanto o índice se
     * refazia. Agora lê no máximo [HINT_PAGES] páginas e desiste ao fim de [HINT_TIMEOUT_MS].
     */
    override suspend fun backupHint(chatId: Long?): AppResult<String?> =
        withTimeoutOrNull(HINT_TIMEOUT_MS) {
            runTelegram {
                if (chatId != null) {
                    // Dica da Chave Teldra mais recente deste disco (a que está em uso), senão a da TeleDrive.
                    val text = hintTexts(chatId)
                    if (text != null) return@runTelegram AppResult.Success(text.blob()?.let { keyBackupCodec.readInfo(it)?.hint })
                }
                val blob = downloadBackupBlob(HINT_PAGES)
                    ?: return@runTelegram AppResult.Failure(AppError.NotFound)
                AppResult.Success(keyBackupCodec.readInfo(blob)?.hint)
            }
        } ?: AppResult.Failure(AppError.Timeout("hint"))

    /** A cópia mais recente da Chave Teldra de um disco, nas primeiras páginas do canal. */
    private suspend fun hintTexts(chatId: Long): RemoteKeyText? {
        var fromMessageId = 0L
        var pages = 0
        while (pages++ < HINT_PAGES) {
            val page = telegramClient.fetchDocuments(chatId, fromMessageId, PAGE_SIZE)
            page.keyTexts.filter { it.text.startsWith(TELDRA_MARKER) }.maxByOrNull { it.messageId }?.let { return it }
            if (page.nextFromMessageId == 0L) return null
            fromMessageId = page.nextFromMessageId
        }
        return null
    }

    private suspend fun downloadBackupBlob(maxPages: Int = MAX_PAGES): ByteArray? {
        val chatId = storageChatId()
        val document = existingBackup(chatId, maxPages) ?: return null
        var localPath: String? = null
        telegramClient.downloadDocument(document.remoteFileId).collect { event ->
            if (event is TelegramDownloadEvent.Completed) localPath = event.localPath
        }
        return localPath?.let(::File)?.takeIf { it.exists() }?.readBytes()
    }

    private suspend fun existingBackup(chatId: Long, maxPages: Int = MAX_PAGES): RemoteDocument? {
        var fromMessageId = 0L
        var pages = 0
        while (pages++ < maxPages) {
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

    // ---------------------------------------------------------------- esqueci-me da frase (20/12)

    /** A chave e o âmbito que um disco usa neste aparelho: a Chave Teldra dele, senão a TeleDrive. */
    private fun scopeFor(chatId: Long?): Pair<String, ByteArray>? {
        chatId?.let { KeyRing.diskKey(it) }?.let { return KeyCodes.SCOPE_TELDRA to it }
        val shared = wrappedKeyRepository.get(CryptoKeys.CONTENT) ?: return null
        return KeyCodes.SCOPE_TELEDRIVE to shared
    }

    /** Mensagens de texto de um tipo (código de recuperação ou de passagem), mais recentes primeiro. */
    private suspend fun codeTexts(chatId: Long, marker: String): List<RemoteKeyText> {
        val out = ArrayList<RemoteKeyText>()
        var fromMessageId = 0L
        var pages = 0
        // O código de passagem é recente; o de recuperação pode ter meses.
        val maxPages = if (marker == RemoteKeyText.TRANSFER) 3 else MAX_PAGES
        while (pages++ < maxPages) {
            val page = telegramClient.fetchDocuments(chatId, fromMessageId, PAGE_SIZE)
            out += page.keyTexts.filter { it.text.startsWith(marker) }
            if (page.nextFromMessageId == 0L) break
            fromMessageId = page.nextFromMessageId
        }
        return out.sortedByDescending { it.messageId }
    }

    private fun codeMessage(marker: String, scope: String, blob: ByteArray, expires: Long? = null): String =
        "$marker $scope" + (expires?.let { " $it" } ?: "") + "\n" + Base64.Default.encode(blob)

    override suspend fun createRecoveryCode(chatId: Long?): AppResult<String> = runTelegram {
        val (scope, key) = scopeFor(chatId) ?: return@runTelegram AppResult.Failure(AppError.KeyUnreadable)
        // Chave Teldra: só no canal do disco. Chave TeleDrive: em todos os discos que a usam.
        val chats = if (scope == KeyCodes.SCOPE_TELDRA) listOf(chatId!!)
        else activeChats().filter { KeyRing.diskKey(it) == null }.ifEmpty { listOf(storageChatId()) }
        val old = chats.flatMap { chat ->
            codeTexts(chat, RemoteKeyText.RECOVERY).filter { it.header.getOrNull(1) == scope }.map { chat to it.messageId }
        }
        val code = KeyCodes.newCode(KeyCodes.RECOVERY_LENGTH)
        val text = codeMessage(RemoteKeyText.RECOVERY, scope, keyBackupCodec.encode(key, code.toCharArray(), null))
        for (chat in chats) telegramClient.sendText(chat, text)
        // Só depois de as novas estarem no canal: o código anterior deixa de servir.
        old.groupBy({ it.first }, { it.second }).forEach { (chat, ids) ->
            runCatching { telegramClient.deleteMessages(chat, ids) }
        }
        AppResult.Success(KeyCodes.display(code))
    }

    override suspend fun createTransferCode(chatId: Long?): AppResult<TransferCode> = runTelegram {
        val (scope, key) = scopeFor(chatId) ?: return@runTelegram AppResult.Failure(AppError.KeyUnreadable)
        val chat = chatId ?: storageChatId()
        val code = KeyCodes.newCode(KeyCodes.TRANSFER_LENGTH)
        val expires = System.currentTimeMillis() + KeyCodes.TRANSFER_MILLIS
        val text = codeMessage(RemoteKeyText.TRANSFER, scope, keyBackupCodec.encode(key, code.toCharArray(), null), expires)
        val messageId = telegramClient.sendText(chat, text)
        AppResult.Success(TransferCode(KeyCodes.display(code), expires, chat, messageId))
    }

    override suspend fun cancelTransferCode(code: TransferCode) {
        runCatching { telegramClient.deleteMessages(code.chatId, listOf(code.messageId)) }
    }

    override suspend fun useCode(code: String): AppResult<CodeOutcome> = runTelegram {
        val clean = KeyCodes.normalize(code)
        val marker = when (clean.length) {
            KeyCodes.RECOVERY_LENGTH -> RemoteKeyText.RECOVERY
            KeyCodes.TRANSFER_LENGTH -> RemoteKeyText.TRANSFER
            else -> return@runTelegram AppResult.Success(CodeOutcome.Incomplete)
        }
        val transfer = marker == RemoteKeyText.TRANSFER
        var expired = 0
        for (chat in activeChats()) {
            for (t in codeTexts(chat, marker)) {
                val expires = t.header.getOrNull(2)?.toLongOrNull()
                if (expires != null && expires < System.currentTimeMillis()) {
                    expired++
                    runCatching { telegramClient.deleteMessages(chat, listOf(t.messageId)) }
                    continue
                }
                val blob = t.blob() ?: continue
                val key = keyBackupCodec.decode(blob, clean.toCharArray()) ?: continue
                val teldra = t.header.getOrNull(1) == KeyCodes.SCOPE_TELDRA
                // A transfer code was just made by another device with the key in use; a recovery
                // code can be old.
                KeyRing.learn(key, teleDrive = !teldra, chatId = chat, current = transfer)
                if (transfer) runCatching { telegramClient.deleteMessages(chat, listOf(t.messageId)) }
                return@runTelegram AppResult.Success(CodeOutcome.Opened(teldra, chat))
            }
        }
        AppResult.Success(if (transfer && expired > 0) CodeOutcome.Expired else CodeOutcome.WrongCode)
    }

    override suspend fun changeDiskPassphrase(
        chatId: Long,
        passphrase: CharArray,
        hint: String?,
        removeOld: Boolean
    ): AppResult<Unit> = runTelegram {
        val key = KeyRing.diskKey(chatId) ?: return@runTelegram AppResult.Failure(AppError.KeyUnreadable)
        val old = if (removeOld) allCopies(chatId).filter { it.teldra && !it.teleDriveDiskKey }.map { it.messageId } else emptyList()
        val blob = keyBackupCodec.encode(key, passphrase, hint)
        val id = telegramClient.sendText(chatId, "$TELDRA_MARKER\n" + Base64.Default.encode(blob))
        val gone = old.filter { it != id }
        if (gone.isNotEmpty()) runCatching { telegramClient.deleteMessages(chatId, gone) }
        AppResult.Success(Unit)
    }

    // ---------------------------------------------------------------- pedir a outro aparelho (20/12)

    /** Pedidos feitos por este aparelho: a chave privada só vive aqui, em memória, até à resposta. */
    private val ownRequests = ConcurrentHashMap<Long, KeyPair>()
    /** Pedidos de outros aparelhos já respondidos aqui (não voltam a aparecer). */
    private val answered = ConcurrentHashMap.newKeySet<Long>()

    /** Só as mensagens mais recentes do canal: os pedidos e as respostas são de há poucos minutos. */
    private suspend fun recentKeyTexts(chatId: Long, marker: String): List<RemoteKeyText> =
        telegramClient.fetchDocuments(chatId, 0L, REQUEST_SCAN).keyTexts.filter { it.text.startsWith(marker) }

    override suspend fun createKeyRequest(chatId: Long?): AppResult<KeyRequestTicket> = runTelegram {
        val chat = chatId ?: storageChatId()
        val pair = KeyRequest.newKeyPair()
        val pub = KeyRequest.encodePublic(pair.public as java.security.interfaces.ECPublicKey)
        val expires = System.currentTimeMillis() + KeyRequest.VALID_MILLIS
        val id = telegramClient.sendText(chat, KeyRequest.requestText(expires, pub))
        ownRequests[id] = pair
        AppResult.Success(KeyRequestTicket(chat, id, KeyRequest.confirmationCode(pub), expires))
    }

    override suspend fun checkKeyRequest(ticket: KeyRequestTicket): AppResult<KeyRequestState> = runTelegram {
        val pair = ownRequests[ticket.messageId] ?: return@runTelegram AppResult.Success(KeyRequestState.Expired)
        val found = recentKeyTexts(ticket.chatId, KeyRequest.REPLY).firstNotNullOfOrNull { t ->
            KeyRequest.parseReply(t.text)?.takeIf { it.requestId == KeyRequest.serverMessageId(ticket.messageId) }?.let { t.messageId to it }
        }
        if (found == null) {
            if (ticket.expiresAtMillis < System.currentTimeMillis()) {
                ownRequests.remove(ticket.messageId)
                runCatching { telegramClient.deleteMessages(ticket.chatId, listOf(ticket.messageId)) }
                return@runTelegram AppResult.Success(KeyRequestState.Expired)
            }
            return@runTelegram AppResult.Success(KeyRequestState.Waiting)
        }
        val (replyId, reply) = found
        ownRequests.remove(ticket.messageId)
        runCatching { telegramClient.deleteMessages(ticket.chatId, listOf(ticket.messageId, replyId)) }
        if (!reply.accepted) return@runTelegram AppResult.Success(KeyRequestState.Declined)
        val keys = runCatching { KeyRequest.open(pair.private as ECPrivateKey, reply.blob!!) }.getOrNull()
        if (keys.isNullOrEmpty()) return@runTelegram AppResult.Success(KeyRequestState.Failed)
        // As chaves anteriores deste aparelho nunca se perdem (ficam como antigas no KeyRing).
        for (k in keys) KeyRing.learn(k.key, teleDrive = k.scope != KeyCodes.SCOPE_TELDRA, chatId = ticket.chatId, current = true)
        AppResult.Success(KeyRequestState.Received(keys.any { it.scope == KeyCodes.SCOPE_TELDRA }, ticket.chatId))
    }

    override suspend fun cancelKeyRequest(ticket: KeyRequestTicket) {
        ownRequests.remove(ticket.messageId)
        runCatching { telegramClient.deleteMessages(ticket.chatId, listOf(ticket.messageId)) }
    }

    /** As chaves que este aparelho pode dar para um disco: a Chave Teldra dele e a Chave TeleDrive. */
    private fun keysToGive(chatId: Long): List<KeyRequest.GivenKey> = buildList {
        KeyRing.diskKey(chatId)?.let { add(KeyRequest.GivenKey(KeyCodes.SCOPE_TELDRA, it)) }
        wrappedKeyRepository.get(CryptoKeys.CONTENT)?.let { add(KeyRequest.GivenKey(KeyCodes.SCOPE_TELEDRIVE, it)) }
    }

    override suspend fun incomingKeyRequests(): List<IncomingKeyRequest> {
        val now = System.currentTimeMillis()
        // Sem ensureStorageChat: isto corre de 30 em 30 s e nunca deve criar nada.
        val prefs = settingsRepository.preferences.first()
        val chats = (listOfNotNull(prefs.storageChatId) + prefs.extraActiveChats).distinct()
        return chats.flatMap { chat ->
            if (keysToGive(chat).isEmpty()) return@flatMap emptyList()
            runCatching { recentKeyTexts(chat, KeyRequest.REQUEST) }.getOrDefault(emptyList()).mapNotNull { t ->
                if (ownRequests.containsKey(t.messageId) || answered.contains(t.messageId)) return@mapNotNull null
                val r = KeyRequest.parseRequest(t.text) ?: return@mapNotNull null
                if (r.expires < now) return@mapNotNull null
                IncomingKeyRequest(chat, t.messageId, r.device, KeyRequest.confirmationCode(r.publicKey), r.expires, r.publicKey)
            }
        }
    }

    override suspend fun answerKeyRequest(request: IncomingKeyRequest, accept: Boolean): AppResult<Unit> = runTelegram {
        answered += request.messageId
        if (request.expiresAtMillis < System.currentTimeMillis()) return@runTelegram AppResult.Failure(AppError.Timeout("key request"))
        val blob = if (accept) KeyRequest.seal(request.publicKey, keysToGive(request.chatId)) else null
        telegramClient.sendText(request.chatId, KeyRequest.replyText(KeyRequest.serverMessageId(request.messageId), blob))
        AppResult.Success(Unit)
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
    private fun isTeleDriveDriveKey(caption: String, blob: ByteArray): Boolean =
        caption.contains(DRIVE_KEY_MARKER) || keyBackupCodec.isDriveKey(blob)

    companion object {
        private const val DRIVE_KEY_MARKER = "#drivekey"
        private const val BACKUP_MARKER = "#teledrive-keybackup"
        private const val TELDRA_MARKER = "#teldra-keybackup"
        private const val TELDRA_FILE = "teldra.keybackup"
        /** Cada forma da frase custa ~1 s por cópia no telemóvel (PBKDF2 310 000). */
        private const val MAX_VARIANTS = 6
        private const val PAGE_SIZE = 100
        /** A dica: no máximo 5 páginas e 15 s (antes lia o canal inteiro, sem limite). */
        private const val HINT_PAGES = 5
        private const val HINT_TIMEOUT_MS = 15_000L
        /** Pedidos e respostas de chave: só as 30 mensagens mais recentes do canal. */
        private const val REQUEST_SCAN = 30
        private const val MAX_PAGES = 200
    }
}
