package com.drdisagree.teledrive.core.video

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Legendas escolhidas à mão para cada vídeo (de outra pasta com outro nome, ou do
 * telemóvel) e o atraso das legendas. Servem o leitor do telemóvel, o VLC e o
 * Chromecast ao mesmo tempo. Ficam até a app fechar.
 */
object VideoSubtitleChoices {
    private val added = ConcurrentHashMap<String, List<SidecarSubtitle>>()
    private val delays = ConcurrentHashMap<String, Long>()
    private val localUris = ConcurrentHashMap<String, Uri>()
    private val counter = AtomicInteger()

    private val _versions = MutableStateFlow<Map<String, Int>>(emptyMap())
    /** Muda quando se junta uma legenda ou se acerta o atraso de um vídeo (id → versão). */
    val versions: StateFlow<Map<String, Int>> = _versions.asStateFlow()

    fun added(videoId: String): List<SidecarSubtitle> = added[videoId].orEmpty()
    fun delayMs(videoId: String): Long = delays[videoId] ?: 0L
    fun localUri(subtitleId: String): Uri? = localUris[subtitleId]
    fun isLocal(subtitleId: String): Boolean = subtitleId.startsWith(LOCAL_PREFIX)

    /** Junta uma legenda (passa a ser a primeira, a que se mostra). */
    fun add(videoId: String, subtitle: SidecarSubtitle) {
        added[videoId] = listOf(subtitle) + added(videoId).filter { it.fileId != subtitle.fileId }
        bump(videoId)
    }

    /** Legenda escolhida no telemóvel (seletor de ficheiros do Android). */
    fun addLocal(context: Context, videoId: String, uri: Uri): SidecarSubtitle? {
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment ?: "legenda.srt"
        val ext = name.substringAfterLast('.', "").lowercase()
        val mime = SidecarSubtitles.MIME[ext] ?: return null
        runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val id = "$LOCAL_PREFIX${counter.incrementAndGet()}"
        localUris[id] = uri
        val sub = SidecarSubtitle(id, name, mime, null, name.substringBeforeLast('.'))
        add(videoId, sub)
        return sub
    }

    fun setDelay(videoId: String, ms: Long) {
        if (delayMs(videoId) == ms) return
        if (ms == 0L) delays.remove(videoId) else delays[videoId] = ms
        bump(videoId)
    }

    private fun bump(videoId: String) = _versions.update { it + (videoId to ((it[videoId] ?: 0) + 1)) }

    // ------------------------------------------------------------ aspeto das legendas

    private val _style = MutableStateFlow(SubtitleStyle())
    /** Tamanho, cor e fundo das legendas: no telemóvel e na TV (Chromecast). */
    val style: StateFlow<SubtitleStyle> = _style.asStateFlow()
    @Volatile private var styleLoaded = false

    fun loadStyle(context: Context) {
        if (styleLoaded) return
        styleLoaded = true
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _style.value = if (p.contains("rem")) SubtitleStyle(
            sizeRem = p.getFloat("rem", SubtitleStyle.DEFAULT_REM),
            line = p.getInt("line", SubtitleStyle.DEFAULT_LINE),
            color = p.getInt("fg", SubtitleStyle.COLORS[0]),
            background = p.getInt("bg", SubtitleStyle.DEFAULT_BG),
        ).sane() else {
            // Escolhas da versão anterior (Pequeno…Extra, cor e fundo por posição).
            val oldBg = p.getInt("background", -1)
            SubtitleStyle(
                sizeRem = SubtitleStyle.PRESETS.getOrNull(p.getInt("size", 1))?.second ?: SubtitleStyle.DEFAULT_REM,
                color = SubtitleStyle.COLORS.getOrNull(p.getInt("color", 0)) ?: SubtitleStyle.COLORS[0],
                background = when (oldBg) { 0 -> 3; 1 -> 2; 2 -> 1; else -> SubtitleStyle.DEFAULT_BG },
            )
        }
    }

    fun setStyle(context: Context, style: SubtitleStyle) {
        val s = style.sane()
        _style.value = s
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putFloat("rem", s.sizeRem).putInt("line", s.line).putInt("fg", s.color).putInt("bg", s.background).apply()
    }

    const val LOCAL_PREFIX = "local~"
    private const val PREFS = "teldra_legendas"
}

/**
 * O aspeto das legendas, com as mesmas escolhas e valores do painel do PC:
 * tamanho em rem (Pequeno 2, Médio 2,75, Grande 3,5, Extra 4,5; A−/A+ de 0,25),
 * posição em % da altura (12 = topo, 94 = fundo; 88 por omissão), cor e fundo
 * (Escuro, Preto, Suave, Sem fundo).
 */
data class SubtitleStyle(
    val sizeRem: Float = DEFAULT_REM,
    val line: Int = DEFAULT_LINE,
    /** Cor do texto (ARGB). */
    val color: Int = COLORS[0],
    /** 0 = Escuro, 1 = Preto, 2 = Suave, 3 = Sem fundo (só contorno). */
    val background: Int = DEFAULT_BG,
) {
    /** Tamanho em relação ao «Médio». */
    val scale: Float get() = sizeRem / DEFAULT_REM
    val foreground: Int get() = color
    val backgroundArgb: Int get() = BACKGROUNDS[background.coerceIn(0, BACKGROUNDS.lastIndex)]
    val outline: Boolean get() = background == 3
    /** Margem de baixo da legenda no ecrã do telemóvel (fração da altura do vídeo). */
    val bottomFraction: Float get() = ((100 - line) / 100f - 0.04f).coerceIn(0f, 0.86f)

    fun sane() = copy(
        sizeRem = sizeRem.coerceIn(MIN_REM, MAX_REM),
        line = line.coerceIn(MIN_LINE, MAX_LINE),
        background = background.coerceIn(0, BACKGROUNDS.lastIndex),
    )

    companion object {
        const val DEFAULT_REM = 2.75f
        const val MIN_REM = 1.75f
        const val MAX_REM = 6f
        const val REM_STEP = 0.25f
        const val DEFAULT_LINE = 88
        const val MIN_LINE = 12
        const val MAX_LINE = 94
        const val LINE_STEP = 5
        const val DEFAULT_BG = 0
        /** Pequeno, Médio, Grande, Extra (rem, como no PC). */
        val PRESETS = listOf("small" to 2f, "medium" to 2.75f, "large" to 3.5f, "extra" to 4.5f)
        /** Branco, Amarelo, Ciano, Verde (as cores do PC). */
        val COLORS = listOf(0xFFFFFFFF.toInt(), 0xFFFACC15.toInt(), 0xFF38BDF8.toInt(), 0xFF4ADE80.toInt())
        /** Escuro rgba(0,0,0,.78), Preto, Suave rgba(0,0,0,.4), Sem fundo. */
        val BACKGROUNDS = listOf(0xC7000000.toInt(), 0xFF000000.toInt(), 0x66000000, 0x00000000)
        /** O recetor do Chromecast desenha as legendas maiores (no PC: rem/2,75 × 0,8). */
        const val TV_FACTOR = 0.8f
        /**
         * Posições que vão para a TV como faixas WebVTT à parte (as mesmas do PC):
         * mudar a posição a transmitir é só trocar de faixa, sem recarregar o vídeo.
         */
        val CAST_LINES = listOf(12, 13, 18, 23, 28, 33, 38, 43, 48, 53, 58, 63, 68, 73, 78, 83, 88, 93, 94)

        /** A posição de [CAST_LINES] mais perto de [line]. */
        fun castLineIndex(line: Int): Int = CAST_LINES.indices.minBy { kotlin.math.abs(CAST_LINES[it] - line) }
    }
}

/**
 * Põe as deixas de uma legenda WebVTT na altura [line] (% do ecrã, como no PC).
 * 88 fica como está (o recetor põe-nas em baixo).
 */
fun placeWebVtt(vtt: String, line: Int): String {
    if (line == SubtitleStyle.DEFAULT_LINE) return vtt
    val settings = " line:$line%,end position:50% align:center"
    return vtt.lineSequence().joinToString("\n") { l ->
        if (!l.contains("-->")) l
        else {
            // Tira posições que já lá estejam e põe a escolhida.
            val m = Regex("^(\\S+\\s+-->\\s+\\S+)").find(l.trim())
            (m?.value ?: l.trim()) + settings
        }
    }
}

/**
 * Atrasa (ou adianta, com valor negativo) as horas das deixas de uma legenda WebVTT.
 * Só mexe nas linhas «00:01:02.345 --> 00:01:04.000»; o texto fica igual.
 */
fun shiftWebVtt(vtt: String, delayMs: Long): String {
    if (delayMs == 0L) return vtt
    val time = Regex("(?:(\\d{1,2}):)?(\\d{2}):(\\d{2})\\.(\\d{3})")
    return vtt.lineSequence().joinToString("\n") { line ->
        if (!line.contains("-->")) line
        else time.replace(line) { m ->
            val h = m.groupValues[1].toLongOrNull() ?: 0L
            val ms = ((h * 60 + m.groupValues[2].toLong()) * 60 + m.groupValues[3].toLong()) * 1000 + m.groupValues[4].toLong()
            val t = (ms + delayMs).coerceAtLeast(0)
            "%02d:%02d:%02d.%03d".format(t / 3_600_000, (t / 60_000) % 60, (t / 1000) % 60, t % 1000)
        }
    }
}
