package com.drdisagree.teledrive.presentation.preview

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import com.drdisagree.teledrive.core.music.MusicController
import org.koin.compose.koinInject

private const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

/**
 * Para um ecrã de vídeo com o botão de transmitir:
 * - no Android 17+ pede o acesso à rede local (sem ele a TV não consegue ir buscar o
 *   vídeo ao telemóvel);
 * - avisa o leitor de música, que larga o Chromecast enquanto o vídeo está aberto
 *   (senão mandava a música parada para a TV: ecrã preto com o símbolo do Cast).
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun VideoCastScreenEffect() {
    val context = LocalContext.current
    val music = koinInject<MusicController>()
    DisposableEffect(Unit) {
        music.videoCastScreen(true)
        onDispose { music.videoCastScreen(false) }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        CastLog.i(context, "acesso à rede local: ${if (granted) "dado" else "recusado"}")
    }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 37 &&
            ContextCompat.checkSelfPermission(context, LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED
        ) {
            ask.launch(LOCAL_NETWORK)
        }
    }
}

fun hasLocalNetworkAccess(context: Context): Boolean =
    Build.VERSION.SDK_INT < 37 ||
        ContextCompat.checkSelfPermission(context, LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

/** Registo do Cast (logcat «TeldraCast») e, quando é um problema, um aviso no ecrã. */
object CastLog {
    private val lines = ArrayDeque<String>()

    /** The last lines, without addresses, to paste in a report. */
    fun copy(context: Context) {
        val text = synchronized(lines) { lines.joinToString("\n") }
        context.getSystemService(android.content.ClipboardManager::class.java)
            ?.setPrimaryClip(android.content.ClipData.newPlainText("Teldra", text))
    }

    fun i(context: Context, msg: String, toast: Boolean = false) {
        synchronized(lines) {
            val time = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date())
            lines.addLast("$time " + msg.replace(Regex("https?://\\S+"), "(url)"))
            while (lines.size > 200) lines.removeFirst()
        }
        Log.i("TeldraCast", msg)
        if (toast) ContextCompat.getMainExecutor(context).execute {
            Toast.makeText(context.applicationContext, msg, Toast.LENGTH_LONG).show()
        }
    }
}

/** O Chromecast (sobretudo o v2) não descodifica estes formatos: a imagem não aparece. Vão pelo VLC, que converte. */
fun needsConversionForCast(name: String?): Boolean =
    name?.substringAfterLast('.', "")?.lowercase() in setOf(
        "avi", "divx", "xvid", "wmv", "asf", "flv", "mpg", "mpeg", "vob", "rm", "rmvb", "3gp", "ts", "m2ts", "mts", "ogv",
    )
