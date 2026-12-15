package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.core.update.AppRelease
import com.drdisagree.teledrive.core.update.UpdateInstaller
import com.drdisagree.teledrive.presentation.common.MarkdownText
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.about_update_from
import com.drdisagree.teledrive.resources.about_update_later
import com.drdisagree.teledrive.resources.about_update_title
import com.drdisagree.teledrive.resources.update_auto_download
import com.drdisagree.teledrive.resources.update_downloading
import com.drdisagree.teledrive.resources.update_ready
import com.drdisagree.teledrive.resources.update_failed
import com.drdisagree.teledrive.resources.update_install_now
import com.drdisagree.teledrive.resources.update_skip_version
import com.drdisagree.teledrive.resources.update_whats_new
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.getKoin

/**
 * Teldra: a mesma pergunta do Teldra PC (cliente/19-atualizacoes.js): «Atualizar para X»,
 * «Instalada A, disponível B», «Novidades» com as notas da release e Mais tarde / Ignorar esta
 * versão / Atualizar agora. No Android, «Atualizar agora» descarrega o APK, confere o SHA-256 e
 * abre o instalador ([UpdateInstaller]); sem instalador (ou se falhar) abre a página ([onDownload]).
 */
@Composable
fun UpdateDialog(
    release: AppRelease,
    currentVersion: String,
    onOpenUrl: (String) -> Unit,
    onDownload: () -> Unit,
    onDismiss: () -> Unit,
    onSkip: (() -> Unit)? = null,
    /** Teldra: caixa «Descarregar atualizações automaticamente» (null = sem caixa). */
    autoDownload: Boolean? = null,
    onAutoDownloadChange: (Boolean) -> Unit = {}
) {
    val koin = getKoin()
    val installer = remember { koin.getOrNull<UpdateInstaller>() }
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<Float?>(null) }
    var failed by remember { mutableStateOf(false) }
    var ready by remember(release.version) { mutableStateOf(installer?.isReady(release) == true) }
    val busy = progress != null
    val canInstall = installer != null && release.apkUrl != null

    // Descarregar automaticamente: começa logo (ao arrancar a app) e fica à espera do «Atualizar
    // agora». Nunca instala sozinho.
    LaunchedEffect(release.version, autoDownload) {
        if (autoDownload == true && canInstall && !ready && progress == null) {
            progress = 0f
            ready = installer!!.download(release) { progress = it }
            progress = null
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(Res.string.about_update_title, release.version)) },
        text = {
            FocusRingHost {
                Box {
                    val notesScroll = rememberScrollState()
                    Column(modifier = Modifier.verticalScroll(notesScroll)) {
                        Text(
                            text = stringResource(
                                Res.string.about_update_from,
                                currentVersion,
                                release.version
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        progress?.let { p ->
                            Spacer(Modifier.height(12.dp))
                            Text(
                                stringResource(Res.string.update_downloading, (p * 100).toInt()),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                        }
                        if (ready && !busy) {
                            Spacer(Modifier.height(12.dp))
                            Text(
                                stringResource(Res.string.update_ready),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (failed) {
                            Spacer(Modifier.height(12.dp))
                            Text(
                                stringResource(Res.string.update_failed),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        if (autoDownload != null && canInstall) {
                            Spacer(Modifier.height(8.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().toggleable(
                                    value = autoDownload,
                                    role = Role.Checkbox,
                                    onValueChange = onAutoDownloadChange
                                )
                            ) {
                                Checkbox(checked = autoDownload, onCheckedChange = null)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    stringResource(Res.string.update_auto_download),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                        if (release.notes.isNotBlank()) {
                            Spacer(Modifier.height(16.dp))
                            Text(
                                stringResource(Res.string.update_whats_new),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(Modifier.height(8.dp))
                            MarkdownText(
                                text = release.notes,
                                onOpenUrl = onOpenUrl
                            )
                        }
                    }
                    VerticalScrollbar(notesScroll)
                }
            }
        },
        confirmButton = {
            FocusRingHost {
                Button(
                    enabled = !busy,
                    onClick = {
                        // canInstall garante installer e apkUrl
                        if (!canInstall || installer == null) {
                            onDownload()
                        } else {
                            failed = false
                            progress = 0f
                            scope.launch {
                                val ok = installer.install(release) { progress = it }
                                progress = null
                                ready = installer.isReady(release)
                                if (ok) onDismiss() else { failed = true; onDownload() }
                            }
                        }
                    },
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(stringResource(Res.string.update_install_now))
                }
            }
        },
        dismissButton = {
            FocusRingHost {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (onSkip != null) {
                        TextButton(onClick = onSkip, enabled = !busy) {
                            Text(stringResource(Res.string.update_skip_version))
                        }
                    }
                    OutlinedButton(onClick = onDismiss, enabled = !busy, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(Res.string.about_update_later))
                    }
                }
            }
        }
    )
}
