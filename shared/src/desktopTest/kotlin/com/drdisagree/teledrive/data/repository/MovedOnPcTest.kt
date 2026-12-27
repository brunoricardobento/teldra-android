package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.telegram.RemoteDocument
import com.drdisagree.teledrive.data.local.entity.FolderEntity
import com.drdisagree.teledrive.data.remote.telegram.RemoteFolderEntry
import com.drdisagree.teledrive.data.remote.telegram.RemoteFolderState
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** What was moved on the PC must look the same here, on the main drive and on the other ones. */
class MovedOnPcTest {

    private val harness = SyncHarness()
    private val telegram = harness.telegram
    private val files = harness.database.fileDao()
    private val folders = harness.database.folderDao()
    private val sync = harness.newSync()
    private var versions = 0L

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

        harness.settings.update { it.copy(fullReadTimes = emptyMap()) }
        channelHas(OTHER_CHAT, photoPath = "Photos", photosIn = null, looseIn = "images")
        sync.catchUpWithRemote()

        assertEquals("Images", folderOf("b"))
    }

    @Test
    fun `other drive - what moves while the app is open shows at once`() = runBlocking {
        otherDriveIndexed()

        channelHas(OTHER_CHAT, photoPath = "Photos", photosIn = "images", looseIn = "images")
        sync.applyRemoteChanges(OTHER_CHAT, setOf(FOLDER_MESSAGE + 1, 11), setOf(FOLDER_MESSAGE))

        assertEquals("Images/Photos", folderOf("a"))
        assertEquals("Images", folderOf("b"))
    }

    @Test
    fun `other drive - every drive that is on is followed`() = runBlocking {
        turnOnOther()

        val following = launch { sync.followRemoteChanges() }
        telegram.changes.subscriptionCount.first { it == 2 }
        following.cancelAndJoin()

        assertEquals(2, telegram.openedChats)
        assertEquals(2, telegram.closedChats)
    }

    @Test
    fun `other drive - folders guessed from old paths leave no empty copy behind`() = runBlocking {
        turnOnOther()
        // As an app without this fix left them: parents of its own making, and only "trip" real.
        folders.upsert(guessed("g1", "Photos", null))
        folders.upsert(guessed("g2", "2020", "g1"))
        folders.upsert(guessed("trip", "Trip", "g2"))
        folders.upsert(guessed("mine", "Made here", null).copy(changedAt = 5))
        telegram.documents = listOf(file(10, "a", "Photos/2020/Trip", "trip", OTHER_CHAT))
        telegram.publishFolderState(
            RemoteFolderState(
                folders = listOf(
                    entry("images", "Images", null),
                    entry("photos", "Photos", "images"),
                    entry("2020", "2020", "photos"),
                    entry("trip", "Trip", "2020"),
                    entry("empty", "Empty", null)
                )
            )
        )

        sync.syncChannel(OTHER_CHAT)

        assertEquals("Images/Photos/2020/Trip", folderOf("a"))
        assertEquals(
            setOf("images", "photos", "2020", "trip", "empty", "mine"),
            folders.allFolders(OTHER_CHAT).map { it.id }.toSet()
        )
        assertEquals(0, folders.pendingPublishCount())
    }

    @Test
    fun `other drive - reading never writes to Telegram`() = runBlocking {
        otherDriveIndexed()
        folders.upsert(guessed("twin", "Images", null))

        channelHas(OTHER_CHAT, photoPath = "Photos", photosIn = "images")
        sync.syncChannel(OTHER_CHAT)

        assertEquals(null, folders.byId("twin"))
        assertEquals(0, folders.pendingPublishCount())
        assertEquals(0, files.pendingPublishCount())
        assertEquals(0, telegram.uploads.size)
        assertEquals(0, telegram.editedCaptions.size)
    }

    @Test
    fun `other drive - a move made here is not undone by an older document`() = runBlocking {
        otherDriveIndexed()
        folders.move("photos", "images", System.currentTimeMillis())

        channelHas(OTHER_CHAT, photoPath = "Photos", photosIn = null)
        sync.syncChannel(OTHER_CHAT)

        assertEquals("Images/Photos", folderOf("a"))
    }

    @Test
    fun `other drive - a guessed folder never takes the place of the real one`() = runBlocking {
        turnOnOther()
        folders.upsert(guessed("older", "Images", null).copy(createdAt = 0))
        channelHas(OTHER_CHAT, photoPath = "Photos", photosIn = "images")

        sync.syncChannel(OTHER_CHAT)

        assertEquals(setOf("images", "photos"), folders.allFolders(OTHER_CHAT).map { it.id }.toSet())
    }

    private fun entry(id: String, name: String, parentId: String?) =
        RemoteFolderEntry(id = id, parentId = parentId, name = name, createdAt = 1, modifiedAt = 1)

    private fun guessed(id: String, name: String, parentId: String?) = FolderEntity(
        id = id, chatId = OTHER_CHAT, parentId = parentId, name = name, createdAt = 2, modifiedAt = 2
    )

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
            ),
            messageId = FOLDER_MESSAGE + versions++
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
        const val FOLDER_MESSAGE = 1_000_000L
    }
}
