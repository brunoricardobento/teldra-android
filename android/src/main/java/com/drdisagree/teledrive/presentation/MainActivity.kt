package com.drdisagree.teledrive.presentation

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.IntentCompat
import androidx.core.graphics.drawable.toDrawable
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.drdisagree.teledrive.core.common.AppNotifications
import com.drdisagree.teledrive.core.files.PendingShare
import com.drdisagree.teledrive.core.media.PipController
import com.drdisagree.teledrive.core.music.MusicController
import com.drdisagree.teledrive.core.music.MusicPlaybackService
import com.drdisagree.teledrive.presentation.music.MusicOverlay
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.presentation.platform.LauncherIconSwitcher
import com.drdisagree.teledrive.presentation.platform.ProvidePlatformActions
import com.drdisagree.teledrive.presentation.platform.ProvideTvFocus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject

/** BiometricPrompt requires a FragmentActivity. */
class MainActivity : FragmentActivity() {

    private val settingsRepository: SettingsRepository by inject()
    private val pipController: PipController by inject()
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private val musicController: MusicController by inject()


    /**
     * The launch theme can only name a static color, so the window is repainted with the theme's
     * color to hide the seam.
     */
    private fun applyWindowBackground() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val nightMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        val dark = nightMode == Configuration.UI_MODE_NIGHT_YES
        val scheme = if (dark) dynamicDarkColorScheme(this) else dynamicLightColorScheme(this)
        window.setBackgroundDrawable(scheme.background.toArgb().toDrawable())
    }

    private fun observeScreenshotProtection() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                settingsRepository.preferences
                    .map { it.appLockEnabled || it.blockScreenCapture }
                    .distinctUntilChanged()
                    .collect { locked ->
                        if (locked) {
                            window.setFlags(
                                WindowManager.LayoutParams.FLAG_SECURE,
                                WindowManager.LayoutParams.FLAG_SECURE
                            )
                        } else {
                            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                        }
                        pipController.setSecureWindow(locked)
                    }
            }
        }
    }

    private fun observeLauncherIcon() {
        lifecycleScope.launch {
            settingsRepository.preferences
                .map { it.launcherIcon }
                .distinctUntilChanged()
                .collect { icon ->
                    withContext(Dispatchers.IO) {
                        LauncherIconSwitcher.apply(applicationContext, icon)
                    }
                }
        }
    }

    /** Casting, the volume keys are for the TV. */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val up = event.keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP
        if (up || event.keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN) {
            val service = com.drdisagree.teledrive.core.music.CastKeepAliveService
            if (event.action == android.view.KeyEvent.ACTION_DOWN) {
                if (service.volumeKey(up)) return true
            } else if (com.drdisagree.teledrive.core.music.CastRemote.hasVolume) return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        pipController.enterOnLeave(this)
    }

    override fun onResume() {
        super.onResume()
        pipController.release()
    }

    override fun onDestroy() {
        pipController.detach(this)
        super.onDestroy()
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        // Closing the floating window stops the activity first; expanding it does not.
        pipController.onModeChanged(
            isInPictureInPictureMode,
            dismissed = !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        )
    }

    private val pendingShare: PendingShare by inject()

    private val destination = MutableStateFlow<String?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun handleIntent(intent: Intent?) {
        // Toque na notificação da música: abre o ecrã «A tocar».
        if (intent?.action == MusicPlaybackService.ACTION_OPEN_NOW_PLAYING) {
            musicController.setExpanded(true)
            return
        }
        val shared = sharedUris(intent)
        val sharedText = intent?.takeIf { it.action == Intent.ACTION_SEND }
            ?.getStringExtra(Intent.EXTRA_TEXT)
        pendingShare.offer(shared.map { it.toString() })
        pendingShare.offerText(sharedText)
        destination.value = when {
            shared.isNotEmpty() -> AppNotifications.DESTINATION_FILES
            !sharedText.isNullOrBlank() -> AppNotifications.DESTINATION_NOTE
            else -> destinationOf(intent)
        }
    }

    private fun sharedUris(intent: Intent?): List<Uri> = when (intent?.action) {
        Intent.ACTION_SEND ->
            listOfNotNull(
                IntentCompat.getParcelableExtra(
                    intent,
                    Intent.EXTRA_STREAM,
                    Uri::class.java
                )
            )

        Intent.ACTION_SEND_MULTIPLE ->
            IntentCompat.getParcelableArrayListExtra(
                intent,
                Intent.EXTRA_STREAM,
                Uri::class.java
            ).orEmpty()

        else -> emptyList()
    }

    private fun destinationOf(intent: Intent?): String? = intent
        ?.takeIf { it.action == AppNotifications.ACTION_OPEN_DESTINATION }
        ?.getStringExtra(AppNotifications.EXTRA_DESTINATION)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        applyWindowBackground()
        pipController.attach(this)
        observeScreenshotProtection()
        observeLauncherIcon()
        handleIntent(intent)
        setContent {
            ProvideTvFocus {
                ProvidePlatformActions {
                    MusicOverlay {
                        androidx.compose.foundation.layout.Box {
                            TeleDriveApp(
                                pendingShare = pendingShare,
                                notificationDestination = destination.collectAsStateWithLifecycle().value,
                                onDestinationHandled = { destination.value = null }
                            )
                            // Leitor por cima da app (o vídeo encolhe para o canto, como no YouTube).
                            com.drdisagree.teledrive.presentation.preview.VideoDockHost()
                            CrashReportDialog()
                        }
                    }
                }
            }
        }
    }
}
