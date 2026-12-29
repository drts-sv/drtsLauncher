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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.text.font.FontFamily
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Элемент файлового менеджера. */
data class FItem(val name: String, val path: String, val isDir: Boolean, val size: Long, val modified: Long)

private val VIDEO_EXT = setOf("mp4", "mkv", "avi", "mov", "webm", "ts", "m4v", "3gp", "flv", "wmv", "mpg", "mpeg")
private val AUDIO_EXT = setOf("mp3", "flac", "aac", "ogg", "wav", "m4a", "opus")
private val TEXT_EXT = setOf("txt", "md", "json", "log", "xml", "ini", "cfg", "csv", "yml", "yaml", "m3u", "m3u8", "conf", "sh", "bat", "py", "js", "html", "css", "kt")

private fun extOf(n: String) = n.substringAfterLast('.', "").lowercase()
private fun isApkName(n: String) = extOf(n) == "apk"
private fun isImageName2(n: String): Boolean {
    val e = extOf(n)
    return e == "jpg" || e == "jpeg" || e == "png" || e == "webp" || e == "bmp"
}
private fun isVideoName(n: String) = extOf(n) in VIDEO_EXT
private fun isAudioName(n: String) = extOf(n) in AUDIO_EXT
private fun isTextName(n: String) = extOf(n) in TEXT_EXT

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

private fun fmtDate(ms: Long): String =
    if (ms <= 0) "" else SimpleDateFormat("dd.MM.yy HH:mm", Locale.getDefault()).format(Date(ms))

private fun fmtDur(ms: Long): String {
    if (ms <= 0) return ""
    val s = ms / 1000
    return String.format(Locale.US, "%d:%02d", s / 60, s % 60)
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

private fun imageBig(path: String, target: Int): ImageBitmap? {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, o)
    var s = 1
    while (o.outWidth / (s * 2) >= target && o.outHeight / (s * 2) >= target) s *= 2
    val opt = BitmapFactory.Options().apply { inSampleSize = s }
    return BitmapFactory.decodeFile(path, opt)?.asImageBitmap()
}

private fun videoThumb(path: String, target: Int = 160): ImageBitmap? {
    val r = MediaMetadataRetriever()
    return try {
        r.setDataSource(path)
        val bmp: Bitmap? = r.getFrameAtTime(2_000_000L) ?: r.getFrameAtTime(0)
        if (bmp == null) null else {
            val k = target.toFloat() / maxOf(bmp.width, bmp.height)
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

/** Метаданные видео/аудио: длительность, размер кадра. */
private data class MediaInfo(val durationMs: Long = 0, val w: Int = 0, val h: Int = 0)

private suspend fun mediaInfo(path: String): MediaInfo = withContext(Dispatchers.IO) {
    val r = MediaMetadataRetriever()
    try {
        r.setDataSource(path)
        MediaInfo(
            durationMs = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0,
            w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0,
            h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0,
        )
    } catch (_: Exception) {
        MediaInfo()
    } finally {
        runCatching { r.release() }
    }
}

private suspend fun readTextHead(path: String, limit: Int = 12000): String = withContext(Dispatchers.IO) {
    try {
        File(path).bufferedReader().use { rd ->
            val buf = CharArray(limit)
            var n = 0
            while (n < limit) {
                val r = rd.read(buf, n, limit - n)
                if (r <= 0) break
                n += r
            }
            String(buf, 0, n)
        }
    } catch (_: Exception) {
        ""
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

/** Копирование файла/папки в целевую папку; возвращает сообщение об итоге. */
private fun copyInto(src: File, dstDir: File): String {
    if (src.absolutePath == dstDir.absolutePath || dstDir.absolutePath.startsWith(src.absolutePath + File.separator))
        return "Нельзя копировать папку внутрь себя"
    val target = uniqueTarget(dstDir, src.name)
    return try {
        if (src.isDirectory) src.copyRecursively(target, overwrite = false) else src.copyTo(target, overwrite = false)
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

/**
 * Файловый менеджер как двухпанельный проводник: слева (1/3) — список текущей папки,
 * справа (2/3) — содержимое выбранной слева папки (курсор переходит в неё по ▶)
 * либо предпросмотр выбранного файла (графика, видео, текст, аудио).
 * OK на файле — контекстное меню (Открыть · Копировать · Переместить · Вставить · Удалить).
 */
@Composable
fun FilesScreen(theme: BgTheme, accent: Accent) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var granted by remember { mutableStateOf(hasStoragePerm(ctx)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> granted = ok }
    LaunchedEffect(Unit) { if (!granted) runCatching { ask.launch(Manifest.permission.READ_EXTERNAL_STORAGE) } }

    var curDir by remember { mutableStateOf<String?>(null) }
    var items by remember { mutableStateOf<List<FItem>>(emptyList()) }
    var sel by remember { mutableIntStateOf(0) }
    var reload by remember { mutableIntStateOf(0) }
    var note by remember { mutableStateOf("") }

    // правая панель: содержимое выбранной слева папки
    var rightActive by remember { mutableStateOf(false) }
    var selR by remember { mutableIntStateOf(0) }
    var rightItems by remember { mutableStateOf<List<FItem>>(emptyList()) }

    var clip by remember { mutableStateOf<FItem?>(null) }
    var clipMove by remember { mutableStateOf(false) }

    var menuFor by remember { mutableStateOf<FItem?>(null) }
    var menuIdx by remember { mutableIntStateOf(0) }
    var confirmFor by remember { mutableStateOf<FItem?>(null) }
    var confirmIdx by remember { mutableIntStateOf(1) }
    var viewer by remember { mutableStateOf<String?>(null) }
    var viewerImg by remember { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(curDir, granted, reload) {
        items = withContext(Dispatchers.IO) { loadPane(curDir, granted) }
    }
    LaunchedEffect(items.size) {
        if (sel > items.lastIndex) sel = items.lastIndex.coerceAtLeast(0)
    }

    val leftSel: FItem? = items.getOrNull(sel)
    val rightDir: String? = leftSel?.takeIf { it.isDir }?.path

    LaunchedEffect(rightDir, granted, reload) {
        rightItems = withContext(Dispatchers.IO) {
            if (rightDir != null && granted) listAll(File(rightDir)).take(400) else emptyList()
        }
        selR = 0
    }
    LaunchedEffect(rightDir) { if (rightDir == null) rightActive = false }
    LaunchedEffect(rightItems.size) {
        if (selR > rightItems.lastIndex) selR = rightItems.lastIndex.coerceAtLeast(0)
    }

    LaunchedEffect(viewer) {
        val v = viewer
        viewerImg = null
        if (v != null) viewerImg = withContext(Dispatchers.IO) { imageBig(v, 1600) }
    }

    val listState = rememberLazyListState()
    val listStateR = rememberLazyListState()
    val focus = remember { FocusRequester() }
    grabRootFocus(focus)
    LaunchedEffect(sel, items.size) {
        if (items.isNotEmpty()) runCatching { listState.animateScrollToItem(sel) }
    }
    LaunchedEffect(selR, rightItems.size, rightActive) {
        if (rightActive && rightItems.isNotEmpty()) runCatching { listStateR.animateScrollToItem(selR) }
    }

    fun enterDir(path: String) {
        curDir = path
        sel = 0
        rightActive = false
        note = ""
    }

    fun goUp() {
        rightActive = false
        val d = curDir
        if (d == null) {
            Ui.screen = Screen.SETTINGS
            return
        }
        val p = File(d).parentFile?.absolutePath
        val roots = storageRoots().map { it.path }.toSet() + setOf("/storage")
        curDir = if (p == null || p in roots) null else p
        sel = 0
        note = ""
    }

    /** Фактическое открытие (из меню «Открыть»). */
    fun openItem(f: FItem) {
        when {
            f.isDir -> enterDir(f.path)
            isApkName(f.name) -> {
                note = "Открываю установщик…"
                if (!Updates.install(ctx, File(f.path))) {
                    note = "Разрешите установку приложений"
                    Updates.openInstallPermission(ctx)
                }
            }
            isImageName2(f.name) -> viewer = f.path
            else -> note = if (openExternal(ctx, f)) "" else "Нет приложения для ${f.name}"
        }
    }

    fun askMenu(f: FItem) {
        menuIdx = 0
        menuFor = f
    }

    fun setClip(f: FItem, move: Boolean) {
        clip = f
        clipMove = move
        note = (if (move) "Перенос: " else "Копия: ") + f.name + " — выберите папку и «Вставить»"
    }

    fun pasteTo(targetDir: File) {
        val c = clip ?: return
        val src = File(c.path)
        if (src.parentFile?.absolutePath == targetDir.absolutePath) {
            note = "Файл уже в этой папке"
            return
        }
        scope.launch {
            val move = clipMove
            note = if (move) "Переношу…" else "Копирую…"
            val res = withContext(Dispatchers.IO) {
                if (move) moveInto(src, targetDir) else copyInto(src, targetDir)
            }
            note = res
            if (res.startsWith("Скопировано:") || res.startsWith("Перенесено:")) clip = null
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
        add("Копировать")
        add("Переместить")
        if (clip != null) {
            if (f.isDir) add("Вставить в «${f.name}»")
            if (curDir != null) add("Вставить сюда")
        }
        if (!f.isDir) add("Удалить")
        add("Закрыть")
    }

    fun runMenuAct(f: FItem, act: String) {
        when {
            act == "Открыть" -> openItem(f)
            act == "Копировать" -> setClip(f, false)
            act == "Переместить" -> setClip(f, true)
            act.startsWith("Вставить в «") -> pasteTo(File(f.path))
            act == "Вставить сюда" -> curDir?.let { pasteTo(File(it)) }
            act == "Удалить" -> {
                confirmIdx = 1
                confirmFor = f
            }
            else -> {}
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
                } else if (rightActive) {
                    when (kc) {
                        AK.KEYCODE_DPAD_UP -> {
                            if (down && selR > 0) selR--
                            true
                        }
                        AK.KEYCODE_DPAD_DOWN -> {
                            if (down && selR < rightItems.lastIndex) selR++
                            true
                        }
                        AK.KEYCODE_DPAD_LEFT -> {
                            if (down) rightActive = false
                            true
                        }
                        AK.KEYCODE_BACK -> {
                            if (down) rightActive = false
                            true
                        }
                        AK.KEYCODE_DPAD_CENTER, AK.KEYCODE_ENTER, AK.KEYCODE_NUMPAD_ENTER -> {
                            if (down && rep == 0) {
                                val f = rightItems.getOrNull(selR)
                                if (f != null) {
                                    if (f.isDir) enterDir(f.path) else askMenu(f)
                                }
                            }
                            true
                        }
                        else -> true
                    }
                } else when (kc) {
                    AK.KEYCODE_DPAD_UP -> {
                        if (down && sel > 0) sel--
                        true
                    }
                    AK.KEYCODE_DPAD_DOWN -> {
                        if (down && sel < items.lastIndex) sel++
                        true
                    }
                    AK.KEYCODE_DPAD_RIGHT -> {
                        // курсор в правую панель (как в двухпанельном проводнике)
                        if (down && rightDir != null) rightActive = true
                        true
                    }
                    AK.KEYCODE_DPAD_CENTER, AK.KEYCODE_ENTER, AK.KEYCODE_NUMPAD_ENTER -> {
                        if (down && rep == 0) {
                            val f = items.getOrNull(sel)
                            if (f != null) {
                                if (f.isDir) enterDir(f.path) else askMenu(f)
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
                        else "OK — открыть/меню  ·  ▶ — в правую панель  ·  ◀ — назад  ·  BACK — вверх"
                    },
                    color = if (note.startsWith("Ошибка") || note.startsWith("Не ") || !granted) accent.color
                    else theme.text2.copy(alpha = 0.8f),
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            if (clip != null) {
                val c = clip!!
                Text(
                    (if (clipMove) "Буфер переноса: " else "Буфер копии: ") + c.name +
                        "   ·  удерживайте OK на папке → «Вставить в «…»»",
                    color = accent.color,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth().weight(1f)) {
                // левая панель: 1/3 — текущая папка
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(theme.panel.copy(alpha = 0.92f), RoundedCornerShape(16.dp))
                        .border(
                            if (rightActive) 1.dp else 2.dp,
                            if (rightActive) Color.White.copy(alpha = 0.10f) else accent.color,
                            RoundedCornerShape(16.dp),
                        )
                        .padding(8.dp),
                ) {
                    Text(
                        when {
                            curDir == null -> "Хранилища"
                            else -> curDir!!.removePrefix("/storage/emulated/0").let { s ->
                                if (s.isEmpty()) "Внутренняя память" else "/" + s.trimStart('/')
                            }
                        },
                        color = theme.text,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
                    )
                    if (items.isEmpty()) {
                        Text(
                            "Пусто",
                            color = theme.text2.copy(alpha = 0.6f),
                            fontSize = 14.sp,
                            modifier = Modifier.padding(start = 8.dp, top = 10.dp),
                        )
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            itemsIndexed(items, key = { _, it -> it.path }) { i, it ->
                                FRowLeft(it, focused = !rightActive && i == sel, theme = theme, accent = accent)
                            }
                        }
                    }
                }
                Spacer(Modifier.width(10.dp))
                // правая панель: 2/3 — содержимое папки (можно перейти курсором) или предпросмотр файла
                RightPane(
                    leftSel = leftSel,
                    rightItems = rightItems,
                    selR = selR,
                    active = rightActive,
                    granted = granted,
                    theme = theme,
                    accent = accent,
                    listState = listStateR,
                    modifier = Modifier
                        .weight(2f)
                        .fillMaxHeight()
                        .background(theme.panel.copy(alpha = 0.92f), RoundedCornerShape(16.dp))
                        .border(
                            if (rightActive) 2.dp else 1.dp,
                            if (rightActive) accent.color else Color.White.copy(alpha = 0.10f),
                            RoundedCornerShape(16.dp),
                        )
                        .padding(10.dp),
                )
            }
            HintBar(
                if (!granted) "Разрешение на чтение памяти: Настройки Android → Приложения → drts Launcher"
                else if (rightActive) "▶ правая панель активна: OK — войти/меню  ·  ◀ или BACK — в левую панель"
                else "Слева — выбор папки/файла, справа — содержимое или предпросмотр",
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
private fun FRowLeft(it: FItem, focused: Boolean, theme: BgTheme, accent: Accent) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (focused) accent.color.copy(alpha = 0.28f) else Color.Transparent, RoundedCornerShape(12.dp))
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumb(it, focused, theme, accent)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                it.name,
                color = if (focused) theme.text else theme.text2,
                fontSize = 14.sp,
                fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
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
            .size(width = 44.dp, height = 32.dp)
            .clip(shape)
            .background(theme.panelHi.copy(alpha = 0.7f)),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = img
        when {
            bmp != null -> Image(bmp, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            f.isDir -> Text("▣", color = if (active) accent.color else theme.text2, fontSize = 16.sp)
            isVideoName(f.name) -> Text("▶", color = if (active) accent.color else theme.text2, fontSize = 14.sp)
            isImageName2(f.name) -> Text("▤", color = if (active) accent.color else theme.text2, fontSize = 14.sp)
            isAudioName(f.name) -> Text("♪", color = if (active) accent.color else theme.text2, fontSize = 14.sp)
            isApkName(f.name) -> Text("⬒", color = if (active) accent.color else theme.text2, fontSize = 14.sp)
            isTextName(f.name) -> Text("≡", color = if (active) accent.color else theme.text2, fontSize = 14.sp)
            else -> Text("▧", color = theme.text2, fontSize = 14.sp)
        }
    }
}

// ---------- правая панель: содержимое папки / предпросмотр файла ----------

@Composable
private fun RightPane(
    leftSel: FItem?,
    rightItems: List<FItem>,
    selR: Int,
    active: Boolean,
    granted: Boolean,
    theme: BgTheme,
    accent: Accent,
    listState: androidx.compose.foundation.lazy.LazyListState,
    modifier: Modifier = Modifier,
) {
    Box(modifier) {
        when {
            !granted -> Text("Нужен доступ к памяти", color = theme.text2, fontSize = 16.sp)
            leftSel == null -> Text("Выберите папку или файл слева", color = theme.text2.copy(alpha = 0.7f), fontSize = 16.sp)
            leftSel.isDir -> DirContents(leftSel, rightItems, selR, active, theme, accent, listState)
            isImageName2(leftSel.name) -> ImagePreview(leftSel, theme, accent)
            isVideoName(leftSel.name) -> VideoPreview(leftSel, theme, accent)
            isAudioName(leftSel.name) -> AudioPreview(leftSel, theme, accent)
            isTextName(leftSel.name) -> TextPreview(leftSel, theme, accent)
            else -> FilePreview(leftSel, theme, accent)
        }
    }
}

/** Содержимое выбранной слева папки: активная панель — курсор ходит по списку. */
@Composable
private fun DirContents(
    dir: FItem,
    items: List<FItem>,
    sel: Int,
    active: Boolean,
    theme: BgTheme,
    accent: Accent,
    listState: androidx.compose.foundation.lazy.LazyListState,
) {
    Column(Modifier.fillMaxSize()) {
        Text(
            "Содержимое: ${dir.name}  ·  ${items.size}" + if (active) "   ← курсор здесь" else "",
            color = if (active) accent.color else theme.text,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(6.dp))
        if (items.isEmpty()) {
            Text("Папка пуста", color = theme.text2.copy(alpha = 0.7f), fontSize = 15.sp, modifier = Modifier.padding(top = 8.dp))
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(items, key = { _, it -> it.path }) { i, it ->
                    val f = active && i == sel
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(if (f) accent.color.copy(alpha = 0.28f) else Color.Transparent, RoundedCornerShape(12.dp))
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Thumb(it, f, theme, accent)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            it.name,
                            color = if (f) theme.text else theme.text2,
                            fontSize = 15.sp,
                            fontWeight = if (f) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (it.isDir) "папка" else fmtSize(it.size),
                            color = theme.text2.copy(alpha = 0.55f),
                            fontSize = 11.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ImagePreview(f: FItem, theme: BgTheme, accent: Accent) {
    var img by remember(f.path) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(f.path) { img = withContext(Dispatchers.IO) { imageBig(f.path, 1280) } }
    Column(Modifier.fillMaxSize()) {
        Text(f.name, color = theme.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${fmtSize(f.size)}  ·  ${fmtDate(f.modified)}", color = theme.text2.copy(alpha = 0.7f), fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            val b = img
            if (b != null) Image(b, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            else Text("Загружаю…", color = theme.text2, fontSize = 14.sp)
        }
    }
}

@Composable
private fun VideoPreview(f: FItem, theme: BgTheme, accent: Accent) {
    var frame by remember(f.path) { mutableStateOf<ImageBitmap?>(null) }
    var info by remember(f.path) { mutableStateOf(MediaInfo()) }
    LaunchedEffect(f.path) {
        info = mediaInfo(f.path)
        frame = withContext(Dispatchers.IO) { videoThumb(f.path, 480) }
    }
    Column(Modifier.fillMaxSize()) {
        Text(f.name, color = theme.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val meta = buildList {
            add(fmtSize(f.size))
            if (info.durationMs > 0) add(fmtDur(info.durationMs))
            if (info.w > 0 && info.h > 0) add("${info.w}×${info.h}")
            add(fmtDate(f.modified))
        }.joinToString("  ·  ")
        Text(meta, color = theme.text2.copy(alpha = 0.7f), fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
            val b = frame
            if (b != null) {
                Image(b, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                Box(
                    Modifier.align(Alignment.Center).size(56.dp).background(accent.color.copy(alpha = 0.75f), RoundedCornerShape(28.dp)),
                    contentAlignment = Alignment.Center,
                ) { Text("▶", color = Color.White, fontSize = 26.sp) }
            } else {
                Text("Читаю кадр…", color = theme.text2, fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun AudioPreview(f: FItem, theme: BgTheme, accent: Accent) {
    var info by remember(f.path) { mutableStateOf(MediaInfo()) }
    LaunchedEffect(f.path) { info = mediaInfo(f.path) }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(96.dp).background(theme.panelHi, RoundedCornerShape(24.dp)), contentAlignment = Alignment.Center) {
            Text("♪", color = accent.color, fontSize = 44.sp)
        }
        Spacer(Modifier.height(14.dp))
        Text(f.name, color = theme.text, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        Text(
            listOfNotNull(fmtSize(f.size), fmtDur(info.durationMs).ifEmpty { null }, fmtDate(f.modified)).joinToString("  ·  "),
            color = theme.text2.copy(alpha = 0.75f),
            fontSize = 13.sp,
        )
    }
}

@Composable
private fun TextPreview(f: FItem, theme: BgTheme, accent: Accent) {
    var text by remember(f.path) { mutableStateOf<String?>(null) }
    LaunchedEffect(f.path) { text = readTextHead(f.path) }
    Column(Modifier.fillMaxSize()) {
        Text(f.name, color = theme.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            "${fmtSize(f.size)}  ·  ${fmtDate(f.modified)}",
            color = theme.text2.copy(alpha = 0.7f),
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(8.dp))
        val t = text
        if (t == null) {
            Text("Читаю…", color = theme.text2, fontSize = 14.sp)
        } else {
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                item {
                    Text(
                        t.ifEmpty { "(пусто или не читается)" },
                        color = theme.text2,
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 17.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun FilePreview(f: FItem, theme: BgTheme, accent: Accent) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(96.dp).background(theme.panelHi, RoundedCornerShape(24.dp)), contentAlignment = Alignment.Center) {
            Text(
                when {
                    isApkName(f.name) -> "⬒"
                    else -> "▧"
                },
                color = accent.color,
                fontSize = 40.sp,
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(f.name, color = theme.text, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        Text(
            "${fmtSize(f.size)}  ·  ${fmtDate(f.modified)}",
            color = theme.text2.copy(alpha = 0.75f),
            fontSize = 13.sp,
        )
    }
}
