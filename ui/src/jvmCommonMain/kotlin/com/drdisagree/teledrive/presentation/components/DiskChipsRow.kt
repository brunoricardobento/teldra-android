package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.repository.ChannelRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.presentation.platform.LocalDriveStatus
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.teldra_disk_drive
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/** Azul do Telegram e verde do Google Drive (cores dos discos em toda a app). */
val TelegramDiskColor = Color(0xFF3B9EFF)
val DriveDiskColor = Color(0xFF22C55E)

/**
 * Teldra: discos ativos, compactos (Galeria e Música): um chip azul por disco Telegram,
 * com o nome, e um verde para o Google Drive, como no painel do PC.
 */
@Composable
fun DiskChipsRow(modifier: Modifier = Modifier) {
    val settings = koinInject<SettingsRepository>()
    val channels = koinInject<ChannelRepository>()
    val prefs by settings.preferences.collectAsStateWithLifecycle(UserPreferences())
    val list by channels.observeChannels().collectAsStateWithLifecycle(emptyList())
    val driveOn by LocalDriveStatus.current.connected.collectAsStateWithLifecycle(false)
    val scope = rememberCoroutineScope()
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.horizontalScroll(rememberScrollState())
    ) {
        list.forEach { ch ->
            val on = ch.isActive && prefs.diskTelegramActive
            DiskChip(ch.displayName, on, TelegramDiskColor) {
                scope.launch {
                    if (ch.isActive) settings.update { it.copy(diskTelegramActive = !it.diskTelegramActive) }
                    else {
                        settings.update { it.copy(diskTelegramActive = true) }
                        channels.switchTo(ch.chatId)
                    }
                }
            }
        }
        if (driveOn) {
            DiskChip(stringResource(Res.string.teldra_disk_drive), prefs.diskDriveActive, DriveDiskColor) {
                scope.launch { settings.update { it.copy(diskDriveActive = !it.diskDriveActive) } }
            }
        }
    }
}

@Composable
fun DiskChip(label: String, on: Boolean, color: Color, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(30.dp)
            .widthIn(min = 40.dp, max = 180.dp)
            .clip(CircleShape)
            .background(if (on) color.copy(alpha = 0.22f) else Color.Transparent)
            .border(1.dp, if (on) color else MaterialTheme.colorScheme.outline, CircleShape)
            .clickable(role = Role.Switch, onClick = onClick)
            .padding(horizontal = 12.dp)
    ) {
        Text(
            label,
            color = if (on) color else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textDecoration = if (on) null else TextDecoration.LineThrough
        )
    }
}
