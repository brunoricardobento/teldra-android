package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.telegram.RemoteDocument
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InterruptedScanTest {

    private val harness = SyncHarness()
    private val database = harness.database

    @After
    fun tearDown() = harness.close()

    @Test
    fun `leaving the screen while a drive is being read neither stops the read nor leaves the bar on`() =
        runBlocking {
            harness.telegram.documents = documents(250)
            val sync = harness.newSync()
            val reading = CompletableDeferred<Unit>()
            val goOn = CompletableDeferred<Unit>()
            harness.telegram.onFetch = {
                reading.complete(Unit)
                goOn.await()
            }

            val screen = launch { sync.syncChannel(OTHER_CHAT) }
            reading.await()
            val waiting = launch { sync.syncChannel(OTHER_CHAT) }
            screen.cancelAndJoin()
            waiting.cancelAndJoin()
            assertTrue(sync.syncing.first())
            goOn.complete(Unit)

            withTimeout(20_000) { sync.syncing.first { !it } }
            assertEquals(250, database.fileDao().fileCount(OTHER_CHAT))
        }

    @Test
    fun `a drive whose first read was cut short is read to the end the next time`() = runBlocking {
        harness.telegram.documents = documents(250)
        // The app was closed after the newest page: only that one is known.
        val sync = harness.newSync()
        harness.telegram.onFetch = { from -> if (from != 0L) error("closed") }
        runCatching { sync.syncChannel(OTHER_CHAT) }
        assertEquals(100, database.fileDao().fileCount(OTHER_CHAT))

        var pages = 0
        harness.telegram.onFetch = { pages++ }
        harness.newSync().syncChannel(OTHER_CHAT)
        assertEquals(250, database.fileDao().fileCount(OTHER_CHAT))

        // Once complete, only the newest page is read.
        pages = 0
        harness.newSync().syncChannel(OTHER_CHAT)
        assertEquals(1, pages)
    }

    private fun documents(count: Int) = List(count) { index ->
        RemoteDocument(
            chatId = OTHER_CHAT,
            messageId = index + 1L,
            remoteFileId = "remote-$index",
            uniqueFileId = "unique-$index",
            fileName = "song-$index.mp3",
            mimeType = "audio/mpeg",
            sizeBytes = 10,
            caption = "",
            dateSeconds = 100
        )
    }

    private companion object {
        const val OTHER_CHAT = 777L
    }
}
