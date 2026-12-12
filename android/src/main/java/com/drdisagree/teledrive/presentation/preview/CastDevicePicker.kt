package com.drdisagree.teledrive.presentation.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.drdisagree.teledrive.R
import com.drdisagree.teledrive.presentation.music.TeldraColors
import com.drdisagree.teledrive.presentation.music.musicString
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import kotlinx.coroutines.delay

/**
 * Seletor de aparelhos do Teldra (pedido do Bruno): o seletor do sistema ficava no ecrã
 * depois de o vídeo já estar na TV. Este fecha sozinho logo que a ligação começa.
 * Se não encontrar nada, deixa abrir o seletor do sistema.
 */
@Composable
fun CastDevicePicker(onDismiss: () -> Unit, videoOnly: Boolean = false) {
    val context = LocalContext.current
    val router = remember { runCatching { MediaRouter.getInstance(context) }.getOrNull() }
    val castContext = remember { runCatching { CastContext.getSharedInstance(context) }.getOrNull() }
    val selector = remember {
        castContext?.mergedSelector ?: MediaRouteSelector.EMPTY
    }
    var routes by remember { mutableStateOf<List<MediaRouter.RouteInfo>>(emptyList()) }
    var connecting by remember { mutableStateOf<String?>(null) }
    var searchedLong by remember { mutableStateOf(false) }

    fun refresh() {
        val r = router ?: return
        routes = r.routes.filter { !it.isDefault && !it.isBluetooth && it.isEnabled && it.matchesSelector(selector) }
            // Fotos e vídeos: sem os aparelhos só de som (Nest Mini, colunas).
            .filter { !videoOnly || hasScreen(it) }
            .sortedBy { it.name.toString().lowercase() }
    }

    DisposableEffect(router, selector) {
        val r = router ?: return@DisposableEffect onDispose { }
        val callback = object : MediaRouter.Callback() {
            override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
            override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
            override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        }
        if (!selector.isEmpty) r.addCallback(selector, callback, MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN)
        refresh()
        onDispose { r.removeCallback(callback) }
    }
    // Fecha logo que a TV fica ligada (ou se a ligação falhar, volta à lista).
    DisposableEffect(castContext) {
        val sm = castContext?.sessionManager ?: return@DisposableEffect onDispose { }
        val listener = object : SessionManagerListener<CastSession> {
            override fun onSessionStarted(s: CastSession, sessionId: String) = onDismiss()
            override fun onSessionResumed(s: CastSession, wasSuspended: Boolean) = onDismiss()
            override fun onSessionStartFailed(s: CastSession, error: Int) { connecting = null }
            override fun onSessionEnded(s: CastSession, error: Int) {}
            override fun onSessionSuspended(s: CastSession, reason: Int) {}
            override fun onSessionStarting(s: CastSession) {}
            override fun onSessionEnding(s: CastSession) {}
            override fun onSessionResuming(s: CastSession, sessionId: String) {}
            override fun onSessionResumeFailed(s: CastSession, error: Int) { connecting = null }
        }
        sm.addSessionManagerListener(listener, CastSession::class.java)
        onDispose { sm.removeSessionManagerListener(listener, CastSession::class.java) }
    }
    LaunchedEffect(Unit) { delay(8000); searchedLong = true }

    Dialog(onDismissRequest = onDismiss) {
        val shape = RoundedCornerShape(16.dp)
        Column(
            Modifier
                .fillMaxWidth()
                .background(TeldraColors.bg2, shape)
                .border(1.dp, TeldraColors.border, shape)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Cast, contentDescription = null, tint = TeldraColors.accent, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(10.dp))
                Text(musicString(R.string.cast_pick_title), color = TeldraColors.text, fontSize = 18.sp)
            }
            if (routes.isEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                    CircularProgressIndicator(color = TeldraColors.accent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(musicString(R.string.cast_searching), color = TeldraColors.muted, fontSize = 14.sp)
                }
            }
            for (route in routes) {
                val busy = connecting == route.id
                val rowShape = RoundedCornerShape(10.dp)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (busy) TeldraColors.accentSoft else TeldraColors.bg3, rowShape)
                        .border(1.dp, if (busy) TeldraColors.accent else TeldraColors.border, rowShape)
                        .clickable(enabled = connecting == null) {
                            connecting = route.id
                            runCatching { router?.selectRoute(route) }.onFailure { connecting = null }
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Icon(Icons.Filled.Tv, contentDescription = null, tint = TeldraColors.text, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(route.name.toString(), color = TeldraColors.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        route.description?.toString()?.takeIf { it.isNotBlank() }?.let {
                            Text(it, color = TeldraColors.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (busy) CircularProgressIndicator(color = TeldraColors.accent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                }
            }
            if (searchedLong && routes.isEmpty()) {
                // Recurso: o seletor do sistema (encontra os aparelhos por outros meios).
                Text(
                    musicString(R.string.cast_system_picker),
                    color = TeldraColors.accentText,
                    fontSize = 14.sp,
                    modifier = Modifier
                        .clickable {
                            onDismiss()
                            runCatching {
                                if (!androidx.mediarouter.app.SystemOutputSwitcherDialogController.showDialog(context)) {
                                    androidx.mediarouter.app.MediaRouteChooserDialog(context).apply { routeSelector = selector }.show()
                                }
                            }
                        }
                        .padding(vertical = 6.dp)
                )
            }
            Text(
                musicString(R.string.music_cancel),
                color = TeldraColors.muted,
                fontSize = 14.sp,
                modifier = Modifier
                    .align(Alignment.End)
                    .clickable { onDismiss() }
                    .padding(6.dp)
            )
        }
    }
}

/** O aparelho tem ecrã (os só de som, como o Nest Mini, não). Sem informação, conta como tendo. */
private fun hasScreen(route: MediaRouter.RouteInfo): Boolean {
    val device = runCatching { com.google.android.gms.cast.CastDevice.getFromBundle(route.extras) }.getOrNull()
    if (device != null) return device.hasCapability(com.google.android.gms.cast.CastDevice.CAPABILITY_VIDEO_OUT)
    return route.deviceType != MediaRouter.RouteInfo.DEVICE_TYPE_SPEAKER
}
