package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.data.local.entity.FolderEntity
import com.drdisagree.teledrive.domain.model.FolderFileCount
import com.drdisagree.teledrive.domain.model.FileQuerySpec
import com.drdisagree.teledrive.domain.model.AudioRow
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.data.local.database.inImmediateTransaction
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.testing.unused
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LargeIdListTest {

    private val harness = SyncHarness()
    private val database = harness.database
    private val ids = List(COUNT) { "f$it" }

    @After
    fun tearDown() = harness.close()

    @Test
    fun `sync drops more files deleted elsewhere than one statement can bind`() = runBlocking {
        insertAll()

        harness.newSync().fullResync()

        assertEquals(0, database.fileDao().fileCount(TEST_CHAT))
    }

    @Test
    fun `bulk actions on a selection larger than one statement can bind`() = runBlocking {
        insertAll()
        val repository = repository()

        repository.setFilesFavorite(ids, true)

        assertEquals(COUNT, repository.getFiles(ids).count { it.isFavorite })
        assertEquals(COUNT, repository.observeFilesByIds(ids).first().size)
        assertTrue(repository.moveFiles(ids, null) is AppResult.Success)
    }

    @Test
    fun `lists of a big drive do not pile up in memory behind a slow reader`() = runBlocking {
        insertAll()
        val received = Channel<Int>(Channel.UNLIMITED)
        val slow = CompletableDeferred<Unit>()
        val reader = launch(Dispatchers.Default) {
            repository().observeFiles(FileQuerySpec()).collect {
                received.send(it.size)
                slow.await()
            }
        }
        assertEquals(COUNT, received.receive())
        repeat(8) { extra ->
            database.fileDao().upsert(row("extra$extra", COUNT + 1L + extra))
            delay(300)
        }
        // On a busy machine the reads lag behind the writes; what arrives after the reader is
        // free again is not a list that was kept waiting.
        delay(5_000)
        slow.complete(Unit)

        val sizes = mutableListOf<Int>()
        withTimeout(20_000) { do sizes += received.receive() while (sizes.last() < COUNT + 8) }
        assertTrue("Lists kept waiting: $sizes", sizes.size <= 2)
        reader.cancelAndJoin()
    }

    @Test
    fun `songs and folder counts come from the shown drives`() = runBlocking {
        database.folderDao().upsert(FolderEntity(id = "x", parentId = null, name = "Album", createdAt = 1, modifiedAt = 1, chatId = TEST_CHAT))
        database.fileDao().upsert(row("a", 1).copy(folderId = "x", name = "a.mp3", category = FileCategory.AUDIO, durationMs = 5))
        database.fileDao().upsert(row("b", 2).copy(folderId = "x"))
        val audio = FileQuerySpec(categories = listOf(FileCategory.AUDIO))

        assertEquals(listOf(AudioRow("a", "a.mp3", "x", 5)), repository().observeAudio(audio).first())
        assertEquals(listOf(FolderFileCount("x", 1)), repository().observeFolderCounts(audio).first())
    }

    private suspend fun insertAll() {
        database.inImmediateTransaction {
            ids.forEachIndexed { index, id -> database.fileDao().upsert(row(id, index + 1L)) }
        }
    }

    private fun row(id: String, messageId: Long) = FileEntity(
        id = id,
        folderId = null,
        name = "$id.jpg",
        sizeBytes = 10,
        mimeType = "image/jpeg",
        category = FileCategory.IMAGE,
        localPath = null,
        contentHash = null,
        chatId = TEST_CHAT,
        messageId = messageId,
        remoteFileId = "remote-$id",
        remoteUniqueId = "unique-$id",
        backupState = BackupState.BACKED_UP,
        createdAt = 1,
        modifiedAt = 1,
        addedAt = 1
    )

    private fun repository() = FileRepositoryImpl(
        fileDao = database.fileDao(),
        folderDao = database.folderDao(),
        publishScheduler = harness.scheduler,
        localCopyDeleter = unused(),
        telegramClient = harness.telegram,
        manifestCodec = harness.codec,
        folderPathResolver = harness.folderPaths,
        activeChannel = harness.activeChannel,
        noteStore = harness.noteStore,
        streamCrypto = StreamCrypto(),
        wrappedKeyRepository = unused(),
        settingsRepository = harness.settings,
        fileImporter = unused(),
        mediaMetadataExtractor = unused()
    )

    private companion object {
        const val COUNT = 33_000
    }
}
