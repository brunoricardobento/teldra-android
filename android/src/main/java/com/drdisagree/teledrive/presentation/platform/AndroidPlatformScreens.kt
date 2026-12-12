package com.drdisagree.teledrive.presentation.platform

import androidx.compose.runtime.Composable
import com.drdisagree.teledrive.presentation.music.MusicLibraryScreen
import com.drdisagree.teledrive.presentation.preview.PreviewScreen

object AndroidPlatformScreens : PlatformScreens {

    @Composable
    override fun Preview(onBack: () -> Unit, onEditNote: (String, String) -> Unit) {
        PreviewScreen(onBack = onBack, onEditNote = onEditNote)
    }

    @Composable
    override fun Music(embedded: Boolean) {
        MusicLibraryScreen(embedded = embedded)
    }

    @Composable
    override fun MusicSortAction() {
        com.drdisagree.teledrive.presentation.music.MusicSortButton()
    }

    @Composable
    override fun GoogleDrive(onBack: () -> Unit) {
        com.drdisagree.teledrive.presentation.gdrive.DriveScreen(onBack = onBack)
    }
}
