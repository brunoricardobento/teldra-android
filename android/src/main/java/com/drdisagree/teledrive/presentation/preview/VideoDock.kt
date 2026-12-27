package com.drdisagree.teledrive.presentation.preview

import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.DEFAULT_ARGS_KEY
import androidx.lifecycle.SAVED_STATE_REGISTRY_OWNER_KEY
import androidx.lifecycle.VIEW_MODEL_STORE_OWNER_KEY
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.MutableCreationExtras
import androidx.navigation.NavHostController
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import com.drdisagree.teledrive.R
import com.drdisagree.teledrive.core.media.PipController
import com.drdisagree.teledrive.presentation.music.TeldraColors
import com.drdisagree.teledrive.presentation.music.musicString
import com.drdisagree.teledrive.presentation.navigation.BottomBarHeight
import com.drdisagree.teledrive.presentation.navigation.PreviewOverlayRouter
import com.drdisagree.teledrive.presentation.navigation.Route
import kotlinx.coroutines.delay
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

/**
 * Teldra (pedido do Bruno, como o YouTube Premium): o leitor abre por cima da app e
 * não dentro da navegação. Voltar com um vídeo à vista encolhe-o para uma janela no
 * canto inferior direito, que continua a tocar enquanto se anda pela app; tocar nela
 * mostra Pausa/Tocar (canto superior esquerdo), ✕ (canto superior direito) e ecrã
 * inteiro (ao centro). Com a app minimizada passa à janela do sistema (PiP).
 */
object VideoDock {
    class Session(val id: Int, val route: Route.Preview, val nav: NavHostController)

    /**
     * Leitores abertos, por ordem (o último fica por cima). No máximo dois: o vídeo
     * encolhido no canto e o que se abriu por cima dele (uma foto, um documento…).
     */
    var sessions by mutableStateOf<List<Session>>(emptyList())
        private set

    /** O leitor que está encolhido na janela do canto (se houver). */
    var dockedId by mutableStateOf<Int?>(null)
        private set

    private val videoPages = mutableStateMapOf<Int, Boolean>()
    private var nextId = 0

    val session: Session? get() = sessions.lastOrNull()
    val docked: Boolean get() = dockedId != null

    fun open(route: Route.Preview, nav: NavHostController) {
        // Fica só o vídeo do canto (continua a tocar); o resto dá lugar ao novo.
        val keep = sessions.filter { it.id == dockedId }
        sessions.filterNot { it in keep }.forEach { videoPages.remove(it.id) }
        sessions = keep + Session(++nextId, route, nav)
    }

    /** A página à vista em [id] é um vídeo; um vídeo novo substitui o do canto. */
    fun setVideoShowing(id: Int, video: Boolean) {
        videoPages[id] = video
        val d = dockedId
        if (video && d != null && d != id && sessions.any { it.id == id }) close(d)
    }

    fun back(id: Int) = if (videoPages[id] == true) dock(id) else close(id)

    fun dock(id: Int) {
        if (sessions.none { it.id == id }) return
        dockedId?.takeIf { it != id }?.let(::close)
        // On the TV there is no small window: the bar «A transmitir para…» is enough.
        if (casting[id] == true) { close(id); return }
        dockedId = id
        leavingId = id.takeIf { it in casting }
    }

    /**
     * Left while the TV was still getting the film: it stays, out of sight, until the TV has it
     * (closing it sooner would stop the film from getting there).
     */
    var leavingId by mutableStateOf<Int?>(null)
        private set

    /** It takes too long: the small window shows, instead of nothing at all. */
    fun showLeaving() { leavingId = null }

    /** Ecrã inteiro: o vídeo do canto volta a ocupar tudo (o que estava por cima fecha). */
    fun expand() {
        val d = dockedId ?: return
        sessions.filter { it.id != d }.forEach { videoPages.remove(it.id) }
        sessions = sessions.filter { it.id == d }
        dockedId = null
        leavingId = null
    }

    /** Leitores que estão a transmitir para a TV, e se ela já tem o vídeo. */
    private val casting = mutableMapOf<Int, Boolean>()

    /**
     * O último vídeo que se fechou enquanto estava na TV: tocar na barra «A transmitir
     * para…» volta a abrir o leitor dele (como comando, sem recomeçar).
     */
    var lastCast by mutableStateOf<Session?>(null)
        private set

    fun setCasting(id: Int, casting: Boolean, tvHasIt: Boolean) {
        if (casting) this.casting[id] = tvHasIt else this.casting -= id
        if (id != dockedId) return
        if (casting && tvHasIt) close(id) else leavingId = id.takeIf { casting }
    }

    /** Visores de fotos com uma foto na TV: a foto que lá está (para reabrir nela). */
    private val castingPhotos = mutableMapOf<Int, String>()

    /** O último fechado com uma foto na TV era um visor de fotos (e não um vídeo). */
    var lastCastPhoto by mutableStateOf(false)
        private set

    fun setCastingPhoto(id: Int, fileId: String) { castingPhotos[id] = fileId }

    /** Outro modo tomou a TV (ou parou): a barra deixa de reabrir o leitor antigo. */
    fun forgetCast() { lastCast = null; lastCastPhoto = false }

    fun reopenCast(): Boolean {
        val s = lastCast ?: return false
        open(s.route, s.nav)
        return true
    }

    fun close(id: Int) {
        sessions.firstOrNull { it.id == id }?.let { session ->
            val photo = castingPhotos[id]
            when {
                id in casting -> { lastCast = session; lastCastPhoto = false }
                photo != null -> { lastCast = Session(session.id, session.route.copy(fileId = photo), session.nav); lastCastPhoto = true }
            }
        }
        casting -= id
        castingPhotos -= id
        sessions = sessions.filter { it.id != id }
        videoPages.remove(id)
        if (dockedId == id) dockedId = null
        if (leavingId == id) leavingId = null
    }

    /** Há um vídeo à vista em ecrã inteiro (sem minileitor nem barra de transmissão por cima). */
    val fullScreenVideo: Boolean get() = sessions.any { it.id != dockedId && videoPages[it.id] == true }

    /** A música vai começar: fecham todos os vídeos (no ecrã e no canto). */
    fun closeVideos() {
        sessions.filter { videoPages[it.id] == true || it.id == dockedId }.forEach { close(it.id) }
    }

    /** Fecha o vídeo do canto (por exemplo, quando começa a tocar música). */
    fun closeDocked() { dockedId?.let(::close) }

    /** Liga o atalho: na app Android, abrir um ficheiro passa por aqui. */
    fun install() {
        PreviewOverlayRouter.open = { route, nav -> open(route, nav); true }
    }
}

/** O leitor (sessão) em que se está, para o Voltar e os botões da janela do canto. */
val LocalDockSession = staticCompositionLocalOf { -1 }

/** O leitor está encolhido na janela do canto. */
val LocalVideoDocked = staticCompositionLocalOf { false }

private class DockOwner : ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()
}

private fun Route.Preview.toArgs(): Bundle = Bundle().apply {
    putString("fileId", fileId)
    putBoolean("mediaOnly", mediaOnly)
    folderId?.let { putString("folderId", it) }
    putBoolean("filterByFolder", filterByFolder)
    nameQuery?.let { putString("nameQuery", it) }
    categories?.let { putString("categories", it) }
    putBoolean("favoritesOnly", favoritesOnly)
    putBoolean("availableOfflineOnly", availableOfflineOnly)
    putBoolean("hiddenOnly", hiddenOnly)
    putBoolean("archivedOnly", archivedOnly)
    sortField?.let { putString("sortField", it) }
    putBoolean("sortDescending", sortDescending)
}

@Composable
fun VideoDockHost() {
    LaunchedEffect(Unit) { VideoDock.install() }
    // Vídeo e música não tocam ao mesmo tempo: se a música começar, o vídeo do canto fecha.
    val music = koinInject<com.drdisagree.teledrive.core.music.MusicController>()
    val musicState by music.state.collectAsStateWithLifecycle()
    LaunchedEffect(musicState.isPlaying) { if (musicState.isPlaying) VideoDock.closeDocked() }
    val musicStore = koinInject<com.drdisagree.teledrive.core.music.MusicStore>()
    LaunchedEffect(Unit) { musicStore.closeVideos.collect { VideoDock.closeVideos() } }
    val sessions = VideoDock.sessions
    if (sessions.isEmpty()) return
    val inSystemPip by koinInject<PipController>().inPipMode.collectAsStateWithLifecycle()
    val top = sessions.lastOrNull { it.id != VideoDock.dockedId }
    LaunchedEffect(VideoDock.leavingId) { if (VideoDock.leavingId != null) { delay(60_000); VideoDock.showLeaving() } }
    BackHandler(enabled = top != null) { top?.let { VideoDock.back(it.id) } }
    // O leitor fica fora do tema da app: aplica-se aqui o tema escuro do Teldra.
    com.drdisagree.teledrive.presentation.theme.TeleDriveTheme(darkTheme = true) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val miniWidth = min(maxWidth * 0.55f, 300.dp)
            for (session in sessions) {
                key(session.id) {
                    val isDocked = VideoDock.dockedId == session.id
                    val docked = isDocked && !inSystemPip
                    // Na janela do sistema só se vê o vídeo.
                    val hidden = inSystemPip && VideoDock.dockedId != null && !isDocked
                    val stage = when {
                        docked && VideoDock.leavingId == session.id -> Modifier.align(Alignment.BottomEnd).size(1.dp).graphicsLayer { alpha = 0f }
                        docked -> Modifier
                            .align(Alignment.BottomEnd)
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .padding(end = 10.dp, bottom = BottomBarHeight + 10.dp)
                            .size(miniWidth, miniWidth * 9f / 16f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.Black)
                        hidden -> Modifier.fillMaxSize().graphicsLayer { alpha = 0f }
                        else -> Modifier.fillMaxSize()
                    }
                    // A mesma árvore nos dois tamanhos: o vídeo continua sem recomeçar.
                    Box(stage) {
                        DockSessionContent(session, docked)
                    }
                }
            }
        }
    }
}

@Composable
private fun DockSessionContent(session: VideoDock.Session, docked: Boolean) {
    val owner = remember { DockOwner() }
    DisposableEffect(owner) { onDispose { owner.viewModelStore.clear() } }
    val registryOwner = LocalActivity.current as ComponentActivity
    val extras = remember(owner) {
        MutableCreationExtras().apply {
            set(SAVED_STATE_REGISTRY_OWNER_KEY, registryOwner)
            set(VIEW_MODEL_STORE_OWNER_KEY, owner)
            set(DEFAULT_ARGS_KEY, session.route.toArgs())
        }
    }
    val viewModel = koinViewModel<com.drdisagree.teledrive.presentation.preview.PreviewViewModel>(
        viewModelStoreOwner = owner,
        key = "teldra-preview-${session.id}",
        extras = extras,
    )
    CompositionLocalProvider(LocalVideoDocked provides docked, LocalDockSession provides session.id) {
        PreviewScreen(
            onBack = { VideoDock.back(session.id) },
            onClose = { VideoDock.close(session.id) },
            onEditNote = { fileId, title ->
                VideoDock.close(session.id)
                session.nav.navigate(Route.NoteEditor(fileId = fileId, title = title))
            },
            viewModel = viewModel,
        )
    }
}

/**
 * Comandos da janela do canto: tocar mostra-os durante 3 s (Pausa à esquerda, ✕ à
 * direita, ecrã inteiro ao centro), como no YouTube.
 */
@Composable
fun BoxScope.DockedVideoControls(playing: Boolean, onTogglePlay: () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(shown, tick) {
        if (shown) { delay(3_000); shown = false }
    }
    Box(
        Modifier
            .matchParentSize()
            .background(if (shown) Color.Black.copy(alpha = 0.45f) else Color.Transparent)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                shown = !shown; tick++
            }
    ) {
        if (shown) {
            IconButton(onClick = { onTogglePlay(); tick++ }, modifier = Modifier.align(Alignment.TopStart)) {
                Icon(
                    if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = musicString(if (playing) R.string.music_pause else R.string.music_play),
                    tint = Color.White,
                )
            }
            val sessionId = LocalDockSession.current
            IconButton(onClick = { VideoDock.close(sessionId) }, modifier = Modifier.align(Alignment.TopEnd)) {
                Icon(Icons.Filled.Close, contentDescription = musicString(R.string.video_dock_close), tint = Color.White)
            }
            IconButton(onClick = VideoDock::expand, modifier = Modifier.align(Alignment.Center).size(56.dp)) {
                Icon(
                    Icons.Filled.Fullscreen,
                    contentDescription = musicString(R.string.video_dock_expand),
                    tint = Color.White,
                    modifier = Modifier.size(40.dp),
                )
            }
        }
    }
}

/**
 * Barra de progresso fina, sempre no fundo enquanto o vídeo toca (com os comandos
 * escondidos e na janela do canto), como no YouTube.
 */
@Composable
fun BoxScope.ThinVideoProgress(position: () -> Long, duration: () -> Long, withNavigationPadding: Boolean) {
    var fraction by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            val d = duration()
            fraction = if (d > 0) (position().toFloat() / d).coerceIn(0f, 1f) else 0f
            delay(500)
        }
    }
    Box(
        Modifier
            .align(Alignment.BottomCenter)
            .then(if (withNavigationPadding) Modifier.windowInsetsPadding(WindowInsets.navigationBars) else Modifier)
            .fillMaxWidth()
            .height(3.dp)
            .background(Color.White.copy(alpha = 0.25f))
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction)
                .height(3.dp)
                .background(TeldraColors.accent)
        )
    }
}
