package com.drdisagree.teledrive.presentation.navigation

import androidx.lifecycle.Lifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavOptionsBuilder

/**
 * Compose keeps delivering taps during exit transitions, so a double tap would stack the
 * destination twice.
 */
internal val NavHostController.isReadyForNavigation: Boolean
    get() = currentBackStackEntry?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED)
        ?: false

/**
 * Teldra: a app Android abre os ficheiros num leitor por cima da navegação (para o vídeo
 * poder encolher para uma janela no canto, como no YouTube). Se não houver, navega.
 */
object PreviewOverlayRouter {
    var open: ((Route.Preview, NavHostController) -> Boolean)? = null
}

fun NavHostController.navigateOnce(route: Route) {
    if (route is Route.Preview) {
        val overlay = PreviewOverlayRouter.open
        if (overlay != null && overlay(route, this)) return
    }
    if (isReadyForNavigation) navigate(route)
}

fun NavHostController.navigateOnce(route: Route, builder: NavOptionsBuilder.() -> Unit) {
    if (isReadyForNavigation) navigate(route, builder)
}

fun NavHostController.popBackStackOnce() {
    if (isReadyForNavigation) popBackStack()
}
