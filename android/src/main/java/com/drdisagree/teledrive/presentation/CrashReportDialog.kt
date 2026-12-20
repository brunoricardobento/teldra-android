package com.drdisagree.teledrive.presentation

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.drdisagree.teledrive.R
import com.drdisagree.teledrive.core.crash.CrashReporter
import com.drdisagree.teledrive.presentation.music.musicString

/** Depois de a app cair: caixa para enviar o relatório do erro (partilhar ou copiar). */
@Composable
fun CrashReportDialog() {
    val context = LocalContext.current
    var report by remember { mutableStateOf(CrashReporter.pending(context)) }
    val text = report ?: return
    val close = { CrashReporter.dismiss(context); report = null }
    val subject = musicString(R.string.crash_report_subject)
    AlertDialog(
        onDismissRequest = close,
        title = { Text(musicString(R.string.crash_title)) },
        text = { Text(musicString(R.string.crash_body)) },
        confirmButton = {
            TextButton(onClick = {
                val send = Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, subject)
                    .putExtra(Intent.EXTRA_TEXT, text)
                runCatching { context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                close()
            }) { Text(musicString(R.string.crash_share)) }
        },
        dismissButton = {
            TextButton(onClick = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Teldra", text))
                Toast.makeText(context, R.string.crash_copied, Toast.LENGTH_SHORT).show()
                close()
            }) { Text(musicString(R.string.crash_copy)) }
        },
    )
}
