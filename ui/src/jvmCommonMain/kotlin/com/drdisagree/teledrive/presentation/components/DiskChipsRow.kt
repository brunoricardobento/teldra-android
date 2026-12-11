package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
fun DiskChipsRow(modifier: Modifier = Modifier, onOpenDrive: (() -> Unit)? = null) {
    val settings = koinInject<SettingsRepository>()
    val channels = koinInject<ChannelRepository>()
    val prefs by settings.preferences.collectAsStateWithLifecycle(UserPreferences())
    val list by channels.observeChannels().collectAsStateWithLifecycle(emptyList())
    val driveOn by LocalDriveStatus.current.connected.collectAsStateWithLifecycle(false)
    val scope = rememberCoroutineScope()
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.horizontalScroll(rememberScrollState())
    ) {
        list.forEach { ch ->
            // Vários discos Telegram podem estar ligados ao mesmo tempo (pedido do Bruno).
            val on = if (ch.isActive) prefs.diskTelegramActive else ch.chatId in prefs.extraActiveChats
            DiskChip(ch.displayName, on, TelegramDiskColor) {
                scope.launch { channels.setShown(ch.chatId, !on) }
            }
        }
        if (driveOn) {
            DiskChip(stringResource(Res.string.teldra_disk_drive), prefs.diskDriveActive, DriveDiskColor) {
                scope.launch { settings.update { it.copy(diskDriveActive = !it.diskDriveActive) } }
            }
            // Em Ficheiros: abrir as pastas do Google Drive (ainda num ecrã à parte).
            if (onOpenDrive != null && prefs.diskDriveActive) {
                androidx.compose.material3.IconButton(onClick = onOpenDrive) {
                    androidx.compose.material3.Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = stringResource(Res.string.teldra_disk_drive),
                        tint = DriveDiskColor
                    )
                }
            }
        }
    }
}

/**
 * Botão de um disco (o mesmo estilo em Ficheiros, Galeria e Música, pedido do Bruno):
 * retângulo arredondado com o nome na cor do disco; ligado = cheio, desligado = só o contorno.
 */
@Composable
fun DiskChip(label: String, on: Boolean, color: Color, onClick: () -> Unit) {
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(40.dp)
            .widthIn(min = 120.dp, max = 220.dp)
            .clip(shape)
            .background(if (on) color.copy(alpha = 0.28f) else Color.Transparent)
            .border(1.dp, if (on) color.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outline, shape)
            .clickable(role = Role.Switch, onClick = onClick)
            .padding(horizontal = 16.dp)
    ) {
        Text(
            label,
            color = if (on) color else color.copy(alpha = 0.55f),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
