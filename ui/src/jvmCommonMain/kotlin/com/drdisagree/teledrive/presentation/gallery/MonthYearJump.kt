package com.drdisagree.teledrive.presentation.gallery

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drdisagree.teledrive.domain.model.GalleryDay
import java.time.Instant
import java.time.Month
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** Mês e ano de um dia da galeria (no fuso do telemóvel). */
internal fun yearMonthOf(dayStartMillis: Long): YearMonth =
    YearMonth.from(Instant.ofEpochMilli(dayStartMillis).atZone(ZoneId.systemDefault()))

private fun monthName(month: Month, style: TextStyle): String =
    month.getDisplayName(style, Locale.getDefault()).trimEnd('.')
        .replaceFirstChar { it.titlecase(Locale.getDefault()) }

/**
 * Aviso «mês ano» no topo da galeria, com o mês das fotos que estão no ecrã.
 * Tocar abre o seletor de mês e ano (como o do Portal das Finanças, mas só com
 * as vistas dos meses e dos anos) e salta para o primeiro dia desse mês.
 *
 * [days] vem pela ordem da galeria; [dayStarts] é o índice da lista onde cada
 * dia começa (cabeçalho do dia).
 */
@Composable
internal fun MonthYearJump(
    days: List<GalleryDay>,
    dayStarts: IntArray,
    firstVisibleIndex: Int,
    visible: Boolean,
    onJump: (index: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (days.isEmpty()) return
    val months = remember(days) { days.map { yearMonthOf(it.dayStartMillis) } }
    val available = remember(months) { months.toSet() }
    var dayIdx = 0
    run {
        var low = 0
        var high = dayStarts.lastIndex
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (dayStarts[mid] <= firstVisibleIndex) low = mid else high = mid - 1
        }
        dayIdx = low
    }
    val current = months.getOrNull(dayIdx) ?: return
    var picking by remember { mutableStateOf(false) }

    AnimatedVisibility(visible = visible || picking, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            shadowElevation = 4.dp,
            modifier = Modifier.clip(RoundedCornerShape(50)).clickable { picking = true },
        ) {
            Text(
                "${monthName(current.month, TextStyle.FULL_STANDALONE)} ${current.year}",
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
            )
        }
    }

    if (picking) {
        MonthYearPicker(
            initial = current,
            available = available,
            onDismiss = { picking = false },
            onPick = { ym ->
                picking = false
                // Primeiro dia (pela ordem da galeria) desse mês; senão o mais próximo.
                val exact = months.indexOfFirst { it == ym }
                val target = if (exact >= 0) exact else months.indices.minByOrNull {
                    kotlin.math.abs(months[it].year * 12 + months[it].monthValue - (ym.year * 12 + ym.monthValue))
                } ?: 0
                onJump(dayStarts.getOrElse(target) { 0 })
            },
        )
    }
}

/** Seletor só com meses (grelha Jan–Dez com « ano ») e anos (década). */
@Composable
private fun MonthYearPicker(
    initial: YearMonth,
    available: Set<YearMonth>,
    onDismiss: () -> Unit,
    onPick: (YearMonth) -> Unit,
) {
    var year by remember { mutableIntStateOf(initial.year) }
    var showYears by remember { mutableStateOf(false) }
    val yearsWithPhotos = remember(available) { available.map { it.year }.toSet() }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("✕") } },
        text = {
            Column(Modifier.fillMaxWidth()) {
                val decade = year - year % 10
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = { if (showYears) year -= 10 else year -= 1 }) { Text("«", fontSize = 20.sp) }
                    Text(
                        if (showYears) "$decade-${decade + 9}" else "$year",
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = !showYears) { showYears = true }
                            .padding(vertical = 6.dp),
                    )
                    TextButton(onClick = { if (showYears) year += 10 else year += 1 }) { Text("»", fontSize = 20.sp) }
                }
                if (showYears) {
                    // 12 casas: o ano antes da década, os 10 da década e o seguinte (a cinzento).
                    val cells = (decade - 1..decade + 10).toList()
                    Grid(cells.chunked(4)) { y ->
                        Cell(
                            text = "$y",
                            selected = y == year,
                            hasPhotos = y in yearsWithPhotos,
                            dim = y < decade || y > decade + 9,
                        ) { year = y; showYears = false }
                    }
                } else {
                    Grid(Month.entries.chunked(4)) { m ->
                        val ym = YearMonth.of(year, m)
                        Cell(
                            text = monthName(m, TextStyle.SHORT_STANDALONE),
                            selected = ym == initial,
                            hasPhotos = ym in available,
                            dim = false,
                        ) { onPick(ym) }
                    }
                }
            }
        },
    )
}

@Composable
private fun <T> Grid(rows: List<List<T>>, cell: @Composable (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 8.dp)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                row.forEach { item -> Box(Modifier.weight(1f)) { cell(item) } }
            }
        }
    }
}

/** Uma casa do seletor: os meses/anos com fotos ficam a cheio; sem fotos, mais claros. */
@Composable
private fun Cell(text: String, selected: Boolean, hasPhotos: Boolean, dim: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val bg = when {
        selected -> colors.primary
        hasPhotos -> colors.secondaryContainer
        else -> colors.surface
    }
    val fg = when {
        selected -> colors.onPrimary
        dim || !hasPhotos -> colors.onSurface.copy(alpha = 0.45f)
        else -> colors.onSecondaryContainer
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .clickable(onClick = onClick),
    ) {
        Text(text, color = fg, fontSize = 15.sp, fontWeight = if (hasPhotos) FontWeight.SemiBold else FontWeight.Normal)
    }
}
