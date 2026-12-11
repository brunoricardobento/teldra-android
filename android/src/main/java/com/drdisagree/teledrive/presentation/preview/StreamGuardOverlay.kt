package com.drdisagree.teledrive.presentation.preview

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.R
import com.drdisagree.teledrive.presentation.music.musicString
import kotlinx.coroutines.delay

/** «A carregar… X%» com «Continuar já», o aviso de vídeo pesado e a sugestão da versão leve. */
@Composable
fun StreamGuardOverlay(guard: com.drdisagree.teledrive.core.video.StreamGuardState, modifier: Modifier) {
    Box(modifier) {
        if (guard.loading) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = androidx.compose.ui.graphics.Color(0xE6101A2E),
                modifier = Modifier.align(Alignment.Center)
            ) {
                androidx.compose.foundation.layout.Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 18.dp)
                ) {
                    androidx.compose.material3.CircularProgressIndicator(
                        progress = { guard.percent / 100f },
                        color = androidx.compose.ui.graphics.Color(0xFF3B82F6),
                    )
                    Text(
                        musicString(R.string.video_stream_loading, guard.percent),
                        color = androidx.compose.ui.graphics.Color.White,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                    androidx.compose.material3.TextButton(onClick = guard::continueNow) {
                        Text(musicString(R.string.video_stream_continue))
                    }
                }
            }
        }
        val warning = guard.warning
        if (warning != null) {
            LaunchedEffect(warning) { delay(9_000); guard.warning = null }
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = androidx.compose.ui.graphics.Color(0xE6101A2E),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .then(Modifier.statusBarsPadding())
                    .padding(top = 64.dp, start = 16.dp, end = 16.dp)
                    .then(Modifier.clickable { guard.warning = null })
            ) {
                Text(
                    musicString(
                        R.string.video_stream_warning,
                        String.format(java.util.Locale.ROOT, "%.1f", warning.first),
                        String.format(java.util.Locale.ROOT, "%.1f", warning.second)
                    ),
                    color = androidx.compose.ui.graphics.Color.White,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
        }
        if (guard.suggestLight) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { guard.suggestLight = false },
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = { guard.suggestLight = false }) {
                        Text(musicString(R.string.video_stream_ok))
                    }
                },
                title = { Text(musicString(R.string.video_stream_heavy_title)) },
                text = {
                    androidx.compose.foundation.layout.Column {
                        Text(musicString(R.string.video_stream_heavy_text))
                        guard.heavyFormat?.let {
                            Text(musicString(R.string.video_stream_codec, it), modifier = Modifier.padding(top = 10.dp))
                        }
                        guard.heavyEstimate?.let { e ->
                            Text(
                                musicString(
                                    R.string.video_stream_estimate,
                                    android.text.format.Formatter.formatShortFileSize(LocalContext.current, e.bytes),
                                    android.text.format.Formatter.formatShortFileSize(LocalContext.current, e.original)
                                ),
                                modifier = Modifier.padding(top = 4.dp)
                            )
                            if (e.bigger) Text(
                                musicString(if (e.compressesBetter) R.string.video_stream_bigger_codec else R.string.video_stream_bigger),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                    }
                },
            )
        }
    }
}
