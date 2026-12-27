package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.data.local.entity.FolderEntity
import com.drdisagree.teledrive.data.remote.telegram.RemoteFolderEntry
import com.drdisagree.teledrive.data.remote.telegram.RemoteFolderState
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** What can keep the main drive from showing a folder that was moved on the PC. */
class MainDriveMoveTest {

    private val harness = SyncHarness()
    private val telegram = harness.telegram
    private val folders = harness.database.folderDao()
    private val sync = harness.newSync()

    @After
    fun tearDown() = harness.close()

    @Test
    fun `the start of the app shows the move before the other drives are read`() = runBlocking {
        indexed()
        channelHas(photosIn = "images")

        sync.syncOnStart()

        assertEquals("Images/Photos", harness.folderPaths.pathOf("photos"))
    }

    @Test
    fun `a change of this phone still waiting to be sent does not hold the move back`() = runBlocking {
        indexed()
        folders.markPendingPublish(TEST_CHAT)
        channelHas(photosIn = "images")

        sync.fullResync()

        assertEquals("Images/Photos", harness.folderPaths.pathOf("photos"))
    }

    @Test
    fun `a drive that becomes the main one does not publish empty copies of old places`() = runBlocking {
        indexed()
        folders.upsert(guessed("g1", "Old", null))
        folders.upsert(guessed("g2", "Place", "g1"))

        harness.folderState.push()

        assertEquals(setOf("images", "photos"), telegram.uploadedFolderState().folders.map { it.id }.toSet())
    }

    private suspend fun indexed() {
        channelHas(photosIn = null)
        sync.fullResync()
        folders.clearPendingPublish(TEST_CHAT)
        assertEquals("Photos", harness.folderPaths.pathOf("photos"))
    }

    private fun channelHas(photosIn: String?) {
        telegram.publishFolderState(
            RemoteFolderState(
                folders = listOf(
                    RemoteFolderEntry(id = "images", name = "Images", createdAt = 1, modifiedAt = 1),
                    RemoteFolderEntry(
                        id = "photos", parentId = photosIn, name = "Photos", createdAt = 1,
                        modifiedAt = if (photosIn == null) 10L else System.currentTimeMillis()
                    )
                )
            ),
            messageId = if (photosIn == null) 1_000_000L else 1_000_001L
        )
        telegram.documents = listOf(
            document(10, harness.caption(manifest("a", "a.jpg", folderPath = "Photos", folderId = "photos")))
        )
    }

    private fun guessed(id: String, name: String, parentId: String?) = FolderEntity(
        id = id, chatId = TEST_CHAT, parentId = parentId, name = name, createdAt = 2, modifiedAt = 2
    )
}
