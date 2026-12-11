package com.drdisagree.teledrive.music

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.drdisagree.teledrive.R
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.drdisagree.teledrive.core.music.MusicController
import com.drdisagree.teledrive.core.music.MusicTrack
import com.drdisagree.teledrive.core.music.SleepTimer
import com.drdisagree.teledrive.data.local.dao.FileDao
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.presentation.MainActivity
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/**
 * Teste do leitor de música do Teldra no emulador do GitHub (sem conta do
 * Telegram): cria músicas de teste (tons em WAV) no índice local, toca-as pelo
 * leitor real (serviço Media3) e guarda capturas de ecrã em
 * Android/data/<app>/files/capturas, que o workflow recolhe.
 */
@RunWith(AndroidJUnit4::class)
class MusicPlayerEmulatorTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val koin get() = GlobalContext.get()
    private lateinit var tracks: List<MusicTrack>

    @Before
    fun seed() {
        val dir = File(context.filesDir, "musica-teste").apply { mkdirs() }
        val dao = koin.get<FileDao>()
        val names = listOf("01 Dó maior.wav", "02 Lá.wav", "03 Mi.wav", "04 Sol.wav")
        val freqs = listOf(261.6, 440.0, 329.6, 392.0)
        tracks = names.mapIndexed { i, name ->
            val f = File(dir, name)
            writeTone(f, freqs[i], seconds = 6)
            val id = "teste-musica-$i"
            runBlocking { dao.upsert(entity(id, name, f, "audio/wav", FileCategory.AUDIO, 6_000)) }
            MusicTrack(id = id, path = "/$name", durationMs = 6_000)
        }
        val lrc = File(dir, "01 Dó maior.lrc").apply {
            writeText("[00:00.00]Primeira linha da letra\n[00:02.00]Segunda linha\n[00:04.00]Terceira linha\n")
        }
        runBlocking { dao.upsert(entity("teste-letra", lrc.name, lrc, "text/plain", FileCategory.DOCUMENT, null)) }
    }

    @Test
    fun leitorDeMusica() {
        val music = koin.get<MusicController>()

        onMain { music.playTracks(tracks, tracks[0].id, shuffle = false); music.setExpanded(true) }
        waitFor("começar a tocar") { music.state.value.isPlaying && music.state.value.current?.id == tracks[0].id }
        capture("01-a-tocar")

        compose.onNodeWithContentDescription(text(R.string.music_lyrics)).performClick()
        Thread.sleep(2500)
        capture("02-letra")
        compose.onNodeWithContentDescription(text(R.string.music_lyrics)).performClick()

        onMain { music.next() }
        waitFor("passar à seguinte") { music.state.value.current?.id == tracks[1].id }

        onMain { music.addToQueue(listOf(tracks[3])) }
        waitFor("entrar na fila") { music.state.value.upNext.map { it.id } == listOf(tracks[3].id) }
        assertEquals(tracks[3].id, music.state.value.upNext.first().id)

        compose.onAllNodesWithContentDescription(text(R.string.music_queue), substring = true).onFirst().performClick()
        Thread.sleep(1500)
        capture("03-fila")
        Espresso.pressBack()
        Thread.sleep(800)

        onMain { music.next() }
        waitFor("tocar a da fila") { music.state.value.current?.id == tracks[3].id }
        assertTrue(music.state.value.upNext.isEmpty())

        onMain { music.setShuffle(true) }
        waitFor("ligar o aleatório") { music.state.value.shuffle }
        assertEquals(tracks[3].id, music.state.value.current?.id)

        compose.onNodeWithContentDescription(text(R.string.music_sleep_timer)).performClick()
        Thread.sleep(1500)
        capture("04-temporizador")
        Espresso.pressBack()
        Thread.sleep(800)

        onMain { music.setExpanded(false) }
        Thread.sleep(1500)
        capture("05-minileitor")
        assertTrue(compose.onAllNodesWithContentDescription(text(R.string.music_next)).fetchSemanticsNodes().isNotEmpty())

        // «No fim desta música»: para sozinho quando a faixa acaba (faixas de 6 s).
        onMain { music.setSleepTimer(SleepTimer.EndOfTrack) }
        waitFor("parar no fim da música", timeoutMs = 15_000) { !music.state.value.isPlaying }
        assertFalse(music.state.value.isPlaying)
        capture("06-parado-pelo-temporizador")

        // Minileitor: deslizar para o lado para a música e fecha o leitor.
        onMain { music.playTracks(tracks, tracks[0].id, shuffle = false); music.setExpanded(false) }
        waitFor("voltar a tocar") { music.state.value.isPlaying }
        Thread.sleep(1000)
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text(R.string.music_swipe_to_stop)))
            .performTouchInput { swipeLeft() }
        waitFor("parar ao deslizar") { !music.state.value.hasMedia }
        Thread.sleep(1000)
        capture("07-minileitor-fechado")
    }

    private fun text(id: Int): String = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    // ------------------------------------------------------------------ apoio

    private fun entity(id: String, name: String, f: File, mime: String, cat: FileCategory, durationMs: Long?) = FileEntity(
        id = id, folderId = null, name = name, sizeBytes = f.length(), mimeType = mime, category = cat,
        localPath = f.absolutePath, contentHash = null, chatId = null, messageId = null,
        remoteFileId = null, remoteUniqueId = null, backupState = BackupState.NONE,
        durationMs = durationMs, createdAt = 1, modifiedAt = 1, addedAt = 1,
    )

    private fun onMain(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)

    private fun waitFor(what: String, timeoutMs: Long = 20_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            var ok = false
            onMain { ok = cond() }
            if (ok) return
            Thread.sleep(200)
        }
        capture("ERRO-$what")
        throw AssertionError("Não chegou a: $what")
    }

    private fun capture(name: String) {
        // O ecrã do emulador (swiftshader) sai preto no takeScreenshot: desenha a árvore do Compose.
        val bmp: Bitmap = runCatching {
            compose.onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes().size
            compose.onAllNodes(androidx.compose.ui.test.isRoot())[0].captureToImage().asAndroidBitmap()
        }.getOrNull() ?: InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
        val dir = File(context.getExternalFilesDir(null), "capturas").apply { mkdirs() }
        FileOutputStream(File(dir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** WAV mono 16 bits a 22 050 Hz com um tom puro (com entrada e saída suaves). */
    private fun writeTone(f: File, freq: Double, seconds: Int) {
        val rate = 22_050
        val n = rate * seconds
        DataOutputStream(FileOutputStream(f).buffered()).use { out ->
            fun le32(v: Int) { out.write(v and 0xff); out.write(v shr 8 and 0xff); out.write(v shr 16 and 0xff); out.write(v shr 24 and 0xff) }
            fun le16(v: Int) { out.write(v and 0xff); out.write(v shr 8 and 0xff) }
            out.writeBytes("RIFF"); le32(36 + n * 2); out.writeBytes("WAVE")
            out.writeBytes("fmt "); le32(16); le16(1); le16(1); le32(rate); le32(rate * 2); le16(2); le16(16)
            out.writeBytes("data"); le32(n * 2)
            for (i in 0 until n) {
                val env = minOf(1.0, i / 2205.0, (n - i) / 2205.0)
                le16((sin(2 * PI * freq * i / rate) * 8000 * env).toInt())
            }
        }
    }
}
