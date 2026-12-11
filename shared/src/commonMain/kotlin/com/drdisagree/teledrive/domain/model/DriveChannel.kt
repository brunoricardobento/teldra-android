package com.drdisagree.teledrive.domain.model

data class DriveChannel(
    val chatId: Long,
    val title: String,
    val fileCount: Int,
    val remoteFileCount: Int,
    val storedBytes: Long,
    val backupFolders: Set<String>,
    val pausedBackupFolders: Set<String> = emptySet(),
    val photoPath: String?,
    val isActive: Boolean,
    val isIndexed: Boolean,
    val lastOpenedAt: Long,
    val lockedFiles: Int = 0
) {

    /** The part the user chose, empty for a drive that was never named. */
    val label: String
        get() = DriveProtection.stripSuffix(title).replace(PROTECTION_SUFFIX, "").removePrefix(DRIVE_PREFIX).trim()

    val activeBackupFolders: Set<String>
        get() = backupFolders - pausedBackupFolders

    val displayName: String
        get() = label.ifEmpty { DRIVE_PREFIX }

    companion object {
        const val DRIVE_PREFIX = "TeleDrive"

        /**
         * Teldra: o fim de proteção que o Teldra junta ao título no Telegram
         * («(NÃO APAGAR NO TELEGRAM)», e o mesmo noutras línguas). Nunca se mostra.
         */
        val PROTECTION_SUFFIX = Regex(
            "\\s*\\((?:NÃO APAGAR|NAO APAGAR|DO NOT DELETE|NO BORRAR|NON ELIMINARE|JANGAN HAPUS|НЕ УДАЛЯТЬ|请勿删除|請勿刪除)[^)]*\\)\\s*$",
            RegexOption.IGNORE_CASE
        )
    }
}
