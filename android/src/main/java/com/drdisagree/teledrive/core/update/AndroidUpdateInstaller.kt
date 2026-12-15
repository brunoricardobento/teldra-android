package com.drdisagree.teledrive.core.update

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.drdisagree.teledrive.core.common.SafeLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/**
 * Teldra: «Atualizar agora» no Android, como o Teldra PC: descarrega o APK da release para a
 * cache (updates/), confere o tamanho e o SHA-256 do GitHub e abre o instalador do Android.
 * As descargas antigas são apagadas. O Android pede, na primeira vez, para autorizar o Teldra
 * a instalar apps.
 */
class AndroidUpdateInstaller(private val context: Context) : UpdateInstaller {

    override suspend fun install(release: AppRelease, onProgress: (Float) -> Unit): Boolean =
        withContext(Dispatchers.IO) {
            val url = release.apkUrl ?: return@withContext false
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val apk = File(dir, "Teldra-${release.version}.apk")
            val ok = runCatching { download(url, apk, release, onProgress) }
                .onFailure { SafeLog.w(TAG, "Update download failed", it) }
                .getOrDefault(false)
            if (!ok) {
                apk.delete()
                return@withContext false
            }
            withContext(Dispatchers.Main) {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
                val intent = Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(intent) }.isSuccess
            }
        }

    private suspend fun download(url: String, target: File, release: AppRelease, onProgress: (Float) -> Unit): Boolean {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Teldra")
        }
        if (c.responseCode !in 200..299) return false
        val total = release.apkSize.takeIf { it > 0 } ?: c.contentLengthLong
        val sha = MessageDigest.getInstance("SHA-256")
        var done = 0L
        c.inputStream.use { input ->
            target.outputStream().use { out ->
                val buf = ByteArray(256 * 1024)
                while (true) {
                    coroutineContext.ensureActive()
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    sha.update(buf, 0, n)
                    done += n
                    if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                }
            }
        }
        if (release.apkSize > 0 && done != release.apkSize) {
            SafeLog.w(TAG, "Update size mismatch: $done of ${release.apkSize}")
            return false
        }
        val hex = sha.digest().joinToString("") { "%02x".format(it) }
        if (release.apkSha256 != null && hex != release.apkSha256) {
            SafeLog.w(TAG, "Update SHA-256 mismatch")
            return false
        }
        return true
    }

    private companion object {
        const val TAG = "UpdateInstaller"
    }
}
