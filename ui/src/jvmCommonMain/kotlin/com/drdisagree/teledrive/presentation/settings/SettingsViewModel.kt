package com.drdisagree.teledrive.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.files.DeleteConsentRequest
import com.drdisagree.teledrive.core.files.SpaceCleanupScheduler
import com.drdisagree.teledrive.core.logging.DebugLogRecorder
import com.drdisagree.teledrive.core.permissions.PermissionChecker
import com.drdisagree.teledrive.core.security.AppLockManager
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramUser
import com.drdisagree.teledrive.core.transfer.MaintenanceScheduler
import com.drdisagree.teledrive.core.transfer.TransferScheduler
import com.drdisagree.teledrive.core.update.UpdateCheck
import com.drdisagree.teledrive.core.update.UpdateChecker
import com.drdisagree.teledrive.data.repository.LocalDataWiper
import com.drdisagree.teledrive.domain.model.BackupTrigger
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.repository.BackupRepository
import com.drdisagree.teledrive.domain.repository.CacheRepository
import com.drdisagree.teledrive.domain.repository.ChannelRepository
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.KeyBackupRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.SyncRepository
import com.drdisagree.teledrive.domain.repository.TelegramAuthRepository
import com.drdisagree.teledrive.presentation.common.UiText
import com.drdisagree.teledrive.presentation.common.toUiText
import com.drdisagree.teledrive.presentation.files.ShareRequest
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.key_code_cancelled
import com.drdisagree.teledrive.resources.key_code_expired
import com.drdisagree.teledrive.resources.key_code_incomplete
import com.drdisagree.teledrive.resources.key_code_opened
import com.drdisagree.teledrive.resources.key_code_wrong
import com.drdisagree.teledrive.domain.repository.CodeOutcome
import com.drdisagree.teledrive.resources.about_no_update
import com.drdisagree.teledrive.resources.about_update_check_failed
import com.drdisagree.teledrive.resources.files_removed_local_copies
import com.drdisagree.teledrive.resources.message_backing_up_new_folder
import com.drdisagree.teledrive.resources.message_cache_cleared
import com.drdisagree.teledrive.resources.message_key_backup_saved
import com.drdisagree.teledrive.resources.message_key_restored
import com.drdisagree.teledrive.resources.message_rebuild_done
import com.drdisagree.teledrive.resources.message_thumbnails_cleared
import com.drdisagree.teledrive.resources.message_wrong_passphrase
import com.drdisagree.teledrive.resources.rebuild_locked_files
import com.drdisagree.teledrive.resources.settings_debug_log_empty
import com.drdisagree.teledrive.resources.settings_free_up_none
import com.drdisagree.teledrive.resources.settings_free_up_space_started
import com.drdisagree.teledrive.resources.settings_nothing_to_remove
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val telegramAuthRepository: TelegramAuthRepository,
    private val telegramClient: TelegramClient,
    private val cacheRepository: CacheRepository,
    private val fileRepository: FileRepository,
    private val keyBackupRepository: KeyBackupRepository,
    private val syncRepository: SyncRepository,
    private val localDataWiper: LocalDataWiper,
    private val channelRepository: ChannelRepository,
    private val backupRepository: BackupRepository,
    private val appLockManager: AppLockManager,
    private val maintenanceScheduler: MaintenanceScheduler,
    private val transferScheduler: TransferScheduler,
    val permissionChecker: PermissionChecker,
    private val updateChecker: UpdateChecker,
    private val debugLogRecorder: DebugLogRecorder,
    private val spaceCleanupScheduler: SpaceCleanupScheduler,
    private val keyRecovery: KeyRecoveryCenter
) : ViewModel() {

    private val user = MutableStateFlow<TelegramUser?>(null)

    private val _updateState = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val updateState: StateFlow<UpdateState> = _updateState.asStateFlow()

    private val _messages = MutableSharedFlow<UiText>(extraBufferCapacity = 8)
    val messages = _messages.asSharedFlow()

    private val _shareRequests = MutableSharedFlow<ShareRequest>(extraBufferCapacity = 1)
    val shareRequests = _shareRequests.asSharedFlow()

    private val _keyBackupWorking = MutableStateFlow(false)
    val keyBackupWorking: StateFlow<Boolean> = _keyBackupWorking.asStateFlow()

    val uiState: StateFlow<SettingsUiState> = combine(
        settingsRepository.preferences,
        user,
        telegramAuthRepository.connectionState,
        cacheRepository.observeStats(),
        syncRepository.syncing
    ) { prefs, currentUser, connection, cacheStats, syncing ->
        SettingsUiState(
            preferences = prefs,
            user = currentUser,
            connection = connection,
            cacheStats = cacheStats,
            syncing = syncing,
            loading = false
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    init {
        viewModelScope.launch {
            // Teldra: ao abrir as Definições a cache é logo posta dentro do limite (antes só
            // acontecia 2 min depois de abrir a app e de 30 em 30 min; mostrava 4,1 GB com 1 GB).
            enforceCacheLimit()
            when (val result = telegramAuthRepository.getCurrentUser()) {
                is AppResult.Success -> user.value = result.value
                is AppResult.Failure -> Unit
            }
        }
    }

    private var cacheTrim: kotlinx.coroutines.Job? = null

    private suspend fun enforceCacheLimit() {
        runCatching {
            val max = settingsRepository.preferences.first().maxCacheSizeMb.toLong() * 1024 * 1024
            cacheRepository.enforceLimit(max)
        }
        cacheRepository.refreshStats()
    }

    fun update(transform: (UserPreferences) -> UserPreferences) {
        viewModelScope.launch {
            val previous = settingsRepository.preferences.first()
            settingsRepository.update(transform)
            val current = settingsRepository.preferences.first()
            if (current.linkPreviews != previous.linkPreviews) {
                cacheRepository.clearLinkThumbnails()
            }
            if (current.maxCacheSizeMb < previous.maxCacheSizeMb) {
                cacheTrim?.cancel()
                cacheTrim = viewModelScope.launch {
                    kotlinx.coroutines.delay(800) // espera que o dedo largue a barra
                    enforceCacheLimit()
                }
            }
            if (current.allowMeteredTransfers != previous.allowMeteredTransfers ||
                current.backupChargingOnly != previous.backupChargingOnly ||
                current.backupWifiOnly != previous.backupWifiOnly
            ) {
                transferScheduler.rekick(current.allowMeteredTransfers)
            }
            if (current.language != previous.language) {
                // Teldra: avisos dos discos no Telegram na nova língua (fora do ecrã, que pode recriar-se).
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
                    .launch { runCatching { channelRepository.protectAll() } }
            }
            if (current.updateCheckEnabled != previous.updateCheckEnabled) {
                maintenanceScheduler.scheduleUpdateCheck(current.updateCheckEnabled)
            }
            backupRepository.syncActiveSessionWithSelection()
            rescheduleWork()
        }
    }

    private suspend fun scanForNewBackupWork() {
        when (val result = backupRepository.startBackup(BackupTrigger.MANUAL)) {
            is AppResult.Success -> result.value?.let {
                _messages.tryEmit(UiText.Resource(Res.string.message_backing_up_new_folder))
            }

            is AppResult.Failure -> Unit
        }
    }

    private suspend fun rescheduleWork() {
        val prefs = settingsRepository.preferences.first()
        maintenanceScheduler.scheduleAll(
            backupEnabled = prefs.autoBackupEnabled && prefs.backupIntervalHours > 0,
            backupIntervalHours = prefs.backupIntervalHours,
            wifiOnly = prefs.backupWifiOnly,
            chargingOnly = prefs.backupChargingOnly,
            instantBackup = prefs.instantBackupEnabled,
            updateChecks = prefs.updateCheckEnabled
        )
    }

    private val activeDrive = settingsRepository.preferences
        .map { it.storageChatId }
        .distinctUntilChanged()
        .flatMapLatest { chatId ->
            channelRepository.observeChannels().map { channels ->
                channels.firstOrNull { it.chatId == chatId }
            }
        }

    val backupFolders: StateFlow<Set<String>> = activeDrive
        .map { it?.backupFolders.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val pausedBackupFolders: StateFlow<Set<String>> = activeDrive
        .map { it?.pausedBackupFolders.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    fun addBackupFolder(path: String) {
        editBackupFolders { it + path }
    }

    fun removeBackupFolder(path: String) {
        editBackupFolders { it - path }
    }

    fun setBackupFolderPaused(path: String, paused: Boolean) {
        viewModelScope.launch {
            val chatId = settingsRepository.preferences.first().storageChatId ?: return@launch
            channelRepository.setBackupFolderPaused(chatId, path, paused)
            backupRepository.syncActiveSessionWithSelection()
            rescheduleWork()
            if (!paused) scanForNewBackupWork()
        }
    }

    private fun editBackupFolders(transform: (Set<String>) -> Set<String>) {
        viewModelScope.launch {
            val chatId = settingsRepository.preferences.first().storageChatId ?: return@launch
            val before = channelRepository.backupFolders(chatId)
            val after = transform(before)
            if (after == before) return@launch
            channelRepository.setBackupFolders(chatId, after)
            backupRepository.syncActiveSessionWithSelection()
            rescheduleWork()
            if ((after - before).isNotEmpty()) scanForNewBackupWork()
        }
    }

    fun notify(message: UiText) {
        _messages.tryEmit(message)
    }

    /**
     * Turns encryption on only after the key backup is saved, so nothing is sealed with an
     * unrecoverable key.
     */
    fun backUpEncryptionKey(passphrase: String, hint: String, enableEncryption: Boolean) {
        _keyBackupWorking.value = true
        viewModelScope.launch {
            val firstBackup = !settingsRepository.preferences.first().keyBackupCreated
            val result = keyBackupRepository.createBackup(
                passphrase.toCharArray(),
                hint.takeIf { it.isNotBlank() }
            )
            _keyBackupWorking.value = false
            when (result) {
                is AppResult.Success -> {
                    settingsRepository.update {
                        it.copy(
                            keyBackupCreated = true,
                            encryptFiles = if (enableEncryption) true else it.encryptFiles
                        )
                    }
                    _messages.tryEmit(UiText.Resource(Res.string.message_key_backup_saved))
                    // Chave nova (20/12): o código de recuperação aparece logo, uma só vez.
                    if (firstBackup) createRecoveryCode(null)
                }

                is AppResult.Failure -> _messages.tryEmit(result.error.toUiText())
            }
        }
    }

    // ---------------------------------------------------------------- esqueci-me da frase (20/12)

    private val _shownCode = MutableStateFlow<ShownCode?>(null)
    /** Código à vista (recuperação ou passagem); o Teldra não o guarda. */
    val shownCode: StateFlow<ShownCode?> = _shownCode.asStateFlow()

    /** `chatId` = Chave Teldra desse disco; null = Chave TeleDrive. */
    fun createRecoveryCode(chatId: Long?) {
        _keyBackupWorking.value = true
        viewModelScope.launch {
            val result = keyBackupRepository.createRecoveryCode(chatId)
            _keyBackupWorking.value = false
            when (result) {
                is AppResult.Success -> _shownCode.value = ShownCode.Recovery(result.value)
                is AppResult.Failure -> _messages.tryEmit(result.error.toUiText())
            }
        }
    }

    fun createTransferCode(chatId: Long?) {
        _keyBackupWorking.value = true
        viewModelScope.launch {
            val result = keyBackupRepository.createTransferCode(chatId)
            _keyBackupWorking.value = false
            when (result) {
                is AppResult.Success -> {
                    val shown = ShownCode.Transfer(result.value)
                    _shownCode.value = shown
                    // Passados os 10 minutos sai do ecrã e do canal (quem o usa já o apagou).
                    delay((result.value.expiresAtMillis - System.currentTimeMillis()).coerceAtLeast(0))
                    if (_shownCode.value == shown) _shownCode.value = null
                    keyBackupRepository.cancelTransferCode(result.value)
                }
                is AppResult.Failure -> _messages.tryEmit(result.error.toUiText())
            }
        }
    }

    fun cancelTransferCode() {
        val shown = _shownCode.value as? ShownCode.Transfer ?: return
        _shownCode.value = null
        viewModelScope.launch {
            keyBackupRepository.cancelTransferCode(shown.code)
            _messages.tryEmit(UiText.Resource(Res.string.key_code_cancelled))
        }
    }

    fun dismissCode() {
        _shownCode.value = null
    }

    fun useCode(code: String) {
        _keyBackupWorking.value = true
        viewModelScope.launch {
            val result = keyBackupRepository.useCode(code)
            _keyBackupWorking.value = false
            keyRingTick.value++
            val message = when (result) {
                is AppResult.Failure -> result.error.toUiText()
                is AppResult.Success -> when (val outcome = result.value) {
                    is CodeOutcome.Opened -> {
                        if (!outcome.teldraKey) settingsRepository.update { it.copy(keyBackupCreated = true) }
                        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { syncRepository.fullResync() }
                        UiText.Resource(Res.string.key_code_opened)
                    }
                    CodeOutcome.Incomplete -> UiText.Resource(Res.string.key_code_incomplete)
                    CodeOutcome.Expired -> UiText.Resource(Res.string.key_code_expired)
                    CodeOutcome.WrongCode -> UiText.Resource(Res.string.key_code_wrong)
                }
            }
            _messages.tryEmit(message)
        }
    }

    /** Frase nova da Chave Teldra de um disco sem a antiga; as cópias antigas saem se nada ficar por abrir. */
    fun changeDiskPassphrase(disk: DiskKeyRow, passphrase: String, hint: String) {
        _keyBackupWorking.value = true
        viewModelScope.launch {
            val result = keyBackupRepository.changeDiskPassphrase(
                disk.chatId, passphrase.toCharArray(), hint.takeIf { it.isNotBlank() }, removeOld = disk.locked == 0
            )
            _keyBackupWorking.value = false
            _messages.tryEmit(
                when (result) {
                    is AppResult.Success -> UiText.Resource(Res.string.message_key_backup_saved)
                    is AppResult.Failure -> result.error.toUiText()
                }
            )
        }
    }

    /** Only callable once a key backup exists. */
    fun enableEncryption() {
        update { it.copy(encryptFiles = true) }
    }

    fun disableEncryption() {
        update { it.copy(encryptFiles = false) }
    }

    private val _keyHint = MutableStateFlow<KeyHint>(KeyHint.Unknown)
    val keyHint: StateFlow<KeyHint> = _keyHint.asStateFlow()

    /** `chatId` = dica da Chave Teldra desse disco; null = a da Chave TeleDrive. */
    fun loadKeyHint(chatId: Long? = null) {
        _keyHint.value = KeyHint.Loading
        viewModelScope.launch {
            _keyHint.value = when (val result = keyBackupRepository.backupHint(chatId)) {
                is AppResult.Success -> KeyHint.Loaded(result.value)
                is AppResult.Failure -> if (result.error is com.drdisagree.teledrive.core.common.AppError.NotFound) KeyHint.Missing else KeyHint.Unavailable
            }
        }
    }

    /** «Esqueci a frase» / «Recuperar sem a frase»: a caixa com as formas de recuperar a chave. */
    fun openRecovery(chatId: Long? = null) {
        keyRecovery.open(RecoverPrompt(chatId))
    }

    fun resetKeyHint() {
        _keyHint.value = KeyHint.Unknown
    }

    /** `chatId` = desbloquear só esse disco (Chave Teldra); null = restaurar em todos os discos ligados. */
    fun restoreEncryptionKey(passphrase: String, chatId: Long? = null) {
        _keyBackupWorking.value = true
        viewModelScope.launch {
            val message = unlockWithPassphrase(keyBackupRepository, settingsRepository, syncRepository, passphrase, chatId, keyRecovery)
            _keyBackupWorking.value = false
            keyRingTick.value++
            _messages.tryEmit(message)
        }
    }

    private val keyRingTick = MutableStateFlow(0)

    /**
     * Teldra: os discos ligados, cada um com a chave que usa e os ficheiros por abrir,
     * para gerir a Chave TeleDrive e as Chaves Teldra (como o separador Encriptação do PC).
     */
    val diskKeys: StateFlow<List<DiskKeyRow>> = combine(
        channelRepository.observeChannels(),
        settingsRepository.preferences.map { listOf(it.storageChatId) + it.extraActiveChats }.distinctUntilChanged(),
        syncRepository.lockedFileCounts,
        keyRingTick
    ) { channels, active, locked, _ ->
        val withKey = runCatching { com.drdisagree.teledrive.core.crypto.KeyRing.disksWithKey() }.getOrDefault(emptySet())
        active.filterNotNull().distinct().mapNotNull { id ->
            val channel = channels.firstOrNull { it.chatId == id } ?: return@mapNotNull null
            DiskKeyRow(id, channel.displayName, locked[id] ?: 0, id in withKey)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val reclaimableBytes: StateFlow<Long> = fileRepository.observeReclaimableBytes()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    private val _deleteConsentRequests = MutableSharedFlow<DeleteConsentRequest>(extraBufferCapacity = 1)
    val deleteConsentRequests = _deleteConsentRequests.asSharedFlow()

    val indexedSoFar: StateFlow<Int> = syncRepository.indexedSoFar
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    fun reportNothingToFree() {
        _messages.tryEmit(UiText.Resource(Res.string.settings_free_up_none))
    }

    fun freeUpSpace() {
        if (!fileRepository.needsLocalCopyConsent()) {
            spaceCleanupScheduler.freeUpSpace()
            _messages.tryEmit(UiText.Resource(Res.string.settings_free_up_space_started))
            return
        }
        viewModelScope.launch {
            when (val result = fileRepository.freeUpSpace()) {
                is AppResult.Success -> {
                    val consent = result.value.consentRequest
                    if (consent != null) {
                        _deleteConsentRequests.tryEmit(consent)
                    } else {
                        _messages.tryEmit(
                            if (result.value.deletedCount == 0) {
                                UiText.Resource(Res.string.settings_nothing_to_remove)
                            } else {
                                UiText.Resource(
                                    Res.string.files_removed_local_copies,
                                    result.value.deletedCount
                                )
                            }
                        )
                    }
                }

                is AppResult.Failure -> _messages.tryEmit(result.error.toUiText())
            }
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            cacheRepository.clearAll()
            _messages.tryEmit(UiText.Resource(Res.string.message_cache_cleared))
        }
    }

    fun clearThumbnails() {
        viewModelScope.launch {
            cacheRepository.clearThumbnails()
            _messages.tryEmit(UiText.Resource(Res.string.message_thumbnails_cleared))
        }
    }

    fun checkForUpdates() {
        if (_updateState.value is UpdateState.Checking) return
        viewModelScope.launch {
            _updateState.value = UpdateState.Checking
            val result = updateChecker.check()
            val release = (result as? UpdateCheck.Available)?.release
            if (result !is UpdateCheck.Failed) {
                settingsRepository.update { it.copy(notifiedUpdateVersion = release?.version ?: "") }
                settingsRepository.update { it.copy(lastUpdateCheckAt = System.currentTimeMillis()) }
            }
            _updateState.value = when (result) {
                is UpdateCheck.Available -> UpdateState.Available(result.release)
                UpdateCheck.UpToDate -> {
                    _messages.tryEmit(UiText.Resource(Res.string.about_no_update))
                    UpdateState.Idle
                }
                // Teldra: sem resposta do GitHub não se diz «está atualizado».
                UpdateCheck.Failed -> {
                    _messages.tryEmit(UiText.Resource(Res.string.about_update_check_failed))
                    UpdateState.Idle
                }
            }
        }
    }

    fun dismissUpdate() {
        _updateState.value = UpdateState.Idle
    }

    fun shareDebugLog() {
        viewModelScope.launch {
            val log = withContext(Dispatchers.IO) { debugLogRecorder.export() }
            if (log == null) {
                _messages.tryEmit(UiText.Resource(Res.string.settings_debug_log_empty))
            } else {
                _shareRequests.tryEmit(ShareRequest(listOf(log.absolutePath), "text/plain"))
            }
        }
    }

    fun resync() {
        viewModelScope.launch {
            when (val result = syncRepository.fullResync()) {
                is AppResult.Success -> _messages.tryEmit(
                    if (result.value.lockedFiles > 0) {
                        UiText.PluralResource(Res.plurals.rebuild_locked_files, result.value.lockedFiles,
                            result.value.lockedFiles
                        )
                    } else {
                        UiText.Resource(Res.string.message_rebuild_done,
                            result.value.inserted,
                            result.value.updated,
                            result.value.detachedFromRemote
                        )
                    }
                )

                is AppResult.Failure -> _messages.tryEmit(result.error.toUiText())
            }
        }
    }

    fun logout(onLoggedOut: () -> Unit) {
        viewModelScope.launch {
            when (val result = telegramAuthRepository.logout()) {
                is AppResult.Success -> {
                    withContext(NonCancellable) {
                        localDataWiper.wipe()
                        settingsRepository.clearTelegramCredentials()
                        settingsRepository.update {
                            it.copy(
                                onboardingComplete = false,
                                storageChatId = null,
                                backupFolders = emptySet()
                            )
                        }
                    }
                    onLoggedOut()
                }

                is AppResult.Failure -> _messages.tryEmit(result.error.toUiText())
            }
        }
    }
}
