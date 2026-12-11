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
import androidx.compose.foundation.layout.width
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
import com.drdisagree.teledrive.resources.teldra_disk_telegram
import com.drdisagree.teledrive.resources.teldra_disks
import com.drdisagree.teledrive.resources.teldra_type_documents
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/**
 * Teldra: o topo do Início, como na maqueta aprovada pelo Bruno: os discos (T: Telegram,
 * G: Google Drive) com o ✓ de ativo, e os atalhos por tipo que abrem a Galeria.
 */
@Composable
internal fun TeldraDisksAndTypes(
    telegramSubtitle: String?,
    onOpenTelegram: () -> Unit,
    onOpenDrive: () -> Unit,
    onOpenGallery: (GalleryTab) -> Unit,
    onOpenDocuments: () -> Unit,
) {
    val settings = koinInject<SettingsRepository>()
    val prefs by settings.preferences.collectAsStateWithLifecycle(UserPreferences())
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Column {
            Label(stringResource(Res.string.teldra_disks))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DiskCard(
                    letter = "T:", name = stringResource(Res.string.teldra_disk_telegram), subtitle = telegramSubtitle,
                    active = prefs.diskTelegramActive, badge = Color(0xFF1E3A8A), badgeText = Color(0xFFBFD7FF), tick = Color(0xFF3B82F6),
                    onOpen = onOpenTelegram,
                    onToggle = { scope.launch { settings.update { it.copy(diskTelegramActive = !it.diskTelegramActive) } } },
                    modifier = Modifier.weight(1f)
                )
                DiskCard(
                    letter = "G:", name = stringResource(Res.string.teldra_disk_drive), subtitle = null,
                    active = prefs.diskDriveActive, badge = Color(0xFF14532D), badgeText = Color(0xFFBBF7D0), tick = Color(0xFF22C55E),
                    onOpen = onOpenDrive,
                    onToggle = { scope.launch { settings.update { it.copy(diskDriveActive = !it.diskDriveActive) } } },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Column {
            Label(stringResource(Res.string.teldra_by_type))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TypeTile(Icons.Filled.Photo, Res.string.gallery_tab_photos, Color(0xFFF472B6), Modifier.weight(1f)) { onOpenGallery(GalleryTab.PHOTOS) }
                TypeTile(Icons.Filled.Movie, Res.string.gallery_tab_videos, Color(0xFF60A5FA), Modifier.weight(1f)) { onOpenGallery(GalleryTab.VIDEOS) }
                TypeTile(Icons.Filled.MusicNote, Res.string.nav_music, Color(0xFFA78BFA), Modifier.weight(1f)) { onOpenGallery(GalleryTab.MUSIC) }
                TypeTile(Icons.AutoMirrored.Filled.InsertDriveFile, Res.string.teldra_type_documents, Color(0xFFFBBF24), Modifier.weight(1f), onOpenDocuments)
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
    letter: String,
    name: String,
    subtitle: String?,
    active: Boolean,
    badge: Color,
    badgeText: Color,
    tick: Color,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.dp, MaterialTheme.colorScheme.outline, shape)
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                letter,
                color = badgeText,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(badge).padding(horizontal = 8.dp, vertical = 2.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            // ✓ = disco ativo (entra na Galeria e na Música); tocar liga/desliga.
            val label = stringResource(if (active) Res.string.teldra_disk_active else Res.string.teldra_disk_off)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Checkbox, onClickLabel = label, onClick = onToggle)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (active) tick else Color.Transparent)
                    .border(1.dp, if (active) tick else MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp))
            ) {
                if (active) Icon(Icons.Filled.Check, contentDescription = label, tint = Color.White, modifier = Modifier.size(16.dp))
            }
        }
        if (subtitle != null) {
            Spacer(Modifier.height(6.dp))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
