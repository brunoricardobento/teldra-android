package com.drdisagree.teledrive.presentation.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import com.drdisagree.teledrive.core.music.MusicController
import com.drdisagree.teledrive.core.music.MusicLibraryRepository
import com.drdisagree.teledrive.core.music.MusicLibraryState
import com.drdisagree.teledrive.core.music.MusicTrack
import com.drdisagree.teledrive.core.music.PlaylistFile
import com.drdisagree.teledrive.core.music.subtitle
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

private enum class LibTab(val label: String) { SONGS("Músicas"), ARTISTS("Artistas"), ALBUMS("Álbuns"), FOLDERS("Pastas"), PLAYLISTS("Listas"), RECENT("Recentes") }

/** Uma lista aberta dentro da biblioteca (artista, álbum, pasta, lista .m3u8). */
private data class OpenList(val title: String, val subtitle: String, val tracks: List<MusicTrack>)

/**
 * Separador Música: todas as músicas do disco, por artista, álbum, pasta e
 * listas .m3u8, mais as ouvidas recentemente e as mais tocadas.
 * Artista e álbum vêm das etiquetas que o leitor já leu de cada música; as que
 * ainda nunca tocaram aparecem pelo nome do ficheiro e pela pasta.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun MusicLibraryScreen() {
    val repo = koinInject<MusicLibraryRepository>()
    val music = koinInject<MusicController>()
    val state by remember { repo.observe() }.collectAsStateWithLifecycle(initialValue = MusicLibraryState())
    var tab by remember { mutableStateOf(LibTab.SONGS) }
    var open by remember { mutableStateOf<OpenList?>(null) }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    open?.let { list ->
        BackHandler { open = null }
        TrackListPage(list.title, list.subtitle, list.tracks, music, onBack = { open = null })
        return
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Música", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            IconButton(onClick = { searching = !searching; if (!searching) query = "" }) { Icon(Icons.Filled.Search, contentDescription = "Pesquisar") }
        }
        if (searching) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Título, artista ou álbum") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        val all = state.library.tracks
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { music.playTracks(all, null, shuffle = false); music.setExpanded(true) }, enabled = all.isNotEmpty()) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null); Text(" Tocar tudo")
            }
            FilledTonalButton(onClick = { music.playTracks(all, all.randomOrNull()?.id, shuffle = true); music.setExpanded(true) }, enabled = all.isNotEmpty()) {
                Icon(Icons.Filled.Shuffle, contentDescription = null); Text(" Aleatório")
            }
        }
        if (!searching) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LibTab.entries.forEach { t -> FilterChip(selected = tab == t, onClick = { tab = t }, label = { Text(t.label) }) }
            }
        }

        when {
            state.loading -> Message("A ler o índice…")
            all.isEmpty() -> Message("Ainda não há música neste disco.\nEnvia ficheiros de áudio (MP3, FLAC, M4A, OGG…) e aparecem aqui.")
            searching -> TrackList(state.library.search(query), music)
            tab == LibTab.SONGS -> TrackList(all, music)
            tab == LibTab.ARTISTS -> GroupList(
                state.library.artists.map { a -> Triple(a.name, "${a.albums.size} álbuns · ${a.trackCount} músicas", a.albums.flatMap { it.tracks }) },
                Icons.Filled.Person,
                note = "Artistas e álbuns aparecem à medida que as músicas tocam (o Teldra lê as etiquetas de cada ficheiro quando o abre).",
            ) { open = OpenList(it.first, it.second, it.third) }
            tab == LibTab.ALBUMS -> GroupList(
                state.library.albums.map { a -> Triple(a.title, listOfNotNull(a.artist, a.year?.toString()).joinToString(" · ").ifEmpty { "${a.tracks.size} músicas" }, a.tracks) },
                Icons.Filled.Album,
            ) { open = OpenList(it.first, it.second, it.third) }
            tab == LibTab.FOLDERS -> GroupList(
                state.folders.map { (path, tracks) -> Triple(path.substringAfterLast('/').ifEmpty { "Raiz" }, "$path · ${tracks.size} músicas", tracks) },
                Icons.Filled.Folder,
            ) { open = OpenList(it.first, it.second, it.third) }
            tab == LibTab.PLAYLISTS -> PlaylistList(state.playlists) { pl ->
                scope.launch {
                    val tracks = repo.open(pl, all)
                    open = OpenList(pl.title, "${tracks.size} músicas · ${pl.path}", tracks)
                }
            }
            tab == LibTab.RECENT -> LazyColumn(Modifier.fillMaxSize()) {
                if (state.recent.isNotEmpty()) {
                    item { SectionTitle("Ouvidas recentemente") }
                    items(state.recent, key = { "r" + it.id }) { t -> TrackItem(t, state.recent, music) }
                }
                if (state.mostPlayed.isNotEmpty()) {
                    item { SectionTitle("Mais tocadas") }
                    items(state.mostPlayed, key = { "m" + it.id }) { t -> TrackItem(t, state.mostPlayed, music) }
                }
                if (state.recent.isEmpty()) item { Message("Ainda não ouviste nada.") }
            }
        }
    }
}

@Composable
private fun Message(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp))
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun TrackList(tracks: List<MusicTrack>, music: MusicController) {
    LazyColumn(Modifier.fillMaxSize()) {
        items(tracks, key = { it.id }) { t -> TrackItem(t, tracks, music) }
    }
}

/** Uma música: toque para tocar a lista a partir dela; menu com «Tocar a seguir» e «Adicionar à fila». */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun TrackItem(track: MusicTrack, list: List<MusicTrack>, music: MusicController) {
    var menu by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { music.playTracks(list, track.id); music.setExpanded(true) }
            .padding(start = 20.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
    ) {
        Cover(null, track.id, size = 44.dp, corner = 6.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = track.subtitle().ifEmpty { track.folder.substringAfterLast('/') }
            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Mais") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Tocar a seguir") }, onClick = { music.playNext(listOf(track)); menu = false })
                DropdownMenuItem(text = { Text("Adicionar à fila") }, onClick = { music.addToQueue(listOf(track)); menu = false })
            }
        }
    }
}

@Composable
private fun GroupList(
    groups: List<Triple<String, String, List<MusicTrack>>>,
    icon: ImageVector,
    note: String? = null,
    onOpen: (Triple<String, String, List<MusicTrack>>) -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize()) {
        note?.let { item { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) } }
        items(groups, key = { it.first + "|" + it.second }) { g ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clickable { onOpen(g) }.padding(horizontal = 20.dp, vertical = 10.dp),
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(g.first, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(g.second, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun PlaylistList(playlists: List<PlaylistFile>, onOpen: (PlaylistFile) -> Unit) {
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Text(
                "Listas .m3u8 guardadas no disco (as mesmas no PC). Para criar uma, abre a fila no ecrã «A tocar» e carrega em «Guardar como lista».",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
        items(playlists, key = { it.file.id }) { pl ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clickable { onOpen(pl) }.padding(horizontal = 20.dp, vertical = 10.dp),
            ) {
                Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(pl.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(pl.path, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun TrackListPage(title: String, subtitle: String, tracks: List<MusicTrack>, music: MusicController, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(4.dp)) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar") }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { music.playTracks(tracks, null, shuffle = false); music.setExpanded(true) }, enabled = tracks.isNotEmpty()) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null); Text(" Tocar")
            }
            FilledTonalButton(onClick = { music.playTracks(tracks, tracks.randomOrNull()?.id, shuffle = true); music.setExpanded(true) }, enabled = tracks.isNotEmpty()) {
                Icon(Icons.Filled.Shuffle, contentDescription = null); Text(" Aleatório")
            }
            FilledTonalButton(onClick = { music.addToQueue(tracks) }, enabled = tracks.isNotEmpty()) { Text("Pôr na fila") }
        }
        if (tracks.isEmpty()) Message("Nenhuma das músicas desta lista está no disco.")
        else TrackList(tracks, music)
    }
}
