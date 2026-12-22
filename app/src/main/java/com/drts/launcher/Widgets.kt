package com.drts.launcher

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Состояние «удержания OK» для D-pad. */
class Press {
    var job: Job? = null
    var at: Long = 0L
    var longFired: Boolean = false
}

/** Тикающие миллисекунды для часов. */
@Composable
fun rememberTicker(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000L - (now % 1000L) + 30L)
        }
    }
    return now
}

/** На ТВ первый кадр может не отдать фокус — просим, пока не придёт. */
@Composable
fun grabRootFocus(fr: FocusRequester) {
    LaunchedEffect(Unit) {
        repeat(25) {
            try {
                fr.requestFocus()
            } catch (_: Exception) {
            }
            delay(150)
        }
    }
}

/** Формы карточек на главном: ключ prefs → название в настройках. */
val CARD_SHAPES = listOf(
    "rounded" to "Прямоугольные со скруглением",
    "rect" to "Прямоугольные",
    "trapezoid" to "Трапецией",
    "irregular" to "Неправильные",
)

/** Многоугольник со скруглёнными вершинами — без резких углов. */
private fun Path.polyRounded(pts: List<Offset>, radius: Float) {
    val n = pts.size
    fun unit(p: Offset, q: Offset): Pair<Float, Float> {
        val dx = q.x - p.x
        val dy = q.y - p.y
        val len = kotlin.math.hypot(dx, dy).coerceAtLeast(0.001f)
        return (dx / len) to (dy / len)
    }
    fun start(i: Int): Pair<Float, Float> {
        val p = pts[i]
        val (ux, uy) = unit(p, pts[(i - 1 + n) % n])
        return (p.x + ux * radius) to (p.y + uy * radius)
    }
    val s = start(0)
    moveTo(s.first, s.second)
    for (i in 0 until n) {
        val p = pts[i]
        val (ux, uy) = unit(p, pts[(i + 1) % n])
        quadraticTo(p.x, p.y, p.x + ux * radius, p.y + uy * radius)
        val t = start((i + 1) % n)
        lineTo(t.first, t.second)
    }
    close()
}

/** Блик стекла на плитке: светлее сверху, почти незаметный снизу. */
private val GlassSheen = Brush.verticalGradient(
    0f to Color.White.copy(alpha = 0.22f),
    0.5f to Color.White.copy(alpha = 0.06f),
    1f to Color.White.copy(alpha = 0.02f),
)

/** Форма карточки по ключу из настроек. flip — перевёрнутая трапеция (чередование через одну). */
fun cardShape(kind: String, flip: Boolean = false): Shape = when (kind) {
    "rect" -> RectangleShape
    // трапеция: верх уже низа, боковые стороны наклонены; flip — перевёрнутая
    "trapezoid" -> GenericShape { s, _ ->
        val w = s.width
        val h = s.height
        val r = minOf(w, h) * 0.06f
        val pts = if (flip) {
            listOf(Offset(0f, 0f), Offset(w, 0f), Offset(w * 0.90f, h), Offset(w * 0.10f, h))
        } else {
            listOf(Offset(w * 0.10f, 0f), Offset(w * 0.90f, 0f), Offset(w, h), Offset(0f, h))
        }
        polyRounded(pts, r)
    }
    // неправильный многоугольник со скошенными углами
    "irregular" -> GenericShape { s, _ ->
        val w = s.width
        val h = s.height
        val r = minOf(w, h) * 0.06f
        polyRounded(
            listOf(
                Offset(w * 0.07f, h * 0.09f),
                Offset(w * 0.74f, 0f),
                Offset(w, h * 0.18f),
                Offset(w * 0.93f, h * 0.88f),
                Offset(w * 0.28f, h),
                Offset(0f, h * 0.78f),
            ),
            r,
        )
    }
    else -> RoundedCornerShape(14.dp)
}

/** Обводка карточки поверх содержимого, с антиалиасингом (border по контуру даёт «лесенку»). */
private fun Modifier.cardOutline(color: Color, shape: Shape, width: Dp): Modifier = drawWithContent {
    drawContent()
    val outline = shape.createOutline(size, layoutDirection, this)
    drawOutline(
        outline, color,
        style = Stroke(width.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}

/** Заливка формы карточки с антиалиасингом (clip+background режет наклонные грани «лесенкой»). */
private fun Modifier.cardBg(color: Color, shape: Shape): Modifier = drawBehind {
    val outline = shape.createOutline(size, layoutDirection, this)
    if (outline is Outline.Generic) drawPath(outline.path, color) else drawOutline(outline, color)
}

/**
 * Маска содержимого по форме с антиалиасингом: контент рисуется в слое и вырезается
 * DstIn-путём (clipPath режет аппаратно без сглаживания — на наклонных гранях «лесенка»).
 * Прямоугольные формы идут без слоя — у них грани ровные.
 */
private fun Modifier.clipAA(shape: Shape): Modifier = drawWithContent {
    val outline = shape.createOutline(size, layoutDirection, this)
    if (outline !is Outline.Generic) {
        drawContent()
        return@drawWithContent
    }
    drawContext.canvas.saveLayer(Rect(0f, 0f, size.width, size.height), Paint())
    drawContent()
    drawPath(outline.path, Color.Black, style = Fill, blendMode = BlendMode.DstIn)
    drawContext.canvas.restore()
}

/** Мягкое сияние вокруг выделенной карточки: несколько контуров формы с затуханием. */
private fun Modifier.cardGlow(alpha: () -> Float, color: Color, shape: Shape): Modifier = drawBehind {
    val a0 = alpha()
    if (a0 <= 0.01f) return@drawBehind
    val outline = shape.createOutline(size, layoutDirection, this)
    val layers = listOf(22.dp to 0.08f, 12.dp to 0.14f, 5.dp to 0.30f)
    for ((w, a) in layers) {
        drawOutline(outline, color.copy(alpha = a * a0), style = Stroke(width = w.toPx()))
    }
}

/** Карточка приложения в стиле Android TV: баннер 16:10 ( или иконка на градиенте ) и подпись под ней. */
@Composable
fun AppTile(
    entry: AppEntry,
    focused: Boolean,
    theme: BgTheme,
    accent: Accent,
    showLabel: Boolean,
    small: Boolean = false,
    badge: String? = null,
    moving: Boolean = false,
    flip: Boolean = false,
) {
    val ctx = LocalContext.current
    val bmp by produceState<ImageBitmap?>(initialValue = AppsRepo.cached(entry.comp), entry.comp) {
        if (value == null) value = withContext(Dispatchers.IO) { AppsRepo.icon(ctx, entry) }
    }
    val banner by produceState<ImageBitmap?>(
        initialValue = AppsRepo.cachedBanner(entry.comp),
        entry.comp,
    ) {
        if (value == null) value = withContext(Dispatchers.IO) { AppsRepo.banner(ctx, entry) }
    }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.07f else 1f,
        animationSpec = tween(150),
        label = "tileScale",
    )
    val glow by animateFloatAsState(
        targetValue = if (focused || moving) 1f else 0f,
        animationSpec = tween(150),
        label = "tileGlow",
    )
    // «дыхание» сияния: плавное нарастание и угасание
    val pulse = rememberInfiniteTransition(label = "pulse").animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1300, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "glowPulse",
    )
    val shape = remember(Prefs.cardShape, flip) { cardShape(Prefs.cardShape, flip) }
    val ca = Prefs.cardAlpha.coerceIn(0, 100) / 100f
    val glass = Prefs.glassMode >= 1
    val blurBg = Prefs.glassMode >= 2
    var tilePos by remember { mutableStateOf(Offset.Zero) }
    val bg by animateColorAsState(
        targetValue = if (blurBg) Color.Transparent
                      else if (focused) theme.panelHi.copy(alpha = (ca + 0.25f).coerceAtMost(1f))
                      else theme.panel.copy(alpha = ca),
        animationSpec = tween(150),
        label = "tileBg",
    )
    val bd by animateColorAsState(
        targetValue = if (focused) accent.color
                      else Color.White.copy(alpha = if (glass || blurBg) 0.28f else 0.10f),
        animationSpec = tween(150),
        label = "tileBd",
    )
    Column(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 10f)
                .onGloballyPositioned { tilePos = it.positionInRoot() }
                .cardGlow({ glow * pulse.value }, accent.color, shape)
                .cardBg(bg, shape)
                .cardOutline(bd, shape, if (focused || moving) (if (moving) 3.dp else 2.dp) else 1.dp)
                .clipAA(shape),
        ) {
            if (blurBg) {
                Canvas(Modifier.matchParentSize()) {
                    val img = WpBlur.image
                    if (img != null) {
                        drawTileGlass(img, tilePos.x, tilePos.y, WpBlur.areaW.toFloat(), WpBlur.areaH.toFloat(), ca)
                    }
                }
            }
            if (banner != null) {
                Image(
                    bitmap = banner!!,
                    contentDescription = entry.label,
                    // прозрачность карточки действует и на баннер: иначе он закрывает фон
                    modifier = Modifier.fillMaxSize().graphicsLayer { alpha = ca },
                    contentScale = ContentScale.Crop,
                )
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    theme.panelHi.copy(alpha = 0.95f * ca),
                                    theme.panel.copy(alpha = 0.75f * ca),
                                )
                            )
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (bmp != null) {
                        Image(
                            bitmap = bmp!!,
                            contentDescription = entry.label,
                            modifier = Modifier.size(if (small) 40.dp else 50.dp),
                            contentScale = ContentScale.Fit,
                        )
                    } else {
                        Text(
                            entry.label.take(1).uppercase(),
                            color = theme.text,
                            fontSize = if (small) 18.sp else 22.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            if (badge != null) {
                Text(
                    badge,
                    color = accent.color,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                )
            }
            if (moving) {
                Text(
                    "↔ перемещение",
                    color = accent.color,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.BottomStart).padding(6.dp),
                )
            }
            // блик стекла — поверх баннера и иконки
            if (glass) Box(Modifier.matchParentSize().background(GlassSheen))
        }
        if (showLabel) {
            Spacer(Modifier.height(4.dp))
            OutlineText(
                entry.label,
                color = if (focused) theme.text else theme.text2,
                fontSize = 13.sp,
                fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Плитка-действие (Приложения и т.п.) в том же стиле. */
@Composable
fun ActionTile(
    title: String,
    focused: Boolean,
    theme: BgTheme,
    accent: Accent,
    showLabel: Boolean,
    cellW: Dp,
    flip: Boolean = false,
) {
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.08f else 1f,
        animationSpec = tween(150),
        label = "actScale",
    )
    val glow by animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = tween(150),
        label = "actGlow",
    )
    val pulse = rememberInfiniteTransition(label = "pulse").animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1300, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "glowPulse",
    )
    val shape = remember(Prefs.cardShape, flip) { cardShape(Prefs.cardShape, flip) }
    val ca = Prefs.cardAlpha.coerceIn(0, 100) / 100f
    val glass = Prefs.glassMode >= 1
    val blurBg = Prefs.glassMode >= 2
    var tilePos by remember { mutableStateOf(Offset.Zero) }
    val bg by animateColorAsState(
        targetValue = if (blurBg) Color.Transparent
                      else if (focused) theme.panelHi.copy(alpha = (ca + 0.25f).coerceAtMost(1f))
                      else theme.panel.copy(alpha = ca),
        animationSpec = tween(150),
        label = "actBg",
    )
    val bd by animateColorAsState(
        targetValue = if (focused) accent.color
                      else Color.White.copy(alpha = if (glass || blurBg) 0.28f else 0.10f),
        animationSpec = tween(150),
        label = "actBd",
    )
    Column(
        Modifier
            .width(cellW)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .width(cellW)
                .height(cellW * 10f / 16f)
                .onGloballyPositioned { tilePos = it.positionInRoot() }
                .cardGlow({ glow * pulse.value }, accent.color, shape)
                .cardBg(bg, shape)
                .cardOutline(bd, shape, if (focused) 2.dp else 1.dp)
                .clipAA(shape),
            contentAlignment = Alignment.Center,
        ) {
            if (blurBg) {
                Canvas(Modifier.matchParentSize()) {
                    val img = WpBlur.image
                    if (img != null) {
                        drawTileGlass(img, tilePos.x, tilePos.y, WpBlur.areaW.toFloat(), WpBlur.areaH.toFloat(), ca)
                    }
                }
            }
            AllAppsGlyph(
                color = (if (focused) accent.color else theme.text2).copy(alpha = if (focused) 0.55f else 0.35f),
                modifier = Modifier.fillMaxSize().padding(8.dp),
            )
            if (glass) Box(Modifier.matchParentSize().background(GlassSheen))
        }
        if (showLabel) {
            Spacer(Modifier.height(4.dp))
            OutlineText(
                title,
                color = if (focused) theme.text else theme.text2,
                fontSize = 13.sp,
                fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Три пульсирующие точки — индикатор, пока формируются карточки при загрузке. */
@Composable
fun LoadingDots(color: Color) {
    val t = rememberInfiniteTransition(label = "dots")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        repeat(3) { i ->
            val a by t.animateFloat(
                initialValue = 0.25f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(600, delayMillis = i * 180),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "dot$i",
            )
            Box(
                Modifier
                    .size(14.dp)
                    .graphicsLayer {
                        scaleX = 0.7f + 0.3f * a
                        scaleY = 0.7f + 0.3f * a
                        alpha = a
                    }
                    .clip(RoundedCornerShape(50))
                    .background(color),
            )
        }
    }
}

/** Иконка «Все приложения» — lucide layout-grid: 2×2 скруглённых квадрата контуром. */
@Composable
private fun AllAppsGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val side = minOf(this.size.width, this.size.height)
        val ox = (this.size.width - side) / 2f
        val oy = (this.size.height - side) / 2f
        val u = side / 24f
        val sw = Stroke(width = 2f * u, cap = StrokeCap.Round)
        for ((cx, cy) in listOf(3f to 3f, 14f to 3f, 14f to 14f, 3f to 14f)) {
            drawRoundRect(
                color = color,
                topLeft = Offset(ox + cx * u, oy + cy * u),
                size = Size(7f * u, 7f * u),
                cornerRadius = CornerRadius(u, u),
                style = sw,
            )
        }
    }
}

/** Значок сети по типу подключения: вилка Ethernet, дуги Wi-Fi или перечёркнутый. */
@Composable
fun NetGlyph(net: NetInfo, color: Color, size: Dp = 24.dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val c = if (net.connected) color else color.copy(alpha = 0.45f)
        val stroke = Stroke(width = w * 0.11f, cap = StrokeCap.Round)
        if (net.connected && (net.kind == "Ethernet")) {
            // стилизованный разъём RJ-45: контур гнезда и контакты (без кабеля)
            val sw = w * 0.085f
            drawRoundRect(
                color = c,
                topLeft = Offset(w * 0.10f, h * 0.26f),
                size = Size(w * 0.80f, h * 0.58f),
                cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
                style = Stroke(width = sw),
            )
            // контакты внутри порта
            for (i in 0 until 4) {
                val x = w * (0.28f + 0.147f * i)
                drawLine(c, Offset(x, h * 0.38f), Offset(x, h * 0.52f), sw * 0.9f, StrokeCap.Round)
            }
            // «защёлка» сверху
            drawLine(c, Offset(w * 0.38f, h * 0.26f), Offset(w * 0.38f, h * 0.14f), sw, StrokeCap.Round)
            drawLine(c, Offset(w * 0.62f, h * 0.26f), Offset(w * 0.62f, h * 0.14f), sw, StrokeCap.Round)
            drawLine(c, Offset(w * 0.38f, h * 0.14f), Offset(w * 0.62f, h * 0.14f), sw, StrokeCap.Round)
            return@Canvas
        }
        val cx = w / 2f
        val cy = h * 0.84f
        for (i in 0..2) {
            val r = w * (0.20f + 0.26f * i)
            drawArc(
                color = c,
                startAngle = -140f,
                sweepAngle = 100f,
                useCenter = false,
                topLeft = Offset(cx - r, cy - r),
                size = Size(r * 2, r * 2),
                style = stroke,
            )
        }
        drawCircle(color = c, radius = w * 0.07f, center = Offset(cx, cy))
        if (!net.connected) {
            drawLine(
                color = color,
                start = Offset(w * 0.14f, h * 0.12f),
                end = Offset(w * 0.86f, h * 0.88f),
                strokeWidth = w * 0.11f,
                cap = StrokeCap.Round,
            )
        }
    }
}

/** Чип сети в шапке: в обычном состоянии только значок, при фокусе раскрывается (тип + IP). */
@Composable
fun NetChip(net: NetInfo, focused: Boolean, theme: BgTheme, accent: Accent) {
    val bd by animateColorAsState(
        targetValue = if (focused) accent.color else Color.White.copy(alpha = 0.08f),
        animationSpec = tween(150),
        label = "netBd",
    )
    val bg by animateColorAsState(
        targetValue = if (focused) theme.panelHi else theme.panel.copy(alpha = 0.6f),
        animationSpec = tween(150),
        label = "netBg",
    )
    Row(
        Modifier
            .height(46.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .border(if (focused) 2.dp else 1.dp, bd, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NetGlyph(
            net = net,
            color = if (net.connected) accent.color else theme.text2,
            size = 22.dp,
        )
        AnimatedVisibility(
            visible = focused,
            enter = fadeIn(tween(120)) + expandHorizontally(tween(180)),
            exit = fadeOut(tween(80)) + shrinkHorizontally(tween(140)),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        net.kind,
                        color = theme.text,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                    if (net.ip.isNotEmpty()) {
                        Text(
                            net.ip,
                            color = theme.text2,
                            fontSize = 11.sp,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/** Иконка «искры» — очистка/ускорение. */
@Composable
private fun SparkleGlyph(color: Color, size: androidx.compose.ui.unit.Dp = 24.dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        fun star(cx: Float, cy: Float, r: Float) {
            val p = Path()
            p.moveTo(cx, cy - r)
            p.quadraticTo(cx, cy, cx + r, cy)
            p.quadraticTo(cx, cy, cx, cy + r)
            p.quadraticTo(cx, cy, cx - r, cy)
            p.quadraticTo(cx, cy, cx, cy - r)
            p.close()
            drawPath(p, color)
        }
        star(w * 0.44f, h * 0.56f, w * 0.40f)
        star(w * 0.80f, h * 0.22f, w * 0.17f)
    }
}

/** Кнопка очистки памяти в шапке: в обычном состоянии значок, при фокусе раскрывается с пояснением. */
@Composable
fun CleanChip(focused: Boolean, theme: BgTheme, accent: Accent, busy: Boolean = false) {
    val bd by animateColorAsState(
        targetValue = if (focused) accent.color else Color.White.copy(alpha = 0.08f),
        animationSpec = tween(150),
        label = "cleanBd",
    )
    val bg by animateColorAsState(
        targetValue = if (focused) theme.panelHi else theme.panel.copy(alpha = 0.6f),
        animationSpec = tween(150),
        label = "cleanBg",
    )
    Row(
        Modifier
            .height(46.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .border(if (focused) 2.dp else 1.dp, bd, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SparkleGlyph(color = if (focused) accent.color else theme.text2, size = 24.dp)
        AnimatedVisibility(
            visible = focused,
            enter = fadeIn(tween(120)) + expandHorizontally(tween(180)),
            exit = fadeOut(tween(80)) + shrinkHorizontally(tween(140)),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        if (busy) "Очистка…" else "Очистка памяти",
                        color = theme.text,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                    Text(
                        if (busy) "закрываю фоновые" else "закрыть фоновые приложения",
                        color = theme.text2,
                        fontSize = 11.sp,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** Кнопка-шестерёнка настроек в шапке. */
@Composable
fun GearButton(focused: Boolean, theme: BgTheme, accent: Accent) {
    val bd by animateColorAsState(
        targetValue = if (focused) accent.color else Color.White.copy(alpha = 0.08f),
        animationSpec = tween(150),
        label = "gearBd",
    )
    Box(
        Modifier
            .size(46.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (focused) theme.panelHi else theme.panel.copy(alpha = 0.6f))
            .border(if (focused) 2.dp else 1.dp, bd, RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.Settings,
            contentDescription = "Настройки",
            tint = if (focused) accent.color else theme.text2,
            modifier = Modifier.size(24.dp),
        )
    }
}

/** Текст с тонкой чёрной обводкой — не пропадает на светлых обоях. */
@Composable
fun OutlineText(
    text: String,
    color: Color,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
    textAlign: TextAlign? = null,
    overflow: TextOverflow = TextOverflow.Clip,
) {
    val w = (fontSize.value * 0.06f).coerceAtLeast(2f)
    val strokeStyle = LocalTextStyle.current.merge(TextStyle(drawStyle = Stroke(width = w)))
    Box(modifier, contentAlignment = Alignment.Center) {
        Text(
            text = text,
            color = Color.Black.copy(alpha = 0.85f),
            fontSize = fontSize,
            fontWeight = fontWeight,
            lineHeight = lineHeight,
            maxLines = maxLines,
            textAlign = textAlign,
            overflow = overflow,
            style = strokeStyle,
        )
        Text(
            text = text,
            color = color,
            fontSize = fontSize,
            fontWeight = fontWeight,
            lineHeight = lineHeight,
            maxLines = maxLines,
            textAlign = textAlign,
            overflow = overflow,
        )
    }
}

@Composable
fun HintBar(text: String, theme: BgTheme) {
    OutlineText(
        text,
        color = theme.text2.copy(alpha = 0.75f),
        fontSize = 13.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 6.dp),
    )
}
