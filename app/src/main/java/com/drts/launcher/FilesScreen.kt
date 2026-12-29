package com.drts.launcher

import android.Manifest
import android.view.KeyEvent as AK
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Элемент файлового менеджера. */
data class FItem(val name: String, val path: String, val isDir: Boolean, val size: Long, val modified: Long)

private fun isApkName(n: String) = n.lowercase().endsWith(".apk")

private fun isImageName2(n: String): Boolean {
    val e = n.substringAfterLast('.', "").lowercase()
    return e == "jpg" || e == "jpeg" || e == "png" || e == "webp" || e == "bmp"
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

/** Встроенный файловый менеджер: память и USB, открытие APK, обои из фото, удаление. */
@Composable
fun FilesScreen(theme: BgTheme, accent: Accent) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var granted by remember { mutableStateOf(hasStoragePerm(ctx)) }
    var curDir by remember { mutableStateOf<String?>(null) }
    var items by remember { mutableStateOf<List<FItem>>(emptyList()) }
    var reload by remember { mutableIntStateOf(0) }
    var sel by remember { mutableIntStateOf(0) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> granted = ok }
    LaunchedEffect(Unit) { if (!granted) runCatching { ask.launch(Manifest.permission.READ_EXTERNAL_STORAGE) } }
    var note by remember { mutableStateOf("") }

    // контекстное меню файла
    var menuFor by remember { mutableStateOf<FItem?>(null) }
    var menuIdx by remember { mutableIntStateOf(0) }
    // подтверждение удаления
    var confirmFor by remember { mutableStateOf<FItem?>(null) }
    var confirmIdx by remember { mutableIntStateOf(1) }

    LaunchedEffect(curDir, granted, reload) {
        items = withContext(Dispatchers.IO) {
            val d = curDir
            if (d == null) {
                if (!granted) emptyList() else storageRoots().map { FItem(it.name, it.path, true, 0, 0) }
            } else if (!granted) emptyList()
            else listAll(File(d))
        }
        sel = 0
    }
    LaunchedEffect(items.size) {
        if (items.isNotEmpty() && sel > items.lastIndex) sel = items.lastIndex
        if (items.isEmpty()) sel = 0
    }

    val listState = rememberLazyListState()
    val focus = remember { FocusRequester() }
    grabRootFocus(focus)
    LaunchedEffect(sel, items.size) {
        if (items.isNotEmpty()) runCatching { listState.animateScrollToItem(sel) }
    }

    Box(
        Modifier
            .fillMaxSize()
            .focusRequester(focus)
            .focusable()
            .onPreviewKeyEvent { ev ->
                val kc = ev.nativeKeyEvent.keyCode
                val down = ev.type == KeyEventType.KeyDown
                val m = menuFor
                val cf = confirmFor
                if (cf != null) {
                    val cItems = listOf("Удалить", "Отмена")
                    val isYes = confirmIdx == 0
                    when (kc) {
                        AK.KEYCODE_DPAD_UP, AK.KEYCODE_DPAD_DOWN -> {
                            if (down) confirmIdx = 1 - confirmIdx
                            true
                        }
                        AK.KEYCODE_DPAD_CENTER, AK.KEYCODE_ENTER, AK.KEYCODE_NUMPAD_ENTER -> {
                            if (down && ev.nativeKeyEvent.repeatCount == 0) {
                                if (isYes) {
                                    val ok = runCatching { File(cf.path).delete() }.getOrDefault(false)
                                    note = if (ok) "Удалено: ${cf.name}" else "Не удалось удалить ${cf.name}"
                                    reload++
                                }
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
                    val mItems = buildList {
                        if (isApkName(m.name)) add("Установить")
                        if (isImageName2(m.name)) add("Поставить обоями")
                        add("Удалить")
                        add("Закрыть")
                    }
                    when (kc) {
                        AK.KEYCODE_DPAD_UP -> {
                            if (down) menuIdx = (menuIdx - 1 + mItems.size) % mItems.size
                            true
                        }
                        AK.KEYCODE_DPAD_DOWN -> {
                            if (down) menuIdx = (menuIdx + 1) % mItems.size
                            true
                        }
                        AK.KEYCODE_DPAD_CENTER, AK.KEYCODE_ENTER, AK.KEYCODE_NUMPAD_ENTER -> {
                            if (down && ev.nativeKeyEvent.repeatCount == 0) {
                                val act = mItems.getOrNull(menuIdx) ?: "Закрыть"
                                when (act) {
                                    "Установить" -> {
                                        menuFor = null
                                        note = "Открываю установщик…"
                                        val ok = Updates.install(ctx, File(m.path))
                                        if (!ok) {
                                            note = "Разрешите установку приложений"
                                            Updates.openInstallPermission(ctx)
                                        }
                                    }
                                    "Поставить обоями" -> {
                                        menuFor = null
                                        note = if (applyWallpaperFile(ctx, m.path)) "" else "Не удалось поставить обои"
                                        if (note.isEmpty()) Ui.screen = Screen.HOME
                                    }
                                    "Удалить" -> {
                                        menuFor = null
                                        confirmIdx = 1
                                        confirmFor = m
                                    }
                                    else -> menuFor = null
                                }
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
                        if (down && sel > 0) sel--
                        true
                    }
                    AK.KEYCODE_DPAD_DOWN -> {
                        if (down && sel < items.lastIndex) sel++
                        true
                    }
                    AK.KEYCODE_DPAD_CENTER, AK.KEYCODE_ENTER, AK.KEYCODE_NUMPAD_ENTER -> {
                        if (down && ev.nativeKeyEvent.repeatCount == 0) {
                            val it = items.getOrNull(sel)
                            if (it != null) {
                                if (it.isDir) {
                                    curDir = it.path
                                    note = ""
                                } else {
                                    menuIdx = 0
                                    menuFor = it
                                }
                            }
                        }
                        true
                    }
                    AK.KEYCODE_BACK -> {
                        if (down) {
                            val d = curDir
                            if (d == null) {
                                Ui.screen = Screen.SETTINGS
                            } else {
                                val p = File(d).parentFile?.absolutePath
                                val roots = storageRoots().map { it.path }.toSet() + setOf("/storage")
                                curDir = if (p == null || p in roots) null else p
                                note = ""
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
                        curDir == null -> "Файлы: хранилища"
                        else -> "Файлы: /" + File(curDir!!).name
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
                    note.ifEmpty { if (!granted) "Нужен доступ к памяти" else "OK — открыть  ·  BACK — назад" },
                    color = if (note.startsWith("Не ") || !granted) accent.color else theme.text2.copy(alpha = 0.75f),
                    fontSize = 13.sp,
                )
            }
            Spacer(Modifier.height(12.dp))
            if (items.isEmpty()) {
                Text(
                    if (!granted) "Разрешите доступ к файлам в Настройках → Файловый менеджер"
                    else if (curDir == null) "Нет доступных хранилищ" else "Пусто",
                    color = theme.text2,
                    fontSize = 17.sp,
                    modifier = Modifier.padding(top = 24.dp),
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(items, key = { _, it -> it.path }) { i, it ->
                        FRow(it, focused = i == sel, theme = theme, accent = accent)
                    }
                }
            }
            HintBar(
                if (!granted) "Разрешение на чтение памяти: Настройки Android → Приложения → drts Launcher"
                else "Внутренняя память и USB  ·  APK — установка, фото — обои, остальное — удаление",
                theme,
            )
        }

        val m = menuFor
        if (m != null) {
            val mItems = buildList {
                if (isApkName(m.name)) add("Установить")
                if (isImageName2(m.name)) add("Поставить обоями")
                add("Удалить")
                add("Закрыть")
            }
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.55f)))
            Column(
                Modifier
                    .align(Alignment.Center)
                    .width(420.dp)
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
                mItems.forEachIndexed { i, lab ->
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
                Text(
                    cf.name,
                    color = theme.text2,
                    fontSize = 14.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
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
    }
}

@Composable
private fun FRow(it: FItem, focused: Boolean, theme: BgTheme, accent: Accent) {
    val bd = if (focused) accent.color else Color.White.copy(alpha = 0.06f)
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (focused) theme.panelHi else theme.panel.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
            .border(if (focused) 2.dp else 1.dp, bd, RoundedCornerShape(14.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (it.isDir) "▣" else if (isApkName(it.name)) "⬒" else if (isImageName2(it.name)) "▤" else "▧",
            color = if (focused) accent.color else theme.text2,
            fontSize = 20.sp,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.width(14.dp))
        Text(
            it.name,
            color = if (focused) theme.text else theme.text2,
            fontSize = 17.sp,
            fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            when {
                it.isDir -> "папка"
                it.size > 0 -> fmtSize(it.size)
                else -> ""
            },
            color = theme.text2.copy(alpha = 0.7f),
            fontSize = 12.sp,
        )
    }
}
