package com.drts.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** Высота полосы гирлянды в шапке главного экрана. */
val GARLAND_HEIGHT: Dp = 78.dp

private val GARLAND_COLORS = listOf(
    Color(0xFFFF2F8A), // розовый
    Color(0xFFC23CFF), // фиолетовый
    Color(0xFF4AA8FF), // голубой
    Color(0xFFFFD93B), // жёлтый
    Color(0xFF4DFF7A), // зелёный
    Color(0xFFFF9A3C), // оранжевый
    Color(0xFFFF5A5A), // красный
    Color(0xFFE9FFD0), // белый
    Color(0xFFFFB3D9), // бледно-розовый
    Color(0xFF7DFFD8), // бирюзовый
)

/**
 * Новогодняя гирлянда в верхней части главного экрана: провод с провисанием и
 * цветные шары-лампочки с мерцанием (как на гирлянде из хвои, но без хвои).
 * Показывается только в сезоне (декабрь — 10 января) и при включённом новогоднем декоре.
 */
@Composable
fun GarlandOverlay(modifier: Modifier = Modifier, height: Dp = GARLAND_HEIGHT) {
    if (!Prefs.newYearDecor || !newYearSeason()) return
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) withFrameNanos { tick = it }
    }
    Canvas(modifier.fillMaxWidth().height(height)) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        val t = tick / 1_000_000_000f
        val rnd = Random(20261229)

        val n = (w / (h * 0.62f)).toInt().coerceIn(12, 48)
        val step = w / n
        // провод: провисание тремя дугами
        val path = Path()
        for (i in 0..n) {
            val u = i.toFloat() / n
            val x = u * w
            val y = 0.30f * h + sin(u * PI * 3.1).toFloat() * 0.20f * h
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path,
            color = Color(0xFF20261F).copy(alpha = 0.9f),
            style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = (h * 0.035f).coerceAtLeast(1.5f),
                cap = StrokeCap.Round,
            ),
        )

        // периодическое мерцание: раз в 6 с по гирлянде пробегает волна вспышек
        val cycle = t % 6f
        val wavePhase = cycle / 1.1f
        val waveOn = wavePhase <= 1f

        for (i in 0 until n) {
            val u = (i + 0.5f) / n
            val x = u * w + (rnd.nextFloat() - 0.5f) * step * 0.4f
            val sag = sin(u * PI * 3.1).toFloat()
            val y = 0.30f * h + sag * 0.20f * h + (rnd.nextFloat() - 0.5f) * h * 0.12f
            val r = (0.14f + rnd.nextFloat() * 0.07f) * h
            val color = GARLAND_COLORS[rnd.nextInt(GARLAND_COLORS.size)]
            val phase = rnd.nextFloat() * 6.283f
            val speed = 0.7f + rnd.nextFloat() * 1.4f
            val base = 0.55f + rnd.nextFloat() * 0.35f

            var flick = base + (1f - base) * (0.5f + 0.5f * sin(t * speed + phase))
            if (waveOn) {
                val d = (u - wavePhase) * 5f
                flick = (flick + 0.85f * kotlin.math.exp(-d * d)).coerceAtMost(1f)
            }

            // ореол
            val haloR = r * 2.8f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(color.copy(alpha = 0.42f * flick), Color.Transparent),
                    center = Offset(x, y),
                    radius = haloR,
                ),
                radius = haloR,
                center = Offset(x, y),
            )
            // тело шара: светлее сверху-слева, темнее по краю
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        lerp(color, Color.White, 0.70f),
                        color,
                        lerp(color, Color.Black, 0.45f),
                    ),
                    center = Offset(x - r * 0.30f, y - r * 0.36f),
                    radius = r * 1.15f,
                ),
                radius = r,
                center = Offset(x, y),
                alpha = (0.55f + 0.45f * flick).coerceIn(0f, 1f),
            )
            // блик
            drawCircle(
                color = Color.White.copy(alpha = 0.45f * flick),
                radius = r * 0.26f,
                center = Offset(x - r * 0.34f, y - r * 0.38f),
            )
        }
    }
}
