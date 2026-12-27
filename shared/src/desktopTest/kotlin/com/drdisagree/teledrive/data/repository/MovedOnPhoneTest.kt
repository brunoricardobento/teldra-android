package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.crypto.SecureFileDeleter
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.media.MediaMetadataExtractor
import com.drdisagree.teledrive.core.publish.PublishOutboxDrainer
import com.drdisagree.teledrive.core.telegram.TelegramException
import com.drdisagree.teledrive.data.local.entity.FolderEntity
import com.drdisagree.teledrive.data.remote.telegram.RemoteFolderEntry
import com.drdisagree.teledrive.data.remote.telegram.RemoteFolderState
import com.drdisagree.teledrive.domain.repository.TransferRepository
import com.drdisagree.teledrive.testing.unused
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Folders changed here, on a drive that is not the main one, must reach the PC. */
class MovedOnPhoneTest {

    private val harness = SyncHarness()
    private val telegram = harness.telegram
    private val database = harness.database
    private val files = database.fileDao()
    private val folders = database.folderDao()

    @After
    fun tearDown() = harness.close()

    @Test
    fun `a folder moved here is published on its own drive`() = runBlocking {
        otherDriveIndexed()

        repository().moveFolder("photos", "images")
        assertTrue(drain())

        assertEquals(listOf(OTHER_CHAT), telegram.uploadChats)
        assertEquals("images", published("photos").parentId)
        assertEquals(0, telegram.editedCaptions.size)
        assertEquals(0, folders.pendingPublishCount())
    }

    @Test
    fun `a folder renamed here is published on its own drive`() = runBlocking {
        otherDriveIndexed()

        repository().renameFolder("photos", "Album")
        assertTrue(drain())

        assertEquals(listOf(OTHER_CHAT), telegram.uploadChats)
        assertEquals("Album", published("photos").name)
    }

    @Test
    fun `a change on the main drive leaves the other document alone`() = runBlocking {
        otherDriveIndexed()
        folders.upsert(folder("mine", "Mine", TEST_CHAT))

        repository().renameFolder("mine", "Ours")

        assertEquals(listOf(TEST_CHAT), folders.drivesPendingPublish())
    }

    @Test
    fun `folders this phone never read stay in the document`() = runBlocking {
        otherDriveIndexed()
        channelHas("photos" to null, "images" to null, "pc" to null, "deep" to "pc")

        repository().moveFolder("photos", "images")
        assertTrue(drain())

        assertEquals(
            setOf("photos", "images", "pc", "deep"),
            telegram.uploadedFolderState().folders.map { it.id }.toSet()
        )
        assertEquals("pc", published("deep").parentId)
    }

    @Test
    fun `nothing is published while the document cannot be read`() = runBlocking {
        otherDriveIndexed()
        repository().moveFolder("photos", "images")

        telegram.failDownloads = true
        assertFalse(drain())

        assertEquals(0, telegram.uploads.size)
        assertEquals(0, telegram.deletedMessages.size)
        assertTrue(folders.pendingPublishCount() > 0)

        telegram.failDownloads = false
        assertTrue(drain())
        assertEquals("images", published("photos").parentId)
    }

    @Test
    fun `nothing is published when the search fails`() = runBlocking {
        otherDriveIndexed()
        repository().moveFolder("photos", "images")
        telegram.onFetch = { throw TelegramException(429, "Too Many Requests: retry after 9") }

        assertFalse(drain())

        assertEquals(0, telegram.uploads.size)
        assertTrue(folders.pendingPublishCount() > 0)
    }

    @Test
    fun `a document behind more messages than are paged through is still found`() = runBlocking {
        otherDriveIndexed()
        telegram.publishFolderState(state("photos" to null, "images" to null, "pc" to null), messageId = 1)
        telegram.documents = (2L..20_200L).map { document(it, "") }

        repository().moveFolder("photos", "images")
        assertTrue(drain())

        assertNotNull(published("pc"))
    }

    @Test
    fun `publishing another drive does not touch the index of the main one`() = runBlocking {
        otherDriveIndexed()
        val before = harness.folderState.indexMessageId
        telegram.publishFolderState(
            state("photos" to null, "images" to null).copy(indexMessageId = 777), messageId = 1_000_009
        )

        repository().moveFolder("photos", "images")
        assertTrue(drain())

        assertEquals(before, harness.folderState.indexMessageId)
        assertEquals(777L, telegram.uploadedFolderState().indexMessageId)
    }

    @Test
    fun `a folder sent to the trash takes what is inside on its own drive`() = runBlocking {
        otherDriveIndexed()
        repository().moveFolder("photos", "images")

        trash().moveFolderToTrash("images")
        assertTrue(drain())

        assertNotNull(files.byId("a")!!.trashedAt)
        assertNotNull(published("images").trashedAt)
        assertNotNull(published("photos").trashedAt)
    }

    private fun published(id: String): RemoteFolderEntry =
        telegram.uploadedFolderState().folders.first { it.id == id }

    private suspend fun otherDriveIndexed() {
        harness.settings.update { it.copy(extraActiveChats = setOf(OTHER_CHAT)) }
        channelHas("photos" to null, "images" to null)
        telegram.documents = listOf(
            document(10, harness.caption(manifest("a", "a.jpg", folderPath = "photos", folderId = "photos")))
                .copy(chatId = OTHER_CHAT)
        )
        harness.newSync().syncChannel(OTHER_CHAT)
        assertEquals("photos", files.byId("a")!!.folderId)
        assertEquals(0, folders.pendingPublishCount())
    }

    private var versions = 1_000_000L

    private fun channelHas(vararg tree: Pair<String, String?>) =
        telegram.publishFolderState(state(*tree), messageId = versions++)

    private fun state(vararg tree: Pair<String, String?>) = RemoteFolderState(
        folders = tree.map { (id, parent) ->
            RemoteFolderEntry(id = id, parentId = parent, name = id, createdAt = 1, modifiedAt = 1)
        }
    )

    private fun folder(id: String, name: String, chatId: Long) = FolderEntity(
        id = id, chatId = chatId, parentId = null, name = name, createdAt = 1, modifiedAt = 1, changedAt = 1
    )

    private suspend fun drain() = PublishOutboxDrainer(
        fileDao = files,
        folderDao = folders,
        pendingDeleteDao = database.pendingDeleteDao(),
        telegramClient = telegram,
        manifestPublisher = FileManifestPublisher(
            telegram, harness.codec, harness.folderPaths, database.filePartDao()
        ),
        folderStateSynchronizer = harness.folderState,
        tombstoneDao = database.folderTombstoneDao(),
        database = database
    ).drain(isStopped = { false })

    private fun repository() = FileRepositoryImpl(
        fileDao = files,
        folderDao = folders,
        publishScheduler = harness.scheduler,
        localCopyDeleter = unused(),
        telegramClient = telegram,
        manifestCodec = harness.codec,
        folderPathResolver = harness.folderPaths,
        activeChannel = harness.activeChannel,
        noteStore = harness.noteStore,
        streamCrypto = StreamCrypto(),
        wrappedKeyRepository = unused(),
        settingsRepository = harness.settings,
        fileImporter = unused(),
        mediaMetadataExtractor = unused<MediaMetadataExtractor>()
    )

    private fun trash() = TrashRepositoryImpl(
        storagePaths = harness.storagePaths,
        fileDao = files,
        folderDao = folders,
        backupDao = database.backupDao(),
        thumbnailDao = database.thumbnailDao(),
        telegramClient = telegram,
        secureFileDeleter = SecureFileDeleter(),
        publishScheduler = harness.scheduler,
        pendingDeleteDao = database.pendingDeleteDao(),
        filePartDao = database.filePartDao(),
        activeChannel = harness.activeChannel,
        transferRepository = unused<TransferRepository>(),
        tombstoneDao = database.folderTombstoneDao()
    )

    private companion object {
        const val OTHER_CHAT = 88L
    }
}
