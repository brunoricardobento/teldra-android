package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.telegram.RemoteDocument
import com.drdisagree.teledrive.data.remote.telegram.RemoteFolderEntry
import com.drdisagree.teledrive.data.remote.telegram.RemoteFolderState
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** What was moved on the PC must look the same here, on the main drive and on the other ones. */
class MovedOnPcTest {

    private val harness = SyncHarness()
    private val telegram = harness.telegram
    private val files = harness.database.fileDao()
    private val sync = harness.newSync()

    @After
    fun tearDown() = harness.close()

    @Test
    fun `main drive - a moved folder shows in its new place`() = runBlocking {
        channelHas(TEST_CHAT, photoPath = "Photos", photosIn = null)
        sync.fullResync()
        assertEquals("Photos", folderOf("a"))

        channelHas(TEST_CHAT, photoPath = "Photos", photosIn = "images")
        sync.catchUpAfterRestart()

        assertEquals("Images/Photos", folderOf("a"))
    }

    @Test
    fun `other drive - a moved folder shows in its new place`() = runBlocking {
        otherDriveIndexed()

        channelHas(OTHER_CHAT, photoPath = "Photos", photosIn = "images")
        sync.syncChannel(OTHER_CHAT)

        assertEquals("Images/Photos", folderOf("a"))
    }

    @Test
    fun `other drive - a moved folder shows when the captions were edited too`() = runBlocking {
        otherDriveIndexed()

        channelHas(OTHER_CHAT, photoPath = "Images/Photos", photosIn = "images")
        sync.syncChannel(OTHER_CHAT)

        assertEquals("Images/Photos", folderOf("a"))
    }

    @Test
    fun `other drive - a full read shows the moved folder`() = runBlocking {
        otherDriveIndexed()

        channelHas(OTHER_CHAT, photoPath = "Photos", photosIn = "images")
        sync.fullResyncChannel(OTHER_CHAT)

        assertEquals("Images/Photos", folderOf("a"))
    }

    @Test
    fun `other drive - a first read after the move shows the new place`() = runBlocking {
        turnOnOther()
        channelHas(OTHER_CHAT, photoPath = "Photos", photosIn = "images")

        sync.syncChannel(OTHER_CHAT)

        assertEquals("Images/Photos", folderOf("a"))
    }

    @Test
    fun `other drive - a file moved to another folder shows there`() = runBlocking {
        otherDriveIndexed()

        channelHas(OTHER_CHAT, photoPath = "Photos", photosIn = null, looseIn = "images")
        sync.syncChannel(OTHER_CHAT)

        assertEquals("Images", folderOf("b"))
    }

    private suspend fun SyncRepositoryImpl.catchUpAfterRestart() {
        incrementalSync()
        fullResync()
    }

    private suspend fun turnOnOther() =
        harness.settings.update { it.copy(extraActiveChats = setOf(OTHER_CHAT)) }

    private suspend fun otherDriveIndexed() {
        turnOnOther()
        channelHas(OTHER_CHAT, photoPath = "Photos", photosIn = null)
        sync.syncChannel(OTHER_CHAT)
        assertEquals("Photos", folderOf("a"))
        assertEquals("Photos", folderOf("b"))
    }

    private suspend fun folderOf(fileId: String) =
        harness.folderPaths.pathOf(files.byId(fileId)!!.folderId)

    /** The channel as the PC leaves it: the folder document, and captions with ids and paths. */
    private fun channelHas(chatId: Long, photoPath: String, photosIn: String?, looseIn: String = "photos") {
        val moved = if (photosIn == null) 10L else System.currentTimeMillis()
        telegram.publishFolderState(
            RemoteFolderState(
                folders = listOf(
                    RemoteFolderEntry(id = "images", name = "Images", createdAt = 1, modifiedAt = 1),
                    RemoteFolderEntry(
                        id = "photos", parentId = photosIn, name = "Photos", createdAt = 1, modifiedAt = moved
                    )
                )
            )
        )
        val loosePath = if (looseIn == "images") "Images" else photoPath
        telegram.documents = listOf(
            file(12, "c", "Images", "images", chatId),
            file(11, "b", loosePath, looseIn, chatId),
            file(10, "a", photoPath, "photos", chatId)
        )
    }

    private fun file(messageId: Long, id: String, path: String, folderId: String, chatId: Long): RemoteDocument =
        document(messageId, harness.caption(manifest(id, "$id.jpg", folderPath = path, folderId = folderId)))
            .copy(chatId = chatId)

    private companion object {
        const val OTHER_CHAT = 88L
    }
}
