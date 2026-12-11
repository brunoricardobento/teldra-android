package com.drdisagree.teledrive.presentation.preview

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Teldra: «Reproduzir neste aparelho». Durante uma transmissão, abrir um vídeo, uma
 * música ou uma foto manda-os para a TV; esta opção do menu do ficheiro pede que o
 * próximo ficheiro aberto toque no telemóvel. O pedido vale para uma abertura só.
 */
object PlayHere {
    @Volatile private var requested = false

    fun request() { requested = true }

    /** Lê e apaga o pedido (chamado uma vez ao abrir a pré-visualização). */
    fun consume(): Boolean = requested.also { requested = false }
}

/** true na pré-visualização aberta por «Reproduzir neste aparelho». */
val LocalPlayHere = staticCompositionLocalOf { false }
