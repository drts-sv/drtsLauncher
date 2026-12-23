package com.drts.launcher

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
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Прямоугольники плиток в координатах окна и снег, накопившийся на каждой из них.
 * Заполняется из onGloballyPositioned в HomeScreen (обычный HashMap: читается из draw-фазы).
 */
object SnowField {
    private val rects = ConcurrentHashMap<Int, Rect>()
    private val snow = ConcurrentHashMap<Int, Float>()

    fun put(key: Int, r: Rect) {
        if (r.width > 4f && r.height > 4f) rects[key] = r
    }

    fun drop(key: Int) {
        rects.remove(key)
        snow.remove(key)
    }

    fun clear() {
        rects.clear()
        snow.clear()
    }

    fun entries(): List<Pair<Int, Rect>> = rects.map { it.key to it.value }

    /** Снежинка легла на плитку — сугроб подрос (не выше cap). */
    fun addSnow(key: Int, amount: Float, cap: Float) {
        val cur = snow[key] ?: 0f
        snow[key] = (cur + amount).coerceAtMost(cap)
    }

    fun snowOf(key: Int): Float = snow[key] ?: 0f

    /** Сугробы тают: h -= rate * dt; растаявшие убираются. */
    fun melt(dt: Float, rate: Float) {
        if (dt <= 0f) return
        for (k in snow.keys.toList()) {
            val v = (snow[k] ?: 0f) - rate * dt
            if (v <= 0.05f) snow.remove(k) else snow[k] = v
        }
    }
}

private class Flake {
    var x = 0f
    var y = 0f
    var r = 0f
    var vy = 0f
    var vx = 0f
    var phase = 0f
    var alpha = 0f
    var star = false
    var inited = false
}

/**
 * Снег на главном экране: снежинки падают, садясь на плитку — тают в сугроб на её верхней
 * грани. Сугробы растут от новых снежинок и медленно тают. Отключается в настройках.
 */
@Composable
fun SnowOverlay(modifier: Modifier = Modifier) {
    if (!Prefs.snow) return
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
        val dt = if (prev == 0L) 0f else ((t - prev) / 1_000_000_000f).coerceIn(0f, 0.05f)
        val seconds = t / 1_000_000_000f
        val plaques = SnowField.entries()

        if (prev == 0L) {
            for (f in flakes) spawn(f, w, h, Random.nextFloat() * h)
        }

        for (f in flakes) {
            if (!f.inited) { spawn(f, w, h, 0f); f.inited = true }
            if (dt > 0f) {
                f.y += f.vy * dt
                f.x += (f.vx + sin(seconds * 1.3f + f.phase) * w * 0.022f) * dt
                var landed = false
                for ((key, rc) in plaques) {
                    if (f.x >= rc.left && f.x <= rc.right && f.y >= rc.top && f.y <= rc.bottom) {
                        val cap = (rc.height * 0.10f).coerceIn(3f, 16f)
                        SnowField.addSnow(key, f.r * 1.2f, cap)
                        landed = true
                        break
                    }
                }
                if (landed || f.y > h + f.r * 2f) spawn(f, w, h, -f.r * 3f)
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

        // сугробы на плитках: цепочка комков вдоль верхней грани, выше в центре
        if (dt > 0f) SnowField.melt(dt, 0.55f)
        for ((key, rc) in plaques) {
            val sh = SnowField.snowOf(key)
            if (sh <= 0.5f) continue
            val cx = rc.left + rc.width / 2f
            val span = rc.width * 0.88f
            val n = 9
            val k = (0.65f + 0.35f * (sh / 16f)).coerceAtMost(1f)
            for (i in 0 until n) {
                val u = i / (n - 1f) - 0.5f // -0.5..0.5
                val x = cx + u * span
                val prof = (1f - (u * 2f) * (u * 2f)).coerceAtLeast(0f).pow(0.7f)
                val rr = sh * (0.22f + 0.78f * prof)
                if (rr <= 0.3f) continue
                drawCircle(
                    white.copy(alpha = k * (0.45f + 0.5f * prof)),
                    rr,
                    Offset(x, rc.top + rr * 0.25f),
                )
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
    f.inited = true
}
