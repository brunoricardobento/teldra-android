package com.drdisagree.teledrive.core.files

import java.io.OutputStream

interface DownloadWriter {

    fun write(
        fileName: String,
        mimeType: String,
        folderPath: String? = null,
        body: (OutputStream) -> Unit
    ): String?

    fun openPartial(
        fileName: String,
        mimeType: String,
        folderPath: String?,
        token: String?
    ): PartialDownload?

    fun freeBytes(folderPath: String?): Long?

    fun findCopy(
        fileName: String,
        folderPath: String?,
        sizeBytes: Long,
        contentHash: String
    ): String? = null

    /**
     * True when [path] is a copy this app downloaded (its download folder), never a file of the
     * user's own: only those may be replaced when the file changes on another device.
     */
    fun isDownloadedCopy(path: String): Boolean = false
}
