package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drdisagree.teledrive.core.crypto.KeyKind
import com.drdisagree.teledrive.core.crypto.KeyRing
import com.drdisagree.teledrive.data.repository.ActiveChannel
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.repository.ChannelRepository
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.info_yes
import com.drdisagree.teledrive.resources.key_kind_retired
import com.drdisagree.teledrive.resources.key_kind_teldra
import com.drdisagree.teledrive.resources.key_kind_teledrive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/** Nomes dos discos Telegram. Uma só consulta para toda a app; as linhas só leem o mapa. */
class DiskNames(channels: ChannelRepository, active: ActiveChannel) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val all: StateFlow<Map<Long, String>> = channels.observeChannels()
        .map { list -> list.associate { it.chatId to it.displayName } }
        .catch { emit(emptyMap()) }
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    /** Só com 2 ou mais discos ligados, como no painel do PC; com um só, o nome não diz nada. */
    val labels: StateFlow<Map<Long, String>> = combine(all, active.observeShown()) { names, shown ->
        if (shown.size < 2) emptyMap() else names
    }.catch { emit(emptyMap()) }.stateIn(scope, SharingStarted.Eagerly, emptyMap())
}

/** Nome do disco [chatId] para uma linha; nulo quando não há nada a distinguir. */
@Composable
fun diskLabel(chatId: Long?): String? {
    val labels by koinInject<DiskNames>().labels.collectAsStateWithLifecycle()
    return chatId?.let { labels[it] }
}

/** Linha de detalhe: selo da chave, texto e o nome do disco na cor dele. */
@Composable
fun DetailLine(text: String, chatId: Long?, modifier: Modifier = Modifier, file: DriveFile? = null) {
    val disk = diskLabel(chatId)
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        if (file != null && file.isEncrypted) {
            KeySeal(file)
            Spacer(Modifier.width(4.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (disk != null) {
            Text(
                text = " \u00b7 $disk",
                style = MaterialTheme.typography.bodySmall,
                color = TelegramDiskColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
        }
    }
}

@Composable
private fun keyKindOf(file: DriveFile): KeyKind? =
    remember(file.keyId, file.chatId) { KeyRing.kindOf(file.keyId, file.chatId) }

@Composable
private fun keyKindLabel(kind: KeyKind?): String = when (kind) {
    KeyKind.TELEDRIVE -> stringResource(Res.string.key_kind_teledrive)
    KeyKind.TELDRA -> stringResource(Res.string.key_kind_teldra)
    KeyKind.RETIRED -> stringResource(Res.string.key_kind_retired)
    null -> stringResource(Res.string.info_yes)
}

/**
 * Selo de um ficheiro cifrado, com as cores do PC: Chave TeleDrive (chave azul), Chave Teldra
 * (cadeado amarelo) e chave retirada (aviso vermelho). Cinzento enquanto a chave não é conhecida.
 */
@Composable
fun KeySeal(file: DriveFile, modifier: Modifier = Modifier) {
    if (!file.isEncrypted) return
    val kind = keyKindOf(file)
    val (icon, tint) = when (kind) {
        KeyKind.TELEDRIVE -> Icons.Filled.Key to Color(0xFF93C5FD)
        KeyKind.TELDRA -> Icons.Filled.Lock to Color(0xFFFCD34D)
        KeyKind.RETIRED -> Icons.Filled.Warning to Color(0xFFFCA5A5)
        null -> Icons.Filled.Lock to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Icon(icon, contentDescription = keyKindLabel(kind), tint = tint, modifier = modifier.size(13.dp))
}

/** «Chave TeleDrive», «Chave Teldra», «Chave retirada» ou só «Sim», para as Informações. */
@Composable
fun keyLabel(file: DriveFile): String = keyKindLabel(keyKindOf(file))
