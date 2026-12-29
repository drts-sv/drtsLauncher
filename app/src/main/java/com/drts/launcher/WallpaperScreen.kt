package com.drts.launcher

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Environment
import android.util.LruCache
import android.view.KeyEvent as AK
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class WpItem(val name: String, val path: String, val isDir: Boolean)

data class WpPhoto(val id: String, val thumb: String, val full: String)

private object WpThumbs {
    private val cache = LruCache<String, ImageBitmap>(96)

    fun cached(p: String): ImageBitmap? = cache.get(p)

    fun load(p: String): ImageBitmap? {
        cache.get(p)?.let { return it }
        return try {
            val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(p, b)
            var s = 1
            while (b.outWidth / (s * 2) >= 200 || b.outHeight / (s * 2) >= 200) s *= 2
            val o = BitmapFactory.Options().apply { inSampleSize = s }
            val img = BitmapFactory.decodeFile(p, o)?.asImageBitmap() ?: return null
            cache.put(p, img)
            img
        } catch (_: Exception) {
            null
        }
    }
}

/** Галерея обоев из сети: wallhaven (без ключа), 16:9 от 1920x1080, топ. */
private object WpGallery {
    private const val FEED =
        "https://wallhaven.cc/api/v1/search?categories=100&purity=100&ratios=16x9&atleast=1920x1080&sorting=toplist"
    private val thumbs = LruCache<String, ImageBitmap>(120)
    private val pages = HashMap<Int, List<WpPhoto>>()

    fun thumbCached(u: String): ImageBitmap? = thumbs.get(u)

    fun loadThumb(u: String): ImageBitmap? {
        thumbs.get(u)?.let { return it }
        val b = httpGetBytes(u, 12000, 2 * 1024 * 1024) ?: return null
        val img = try {
            BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap()
        } catch (_: Exception) {
            null
        } ?: return null
        thumbs.put(u, img)
        return img
    }

    fun page(n: Int): List<WpPhoto> {
        pages[n]?.let { return it }
        val txt = httpGetText("$FEED&page=$n") ?: return emptyList()
        val out = mutableListOf<WpPhoto>()
        try {
            val arr = org.json.JSONObject(txt).optJSONArray("data") ?: return emptyList()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                val full = o.optString("path")
                val t = o.optJSONObject("thumbs")
                val th = t?.optString("large")?.takeIf { it.isNotEmpty() }
                    ?: t?.optString("small") ?: ""
                if (id.isNotEmpty() && full.isNotEmpty() && th.isNotEmpty()) out.add(WpPhoto(id, th, full))
            }
        } catch (_: Exception) {
        }
        if (out.isNotEmpty()) pages[n] = out
        return out
    }

    /** Скачать полноразмерное фото в filesDir/wallpapers и поставить обоями. */
    fun apply(ctx: Context, full: String): Boolean {
        val b = httpGetBytes(full, 30000, 16 * 1024 * 1024) ?: return false
        return try {
            val dir = File(ctx.filesDir, "wallpapers").apply { mkdirs() }
            // новое имя на каждый выбор: иначе путь не меняется и закэшированные обои не перезагрузятся
            val dst = File(dir, "wallpaper-${System.currentTimeMillis()}.jpg")
            dir.listFiles()?.forEach { if (it.name != dst.name) it.delete() }
            dst.outputStream().use { it.write(b) }
            Prefs.wallpaper = dst.absolutePath
            Events.settings++
            true
        } catch (_: Exception) {
            false
        }
    }
}

fun hasStoragePerm(ctx: Context): Boolean {
    val granted = try {
        ctx.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    } catch (_: Exception) {
        false
    }
    if (granted) return true
    return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()
}

private fun isImageName(n: String): Boolean {
    val e = n.substringAfterLast('.', "").lowercase()
    return e == "jpg" || e == "jpeg" || e == "png" || e == "webp" || e == "bmp"
}

/** Корни публичных хранилищ: внутренняя память + USB/карты из /storage. */
internal fun storageRoots(): List<WpItem> {
    val out = mutableListOf<WpItem>()
    val emu = Environment.getExternalStorageDirectory()
    out.add(WpItem("Внутренняя память", emu.absolutePath, true))
    val st = File("/storage")
    st.listFiles()?.forEach { f ->
        val n = f.name
        if (n == "emulated" || n == "self") return@forEach
        if (!f.isDirectory) return@forEach
        out.add(WpItem("USB: $n", f.absolutePath, true))
    }
    return out
}

private fun listDir(dir: File): List<WpItem> {
    val files = try {
        dir.listFiles() ?: emptyArray()
    } catch (_: Exception) {
        emptyArray()
    }
    return files
        .asSequence()
        .filter { !it.name.startsWith(".") }
        .filter { it.isDirectory || isImageName(it.name) }
        .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
        .map { WpItem(it.name, it.absolutePath, it.isDirectory) }
        .toList()
}

/** Копирует выбранное фото в приватную папку лончера и ставит обоями. */
fun applyWallpaperFile(ctx: Context, src: String): Boolean {
    return try {
        val dir = File(ctx.filesDir, "wallpapers").apply { mkdirs() }
        val ext = src.substringAfterLast('.', "jpg").lowercase().take(4)
        // новое имя на каждый выбор: иначе путь не меняется и закэшированные обои не перезагрузятся
        val dst = File(dir, "wallpaper-${System.currentTimeMillis()}.$ext")
        dir.listFiles()?.forEach { if (it.name != dst.name) it.delete() }
        File(src).inputStream().use { i -> dst.outputStream().use { o -> i.copyTo(o) } }
        Prefs.wallpaper = dst.absolutePath
        Events.settings++
        true
    } catch (_: Exception) {
        false
    }
}

@Composable
fun WallpaperScreen(theme: BgTheme, accent: Accent) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var granted by remember { mutableStateOf(hasStoragePerm(ctx)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
    }
    LaunchedEffect(Unit) {
        if (!granted) runCatching { ask.launch(Manifest.permission.READ_EXTERNAL_STORAGE) }
    }

    // mode: false — файлы памяти/USB, true — галерея обоев из сети
    var gallery by remember { mutableStateOf(false) }
    var curDir by remember { mutableStateOf<String?>(null) }
    var items by remember { mutableStateOf<List<WpItem>>(emptyList()) }
    var photos by remember { mutableStateOf<List<WpPhoto>>(emptyList()) }
    var page by remember { mutableIntStateOf(1) }
    var loading by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var sel by remember { mutableIntStateOf(0) }
    val cols = if (gallery) 4 else 5
    val count = if (gallery) photos.size else items.size

    LaunchedEffect(curDir, granted, gallery) {
        if (gallery) return@LaunchedEffect
        items = withContext(Dispatchers.IO) {
            if (curDir == null) {
                val roots = mutableListOf(WpItem("Галерея обоев", "gallery://", true))
                if (granted) roots.addAll(storageRoots())
                roots
            } else if (!granted) emptyList()
            else listDir(File(curDir!!))
        }
        sel = 0
    }
    LaunchedEffect(items.size, photos.size) {
        if (count > 0 && sel > count - 1) sel = count - 1
        if (count == 0) sel = 0
    }

    // Галерея: подгрузка страниц при входе и у края списка
    LaunchedEffect(gallery, page) {
        if (!gallery) return@LaunchedEffect
        loading = true
        val list = withContext(Dispatchers.IO) { WpGallery.page(page) }
        photos = if (page <= 1) list else (photos + list).distinctBy { it.id }
        if (photos.isEmpty() && page == 1) page = 1
        loading = false
    }
    LaunchedEffect(sel, photos.size, loading, gallery) {
        if (gallery && !loading && photos.isNotEmpty() && sel >= photos.size - 3) page += 1
    }

    val grid = rememberLazyGridState()
    val focus = remember { FocusRequester() }
    grabRootFocus(focus)
    LaunchedEffect(sel) {
        if (count > 0) runCatching { grid.animateScrollToItem(sel) }
    }

    Box(
        Modifier
            .fillMaxSize()
            .focusRequester(focus)
            .focusable()
            .onPreviewKeyEvent { ev ->
                val kc = ev.nativeKeyEvent.keyCode
                val down = ev.type == KeyEventType.KeyDown
                when (kc) {
                    AK.KEYCODE_DPAD_LEFT -> {
                        if (down && sel > 0) sel--
                        true
                    }
                    AK.KEYCODE_DPAD_RIGHT -> {
                        if (down && sel < count - 1) sel++
                        true
                    }
                    AK.KEYCODE_DPAD_UP -> {
                        if (down) sel = (sel - cols).coerceAtLeast(0)
                        true
                    }
                    AK.KEYCODE_DPAD_DOWN -> {
                        if (down && count > 0) sel = (sel + cols).coerceAtMost(count - 1)
                        true
                    }
                    AK.KEYCODE_DPAD_CENTER, AK.KEYCODE_ENTER, AK.KEYCODE_NUMPAD_ENTER -> {
                        if (down && ev.nativeKeyEvent.repeatCount == 0 && !busy) {
                            if (gallery) {
                                val ph = photos.getOrNull(sel)
                                if (ph != null) {
                                    busy = true
                                    failed = false
                                    scope.launch {
                                        val ok = withContext(Dispatchers.IO) { WpGallery.apply(ctx, ph.full) }
                                        busy = false
                                        if (ok) Ui.screen = Screen.HOME else failed = true
                                    }
                                }
                            } else {
                                val it = items.getOrNull(sel)
                                if (it != null) {
                                    if (it.path == "gallery://") {
                                        gallery = true
                                        sel = 0
                                    } else if (it.isDir) {
                                        if (!granted) {
                                            runCatching { ask.launch(Manifest.permission.READ_EXTERNAL_STORAGE) }
                                        } else {
                                            curDir = it.path
                                        }
                                    } else if (!granted) {
                                        runCatching { ask.launch(Manifest.permission.READ_EXTERNAL_STORAGE) }
                                    } else if (applyWallpaperFile(ctx, it.path)) {
                                        Ui.screen = Screen.HOME
                                    }
                                }
                            }
                        }
                        true
                    }
                    AK.KEYCODE_BACK -> {
                        if (down) {
                            if (gallery) {
                                gallery = false
                                sel = 0
                            } else {
                                val d = curDir
                                if (d == null) {
                                    Ui.screen = Screen.SETTINGS
                                } else {
                                    val p = File(d).parentFile
                                    // выход из корня тома (/storage/emulated/0 → /storage/emulated → корни)
                                    val roots = storageRoots().map { it.path }.toSet() + setOf("/storage")
                                    val pp = p?.absolutePath
                                    curDir = if (pp == null || pp in roots) null else pp
                                }
                            }
                        }
                        true
                    }
                    else -> false
                }
            },
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 24.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Text(
                    when {
                        gallery -> "Обои: галерея"
                        curDir == null -> "Обои: хранилища"
                        else -> "Обои: " + File(curDir!!).name
                    },
                    color = theme.text,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(14.dp))
                Text(
                    when {
                        busy -> "Загрузка обоев…"
                        failed -> "Не удалось скачать обои — проверьте интернет"
                        gallery && loading && photos.isEmpty() -> "Загружаем подборку…"
                        gallery -> "OK — поставить  ·  BACK — назад"
                        !granted && curDir != null -> "Нужен доступ к памяти"
                        else -> "OK — открыть / поставить  ·  BACK — назад"
                    },
                    color = if (busy || failed) accent.color else theme.text2.copy(alpha = 0.75f),
                    fontSize = 13.sp,
                    fontWeight = if (busy) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
            Spacer(Modifier.height(12.dp))
            if (gallery) {
                if (photos.isEmpty()) {
                    Text(
                        if (loading) "Загрузка…" else "Нет обоев — проверьте интернет",
                        color = theme.text2,
                        fontSize = 17.sp,
                        modifier = Modifier.padding(top = 24.dp),
                    )
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(cols),
                        state = grid,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        itemsIndexed(photos, key = { _, p -> "g:" + p.id }) { i, p ->
                            PhotoTile(p, focused = i == sel, theme = theme, accent = accent)
                        }
                    }
                }
            } else if (items.isEmpty()) {
                Text(
                    if (!granted) "Разрешите доступ к файлам, чтобы выбрать обои" else "Здесь нет папок и изображений",
                    color = theme.text2,
                    fontSize = 17.sp,
                    modifier = Modifier.padding(top = 24.dp),
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(cols),
                    state = grid,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    itemsIndexed(items, key = { _, it -> it.path }) { i, it ->
                        WpTile(it, focused = i == sel, theme = theme, accent = accent)
                    }
                }
            }
            HintBar(
                if (gallery) "Встроенная галерея обоев: 16:9, 1920×1080 и выше"
                else "Внутренняя память, USB-накопители: фото JPG/PNG/WEBP/BMP",
                theme,
            )
        }
    }
}

@Composable
private fun tileColors(focused: Boolean, theme: BgTheme, accent: Accent): Triple<Float, Color, Color> {
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.05f else 1f,
        animationSpec = tween(150),
        label = "wpScale",
    )
    val bg by animateColorAsState(
        targetValue = if (focused) theme.panelHi else theme.panel.copy(alpha = 0.6f),
        animationSpec = tween(150),
        label = "wpBg",
    )
    val bd by animateColorAsState(
        targetValue = if (focused) accent.color else Color.White.copy(alpha = 0.08f),
        animationSpec = tween(150),
        label = "wpBd",
    )
    return Triple(scale, bg, bd)
}

@Composable
private fun PhotoTile(p: WpPhoto, focused: Boolean, theme: BgTheme, accent: Accent) {
    val bmp by produceState<ImageBitmap?>(
        initialValue = WpGallery.thumbCached(p.thumb),
        p.thumb,
    ) {
        if (value == null) value = withContext(Dispatchers.IO) { WpGallery.loadThumb(p.thumb) }
    }
    val (scale, bg, bd) = tileColors(focused, theme, accent)
    Column(
        Modifier
            .fillMaxWidth()
            .height(140.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .border(if (focused) 2.dp else 1.dp, bd, RoundedCornerShape(16.dp))
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp!!,
                contentDescription = "обои",
                modifier = Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(10.dp)),
                contentScale = ContentScale.Crop,
            )
        } else {
            Text("фото", color = theme.text2, fontSize = 14.sp)
        }
    }
}

@Composable
private fun WpTile(it: WpItem, focused: Boolean, theme: BgTheme, accent: Accent) {
    val bmp by produceState<ImageBitmap?>(
        initialValue = if (it.isDir) null else WpThumbs.cached(it.path),
        it.path,
    ) {
        if (!it.isDir && value == null) value = withContext(Dispatchers.IO) { WpThumbs.load(it.path) }
    }
    val (scale, bg, bd) = tileColors(focused, theme, accent)
    Column(
        Modifier
            .fillMaxWidth()
            .height(124.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .border(if (focused) 2.dp else 1.dp, bd, RoundedCornerShape(16.dp))
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (it.isDir) {
            Text(
                when {
                    it.path == "gallery://" -> "✦"
                    it.name.startsWith("USB") -> "⏴USB"
                    else -> "▣"
                },
                color = if (focused) accent.color else theme.text2,
                fontSize = 22.sp,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(4.dp))
        } else if (bmp != null) {
            Image(
                bitmap = bmp!!,
                contentDescription = it.name,
                modifier = Modifier.fillMaxWidth().height(78.dp).clip(RoundedCornerShape(10.dp)),
                contentScale = ContentScale.Crop,
            )
            Spacer(Modifier.height(4.dp))
        } else {
            Text("фото", color = theme.text2, fontSize = 14.sp)
            Spacer(Modifier.height(4.dp))
        }
        Text(
            it.name,
            color = if (focused) theme.text else theme.text2,
            fontSize = 12.sp,
            fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}
