package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.media.MediaInfo
import com.drdisagree.teledrive.core.media.MediaMetadataExtractor
import com.drdisagree.teledrive.data.local.entity.FolderEntity
import com.drdisagree.teledrive.testing.unused
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Moving a folder publishes the folder document, not one caption per file (FloodWait). */
class FolderMovePublishTest {

    private val harness = SyncHarness()
    private val database = harness.database
    private val folders = database.folderDao()
    private val files = database.fileDao()

    @After
    fun tearDown() = harness.close()

    @Test
    fun `moving or renaming a folder leaves the captions that carry its id alone`() = runBlocking {
        indexedPhotos()

        repository().moveFolder("photos", "images")
        repository().renameFolder("photos", "Album")

        assertEquals(0, files.pendingPublishCount())
        assertTrue(folders.pendingPublishCount() > 0)
    }

    @Test
    fun `a file whose caption has no folder id is still published`() = runBlocking {
        indexedPhotos()

        repository().moveFolder("photos", "images")
        assertEquals(0, files.pendingPublishCount())
        files.setRemoteBase("a", FileBase(name = "a.jpg").toText())
        repository().moveFolder("photos", null)

        assertEquals(listOf("a"), files.pendingPublish(10).map { it.id })
    }

    @Test
    fun `on another drive the folder document is enough too`() = runBlocking {
        indexedPhotos()
        folders.update(folder("photos", "Photos", chatId = OTHER_CHAT))
        folders.update(folder("sub", "Sub", "photos", chatId = OTHER_CHAT))

        repository().renameFolder("photos", "Album")

        assertEquals(0, files.pendingPublishCount())
        assertEquals(listOf(OTHER_CHAT), folders.drivesPendingPublish())
    }

    @Test
    fun `old paths in the captions do not bring the old folder back`() = runBlocking {
        indexedPhotos()
        repository().moveFolder("photos", "images")
        harness.folderState.push()
        folders.clearPendingPublish(TEST_CHAT)

        harness.newSync().fullResync()

        assertEquals("photos", files.byId("a")!!.folderId)
        assertEquals("sub", files.byId("b")!!.folderId)
        assertEquals("Images/Photos/Sub", harness.folderPaths.pathOf("sub"))
        assertEquals(3, folders.allFolders(TEST_CHAT).size)
    }

    @Test
    fun `an old path does not answer for a file without folder id`() = runBlocking {
        indexedPhotos()
        repository().moveFolder("photos", "images")
        folders.upsert(folder("new", "Photos"))
        harness.folderState.push()
        folders.clearPendingPublish(TEST_CHAT)
        // The newest message is read first, so the stale path of "a" is seen before "c".
        telegramHas(photos() + document(5, harness.caption(manifest("c", "c.jpg", folderPath = "Photos")), size = 5_000))

        harness.newSync().fullResync()

        assertEquals("photos", files.byId("a")!!.folderId)
        assertNotEquals("photos", files.byId("c")!!.folderId)
        assertEquals("new", files.byId("c")!!.folderId)
    }

    private suspend fun indexedPhotos() {
        folders.upsert(folder("images", "Images"))
        folders.upsert(folder("photos", "Photos"))
        folders.upsert(folder("sub", "Sub", "photos"))
        telegramHas(photos())
        harness.newSync().fullResync()
        assertEquals("sub", files.byId("b")!!.folderId)
        assertEquals(0, files.pendingPublishCount())
    }

    private fun telegramHas(documents: List<com.drdisagree.teledrive.core.telegram.RemoteDocument>) {
        harness.telegram.documents = documents
    }

    private fun photos() = listOf(
        document(11, harness.caption(manifest("b", "b.jpg", folderPath = "Photos/Sub", folderId = "sub")), size = 4_000),
        document(10, harness.caption(manifest("a", "a.jpg", folderPath = "Photos", folderId = "photos")), size = 3_000)
    )

    private fun folder(id: String, name: String, parentId: String? = null, chatId: Long = TEST_CHAT) =
        FolderEntity(
            id = id,
            chatId = chatId,
            parentId = parentId,
            name = name,
            createdAt = 1,
            modifiedAt = 1,
            changedAt = 1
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
        mediaMetadataExtractor = noMetadata
    )

    private companion object {
        const val OTHER_CHAT = 88L
        val noMetadata = object : MediaMetadataExtractor {
            override fun extract(file: File, mimeType: String) = MediaInfo(null, null, null)
        }
    }
}
