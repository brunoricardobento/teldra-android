package com.drdisagree.teledrive.data.repository

import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** «Available offline» copies follow changes made on another device (the PC writes no content hash). */
class OfflineRefreshSyncTest {

    private val harness = SyncHarness()
    private val database = harness.database
    private val telegram = harness.telegram
    private val sync = harness.newSync()

    @After
    fun tearDown() = harness.close()

    private suspend fun offlineCopy(): File {
        telegram.documents = listOf(document(20, harness.caption(manifest("f1", "report.pdf"))))
        sync.fullResync()
        val copy = File(harness.downloadsDir, "report.pdf").apply { writeText("old") }
        database.fileDao().setLocalPath("f1", copy.absolutePath)
        database.fileDao().setAvailableOffline(listOf("f1"), true)
        return copy
    }

    @Test
    fun `a file replaced on the PC drops the old offline copy so it is downloaded again`() = runBlocking {
        val copy = offlineCopy()

        telegram.documents = listOf(document(21, harness.caption(manifest("f1", "report.pdf", modifiedAt = 3_000))))
        sync.applyRemoteChanges(TEST_CHAT, setOf(21), setOf(20))

        val row = database.fileDao().byId("f1")!!
        assertNull(row.localPath)
        assertEquals(21L, row.messageId)
        assertFalse(copy.exists())
        assertTrue("f1" in database.fileDao().observeAvailableOfflineMissingIds(TEST_CHAT).first())
    }

    @Test
    fun `a caption edit (favorite, rename) keeps the offline copy`() = runBlocking {
        val copy = offlineCopy()

        telegram.documents = listOf(document(20, harness.caption(manifest("f1", "renamed.pdf").copy(favorite = true))))
        sync.applyRemoteChanges(TEST_CHAT, setOf(20), emptySet())

        assertEquals(copy.absolutePath, database.fileDao().byId("f1")!!.localPath)
        assertTrue(copy.exists())
    }

    @Test
    fun `files not marked offline keep their local copy`() = runBlocking {
        val copy = offlineCopy()
        database.fileDao().setAvailableOffline(listOf("f1"), false)

        telegram.documents = listOf(document(21, harness.caption(manifest("f1", "report.pdf", modifiedAt = 3_000))))
        sync.applyRemoteChanges(TEST_CHAT, setOf(21), setOf(20))

        assertEquals(copy.absolutePath, database.fileDao().byId("f1")!!.localPath)
        assertTrue(copy.exists())
    }

    @Test
    fun `the user's own files outside the download folder are never dropped`() = runBlocking {
        offlineCopy()
        val own = File.createTempFile("mine", ".pdf").apply { writeText("mine") }
        database.fileDao().setLocalPath("f1", own.absolutePath)

        telegram.documents = listOf(document(21, harness.caption(manifest("f1", "report.pdf", modifiedAt = 3_000))))
        sync.applyRemoteChanges(TEST_CHAT, setOf(21), setOf(20))

        assertEquals(own.absolutePath, database.fileDao().byId("f1")!!.localPath)
        assertTrue(own.exists())
        own.delete()
        Unit
    }
}
