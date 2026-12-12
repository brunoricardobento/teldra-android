package com.drdisagree.teledrive.core.crash

import android.content.Context
import android.os.Build
import android.os.Process
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Relatório de erro (pedido do Bruno, 12/12): quando a app cai, guarda o erro e o
 * registo recente da própria app (logcat só deste processo) num ficheiro. Na abertura
 * seguinte aparece uma caixa para partilhar ou copiar o relatório.
 */
object CrashReporter {

    private const val FILE = "teldra-erro.txt"

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { write(app, thread, error) }
            previous?.uncaughtException(thread, error)
        }
    }

    /** O relatório por ver (null se a app não caiu desde a última vez). */
    fun pending(context: Context): String? =
        File(context.filesDir, FILE).takeIf { it.exists() }?.let { runCatching { it.readText() }.getOrNull() }

    /** Visto: sai da lista (fica uma cópia como «teldra-erro-anterior.txt»). */
    fun dismiss(context: Context) {
        val f = File(context.filesDir, FILE)
        runCatching { f.copyTo(File(context.filesDir, "teldra-erro-anterior.txt"), overwrite = true) }
        f.delete()
    }

    private fun write(context: Context, thread: Thread, error: Throwable) {
        val stack = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
        val version = runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            "${info.versionName} (${if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()})"
        }.getOrDefault("?")
        val text = buildString {
            appendLine("Teldra $version")
            appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date()))
            appendLine("Fio: ${thread.name}")
            appendLine()
            append(stack)
            appendLine()
            appendLine("--- registo da app ---")
            append(ownLogcat())
        }
        File(context.filesDir, FILE).writeText(text)
    }

    /** As últimas linhas do logcat deste processo (cada app pode ler o seu, sem permissões). */
    private fun ownLogcat(): String {
        var out = ""
        val reader = Thread {
            out = runCatching {
                val p = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-v", "time", "-t", "400", "--pid=${Process.myPid()}"))
                p.inputStream.bufferedReader().use { it.readText() }
            }.getOrElse { "(sem registo: ${it.message})" }
        }
        reader.isDaemon = true
        reader.start()
        reader.join(2_500)
        return out.ifEmpty { "(registo vazio)" }
    }
}
