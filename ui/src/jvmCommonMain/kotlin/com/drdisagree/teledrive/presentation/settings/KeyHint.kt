package com.drdisagree.teledrive.presentation.settings

sealed interface KeyHint {

    data object Unknown : KeyHint

    data object Loading : KeyHint

    data object Missing : KeyHint

    /** Teldra (20/12): não deu para ler a dica a tempo (canal grande, índice a refazer). */
    data object Unavailable : KeyHint

    /** [text] is null when the owner saved no hint. */
    data class Loaded(val text: String?) : KeyHint
}
