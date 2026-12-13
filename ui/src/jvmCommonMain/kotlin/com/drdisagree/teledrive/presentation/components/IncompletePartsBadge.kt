package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drdisagree.teledrive.data.local.dao.FilePartDao
import com.drdisagree.teledrive.data.local.dao.IncompleteParts
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.parts_incomplete_badge_hint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/**
 * Teldra (igual ao PC, 3e258a9): ficheiros divididos com partes em falta no Telegram
 * (envio interrompido). Uma só consulta para toda a app; as linhas só leem o mapa.
 */
class IncompletePartsTracker(dao: FilePartDao) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val incomplete: StateFlow<Map<String, IncompleteParts>> = dao.observeIncomplete()
        .map { rows -> rows.associateBy { it.fileId } }
        .catch { emit(emptyMap()) }
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())
}

/** Selo vermelho «⚠ 6/12p» quando faltam partes ao ficheiro [fileId]; nada se estiver completo. */
@Composable
fun IncompletePartsBadge(fileId: String, modifier: Modifier = Modifier) {
    val tracker = koinInject<IncompletePartsTracker>()
    val all by tracker.incomplete.collectAsStateWithLifecycle()
    val parts = all[fileId] ?: return
    Text(
        text = "⚠ ${parts.storedParts}/${parts.total}p",
        color = Color.White,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0xFFD32F2F))
            .padding(horizontal = 5.dp, vertical = 1.dp)
    )
}

/** Texto curto para leitores de ecrã e dicas. */
@Composable
fun incompletePartsHint(): String = stringResource(Res.string.parts_incomplete_badge_hint)
