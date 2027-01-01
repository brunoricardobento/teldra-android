package com.drdisagree.teledrive.presentation.gdrive

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderShared
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.util.UnstableApi
import com.drdisagree.teledrive.R
import com.drdisagree.teledrive.core.gdrive.GDriveApi
import com.drdisagree.teledrive.core.gdrive.GDriveAuth
import com.drdisagree.teledrive.core.gdrive.GDriveDocumentsProvider
import com.drdisagree.teledrive.core.gdrive.GDriveItem
import com.drdisagree.teledrive.core.music.MusicController
import com.drdisagree.teledrive.core.music.MusicTrack
import com.drdisagree.teledrive.presentation.components.FastScroller
import com.drdisagree.teledrive.presentation.music.ProvideMusicLanguage
import com.drdisagree.teledrive.presentation.music.musicString
import com.drdisagree.teledrive.presentation.preview.LocalVideoPlaylist
import com.drdisagree.teledrive.presentation.preview.VideoPlaylist
import com.drdisagree.teledrive.presentation.preview.VlcVideoPlayer
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.koinInject

private enum class DriveView { MINE, SHARED }

/**
 * Google Drive no Teldra Android: navegar nas pastas, procurar, tocar música no
 * leitor do Teldra, ver vídeos no VLC interno (com as legendas ao lado), ver
 * fotos e abrir/editar o resto noutras apps (a gravação volta ao Drive).
 */
@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveScreen(onBack: () -> Unit) = ProvideMusicLanguage {
    val auth = koinInject<GDriveAuth>()
    val account by auth.account.collectAsState()
    // Chave recusada: volta ao ecrã da credencial; «voltar» regressa à lista.
    var changingKey by remember { mutableStateOf(false) }
    LaunchedEffect(account.signedIn, account.refused) { if (account.signedIn && account.refused == null) changingKey = false }
    BackHandler(enabled = changingKey) { changingKey = false }
    when {
        // Um só DriveSetup: guardar a chave nova apaga a sessão antiga, e o login em curso não pode ser interrompido.
        !account.hasCredential || !account.signedIn || changingKey ->
            DriveSetup(account, auth, onBack = { if (changingKey) changingKey = false else onBack() })
        account.paused -> DrivePaused(auth, onBack)
        else -> DriveBrowser(auth, onChangeKey = { changingKey = true }, onBack = onBack)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DrivePaused(auth: GDriveAuth, onBack: () -> Unit) {
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Google Drive") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, musicString(R.string.music_back)) } },
        )
    }) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(musicString(R.string.drive_paused_text), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = { auth.setPaused(false) }) { Text(musicString(R.string.drive_resume)) }
        }
    }
}

/** A Google recusou a conta: diz porquê, em vez de mostrar a última lista como se estivesse ligado. */
@Composable
private fun DriveRefused(refused: String, auth: GDriveAuth, onChangeKey: () -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val color = MaterialTheme.colorScheme.onErrorContainer
        Text(musicString(R.string.drive_refused_title), color = color, style = MaterialTheme.typography.titleSmall)
        Text(
            musicString(if (refused == GDriveAuth.REFUSED_KEY) R.string.drive_refused_key else R.string.drive_refused_session) +
                " " + musicString(R.string.drive_refused_list),
            color = color, style = MaterialTheme.typography.bodySmall,
        )
        error?.let { Text(it, color = color, style = MaterialTheme.typography.bodySmall, maxLines = 4) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = !busy,
                onClick = {
                    if (refused == GDriveAuth.REFUSED_KEY) onChangeKey()
                    else {
                        busy = true; error = null
                        scope.launch { error = auth.signIn(); busy = false }
                    }
                },
            ) { Text(musicString(R.string.drive_reconnect)) }
            OutlinedButton(onClick = { auth.setPaused(true) }) { Text(musicString(R.string.drive_pause), color = color) }
        }
        if (busy) SigningIn(auth, color)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DriveSetup(account: GDriveAuth.Account, auth: GDriveAuth, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // A refused key is not offered again.
    val keyRefused = remember { account.refused == GDriveAuth.REFUSED_KEY }
    var clientId by remember { mutableStateOf(if (keyRefused) "" else account.clientId) }
    var secret by remember { mutableStateOf(if (keyRefused) "" else account.clientSecret) }
    var jsonText by remember { mutableStateOf("") }
    var manual by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val steps = musicString(R.string.drive_steps)
    val badJson = musicString(R.string.drive_json_invalid)
    val pickJson = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val credential = withContext(Dispatchers.IO) {
                runCatching {
                    // The credential file has less than 1 KB: never load a big file picked by mistake.
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val buffer = ByteArray(64 * 1024)
                        var size = 0
                        while (size < buffer.size) {
                            val n = input.read(buffer, size, buffer.size - size)
                            if (n < 0) break
                            size += n
                        }
                        GDriveAuth.credentialFromJson(String(buffer, 0, size))
                    }
                }.getOrNull()
            }
            if (credential == null) error = badJson
            else { clientId = credential.first; secret = credential.second; jsonText = ""; error = null }
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Google Drive") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, musicString(R.string.music_back)) } },
        )
    }) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(musicString(R.string.drive_intro), style = MaterialTheme.typography.bodyMedium)
            Text(steps, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    context.getSystemService(ClipboardManager::class.java)
                        ?.setPrimaryClip(ClipData.newPlainText("Teldra", steps))
                }) { Text(musicString(R.string.drive_copy_steps)) }
                OutlinedButton(onClick = {
                    open(context, Uri.parse("https://console.cloud.google.com/apis/credentials"))
                }) { Text(musicString(R.string.drive_open_console)) }
            }
            // Some file managers do not know the .json type, so every file can be picked.
            OutlinedButton(enabled = !busy, onClick = { runCatching { pickJson.launch(arrayOf("*/*")) } }, modifier = Modifier.fillMaxWidth()) {
                Text(musicString(R.string.drive_import_json))
            }
            OutlinedTextField(
                jsonText,
                { text ->
                    jsonText = text
                    error = null
                    GDriveAuth.credentialFromJson(text)?.let { (id, key) -> clientId = id; secret = key }
                },
                enabled = !busy,
                label = { Text(musicString(R.string.drive_paste_json)) },
                isError = jsonText.isNotBlank() && GDriveAuth.credentialFromJson(jsonText) == null,
                supportingText = if (jsonText.isNotBlank() && GDriveAuth.credentialFromJson(jsonText) == null) {
                    { Text(musicString(R.string.drive_json_incomplete)) }
                } else null,
                minLines = 3, maxLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(onClick = { manual = !manual }) { Text((if (manual) "▾ " else "▸ ") + musicString(R.string.drive_enter_manually)) }
            if (manual) {
                Text(musicString(R.string.drive_manual_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(clientId, { clientId = it }, enabled = !busy, label = { Text("Client ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(secret, { secret = it }, enabled = !busy, label = { Text("Client secret") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            } else if (clientId.isNotBlank() && secret.isNotBlank()) {
                Text(musicString(R.string.drive_key_ready), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Button(
                enabled = !busy && clientId.isNotBlank() && secret.isNotBlank(),
                onClick = {
                    busy = true; error = null
                    auth.setCredential(clientId, secret)
                    scope.launch {
                        error = auth.signIn()
                        busy = false
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                else Text(musicString(R.string.drive_sign_in))
            }
            if (busy) SigningIn(auth)
        }
    }
}

/** While the sign-in lasts: what is happening, and what is left to do in the browser. */
@Composable
private fun SigningIn(auth: GDriveAuth, color: Color = Color.Unspecified) {
    val awaitingBrowser by auth.awaitingBrowser.collectAsState()
    Text(musicString(R.string.drive_signing_in), color = color, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    if (awaitingBrowser) Text(musicString(R.string.drive_waiting_browser), color = color, style = MaterialTheme.typography.bodySmall)
}

private data class Crumb(val id: String, val name: String)

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DriveBrowser(auth: GDriveAuth, onChangeKey: () -> Unit, onBack: () -> Unit) {
    val api = koinInject<GDriveApi>()
    val music = koinInject<MusicController>()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val account by auth.account.collectAsState()

    val myDrive = musicString(R.string.drive_my_drive)
    var view by remember { mutableStateOf(DriveView.MINE) }
    val stack = remember { mutableStateListOf(Crumb("root", myDrive)) }
    var items by remember { mutableStateOf<List<GDriveItem>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var reload by remember { mutableStateOf(0) }
    var stale by remember { mutableStateOf(false) }
    var video by remember { mutableStateOf<Pair<GDriveItem, List<Pair<String, String>>>?>(null) }
    var image by remember { mutableStateOf<File?>(null) }
    var busy by remember { mutableStateOf(false) }

    val current = stack.last()
    LaunchedEffect(view, current.id, reload, if (searching) query else "", account.refreshToken) {
        error = null
        stale = false
        // Pasta já vista: mostra logo a última lista e atualiza por baixo (antes, cada pasta e cada
        // «voltar atrás» esperava pela Internet com o ecrã vazio).
        val plainFolder = !searching && !(view == DriveView.SHARED && stack.size == 1)
        items = if (plainFolder) api.cachedList(current.id) else null
        val result = withContext(Dispatchers.IO) {
            runCatching {
                when {
                    searching && query.length >= 2 -> api.search(query)
                    searching -> emptyList()
                    view == DriveView.SHARED && stack.size == 1 -> api.sharedWithMe()
                    else -> api.list(current.id)
                }
            }
        }
        result.onSuccess { items = it }.onFailure {
            // Com a última lista no ecrã, diz que não foi possível atualizá-la.
            if (items == null) error = it.message ?: it.toString() else stale = true
        }
    }

    BackHandler(enabled = searching || stack.size > 1) {
        if (searching) { searching = false; query = "" } else stack.removeAt(stack.lastIndex)
    }

    fun openItem(item: GDriveItem, siblings: List<GDriveItem>) {
        when {
            item.isFolder -> stack += Crumb(item.targetId, item.name)
            account.refused != null && !item.isGoogleDoc ->
                Toast.makeText(context, R.string.drive_refused_title, Toast.LENGTH_SHORT).show()
            item.isGoogleDoc -> item.webViewLink?.let { open(context, Uri.parse(it)) }
            MusicTrack.isAudio(item.name) -> {
                val tracks = siblings.filter { !it.isFolder && MusicTrack.isAudio(it.name) }.map { s ->
                    MusicTrack(id = GDriveApi.ID_PREFIX + s.targetId, path = "/Google Drive/${current.name}/${s.name}")
                }
                music.playTracks(tracks, GDriveApi.ID_PREFIX + item.targetId)
            }
            item.extension in VIDEO_EXT -> {
                val base = item.name.substringBeforeLast('.')
                val subs = siblings.filter {
                    it.extension in SUB_EXT && it.name.substringBeforeLast('.').let { n -> n == base || n.startsWith("$base.") }
                }.map { GDriveApi.ID_PREFIX + it.targetId to it.name }
                video = item to subs
            }
            item.extension in IMAGE_EXT -> {
                busy = true
                scope.launch {
                    val f = File(context.cacheDir, "gdrive/${item.targetId}/${item.name.replace('/', '_')}")
                    val ok = withContext(Dispatchers.IO) { runCatching { if (!f.exists()) api.download(item.targetId, f) }.isSuccess }
                    busy = false
                    if (ok) image = f else Toast.makeText(context, R.string.drive_open_failed, Toast.LENGTH_SHORT).show()
                }
            }
            else -> {
                val uri = GDriveDocumentsProvider.uriFor(context, item.targetId)
                val intent = Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, item.targetMime)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                try {
                    context.startActivity(Intent.createChooser(intent, item.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, R.string.drive_no_app, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = {
                if (searching) {
                    OutlinedTextField(
                        query, { query = it }, singleLine = true,
                        placeholder = { Text(musicString(R.string.drive_search_hint)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Column {
                        Text(current.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        account.email?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            },
            navigationIcon = {
                IconButton(onClick = {
                    when {
                        searching -> { searching = false; query = "" }
                        stack.size > 1 -> stack.removeAt(stack.lastIndex)
                        else -> onBack()
                    }
                }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, musicString(R.string.music_back)) }
            },
            actions = {
                if (!searching) {
                    IconButton(onClick = { searching = true }) { Icon(Icons.Filled.Search, musicString(R.string.music_search)) }
                    IconButton(onClick = { auth.signOut() }) { Icon(Icons.AutoMirrored.Filled.Logout, musicString(R.string.drive_sign_out)) }
                }
            },
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            val refused = account.refused
            if (refused != null) DriveRefused(refused, auth, onChangeKey)
            else if (stale) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(musicString(R.string.drive_error), Modifier.weight(1f), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { reload++ }) { Text(musicString(R.string.drive_retry)) }
            }
            if (!searching && stack.size == 1) {
                TabRow(selectedTabIndex = view.ordinal) {
                    Tab(view == DriveView.MINE, { view = DriveView.MINE }, text = { Text(myDrive) })
                    Tab(view == DriveView.SHARED, { view = DriveView.SHARED }, text = { Text(musicString(R.string.drive_shared)) })
                }
            }
            if (!searching && stack.size > 1) {
                Text(
                    stack.joinToString("  ›  ") { it.name },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
            Box(Modifier.fillMaxSize()) {
                val list = items
                when {
                    error != null -> Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(musicString(R.string.drive_error), style = MaterialTheme.typography.titleSmall)
                        Text(error.orEmpty(), style = MaterialTheme.typography.bodySmall, maxLines = 4)
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { reload++ }) { Text(musicString(R.string.drive_retry)) }
                    }
                    list == null -> Column(
                        Modifier.align(Alignment.Center).padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator()
                        Text(musicString(R.string.drive_loading), style = MaterialTheme.typography.bodySmall)
                    }
                    list.isEmpty() -> Text(
                        musicString(if (searching) R.string.drive_search_empty else R.string.drive_empty),
                        Modifier.align(Alignment.Center).padding(24.dp),
                    )
                    else -> {
                        val state = rememberLazyListState()
                        LazyColumn(Modifier.fillMaxSize(), state = state) {
                            items(list, key = { it.id }) { item ->
                                DriveRow(item) { openItem(item, list) }
                                HorizontalDivider(Modifier.padding(start = 64.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                            }
                        }
                        FastScroller(
                            state = state,
                            modifier = Modifier.align(Alignment.TopEnd).padding(vertical = 8.dp),
                            label = { i -> list.getOrNull(i)?.name?.firstOrNull()?.uppercaseChar()?.toString() },
                        )
                    }
                }
                if (busy) CircularProgressIndicator(Modifier.align(Alignment.Center))
            }
        }
    }

    video?.let { (item, subs) ->
        FullScreen(onDismiss = { video = null }) {
            // Stop, here and in the media card, closes the video as in the other players.
            val alone = remember {
                VideoPlaylist(position = 1, total = 1, hasPrevious = false, hasNext = false, previous = {}, next = {}, close = { video = null })
            }
            CompositionLocalProvider(LocalVideoPlaylist provides alone) {
                VlcVideoPlayer(
                    fileId = GDriveApi.ID_PREFIX + item.targetId,
                    isActivePage = true,
                    fileName = item.name,
                    subtitles = subs,
                )
            }
        }
    }
    image?.let { f ->
        FullScreen(onDismiss = { image = null }) {
            ZoomableAsyncImage(model = f, contentDescription = f.name, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun FullScreen(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            content()
            // Only the picture in the system's floating window.
            val inPip by koinInject<com.drdisagree.teledrive.core.media.PipController>().inPipMode.collectAsStateWithLifecycle()
            if (!inPip) IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopStart).padding(16.dp)) {
                Icon(Icons.Filled.Close, musicString(R.string.music_close), tint = Color.White)
            }
        }
    }
}

@Composable
private fun DriveRow(item: GDriveItem, onClick: () -> Unit) {
    val icon = when {
        item.isFolder && item.shortcutDetails != null -> Icons.Filled.FolderShared
        item.isFolder -> Icons.Filled.Folder
        item.isGoogleDoc -> Icons.Filled.Description
        MusicTrack.isAudio(item.name) -> Icons.Filled.MusicNote
        item.extension in VIDEO_EXT -> Icons.Filled.Movie
        item.extension in IMAGE_EXT -> Icons.Filled.Image
        else -> Icons.AutoMirrored.Filled.InsertDriveFile
    }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (item.isFolder) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(32.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (item.isFolder) FontWeight.Medium else FontWeight.Normal)
            val details = listOfNotNull(
                item.size?.let(::formatSize),
                item.modifiedTime?.take(10)?.split('-')?.reversed()?.joinToString("/"),
            ).joinToString(" · ")
            if (details.isNotEmpty()) Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun formatSize(b: Long): String = when {
    b < 1024 -> "$b B"
    b < 1024 * 1024 -> "%.0f KB".format(b / 1024.0)
    b < 1024L * 1024 * 1024 -> "%.1f MB".format(b / 1024.0 / 1024)
    else -> "%.2f GB".format(b / 1024.0 / 1024 / 1024)
}

private fun open(context: Context, uri: Uri) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

private val VIDEO_EXT = setOf("mp4", "mkv", "avi", "mov", "webm", "m4v", "ts", "m2ts", "wmv", "flv", "3gp", "mpg", "mpeg", "rmvb", "rm", "vob", "ogv")
private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "avif")
private val SUB_EXT = setOf("srt", "vtt", "ass", "ssa")
