package com.drts.launcher

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Прямоугольники плиток в координатах окна — на них «ложатся» снежинки.
 * Заполняется из onGloballyPositioned в HomeScreen (обычный HashMap: читается из draw-фазы).
 */
object SnowField {
    private val map = ConcurrentHashMap<Int, Rect>()

    fun put(key: Int, r: Rect) {
        if (r.width > 4f && r.height > 4f) map[key] = r
    }

    fun drop(key: Int) { map.remove(key) }

    fun list(): List<Rect> = map.values.toList()

    fun clear() = map.clear()
}

private class Flake {
    var x = 0f
    var y = 0f
    var r = 0f
    var vy = 0f
    var vx = 0f
    var phase = 0f
    var alpha = 0f
    var hold = 0L // 0 — летит; иначе uptime, до которого лежит на плитке
    var star = false
    var inited = false
}

/**
 * Снег на главном экране: снежинки падают, долетая до плитки — задерживаются на ней
 * на пару секунд, потом исчезают и рождаются заново сверху. Отключается в настройках.
 */
@Composable
fun SnowOverlay(modifier: Modifier = Modifier) {
    if (!Prefs.newYearDecor || !newYearSeason()) return
    val flakes = remember { List(56) { Flake() } }
    val clock = remember { LongArray(1) }
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) withFrameNanos { tick = it }
    }
    val white = Color.White
    Canvas(modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        val t = tick
        val prev = clock[0]
        clock[0] = t
        val now = SystemClock.uptimeMillis()
        val dt = if (prev == 0L) 0f else ((t - prev) / 1_000_000_000f).coerceIn(0f, 0.05f)
        val seconds = t / 1_000_000_000f
        val rects = SnowField.list()
        // ветер из погоды (м/с, азимут «откуда дует», 0° — север): сносит снежинки пропорционально
        val windMs = Prefs.weatherWindSpeed.coerceAtLeast(0f)
        val windPx = windMs * h * 0.012f
        val wdir = Math.toRadians(Prefs.weatherWindDir.toDouble().coerceAtLeast(0.0)).toFloat()
        val wx = -sin(wdir) * windPx
        val wy = cos(wdir) * windPx

        if (prev == 0L) {
            for (f in flakes) spawn(f, w, h, Random.nextFloat() * h)
        }

        for (f in flakes) {
            if (!f.inited) { spawn(f, w, h, 0f); f.inited = true }
            if (dt > 0f) {
                if (f.hold == 0L) {
                    f.y += (f.vy + wy).coerceAtLeast(f.vy * 0.4f) * dt
                    f.x += (f.vx + wx + sin(seconds * 1.3f + f.phase) * w * 0.022f) * dt
                    // плитка под снежинкой — задержалась
                    for (rc in rects) {
                        if (f.x >= rc.left && f.x <= rc.right && f.y >= rc.top && f.y <= rc.bottom) {
                            f.hold = now + 5000L + Random.nextLong(7000L)
                            break
                        }
                    }
                    if (f.y > h + f.r * 2f || f.x < -40f || f.x > w + 40f) spawn(f, w, h, -f.r * 3f)
                } else if (now > f.hold) {
                    spawn(f, w, h, -f.r * 3f)
                }
            }
            val p = Offset(f.x, f.y)
            if (f.star) {
                val rr = f.r * 2.1f
                for (k in 0 until 3) {
                    val a = (k * 60f) * (Math.PI / 180f).toFloat() + f.phase * 0.2f
                    val dx = cos(a) * rr
                    val dy = sin(a) * rr
                    drawLine(
                        white.copy(alpha = f.alpha * 0.9f),
                        Offset(p.x - dx, p.y - dy),
                        Offset(p.x + dx, p.y + dy),
                        strokeWidth = f.r * 0.8f,
                        cap = StrokeCap.Round,
                    )
                }
            } else {
                drawCircle(white.copy(alpha = f.alpha), f.r, p)
            }
        }
    }
}

private fun spawn(f: Flake, w: Float, h: Float, y0: Float) {
    f.r = w * (0.0016f + Random.nextFloat() * 0.0026f)
    f.x = Random.nextFloat() * w
    f.y = if (y0 > 0f) y0 else -f.r * 3f
    f.vy = h * (0.045f + Random.nextFloat() * 0.09f)
    f.vx = w * (Random.nextFloat() - 0.5f) * 0.02f
    f.phase = Random.nextFloat() * 6.28f
    f.alpha = 0.30f + Random.nextFloat() * 0.55f
    f.star = Random.nextFloat() < 0.35f
    f.hold = 0L
    f.inited = true
}
