package com.drdisagree.teledrive.core.update

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.drdisagree.teledrive.core.common.SafeLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/**
 * Teldra: atualizações no Android, como o Teldra PC: descarrega o APK da release para a cache
 * (updates/), confere o tamanho e o SHA-256 do GitHub e, só quando o utilizador carrega em
 * «Atualizar agora», abre o instalador do Android. As descargas de outras versões são apagadas.
 * O Android pede, na primeira vez, para autorizar o Teldra a instalar apps.
 */
class AndroidUpdateInstaller(private val context: Context) : UpdateInstaller {

    private val lock = Mutex()
    private val dir get() = File(context.cacheDir, "updates")
    private fun apkOf(release: AppRelease) = File(dir, "Teldra-${release.version}.apk")
    private fun okMarkOf(release: AppRelease) = File(dir, "Teldra-${release.version}.ok")

    override fun isReady(release: AppRelease): Boolean =
        apkOf(release).isFile && okMarkOf(release).isFile &&
            (release.apkSize <= 0 || apkOf(release).length() == release.apkSize)

    override suspend fun download(release: AppRelease, onProgress: (Float) -> Unit): Boolean =
        withContext(Dispatchers.IO) {
            lock.withLock {
                if (isReady(release)) return@withLock true
                val url = release.apkUrl ?: return@withLock false
                dir.mkdirs()
                dir.listFiles()?.forEach { it.delete() }
                val apk = apkOf(release)
                val ok = runCatching { fetch(url, apk, release, onProgress) }
                    .onFailure { SafeLog.w(TAG, "Update download failed", it) }
                    .getOrDefault(false)
                if (ok) okMarkOf(release).writeText(release.apkSha256.orEmpty()) else apk.delete()
                ok
            }
        }

    override suspend fun openInstaller(release: AppRelease): Boolean {
        if (!isReady(release)) return false
        return withContext(Dispatchers.Main) {
            runCatching {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkOf(release))
                val intent = Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            }.isSuccess
        }
    }

    private suspend fun fetch(url: String, target: File, release: AppRelease, onProgress: (Float) -> Unit): Boolean {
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
