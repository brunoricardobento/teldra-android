package com.drdisagree.teledrive.presentation.preview

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.drdisagree.teledrive.R
import com.drdisagree.teledrive.core.dlna.DlnaCast
import com.drdisagree.teledrive.presentation.music.musicString
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener

/**
 * Botão de transmitir do Teldra. Sem ligação, é o botão normal (escolher o aparelho).
 * Já ligado, abre um menu com «A transmitir para…» e «Parar a transmissão», para se
 * poder desligar a TV daqui (o seletor do sistema nem sempre tem essa opção).
 */
@Composable
/**
 * [videoOnly]: fotos e vídeos, sem os aparelhos só de som. [dlna]: também as TVs DLNA (só o leitor de vídeo).
 * [onMenuOpenChanged]: the device list and the menu live inside this button, so whoever hides
 * the button on a timer must wait while one of them is open, or it disappears with the button.
 */
fun TeldraCastButton(videoOnly: Boolean = false, dlna: Boolean = false, onMenuOpenChanged: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    val tv by DlnaCast.selected.collectAsState()
    val device = tv
    if (dlna && device != null) {
        ConnectedCastButton(device.name, videoOnly, dlna, onMenuOpenChanged) { DlnaCast.stop(context) }
        return
    }
    val castContext = remember { runCatching { CastContext.getSharedInstance(context) }.getOrNull() }
    if (castContext == null) {
        if (dlna) { PickCastButton(videoOnly, dlna = true, onMenuOpenChanged); return }
        androidx.media3.cast.MediaRouteButton()
        return
    }
    var session by remember {
        mutableStateOf(castContext.sessionManager.currentCastSession?.takeIf { it.isConnected })
    }
    DisposableEffect(castContext) {
        val listener = object : SessionManagerListener<CastSession> {
            override fun onSessionStarted(s: CastSession, sessionId: String) { session = s }
            override fun onSessionResumed(s: CastSession, wasSuspended: Boolean) { session = s }
            override fun onSessionEnded(s: CastSession, error: Int) { session = null }
            override fun onSessionSuspended(s: CastSession, reason: Int) { session = null }
            override fun onSessionStarting(s: CastSession) {}
            override fun onSessionStartFailed(s: CastSession, error: Int) {}
            override fun onSessionEnding(s: CastSession) {}
            override fun onSessionResuming(s: CastSession, sessionId: String) {}
            override fun onSessionResumeFailed(s: CastSession, error: Int) {}
        }
        castContext.sessionManager.addSessionManagerListener(listener, CastSession::class.java)
        onDispose { castContext.sessionManager.removeSessionManagerListener(listener, CastSession::class.java) }
    }
    val connected = session
    if (connected == null) {
        PickCastButton(videoOnly, dlna, onMenuOpenChanged)
        return
    }
    ConnectedCastButton(connected.castDevice?.friendlyName.orEmpty(), videoOnly, dlna, onMenuOpenChanged) { com.drdisagree.teledrive.core.music.CastRemote.endSession() }
}

/** Seletor do Teldra: fecha sozinho quando a TV liga (o do sistema ficava no ecrã). */
@Composable
private fun PickCastButton(videoOnly: Boolean, dlna: Boolean, onMenuOpenChanged: (Boolean) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    IconButton(onClick = { picking = true }) {
        Icon(Icons.Filled.Cast, contentDescription = musicString(R.string.cast_pick_title))
    }
    if (picking) {
        ReportMenuOpen(onMenuOpenChanged)
        CastDevicePicker(onDismiss = { picking = false }, videoOnly = videoOnly, dlna = dlna)
    }
}

@Composable
private fun ConnectedCastButton(device: String, videoOnly: Boolean, dlna: Boolean, onMenuOpenChanged: (Boolean) -> Unit, onStop: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    if (open || picking) ReportMenuOpen(onMenuOpenChanged)
    if (picking) CastDevicePicker(onDismiss = { picking = false }, videoOnly = videoOnly, dlna = dlna, current = device)
    Box {
        IconButton(onClick = { open = true }) {
            Icon(
                Icons.Filled.CastConnected,
                contentDescription = musicString(R.string.video_casting_to, device),
                tint = Color(0xFF3B9EFF),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(musicString(R.string.video_casting_to, device)) },
                leadingIcon = { Icon(Icons.Filled.CastConnected, contentDescription = null) },
                enabled = false,
                onClick = {},
            )
            DropdownMenuItem(
                text = { Text(musicString(R.string.cast_change_device)) },
                leadingIcon = { Icon(Icons.Filled.Cast, contentDescription = null) },
                onClick = { open = false; picking = true },
            )
            DropdownMenuItem(
                text = { Text(musicString(R.string.video_stop_casting)) },
                leadingIcon = { Icon(Icons.Filled.Close, contentDescription = null) },
                onClick = {
                    open = false
                    onStop()
                },
            )
        }
    }
}

/** Says "open" while it is on screen and "closed" when it leaves, whatever the reason. */
@Composable
private fun ReportMenuOpen(onMenuOpenChanged: (Boolean) -> Unit) {
    val report by rememberUpdatedState(onMenuOpenChanged)
    DisposableEffect(Unit) {
        report(true)
        onDispose { report(false) }
    }
}
