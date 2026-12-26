package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.telegram.RemoteDocument
import com.drdisagree.teledrive.core.transfer.FileParts
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanStopsTest {

    private val harness = SyncHarness()
    private val telegram = harness.telegram

    @After
    fun tearDown() = harness.close()

    @Test
    fun `parts of a big file that are already indexed end the read of new files`() = runBlocking {
        telegram.documents = files(1..500) + bigFile(firstMessage = 1_000, parts = 450)
        harness.newSync().fullResync()

        val pages = AtomicInteger()
        telegram.onFetch = { pages.incrementAndGet() }
        harness.newSync().incrementalSync()

        assertEquals("Pages read with nothing new in the drive", 1, pages.get())
    }

    @Test
    fun `turning a drive off stops its read and turning it on again finishes it`() = runBlocking {
        telegram.documents = files(1..2_000).map { it.copy(chatId = OTHER_CHAT) }
        val sync = harness.newSync()
        val pages = turnOffDuringSecondPage(sync)

        assertTrue("Pages read after every drive was off: $pages", pages <= 2)
        assertFalse(sync.syncing.first())

        harness.settings.update { it.copy(extraActiveChats = setOf(OTHER_CHAT)) }
        sync.syncChannel(OTHER_CHAT)
        assertEquals(2_000, harness.database.fileDao().fileCount(OTHER_CHAT))
    }

    @Test
    fun `new files are not lost when the drive is turned off while they are read`() = runBlocking {
        telegram.documents = files(1..100).map { it.copy(chatId = OTHER_CHAT) }
        val sync = harness.newSync()
        harness.settings.update { it.copy(extraActiveChats = setOf(OTHER_CHAT)) }
        sync.syncChannel(OTHER_CHAT)

        telegram.documents = files(1..1_000).map { it.copy(chatId = OTHER_CHAT) }
        turnOffDuringSecondPage(sync)

        harness.settings.update { it.copy(extraActiveChats = setOf(OTHER_CHAT)) }
        sync.syncChannel(OTHER_CHAT)
        assertEquals(1_000, harness.database.fileDao().fileCount(OTHER_CHAT))
    }

    /** Pages asked for, with every drive turned off while the second one is on its way. */
    private suspend fun turnOffDuringSecondPage(sync: SyncRepositoryImpl): Int {
        harness.settings.update { it.copy(extraActiveChats = setOf(OTHER_CHAT)) }
        val pages = AtomicInteger()
        telegram.onFetch = {
            if (pages.incrementAndGet() == 2) {
                harness.settings.update {
                    it.copy(extraActiveChats = emptySet(), diskTelegramActive = false)
                }
            }
        }
        sync.syncChannel(OTHER_CHAT)
        telegram.onFetch = {}
        return pages.get()
    }

    private fun files(ids: IntRange): List<RemoteDocument> = ids.map { id ->
        document(id.toLong(), harness.caption(manifest("file-$id", "file-$id.bin")))
    }

    private fun bigFile(firstMessage: Long, parts: Int): List<RemoteDocument> = List(parts) { index ->
        document(
            firstMessage + index,
            harness.caption(
                manifest("big", "big.iso", size = FileParts.PART_SIZE * parts).copy(
                    partIndex = index,
                    partCount = parts,
                    partOffset = FileParts.PART_SIZE * index,
                    partSize = FileParts.PART_SIZE
                )
            )
        )
    }

    private companion object {
        const val OTHER_CHAT = 777L
    }
}
