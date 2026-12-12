package com.drdisagree.teledrive.presentation.music

import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.RowScope
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Color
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
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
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
import androidx.annotation.StringRes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.drdisagree.teledrive.R
import androidx.compose.foundation.lazy.rememberLazyListState
import com.drdisagree.teledrive.presentation.components.FastScroller

private enum class LibTab(@StringRes val label: Int) {
    SONGS(R.string.music_tab_songs), ARTISTS(R.string.music_tab_artists), ALBUMS(R.string.music_tab_albums),
    PLAYLISTS(R.string.music_tab_playlists), RECENT(R.string.music_tab_recent),
}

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
fun MusicLibraryScreen(embedded: Boolean = false) {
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

    // Dentro da Galeria (separador Música) o título e os discos já estão em cima.
    Column(
        Modifier
            .fillMaxSize()
            .then(if (embedded) Modifier else Modifier.statusBarsPadding())
            .padding(bottom = com.drdisagree.teledrive.presentation.navigation.LocalBottomBarInset.current)
            .navigationBarsPadding()
    ) {
        if (!embedded) Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(musicString(R.string.music_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            IconButton(onClick = { searching = !searching; if (!searching) query = "" }) { Icon(Icons.Filled.Search, contentDescription = musicString(R.string.music_search)) }
        }
        if (searching) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(musicString(R.string.music_search_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        val all = sortedTracks(state.library.tracks)
        val rebuild = com.drdisagree.teledrive.presentation.components.rememberRebuildingIndex()
        val songsFmt = musicResources()
        LibraryActions(all, music, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        // Pedido do Bruno: o separador «Pastas» passou a ser o ícone 📁 da Galeria (modo «Por pastas»).
        val folderModes by com.drdisagree.teledrive.presentation.gallery.GalleryFolderMode.enabled.collectAsStateWithLifecycle()
        val byFolder = embedded && folderModes[com.drdisagree.teledrive.presentation.gallery.GalleryTab.MUSIC] == true
        if (!searching && !byFolder) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LibTab.entries.forEach { t -> FilterChip(selected = tab == t, onClick = { tab = t }, label = { Text(musicString(t.label)) }) }
            }
        }

        when {
            state.loading -> Message(musicString(R.string.music_loading))
            all.isEmpty() && rebuild.first -> com.drdisagree.teledrive.presentation.components.RebuildingIndexCard(
                rebuild.second, Modifier.padding(16.dp)
            )
            all.isEmpty() -> Message(musicString(R.string.music_empty))
            searching -> TrackList(sortedTracks(state.library.search(query)), music)
            byFolder -> MusicFolderBrowser(state.folders, music)
            tab == LibTab.SONGS -> TrackList(all, music)
            tab == LibTab.ARTISTS -> GroupList(
                state.library.artists.map { a -> Triple(a.name, songsFmt.getString(R.string.music_artist_summary, a.albums.size, a.trackCount), a.albums.flatMap { it.tracks }) },
                Icons.Filled.Person,
                note = musicString(R.string.music_artists_note),
            ) { open = OpenList(it.first, it.second, it.third) }
            tab == LibTab.ALBUMS -> GroupList(
                state.library.albums.map { a -> Triple(a.title, listOfNotNull(a.artist, a.year?.toString()).joinToString(" · ").ifEmpty { songsFmt.getString(R.string.music_songs_count, a.tracks.size) }, a.tracks) },
                Icons.Filled.Album,
            ) { open = OpenList(it.first, it.second, it.third) }
            tab == LibTab.PLAYLISTS -> PlaylistList(state.playlists) { pl ->
                scope.launch {
                    val tracks = repo.open(pl, all)
                    open = OpenList(pl.title, songsFmt.getString(R.string.music_songs_count, tracks.size) + " · " + pl.path, tracks)
                }
            }
            tab == LibTab.RECENT -> LazyColumn(Modifier.fillMaxSize()) {
                if (state.recent.isNotEmpty()) {
                    item { SectionTitle(musicString(R.string.music_recently_played)) }
                    items(state.recent, key = { "r" + it.id }) { t -> TrackItem(t, state.recent, music) }
                }
                if (state.mostPlayed.isNotEmpty()) {
                    item { SectionTitle(musicString(R.string.music_most_played)) }
                    items(state.mostPlayed, key = { "m" + it.id }) { t -> TrackItem(t, state.mostPlayed, music) }
                }
                if (state.recent.isEmpty()) item { Message(musicString(R.string.music_nothing_played)) }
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
    val listState = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            items(tracks, key = { it.id }) { t -> TrackItem(t, tracks, music) }
        }
        // Barra lateral: aparece ao deslizar e pode-se arrastar para ir logo ao fim.
        FastScroller(
            state = listState,
            modifier = Modifier.align(Alignment.TopEnd).padding(vertical = 8.dp),
            label = { i -> tracks.getOrNull(i)?.title?.firstOrNull()?.uppercaseChar()?.toString() },
        )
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
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = musicString(R.string.music_more)) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(musicString(R.string.music_play_next)) }, onClick = { music.playNext(listOf(track)); menu = false })
                DropdownMenuItem(text = { Text(musicString(R.string.music_add_to_queue)) }, onClick = { music.addToQueue(listOf(track)); menu = false })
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
    val listState = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize(), state = listState) {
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
    FastScroller(
        state = listState,
        modifier = Modifier.align(Alignment.TopEnd).padding(vertical = 8.dp),
        label = { i -> groups.getOrNull(i - (if (note != null) 1 else 0))?.first?.firstOrNull()?.uppercaseChar()?.toString() },
    )
    }
}

@Composable
private fun PlaylistList(playlists: List<PlaylistFile>, onOpen: (PlaylistFile) -> Unit) {
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Text(
                musicString(R.string.music_playlists_note),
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
                    Text(shortMusicPath(pl.path), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = musicString(R.string.music_back)) }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        LibraryActions(tracks, music, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        if (tracks.isEmpty()) Message(musicString(R.string.music_playlist_missing))
        else TrackList(tracks, music)
    }
}


/**
 * Tocar, Aleatório e Pôr na fila: três botões iguais (o mesmo formato e a mesma largura,
 * com ícone e nome), que cabem sempre no ecrã (pedido do Bruno).
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun LibraryActions(tracks: List<MusicTrack>, music: MusicController, modifier: Modifier = Modifier) {
    val enabled = tracks.isNotEmpty()
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LibraryAction(Icons.Filled.PlayArrow, musicString(R.string.music_play), TeldraButtonKind.PLAY, enabled) {
            music.playTracks(tracks, null, shuffle = false); music.setExpanded(true)
        }
        LibraryAction(Icons.Filled.Shuffle, musicString(R.string.music_shuffle), TeldraButtonKind.NORMAL, enabled) {
            music.playTracks(tracks, tracks.randomOrNull()?.id, shuffle = true); music.setExpanded(true)
        }
        LibraryAction(Icons.AutoMirrored.Filled.QueueMusic, musicString(R.string.music_queue_all), TeldraButtonKind.NORMAL, enabled) {
            music.addToQueue(tracks)
        }
    }
}

@Composable
private fun RowScope.LibraryAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, kind: TeldraButtonKind, enabled: Boolean, onClick: () -> Unit) {
    TeldraButton(onClick = onClick, kind = kind, enabled = enabled, modifier = Modifier.weight(1f)) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
    }
}

/** Caminho com o meio encurtado («Música › … › Álbum»), como nas outras apps. */
internal fun shortMusicPath(path: String): String {
    val parts = path.trim('/').split('/').filter { it.isNotEmpty() }
    return if (parts.size <= 2) parts.joinToString(" › ") else parts.first() + " › … › " + parts.last()
}

/** Ordem das músicas (botão «Ordenar» no topo da Galeria). */
enum class MusicSortField(@androidx.annotation.StringRes val label: Int) {
    TITLE(R.string.music_sort_title), ARTIST(R.string.music_sort_artist),
    ALBUM(R.string.music_sort_album), DURATION(R.string.music_sort_duration),
}

object MusicSortState {
    var field by mutableStateOf(MusicSortField.TITLE)
    var descending by mutableStateOf(false)
}

@Composable
private fun sortedTracks(tracks: List<MusicTrack>): List<MusicTrack> {
    val field = MusicSortState.field
    val descending = MusicSortState.descending
    return remember(tracks, field, descending) {
        val sorted = when (field) {
            MusicSortField.TITLE -> tracks.sortedBy { it.title.lowercase() }
            MusicSortField.ARTIST -> tracks.sortedWith(compareBy({ it.artist.orEmpty().lowercase() }, { it.title.lowercase() }))
            MusicSortField.ALBUM -> tracks.sortedWith(compareBy({ it.album.orEmpty().lowercase() }, { it.discNumber ?: 0 }, { it.trackNumber ?: 0 }))
            MusicSortField.DURATION -> tracks.sortedBy { it.durationMs ?: 0L }
        }
        if (descending) sorted.reversed() else sorted
    }
}

/** Botão «Ordenar» do separador Música: tocar no mesmo campo troca a ordem. */
@Composable
fun MusicSortButton() {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = musicString(R.string.music_sort))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            MusicSortField.entries.forEach { f ->
                val selected = MusicSortState.field == f
                DropdownMenuItem(
                    text = { Text(musicString(f.label)) },
                    trailingIcon = if (selected) ({
                        Icon(
                            if (MusicSortState.descending) Icons.Filled.ArrowDownward else Icons.Filled.ArrowUpward,
                            contentDescription = null,
                        )
                    }) else null,
                    onClick = {
                        if (selected) MusicSortState.descending = !MusicSortState.descending
                        else { MusicSortState.field = f; MusicSortState.descending = false }
                        open = false
                    },
                )
            }
        }
    }
}


/**
 * Modo «Por pastas» na Música: só as pastas com música (nelas ou nas de dentro), a linha do
 * caminho em cima (tocar numa parte volta a ela) e as músicas da pasta aberta.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun MusicFolderBrowser(folders: List<Pair<String, List<MusicTrack>>>, music: MusicController) {
    val pathState = com.drdisagree.teledrive.presentation.gallery.GalleryFolderMode.musicPath
    val current by pathState.collectAsStateWithLifecycle()
    val norm = folders.map { (p, t) -> p.trimEnd('/') to t }
    val here = norm.filter { it.first == current }.flatMap { it.second }.let { sortedTracks(it) }
    val subs = norm.filter { it.first.startsWith("$current/") }
        .groupBy { it.first.removePrefix("$current/").substringBefore('/') }
        .map { (name, list) -> name to list.sumOf { it.second.size } }
        .sortedBy { it.first.lowercase() }
    val accent = Color(0xFF3B9EFF)
    BackHandler(enabled = current.isNotEmpty()) { pathState.value = current.substringBeforeLast('/', "") }
    Column(Modifier.fillMaxSize()) {
        val segments = current.split('/').filter { it.isNotEmpty() }
        val parts: List<Pair<String, String>> = listOf("" to "📁") + segments.mapIndexed { i, name -> ("/" + segments.take(i + 1).joinToString("/")) to name }
        val shown: List<Pair<String, String>?> = if (parts.size <= 4) parts else listOf(parts[0], null) + parts.takeLast(2)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            shown.forEachIndexed { i, part ->
                if (i > 0) Text(" › ", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                if (part == null) Text("…", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                else {
                    val last = i == shown.lastIndex
                    Text(
                        part.second, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                        color = if (last) MaterialTheme.colorScheme.onSurface else accent,
                        modifier = (if (last) Modifier else Modifier.clickable { pathState.value = part.first }).padding(vertical = 4.dp, horizontal = 2.dp),
                    )
                }
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(subs, key = { "f" + it.first }) { (name, count) ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable { pathState.value = "$current/$name" }.padding(horizontal = 20.dp, vertical = 12.dp),
                ) {
                    Icon(Icons.Filled.Folder, contentDescription = null, tint = accent)
                    Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, modifier = Modifier.weight(1f).padding(start = 16.dp))
                    Text(count.toString(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(here, key = { it.id }) { t -> TrackItem(t, here, music) }
        }
    }
}
