package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.locked_files_action
import com.drdisagree.teledrive.resources.key_forgot_passphrase
import com.drdisagree.teledrive.resources.locked_files_subtitle
import com.drdisagree.teledrive.resources.locked_files_title
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * Pedido do Bruno (12/12): ficheiros cifrados com uma chave que este aparelho não tem
 * (Chave Teldra de um disco, ou uma chave antiga) não ficam escondidos sem aviso: o
 * cartão diz quantos são e leva a introduzir a frase, que vai buscar as cópias ao disco.
 */
@Composable
fun LockedFilesCard(count: Int, onEnterPhrase: () -> Unit, modifier: Modifier = Modifier, onForgot: (() -> Unit)? = null) {
    val shape = RoundedCornerShape(16.dp)
    val accent = Color(0xFFF5B942)
    Column(
        modifier
            .fillMaxWidth()
            .background(Color(0xFF1E1A12), shape)
            .border(1.dp, Color(0xFF4A3B1C), shape)
            .clickable(onClick = onEnterPhrase)
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(44.dp).background(accent.copy(alpha = 0.18f), CircleShape)
            ) { Text("🔐", fontSize = 20.sp) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    pluralStringResource(Res.plurals.locked_files_title, count, count),
                    style = MaterialTheme.typography.titleMedium, color = Color(0xFFF3E6C8)
                )
                Text(stringResource(Res.string.locked_files_subtitle), style = MaterialTheme.typography.bodySmall, color = Color(0xFFB8A98A))
            }
        }
        // Teldra (20/12): «Esqueci a frase» ao lado de «Escrever a frase».
        Row(modifier = Modifier.align(Alignment.End)) {
            if (onForgot != null) {
                TextButton(onClick = onForgot) {
                    Text(stringResource(Res.string.key_forgot_passphrase), color = Color(0xFFB8A98A))
                }
            }
            TextButton(onClick = onEnterPhrase) {
                Text(stringResource(Res.string.locked_files_action), color = accent)
            }
        }
    }
}
