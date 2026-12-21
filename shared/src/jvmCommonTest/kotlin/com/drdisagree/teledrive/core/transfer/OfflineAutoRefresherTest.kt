package com.drdisagree.teledrive.core.transfer

import com.drdisagree.teledrive.core.network.NetworkStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineAutoRefresherTest {

    @Test
    fun `wifi always downloads, mobile data only when allowed, nothing without a network`() {
        assertTrue(OfflineAutoRefresher.mayDownload(NetworkStatus.UNMETERED, onMetered = false))
        assertFalse(OfflineAutoRefresher.mayDownload(NetworkStatus.METERED, onMetered = false))
        assertTrue(OfflineAutoRefresher.mayDownload(NetworkStatus.METERED, onMetered = true))
        assertFalse(OfflineAutoRefresher.mayDownload(NetworkStatus.UNAVAILABLE, onMetered = true))
    }
}
