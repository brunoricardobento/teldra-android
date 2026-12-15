package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.domain.repository.SyncRepository
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.rebuild_index_count
import com.drdisagree.teledrive.resources.rebuild_index_subtitle
import com.drdisagree.teledrive.resources.rebuild_index_title
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/** O índice do disco está a ser lido do Telegram (e quantos ficheiros já entraram). */
@Composable
fun rememberRebuildingIndex(): Pair<Boolean, Int> {
    val sync = koinInject<SyncRepository>()
    val syncing by sync.syncing.collectAsState(initial = false)
    val indexed by sync.indexedSoFar.collectAsState(initial = 0)
    return syncing to indexed
}

/**
 * Altura a deixar livre por baixo dos botões flutuantes enquanto a barra «A reconstruir o
 * índice…» está no fundo (o botão «Novo disco» ficava tapado).
 */
@Composable
fun rebuildBarInset(): androidx.compose.ui.unit.Dp {
    val (syncing, _) = rememberRebuildingIndex()
    val inset by androidx.compose.animation.core.animateDpAsState(if (syncing) 72.dp else 0.dp)
    return inset
}

/**
 * Pedido do Bruno: a reconstrução do índice (depois de restaurar a chave, de limpar os
 * dados ou de ligar um disco) era silenciosa e parecia que os ficheiros se tinham
 * perdido. Este cartão diz o que se passa, com barra e quantos ficheiros já entraram.
 */
@Composable
fun RebuildingIndexCard(indexed: Int, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(16.dp)
    val accent = Color(0xFF3B9EFF)
    Column(
        modifier
            .fillMaxWidth()
            .background(Color(0xFF141B24), shape)
            .border(1.dp, Color(0xFF263244), shape)
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(44.dp).background(accent.copy(alpha = 0.18f), CircleShape)
            ) {
                Icon(Icons.Filled.CloudSync, contentDescription = null, tint = accent)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(Res.string.rebuild_index_title), style = MaterialTheme.typography.titleMedium, color = Color(0xFFE6EDF6))
                Text(stringResource(Res.string.rebuild_index_subtitle), style = MaterialTheme.typography.bodySmall, color = Color(0xFF8B9BB4))
                if (indexed > 0) {
                    Text(
                        pluralStringResource(Res.plurals.rebuild_index_count, indexed, indexed),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF93C5FD)
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        LinearProgressIndicator(
            modifier = Modifier.fillMaxWidth().height(4.dp),
            color = accent,
            trackColor = Color(0xFF263244)
        )
    }
}

/**
 * Pedido do Bruno (12/12): enquanto o índice é reconstruído, uma barra fina fica no fundo
 * do ecrã, por cima da barra de navegação, visível em todos os menus; sai quando acaba.
 */
@Composable
fun RebuildingIndexBar(modifier: Modifier = Modifier) {
    val (syncing, indexed) = rememberRebuildingIndex()
    androidx.compose.animation.AnimatedVisibility(
        visible = syncing,
        enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.expandVertically(),
        exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.shrinkVertically(),
        modifier = modifier,
    ) {
        val shape = RoundedCornerShape(14.dp)
        val accent = Color(0xFF3B9EFF)
        Column(
            Modifier
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .fillMaxWidth()
                .background(Color(0xF0141B24), shape)
                .border(1.dp, Color(0xFF263244), shape)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.CloudSync, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(Res.string.rebuild_index_title),
                    style = MaterialTheme.typography.bodyMedium, color = Color(0xFFE6EDF6),
                    modifier = Modifier.weight(1f)
                )
                if (indexed > 0) {
                    Text(
                        pluralStringResource(Res.plurals.rebuild_index_count, indexed, indexed),
                        style = MaterialTheme.typography.bodySmall, color = Color(0xFF93C5FD)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = accent, trackColor = Color(0xFF263244))
        }
    }
}
