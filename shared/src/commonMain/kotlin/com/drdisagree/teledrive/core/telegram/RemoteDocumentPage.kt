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

    companion object {
        const val MARKER = "#teldra-keybackup"
    }
}
