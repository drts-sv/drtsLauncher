package com.drts.launcher

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Размытые обои для «настоящего стекла»: считаются один раз на смену обоев. */
object WpBlur {
    var image by mutableStateOf<ImageBitmap?>(null)
        private set
    var areaW by mutableStateOf(0)
    var areaH by mutableStateOf(0)
    private var doneFor = ""

    /** Построить размытый кэш для wp; повторно для тех же обоев не пересчитывается. */
    suspend fun prepare(path: String, wp: ImageBitmap) {
        if (path == doneFor) return
        doneFor = path
        image = withContext(Dispatchers.Default) { runCatching { build(wp) }.getOrNull() }
    }

    fun clear() {
        doneFor = ""
        image = null
    }

    private fun build(wp: ImageBitmap): ImageBitmap {
        val src = wp.asAndroidBitmap()
        val bw = minOf(320, src.width).coerceAtLeast(2)
        val bh = (bw.toLong() * src.height / src.width).toInt().coerceAtLeast(2)
        val small = Bitmap.createScaledBitmap(src, bw, bh, true)
        val n = bw * bh
        val px = IntArray(n)
        small.getPixels(px, 0, bw, 0, 0, bw, bh)
        repeat(3) { boxBlur(px, bw, bh, 5) }
        // фон под обоями затемнён на 42% — повторяем ту же яркость, чтобы стекло совпало с фоном
        for (i in 0 until n) {
            val c = px[i]
            val r = (((c ushr 16) and 0xFF) * 148) / 255
            val g = (((c ushr 8) and 0xFF) * 148) / 255
            val b = ((c and 0xFF) * 148) / 255
            px[i] = -0x1000000 or (r shl 16) or (g shl 8) or b
        }
        val out = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, bw, 0, 0, bw, bh)
        return out.asImageBitmap()
    }

    /** Box-blur в два прохода (горизонталь + вертикаль) с бегущей суммой. */
    private fun boxBlur(px: IntArray, w: Int, h: Int, r: Int) {
        val tmp = IntArray(px.size)
        val n = 2 * r + 1
        for (y in 0 until h) {
            val row = y * w
            var sr = 0
            var sg = 0
            var sb = 0
            for (i in -r..r) {
                val c = px[row + i.coerceIn(0, w - 1)]
                sr += (c ushr 16) and 0xFF
                sg += (c ushr 8) and 0xFF
                sb += c and 0xFF
            }
            for (x in 0 until w) {
                tmp[row + x] = -0x1000000 or ((sr / n) shl 16) or ((sg / n) shl 8) or (sb / n)
                val co = px[row + (x - r).coerceIn(0, w - 1)]
                val ci = px[row + (x + r + 1).coerceIn(0, w - 1)]
                sr += ((ci ushr 16) and 0xFF) - ((co ushr 16) and 0xFF)
                sg += ((ci ushr 8) and 0xFF) - ((co ushr 8) and 0xFF)
                sb += (ci and 0xFF) - (co and 0xFF)
            }
        }
        for (x in 0 until w) {
            var sr = 0
            var sg = 0
            var sb = 0
            for (i in -r..r) {
                val c = tmp[i.coerceIn(0, h - 1) * w + x]
                sr += (c ushr 16) and 0xFF
                sg += (c ushr 8) and 0xFF
                sb += c and 0xFF
            }
            for (y in 0 until h) {
                px[y * w + x] = -0x1000000 or ((sr / n) shl 16) or ((sg / n) shl 8) or (sb / n)
                val co = tmp[(y - r).coerceIn(0, h - 1) * w + x]
                val ci = tmp[(y + r + 1).coerceIn(0, h - 1) * w + x]
                sr += ((ci ushr 16) and 0xFF) - ((co ushr 16) and 0xFF)
                sg += ((ci ushr 8) and 0xFF) - ((co ushr 8) and 0xFF)
                sb += (ci and 0xFF) - (co and 0xFF)
            }
        }
    }
}

/**
 * Рисует в плитке тот кусок размытых обоев, который оказался бы под ней на экране
 * (обои показываются ContentScale.Crop на весь экран). x, y — позиция плитки в корне,
 * aw × ah — размер области обоев (экран) в тех же px.
 */
fun DrawScope.drawTileGlass(img: ImageBitmap, x: Float, y: Float, aw: Float, ah: Float, alpha: Float) {
    val w = size.width
    val h = size.height
    if (aw <= 0f || ah <= 0f || w <= 0f || h <= 0f) return
    val sc = maxOf(aw / img.width.toFloat(), ah / img.height.toFloat())
    val offX = (aw - img.width * sc) / 2f
    val offY = (ah - img.height * sc) / 2f
    val k = sc // dst px на 1 px размытой картинки
    var sx = (x - offX) / sc
    var sy = (y - offY) / sc
    var sw = w / sc
    var sh = h / sc
    var dx = 0f
    var dy = 0f
    if (sx < 0f) {
        dx = -sx * k
        sw += sx
        sx = 0f
    }
    if (sy < 0f) {
        dy = -sy * k
        sh += sy
        sy = 0f
    }
    if (sx + sw > img.width.toFloat()) sw = img.width - sx
    if (sy + sh > img.height.toFloat()) sh = img.height - sy
    if (sw <= 0f || sh <= 0f) return
    drawImage(
        image = img,
        srcOffset = IntOffset(sx.roundToInt(), sy.roundToInt()),
        srcSize = IntSize(sw.roundToInt().coerceAtLeast(1), sh.roundToInt().coerceAtLeast(1)),
        dstOffset = IntOffset(dx.roundToInt(), dy.roundToInt()),
        dstSize = IntSize((sw * k).roundToInt().coerceAtLeast(1), (sh * k).roundToInt().coerceAtLeast(1)),
        alpha = alpha,
        filterQuality = FilterQuality.Low,
    )
}
