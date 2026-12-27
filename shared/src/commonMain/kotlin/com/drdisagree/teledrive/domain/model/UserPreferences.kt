package com.drdisagree.teledrive.domain.model

data class UserPreferences(
    val onboardingComplete: Boolean = false,
    val storageChatId: Long? = null,

    val autoBackupEnabled: Boolean = false,
    val instantBackupEnabled: Boolean = true,
    val startWithComputer: Boolean = true,
    val backupFolders: Set<String> = emptySet(),
    val backupWifiOnly: Boolean = false,
    val downloadDirectory: String? = null,
    val keepFolderStructure: Boolean = true,
    val backupChargingOnly: Boolean = false,
    val backupIntervalHours: Int = 24,
    val backupMaxFileSizeMb: Int = 0,

    val maxCacheSizeMb: Int = 1024,
    val trashAutoClearDays: Int = 30,

    val appLockEnabled: Boolean = false,
    val blockScreenCapture: Boolean = false,
    val autoLockTimeoutMinutes: Int = 5,
    val encryptFiles: Boolean = false,
    val deleteAfterUpload: Boolean = false,
    val encryptThumbnails: Boolean = false,
    val keyBackupCreated: Boolean = false,
    val folderOwnershipRepaired: Boolean = false,

    val theme: AppTheme = AppTheme.SYSTEM,
    val language: AppLanguage = AppLanguage.SYSTEM,
    val launcherIcon: LauncherIcon = LauncherIcon.CLASSIC,
    val themeColor: ThemeColor? = null,
    val themeStyle: ThemeStyle = ThemeStyle.VIBRANT,
    val liquidGlass: Boolean = false,
    val liquidGlassBatterySaver: Boolean = true,
    /** Teldra: os Ficheiros abrem em lista por omissão, como o painel do PC (a Galeria fica em grelha). */
    val viewMode: ViewMode = ViewMode.LIST,
    val gridSize: Int = 3,
    val galleryViewMode: ViewMode = ViewMode.GRID,
    val galleryGridSize: Int = 3,
    /** Teldra: vista dos vídeos na Galeria (lista com nome e pasta, por omissão). */
    val galleryVideoViewMode: ViewMode = ViewMode.LIST,
    /** Teldra: discos ativos (como no painel do PC): T: Telegram e G: Google Drive. */
    val diskTelegramActive: Boolean = true,
    /** Teldra: outros discos Telegram ativos ao mesmo tempo (o conteúdo junta-se na Galeria e na Música). */
    val extraActiveChats: Set<Long> = emptySet(),
    /** Drives read to the end at least once; the others are read in full, not only the new messages. */
    val fullyIndexedChats: Set<Long> = emptySet(),
    /** When each drive was last read to the end (ms), so the ones that are not the main are not read too often. */
    val fullReadTimes: Map<Long, Long> = emptyMap(),
    val diskDriveActive: Boolean = true,
    val albumGridSize: Int = 3,
    val layoutDensity: LayoutDensity = LayoutDensity.COMFORTABLE,
    val showHiddenFiles: Boolean = true,
    val showArchivedFiles: Boolean = true,
    val showRecentFiles: Boolean = true,
    val linkPreviews: Boolean = true,
    val textPreviewScale: Float = 1f,

    val sortField: FileSortField = FileSortField.NAME,
    val sortDirection: SortDirection = SortDirection.ASCENDING,
    val gallerySortField: FileSortField = FileSortField.DATE_TAKEN,
    val gallerySortDirection: SortDirection = SortDirection.DESCENDING,

    val backgroundPlayback: Boolean = false,
    val streamBeforeDownload: Boolean = true,
    val preferredAudioLanguage: String = "",
    val preferredSubtitleLanguage: String = "",

    val backupNotifications: Boolean = true,
    val failureNotifications: Boolean = true,

    val transferConcurrency: Int = 2,
    val transferRetryCount: Int = 3,
    val allowMeteredTransfers: Boolean = true,
    /** Offline copies that changed (and new files in offline folders) also download on mobile data. */
    val offlineRefreshOnMetered: Boolean = false,
    val debugLogging: Boolean = false,

    val updateCheckEnabled: Boolean = true,
    val lastUpdateCheckAt: Long = 0L,
    val notifiedUpdateVersion: String = "",
    val skippedUpdateVersion: String = "",
    /** Teldra: descarregar e verificar a versão nova ao arrancar (nunca instala sem perguntar). */
    val autoDownloadUpdates: Boolean = false,

    val proxyEnabled: Boolean = false,
    val activeProxyId: String = ""
)
