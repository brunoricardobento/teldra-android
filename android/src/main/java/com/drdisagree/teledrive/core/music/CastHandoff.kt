package com.drdisagree.teledrive.core.music

import android.content.Context
import androidx.mediarouter.media.MediaRouter
import com.drdisagree.teledrive.presentation.preview.CastLog
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Os modos de transmissão do Teldra. */
enum class CastMode { PHOTO, VIDEO, MUSIC, VLC }

/**
 * Regra do Bruno (12/12): foto, vídeo, música e VLC passam de uns para os outros na TV
 * em qualquer ordem. Há um só dono da TV de cada vez; quem chega a seguir desliga o
 * anterior por completo antes de mandar o seu. Onde a troca direta não é possível
 * (o VLC usa outra aplicação na TV), desliga a ligação e volta a ligar ao mesmo aparelho.
 * Nunca ficam pedidos pendurados.
 */
object CastHandoff {

    enum class Step {
        /** Nada a desligar (TV livre ou o mesmo modo, que substitui o que lá está). */
        NOTHING,
        /** Mesmo recetor: pára o que está a tocar e manda o novo. */
        STOP_MEDIA,
        /** A música larga a TV (pára e solta o leitor que a comandava). */
        RELEASE_MUSIC,
        /** VLC de um lado: desliga a ligação e volta a ligar ao mesmo aparelho. */
        RECONNECT,
    }

    /** O que fazer ao passar de [current] para [next] (puro, testado em CastHandoffTest). */
    fun stepFor(current: CastMode?, next: CastMode): Step = when {
        current == null -> Step.NOTHING
        current == next -> Step.NOTHING
        current == CastMode.VLC || next == CastMode.VLC -> Step.RECONNECT
        current == CastMode.MUSIC -> Step.RELEASE_MUSIC
        else -> Step.STOP_MEDIA
    }

    /** Quem tem a TV agora (null = ninguém do Teldra). */
    @Volatile var owner: CastMode? = null
        private set

    /** Nome do aparelho em uso, para voltar a ligar a ele. */
    @Volatile var deviceName: String? = null

    /** O VLC a transmitir regista aqui como se pára (põe o renderer a null). */
    @Volatile var vlcStop: (() -> Unit)? = null

    /** Chamado quando a TV fica livre (ninguém do Teldra a usa). */
    @Volatile var onFree: (() -> Unit)? = null

    /** A música regista aqui como larga a TV (pausa e solta o CastPlayer). */
    @Volatile var musicRelease: (suspend () -> Unit)? = null

    /** Enquanto o Teldra desliga e volta a ligar de propósito, o fim da ligação não conta. */
    @Volatile var reconnecting = false
        private set

    private val lock = Mutex()

    /** Há uma TV em uso pelo Teldra (ligada ou a ser trocada). */
    val tvInUse: Boolean get() = owner != null

    private var installed = false

    /**
     * Segue a ligação à TV: ao ligar guarda o nome do aparelho; ao desligar (Stop do
     * utilizador ou queda) larga o dono, menos quando é o Teldra a trocar de propósito
     * ou o VLC (que usa a sua própria aplicação na TV e faz cair esta ligação).
     */
    fun install(context: Context) {
        if (installed) return
        val cast = castContext(context) ?: return
        installed = true
        cast.sessionManager.addSessionManagerListener(object : com.google.android.gms.cast.framework.SessionManagerListener<CastSession> {
            override fun onSessionStarted(s: CastSession, sessionId: String) { s.castDevice?.friendlyName?.let { deviceName = it } }
            override fun onSessionResumed(s: CastSession, wasSuspended: Boolean) { s.castDevice?.friendlyName?.let { deviceName = it } }
            override fun onSessionEnded(s: CastSession, error: Int) { if (owner != CastMode.VLC) released() }
            override fun onSessionSuspended(s: CastSession, reason: Int) {}
            override fun onSessionStarting(s: CastSession) {}
            override fun onSessionStartFailed(s: CastSession, error: Int) {}
            override fun onSessionEnding(s: CastSession) {}
            override fun onSessionResuming(s: CastSession, sessionId: String) {}
            override fun onSessionResumeFailed(s: CastSession, error: Int) {}
        }, CastSession::class.java)
    }

    /** A TV passou a ser usada por [mode] sem passar por claim (ex.: música ligada no seletor). */
    fun mark(mode: CastMode) { if (owner == null) owner = mode }

    /** O utilizador parou a transmissão (Stop, ou a ligação caiu sozinha). */
    fun released(mode: CastMode? = null) {
        if (reconnecting) return
        if (mode == null || owner == mode) {
            owner = null
            if (mode != CastMode.VLC) deviceName = null
            runCatching { onFree?.invoke() }
        }
    }

    /** O ecrã [mode] vai mandar para a TV: prepara a troca e fica dono. */
    suspend fun claim(context: Context, mode: CastMode, device: String? = null) = lock.withLock {
        device?.let { deviceName = it }
        val step = stepFor(owner, mode)
        CastLog.i(context, "TV: ${owner ?: "-"} → $mode ($step)")
        val previous = owner
        owner = mode
        when (step) {
            Step.NOTHING -> Unit
            Step.RELEASE_MUSIC -> runCatching { musicRelease?.invoke() }
            Step.STOP_MEDIA -> if (!stopMedia(context)) reconnect(context, mode)
            Step.RECONNECT -> {
                if (previous == CastMode.MUSIC) runCatching { musicRelease?.invoke() }
                if (previous == CastMode.VLC) runCatching { withContext(Dispatchers.Main) { vlcStop?.invoke() } }
                reconnect(context, mode)
            }
        }
    }

    /**
     * Sem ligação do Google Cast mas com a TV em uso (vinda do VLC, ou caída na troca):
     * volta a ligar ao mesmo aparelho. Devolve se há ligação.
     */
    suspend fun ensureSession(context: Context): Boolean {
        val cast = castContext(context) ?: return false
        if (currentSession(cast) != null) return true
        val name = deviceName ?: return false
        return selectRoute(context, cast, name)
    }

    private suspend fun stopMedia(context: Context): Boolean = withContext(Dispatchers.Main) {
        val cast = castContext(context) ?: return@withContext true
        val client = currentSession(cast)?.remoteMediaClient ?: return@withContext true
        if (!client.hasMediaSession() || client.playerState == MediaStatus.PLAYER_STATE_IDLE) return@withContext true
        runCatching { client.stop() }
        withTimeoutOrNull(2_500) {
            while (client.hasMediaSession() && client.playerState != MediaStatus.PLAYER_STATE_IDLE) delay(150)
            true
        } ?: false
    }

    private suspend fun reconnect(context: Context, mode: CastMode) = withContext(Dispatchers.Main) {
        val cast = castContext(context) ?: return@withContext
        val name = deviceName ?: currentSession(cast)?.castDevice?.friendlyName ?: return@withContext
        deviceName = name
        reconnecting = true
        try {
            if (currentSession(cast) != null) {
                runCatching { cast.sessionManager.endCurrentSession(true) }
                withTimeoutOrNull(4_000) { while (currentSession(cast) != null) delay(150) }
                delay(500)
            }
            // O VLC liga-se sozinho ao aparelho; os outros precisam da ligação do Google Cast.
            if (mode != CastMode.VLC) selectRoute(context, cast, name)
        } finally {
            reconnecting = false
        }
    }

    private suspend fun selectRoute(context: Context, cast: CastContext, name: String): Boolean = withContext(Dispatchers.Main) {
        val router = runCatching { MediaRouter.getInstance(context) }.getOrNull() ?: return@withContext false
        val selector = cast.mergedSelector ?: return@withContext false
        val callback = object : MediaRouter.Callback() {}
        router.addCallback(selector, callback, MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN)
        try {
            val route = withTimeoutOrNull(8_000) {
                var found: MediaRouter.RouteInfo? = null
                while (found == null) {
                    found = router.routes.firstOrNull {
                        !it.isDefault && it.matchesSelector(selector) && it.name.toString().equals(name, ignoreCase = true)
                    }
                    if (found == null) delay(300)
                }
                found
            } ?: return@withContext false
            CastLog.i(context, "TV: voltar a ligar a $name")
            router.selectRoute(route)
            withTimeoutOrNull(10_000) { while (currentSession(cast) == null) delay(200); true } ?: false
        } finally {
            router.removeCallback(callback)
        }
    }

    private fun castContext(context: Context): CastContext? =
        runCatching { CastContext.getSharedInstance(context) }.getOrNull()

    private fun currentSession(cast: CastContext): CastSession? =
        cast.sessionManager.currentCastSession?.takeIf { it.isConnected }
}
