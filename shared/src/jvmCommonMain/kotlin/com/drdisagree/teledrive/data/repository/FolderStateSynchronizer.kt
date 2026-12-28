package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.crypto.CryptoKeys
import com.drdisagree.teledrive.core.crypto.KeyRing
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.crypto.WrappedKeyRepository
import com.drdisagree.teledrive.core.files.AppStoragePaths
import com.drdisagree.teledrive.core.telegram.RemoteDocument
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramDownloadEvent
import com.drdisagree.teledrive.core.telegram.TelegramException
import com.drdisagree.teledrive.core.telegram.TelegramUploadEvent
import com.drdisagree.teledrive.data.local.dao.FolderDao
import com.drdisagree.teledrive.data.local.dao.FolderTombstoneDao
import com.drdisagree.teledrive.data.local.entity.FolderEntity
import com.drdisagree.teledrive.data.local.entity.FolderTombstoneEntity
import com.drdisagree.teledrive.data.remote.telegram.ExtraFields
import com.drdisagree.teledrive.data.remote.telegram.FolderStateCodec
import com.drdisagree.teledrive.data.remote.telegram.RemoteFolderEntry
import com.drdisagree.teledrive.data.remote.telegram.RemoteFolderState
import com.drdisagree.teledrive.data.remote.telegram.RemoteFolderTombstone
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.minutes

/**
 * File captions only carry a folder path, so this document keeps empty folders, ids and flags
 * across a wipe.
 */
class FolderStateSynchronizer(
    private val storagePaths: AppStoragePaths,
    private val telegramClient: TelegramClient,
    private val folderDao: FolderDao,
    private val tombstoneDao: FolderTombstoneDao,
    private val settingsRepository: SettingsRepository,
    private val streamCrypto: StreamCrypto,
    private val wrappedKeyRepository: WrappedKeyRepository,
    private val folderMerger: FolderMerger
) {

    private val mutex = Mutex()

    @Volatile
    var indexMessageId: Long? = null
        private set

    /**
     * Teldra (13/12, pedido do Bruno): só publica quando leu com sucesso o documento que existe
     * (ou viu que não há nenhum). Uma procura falhada (ex.: FloodWait), um download falhado ou
     * um documento ilegível (ex.: cifrado com uma chave que este aparelho não tem) fazem
     * desistir: a mudança fica pendente e o documento dos outros aparelhos nunca é apagado nem
     * substituído por um só com as pastas daqui.
     */
    suspend fun push() = mutex.withLock { publish(storageChatId(), pointIndexAt = null) }

    /** The same for the folders of any drive: each one has a document of its own. */
    suspend fun push(chatId: Long) = mutex.withLock { publish(chatId, pointIndexAt = null) }

    suspend fun pointIndexAt(messageId: Long) =
        mutex.withLock { publish(storageChatId(), pointIndexAt = messageId) }

    private suspend fun publish(chatId: Long, pointIndexAt: Long?) {
        val existing = findStateDocuments(chatId, strict = true)
        var remote: RemoteFolderState? = null
        for (document in existing) {
            when (val read = read(document)) {
                is RemoteFolderRead.Ok -> remote = combined(remote, read.state)
                RemoteFolderRead.Unreadable -> error("Folder state unreadable, not replacing it")
                RemoteFolderRead.Unavailable -> error("Folder state download failed")
            }
        }
        applyLocally(chatId, merged(chatId, remote))
        if (remote != null) dropGuessedFolders(chatId, remote.folders.mapTo(mutableSetOf()) { it.id })
        val state = merged(chatId, remote).copy(
            indexMessageId = pointIndexAt ?: remote?.indexMessageId,
            extra = remote?.extra.orEmpty()
        )

        val staging = File(storagePaths.cacheDir, RemoteFolderState.FILE_NAME)
        val payload = FolderStateCodec.encode(state).toByteArray(Charsets.UTF_8)
        val prefs = settingsRepository.preferences.first()
        staging.writeBytes(
            if (prefs.encryptFiles && prefs.keyBackupCreated) seal(payload, chatId) else payload
        )
        try {
            withTimeoutOrNull(TRANSFER_LIMIT) {
                telegramClient.uploadDocument(
                    chatId = chatId,
                    localPath = staging.absolutePath,
                    fileName = RemoteFolderState.FILE_NAME,
                    mimeType = "application/json",
                    caption = RemoteFolderState.MARKER
                ).collect { event ->
                    if (event is TelegramUploadEvent.Completed) Unit
                }
            } ?: error("Folder state upload did not finish")
            if (existing.isNotEmpty()) {
                telegramClient.deleteMessages(chatId, existing.map { it.messageId })
            }
        } finally {
            staging.delete()
        }
        tombstoneDao.deleteOlderThan(deletionCutoff())
        if (isMain(chatId)) indexMessageId = state.indexMessageId
    }

    private suspend fun isMain(chatId: Long): Boolean =
        settingsRepository.preferences.first().storageChatId == chatId

    /**
     * Sealed with the disk's own key, or the shared one, when encryption is on; older plaintext documents stay readable by
     * the magic header.
     */
    private fun seal(payload: ByteArray, chatId: Long): ByteArray {
        val key = KeyRing.ownKeyFor(chatId)
            ?: wrappedKeyRepository.get(CryptoKeys.CONTENT)
            ?: return payload
        return MAGIC + streamCrypto.encryptBytes(key, payload)
    }

    private fun unseal(blob: ByteArray): String? {
        if (!blob.copyOfRange(0, minOf(MAGIC.size, blob.size)).contentEquals(MAGIC)) {
            return String(blob, Charsets.UTF_8)
        }
        val key = wrappedKeyRepository.get(CryptoKeys.CONTENT) ?: KeyRing.primary() ?: return null
        return runCatching {
            String(
                streamCrypto.decryptBytes(key, blob.copyOfRange(MAGIC.size, blob.size)),
                Charsets.UTF_8
            )
        }.getOrNull()
    }

    /**
     * Never publishes, so applying other devices' changes cannot echo back. Changes made here and
     * not sent yet are no reason to skip it: the newer clock wins per folder, and they stay pending.
     */
    suspend fun pull(): Int = mutex.withLock {
        val chatId = storageChatId()
        var remote: RemoteFolderState? = null
        for (document in findStateDocuments(chatId)) {
            val read = read(document) as? RemoteFolderRead.Ok ?: continue
            remote = combined(remote, read.state)
        }
        val found = remote ?: return@withLock 0
        indexMessageId = found.indexMessageId
        applyLocally(chatId, merged(chatId, found))
    }

    /** The newest folder document [refresh] already applied, per drive. */
    private val appliedDocuments = mutableMapOf<Long, Long>()

    /**
     * Brings the folders of any drive up to date in a couple of requests, only reading. [found] are
     * documents already at hand; without them the server looks for the newest, instead of paging
     * through the whole drive. Reading another drive never leads to a publish.
     */
    suspend fun refresh(chatId: Long, found: List<RemoteDocument> = emptyList()): Int = mutex.withLock {
        val documents = newestBurst(
            found.ifEmpty {
                telegramClient.searchDocuments(chatId, RemoteFolderState.MARKER, SEARCH_LIMIT)
                    .ifEmpty { telegramClient.searchDocuments(chatId, RemoteFolderState.FILE_NAME, SEARCH_LIMIT) }
                    .filter { it.isFolderState() }
            }
        )
        val newest = documents.firstOrNull()?.messageId ?: return@withLock 0
        if (appliedDocuments[chatId] == newest && folderDao.allFolders(chatId).isNotEmpty()) return@withLock 0
        val reads = documents.map { read(it) }
        val remote = reads.filterIsInstance<RemoteFolderRead.Ok>()
            .fold(null as RemoteFolderState?) { all, read -> combined(all, read.state) }
            ?: return@withLock 0
        val isMain = isMain(chatId)
        if (isMain) indexMessageId = remote.indexMessageId
        val changed = applyLocally(chatId, merged(chatId, remote), publishMerges = isMain) +
                dropGuessedFolders(chatId, remote.folders.mapTo(mutableSetOf()) { it.id })
        if (reads.all { it is RemoteFolderRead.Ok }) appliedDocuments[chatId] = newest
        changed
    }

    /**
     * Before the folder document was read, a drive's folders were rebuilt from the paths in the
     * captions. What is left of those after a move is an empty copy of the old place.
     */
    private suspend fun dropGuessedFolders(chatId: Long, known: Set<String>): Int {
        val createdBefore = System.currentTimeMillis() - GUESSED_GRACE_MS
        var dropped = 0
        repeat(MAX_DEPTH) {
            val empty = folderDao.emptyGuessedFolders(chatId, createdBefore).filterNot { it in known }
            if (empty.isEmpty()) return dropped
            empty.forEach { folderDao.delete(it) }
            dropped += empty.size
        }
        return dropped
    }

    private fun RemoteDocument.isFolderState(): Boolean =
        fileName == RemoteFolderState.FILE_NAME || caption.startsWith(RemoteFolderState.MARKER)

    /** Two devices can publish at the same time: every document close to the newest one counts. */
    private fun newestBurst(found: List<RemoteDocument>): List<RemoteDocument> {
        val newest = found.maxByOrNull { it.messageId } ?: return emptyList()
        return found
            .filter { newest.dateSeconds - it.dateSeconds <= SAME_BURST_SECONDS }
            .sortedByDescending { it.messageId }
    }

    private suspend fun read(document: RemoteDocument): RemoteFolderRead {
        var localPath: String? = null
        // Bounded: a transfer that never ends would hold back every later read of the drive.
        withTimeoutOrNull(TRANSFER_LIMIT) {
            telegramClient.downloadDocument(document.remoteFileId).collect { event ->
                if (event is TelegramDownloadEvent.Completed) localPath = event.localPath
            }
        }
        val blob = localPath?.let(::File)?.takeIf { it.exists() }?.readBytes()
            ?: return RemoteFolderRead.Unavailable
        val payload = unseal(blob) ?: return RemoteFolderRead.Unreadable
        return runCatching { FolderStateCodec.decode(payload) }
            .fold({ RemoteFolderRead.Ok(it) }, { RemoteFolderRead.Unreadable })
    }

    private fun combined(first: RemoteFolderState?, next: RemoteFolderState): RemoteFolderState =
        if (first == null) {
            next
        } else {
            FolderStateMerge.merge(
                local = first.folders,
                localDeleted = first.deleted,
                remote = next,
                keepDeletionsSince = deletionCutoff()
            ).copy(
                indexMessageId = listOfNotNull(first.indexMessageId, next.indexMessageId).maxOrNull(),
                extra = next.extra + first.extra
            )
        }

    private suspend fun merged(chatId: Long, remote: RemoteFolderState?): RemoteFolderState =
        FolderStateMerge.merge(
            local = folderDao.allFolders(chatId).map { it.toEntry() },
            localDeleted = tombstoneDao.inChat(chatId).map {
                RemoteFolderTombstone(it.id, it.deletedAt)
            },
            remote = remote,
            keepDeletionsSince = deletionCutoff()
        )

    /**
     * Updates instead of REPLACE: REPLACE deletes the row first, and the foreign keys would take
     * its subfolders with it.
     */
    private suspend fun applyLocally(
        chatId: Long,
        state: RemoteFolderState,
        publishMerges: Boolean = true
    ): Int {
        var changed = 0
        for (entry in state.folders.sortedBy { depthOf(it, state.folders) }) {
            val existing = folderDao.byId(entry.id)
            if (existing?.chatId != null && existing.chatId != chatId) continue
            if (existing != null && existing.changedAt >= entry.clock &&
                existing.parentId == entry.parentId
            ) continue
            if (existing != null && existing.changedAt >= entry.clock) {
                folderDao.update(existing.copy(parentId = entry.parentId))
                changed++
                continue
            }
            val row = FolderEntity(
                id = entry.id,
                chatId = chatId,
                parentId = entry.parentId,
                name = entry.name,
                isHidden = entry.hidden,
                isArchived = entry.archived,
                isFavorite = entry.favorite,
                isAvailableOffline = existing?.isAvailableOffline == true,
                trashedAt = entry.trashedAt,
                preTrashParentId = entry.preTrashParentId,
                pendingPublish = existing?.pendingPublish == true,
                createdAt = entry.createdAt,
                modifiedAt = entry.modifiedAt,
                changedAt = entry.clock,
                extra = ExtraFields.toText(entry.extra)
            )
            if (existing == null) {
                folderDao.upsert(row)
                SafeLog.d(TAG, "Folder state added folder ${entry.id}")
            } else {
                folderDao.update(row)
            }
            changed++
        }

        val keep = state.deleted.mapTo(mutableSetOf()) { it.id }
        tombstoneDao.inChat(chatId).map { it.id }.filterNot { it in keep }
            .chunked(SQL_BATCH)
            .forEach { tombstoneDao.delete(chatId, it) }
        tombstoneDao.upsert(
            state.deleted.map { FolderTombstoneEntity(it.id, chatId, it.deletedAt) }
        )
        changed += folderMerger.mergeDuplicates(chatId, publishMerges)
        val all = folderDao.allFolders(chatId)
        for (deletion in state.deleted) {
            val folder = all.firstOrNull { it.id == deletion.id } ?: continue
            if (folder.changedAt > deletion.deletedAt ||
                hasNewerDescendant(folder.id, deletion.deletedAt, all)
            ) {
                SafeLog.d(TAG, "Kept deleted folder ${folder.id}: it changed after the deletion")
                continue
            }
            folderDao.delete(folder.id)
            changed++
        }
        return changed
    }

    private fun hasNewerDescendant(
        folderId: String,
        deletedAt: Long,
        all: List<FolderEntity>
    ): Boolean {
        var frontier = listOf(folderId)
        var guard = 0
        while (frontier.isNotEmpty() && guard++ < MAX_DEPTH) {
            val children = all.filter { it.parentId in frontier || it.preTrashParentId in frontier }
            if (children.any { it.changedAt > deletedAt }) return true
            frontier = children.map { it.id }
        }
        return false
    }

    private fun deletionCutoff(): Long = System.currentTimeMillis() - DELETION_RETENTION_MS

    private fun FolderEntity.toEntry() = RemoteFolderEntry(
        id = id,
        parentId = parentId,
        name = name,
        hidden = isHidden,
        archived = isArchived,
        favorite = isFavorite,
        trashedAt = trashedAt,
        preTrashParentId = preTrashParentId,
        createdAt = createdAt,
        modifiedAt = modifiedAt,
        changedAt = changedAt,
        extra = ExtraFields.fromText(extra)
    )

    private fun depthOf(
        entry: RemoteFolderEntry,
        all: List<RemoteFolderEntry>
    ): Int {
        var depth = 0
        var parentId = entry.parentId
        var guard = 0
        while (parentId != null && guard++ < MAX_DEPTH) {
            depth++
            parentId = all.firstOrNull { it.id == parentId }?.parentId
        }
        return depth
    }

    /**
     * Com [strict], uma procura falhada lança o erro em vez de contar como «não há documento».
     * The server is asked too, because the paging stops at [MAX_PAGES]: on a bigger drive an old
     * document would look like none, and be replaced by the folders of this phone alone.
     */
    private suspend fun findStateDocuments(chatId: Long, strict: Boolean = false): List<RemoteDocument> {
        val found = mutableListOf<RemoteDocument>()
        var fromMessageId = 0L
        var pages = 0
        var pagesAfterFirst = 0
        var reachedEnd = false
        if (strict) {
            found += telegramClient.searchDocuments(chatId, RemoteFolderState.MARKER, SEARCH_LIMIT)
                .filter { it.isFolderState() }
        }
        while (pages++ < MAX_PAGES) {
            val page = try {
                telegramClient.fetchDocuments(chatId, fromMessageId, PAGE_SIZE)
            } catch (e: TelegramException) {
                SafeLog.w(TAG, "Folder state lookup failed: ${e.code}")
                if (strict) throw e
                break
            }
            found += page.documents.filter { it.isFolderState() }
            if (found.isNotEmpty() && pagesAfterFirst++ >= EXTRA_PAGES) break
            if (page.nextFromMessageId == 0L) {
                reachedEnd = true
                break
            }
            fromMessageId = page.nextFromMessageId
        }
        if (strict && found.isEmpty() && !reachedEnd) error("Folder state not found in the part that was read")
        return newestBurst(found.distinctBy { it.messageId })
    }

    private suspend fun storageChatId(): Long {
        val prefs = settingsRepository.preferences.first()
        val chatId = telegramClient.ensureStorageChat(prefs.storageChatId)
        if (chatId != prefs.storageChatId) {
            settingsRepository.update { it.copy(storageChatId = chatId) }
        }
        return chatId
    }

    companion object {
        private const val TAG = "FolderStateSync"
        private val MAGIC = byteArrayOf(0x54, 0x44, 0x46, 0x53) // "TDFS"
        private val TRANSFER_LIMIT = 5.minutes
        private const val PAGE_SIZE = 100
        private const val SEARCH_LIMIT = 20
        /** An upload creates its folder a moment before its file row. */
        private const val GUESSED_GRACE_MS = 10L * 60 * 1000
        private const val SQL_BATCH = 500
        private const val MAX_PAGES = 200
        private const val MAX_DEPTH = 64
        private const val EXTRA_PAGES = 1
        private const val SAME_BURST_SECONDS = 600
        private const val DELETION_RETENTION_MS = 180L * 24 * 60 * 60 * 1000
    }
}
