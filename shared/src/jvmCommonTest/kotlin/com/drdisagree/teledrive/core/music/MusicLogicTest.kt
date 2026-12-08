package com.drdisagree.teledrive.core.music

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicLogicTest {

    private fun t(id: String, artist: String? = null, path: String = "/Música/$id.mp3", album: String? = null, n: Int? = null, ms: Long? = 200_000) =
        MusicTrack(id = id, path = path, artist = artist, album = album, trackNumber = n, durationMs = ms)

    // ---------- aleatório justo ----------

    @Test fun shuffleCoversAllWithoutRepeats() {
        val tracks = (1..50).map { t("m$it", artist = "A${it % 5}") }
        repeat(20) { seed ->
            val order = FairShuffle.order(tracks, random = Random(seed))
            assertEquals(50, order.size)
            assertEquals(tracks.map { it.id }.toSet(), order.map { it.id }.toSet())
        }
    }

    @Test fun shuffleAvoidsSameArtistNeighbours() {
        val tracks = (1..12).map { t("a$it", "Alpha") } + (1..12).map { t("b$it", "Beta") } + (1..12).map { t("c$it", "Gama") }
        repeat(30) { seed ->
            val order = FairShuffle.order(tracks, random = Random(seed))
            val clashes = order.zipWithNext().count { (x, y) -> x.artist == y.artist }
            assertEquals("seed $seed", 0, clashes)
        }
    }

    @Test fun shuffleRespectsExclusionAndFirst() {
        val tracks = (1..10).map { t("m$it", "A$it") }
        val order = FairShuffle.order(tracks, excluded = setOf("m3", "m4"), random = Random(1), first = "m4")
        assertEquals("m4", order.first().id)
        assertFalse(order.any { it.id == "m3" })
        assertEquals(9, order.size)
    }

    // ---------- fila ----------

    @Test fun queuePlaysUpNextBeforeContextAndConsumesIt() {
        val q = PlayQueue(Random(0))
        val list = (1..4).map { t("m$it") }
        q.play(list, startId = "m1")
        q.addToQueue(t("x1")); q.addToQueue(t("x2")); q.playNext(t("x0"))
        assertEquals(listOf("x0", "x1", "x2", "m2", "m3", "m4"), q.comingUp.map { it.id })
        assertEquals("x0", q.next()!!.id)
        assertEquals("x1", q.next()!!.id)
        assertEquals("x2", q.next()!!.id)
        assertEquals("m2", q.next()!!.id)
        assertTrue(q.upNext.isEmpty())
    }

    @Test fun repeatModes() {
        val q = PlayQueue(Random(0))
        q.play(listOf(t("a"), t("b")), startId = "a")
        q.repeat = RepeatMode.ONE
        assertEquals("a", q.next()!!.id)              // acabou sozinha: repete
        assertEquals("b", q.next(userAction = true)!!.id) // «seguinte»: salta
        q.repeat = RepeatMode.OFF
        assertNull(q.next())
        q.play(listOf(t("a"), t("b")), startId = "b")
        q.repeat = RepeatMode.ALL
        assertEquals("a", q.next()!!.id)
    }

    @Test fun shuffleToggleKeepsCurrentAndRestOfList() {
        val q = PlayQueue(Random(3))
        val list = (1..20).map { t("m$it", "A${it % 4}") }
        q.play(list, startId = "m5")
        q.setShuffle(true)
        assertEquals("m5", q.current!!.id)
        assertEquals(19, q.comingUp.size)
        assertFalse(q.comingUp.any { it.id == "m5" })
        q.setShuffle(false)
        assertEquals((6..20).map { "m$it" }, q.comingUp.map { it.id })
    }

    @Test fun moveRemoveJump() {
        val q = PlayQueue()
        q.play((1..5).map { t("m$it") }, startId = "m1")
        q.addAllToQueue(listOf(t("x1"), t("x2"), t("x3")))
        q.moveInQueue(2, 0)
        assertEquals(listOf("x3", "x1", "x2"), q.upNext.map { it.id })
        q.removeFromQueue(1)
        assertEquals(listOf("x3", "x2"), q.upNext.map { it.id })
        assertEquals("m4", q.jumpTo(4)!!.id)           // x3,x2,m2,m3,[m4]
        assertTrue(q.upNext.isEmpty())
        assertEquals("m3", q.previous()!!.id)
    }

    @Test fun snapshotRoundTrip() {
        val q = PlayQueue(Random(9))
        q.play((1..6).map { t("m$it") }, startId = "m2", shuffle = true)
        q.addToQueue(t("x"))
        q.repeat = RepeatMode.ALL
        val snap = q.snapshot(12_345)
        val json = kotlinx.serialization.json.Json.encodeToString(QueueSnapshot.serializer(), snap)
        val back = kotlinx.serialization.json.Json.decodeFromString(QueueSnapshot.serializer(), json)
        val r = PlayQueue(); r.restore(back)
        assertEquals(q.comingUp.map { it.id }, r.comingUp.map { it.id })
        assertEquals(q.current, r.current)
        assertEquals(RepeatMode.ALL, r.repeat)
        assertEquals(12_345, back.positionMs)
    }

    // ---------- .m3u8 ----------

    @Test fun m3uWriteParseRelative() {
        val tracks = listOf(
            t("1", "Artista", path = "/Música/Álbum/01 Faixa.mp3"),
            t("2", path = "/Outros/b.flac"),
        )
        val text = M3uPlaylist.write("/Música/Listas/Favoritas.m3u8", tracks)
        assertTrue(text.startsWith("#EXTM3U\n#EXTINF:200,Artista - 01 Faixa\n../Álbum/01 Faixa.mp3\n"))
        assertTrue(text.contains("../../Outros/b.flac"))
        val entries = M3uPlaylist.parse("/Música/Listas/Favoritas.m3u8", text)
        assertEquals(listOf("/Música/Álbum/01 Faixa.mp3", "/Outros/b.flac"), entries.map { it.path })
        assertEquals(200, entries[0].durationSec)
        val matched = M3uPlaylist.match(entries, tracks.associateBy { it.path })
        assertEquals(listOf("1", "2"), matched.map { it.id })
    }

    @Test fun m3uWindowsAndFileUrls() {
        val e = M3uPlaylist.parse("/L/x.m3u", "﻿#EXTM3U\r\nsub\\a b.mp3\r\nfile:///Música/c%C3%A7.mp3\r\n/abs/d.mp3\r\n")
        assertEquals(listOf("/L/sub/a b.mp3", "/Música/cç.mp3", "/abs/d.mp3"), e.map { it.path })
    }

    // ---------- .lrc ----------

    @Test fun lrcParsesMultipleStampsAndOffset() {
        val lrc = LrcLyrics.parse(
            """
            [ar:Alguém]
            [offset:500]
            [00:10.00]Primeira
            [00:20.50][01:00.5]Refrão
            [00:30.123]Terceira
            """.trimIndent()
        )
        assertTrue(lrc.synced)
        assertEquals(listOf(9_500L, 20_000L, 29_623L, 60_000L), lrc.lines.map { it.timeMs })
        assertEquals(-1, lrc.indexAt(5_000))
        assertEquals("Primeira", lrc.lines[lrc.indexAt(10_000)].text)
        assertEquals("Refrão", lrc.lines[lrc.indexAt(65_000)].text)
        assertEquals("/a/b.lrc", LrcLyrics.sidecarPath("/a/b.mp3"))
    }

    @Test fun lrcPlainText() {
        val lrc = LrcLyrics.parse("Linha um\nLinha dois\n")
        assertFalse(lrc.synced)
        assertEquals(2, lrc.lines.size)
        assertEquals(-1, lrc.indexAt(1000))
    }

    // ---------- temporizador ----------

    @Test fun sleepTimerFadesAndStops() {
        val s = SleepTimer.inMinutes(nowMs = 0, minutes = 1)
        assertEquals(1f, s.volumeAt(10_000, null), 0.001f)
        assertEquals(0.5f, s.volumeAt(45_000, null), 0.001f)
        assertFalse(s.shouldStop(59_999, false))
        assertTrue(s.shouldStop(60_000, false))
        assertTrue(SleepTimer.EndOfTrack.shouldStop(0, trackEnded = true))
        assertEquals(0.5f, SleepTimer.EndOfTrack.volumeAt(0, 5_000), 0.001f)
        assertEquals(1f, SleepTimer.Off.volumeAt(0, 0), 0.001f)
    }

    // ---------- retomar ----------

    @Test fun resumeOnlyForLongAudio() {
        val song = t("s", ms = 180_000)
        val book = t("b", ms = 3_600_000)
        var r = ResumePositions()
        r = r.record(song, 60_000, 1f, 1).record(book, 1_200_000, 1.5f, 2)
        assertEquals(0L, r.startFor(song))
        assertEquals(1_200_000L, r.startFor(book))
        assertEquals(1.5f, r.speedFor(book), 0f)
        r = r.record(book, 3_590_000, 1.5f, 3)
        assertEquals(0L, r.startFor(book)) // quase no fim: recomeça
    }

    // ---------- biblioteca ----------

    @Test fun libraryGroupsAndSearches() {
        val lib = MusicLibrary(
            listOf(
                t("1", "Ana Moura", album = "Desfado", n = 2).copy(genre = "Fado; World"),
                t("2", "Ana Moura", album = "Desfado", n = 1).copy(genre = "Fado"),
                t("3", "Mariza", album = "Fado Curvo", n = 1),
                t("4", null, path = "/Soltas/coisa.mp3"),
            )
        )
        assertEquals(listOf("Ana Moura", "Desconhecido", "Mariza"), lib.artists.map { it.name })
        assertEquals(listOf("2", "1"), lib.albums.first { it.title == "Desfado" }.tracks.map { it.id })
        assertEquals(setOf("Fado", "World"), lib.genres.keys)
        assertEquals(listOf("1", "2"), lib.search("ana desfado").map { it.id }.sorted())
        assertEquals(listOf("3"), lib.search("mariza").map { it.id })
    }

    @Test fun historyRecentAndMostPlayed() {
        var h = ListeningHistory()
        listOf("a", "b", "a", "c", "a", "b").forEachIndexed { i, id -> h = h.record(id, i.toLong()) }
        assertEquals(listOf("b", "a", "c"), h.recent())
        assertEquals(listOf("a", "b", "c"), h.mostPlayed())
    }

    // ---------- definições ----------

    @Test fun transitionsAndGain() {
        val s = MusicSettings(crossfadeSec = 6, normalizeVolume = true)
        val a1 = t("1", path = "/A/1.mp3", album = "A", n = 1)
        val a2 = t("2", path = "/A/2.mp3", album = "A", n = 2)
        val b = t("3", path = "/B/1.mp3", album = "B", n = 1)
        assertEquals(0L, s.transitionMs(a1, a2))
        assertEquals(6_000L, s.transitionMs(a2, b))
        assertEquals(0.5f, s.gainFactor(a1.copy(replayGainDb = -6.0206f)), 0.001f)
        assertEquals(1f, s.gainFactor(a1.copy(replayGainDb = 4f)), 0f)
    }
}
