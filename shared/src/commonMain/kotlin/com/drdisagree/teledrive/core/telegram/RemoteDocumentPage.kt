package com.drdisagree.teledrive.core.telegram

data class RemoteDocumentPage(
    val documents: List<RemoteDocument>,
    /** Pass as `fromMessageId` to fetch the next (older) page; 0 when exhausted. */
    val nextFromMessageId: Long,
    /**
     * Teldra: mensagens de TEXTO com cópias de chave («#teldra-keybackup» na 1.ª linha, Base64 TDKB
     * nas seguintes). É assim que o Teldra do PC guarda a Chave Teldra de um disco.
     */
    val keyTexts: List<RemoteKeyText> = emptyList()
)

data class RemoteKeyText(val messageId: Long, val text: String) {
    /** Os bytes TDKB da cópia (linhas a seguir à marca), ou null se o Base64 estiver estragado. */
    fun blob(): ByteArray? = runCatching {
        kotlin.io.encoding.Base64.Default.decode(text.lines().drop(1).joinToString("").replace(Regex("\\s+"), ""))
    }.getOrNull()?.takeIf { it.isNotEmpty() }

    /** 1.ª linha partida em palavras: marca, âmbito («teledrive» ou «teldra») e, nos códigos de passagem, a validade (ms). */
    val header: List<String> get() = text.lineSequence().firstOrNull().orEmpty().trim().split(Regex("\\s+"))

    companion object {
        /** Cópia da chave protegida pela frase (Chave Teldra criada no PC). */
        const val MARKER = "#teldra-keybackup"
        /** Cópia protegida pelo código de recuperação (24 caracteres). */
        const val RECOVERY = "#teldra-recovery"
        /** Cópia de 10 minutos para passar a chave a outro aparelho (código de 8 caracteres). */
        const val TRANSFER = "#teldra-keytransfer"
        /** Pedido de chave de outro aparelho e a resposta (20/12, KeyRequest.kt). */
        const val REQUEST = "#teldra-keyrequest"
        const val REPLY = "#teldra-keyreply"

        fun isTeldraKeyText(text: String): Boolean =
            text.startsWith(MARKER) || text.startsWith(RECOVERY) || text.startsWith(TRANSFER) ||
                text.startsWith(REQUEST) || text.startsWith(REPLY)
    }
}
