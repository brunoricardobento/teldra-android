package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.media.MediaInfo
import com.drdisagree.teledrive.core.media.MediaMetadataExtractor
import com.drdisagree.teledrive.data.local.entity.FolderEntity
import com.drdisagree.teledrive.testing.unused
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** With several drives shown, what is added inside a folder goes to that folder's drive. */
class SecondaryDriveFolderTest {

    private val harness = SyncHarness()
    private val database = harness.database
    private val source = File.createTempFile("teldra-upload", ".txt").apply { writeText("abc") }

    @After
    fun tearDown() {
        harness.close()
        source.delete()
    }

    @Test
    fun `a file sent from a folder of another drive goes to that drive`() = runBlocking {
        database.folderDao().upsert(folder("b", OTHER_CHAT))

        val result = repository().importLocalFile(source.absolutePath, "b", "a.txt")

        val id = (result as AppResult.Success).value.id
        assertEquals(OTHER_CHAT, database.fileDao().byId(id)!!.chatId)
        assertEquals(listOf(id), repository().fileIdsNamed("b", "A.txt"))
        assertEquals(listOf(id), repository().fileIdsInTree("b"))
    }

    @Test
    fun `a file sent from the root goes to the main drive`() = runBlocking {
        val result = repository().importLocalFile(source.absolutePath, null, "a.txt")

        assertEquals(TEST_CHAT, (result as AppResult.Success).value.chatId)
    }

    @Test
    fun `folders made inside a folder of another drive belong to that drive`() = runBlocking {
        database.folderDao().upsert(folder("b", OTHER_CHAT))

        val made = (repository().createFolder("b", "New") as AppResult.Success).value
        val imported = repository().resolveImportFolder("Trip/Day 1", "b")!!

        assertEquals(OTHER_CHAT, database.folderDao().byId(made.id)!!.chatId)
        assertEquals(OTHER_CHAT, database.folderDao().byId(imported)!!.chatId)
        assertTrue(repository().createFolder("b", "new") is AppResult.Failure)
        assertEquals(setOf("New", "Trip"), repository().folderNamesIn("b").toSet())
        assertNull(database.folderDao().allFolders(TEST_CHAT).firstOrNull())
    }

    private fun folder(id: String, chatId: Long) = FolderEntity(
        id = id,
        chatId = chatId,
        parentId = null,
        name = id,
        createdAt = 1,
        modifiedAt = 1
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
