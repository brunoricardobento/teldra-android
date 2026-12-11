package com.drdisagree.teledrive.desktop.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import com.drdisagree.teledrive.presentation.platform.PlatformScreens

object DesktopPlatformScreens : PlatformScreens {

    @Composable
    override fun Preview(onBack: () -> Unit, onEditNote: (String, String) -> Unit) {
        DesktopPreviewScreen(onBack = onBack)
    }

    /** No PC, a música é o leitor do Teldra (Node); aqui fica só um aviso. */
    @Composable
    override fun Music(embedded: Boolean) {
        androidx.compose.foundation.layout.Box(
            androidx.compose.ui.Modifier.fillMaxSize(),
            contentAlignment = androidx.compose.ui.Alignment.Center
        ) {
            androidx.compose.material3.Text("O leitor de música está na app Android do Teldra.")
        }
    }

    /** No PC, o Google Drive é um disco do Teldra (Node). */
    @Composable
    override fun GoogleDrive(onBack: () -> Unit) {
        androidx.compose.foundation.layout.Box(
            androidx.compose.ui.Modifier.fillMaxSize(),
            contentAlignment = androidx.compose.ui.Alignment.Center
        ) {
            androidx.compose.material3.Text("No PC, o Google Drive está no Teldra como disco.")
        }
    }
}
