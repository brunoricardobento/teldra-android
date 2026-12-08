package com.drdisagree.teledrive.presentation.music

import androidx.compose.foundation.clickable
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
    var saveDialog by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf<String?>(null) }
    if (saveDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { saveDialog = false },
            title = { Text("Guardar como lista") },
            text = {
                Column {
                    Text("Fica em /Listas no disco, como .m3u8 (abre também no PC).", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Nome") })
                }
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    val all = listOfNotNull(state.current) + state.upNext + state.nextFromList
                    saveDialog = false
                    scope.launch { saved = if (repo.save(name, all)) "Lista «${name.trim()}» guardada" else "Não foi possível guardar a lista" }
                }) { Text("Guardar") }
            },
            dismissButton = { TextButton(onClick = { saveDialog = false }) { Text("Cancelar") } },
        )
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(Modifier.fillMaxWidth().navigationBarsPadding()) {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(saved ?: "Fila", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(start = 8.dp))
                    TextButton(onClick = { saveDialog = true }) { Text("Guardar como lista") }
                }
            }
            state.current?.let { cur ->
                item { Header("A tocar") }
                item { TrackRow(cur, highlighted = true) }
            }
            if (state.upNext.isNotEmpty()) {
                item { Header("A seguir") }
                itemsIndexed(state.upNext, key = { i, t -> "q$i-${t.id}" }) { i, t ->
                    TrackRow(t) {
                        if (!state.shuffle) {
                            IconButton(onClick = { music.moveInUpNext(i, i - 1) }, enabled = i > 0) {
                                Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Subir")
                            }
                            IconButton(onClick = { music.moveInUpNext(i, i + 1) }, enabled = i < state.upNext.lastIndex) {
                                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Descer")
                            }
                        }
                        IconButton(onClick = { music.removeFromUpNext(i) }) {
                            Icon(Icons.Filled.Close, contentDescription = "Retirar da fila")
                        }
                    }
                }
            }
            if (state.nextFromList.isNotEmpty()) {
                item { Header(if (state.shuffle) "A seguir (aleatório)" else "A seguir da lista") }
                itemsIndexed(state.nextFromList, key = { i, t -> "l$i-${t.id}" }) { i, t ->
                    val position = state.upNext.size + i
                    var menu by remember { mutableStateOf(false) }
                    TrackRow(t, dimmed = t.id in excluded, onClick = { music.jumpTo(position) }) {
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Mais") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text("Tocar a seguir") }, onClick = { music.playNext(listOf(t)); menu = false })
                                DropdownMenuItem(text = { Text("Adicionar à fila") }, onClick = { music.addToQueue(listOf(t)); menu = false })
                                val isExcluded = t.id in excluded
                                DropdownMenuItem(
                                    text = { Text(if (isExcluded) "Voltar a tocar no aleatório" else "Nunca tocar no aleatório") },
                                    onClick = { music.setExcludedFromShuffle(t.id, !isExcluded); menu = false },
                                )
                            }
                        }
                    }
                }
            }
            if (state.upNext.isEmpty() && state.nextFromList.isEmpty()) {
                item { Text("Não há mais músicas a seguir.", modifier = Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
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
                highlighted -> MaterialTheme.colorScheme.primary
                dimmed -> MaterialTheme.colorScheme.onSurfaceVariant
                else -> MaterialTheme.colorScheme.onSurface
            }
            Text(track.title, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = track.subtitle()
            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
}

// ------------------------------------------------------------------ temporizador

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun SleepTimerSheet(current: SleepTimer, music: MusicController, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding()) {
            Text("Temporizador para dormir", style = MaterialTheme.typography.titleMedium)
            val left = (current as? SleepTimer.At)?.let { ((it.stopAtMs - System.currentTimeMillis()) / 60_000).coerceAtLeast(0) }
            Text(
                when {
                    current == SleepTimer.EndOfTrack -> "Para no fim desta música."
                    left != null -> "Para daqui a ${left + 1} min (o volume baixa devagar no fim)."
                    else -> "Desligado."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SleepTimer.PRESETS_MIN.forEach { m ->
                    FilterChip(selected = false, onClick = { music.sleepInMinutes(m); onDismiss() }, label = { Text("$m min") })
                }
                FilterChip(
                    selected = current == SleepTimer.EndOfTrack,
                    onClick = { music.setSleepTimer(SleepTimer.EndOfTrack); onDismiss() },
                    label = { Text("No fim desta música") },
                )
                if (current != SleepTimer.Off) {
                    FilterChip(selected = false, onClick = { music.setSleepTimer(SleepTimer.Off); onDismiss() }, label = { Text("Desligar") })
                }
            }
            Spacer(Modifier.padding(8.dp))
        }
    }
}

// ------------------------------------------------------------------ velocidade

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun SpeedSheet(current: Float, onPick: (Float) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding()) {
            Text("Velocidade", style = MaterialTheme.typography.titleMedium)
            Text(
                "Fica guardada para este ficheiro (audiolivros e áudios longos).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ResumePositions.SPEEDS.forEach { s ->
                    FilterChip(selected = s == current, onClick = { onPick(s) }, label = { Text("${s.toString().removeSuffix(".0").replace('.', ',')}×") })
                }
            }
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
                "Sem letra.\nPara a ver aqui, põe um ficheiro «${track.path.substringAfterLast('/').substringBeforeLast('.')}.lrc» na mesma pasta.",
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                    color = if (i == current) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (lrc.synced) Modifier.clickable { onSeek(line.timeMs) } else Modifier)
                        .padding(vertical = 2.dp),
                )
            }
        }
    }
}
