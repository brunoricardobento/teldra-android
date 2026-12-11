package com.drdisagree.teledrive.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.drdisagree.teledrive.data.local.dao.FileDao
import com.drdisagree.teledrive.data.local.dao.FolderDao
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.FolderEntity
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.presentation.MainActivity
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/**
 * Volta pelos ecrãs da app no emulador (sem conta do Telegram) e guarda capturas em
 * Android/data/<app>/files/capturas/ui-*.png, para rever o desenho da interface.
 * Não falha se um botão não aparecer: tira a captura do que houver e segue.
 */
@RunWith(AndroidJUnit4::class)
class UiTourEmulatorTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val koin get() = GlobalContext.get()

    @Before
    fun seed() {
        val dir = File(context.filesDir, "tour").apply { mkdirs() }
        val folders = koin.get<FolderDao>()
        val files = koin.get<FileDao>()
        val now = System.currentTimeMillis()
        runBlocking {
            listOf("tour-filmes" to "Filmes", "tour-musica" to "Música", "tour-fotos" to "Fotos 2025", "tour-docs" to "Documentos").forEach { (id, name) ->
                folders.upsert(FolderEntity(id = id, chatId = null, parentId = null, name = name, createdAt = now, modifiedAt = now))
            }
            val colors = listOf(0xFF3B82F6, 0xFFEF4444, 0xFF10B981, 0xFFF59E0B, 0xFF8B5CF6, 0xFF06B6D4, 0xFFEC4899, 0xFF84CC16, 0xFF64748B)
            colors.forEachIndexed { i, c ->
                val f = File(dir, "foto-%02d.png".format(i + 1))
                image(f, c.toInt(), "Foto ${i + 1}")
                val month = 86_400_000L * 31 * i
                files.upsert(entity("tour-foto-$i", "foto-%02d.png".format(i + 1), f, "image/png", FileCategory.IMAGE, "tour-fotos", now - month))
            }
            listOf("Filme de teste.mp4", "Série S01E01.mkv", "Antigo.avi").forEachIndexed { i, n ->
                val f = File(dir, n).apply { writeBytes(ByteArray(1024)) }
                files.upsert(entity("tour-video-$i", n, f, if (n.endsWith("mp4")) "video/mp4" else "video/x-matroska", FileCategory.VIDEO, "tour-filmes", now))
            }
            listOf("01 Abertura.mp3", "02 Tema.mp3").forEachIndexed { i, n ->
                val f = File(dir, n).apply { writeBytes(ByteArray(1024)) }
                files.upsert(entity("tour-audio-$i", n, f, "audio/mpeg", FileCategory.AUDIO, "tour-musica", now))
            }
            listOf("Notas.txt", "Orçamento.pdf").forEachIndexed { i, n ->
                val f = File(dir, n).apply { writeText("Teldra") }
                files.upsert(entity("tour-doc-$i", n, f, if (n.endsWith("pdf")) "application/pdf" else "text/plain", FileCategory.DOCUMENT, "tour-docs", now))
            }
        }
    }

    @Test
    fun voltaPelosEcras() {
        // Sem conta do Telegram: salta a apresentação inicial para se verem os ecrãs principais.
        runBlocking {
            koin.get<com.drdisagree.teledrive.domain.repository.SettingsRepository>()
                .update { it.copy(onboardingComplete = true) }
        }
        compose.activityRule.scenario.recreate()
        Thread.sleep(4000)
        capture("ui-00-arranque")
        tap("Home"); capture("ui-01-inicio")
        tap("Files"); capture("ui-02-ficheiros")
        tap("Filmes"); capture("ui-03-ficheiros-pasta")
        tap("Gallery"); capture("ui-04-galeria-fotos")
        tap("Videos"); capture("ui-05-galeria-videos-lista")
        tap("Music"); capture("ui-06-galeria-musica")
        tap("Documents"); capture("ui-06b-galeria-documentos")
        tap("Photos"); capture("ui-07-galeria-fotos-de-novo")
        tap("Home"); tapDesc("Settings"); capture("ui-08-definicoes")
    }

    private fun tapDesc(desc: String) {
        runCatching {
            compose.onAllNodesWithContentDescription(desc).onFirst().performClick()
        }.onFailure { android.util.Log.w("TeldraTour", "sem «$desc»: ${it.message}") }
        Thread.sleep(2500)
    }

    private fun tap(text: String) {
        runCatching {
            compose.onAllNodesWithText(text, substring = false).onFirst().performClick()
        }.onFailure { android.util.Log.w("TeldraTour", "sem «$text»: ${it.message}") }
        Thread.sleep(2500)
    }

    private fun entity(id: String, name: String, f: File, mime: String, cat: FileCategory, folder: String, date: Long) = FileEntity(
        id = id, folderId = folder, name = name, sizeBytes = f.length(), mimeType = mime, category = cat,
        localPath = f.absolutePath, contentHash = null, chatId = null, messageId = null,
        remoteFileId = null, remoteUniqueId = null, backupState = BackupState.NONE,
        durationMs = null, createdAt = date, modifiedAt = date, addedAt = date,
    )

    private fun image(f: File, color: Int, label: String) {
        val bmp = Bitmap.createBitmap(480, 360, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(color)
        c.drawText(label, 40f, 200f, Paint().apply { this.color = Color.WHITE; textSize = 64f; isAntiAlias = true })
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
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
}
