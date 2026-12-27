package com.drdisagree.teledrive.data.repository

import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope
import com.drdisagree.teledrive.data.local.entity.RemoteRef
import com.drdisagree.teledrive.core.common.AppError
import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.crypto.KeyBackupCodec
import com.drdisagree.teledrive.core.files.MimeTypes
import com.drdisagree.teledrive.core.files.DownloadWriter
import com.drdisagree.teledrive.core.files.LocalCopyDeleter
import com.drdisagree.teledrive.core.files.NoteStore
import com.drdisagree.teledrive.core.publish.PublishScheduler
import com.drdisagree.teledrive.core.telegram.RemoteDocument
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramException
import com.drdisagree.teledrive.core.transfer.FileParts
import com.drdisagree.teledrive.data.local.dao.FileDao
import com.drdisagree.teledrive.data.local.dao.FilePartDao
import com.drdisagree.teledrive.data.local.dao.FolderDao
import com.drdisagree.teledrive.data.local.dao.PendingDeleteDao
import com.drdisagree.teledrive.data.local.dao.TransferDao
import com.drdisagree.teledrive.data.local.database.TeleDriveDatabase
import com.drdisagree.teledrive.data.local.database.inImmediateTransaction
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.FilePartEntity
import com.drdisagree.teledrive.data.remote.telegram.ExtraFields
import com.drdisagree.teledrive.data.remote.telegram.IndexSnapshotFile
import com.drdisagree.teledrive.data.remote.telegram.ManifestCodec
import com.drdisagree.teledrive.data.remote.telegram.RemoteFileManifest
import com.drdisagree.teledrive.data.remote.telegram.RemoteFolderState
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.SyncRepository
import com.drdisagree.teledrive.domain.repository.SyncStats
import java.io.File
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The chat is the source of truth for remote-backed files; after a local wipe this rebuilds the
 * whole drive.
 */
class SyncRepositoryImpl(
    private val telegramClient: TelegramClient,
    private val fileDao: FileDao,
    private val manifestCodec: ManifestCodec,
    private val pendingDeleteDao: PendingDeleteDao,
    private val filePartDao: FilePartDao,
    private val folderDao: FolderDao,
    private val folderPathResolver: FolderPathResolver,
    private val activeChannel: ActiveChannel,
    private val channelOwnership: ChannelOwnership,
    private val folderStateSynchronizer: FolderStateSynchronizer,
    private val folderMerger: FolderMerger,
    private val indexSnapshot: IndexSnapshot,
    private val publishScheduler: PublishScheduler,
    private val settingsRepository: SettingsRepository,
    private val noteStore: NoteStore,
    private val transferDao: TransferDao,
    private val database: TeleDriveDatabase,
    private val downloadWriter: DownloadWriter,
    private val localCopyDeleter: LocalCopyDeleter
) : SyncRepository {

    /**
     * A scan outlives the screen that asked for it: leaving the home screen right after turning a
     * drive on used to stop it halfway, with the "rebuilding" bar on until the app was restarted.
     */
    private val scanScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Scans the user should see, running or waiting for their turn. */
    private val visibleScans = MutableStateFlow(0)
    override val syncing: Flow<Boolean> = visibleScans.map { it > 0 }.distinctUntilChanged()

    private val _indexedSoFar = MutableStateFlow(0)
    override val indexedSoFar: Flow<Int> = _indexedSoFar

    private val _lockedFileCounts = MutableStateFlow<Map<Long, Int>>(emptyMap())
    override val lockedFileCounts: Flow<Map<Long, Int>> = _lockedFileCounts
    private val syncMutex = Mutex()
    private val captionRepairsQueued = mutableSetOf<String>()

    @Volatile
    private var lastFullSyncAt = 0L

    override suspend fun fullResync(): AppResult<SyncStats> =
        runSync(incremental = false)

    override suspend fun incrementalSync(): AppResult<SyncStats> =
        runSync(incremental = true)

    override suspend fun syncOnStart(): AppResult<SyncStats> {
        fileDao.repairBackedUpStates()
        // Reading the files of several drives can take long; where the folders are, only seconds.
        val main = settingsRepository.preferences.first().storageChatId
        (listOfNotNull(main) + otherDrives()).forEach { refreshFolders(it) }
        return runSync(incremental = fileDao.fileCount(activeChannel.id()) > 0).also {
            // Teldra: os outros discos ligados ao mesmo tempo também ficam em dia.
            val prefs = settingsRepository.preferences.first()
            prefs.extraActiveChats.filter { it != prefs.storageChatId }.forEach { extra ->
                runCatching { syncChannel(extra) }
            }
            runCatching { fillMissingKeyIds() }
                .onFailure { SafeLog.w(TAG, "Reading the file keys failed", it) }
        }
    }

    /**
     * Files indexed before the key was recorded: reads their captions again, a few at a time so
     * Telegram is never flooded. What is left continues on the next start.
     */
    private suspend fun fillMissingKeyIds() {
        for (file in fileDao.encryptedWithoutKeyId(activeChannel.observeShown().first(), KEY_FILL_LIMIT)) {
            val chatId = file.chatId ?: continue
            val messageId = file.messageId ?: continue
            val caption = telegramClient.getDocument(chatId, messageId)?.caption
            caption?.let { manifestCodec.open(it)?.keyId }
                ?.let { fileDao.setKeyId(file.id, messageId, it) }
            delay(KEY_FILL_PAUSE_MS.milliseconds)
        }
    }

    override suspend fun syncChannel(chatId: Long): AppResult<SyncStats> {
        val prefs = settingsRepository.preferences.first()
        if (chatId == prefs.storageChatId) return incrementalSync()
        // Reading only the new messages is safe once the drive was read to the end; an interrupted
        // first read would otherwise leave its older files out for good.
        val incremental = chatId in prefs.fullyIndexedChats && fileDao.fileCount(chatId) > 0
        return runSync(incremental = incremental, quiet = false, only = chatId)
    }

    override suspend fun fullResyncChannel(chatId: Long): AppResult<SyncStats> {
        val main = settingsRepository.preferences.first().storageChatId
        return if (chatId == main) fullResync() else runSync(incremental = false, quiet = false, only = chatId)
    }

    override suspend fun catchUpWithRemote(): AppResult<SyncStats>? {
        if (syncMutex.isLocked) return null
        val since = System.currentTimeMillis() - lastFullSyncAt
        if (since in 0 until CATCH_UP_INTERVAL_MS) return null
        // The folders first: the read of a big main drive takes a while.
        otherDrives().forEach { refreshFolders(it) }
        return runSync(incremental = false, quiet = true).also {
            otherDrives().filter { isFullReadDue(it) }.forEach { chatId ->
                runSync(incremental = false, quiet = true, only = chatId)
            }
        }
    }

    /** The drives that are on beside the main one. */
    private suspend fun otherDrives(): List<Long> {
        val prefs = settingsRepository.preferences.first()
        return prefs.extraActiveChats.filter { it != prefs.storageChatId }
    }

    /**
     * Files moved, renamed or deleted elsewhere while the app was closed only show in a read to the
     * end. The main drive gets one on every return to the app; the others, twice a day at most.
     */
    private suspend fun isFullReadDue(chatId: Long): Boolean {
        val last = settingsRepository.preferences.first().fullReadTimes[chatId] ?: return true
        return System.currentTimeMillis() - last !in 0 until OTHER_FULL_READ_INTERVAL_MS
    }

    private suspend fun refreshFolders(chatId: Long, found: List<RemoteDocument> = emptyList()) {
        runCatching { folderStateSynchronizer.refresh(chatId, found) }
            .onFailure { SafeLog.w(TAG, "Folder state refresh failed", it) }
    }

    private suspend fun runSync(
        incremental: Boolean,
        quiet: Boolean = false,
        only: Long? = null
    ): AppResult<SyncStats> = scanScope.async {
        // Teldra: mostra logo que há uma leitura pedida, mesmo à espera de outra que já
        // corre em silêncio (antes a reconstrução depois de restaurar a chave parecia parada).
        if (!quiet) visibleScans.update { it + 1 }
        try {
            // Asked before the wait: a drive can be turned off while its read is still in line.
            val stopWhenOff = isTurnedOn(only)
            syncMutex.withLock {
                if (!quiet) _indexedSoFar.value = 0
                try {
                    doSync(incremental, quiet, only, stopWhenOff)
                } catch (e: TelegramException) {
                    AppResult.Failure(
                        if (e.isRateLimit) AppError.RateLimited(e.retryAfterSeconds ?: 0)
                        else AppError.TelegramError(e.code, e.message)
                    )
                }
            }
        } finally {
            if (!quiet) visibleScans.update { it - 1 }
        }
    }.await()

    /**
     * Whether the user has this drive on; [only] is null in a read of the main drive. Another drive
     * becoming the main one does not end the read of the one that was.
     */
    private suspend fun isTurnedOn(only: Long?, chatId: Long? = only): Boolean {
        val prefs = settingsRepository.preferences.first()
        return when {
            chatId == null || chatId == prefs.storageChatId -> prefs.diskTelegramActive
            else -> only == null || chatId in prefs.extraActiveChats
        }
    }

    private suspend fun setFullyIndexed(chatId: Long, complete: Boolean) {
        if ((chatId in settingsRepository.preferences.first().fullyIndexedChats) == complete) return
        settingsRepository.update {
            it.copy(fullyIndexedChats = if (complete) it.fullyIndexedChats + chatId else it.fullyIndexedChats - chatId)
        }
    }

    private suspend fun forgetChat(chatId: Long) {
        val removed = fileDao.deleteRemoteOnlyInChat(chatId)
        val detached = fileDao.detachChat(chatId)
        SafeLog.d(TAG, "Storage chat changed: dropped $removed, detached $detached")
    }

    private suspend fun doSync(
        incremental: Boolean,
        quiet: Boolean,
        only: Long?,
        stopWhenOff: Boolean
    ): AppResult<SyncStats> {
        val chatId = if (only != null) {
            // Teldra: outro disco ligado ao mesmo tempo; o principal não muda (e os
            // ficheiros só do telemóvel continuam do principal).
            only
        } else {
            val prefs = settingsRepository.preferences.first()
            telegramClient.ensureStorageChat(prefs.storageChatId).also { resolved ->
                channelOwnership.claimUnowned(resolved)
                if (resolved != prefs.storageChatId) {
                    prefs.storageChatId?.let { previous -> forgetChat(previous) }
                    settingsRepository.update { it.copy(storageChatId = resolved) }
                }
            }
        }

        if (!incremental && fileDao.fileCount(chatId) == 0) setFullyIndexed(chatId, false)
        var fromSnapshot = 0
        // Before the files, so that each one finds its folder where it is now.
        if (only != null) refreshFolders(chatId)
        if (only != null && !incremental && fileDao.fileCount(chatId) == 0) {
            fromSnapshot = applySnapshot(chatId, quiet)
        }
        if (only == null && !incremental) {
            if (folderDao.pendingPublishCount() > 0) publishScheduler.kick()
            runCatching { folderStateSynchronizer.pull() }
                .onFailure { SafeLog.w(TAG, "Folder state pull failed", it) }
            folderMerger.mergeDuplicates(chatId)
            if (folderDao.pendingPublishCount() > 0) publishScheduler.kick()
            if (fileDao.fileCount(chatId) == 0) fromSnapshot = applySnapshot(chatId, quiet)
        }

        val pendingDeletes = pendingDeleteDao.messageIdsIn(chatId).toSet()
        val mappedBeforeScan = if (incremental) {
            emptyMap()
        } else {
            fileDao.remoteRefs(chatId).associate { it.id to it.messageId }
        }
        val folderCache = mutableMapOf<String, String?>()
        SafeLog.d(TAG, "Sync start chat=$chatId incremental=$incremental")
        var inserted = fromSnapshot
        var updated = 0
        var locked = 0
        val repairsBefore = captionRepairsQueued.size
        val seenMessageIds = mutableSetOf<Long>()
        val channelDocuments = mutableListOf<RemoteDocument>()
        val snapshots = mutableListOf<RemoteDocument>()
        var fromMessageId = 0L
        var pages = 0

        while (pages++ < MAX_PAGES) {
            if (stopWhenOff && !isTurnedOn(only, chatId)) {
                SafeLog.d(TAG, "Sync stopped: the drive was turned off")
                // What was read are the newest files, so reading only the new ones next time would
                // leave a hole behind them.
                if (incremental && pages > 1) setFullyIndexed(chatId, false)
                if (captionRepairsQueued.size > repairsBefore) publishScheduler.kick()
                return finishSync(
                    chatId, seenMessageIds, mappedBeforeScan, inserted, updated, locked,
                    partial = true
                )
            }
            val page = try {
                telegramClient.fetchDocuments(chatId, fromMessageId, PAGE_SIZE)
            } catch (e: TelegramException) {
                if (e.isRateLimit) {
                    delay((((e.retryAfterSeconds ?: 5) + 1) * 1000L).milliseconds)
                    continue
                }
                throw e
            }
            SafeLog.d(TAG, "Sync page ${page.documents.size} documents")
            if (page.documents.isEmpty() && page.nextFromMessageId == 0L) break

            var reachedKnown = false
            val known = existingForPage(page.documents)
            database.inImmediateTransaction {
                for (document in page.documents) {
                    seenMessageIds.add(document.messageId)
                    // Still in the chat, but a delete is owed for it.
                    if (document.messageId in pendingDeletes) continue
                    if (indexSnapshot.isSnapshot(document)) snapshots += document
                    if (isInternalDocument(document)) continue
                    // Only the index copy of the main drive needs them, and without the preview.
                    if (only == null && !incremental) {
                        channelDocuments += document.copy(miniThumbnail = null)
                    }
                    if (manifestCodec.isLocked(document.caption)) {
                        locked++
                        continue
                    }
                    if (incremental && !isNewToLocal(document, known)) {
                        reachedKnown = true
                        break
                    }
                    when (reconcile(document, folderCache, known)) {
                        ReconcileResult.INSERTED -> {
                            inserted++
                            if (!quiet) _indexedSoFar.value = inserted
                        }

                        ReconcileResult.UPDATED -> updated++
                        ReconcileResult.UNCHANGED -> Unit
                    }
                }
            }
            if (reachedKnown) {
                if (captionRepairsQueued.size > repairsBefore) publishScheduler.kick()
                return finishSync(
                    chatId, seenMessageIds, mappedBeforeScan, inserted, updated, locked,
                    partial = true
                )
            }
            if (page.nextFromMessageId == 0L) break
            fromMessageId = page.nextFromMessageId
        }

        if (captionRepairsQueued.size > repairsBefore) publishScheduler.kick()
        val result = finishSync(
            chatId, seenMessageIds, mappedBeforeScan, inserted, updated, locked,
            partial = incremental
        )
        if (only == null && !incremental) {
            runCatching { indexSnapshot.refresh(chatId, channelDocuments, snapshots) }
                .onFailure { SafeLog.w(TAG, "Index snapshot refresh failed", it) }
            lastFullSyncAt = System.currentTimeMillis()
        }
        return result
    }

    private suspend fun applySnapshot(chatId: Long, quiet: Boolean): Int {
        val documents = runCatching { indexSnapshot.load(chatId) }
            .onFailure { SafeLog.w(TAG, "Index snapshot load failed", it) }
            .getOrNull()
            .orEmpty()
            .filter { !isInternalDocument(it) && !manifestCodec.isLocked(it.caption) }
        if (documents.isEmpty()) return 0
        val folderCache = mutableMapOf<String, String?>()
        var inserted = 0
        documents.sortedByDescending { it.messageId }.chunked(PAGE_SIZE).forEach { page ->
            val known = existingForPage(page)
            database.inImmediateTransaction {
                for (document in page) {
                    if (reconcile(document, folderCache, known) == ReconcileResult.INSERTED) {
                        inserted++
                    }
                }
            }
            if (!quiet) _indexedSoFar.value = inserted
        }
        SafeLog.d(TAG, "Index snapshot added $inserted files")
        return inserted
    }

    private suspend fun finishSync(
        chatId: Long,
        seenMessageIds: Set<Long>,
        mappedBeforeScan: Map<String, Long>,
        inserted: Int,
        updated: Int,
        locked: Int,
        partial: Boolean
    ): AppResult<SyncStats> {
        var detached = 0
        // Locked files count as seen, so pruning needs no restored key. Uploads that finish
        // mid-scan are newer than the pages read.
        if (!partial) {
            val stale = fileDao.remoteRefs(chatId).filter { ref ->
                ref.messageId !in seenMessageIds && mappedBeforeScan[ref.id] == ref.messageId
            }
            detached = detach(stale)
            setFullyIndexed(chatId, true)
            settingsRepository.update {
                it.copy(fullReadTimes = it.fullReadTimes + (chatId to System.currentTimeMillis()))
            }
        }
        _lockedFileCounts.update { counts ->
            val known = if (partial) maxOf(counts[chatId] ?: 0, locked) else locked
            counts + (chatId to known)
        }
        SafeLog.d(TAG, "Sync done: +$inserted ~$updated -$detached, $locked locked")
        return AppResult.Success(
            SyncStats(inserted, updated, detached, locked)
        )
    }

    private suspend fun detach(refs: List<RemoteRef>): Int {
        if (refs.isEmpty()) return 0
        val stale = refs.map { it.id }.chunked(SQL_BATCH).flatMap { fileDao.byIds(it) }
        database.inImmediateTransaction {
            val (orphaned, localOnly) = stale.partition { it.localPath == null }
            orphaned.map { it.id }.chunked(SQL_BATCH).forEach { fileDao.deleteByIds(it) }
            localOnly.forEach { entity -> fileDao.detachRemote(entity.id) }
        }
        return stale.size
    }

    override suspend fun followRemoteChanges() {
        settingsRepository.preferences
            .map { prefs -> setOfNotNull(prefs.storageChatId) + prefs.extraActiveChats }
            .distinctUntilChanged()
            .collectLatest { chats ->
                coroutineScope { chats.forEach { chatId -> launch { followChat(chatId) } } }
            }
    }

    private suspend fun followChat(chatId: Long) {
        runCatching { telegramClient.openChat(chatId) }
        try {
            ChangeBatcher(LIVE_BATCH_MS).run(telegramClient.messageChanges(chatId)) { updated, deleted ->
                applyRemoteChanges(chatId, updated, deleted)
            }
        } finally {
            withContext(NonCancellable) { runCatching { telegramClient.closeChat(chatId) } }
        }
    }

    /**
     * Only writes the local database, so applying another device's edit never publishes it back.
     */
    internal suspend fun applyRemoteChanges(
        chatId: Long,
        updated: Set<Long>,
        deleted: Set<Long>
    ) = syncMutex.withLock {
        try {
            val pendingDeletes = pendingDeleteDao.messageIdsIn(chatId).toSet()
            val documents = updated.sortedDescending()
                .filter { it !in pendingDeletes }
                .mapNotNull { telegramClient.getDocument(chatId, it) }

            val folderStates = documents.filter { it.isFolderState() }
            if (folderStates.isNotEmpty() && chatId in otherDrives()) {
                refreshFolders(chatId, folderStates)
            } else if (folderStates.isNotEmpty()) {
                runCatching { folderStateSynchronizer.pull() }
                    .onFailure { SafeLog.w(TAG, "Folder state pull failed", it) }
                if (folderDao.pendingPublishCount() > 0) publishScheduler.kick()
            }

            val files = documents.filter {
                !isInternalDocument(it) && !manifestCodec.isLocked(it.caption)
            }
            if (files.isNotEmpty()) {
                val repairsBefore = captionRepairsQueued.size
                val known = existingForPage(files)
                val folderCache = mutableMapOf<String, String?>()
                database.inImmediateTransaction {
                    files.forEach { reconcile(it, folderCache, known) }
                }
                if (captionRepairsQueued.size > repairsBefore) publishScheduler.kick()
            }

            val gone = deleted - pendingDeletes
            if (gone.isNotEmpty()) {
                detach(fileDao.remoteRefs(chatId).filter { it.messageId in gone })
            }
        } catch (e: TelegramException) {
            SafeLog.w(TAG, "Applying remote changes failed: ${e.code}")
        }
    }

    private fun RemoteDocument.isFolderState(): Boolean =
        fileName == RemoteFolderState.FILE_NAME || caption.startsWith(RemoteFolderState.MARKER)

    /** App-managed bookkeeping documents must never surface as user files. */
    private fun isInternalDocument(document: RemoteDocument): Boolean =
        document.fileName == RemoteFolderState.FILE_NAME ||
                document.fileName == KeyBackupCodec.BACKUP_FILE_NAME ||
                document.fileName == IndexSnapshotFile.FILE_NAME ||
                document.caption.startsWith(RemoteFolderState.MARKER) ||
                document.caption.startsWith(IndexSnapshotFile.MARKER) ||
                document.caption.startsWith(KEY_BACKUP_MARKER) ||
                document.caption.startsWith(ICON_MARKER)

    private fun isNewToLocal(document: RemoteDocument, known: KnownRows): Boolean {
        return known.sameMessage(document) == null && !known.isStoredPart(document)
    }

    private suspend fun existingForPage(documents: List<RemoteDocument>): KnownRows {
        val opened = documents.associateWith { manifestCodec.open(it.caption) }
        val manifests = opened.mapValues { it.value?.manifest }
        val fileIds = manifests.values.mapNotNull { it?.fileId }.distinct()
        val uniqueIds = documents.map { it.uniqueFileId }.distinct()
        val byId = if (fileIds.isEmpty()) {
            emptyMap()
        } else {
            fileDao.byIds(fileIds).associateBy { it.id }
        }
        val byMessage = if (uniqueIds.isEmpty()) {
            emptyMap()
        } else {
            fileDao.byRemoteUniqueIds(uniqueIds).associateBy { it.chatId to it.messageId }
        }
        val parts = if (fileIds.isEmpty()) emptyList() else filePartDao.partsOfAll(fileIds)
        return KnownRows(
            manifests = manifests,
            byId = byId,
            byMessage = byMessage,
            storedParts = parts.filter { it.fileId in byId }
                .map { Triple(it.chatId, it.messageId, it.remoteUniqueId) }.toSet(),
            splitCounts = splitCounts(manifests.values, byId, parts),
            firstPartStored = parts.filter { it.partIndex == 0 }.map { it.fileId }.toSet(),
            keyIds = opened.mapValues { it.value?.keyId }
        )
    }

    private fun splitCounts(
        manifests: Collection<RemoteFileManifest?>,
        byId: Map<String, FileEntity>,
        parts: List<FilePartEntity>
    ): Map<String, Int> {
        val counts = mutableMapOf<String, Int>()
        fun note(fileId: String, count: Int) {
            if (count > 1) counts[fileId] = maxOf(counts[fileId] ?: 0, count)
        }
        manifests.forEach { manifest ->
            if (manifest?.isPart == true) note(manifest.fileId, manifest.partCount)
        }
        byId.values.forEach { entity -> note(entity.id, entity.partCount) }
        parts.groupBy { it.fileId }
            .forEach { (fileId, stored) -> note(fileId, stored.maxOf { it.partIndex } + 1) }
        return counts
    }

    /**
     * A part 0 caption can lose its part fields; its siblings, part rows or recorded count still
     * prove the split.
     */
    private fun splitCountOfDamagedFirstPart(document: RemoteDocument, known: KnownRows): Int? {
        val manifest = known.manifests[document] ?: return null
        if (manifest.isPart) return null
        return known.splitCounts[manifest.fileId]
    }

    /**
     * Paths are only a fallback: two folders can share a name, and a trashed file must not recreate
     * its folder.
     */
    private suspend fun resolveFolder(
        manifest: RemoteFileManifest,
        cache: MutableMap<String, String?>,
        chatId: Long,
        messageId: Long
    ): String? {
        manifest.folderId?.let { id ->
            if (cache.containsValue(id)) return id
            if (folderPathResolver.exists(id, chatId)) {
                // The caption's path can be older than the folder's last move: only a path that is
                // still true may answer for files that have no folder id.
                val current = folderPathResolver.pathOf(id)
                    .equals(manifest.folderPath, ignoreCase = true)
                cache[if (current) manifest.folderPath else KNOWN_ID + id] = id
                return id
            }
        }
        if (cache.containsKey(manifest.folderPath)) return cache[manifest.folderPath]
        val resolved = if (manifest.trashedAt != null) {
            folderPathResolver.resolveExisting(manifest.folderPath, chatId)
        } else {
            folderPathResolver.resolveExisting(manifest.folderPath, chatId)
                ?: folderPathResolver.resolveOrCreate(
                    manifest.folderPath,
                    manifest.folderId,
                    chatId = chatId
                ).also { created ->
                    SafeLog.d(
                        TAG,
                        "Message $messageId recreated its folder path as $created " +
                                "(part ${manifest.partIndex} of ${manifest.partCount})"
                    )
                }
        }
        cache[manifest.folderPath] = resolved
        return resolved
    }

    private suspend fun reconcile(
        document: RemoteDocument,
        folderCache: MutableMap<String, String?>,
        known: KnownRows
    ): ReconcileResult {
        val manifest = known.manifests[document]
        val existing = manifest?.let { known.byId[it.fileId] }
            ?: known.sameMessage(document)

        val damagedSplitCount = splitCountOfDamagedFirstPart(document, known)
        if (manifest != null && manifest.isPart) {
            recordPart(document, manifest)
        } else if (manifest != null && damagedSplitCount != null &&
            manifest.fileId !in known.firstPartStored
        ) {
            recordPart(document, FileParts.asFirstPart(manifest, damagedSplitCount))
        }
        val queueCaptionRepair = manifest != null && damagedSplitCount != null &&
                existing?.pendingPublish != true && captionRepairsQueued.add(manifest.fileId)

        val laterPart = manifest != null && manifest.isPart && manifest.partIndex != 0
        if (laterPart && existing != null) return ReconcileResult.UNCHANGED

        val local = existing?.takeIf { it.pendingPublish }
        val choice = FieldChoice(
            local = local?.let { FileBase.of(it) },
            remote = manifest?.let { FileBase.of(it) },
            base = FileBase.fromText(existing?.remoteBase),
            localIsNewer = local != null &&
                    (manifest == null || local.modifiedAt >= manifest.modifiedAt)
        )

        val folderId = when {
            local != null && choice.keepsLocal { it.folderId } ->
                local.folderId ?: local.preTrashFolderId

            manifest == null -> existing?.folderId
            laterPart -> manifest.folderId?.takeIf {
                folderPathResolver.exists(it, document.chatId)
            }
            else -> resolveFolder(manifest, folderCache, document.chatId, document.messageId)
        }
        val folderTrashedAt = folderId?.let { folderDao.byId(it)?.trashedAt }

        val name = local?.name?.takeIf { choice.keepsLocal { it.name } }
            ?: manifest?.name ?: existing?.name
            ?: document.fileName.ifBlank { "file-${document.messageId}" }
        val mime = MimeTypes.effective(manifest?.mimeType ?: document.mimeType, name)

        val staleNote = existing?.localPath?.takeIf { path ->
            !laterPart && manifest?.contentHash != null &&
                    manifest.contentHash != existing.contentHash &&
                    noteStore.holds(path) && !transferDao.hasPendingUpload(existing.id)
        }

        // «Available offline» copy that another device changed (the PC writes no content hash, so a
        // new Telegram document also counts): the old copy goes and OfflineAutoRefresher downloads
        // the new one. Only copies this app downloaded; the user's own files are never touched.
        val staleOffline = existing?.localPath?.takeIf { path ->
            staleNote == null && !laterPart &&
                    contentChanged(existing, manifest, document.uniqueFileId) &&
                    downloadWriter.isDownloadedCopy(path) &&
                    !transferDao.hasPendingUpload(existing.id) &&
                    fileDao.keptOfflineIds(listOf(existing.id)).isNotEmpty()
        }

        val now = System.currentTimeMillis()
        val trashedAt = when {
            local != null && choice.keepsLocal { it.trashedAt } -> local.trashedAt
            manifest != null && choice.remoteChanged { it.trashedAt } ->
                manifest.trashedAt ?: folderTrashedAt

            else -> manifest?.trashedAt ?: folderTrashedAt ?: existing?.trashedAt
        }
        val entity = FileEntity(
            id = manifest?.fileId ?: existing?.id ?: UUID.randomUUID().toString(),
            folderId = if (trashedAt != null) null else folderId,
            name = name,
            sizeBytes = manifest?.sizeBytes ?: document.sizeBytes,
            mimeType = mime,
            category = FileCategory.fromMimeType(mime),
            localPath = existing?.localPath?.takeIf { staleNote == null && staleOffline == null },
            contentHash = manifest?.contentHash ?: existing?.contentHash,
            chatId = document.chatId,
            messageId = document.messageId,
            remoteFileId = document.remoteFileId,
            remoteUniqueId = document.uniqueFileId,
            backupState = BackupState.BACKED_UP,
            isHidden = local?.isHidden?.takeIf { choice.keepsLocal { it.hidden } }
                ?: manifest?.hidden ?: existing?.isHidden ?: false,
            isArchived = local?.isArchived?.takeIf { choice.keepsLocal { it.archived } }
                ?: manifest?.archived ?: existing?.isArchived ?: false,
            isFavorite = local?.isFavorite?.takeIf { choice.keepsLocal { it.favorite } }
                ?: manifest?.favorite ?: existing?.isFavorite ?: false,
            isAvailableOffline = existing?.isAvailableOffline == true,
            isEncrypted = manifest?.encrypted
                ?: manifestCodec.isEncryptedManifest(document.caption),
            width = manifest?.width ?: existing?.width,
            height = manifest?.height ?: existing?.height,
            durationMs = manifest?.durationMs ?: existing?.durationMs,
            trashedAt = trashedAt,
            preTrashFolderId = if (trashedAt != null) {
                folderId ?: existing?.preTrashFolderId
            } else {
                existing?.preTrashFolderId
            },
            pendingPublish = existing?.pendingPublish == true || queueCaptionRepair,
            createdAt = manifest?.createdAt ?: existing?.createdAt
            ?: (document.dateSeconds * 1000L),
            modifiedAt = maxOf(
                local?.modifiedAt ?: Long.MIN_VALUE,
                manifest?.modifiedAt ?: existing?.modifiedAt ?: (document.dateSeconds * 1000L)
            ),
            addedAt = existing?.addedAt ?: now,
            partCount = damagedSplitCount ?: manifest?.partCount ?: existing?.partCount ?: 0,
            iconFileId = manifest?.iconFileId ?: existing?.iconFileId,
            manifestExtra = if (manifest != null) {
                ExtraFields.toText(manifest.extra)
            } else {
                existing?.manifestExtra
            },
            remoteBase = manifest?.let { FileBase.of(it).toText() } ?: existing?.remoteBase,
            keyId = known.keyIds[document] ?: existing?.keyId.takeIf { manifest == null }
        )

        if (laterPart) {
            fileDao.upsert(
                entity.copy(
                    chatId = null,
                    messageId = null,
                    remoteFileId = null,
                    remoteUniqueId = null
                )
            )
            return ReconcileResult.INSERTED
        }

        staleNote?.let { File(it).delete() }
        staleOffline?.let { path -> runCatching { localCopyDeleter.delete(listOf(path)) } }
        return when {
            existing == null -> {
                fileDao.upsert(entity)
                ReconcileResult.INSERTED
            }

            existing.id != entity.id -> {
                fileDao.deleteByIds(listOf(existing.id))
                fileDao.upsert(entity)
                ReconcileResult.UPDATED
            }

            existing != entity.keepingRemoteIdOf(existing) -> {
                fileDao.upsert(entity)
                ReconcileResult.UPDATED
            }

            else -> ReconcileResult.UNCHANGED
        }
    }

    private fun FileEntity.keepingRemoteIdOf(existing: FileEntity): FileEntity =
        if (remoteUniqueId != null && remoteUniqueId == existing.remoteUniqueId) {
            copy(remoteFileId = existing.remoteFileId)
        } else {
            this
        }

    private suspend fun recordPart(document: RemoteDocument, manifest: RemoteFileManifest) {
        filePartDao.upsert(
            FilePartEntity(
                fileId = manifest.fileId,
                partIndex = manifest.partIndex,
                chatId = document.chatId,
                messageId = document.messageId,
                remoteFileId = document.remoteFileId,
                remoteUniqueId = document.uniqueFileId,
                plainOffset = manifest.partOffset,
                plainSize = manifest.partSize,
                storedSize = document.sizeBytes,
                uploadedAt = document.dateSeconds * 1000L
            )
        )
    }

    companion object {
        private const val KEY_FILL_LIMIT = 500
        private const val KEY_FILL_PAUSE_MS = 60L
        private const val TAG = "SyncRepository"
        /** Not a possible path, so it never answers for one. */
        private const val KNOWN_ID = "\u0000"
        private const val KEY_BACKUP_MARKER = "#teledrive-keybackup"
        private const val ICON_MARKER = "#teledrive-icon"
        private const val PAGE_SIZE = 100
        private const val MAX_PAGES = 2000
        private const val SQL_BATCH = 500
        private const val CATCH_UP_INTERVAL_MS = 60_000L
        private const val OTHER_FULL_READ_INTERVAL_MS = 12L * 60 * 60 * 1000
        private const val LIVE_BATCH_MS = 2_000L
    }

    /** The file on Telegram is not the one the local copy was made from. */
    private fun contentChanged(
        existing: FileEntity,
        manifest: RemoteFileManifest?,
        remoteUniqueId: String?
    ): Boolean {
        val newHash = manifest?.contentHash
        val oldHash = existing.contentHash
        if (newHash != null && oldHash != null) return newHash != oldHash
        return existing.remoteUniqueId != null && remoteUniqueId != null &&
                remoteUniqueId != existing.remoteUniqueId
    }

}
