package com.drdisagree.teledrive.presentation.navigation

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Added to scroll padding instead of resizing the screen, so showing the bar never moves the
 * viewport.
 */
val LocalBottomBarInset = compositionLocalOf { 0.dp }

/**
 * Resolved once per screen, so a route change never retimes the padding of a screen on its way out.
 */
val LocalBottomBarHeight = compositionLocalOf { 0.dp }

/** Teldra: barra fixa de 64dp (já não flutua por cima do conteúdo). */
val BottomBarHeight: Dp = 64.dp

/** Scaffold already parks a FAB above the system inset with its own margin. */
val FabBottomBarInset: Dp = BottomBarHeight - 20.dp
