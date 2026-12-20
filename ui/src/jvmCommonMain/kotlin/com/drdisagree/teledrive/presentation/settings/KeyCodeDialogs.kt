package com.drdisagree.teledrive.presentation.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drdisagree.teledrive.domain.repository.TransferCode
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.common_cancel
import com.drdisagree.teledrive.resources.disk_key_actions_title
import com.drdisagree.teledrive.resources.disk_key_change_phrase
import com.drdisagree.teledrive.resources.disk_key_unlock_phrase
import com.drdisagree.teledrive.resources.key_code_cancel
import com.drdisagree.teledrive.resources.key_code_close
import com.drdisagree.teledrive.resources.key_code_enter_message
import com.drdisagree.teledrive.resources.key_code_enter_title
import com.drdisagree.teledrive.resources.key_code_field
import com.drdisagree.teledrive.resources.key_code_open
import com.drdisagree.teledrive.resources.key_code_recovery_message
import com.drdisagree.teledrive.resources.key_code_recovery_title
import com.drdisagree.teledrive.resources.key_code_saved
import com.drdisagree.teledrive.resources.key_code_transfer
import com.drdisagree.teledrive.resources.key_code_transfer_message
import com.drdisagree.teledrive.resources.key_code_transfer_title
import com.drdisagree.teledrive.resources.key_code_recovery
import com.drdisagree.teledrive.resources.key_code_use
import org.jetbrains.compose.resources.stringResource
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Teldra (20/12): código à vista, igual ao do PC. */
sealed interface ShownCode {
    data class Recovery(val code: String) : ShownCode
    data class Transfer(val code: TransferCode) : ShownCode
}

@Composable
fun ShownCodeDialog(shown: ShownCode, onCancelTransfer: () -> Unit, onDismiss: () -> Unit) {
    val code = when (shown) {
        is ShownCode.Recovery -> shown.code
        is ShownCode.Transfer -> shown.code.code
    }
    AlertDialog(
        // O código de recuperação só aparece uma vez: não fecha com um toque fora.
        onDismissRequest = { if (shown is ShownCode.Transfer) onDismiss() },
        title = {
            Text(
                stringResource(
                    if (shown is ShownCode.Recovery) Res.string.key_code_recovery_title else Res.string.key_code_transfer_title
                )
            )
        },
        text = {
            Column {
                Text(
                    text = when (shown) {
                        is ShownCode.Recovery -> stringResource(Res.string.key_code_recovery_message)
                        is ShownCode.Transfer -> stringResource(
                            Res.string.key_code_transfer_message,
                            SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(shown.code.expiresAtMillis))
                        )
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(16.dp))
                SelectionContainer {
                    Text(
                        text = code,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 20.sp
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(if (shown is ShownCode.Recovery) Res.string.key_code_saved else Res.string.key_code_close))
            }
        },
        dismissButton = if (shown is ShownCode.Transfer) {
            { TextButton(onClick = onCancelTransfer) { Text(stringResource(Res.string.key_code_cancel)) } }
        } else null
    )
}

@Composable
fun UseCodeDialog(working: Boolean, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var code by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.key_code_enter_title)) },
        text = {
            Column {
                Text(
                    text = stringResource(Res.string.key_code_enter_message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it },
                    label = { Text(stringResource(Res.string.key_code_field)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(code) }, enabled = !working && code.any { it.isLetterOrDigit() }) {
                Text(stringResource(Res.string.key_code_open))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.common_cancel)) } }
    )
}

/** Ações da Chave Teldra de um disco que este aparelho já tem (como os botões do PC). */
@Composable
fun DiskKeyActionsDialog(
    disk: DiskKeyRow,
    onChangePhrase: () -> Unit,
    onRecoveryCode: () -> Unit,
    onTransfer: () -> Unit,
    onUnlock: () -> Unit,
    onRecover: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.disk_key_actions_title, disk.name)) },
        text = {
            Column {
                TextButton(onClick = onChangePhrase) { Text(stringResource(Res.string.disk_key_change_phrase)) }
                TextButton(onClick = onRecoveryCode) { Text(stringResource(Res.string.key_code_recovery)) }
                TextButton(onClick = onTransfer) { Text(stringResource(Res.string.key_code_transfer)) }
                TextButton(onClick = onUnlock) { Text(stringResource(Res.string.disk_key_unlock_phrase)) }
                TextButton(onClick = onRecover) { Text(stringResource(Res.string.key_code_use)) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.key_code_close)) } }
    )
}
