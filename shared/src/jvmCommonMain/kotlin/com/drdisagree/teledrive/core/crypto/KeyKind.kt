package com.drdisagree.teledrive.core.crypto

/** Tipo da chave de um ficheiro cifrado, com os mesmos nomes do painel do PC. */
enum class KeyKind {
    /** A chave partilhada, que também abre na app TeleDrive. */
    TELEDRIVE,

    /** A chave própria do disco. */
    TELDRA,

    /** Uma chave trocada, que só fica para ler. */
    RETIRED
}
