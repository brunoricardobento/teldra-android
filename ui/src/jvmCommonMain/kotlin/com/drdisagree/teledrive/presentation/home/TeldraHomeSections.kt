package com.drdisagree.teledrive.presentation.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.presentation.gallery.GalleryTab
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.gallery_tab_photos
import com.drdisagree.teledrive.resources.gallery_tab_videos
import com.drdisagree.teledrive.resources.nav_music
import com.drdisagree.teledrive.resources.teldra_by_type
import com.drdisagree.teledrive.resources.teldra_disk_active
import com.drdisagree.teledrive.resources.teldra_disk_drive
import com.drdisagree.teledrive.resources.teldra_disk_off
import com.drdisagree.teledrive.resources.teldra_no_limit
import com.drdisagree.teledrive.resources.teldra_disk_not_connected
import com.drdisagree.teledrive.resources.teldra_disks
import com.drdisagree.teledrive.resources.teldra_type_documents
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/**
 * Teldra: o topo do Início, como na maqueta aprovada pelo Bruno: um cartão por disco
 * (azul para cada disco Telegram, verde para o Google Drive) com o nome, o ✓ de ativo e
 * o espaço ocupado; por baixo, os atalhos por tipo que abrem a Galeria.
 */
@Composable
internal fun TeldraDisksAndTypes(
    /** Muda a cada «puxar para atualizar»: volta a pedir o espaço do Google Drive. */
    refreshKey: Int = 0,
    onOpenTelegram: () -> Unit,
    onOpenDrive: () -> Unit,
    onOpenGallery: (GalleryTab) -> Unit,
) {
    val settings = koinInject<SettingsRepository>()
    val channelRepo = koinInject<com.drdisagree.teledrive.domain.repository.ChannelRepository>()
    val prefs by settings.preferences.collectAsStateWithLifecycle(UserPreferences())
    val channels by channelRepo.observeChannels().collectAsStateWithLifecycle(emptyList())
    val drive = com.drdisagree.teledrive.presentation.platform.LocalDriveStatus.current
    val driveOn by drive.connected.collectAsStateWithLifecycle(false)
    val quota by produceState<Pair<Long, Long>?>(null, driveOn, refreshKey) { value = if (driveOn) drive.quota() else null }
    val scope = rememberCoroutineScope()
    val noLimit = stringResource(Res.string.teldra_no_limit)
    val notConnected = stringResource(Res.string.teldra_disk_not_connected)
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Column {
            Label(stringResource(Res.string.teldra_disks))
            val cards = buildList<@Composable (Modifier) -> Unit> {
                channels.forEach { ch ->
                    add { m ->
                        DiskCard(
                            name = ch.displayName,
                            color = com.drdisagree.teledrive.presentation.components.TelegramDiskColor,
                            active = if (ch.isActive) prefs.diskTelegramActive else ch.chatId in prefs.extraActiveChats,
                            fraction = null,
                            detail = com.drdisagree.teledrive.presentation.common.Formatters.bytes(ch.storedBytes) + " · " + noLimit,
                            onOpen = {
                                if (ch.isActive) onOpenTelegram()
                                else scope.launch { channelRepo.switchTo(ch.chatId); onOpenTelegram() }
                            },
                            onToggle = {
                                scope.launch {
                                    val on = if (ch.isActive) prefs.diskTelegramActive else ch.chatId in prefs.extraActiveChats
                                    channelRepo.setShown(ch.chatId, !on)
                                }
                            },
                            modifier = m
                        )
                    }
                }
                add { m ->
                    val q = quota
                    DiskCard(
                        name = stringResource(Res.string.teldra_disk_drive),
                        color = com.drdisagree.teledrive.presentation.components.DriveDiskColor,
                        active = driveOn && prefs.diskDriveActive,
                        fraction = q?.let { (used, limit) -> if (limit > 0) used.toFloat() / limit else null },
                        detail = when {
                            !driveOn -> notConnected
                            q == null -> null
                            q.second > 0 -> com.drdisagree.teledrive.presentation.common.Formatters.bytes(q.first) + " / " +
                                com.drdisagree.teledrive.presentation.common.Formatters.bytes(q.second)
                            else -> com.drdisagree.teledrive.presentation.common.Formatters.bytes(q.first) + " · " + noLimit
                        },
                        onOpen = onOpenDrive,
                        onToggle = { scope.launch { settings.update { it.copy(diskDriveActive = !it.diskDriveActive) } } },
                        modifier = m
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                cards.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { card -> card(Modifier.weight(1f)) }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        Column {
            Label(stringResource(Res.string.teldra_by_type))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TypeTile(Icons.Filled.Photo, Res.string.gallery_tab_photos, Color(0xFFF472B6), Modifier.weight(1f)) { onOpenGallery(GalleryTab.PHOTOS) }
                TypeTile(Icons.Filled.Movie, Res.string.gallery_tab_videos, Color(0xFF60A5FA), Modifier.weight(1f)) { onOpenGallery(GalleryTab.VIDEOS) }
                TypeTile(Icons.Filled.MusicNote, Res.string.nav_music, Color(0xFFA78BFA), Modifier.weight(1f)) { onOpenGallery(GalleryTab.MUSIC) }
                TypeTile(Icons.AutoMirrored.Filled.InsertDriveFile, Res.string.teldra_type_documents, Color(0xFFFBBF24), Modifier.weight(1f)) { onOpenGallery(GalleryTab.DOCUMENTS) }
            }
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
    )
}

@Composable
private fun DiskCard(
    name: String,
    color: Color,
    active: Boolean,
    fraction: Float?,
    detail: String?,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.dp, if (active) color.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outline, shape)
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Nome do disco com a cor dele (azul Telegram, verde Google Drive), sem letras de unidade.
            Text(name, color = color, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            // ✓ = disco ativo (entra na Galeria); tocar liga/desliga.
            val label = stringResource(if (active) Res.string.teldra_disk_active else Res.string.teldra_disk_off)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Checkbox, onClickLabel = label, onClick = onToggle)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (active) color else Color.Transparent)
                    .border(1.dp, if (active) color else MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp))
            ) {
                if (active) Icon(Icons.Filled.Check, contentDescription = label, tint = Color.White, modifier = Modifier.size(16.dp))
            }
        }
        Spacer(Modifier.height(10.dp))
        // Espaço ocupado: barra com o limite (Drive); o Telegram não tem limite.
        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.outline)) {
            val f = fraction
            if (f != null) Box(Modifier.fillMaxWidth(f.coerceIn(0.02f, 1f)).height(6.dp).clip(RoundedCornerShape(3.dp)).background(color))
            else Box(Modifier.fillMaxWidth().height(6.dp).background(color.copy(alpha = 0.35f)))
        }
        if (detail != null) {
            Spacer(Modifier.height(6.dp))
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun TypeTile(icon: ImageVector, label: StringResource, tint: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.dp, MaterialTheme.colorScheme.outline, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp)
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(6.dp))
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
