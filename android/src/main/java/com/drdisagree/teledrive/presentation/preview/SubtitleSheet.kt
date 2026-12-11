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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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

/** Uma faixa de legendas que o leitor já tem. */
class SubtitleTrackOption(val label: String, val selected: Boolean, val select: () -> Unit)

/**
 * Legendas do vídeo, com o aspeto do Teldra: escolher a faixa, juntar uma legenda
 * da pasta (com qualquer nome) ou do telemóvel, e acertar o atraso. O mesmo para
 * o leitor normal, o VLC e a transmissão para a TV.
 */
@OptIn(ExperimentalMaterial3Api::class)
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
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(Unit) { VideoSubtitleChoices.loadStyle(context) }
    val style by VideoSubtitleChoices.style.collectAsState()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onPickFromPhone(uri)
    }
    val radio = RadioButtonDefaults.colors(selectedColor = TeldraColors.accent, unselectedColor = TeldraColors.muted)
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = TeldraColors.bg2, contentColor = TeldraColors.text) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
        ) {
            Text(musicString(R.string.video_subs_title), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Option(musicString(R.string.video_subs_off), offSelected, radio, onOff)
            tracks.forEach { t -> Option(t.label, t.selected, radio, t.select) }

            Spacer(Modifier.height(12.dp))
            Text(musicString(R.string.video_subs_delay), color = TeldraColors.muted, fontSize = 13.sp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                TeldraButton(onClick = { onDelay(delayMs - STEP_MS) }) {
                    Icon(Icons.Filled.Remove, contentDescription = null, modifier = Modifier.size(18.dp))
                    TeldraButtonText(" 0,5 s")
                }
                Text(formatDelay(delayMs), fontSize = 15.sp, modifier = Modifier.padding(horizontal = 6.dp))
                TeldraButton(onClick = { onDelay(delayMs + STEP_MS) }) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    TeldraButtonText(" 0,5 s")
                }
                if (delayMs != 0L) {
                    TeldraButton(onClick = { onDelay(0L) }, kind = TeldraButtonKind.ON) { TeldraButtonText(musicString(R.string.video_subs_reset)) }
                }
            }
            Text(musicString(R.string.video_subs_delay_hint), color = TeldraColors.muted, fontSize = 12.sp)

            // Aspeto (também na TV).
            Spacer(Modifier.height(12.dp))
            Text(musicString(R.string.video_subs_size), color = TeldraColors.muted, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                listOf(R.string.video_subs_small, R.string.video_subs_medium, R.string.video_subs_large, R.string.video_subs_extra).forEachIndexed { i, label ->
                    TeldraButton(onClick = { VideoSubtitleChoices.setStyle(context, style.copy(size = i)) },
                        kind = if (style.size == i) TeldraButtonKind.ON else TeldraButtonKind.NORMAL) {
                        TeldraButtonText(musicString(label))
                    }
                }
            }
            Text(musicString(R.string.video_subs_color), color = TeldraColors.muted, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                SubtitleStyle.COLORS.forEachIndexed { i, c ->
                    androidx.compose.foundation.layout.Box(
                        Modifier
                            .size(30.dp)
                            .border(if (style.color == i) 3.dp else 1.dp, if (style.color == i) TeldraColors.accent else TeldraColors.border, androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                            .padding(4.dp)
                            .background(androidx.compose.ui.graphics.Color(c), androidx.compose.foundation.shape.RoundedCornerShape(5.dp))
                            .clickable { VideoSubtitleChoices.setStyle(context, style.copy(color = i)) }
                    )
                }
            }
            Text(musicString(R.string.video_subs_background), color = TeldraColors.muted, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                listOf(R.string.video_subs_bg_outline, R.string.video_subs_bg_box, R.string.video_subs_bg_dark).forEachIndexed { i, label ->
                    TeldraButton(onClick = { VideoSubtitleChoices.setStyle(context, style.copy(background = i)) },
                        kind = if (style.background == i) TeldraButtonKind.ON else TeldraButtonKind.NORMAL) {
                        TeldraButtonText(musicString(label))
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Text(musicString(R.string.video_subs_in_folder), color = TeldraColors.muted, fontSize = 13.sp)
            if (inFolder.isEmpty()) {
                Text(musicString(R.string.video_subs_none_in_folder), color = TeldraColors.muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
            }
            inFolder.forEach { s ->
                Text(
                    s.name,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onAdd(s) }
                        .padding(vertical = 10.dp)
                )
            }
            Spacer(Modifier.height(8.dp))
            TeldraButton(onClick = { pick.launch(arrayOf("*/*")) }) {
                Icon(Icons.Filled.PhoneAndroid, contentDescription = null, modifier = Modifier.size(18.dp))
                TeldraButtonText("  " + musicString(R.string.video_subs_from_phone))
            }
            Spacer(Modifier.height(16.dp))
        }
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
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioTrackSheet(tracks: List<String>, current: Int, hint: String? = null, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val radio = RadioButtonDefaults.colors(selectedColor = TeldraColors.accent, unselectedColor = TeldraColors.muted)
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = TeldraColors.bg2, contentColor = TeldraColors.text) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding()) {
            Text(musicString(R.string.video_audio_track), style = MaterialTheme.typography.titleMedium)
            if (hint != null) Text(hint, color = TeldraColors.muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
            tracks.forEachIndexed { i, label -> Option(label, i == current, radio) { onPick(i) } }
            Spacer(Modifier.height(16.dp))
        }
    }
}
