package com.drdisagree.teledrive.presentation.preview

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drdisagree.teledrive.R
import com.drdisagree.teledrive.core.video.SidecarSubtitle
import com.drdisagree.teledrive.core.video.SubtitleStyle
import com.drdisagree.teledrive.core.video.VideoSubtitleChoices
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.drdisagree.teledrive.presentation.music.TeldraButton
import com.drdisagree.teledrive.presentation.music.TeldraButtonKind
import com.drdisagree.teledrive.presentation.music.TeldraButtonText
import com.drdisagree.teledrive.presentation.music.TeldraColors
import com.drdisagree.teledrive.presentation.music.musicString

/** Uma faixa de legendas que o leitor já tem ([external] = ficheiro à parte, não embutida no vídeo). */
class SubtitleTrackOption(val label: String, val selected: Boolean, val external: Boolean = false, val select: () -> Unit)

/**
 * Legendas do vídeo, com a mesma disposição do menu do painel do PC:
 * Legenda (Desligadas, 🎬 Embutidas no vídeo, 📄 Ficheiros externos, 📱 Do telemóvel),
 * Tamanho, Posição, Atraso, Cor e Fundo, e «Repor tudo». O mesmo para o leitor
 * normal, o VLC e a transmissão para a TV (o aspeto muda logo também na TV).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SubtitleSheet(
    tracks: List<SubtitleTrackOption>,
    offSelected: Boolean,
    onOff: () -> Unit,
    inFolder: List<SidecarSubtitle>,
    onAdd: (SidecarSubtitle) -> Unit,
    onPickFromPhone: (Uri) -> Unit,
    delayMs: Long,
    onDelay: (Long) -> Unit,
    onDismiss: () -> Unit,
    /** Nota por baixo do aspeto (o VLC só o aplica ao abrir o vídeo). */
    styleHint: String? = null,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(Unit) { VideoSubtitleChoices.loadStyle(context) }
    val style by VideoSubtitleChoices.style.collectAsState()
    val set = { st: SubtitleStyle -> VideoSubtitleChoices.setStyle(context, st) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onPickFromPhone(uri)
    }
    val radio = RadioButtonDefaults.colors(selectedColor = TeldraColors.accent, unselectedColor = TeldraColors.muted)
    val embedded = tracks.filter { !it.external }
    val external = tracks.filter { it.external }
    // Legendas da pasta que o leitor ainda não tem: aparecem na mesma lista, prontas a escolher.
    val notLoaded = inFolder.filter { s ->
        external.none { t -> t.label.contains(s.label, ignoreCase = true) || t.label.contains(s.name, ignoreCase = true) }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss, containerColor = TeldraColors.bg2, contentColor = TeldraColors.text,
        // The video hides the system's bars, but the sheet shows them: their space counts all the same.
        contentWindowInsets = { WindowInsets.navigationBarsIgnoringVisibility },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 600.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
        ) {
            Text(musicString(R.string.video_subs_title), style = MaterialTheme.typography.titleMedium)

            // 1. Legenda: uma só lista, com a escolhida marcada.
            Label(musicString(R.string.video_subs_subtitle))
            Option(musicString(R.string.video_subs_off), offSelected, radio, onOff)
            if (embedded.isNotEmpty()) {
                Group(musicString(R.string.video_subs_group_embedded))
                embedded.forEach { t -> Option(t.label, t.selected, radio, t.select) }
            }
            if (external.isNotEmpty() || notLoaded.isNotEmpty()) {
                Group(musicString(R.string.video_subs_group_external))
                external.forEach { t -> Option(t.label, t.selected, radio, t.select) }
                notLoaded.forEach { sub -> Option(sub.name, false, radio) { onAdd(sub) } }
            }
            Spacer(Modifier.height(6.dp))
            TeldraButton(onClick = { pick.launch(arrayOf("*/*")) }) {
                Icon(Icons.Filled.PhoneAndroid, contentDescription = null, modifier = Modifier.size(18.dp))
                TeldraButtonText("  " + musicString(R.string.video_subs_from_phone))
            }

            // 2. Tamanho: Pequeno/Médio/Grande/Extra e A− [x rem] A+.
            Label(musicString(R.string.video_subs_size))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val labels = listOf(R.string.video_subs_small, R.string.video_subs_medium, R.string.video_subs_large, R.string.video_subs_extra)
                SubtitleStyle.PRESETS.forEachIndexed { i, (_, rem) ->
                    TeldraButton(onClick = { set(style.copy(sizeRem = rem)) },
                        kind = if (kotlin.math.abs(style.sizeRem - rem) < 0.01f) TeldraButtonKind.ON else TeldraButtonKind.NORMAL) {
                        TeldraButtonText(musicString(labels[i]))
                    }
                }
            }
            Stepper(
                minus = "A−", plus = "A+",
                value = "%.2f".format(style.sizeRem).trimEnd('0').trimEnd('.', ',').replace('.', ',') + " rem",
                onMinus = { set(style.copy(sizeRem = style.sizeRem - SubtitleStyle.REM_STEP)) },
                onPlus = { set(style.copy(sizeRem = style.sizeRem + SubtitleStyle.REM_STEP)) },
            )

            // 3. Posição: ↑ n% ↓ (12 = topo, 94 = fundo).
            Label(musicString(R.string.video_subs_position))
            Stepper(
                minus = "↑", plus = "↓",
                value = "${style.line}%",
                onMinus = { set(style.copy(line = style.line - SubtitleStyle.LINE_STEP)) },
                onPlus = { set(style.copy(line = style.line + SubtitleStyle.LINE_STEP)) },
            )
            Hint(musicString(R.string.video_subs_position_hint))

            // 4. Atraso: −0,5 s [n s] +0,5 s ↺.
            Label(musicString(R.string.video_subs_delay))
            Stepper(
                minus = "−0,5 s", plus = "+0,5 s",
                value = formatDelay(delayMs),
                onMinus = { onDelay(delayMs - STEP_MS) },
                onPlus = { onDelay(delayMs + STEP_MS) },
                onReset = if (delayMs != 0L) ({ onDelay(0L) }) else null,
            )
            Hint(musicString(R.string.video_subs_delay_hint))

            // 5. Cor.
            Label(musicString(R.string.video_subs_color))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                SubtitleStyle.COLORS.forEach { c ->
                    val on = style.color == c
                    androidx.compose.foundation.layout.Box(
                        Modifier
                            .size(34.dp)
                            .border(if (on) 3.dp else 1.dp, if (on) TeldraColors.accent else TeldraColors.border, CircleShape)
                            .padding(4.dp)
                            .background(androidx.compose.ui.graphics.Color(c), CircleShape)
                            .clickable { set(style.copy(color = c)) }
                    )
                }
            }

            // 6. Fundo: E (Escuro), P (Preto), S (Suave), ∅ (Sem fundo).
            Label(musicString(R.string.video_subs_background))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("E" to R.string.video_subs_bg_dark, "P" to R.string.video_subs_bg_black,
                    "S" to R.string.video_subs_bg_soft, "∅" to R.string.video_subs_bg_none).forEachIndexed { i, (short, label) ->
                    TeldraButton(onClick = { set(style.copy(background = i)) },
                        kind = if (style.background == i) TeldraButtonKind.ON else TeldraButtonKind.NORMAL) {
                        TeldraButtonText(short)
                    }
                }
            }
            Hint(listOf(R.string.video_subs_bg_dark, R.string.video_subs_bg_black, R.string.video_subs_bg_soft, R.string.video_subs_bg_none)
                .let { musicString(it[style.background.coerceIn(0, 3)]) })
            if (styleHint != null) Hint(styleHint)

            // Rodapé, como no PC.
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(musicString(R.string.video_subs_saved), color = TeldraColors.muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                TeldraButton(onClick = {
                    set(SubtitleStyle())
                    if (delayMs != 0L) onDelay(0L)
                }) { TeldraButtonText(musicString(R.string.video_subs_reset_all)) }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun Label(text: String) {
    Spacer(Modifier.height(14.dp))
    Text(text, color = TeldraColors.muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
}

@Composable
private fun Group(text: String) {
    Text(text, color = TeldraColors.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp, bottom = 2.dp))
}

@Composable
private fun Hint(text: String) {
    Text(text, color = TeldraColors.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun Stepper(minus: String, plus: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit, onReset: (() -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
        TeldraButton(onClick = onMinus) { TeldraButtonText(minus) }
        Text(value, fontSize = 15.sp, modifier = Modifier.widthIn(min = 72.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        TeldraButton(onClick = onPlus) { TeldraButtonText(plus) }
        if (onReset != null) TeldraButton(onClick = onReset, kind = TeldraButtonKind.ON) { TeldraButtonText("↺") }
    }
}

@Composable
private fun Option(label: String, selected: Boolean, colors: androidx.compose.material3.RadioButtonColors, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp)
    ) {
        RadioButton(selected = selected, onClick = null, colors = colors)
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp))
    }
}

private fun formatDelay(ms: Long): String {
    val s = "%.1f".format(kotlin.math.abs(ms) / 1000f).replace('.', ',')
    return when {
        ms > 0 -> "+$s s"
        ms < 0 -> "−$s s"
        else -> "0 s"
    }
}

private const val STEP_MS = 500L

/** Escolher a faixa de áudio (dobragens, comentário…), com o aspeto do Teldra. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AudioTrackSheet(tracks: List<String>, current: Int, hint: String? = null, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val radio = RadioButtonDefaults.colors(selectedColor = TeldraColors.accent, unselectedColor = TeldraColors.muted)
    ModalBottomSheet(
        onDismissRequest = onDismiss, containerColor = TeldraColors.bg2, contentColor = TeldraColors.text,
        // The video hides the system's bars, but the sheet shows them: their space counts all the same.
        contentWindowInsets = { WindowInsets.navigationBarsIgnoringVisibility },
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Text(musicString(R.string.video_audio_track), style = MaterialTheme.typography.titleMedium)
            if (hint != null) Text(hint, color = TeldraColors.muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
            tracks.forEachIndexed { i, label -> Option(label, i == current, radio) { onPick(i) } }
            Spacer(Modifier.height(16.dp))
        }
    }
}
