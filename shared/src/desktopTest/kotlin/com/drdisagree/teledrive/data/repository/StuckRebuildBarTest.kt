package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.telegram.RemoteDocument
import com.drdisagree.teledrive.core.transfer.FileParts
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StuckRebuildBarTest {

    private val harness = SyncHarness()
    private val telegram = harness.telegram

    @After
    fun tearDown() = harness.close()

    @Test
    fun `a refresh does not wait for the whole silent read of the drive`() = runBlocking {
        telegram.documents = files(1..250)
        harness.newSync().fullResync()

        // The app is opened again: one new file, then the silent read of the whole drive.
        val sync = harness.newSync()
        telegram.documents = files(1..251)
        sync.syncOnStart()
        assertEquals(1, sync.indexedSoFar.first())

        val silentReadStarted = CompletableDeferred<Unit>()
        val goOn = CompletableDeferred<Unit>()
        val held = AtomicBoolean(false)
        telegram.onFetch = {
            if (held.compareAndSet(false, true)) {
                silentReadStarted.complete(Unit)
                goOn.await()
            }
        }
        val silent = launch { sync.catchUpWithRemote() }
        silentReadStarted.await()
        val refresh = launch { sync.syncOnStart() }

        val barWentAway = withTimeoutOrNull(5_000) {
            refresh.join()
            sync.syncing.first { !it }
        }
        val bar = "bar on=${sync.syncing.first()}, files found=${sync.indexedSoFar.first()}"
        goOn.complete(Unit)
        refresh.join()
        silent.join()

        assertNotNull("The refresh is stuck behind the silent read: $bar", barWentAway)
    }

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
    fun `turning a drive off stops its read`() = runBlocking {
        val total = 2_000
        telegram.documents = files(1..total)
        harness.settings.update { it.copy(extraActiveChats = setOf(OTHER_CHAT)) }
        val sync = harness.newSync()
        val pages = AtomicInteger()
        val secondPage = CompletableDeferred<Unit>()
        val goOn = CompletableDeferred<Unit>()
        telegram.onFetch = {
            if (pages.incrementAndGet() == 2) {
                secondPage.complete(Unit)
                goOn.await()
            }
        }
        val reading = launch { sync.syncChannel(OTHER_CHAT) }
        secondPage.await()
        harness.settings.update { it.copy(extraActiveChats = emptySet(), diskTelegramActive = false) }
        goOn.complete(Unit)
        reading.join()

        assertTrue("Pages read after every drive was off: ${pages.get()}", pages.get() <= 3)
        assertFalse(sync.syncing.first())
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
