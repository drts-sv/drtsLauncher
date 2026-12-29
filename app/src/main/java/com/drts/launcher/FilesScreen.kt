package com.drts.launcher

import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.SystemClock
import android.util.LruCache
import android.view.KeyEvent as AK
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/** Элемент файлового менеджера. */
data class FItem(val name: String, val path: String, val isDir: Boolean, val size: Long, val modified: Long)

private val VIDEO_EXT = setOf("mp4", "mkv", "avi", "mov", "webm", "ts", "m4v", "3gp", "flv", "wmv", "mpg", "mpeg")
private val AUDIO_EXT = setOf("mp3", "flac", "aac", "ogg", "wav", "m4a", "opus")

private fun extOf(n: String) = n.substringAfterLast('.', "").lowercase()
private fun isApkName(n: String) = extOf(n) == "apk"
private fun isImageName2(n: String): Boolean {
    val e = extOf(n)
    return e == "jpg" || e == "jpeg" || e == "png" || e == "webp" || e == "bmp"
}
private fun isVideoName(n: String) = extOf(n) in VIDEO_EXT
private fun isAudioName(n: String) = extOf(n) in AUDIO_EXT

private fun mimeOf(n: String): String = when (extOf(n)) {
    "mp4", "m4v" -> "video/mp4"
    "mkv" -> "video/x-matroska"
    "avi" -> "video/x-msvideo"
    "mov" -> "video/quicktime"
    "webm" -> "video/webm"
    "ts" -> "video/mp2t"
    "3gp" -> "video/3gpp"
    "flv" -> "video/x-flv"
    "wmv" -> "video/x-ms-wmv"
    "mpg", "mpeg" -> "video/mpeg"
    "mp3" -> "audio/mpeg"
    "flac" -> "audio/flac"
    "aac" -> "audio/aac"
    "ogg" -> "audio/ogg"
    "wav" -> "audio/wav"
    "m4a" -> "audio/mp4"
    "opus" -> "audio/opus"
    "jpg", "jpeg" -> "image/jpeg"
    "png" -> "image/png"
    "webp" -> "image/webp"
    "bmp" -> "image/bmp"
    "apk" -> "application/vnd.android.package-archive"
    "pdf" -> "application/pdf"
    "txt" -> "text/plain"
    "zip" -> "application/zip"
    else -> "*/*"
}

private fun fmtSize(b: Long): String = when {
    b >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f ГБ", b / (1024.0 * 1024 * 1024))
    b >= 1024L * 1024L -> String.format(Locale.US, "%.1f МБ", b / (1024.0 * 1024))
    b >= 1024L -> "${b / 1024} КБ"
    else -> "$b Б"
}

private fun listAll(dir: File): List<FItem> {
    val files = try {
        dir.listFiles() ?: emptyArray()
    } catch (_: Exception) {
        emptyArray()
    }
    return files
        .asSequence()
        .filter { !it.name.startsWith(".") }
        .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
        .map { FItem(it.name, it.absolutePath, it.isDirectory, if (it.isDirectory) 0L else it.length(), it.lastModified()) }
        .toList()
}

private fun loadPane(dir: String?, granted: Boolean): List<FItem> = when {
    !granted -> emptyList()
    dir == null -> storageRoots().map { FItem(it.name, it.path, true, 0, 0) }
    else -> listAll(File(dir))
}

// ---------- превью ----------

private val thumbCache = LruCache<String, ImageBitmap>(160)

private fun imageThumb(path: String): ImageBitmap? {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, o)
    var s = 1
    while (o.outWidth / (s * 2) >= 128 && o.outHeight / (s * 2) >= 128) s *= 2
    val opt = BitmapFactory.Options().apply { inSampleSize = s }
    return BitmapFactory.decodeFile(path, opt)?.asImageBitmap()
}

private fun videoThumb(path: String): ImageBitmap? {
    val r = MediaMetadataRetriever()
    return try {
        r.setDataSource(path)
        val bmp: Bitmap? = r.getFrameAtTime(2_000_000L) ?: r.getFrameAtTime(0)
        if (bmp == null) null else {
            val k = 160f / maxOf(bmp.width, bmp.height)
            val w = (bmp.width * k).toInt().coerceAtLeast(16)
            val h = (bmp.height * k).toInt().coerceAtLeast(16)
            Bitmap.createScaledBitmap(bmp, w, h, true).asImageBitmap()
        }
    } catch (_: Exception) {
        null
    } finally {
        runCatching { r.release() }
    }
}

private suspend fun loadThumb(f: FItem): ImageBitmap? = withContext(Dispatchers.IO) {
    thumbCache.get(f.path) ?: run {
        val b = try {
            when {
                isImageName2(f.name) -> imageThumb(f.path)
                isVideoName(f.name) -> videoThumb(f.path)
                else -> null
            }
        } catch (_: Exception) {
            null
        }
        if (b != null) thumbCache.put(f.path, b)
        b
    }
}

private suspend fun loadFullImage(path: String): ImageBitmap? = withContext(Dispatchers.IO) {
    try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        var s = 1
        while (o.outWidth / (s * 2) >= 1600 && o.outHeight / (s * 2) >= 1600) s *= 2
        val opt = BitmapFactory.Options().apply { inSampleSize = s }
        BitmapFactory.decodeFile(path, opt)?.asImageBitmap()
    } catch (_: Exception) {
        null
    }
}

// ---------- операции ----------

private fun uniqueTarget(dir: File, name: String): File {
    var f = File(dir, name)
    if (!f.exists()) return f
    val dot = name.lastIndexOf('.')
    val base = if (dot > 0) name.substring(0, dot) else name
    val ext = if (dot > 0) name.substring(dot) else ""
    var i = 1
    while (true) {
        f = File(dir, "$base ($i)$ext")
        if (!f.exists()) return f
        i++
    }
}

/** Копирование файла/папки в целевую папку; возвращает имя результата или сообщение об ошибке. */
private fun copyInto(src: File, dstDir: File): String {
    if (src.absolutePath == dstDir.absolutePath || dstDir.absolutePath.startsWith(src.absolutePath + File.separator))
        return "Нельзя копировать папку внутрь себя"
    val target = uniqueTarget(dstDir, src.name)
    return try {
        if (src.isDirectory) {
            src.copyRecursively(target, overwrite = false)
        } else {
            src.copyTo(target, overwrite = false)
        }
        "Скопировано: ${src.name} → ${target.name}"
    } catch (e: Exception) {
        "Ошибка копирования: ${e.message ?: e.javaClass.simpleName}"
    }
}

/** Перемещение: renameTo, а если разные ФС — копируем и удаляем источник. */
private fun moveInto(src: File, dstDir: File): String {
    if (src.absolutePath == dstDir.absolutePath || dstDir.absolutePath.startsWith(src.absolutePath + File.separator))
        return "Нельзя переносить папку внутрь себя"
    val target = uniqueTarget(dstDir, src.name)
    return try {
        if (src.renameTo(target)) {
            "Перенесено: ${src.name} → ${target.name}"
        } else {
            if (src.isDirectory) src.copyRecursively(target, overwrite = false) else src.copyTo(target, overwrite = false)
            val removed = if (src.isDirectory) src.deleteRecursively() else src.delete()
            if (removed) "Перенесено: ${src.name} → ${target.name}" else "Скопировано, но не удалён источник: ${src.name}"
        }
    } catch (e: Exception) {
        "Ошибка переноса: ${e.message ?: e.javaClass.simpleName}"
    }
}

private fun openExternal(ctx: android.content.Context, f: FItem): Boolean = runCatching {
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", File(f.path))
    val i = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, mimeOf(f.name))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    ctx.startActivity(i)
}.isSuccess

/** Встроенный файловый менеджер: две панели как в проводнике, превью фото/видео, копирование и перенос. */
@Composable
fun FilesScreen(theme: BgTheme, accent: Accent) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val press = remember { Press() }

    var granted by remember { mutableStateOf(hasStoragePerm(ctx)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> granted = ok }
    LaunchedEffect(Unit) { if (!granted) runCatching { ask.launch(Manifest.permission.READ_EXTERNAL_STORAGE) } }

    // две панели: 0 — левая, 1 — правая
    var active by remember { mutableIntStateOf(0) }
    var dir0 by remember { mutableStateOf<String?>(null) }
    var dir1 by remember { mutableStateOf<String?>(null) }
    var items0 by remember { mutableStateOf<List<FItem>>(emptyList()) }
    var items1 by remember { mutableStateOf<List<FItem>>(emptyList()) }
    var sel0 by remember { mutableIntStateOf(0) }
    var sel1 by remember { mutableIntStateOf(0) }
    var reload by remember { mutableIntStateOf(0) }

    var note by remember { mutableStateOf("") }
    var menuFor by remember { mutableStateOf<FItem?>(null) }
    var menuIdx by remember { mutableIntStateOf(0) }
    var confirmFor by remember { mutableStateOf<FItem?>(null) }
    var confirmIdx by remember { mutableIntStateOf(1) }
    var viewer by remember { mutableStateOf<String?>(null) }
    var viewerImg by remember { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(dir0, granted, reload) {
        items0 = withContext(Dispatchers.IO) { loadPane(dir0, granted) }
    }
    LaunchedEffect(dir1, granted, reload) {
        items1 = withContext(Dispatchers.IO) { loadPane(dir1, granted) }
    }
    LaunchedEffect(items0.size) { if (sel0 > items0.lastIndex) sel0 = items0.lastIndex.coerceAtLeast(0) }
    LaunchedEffect(items1.size) { if (sel1 > items1.lastIndex) sel1 = items1.lastIndex.coerceAtLeast(0) }

    LaunchedEffect(viewer) {
        val v = viewer
        viewerImg = null
        if (v != null) viewerImg = loadFullImage(v)
    }

    val listState0 = rememberLazyListState()
    val listState1 = rememberLazyListState()
    val focus = remember { FocusRequester() }
    grabRootFocus(focus)
    LaunchedEffect(sel0, items0.size, active) {
        if (active == 0 && items0.isNotEmpty()) runCatching { listState0.animateScrollToItem(sel0) }
    }
    LaunchedEffect(sel1, items1.size, active) {
        if (active == 1 && items1.isNotEmpty()) runCatching { listState1.animateScrollToItem(sel1) }
    }

    fun itemsOf(p: Int) = if (p == 0) items0 else items1
    fun selOf(p: Int) = if (p == 0) sel0 else sel1
    fun setSel(p: Int, v: Int) {
        if (p == 0) sel0 = v else sel1 = v
    }
    fun selected(): FItem? = itemsOf(active).getOrNull(selOf(active))
    fun otherDir(): String? = if (active == 0) dir1 else dir0
    fun otherName(): String = if (active == 0) "правую" else "левую"

    fun enterDir(f: FItem) {
        if (active == 0) {
            dir0 = f.path; sel0 = 0
        } else {
            dir1 = f.path; sel1 = 0
        }
        note = ""
    }

    fun goUp() {
        val d = if (active == 0) dir0 else dir1
        if (d == null) {
            Ui.screen = Screen.SETTINGS
            return
        }
        val p = File(d).parentFile?.absolutePath
        val roots = storageRoots().map { it.path }.toSet() + setOf("/storage")
        val up = if (p == null || p in roots) null else p
        if (active == 0) {
            dir0 = up; sel0 = 0
        } else {
            dir1 = up; sel1 = 0
        }
        note = ""
    }

    fun openItem(f: FItem) {
        when {
            f.isDir -> enterDir(f)
            isApkName(f.name) -> {
                note = "Открываю установщик…"
                if (!Updates.install(ctx, File(f.path))) {
                    note = "Разрешите установку приложений"
                    Updates.openInstallPermission(ctx)
                }
            }
            isImageName2(f.name) -> viewer = f.path
            isVideoName(f.name) || isAudioName(f.name) -> {
                note = if (openExternal(ctx, f)) "" else "Нет приложения для ${f.name}"
            }
            else -> note = if (openExternal(ctx, f)) "" else "Нет приложения для ${f.name}"
        }
    }

    fun copyOrMove(f: FItem, move: Boolean) {
        val d = otherDir()
        if (d == null) {
            note = "Откройте папку в другой панели"
            return
        }
        val src = File(f.path)
        val dst = File(d)
        if (src.parentFile?.absolutePath == dst.absolutePath) {
            note = "Файл уже в другой панели"
            return
        }
        scope.launch {
            note = if (move) "Переношу…" else "Копирую…"
            val res = withContext(Dispatchers.IO) {
                if (move) moveInto(src, dst) else copyInto(src, dst)
            }
            note = res
            reload++
        }
    }

    fun doDelete(f: FItem) {
        val ok = runCatching { File(f.path).delete() }.getOrDefault(false)
        note = if (ok) "Удалено: ${f.name}" else "Не удалось удалить ${f.name}"
        reload++
    }

    fun menuItems(f: FItem): List<String> = buildList {
        add("Открыть")
        add(if (f.isDir) "Копировать в ${otherName()} панель" else "Копировать → ${if (active == 0) "право" else "лево"}")
        add("Переместить → ${if (active == 0) "право" else "лево"}")
        if (!f.isDir) add("Удалить")
        add("Закрыть")
    }

    fun runMenuAct(f: FItem, act: String) {
        when {
            act == "Открыть" -> openItem(f)
            act.startsWith("Копировать") -> copyOrMove(f, false)
            act.startsWith("Переместить") -> copyOrMove(f, true)
            act == "Удалить" -> {
                confirmIdx = 1
                confirmFor = f
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .focusRequester(focus)
            .focusable()
            .onPreviewKeyEvent { ev ->
                val kc = ev.nativeKeyEvent.keyCode
                val down = ev.type == KeyEventType.KeyDown
                val rep = ev.nativeKeyEvent.repeatCount

                // просмотр изображения
                if (viewer != null) {
                    if (down && (kc == AK.KEYCODE_BACK || kc == AK.KEYCODE_DPAD_CENTER || kc == AK.KEYCODE_ENTER)) {
                        viewer = null
                    }
                    return@onPreviewKeyEvent true
                }

                val cf = confirmFor
                val m = menuFor
                if (cf != null) {
                    when (kc) {
                        AK.KEYCODE_DPAD_UP, AK.KEYCODE_DPAD_DOWN -> {
                            if (down) confirmIdx = 1 - confirmIdx
                            true
                        }
                        AK.KEYCODE_DPAD_CENTER, AK.KEYCODE_ENTER, AK.KEYCODE_NUMPAD_ENTER -> {
                            if (down && rep == 0) {
                                if (confirmIdx == 0) doDelete(cf)
                                confirmFor = null
                            }
                            true
                        }
                        AK.KEYCODE_BACK, AK.KEYCODE_ESCAPE -> {
                            if (down) confirmFor = null
                            true
                        }
                        else -> true
                    }
                } else if (m != null) {
                    val mi = menuItems(m)
                    when (kc) {
                        AK.KEYCODE_DPAD_UP -> {
                            if (down) menuIdx = (menuIdx - 1 + mi.size) % mi.size
                            true
                        }
                        AK.KEYCODE_DPAD_DOWN -> {
                            if (down) menuIdx = (menuIdx + 1) % mi.size
                            true
                        }
                        AK.KEYCODE_DPAD_CENTER, AK.KEYCODE_ENTER, AK.KEYCODE_NUMPAD_ENTER -> {
                            if (down && rep == 0) {
                                val act = mi.getOrNull(menuIdx) ?: "Закрыть"
                                menuFor = null
                                runMenuAct(m, act)
                            }
                            true
                        }
                        AK.KEYCODE_BACK, AK.KEYCODE_ESCAPE -> {
                            if (down) menuFor = null
                            true
                        }
                        else -> true
                    }
                } else when (kc) {
                    AK.KEYCODE_DPAD_UP -> {
                        if (down) {
                            val p = active
                            val s = selOf(p)
                            if (s > 0) setSel(p, s - 1)
                        }
                        true
                    }
                    AK.KEYCODE_DPAD_DOWN -> {
                        if (down) {
                            val p = active
                            val s = selOf(p)
                            if (s < itemsOf(p).lastIndex) setSel(p, s + 1)
                        }
                        true
                    }
                    AK.KEYCODE_DPAD_LEFT -> {
                        if (down) active = 0
                        true
                    }
                    AK.KEYCODE_DPAD_RIGHT -> {
                        if (down) active = 1
                        true
                    }
                    AK.KEYCODE_DPAD_CENTER, AK.KEYCODE_ENTER, AK.KEYCODE_NUMPAD_ENTER -> {
                        if (down) {
                            if (rep == 0) {
                                press.longFired = false
                                press.at = SystemClock.uptimeMillis()
                                press.job?.cancel()
                                press.job = scope.launch {
                                    delay(500)
                                    press.longFired = true
                                    val f = selected()
                                    if (f != null) {
                                        menuIdx = 0
                                        menuFor = f
                                    }
                                }
                            } else if (!press.longFired) {
                                press.longFired = true
                                press.job?.cancel()
                                press.job = null
                                selected()?.let { openItem(it) }
                            }
                        } else {
                            val j = press.job
                            press.job = null
                            if (j != null && j.isActive) {
                                j.cancel()
                                if (!press.longFired && SystemClock.uptimeMillis() - press.at < 500) {
                                    selected()?.let { openItem(it) }
                                }
                            }
                        }
                        true
                    }
                    AK.KEYCODE_BACK -> {
                        if (down) goUp()
                        true
                    }
                    else -> false
                }
            },
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 18.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Text("Файлы", color = theme.text, fontSize = 28.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(14.dp))
                Text(
                    note.ifEmpty {
                        if (!granted) "Нужен доступ к памяти"
                        else "◀ ▶ — вторая панель  ·  OK — открыть  ·  удерживайте OK — копировать/перенести/удалить"
                    },
                    color = if (note.startsWith("Ошибка") || note.startsWith("Не ") || !granted) accent.color
                    else theme.text2.copy(alpha = 0.8f),
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth().weight(1f)) {
                Pane(
                    path = dir0,
                    items = items0,
                    sel = sel0,
                    active = active == 0,
                    theme = theme,
                    accent = accent,
                    listState = listState0,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(10.dp))
                Pane(
                    path = dir1,
                    items = items1,
                    sel = sel1,
                    active = active == 1,
                    theme = theme,
                    accent = accent,
                    listState = listState1,
                    modifier = Modifier.weight(1f),
                )
            }
            HintBar(
                if (!granted) "Разрешение на чтение памяти: Настройки Android → Приложения → drts Launcher"
                else "OK — войти/открыть  ·  удерживайте OK — меню  ·  BACK — вверх  ·  ◀ ▶ — другая панель",
                theme,
            )
        }

        val m = menuFor
        if (m != null) {
            val mi = menuItems(m)
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.55f)))
            Column(
                Modifier
                    .align(Alignment.Center)
                    .width(460.dp)
                    .background(theme.panel, RoundedCornerShape(20.dp))
                    .padding(14.dp),
            ) {
                Text(
                    m.name,
                    color = theme.text2,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 12.dp, top = 4.dp, bottom = 10.dp),
                )
                mi.forEachIndexed { i, lab ->
                    val f = i == menuIdx
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                            .background(
                                if (f) accent.color.copy(alpha = 0.24f) else Color.Transparent,
                                RoundedCornerShape(12.dp),
                            )
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        Text(
                            lab,
                            color = if (f) theme.text else theme.text2,
                            fontSize = 17.sp,
                            fontWeight = if (f) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }
        }

        val cf = confirmFor
        if (cf != null) {
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.55f)))
            Column(
                Modifier
                    .align(Alignment.Center)
                    .width(420.dp)
                    .background(theme.panel, RoundedCornerShape(20.dp))
                    .padding(18.dp),
            ) {
                Text("Удалить файл?", color = theme.text, fontSize = 19.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(6.dp))
                Text(cf.name, color = theme.text2, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(14.dp))
                listOf("Удалить", "Отмена").forEachIndexed { i, lab ->
                    val f = i == confirmIdx
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                            .background(
                                if (f) accent.color.copy(alpha = 0.24f) else Color.Transparent,
                                RoundedCornerShape(12.dp),
                            )
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        Text(
                            lab,
                            color = if (f) theme.text else theme.text2,
                            fontSize = 17.sp,
                            fontWeight = if (f) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }
        }

        val v = viewer
        if (v != null) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                val img = viewerImg
                if (img != null) {
                    Image(img, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                } else {
                    Text("Открываю…", color = Color.White, fontSize = 18.sp, modifier = Modifier.align(Alignment.Center))
                }
                Text(
                    File(v).name,
                    color = Color.White.copy(alpha = 0.75f),
                    fontSize = 14.sp,
                    modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
                )
            }
        }
    }
}

@Composable
private fun Pane(
    path: String?,
    items: List<FItem>,
    sel: Int,
    active: Boolean,
    theme: BgTheme,
    accent: Accent,
    listState: androidx.compose.foundation.lazy.LazyListState,
    modifier: Modifier = Modifier,
) {
    val bd = if (active) accent.color else Color.White.copy(alpha = 0.10f)
    Column(
        modifier
            .background(theme.panel.copy(alpha = if (active) 0.92f else 0.55f), RoundedCornerShape(16.dp))
            .border(if (active) 2.dp else 1.dp, bd, RoundedCornerShape(16.dp))
            .padding(8.dp),
    ) {
        val title = when {
            path == null -> "Хранилища"
            else -> path.removePrefix("/storage/emulated/0").let { s ->
                if (s.isEmpty()) "Внутренняя память" else "/" + s.trimStart('/')
            }
        }
        Text(
            title,
            color = if (active) theme.text else theme.text2,
            fontSize = 15.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
        )
        if (items.isEmpty()) {
            Text(
                "Пусто",
                color = theme.text2.copy(alpha = 0.6f),
                fontSize = 15.sp,
                modifier = Modifier.padding(start = 10.dp, top = 12.dp),
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(items, key = { _, it -> it.path }) { i, it ->
                    FRow(it, focused = i == sel, active = active, theme = theme, accent = accent)
                }
            }
        }
    }
}

@Composable
private fun FRow(it: FItem, focused: Boolean, active: Boolean, theme: BgTheme, accent: Accent) {
    val bg = when {
        focused && active -> accent.color.copy(alpha = 0.28f)
        focused -> Color.White.copy(alpha = 0.10f)
        else -> Color.Transparent
    }
    Row(
        Modifier
            .fillMaxWidth()
            .background(bg, RoundedCornerShape(12.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumb(it, active, theme, accent)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                it.name,
                color = if (focused && active) theme.text else theme.text2,
                fontSize = 15.sp,
                fontWeight = if (focused && active) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                when {
                    it.isDir -> "папка"
                    it.size > 0 -> fmtSize(it.size)
                    else -> ""
                },
                color = theme.text2.copy(alpha = 0.6f),
                fontSize = 11.sp,
            )
        }
    }
}

@Composable
private fun Thumb(f: FItem, active: Boolean, theme: BgTheme, accent: Accent) {
    val known = isImageName2(f.name) || isVideoName(f.name)
    var img by remember(f.path) { mutableStateOf(thumbCache.get(f.path)) }
    LaunchedEffect(f.path) {
        if (img == null && known) {
            val b = loadThumb(f)
            if (b != null) img = b
        }
    }
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier
            .size(width = 52.dp, height = 36.dp)
            .clip(shape)
            .background(if (active && isApkName(f.name)) theme.panelHi else theme.panel.copy(alpha = 0.8f)),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = img
        when {
            bmp != null -> Image(bmp, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            f.isDir -> Text("▣", color = if (active) accent.color else theme.text2, fontSize = 18.sp)
            isVideoName(f.name) -> Text("▶", color = if (active) accent.color else theme.text2, fontSize = 16.sp)
            isImageName2(f.name) -> Text("▤", color = if (active) accent.color else theme.text2, fontSize = 16.sp)
            isAudioName(f.name) -> Text("♪", color = if (active) accent.color else theme.text2, fontSize = 16.sp)
            isApkName(f.name) -> Text("⬒", color = if (active) accent.color else theme.text2, fontSize = 16.sp)
            else -> Text("▧", color = theme.text2, fontSize = 16.sp)
        }
    }
}
