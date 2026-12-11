package com.drdisagree.teledrive.presentation.music

import kotlinx.coroutines.launch
import android.content.res.Configuration
import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drdisagree.teledrive.domain.model.AppLanguage
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import java.util.Locale
import kotlinx.coroutines.flow.map
import org.koin.compose.koinInject
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** As cores do leitor do Teldra do PC (estilos.css), para o telemóvel ter o mesmo aspeto. */
object TeldraColors {
    val bg = Color(0xFF0D1117)
    val bg2 = Color(0xFF141B24)
    val bg3 = Color(0xFF1C2532)
    val hover = Color(0xFF233042)
    val border = Color(0xFF263244)
    val text = Color(0xFFE6EDF6)
    val muted = Color(0xFF8B9BB4)
    val accent = Color(0xFF3B9EFF)
    val accent2 = Color(0xFF2563EB)
    val accentSoft = Color(0x383B9EFF)      // rgba(59,158,255,.22)
    val accentText = Color(0xFF93C5FD)
    val stop = Color(0xDBDC2626)            // rgba(220,38,38,.86)
    val stopBorder = Color(0xE6F87171)
    val discFrom = Color(0xFF3B9EFF)
    val discTo = Color(0xFF7C3AED)

    /** Fundo da zona da capa: radial-gradient(circle at top,#1d3557,#0d1117). */
    val stage = Brush.verticalGradient(listOf(Color(0xFF1D3557), bg))
    val disc = Brush.linearGradient(listOf(discFrom, discTo))
}

enum class TeldraButtonKind { NORMAL, PLAY, STOP, ON }

/** Botão como os .p-btn do PC: retângulo arredondado com ícone e texto. */
@Composable
fun TeldraButton(
    onClick: () -> Unit,
    kind: TeldraButtonKind = TeldraButtonKind.NORMAL,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    interactionSource: androidx.compose.foundation.interaction.MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val (bg, border, fg) = when (kind) {
        TeldraButtonKind.NORMAL -> Triple(TeldraColors.bg2, TeldraColors.border, TeldraColors.text)
        TeldraButtonKind.PLAY -> Triple(TeldraColors.accent2, TeldraColors.accent, Color.White)
        TeldraButtonKind.STOP -> Triple(TeldraColors.stop, TeldraColors.stopBorder, Color.White)
        TeldraButtonKind.ON -> Triple(TeldraColors.accentSoft, TeldraColors.accent, TeldraColors.accentText)
    }
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(9.dp),
        border = BorderStroke(1.dp, border),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = bg, contentColor = fg),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
        modifier = modifier.height(40.dp),
        interactionSource = interactionSource,
        content = content,
    )
}

/**
 * Anterior/Seguinte que, mantidos premidos, recuam ou avançam rápido na música ou
 * no vídeo (pedido do Bruno). Um toque curto continua a mudar de faixa.
 */
class HoldRepeat internal constructor(
    val source: androidx.compose.foundation.interaction.MutableInteractionSource,
    private val held: androidx.compose.runtime.MutableState<Boolean>,
) {
    /** Para o onClick: só conta como toque se não foi um «manter premido». */
    fun tap(action: () -> Unit) { if (held.value) held.value = false else action() }
}

@Composable
fun rememberHoldRepeat(onTick: () -> Unit): HoldRepeat {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val held = remember { androidx.compose.runtime.mutableStateOf(false) }
    val tick by androidx.compose.runtime.rememberUpdatedState(onTick)
    androidx.compose.runtime.LaunchedEffect(source) {
        var job: kotlinx.coroutines.Job? = null
        source.interactions.collect { interaction ->
            when (interaction) {
                is androidx.compose.foundation.interaction.PressInteraction.Press -> {
                    held.value = false
                    job?.cancel()
                    job = launch {
                        kotlinx.coroutines.delay(HOLD_START_MS)
                        held.value = true
                        while (true) { tick(); kotlinx.coroutines.delay(HOLD_STEP_MS) }
                    }
                }
                is androidx.compose.foundation.interaction.PressInteraction.Release,
                is androidx.compose.foundation.interaction.PressInteraction.Cancel -> job?.cancel()
            }
        }
    }
    return remember(source) { HoldRepeat(source, held) }
}

/** A cada 0,2 s salta 5 s: cerca de 25× a velocidade normal. */
const val HOLD_SEEK_MS = 5_000L
private const val HOLD_START_MS = 450L
private const val HOLD_STEP_MS = 200L

@Composable
fun TeldraButtonText(text: String, bold: Boolean = false) {
    Text(text, fontSize = 13.sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
}

// ------------------------------------------------------------------ língua

/**
 * Os textos do leitor seguem a língua escolhida nas Definições da app (e não só
 * a do telemóvel), como o resto da interface.
 */
val LocalMusicResources = staticCompositionLocalOf<Resources?> { null }

@Composable
fun ProvideMusicLanguage(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val settings = koinInject<SettingsRepository>()
    val language by remember { settings.preferences.map { it.language } }
        .collectAsStateWithLifecycle(initialValue = AppLanguage.SYSTEM)
    val configuration = LocalConfiguration.current
    val resources = remember(language, configuration) {
        if (language == AppLanguage.SYSTEM) null
        else {
            val config = Configuration(context.resources.configuration)
            config.setLocale(Locale.forLanguageTag(language.code))
            context.createConfigurationContext(config).resources
        }
    }
    CompositionLocalProvider(LocalMusicResources provides resources, content = content)
}

@Composable
fun musicResources(): Resources = LocalMusicResources.current ?: LocalContext.current.resources

@Composable
fun musicString(@StringRes id: Int, vararg args: Any): String {
    LocalConfiguration.current        // volta a ler quando a configuração muda
    val res = musicResources()
    return if (args.isEmpty()) res.getString(id) else res.getString(id, *args)
}

/** Deitado (ou ecrã largo) os botões mostram o nome; ao alto só o ícone. */
@Composable
fun wideLayout(): Boolean {
    val c = LocalConfiguration.current
    return c.orientation == Configuration.ORIENTATION_LANDSCAPE || c.screenWidthDp >= 600
}
