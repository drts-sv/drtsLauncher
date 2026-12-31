package com.drts.launcher

import android.view.KeyEvent as AK
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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

data class SettingRow(
    val title: String,
    val hint: String = "",
    val value: String = "",
    val onOk: (() -> Unit)? = null,
    val onLeft: (() -> Unit)? = null,
    val onRight: (() -> Unit)? = null,
    val icon: String = "",
)

private fun onOff(v: Boolean): String = if (v) "Вкл" else "Выкл"

private fun cycleTheme(dir: Int) {
    val i = BG_THEMES.indexOfFirst { it.key == Prefs.themeKey }.let { if (it < 0) 0 else it }
    val n = (i + dir + BG_THEMES.size) % BG_THEMES.size
    Prefs.themeKey = BG_THEMES[n].key
}

private fun cycleAccent(dir: Int) {
    val n = (Prefs.accentIndex + dir + ACCENTS.size) % ACCENTS.size
    Prefs.accentIndex = n
}

private fun buildSettings(
    ctx: android.content.Context,
    versionLabel: String,
    updateNote: String,
    checking: Boolean,
    downloading: Boolean,
    progress: Int,
    haUrlText: String,
    onFindHa: () -> Unit,
    onCheckUpdate: () -> Unit,
    bump: () -> Unit,
    pickWallpaper: () -> Unit,
    backupMsg: String,
    restoreMsg: String,
    onBackup: () -> Unit,
    onRestore: () -> Unit,
): List<SettingRow> {
    fun bool(title: String, hint: String, icon: String, get: () -> Boolean, set: (Boolean) -> Unit): SettingRow {
        val t: () -> Unit = { set(!get()); bump() }
        return SettingRow(title, hint, onOff(get()), onOk = t, onLeft = t, onRight = t, icon = icon)
    }
    fun intOpt(title: String, hint: String, icon: String, get: () -> Int, set: (Int) -> Unit): SettingRow {
        val dec: () -> Unit = { set(get() - 1); bump() }
        val inc: () -> Unit = { set(get() + 1); bump() }
        return SettingRow(title, hint, get().toString(), onOk = inc, onLeft = dec, onRight = inc, icon = icon)
    }
    val themeName = BG_THEMES.firstOrNull { it.key == Prefs.themeKey }?.name ?: BG_THEMES[0].name
    val accentName = ACCENTS.getOrElse(Prefs.accentIndex) { ACCENTS[0] }.name
    return listOf<SettingRow?>(
        SettingRow(
            "Системные настройки",
            "Раздел Android TV: сеть, экран, звук…",
            "",
            onOk = { openSystemSettings(ctx) },
            icon = "system",
        ),
        SettingRow(
            "Тема фона", "Цветовая схема лончера", themeName,
            onOk = { cycleTheme(1); bump() },
            onLeft = { cycleTheme(-1); bump() },
            onRight = { cycleTheme(1); bump() },
            icon = "theme",
        ),
        SettingRow(
            "Акцент", "Цвет обводки и выделения", accentName,
            onOk = { cycleAccent(1); bump() },
            onLeft = { cycleAccent(-1); bump() },
            onRight = { cycleAccent(1); bump() },
            icon = "accent",
        ),
        bool("Часы 24 часа", "Формат времени в шапке", "clock", { Prefs.clock24 }, { Prefs.clock24 = it }),
        bool("Дата под часами", "", "date", { Prefs.showDate }, { Prefs.showDate = it }),
        bool("Подписи приложений", "Имена под иконками", "labels", { Prefs.showLabels }, { Prefs.showLabels = it }),
        bool("Карточки по нижнему краю", "Сетка прижата к низу экрана", "bottom", { Prefs.alignBottom }, { Prefs.alignBottom = it }),
        SettingRow(
            "Погода",
            "Отображение, источник, город, осадки, ветер",
            onOff(Prefs.weatherShow),
            onOk = { Ui.screen = Screen.WEATHER },
            icon = "weather",
        ),
        // новогодний декор и его переключатель — только в сезоне (декабрь — 10 января)
        if (newYearSeason())
            bool("Новогодний декор", "Снег на плитках и гирлянда в шапке", "snow", { Prefs.newYearDecor }, { Prefs.newYearDecor = it })
        else null,
        intOpt("Колонок в сетке", "4 – 7", "cols", { Prefs.columns }, { Prefs.columns = it.coerceIn(4, 7) }),
        run {
            val shapeName = CARD_SHAPES.firstOrNull { it.first == Prefs.cardShape }?.second ?: CARD_SHAPES[0].second
            val step: (Int) -> Unit = { dir ->
                val i = CARD_SHAPES.indexOfFirst { it.first == Prefs.cardShape }.let { if (it < 0) 0 else it }
                Prefs.cardShape = CARD_SHAPES[(i + dir + CARD_SHAPES.size) % CARD_SHAPES.size].first
                bump()
            }
            SettingRow(
                "Форма карточек",
                "Внешний вид плиток на главном",
                shapeName,
                onOk = { step(1) },
                onLeft = { step(-1) },
                onRight = { step(1) },
                icon = "shape",
            )
        },
        run {
            val stepA: (Int) -> Unit = { d ->
                Prefs.cardAlpha = (Prefs.cardAlpha + d).coerceIn(0, 100)
                bump()
            }
            SettingRow(
                "Прозрачность карточек",
                "0 — насквозь, 100 — плотные",
                "${Prefs.cardAlpha}%",
                onOk = { stepA(10) },
                onLeft = { stepA(-10) },
                onRight = { stepA(10) },
                icon = "alpha",
            )
        },
        run {
            val names = listOf("Выкл", "Вкл", "Вкл с размытием")
            val stepG: (Int) -> Unit = { d ->
                Prefs.glassMode = (Prefs.glassMode + d + 3) % 3
                bump()
            }
            SettingRow(
                "Эффект стекла",
                "Блик и светлая грань; с размытием — обои под плиткой, как в iOS",
                names[Prefs.glassMode],
                onOk = { stepG(1) },
                onLeft = { stepG(-1) },
                onRight = { stepG(1) },
                icon = "glass",
            )
        },
        bool("Home Assistant", "Погода и уведомления из HA · по умолчанию выкл", "ha", { Prefs.haEnabled }, { Prefs.haEnabled = it }),
        SettingRow(
            "Сервер Home Assistant",
            "Поиск в локальной сети (mDNS) — нажмите ОК, чтобы найти",
            haUrlText,
            onOk = onFindHa,
            icon = "haServer",
        ),
        bool("Уведомления из Home Assistant", "persistent_notification на главном экране", "haNotify", { Prefs.haNotify }, { Prefs.haNotify = it }),
        run {
            val (free, total) = memStats(ctx)
            SettingRow(
                "Очистить память",
                "Закрыть фоновые приложения  ·  свободно ${fmtMem(free)} из ${fmtMem(total)}",
                if (Prefs.memFreed > 0) "освобождено ${Prefs.memFreed} МБ" else "",
                onOk = {
                    val freed = cleanMemory(ctx)
                    Prefs.memFreed = (freed / (1024L * 1024L)).toInt()
                    bump()
                },
                icon = "clean",
            )
        },
        SettingRow(
            "Обои рабочего стола",
            "Галерея обоев, фото из памяти или USB-накопителя",
            if (Prefs.wallpaper.isEmpty()) "Фон темы" else "Фото",
            onOk = { pickWallpaper() },
            icon = "wallpaper",
        ),
        if (Prefs.wallpaper.isNotEmpty()) {
            SettingRow(
                "Сбросить обои",
                "Вернуть фон темы",
                "",
                onOk = { Prefs.wallpaper = ""; bump() },
                icon = "wallpaperReset",
            )
        } else null,
        SettingRow("Сбросить избранное", "Открепить все приложения", "", onOk = { Prefs.favorites(emptyList()); bump() }, icon = "favReset"),
        SettingRow(
            "Сохранить бэкап настроек",
            "Все настройки и избранное → Download/drtsLauncher/backupДДММГГ.json (переживает переустановку)",
            backupMsg.ifEmpty { "Сохранить" },
            onOk = onBackup,
            icon = "backup",
        ),
        SettingRow(
            "Восстановить из бэкапа",
            "Последний backup*.json из Download/drtsLauncher, лончер перезапустится",
            restoreMsg.ifEmpty { "Восстановить" },
            onOk = onRestore,
            icon = "restore",
        ),
        SettingRow(
            "О приложении",
            "Автор: drts · Помощник-создатель: Hermes AI · github.com/drts-sv/drtsLauncher",
            when {
                checking -> "Проверяем обновления…"
                downloading -> "Обновление… $progress%"
                updateNote.isNotEmpty() -> updateNote
                else -> versionLabel
            },
            onOk = onCheckUpdate,
            icon = "about",
        ),
    ).filterNotNull()
}

@Composable
fun SettingsScreen(theme: BgTheme, accent: Accent) {
    val ctx = LocalContext.current
    val rev = Events.settings
    var sel by remember { mutableIntStateOf(0) }

    // сброс «освобождено N МБ» при новом входе в настройки
    LaunchedEffect(Unit) {
        if (Prefs.memFreed != 0) {
            Prefs.memFreed = 0
            Events.settings++
        }
    }
    val versionName = remember {
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?" }.getOrDefault("?")
    }
    val versionLabel = remember {
        runCatching {
            val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            "drts Launcher ${pi.versionName ?: "?"} · сборка ${androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(pi)}"
        }.getOrDefault("drts Launcher")
    }
    var updateNote by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0) }
    var updateInfo by remember { mutableStateOf<Updates.Info?>(null) }
    var haScan by remember { mutableStateOf("") }
    var backupNote by remember { mutableStateOf("") }
    var restoreNote by remember { mutableStateOf("") }
    var busyBackup by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // Сохранение бэкапа: без разрешения на запись (Android 9) сначала спрашиваем его.
    val doBackup: () -> Unit = {
        if (!busyBackup) {
            busyBackup = true
            backupNote = "Сохраняю…"
            scope.launch {
                val r = withContext(Dispatchers.IO) { Backup.export(ctx) }
                backupNote = r.fold(
                    { "сохранено: ${it.substringAfterLast('/')}" },
                    { "ошибка: ${it.message}" },
                )
                busyBackup = false
            }
        }
    }
    val askWritePerm = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { _ -> doBackup() }

    val rows = remember(rev, updateNote, checking, downloading, progress, backupNote, restoreNote, haScan) {
        buildSettings(
            ctx,
            versionLabel,
            updateNote,
            checking,
            downloading,
            progress,
            haUrlText = when {
                haScan.isNotEmpty() -> haScan
                Prefs.haUrl.isNotEmpty() -> Prefs.haUrl
                BuildConfig.HA_URL.isNotBlank() -> BuildConfig.HA_URL.trim()
                else -> "не выбран"
            },
            onFindHa = {
                haScan = "Ищу Home Assistant в сети…"
                HaDiscovery.find(ctx) { url ->
                    if (url != null) {
                        Prefs.haUrl = url
                        haScan = "Найден: $url"
                        Events.settings++
                    } else {
                        haScan = "Сервер не найден — включён адрес из сборки"
                    }
                }
            },
            onCheckUpdate = {
                if (!checking && !downloading) {
                    val inf = updateInfo
                    if (inf != null) {
                        // обновление найдено — скачиваем и отдаём системному установщику
                        downloading = true
                        progress = 0
                        updateNote = ""
                        scope.launch {
                            val f = withContext(Dispatchers.IO) {
                                Updates.download(ctx, inf) { p -> progress = p }
                            }
                            downloading = false
                            if (f == null) {
                                updateNote = "Не удалось скачать обновление"
                            } else {
                                // установщик сам покажет экран разрешения, если «неизвестные источники» выключены
                                val ok = Updates.install(ctx, f)
                                // уже передан установщику — сбрасываем, чтобы повторный OK не качал APK заново
                                updateInfo = null
                                if (!ok) {
                                    updateNote = "Разрешите установку приложений и нажмите ОК"
                                    Updates.openInstallPermission(ctx)
                                } else {
                                    updateNote = "Установщик ${inf.tag} открыт — подтвердите установку"
                                }
                            }
                        }
                    } else {
                        checking = true
                        updateNote = ""
                        scope.launch {
                            val r = withContext(Dispatchers.IO) { Updates.check(versionName) }
                            val found = if (r.startsWith("Доступно обновление")) {
                                withContext(Dispatchers.IO) { Updates.latest() }
                            } else null
                            updateInfo = found
                            updateNote = if (found != null) "$r — ОК: скачать и установить" else r
                            checking = false
                        }
                    }
                }
            },
            bump = { Events.settings++ },
            pickWallpaper = { Ui.screen = Screen.WALLPAPERS },
            backupMsg = backupNote,
            restoreMsg = restoreNote,
            onBackup = {
                val granted = Build.VERSION.SDK_INT > 28 ||
                    ctx.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
                if (!granted) {
                    backupNote = "Нужно разрешение на запись в память…"
                    runCatching { askWritePerm.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) }
                        .onFailure { doBackup() }
                } else doBackup()
            },
            onRestore = {
                val f = Backup.latest(ctx)
                if (f == null) {
                    restoreNote = "Файл бэкапа не найден"
                } else {
                    restoreNote = "Восстанавливаю…"
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { Backup.restore(ctx, f.absolutePath) }
                        r.onSuccess { restoreNote = it }
                        r.onFailure { restoreNote = "ошибка: ${it.message}" }
                        if (r.isSuccess) {
                            kotlinx.coroutines.delay(700)
                            Backup.restartApp(ctx)
                        }
                    }
                }
            },
        )
    }
    val focus = remember { FocusRequester() }
    grabRootFocus(focus)
    val listState = rememberLazyListState()
    LaunchedEffect(sel) { if (sel >= 0) runCatching { listState.animateScrollToItem(sel) } }
    // OK на строке-параметре выбирает её (editing), ← → меняют значение, OK фиксирует
    var editing by remember { mutableStateOf(false) }

    val okRef = rememberUpdatedState(newValue = { rows.getOrNull(sel)?.onOk?.invoke() })
    val leftRef = rememberUpdatedState(newValue = { rows.getOrNull(sel)?.onLeft?.invoke() })
    val rightRef = rememberUpdatedState(newValue = { rows.getOrNull(sel)?.onRight?.invoke() })

    Box(
        Modifier
            .fillMaxSize()
            .focusRequester(focus)
            .focusable()
            .onPreviewKeyEvent { ev ->
                val kc = ev.nativeKeyEvent.keyCode
                val down = ev.type == KeyEventType.KeyDown
                when (kc) {
                    AK.KEYCODE_DPAD_UP -> {
                        if (down) {
                            editing = false
                            // sel == -1 — кнопка «Файловый менеджер» в шапке
                            if (sel > 0) sel-- else sel = -1
                        }
                        true
                    }
                    AK.KEYCODE_DPAD_DOWN -> {
                        if (down) {
                            editing = false
                            if (sel < 0) sel = 0 else if (sel < rows.lastIndex) sel++
                        }
                        true
                    }
                    AK.KEYCODE_DPAD_LEFT -> {
                        if (down && editing) leftRef.value()
                        true
                    }
                    AK.KEYCODE_DPAD_RIGHT -> {
                        if (down && editing) rightRef.value()
                        true
                    }
                    AK.KEYCODE_DPAD_CENTER, AK.KEYCODE_ENTER, AK.KEYCODE_NUMPAD_ENTER -> {
                        if (down && ev.nativeKeyEvent.repeatCount == 0) {
                            if (sel < 0) {
                                Ui.screen = Screen.FILES
                            } else {
                                val r = rows.getOrNull(sel)
                                val param = r != null && (r.onLeft != null || r.onRight != null)
                                when {
                                    editing -> editing = false
                                    param -> editing = true
                                    else -> okRef.value()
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
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Настройки", color = theme.text, fontSize = 32.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.weight(1f))
                Text(
                    if (editing) "← → — изменить  ·  OK — подтвердить"
                    else "↑↓ — выбор  ·  OK — выбрать",
                    color = theme.text2.copy(alpha = 0.75f),
                    fontSize = 13.sp,
                )
                Spacer(Modifier.width(16.dp))
                // отдельная кнопка файлового менеджера в шапке (фокус — ↑ от первой строки)
                Box(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (sel < 0) theme.panelHi else theme.panel.copy(alpha = 0.6f))
                        .border(
                            if (sel < 0) 2.dp else 1.dp,
                            if (sel < 0) accent.color else Color.White.copy(alpha = 0.12f),
                            RoundedCornerShape(12.dp),
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Glyph("files", color = if (sel < 0) accent.color else theme.text2, size = 22.dp)
                }
            }
            Spacer(Modifier.height(12.dp))
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                itemsIndexed(rows) { i, row ->
                    SettingRowView(row, i == sel, theme, accent, editing = i == sel && editing)
                }
            }
            HintBar("BACK — на главный экран", theme)
        }
    }
}

@Composable
internal fun SettingRowView(row: SettingRow, focused: Boolean, theme: BgTheme, accent: Accent, editing: Boolean = false) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (focused) theme.panelHi else theme.panel.copy(alpha = 0.45f))
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) accent.color else Color.White.copy(alpha = 0.06f),
                shape = RoundedCornerShape(14.dp),
            )
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (row.icon.isNotEmpty()) {
            Glyph(row.icon, color = if (focused) accent.color else theme.text2.copy(alpha = 0.85f), size = 20.dp)
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                row.title,
                color = theme.text,
                fontSize = 18.sp,
                fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (row.hint.isNotEmpty()) {
                Text(
                    row.hint,
                    color = theme.text2,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (row.value.isNotEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = if (editing) {
                    Modifier
                        .padding(start = 16.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(accent.color.copy(alpha = 0.18f))
                } else Modifier.padding(start = 16.dp),
            ) {
                if (editing) Text("◀", color = accent.color, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 8.dp))
                Text(
                    row.value,
                    color = if (focused) accent.color else theme.text2,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(vertical = if (editing) 6.dp else 0.dp),
                )
                if (editing) Text("▶", color = accent.color, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 8.dp))
            }
        }
    }
}
