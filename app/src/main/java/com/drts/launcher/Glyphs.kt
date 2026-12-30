package com.drts.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/**
 * Векторные иконки меню настроек и метёлка очистки.
 * Рисуются в сетке 100×100 штрихом (без шрифтов), чтобы не тянуть material-icons-extended
 * и не раздувать APK.
 */
@Composable
fun Glyph(key: String, color: Color, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val u = this.size.width / 100f
        val sw = 8f * u
        val st = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun o(x: Float, y: Float) = Offset(x * u, y * u)
        fun ln(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(color, o(x1, y1), o(x2, y2), sw, StrokeCap.Round)
        fun rect(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawRect(color, o(x1, y1), Size((x2 - x1) * u, (y2 - y1) * u), style = st)
        fun rectF(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawRect(color, o(x1, y1), Size((x2 - x1) * u, (y2 - y1) * u))
        fun circ(cx: Float, cy: Float, r: Float) = drawCircle(color, r * u, o(cx, cy), style = st)
        fun disc(cx: Float, cy: Float, r: Float) = drawCircle(color, r * u, o(cx, cy))
        fun poly(vararg p: Float, close: Boolean = false, fill: Boolean = false) {
            val path = Path()
            var i = 0
            while (i + 1 < p.size) {
                if (i == 0) path.moveTo(p[0] * u, p[1] * u) else path.lineTo(p[i] * u, p[i + 1] * u)
                i += 2
            }
            if (close) path.close()
            if (fill) drawPath(path, color) else drawPath(path, color, style = st)
        }
        fun arc(cx: Float, cy: Float, r: Float, start: Float, sweep: Float) =
            drawArc(color, start, sweep, false, o(cx - r, cy - r), Size(2 * r * u, 2 * r * u), style = st)

        when (key) {
            // шестерёнка
            "system" -> {
                circ(50f, 50f, 20f)
                disc(50f, 50f, 7f)
                for (a in 0 until 8) {
                    val r = Math.toRadians(a * 45.0)
                    ln(
                        50f + 26f * cos(r).toFloat(), 50f + 26f * sin(r).toFloat(),
                        50f + 40f * cos(r).toFloat(), 50f + 40f * sin(r).toFloat(),
                    )
                }
            }
            // круг, половина залита
            "theme" -> {
                circ(50f, 50f, 32f)
                drawArc(
                    color, 90f, 180f, true,
                    o(18f, 18f), Size(64f * u, 64f * u),
                )
            }
            // капля
            "accent" -> {
                disc(50f, 62f, 22f)
                poly(50f, 16f, 68f, 50f, 32f, 50f, close = true, fill = true)
            }
            // часы
            "clock" -> {
                circ(50f, 50f, 32f)
                ln(50f, 50f, 50f, 28f)
                ln(50f, 50f, 68f, 60f)
            }
            // календарь
            "date" -> {
                rect(20f, 30f, 80f, 82f)
                ln(20f, 46f, 80f, 46f)
                ln(36f, 18f, 36f, 32f)
                ln(64f, 18f, 64f, 32f)
            }
            // история (дуга со стрелкой)
            "recents" -> {
                arc(50f, 52f, 28f, 30f, 300f)
                poly(76f, 30f, 68f, 18f)
                poly(76f, 30f, 86f, 20f)
            }
            // буква A
            "labels" -> {
                ln(28f, 78f, 50f, 22f)
                ln(50f, 22f, 72f, 78f)
                ln(38f, 60f, 62f, 60f)
            }
            // стрелка к нижней линии
            "bottom" -> {
                ln(20f, 80f, 80f, 80f)
                ln(50f, 18f, 50f, 64f)
                poly(34f, 50f, 50f, 66f, 66f, 50f)
            }
            // сетка 2×2
            "cols" -> {
                rect(20f, 20f, 46f, 46f)
                rect(54f, 20f, 80f, 46f)
                rect(20f, 54f, 46f, 80f)
                rect(54f, 54f, 80f, 80f)
            }
            // ромб
            "shape" -> {
                poly(50f, 16f, 82f, 50f, 50f, 84f, 18f, 50f, close = true)
            }
            // половина залитого квадрата
            "alpha" -> {
                rect(20f, 20f, 80f, 80f)
                poly(24f, 76f, 24f, 24f, 76f, 76f, close = true, fill = true)
            }
            // бокал
            "glass" -> {
                poly(30f, 20f, 70f, 20f, 60f, 62f, 40f, 62f, close = true)
                ln(50f, 62f, 50f, 84f)
                ln(34f, 86f, 66f, 86f)
            }
            // домик
            "ha" -> {
                poly(18f, 52f, 50f, 20f, 82f, 52f)
                poly(28f, 52f, 28f, 80f, 72f, 80f, 72f, 52f)
            }
            // wifi-антенна
            "haServer" -> {
                arc(50f, 72f, 30f, 225f, 90f)
                arc(50f, 72f, 18f, 225f, 90f)
                disc(50f, 72f, 6f)
            }
            // колокольчик
            "haNotify" -> {
                arc(50f, 48f, 24f, 180f, 180f)
                ln(26f, 48f, 22f, 68f)
                ln(74f, 48f, 78f, 68f)
                ln(20f, 68f, 80f, 68f)
                ln(50f, 24f, 50f, 20f)
                disc(50f, 78f, 6f)
            }
            // метёлка
            "clean" -> {
                ln(76f, 12f, 56f, 40f)
                poly(46f, 34f, 68f, 48f, 38f, 88f, 10f, 72f, close = true)
                ln(44f, 48f, 22f, 78f)
                ln(56f, 52f, 32f, 84f)
            }
            // картинка (горы + солнце)
            "wallpaper" -> {
                rect(18f, 26f, 82f, 76f)
                poly(24f, 70f, 40f, 50f, 52f, 64f, 62f, 54f, 76f, 70f)
                disc(64f, 40f, 6f)
            }
            // перечёркнутая картинка
            "wallpaperReset" -> {
                rect(18f, 26f, 82f, 76f)
                ln(22f, 80f, 78f, 22f)
            }
            // круг с крестом
            "recentClear" -> {
                circ(50f, 50f, 32f)
                ln(36f, 36f, 64f, 64f)
                ln(64f, 36f, 36f, 64f)
            }
            // звезда
            "favReset" -> {
                val path = Path()
                for (i in 0 until 10) {
                    val a = Math.toRadians(-90.0 + i * 36.0)
                    val r = if (i % 2 == 0) 34f else 15f
                    val x = (50f + r * cos(a).toFloat()) * u
                    val y = (52f + r * sin(a).toFloat()) * u
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                drawPath(path, color, style = st)
            }
            // вниз в лоток
            "backup" -> {
                ln(50f, 16f, 50f, 58f)
                poly(34f, 44f, 50f, 60f, 66f, 44f)
                poly(20f, 64f, 20f, 82f, 80f, 82f, 80f, 64f)
            }
            // вверх из лотка
            "restore" -> {
                ln(50f, 60f, 50f, 18f)
                poly(34f, 32f, 50f, 16f, 66f, 32f)
                poly(20f, 64f, 20f, 82f, 80f, 82f, 80f, 64f)
            }
            // папка
            "files" -> {
                poly(14f, 30f, 40f, 30f, 48f, 38f, 86f, 38f, 86f, 76f, 14f, 76f, close = true)
            }
            // инфо
            "about" -> {
                circ(50f, 50f, 32f)
                ln(50f, 44f, 50f, 70f)
                disc(50f, 32f, 5f)
            }
            // солнце с облаком — погода
            "weather" -> {
                circ(62f, 34f, 14f)
                for (a in 0 until 8) {
                    val r = Math.toRadians(a * 45.0)
                    ln(62f + cos(r).toFloat() * 21f, 34f + sin(r).toFloat() * 21f,
                       62f + cos(r).toFloat() * 29f, 34f + sin(r).toFloat() * 29f)
                }
                ln(18f, 76f, 70f, 76f)
                circ(32f, 64f, 12f)
                circ(52f, 62f, 14f)
            }
            // домик — город
            "city" -> {
                poly(16f, 82f, 16f, 46f, 50f, 20f, 84f, 46f, 84f, 82f, 16f, 82f)
                ln(50f, 82f, 50f, 62f)
            }
            // капля — осадки
            "rain" -> {
                poly(50f, 16f, 30f, 52f, 50f, 78f, 70f, 52f, 50f, 16f)
                ln(50f, 52f, 50f, 66f)
            }
            // ветер
            "wind" -> {
                ln(18f, 36f, 62f, 36f)
                arc(62f, 24f, 12f, 0f, -200f)
                ln(18f, 56f, 78f, 56f)
                arc(78f, 66f, 10f, 180f, 160f)
                ln(18f, 78f, 48f, 78f)
            }
            // снежинка
            "snow" -> {
                for (a in 0 until 3) {
                    val r = Math.toRadians(a * 60.0)
                    val dx = cos(r).toFloat() * 34f
                    val dy = sin(r).toFloat() * 34f
                    ln(50f - dx, 50f - dy, 50f + dx, 50f + dy)
                }
                for (a in 0 until 6) {
                    val r = Math.toRadians(a * 60.0)
                    val bx = 50f + cos(r).toFloat() * 22f
                    val by = 50f + sin(r).toFloat() * 22f
                    for (s in listOf(-1, 1)) {
                        val r2 = Math.toRadians(a * 60.0 + s * 40.0)
                        ln(bx, by, bx + cos(r2).toFloat() * 12f, by + sin(r2).toFloat() * 12f)
                    }
                }
            }
        }
    }
}
