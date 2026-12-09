package com.drdisagree.teledrive.presentation.music

import androidx.compose.foundation.clickable
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import com.drdisagree.teledrive.core.music.LrcLyrics
import com.drdisagree.teledrive.core.music.LyricsLoader
import com.drdisagree.teledrive.core.music.MusicController
import com.drdisagree.teledrive.core.music.MusicLibraryRepository
import com.drdisagree.teledrive.core.music.MusicTrack
import com.drdisagree.teledrive.core.music.MusicUiState
import com.drdisagree.teledrive.core.music.ResumePositions
import com.drdisagree.teledrive.core.music.SleepTimer
import com.drdisagree.teledrive.core.music.subtitle
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.drdisagree.teledrive.R

// ------------------------------------------------------------------ fila

/**
 * Fila: «A tocar», «A seguir» (a fila do utilizador, com subir/descer/retirar) e
 * «A seguir de: lista» (toque para saltar; menu com «Tocar a seguir» e
 * «Nunca tocar no aleatório»).
 */
@OptIn(ExperimentalMaterial3Api::class)
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun QueueSheet(state: MusicUiState, music: MusicController, excluded: Set<String>, onDismiss: () -> Unit) {
    val repo = koinInject<MusicLibraryRepository>()
    val scope = rememberCoroutineScope()
    val context = musicResources()
    var saveDialog by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf<String?>(null) }
    if (saveDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { saveDialog = false },
            title = { Text(musicString(R.string.music_save_as_playlist)) },
            text = {
                Column {
                    Text(musicString(R.string.music_save_playlist_hint), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text(musicString(R.string.music_name)) })
                }
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    val all = listOfNotNull(state.current) + state.upNext + state.nextFromList
                    saveDialog = false
                    val n = name.trim()
                    scope.launch { saved = if (repo.save(n, all)) context.getString(R.string.music_playlist_saved, n) else context.getString(R.string.music_playlist_failed) }
                }) { Text(musicString(R.string.music_save)) }
            },
            dismissButton = { TextButton(onClick = { saveDialog = false }) { Text(musicString(R.string.music_cancel)) } },
        )
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = TeldraColors.bg2, contentColor = TeldraColors.text) {
        LazyColumn(Modifier.fillMaxWidth().navigationBarsPadding()) {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(saved ?: musicString(R.string.music_queue_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(start = 8.dp))
                    TextButton(onClick = { saveDialog = true }) { Text(musicString(R.string.music_save_as_playlist), color = TeldraColors.accentText) }
                }
            }
            state.current?.let { cur ->
                item { Header(musicString(R.string.music_now_playing)) }
                item { TrackRow(cur, highlighted = true) }
            }
            if (state.upNext.isNotEmpty()) {
                item { Header(musicString(R.string.music_up_next)) }
                itemsIndexed(state.upNext, key = { i, t -> "q$i-${t.id}" }) { i, t ->
                    TrackRow(t) {
                        if (!state.shuffle) {
                            IconButton(onClick = { music.moveInUpNext(i, i - 1) }, enabled = i > 0) {
                                Icon(Icons.Filled.KeyboardArrowUp, contentDescription = musicString(R.string.music_move_up))
                            }
                            IconButton(onClick = { music.moveInUpNext(i, i + 1) }, enabled = i < state.upNext.lastIndex) {
                                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = musicString(R.string.music_move_down))
                            }
                        }
                        IconButton(onClick = { music.removeFromUpNext(i) }) {
                            Icon(Icons.Filled.Close, contentDescription = musicString(R.string.music_remove_from_queue))
                        }
                    }
                }
            }
            if (state.nextFromList.isNotEmpty()) {
                item { Header(if (state.shuffle) musicString(R.string.music_next_shuffled) else musicString(R.string.music_next_from_list)) }
                itemsIndexed(state.nextFromList, key = { i, t -> "l$i-${t.id}" }) { i, t ->
                    val position = state.upNext.size + i
                    var menu by remember { mutableStateOf(false) }
                    TrackRow(t, dimmed = t.id in excluded, onClick = { music.jumpTo(position) }) {
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = musicString(R.string.music_more)) }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text(musicString(R.string.music_play_next)) }, onClick = { music.playNext(listOf(t)); menu = false })
                                DropdownMenuItem(text = { Text(musicString(R.string.music_add_to_queue)) }, onClick = { music.addToQueue(listOf(t)); menu = false })
                                val isExcluded = t.id in excluded
                                DropdownMenuItem(
                                    text = { Text(if (isExcluded) musicString(R.string.music_back_in_shuffle) else musicString(R.string.music_never_shuffle)) },
                                    onClick = { music.setExcludedFromShuffle(t.id, !isExcluded); menu = false },
                                )
                            }
                        }
                    }
                }
            }
            if (state.upNext.isEmpty() && state.nextFromList.isEmpty()) {
                item { Text(musicString(R.string.music_nothing_next), modifier = Modifier.padding(24.dp), color = TeldraColors.muted) }
            }
        }
    }
}

@Composable
private fun Header(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp))
}

@Composable
private fun TrackRow(
    track: MusicTrack,
    highlighted: Boolean = false,
    dimmed: Boolean = false,
    onClick: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
    ) {
        Cover(null, track.id, size = 40.dp, corner = 6.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            val color = when {
                highlighted -> TeldraColors.accentText
                dimmed -> TeldraColors.muted
                else -> TeldraColors.text
            }
            Text(track.title, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = track.subtitle()
            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = TeldraColors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
}

// ------------------------------------------------------------------ temporizador

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun SleepTimerSheet(current: SleepTimer, music: MusicController, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = TeldraColors.bg2, contentColor = TeldraColors.text) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding()) {
            Text(musicString(R.string.music_sleep_title), style = MaterialTheme.typography.titleMedium)
            val left = (current as? SleepTimer.At)?.let { ((it.stopAtMs - System.currentTimeMillis()) / 60_000).coerceAtLeast(0) }
            Text(
                when {
                    current == SleepTimer.EndOfTrack -> musicString(R.string.music_sleep_end_of_track)
                    left != null -> musicString(R.string.music_sleep_in, (left + 1).toInt())
                    else -> musicString(R.string.music_sleep_off)
                },
                style = MaterialTheme.typography.bodySmall,
                color = TeldraColors.muted,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SleepTimer.PRESETS_MIN.forEach { m ->
                    FilterChip(selected = false, onClick = { music.sleepInMinutes(m); onDismiss() }, label = { Text(musicString(R.string.music_minutes, m)) })
                }
                FilterChip(
                    selected = current == SleepTimer.EndOfTrack,
                    onClick = { music.setSleepTimer(SleepTimer.EndOfTrack); onDismiss() },
                    label = { Text(musicString(R.string.music_end_of_track)) },
                )
                if (current != SleepTimer.Off) {
                    FilterChip(selected = false, onClick = { music.setSleepTimer(SleepTimer.Off); onDismiss() }, label = { Text(musicString(R.string.music_turn_off)) })
                }
            }
            Spacer(Modifier.padding(8.dp))
        }
    }
}

// ------------------------------------------------------------------ velocidade

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun SpeedSheet(current: Float, music: MusicController, onPick: (Float) -> Unit, onDismiss: () -> Unit) {
    val settings by music.settings.collectAsState()
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = TeldraColors.bg2, contentColor = TeldraColors.text) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding()) {
            Text(musicString(R.string.music_speed), style = MaterialTheme.typography.titleMedium)
            Text(
                musicString(R.string.music_speed_hint),
                style = MaterialTheme.typography.bodySmall,
                color = TeldraColors.muted,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ResumePositions.SPEEDS.forEach { s ->
                    FilterChip(selected = s == current, onClick = { onPick(s) }, label = { Text("${s.toString().removeSuffix(".0").replace('.', ',')}×") })
                }
            }
            Spacer(Modifier.padding(8.dp))
            Text(musicString(R.string.music_crossfade), style = MaterialTheme.typography.titleMedium)
            Text(
                musicString(R.string.music_crossfade_hint),
                style = MaterialTheme.typography.bodySmall,
                color = TeldraColors.muted,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 2, 4, 6, 8, 12).forEach { sec ->
                    FilterChip(
                        selected = settings.crossfadeSec == sec,
                        onClick = { music.setCrossfade(sec) },
                        label = { Text(if (sec == 0) musicString(R.string.music_crossfade_off) else musicString(R.string.music_seconds, sec)) },
                    )
                }
            }
            FilterChip(
                selected = settings.gaplessAlbums,
                onClick = { music.setGaplessAlbums(!settings.gaplessAlbums) },
                label = { Text(musicString(R.string.music_gapless_albums)) },
            )
            Spacer(Modifier.padding(8.dp))
        }
    }
}

// ------------------------------------------------------------------ letra

/** Letra do .lrc ao lado da música; a linha atual fica destacada e centrada, toque numa linha para lá saltar. */
@Composable
internal fun LyricsPanel(track: MusicTrack, positionMs: Long, onSeek: (Long) -> Unit, modifier: Modifier = Modifier) {
    val loader = koinInject<LyricsLoader>()
    val lyrics by produceState<LrcLyrics?>(initialValue = null, track.id) { value = loader.load(track) }
    val listState = rememberLazyListState()
    val lrc = lyrics
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        if (lrc == null) {
            Text(
                musicString(R.string.music_no_lyrics, track.path.substringAfterLast('/').substringBeforeLast('.')),
                textAlign = TextAlign.Center,
                color = TeldraColors.muted,
                modifier = Modifier.padding(24.dp),
            )
            return@Box
        }
        val current = lrc.indexAt(positionMs)
        LaunchedEffect(current) { if (current >= 2) listState.animateScrollToItem(current - 2) }
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(lrc.lines) { i, line ->
                Text(
                    line.text.ifBlank { "♪" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (i == current) FontWeight.Bold else FontWeight.Normal,
                    color = if (i == current) TeldraColors.text else TeldraColors.muted,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (lrc.synced) Modifier.clickable { onSeek(line.timeMs) } else Modifier)
                        .padding(vertical = 2.dp),
                )
            }
        }
    }
}
