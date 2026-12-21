package com.drdisagree.teledrive.core.transfer

import com.drdisagree.teledrive.core.network.NetworkMonitor
import com.drdisagree.teledrive.core.network.NetworkStatus
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.TransferRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps «Available offline» up to date on its own, like the Teldra on the PC: a copy that changed on
 * another device (dropped by the sync) and a new file in an offline folder are downloaded again
 * without the «Download missing files» button. On Wi-Fi only unless the user allows mobile data.
 */
class OfflineAutoRefresher(
    private val fileRepository: FileRepository,
    private val transferRepository: TransferRepository,
    private val settingsRepository: SettingsRepository,
    private val networkMonitor: NetworkMonitor
) {
    private var job: Job? = null

    @OptIn(FlowPreview::class)
    fun start(scope: CoroutineScope) {
        if (job?.isActive == true) return
        job = scope.launch {
            combine(
                fileRepository.observeAvailableOfflineMissingIds(),
                networkMonitor.status,
                settingsRepository.preferences.map { it.offlineRefreshOnMetered }.distinctUntilChanged()
            ) { missing, network, onMetered -> Triple(missing, network, onMetered) }
                .debounce(DEBOUNCE_MS)
                .collectLatest { (missing, network, onMetered) ->
                    if (!mayDownload(network, onMetered)) return@collectLatest
                    missing.forEach { id -> runCatching { transferRepository.enqueueDownload(id) } }
                }
        }
    }

    companion object {
        private const val DEBOUNCE_MS = 3_000L

        /** Wi-Fi (unmetered) always; mobile data only when allowed; never without a network. */
        fun mayDownload(network: NetworkStatus, onMetered: Boolean): Boolean = when (network) {
            NetworkStatus.UNMETERED -> true
            NetworkStatus.METERED -> onMetered
            NetworkStatus.UNAVAILABLE -> false
        }
    }
}
