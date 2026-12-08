package com.drdisagree.teledrive.presentation.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

interface PlatformScreens {

    @Composable
    fun Preview(onBack: () -> Unit, onEditNote: (String, String) -> Unit)

    /** Teldra: separador Música (biblioteca e leitor). */
    @Composable
    fun Music()
}

val LocalPlatformScreens = staticCompositionLocalOf<PlatformScreens> {
    error("PlatformScreens is not provided")
}
