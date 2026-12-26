package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.telegram.RemoteDocument
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.remote.telegram.RemoteFileManifest

internal data class KnownRows(
    val manifests: Map<RemoteDocument, RemoteFileManifest?>,
    val byId: Map<String, FileEntity>,
    val byMessage: Map<Pair<Long?, Long?>, FileEntity>,
    val splitCounts: Map<String, Int>,
    val firstPartStored: Set<String>,
    /** Key that opened each encrypted caption. */
    val keyIds: Map<RemoteDocument, String?> = emptyMap(),
    /** Chat, message and unique id of every indexed part of the split files in the page. */
    val storedParts: Set<Triple<Long?, Long?, String?>> = emptySet()
) {
    fun sameMessage(document: RemoteDocument): FileEntity? =
        byMessage[document.chatId to document.messageId]
            ?.takeIf { it.remoteUniqueId == document.uniqueFileId }

    /** Only part 0 has a file row; the others would look new on every read. */
    fun isStoredPart(document: RemoteDocument): Boolean =
        Triple(document.chatId, document.messageId, document.uniqueFileId) in storedParts
}
