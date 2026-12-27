package com.drts.launcher

import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent as AK
import androidx.compose.foundation.focusable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

sealed interface HItem {
    data class Fav(val e: AppEntry) : HItem
    data class Recent(val e: AppEntry) : HItem
    object AddApps : HItem
}

private fun itemKey(i: HItem): String = when (i) {
    is HItem.Fav -> "f:" + i.e.comp
    is HItem.Recent -> "r:" + i.e.comp
    HItem.AddApps -> "add"
}

/** Открыть системные настройки Android TV. */
fun openSystemSettings(ctx: android.content.Context) {
    try {
        ctx.startActivity(
            Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: Exception) {
    }
}

@Composable
fun HomeScreen(theme: BgTheme, accent: Accent) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val press = remember { Press() }
    val pressDown = remember { Press() }
    val net = rememberNetInfo()
    var weather by remember { mutableStateOf(WeatherRepo.cached()) }

    // Погода: при возврате на главный — всегда свежая температура из Home Assistant,
    // открытая метео (состояние/город) — при устаревании кэша; плюс раз в 15 минут
    LaunchedEffect(Events.resume) {
        suspend fun refresh() {
            if (weather == null || WeatherRepo.stale()) {
                val w = withContext(Dispatchers.IO) { WeatherRepo.fetch() }
                if (w != null) weather = w
            }
            val ha = withContext(Dispatchers.IO) { WeatherRepo.haTemp() }
            if (ha != null) {
                val t = Math.round(ha).toInt()
                Prefs.weatherTemp = t
                val cur = weather
                if (cur == null) weather = WeatherInfo(t, -1, "")
                else if (cur.temp != t) weather = cur.copy(temp = t)
            }
        }
        refresh()
        while (true) {
            delay(15 * 60 * 1000L)
            refresh()
        }
    }

    // Уведомления Home Assistant (persistent_notification): при возврате и раз в 45 с
    val haNotify = Prefs.haEnabled && Prefs.haNotify
    var notes by remember { mutableStateOf<List<HaNote>>(emptyList()) }
    LaunchedEffect(haNotify, Events.resume) {
        if (!haNotify) {
            notes = emptyList()
            return@LaunchedEffect
        }
        while (true) {
            val n = withContext(Dispatchers.IO) { HaNotify.fetch() }
            if (n != null) notes = n
            delay(45_000)
        }
    }

    var all by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var favs by remember { mutableStateOf(Prefs.favorites()) }
    var recents by remember { mutableStateOf(Prefs.recents()) }
    val cols = Prefs.columns
    val showLabels = Prefs.showLabels
    val showRecents = Prefs.showRecents

    LaunchedEffect(Events.resume, Events.pkg) {
        val loaded = withContext(Dispatchers.IO) { AppsRepo.all(ctx) }
        all = loaded
        val installed = loaded.map { it.pkg }.toSet()
        // чистка только реально удалённых пакетов: обновление (REPLACING) пакет не удаляет
        val nf = favs.filter { s -> AppsRepo.pkgOf(s)?.let { it in installed } == true }
        if (nf != favs) {
            Prefs.favorites(nf)
            favs = nf
        }
        val nr = recents.filter { s -> AppsRepo.pkgOf(s)?.let { it in installed } == true }
        if (nr != recents) {
            Prefs.recents(nr)
            recents = nr
        }
        loading = false
    }

    val byComp = remember(all) { all.associateBy { it.comp } }
    val byPkg = remember(all) { all.groupBy { it.pkg } }
    val favEntries = remember(favs, all) {
        favs.mapNotNull { s -> byComp[s] ?: AppsRepo.pkgOf(s)?.let { p -> byPkg[p]?.firstOrNull() } }
    }
    val recentEntries = remember(recents, all) {
        recents.mapNotNull { s -> byComp[s] ?: AppsRepo.pkgOf(s)?.let { p -> byPkg[p]?.firstOrNull() } }
    }

    val contentRows: List<List<HItem>> = remember(favEntries, recentEntries, cols, showRecents) {
        buildList {
            if (showRecents && recentEntries.isNotEmpty()) add(recentEntries.take(cols).map { HItem.Recent(it) })
            val main = favEntries.map { HItem.Fav(it) } + HItem.AddApps
            main.chunked(cols).forEach { add(it) }
        }
    }

    // selRow: 0 — шапка (чип сети и шестерёнка), 1.. — строки сетки contentRows[selRow-1]
    var selRow by remember { mutableIntStateOf(1) }
    var c by remember { mutableIntStateOf(0) }
    var moving by remember { mutableStateOf(false) }
    var cleaning by remember { mutableStateOf(false) }
    var cleanNote by remember { mutableStateOf("") }

    fun runClean() {
        if (cleaning) return
        cleaning = true
        cleanNote = ""
        scope.launch {
            val freed = withContext(Dispatchers.IO) { cleanMemory(ctx) }
            cleaning = false
            cleanNote = if (freed > 0) "Память очищена · освобождено ${freed / 1048576} МБ" else "Память очищена"
            delay(3000)
            if (!cleaning) cleanNote = ""
        }
    }

    fun clampTo() {
        if (contentRows.isEmpty()) return
        if (selRow > contentRows.size) selRow = contentRows.size
        if (selRow > 0) {
            val row = contentRows[selRow - 1]
            if (c > row.size - 1) c = row.size - 1
            if (c < 0) c = 0
        }
    }

    /** Ручная сортировка: сдвинуть выбранную плитку избранного на delta позиций. */
    fun moveSelected(delta: Int) {
        if (selRow <= 0) return
        val item = contentRows.getOrNull(selRow - 1)?.getOrNull(c) as? HItem.Fav ?: return
        val cur = Prefs.favorites().toMutableList()
        val idx = cur.indexOfFirst { appsPkgEq(it, item.e) }
        if (idx < 0) return
        val ni = (idx + delta).coerceIn(0, cur.size - 1)
        if (ni == idx) return
        val v = cur.removeAt(idx)
        cur.add(ni, v)
        Prefs.favorites(cur)
        favs = cur
        val entries = cur.mapNotNull { s -> byComp[s] ?: AppsRepo.pkgOf(s)?.let { p -> byPkg[p]?.firstOrNull() } }
        val fi = entries.indexOfFirst { it.comp == item.e.comp }.coerceAtLeast(0)
        val offset = if (showRecents && recentEntries.isNotEmpty()) 1 else 0
        selRow = offset + fi / cols + 1
        c = fi % cols
    }

    LaunchedEffect(contentRows.size, cols, showRecents) { clampTo() }

    val focus = remember { FocusRequester() }
    grabRootFocus(focus)
    val listState = rememberLazyListState()
    LaunchedEffect(selRow, contentRows.size) {
        if (selRow > 0 && contentRows.isNotEmpty()) {
            runCatching { listState.animateScrollToItem(selRow - 1) }
        }
    }

    val doActivate: () -> Unit = {
        if (selRow == 0) {
            when (c) {
                cols - 1 -> Ui.screen = Screen.SETTINGS
                cols - 2 -> runClean()
                else -> openSystemSettings(ctx)
            }
        } else {
            val item = contentRows.getOrNull(selRow - 1)?.getOrNull(c)
            when (item) {
                is HItem.Fav -> {
                    Prefs.addRecent(item.e.comp)
                    recents = Prefs.recents()
                    AppsRepo.launch(ctx, item.e)
                }
                is HItem.Recent -> {
                    Prefs.addRecent(item.e.comp)
                    recents = Prefs.recents()
                    AppsRepo.launch(ctx, item.e)
                }
                HItem.AddApps -> Ui.screen = Screen.APPS
                null -> {}
            }
        }
    }
    val doLong: () -> Unit = {
        if (selRow > 0) {
            val item = contentRows.getOrNull(selRow - 1)?.getOrNull(c)
            when (item) {
                is HItem.Fav -> {
                    // удержание OK на избранном — ручная сортировка плитки
                    moving = true
                }
                is HItem.Recent -> {
                    val nr = recents.filter { AppsRepo.pkgOf(it) != item.e.pkg }
                    Prefs.recents(nr)
                    recents = nr
                }
                else -> {}
            }
        }
    }
    val shortRef = rememberUpdatedState(doActivate)
    val longRef = rememberUpdatedState(doLong)

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .focusRequester(focus)
            .focusable()
            .onPreviewKeyEvent { ev ->
                val kc = ev.nativeKeyEvent.keyCode
                val down = ev.type == KeyEventType.KeyDown
                if (moving) {
                    return@onPreviewKeyEvent when (kc) {
                        AK.KEYCODE_DPAD_LEFT, AK.KEYCODE_DPAD_UP -> {
                            if (down) moveSelected(-1)
                            true
                        }
                        AK.KEYCODE_DPAD_RIGHT, AK.KEYCODE_DPAD_DOWN -> {
                            if (down) moveSelected(1)
                            true
                        }
                        AK.KEYCODE_DPAD_CENTER, AK.KEYCODE_ENTER, AK.KEYCODE_NUMPAD_ENTER, AK.KEYCODE_BACK -> {
                            if (down && ev.nativeKeyEvent.repeatCount == 0) moving = false
                            true
                        }
                        else -> false
                    }
                }
                when (kc) {
                    AK.KEYCODE_DPAD_UP -> {
                        if (down) {
                            if (selRow > 0) {
                                selRow--
                                if (selRow == 0) {
                                    // в шапке: чип сети (cols-3), очистка (cols-2) или шестерёнка (cols-1)
                                    c = if (c >= cols - 3) c.coerceAtMost(cols - 1) else cols - 1
                                } else {
                                    clampTo()
                                }
                            }
                        }
                        true
                    }
                    AK.KEYCODE_DPAD_DOWN -> {
                        if (down) {
                            val ne = ev.nativeKeyEvent
                            if (ne.repeatCount == 0) {
                                if (selRow == 0) {
                                    if (contentRows.isNotEmpty()) {
                                        selRow = 1
                                        c = c.coerceAtMost(contentRows[0].size - 1)
                                    }
                                } else if (contentRows.isNotEmpty() && selRow - 1 < contentRows.lastIndex) {
                                    selRow++
                                    clampTo()
                                }
                                // удержание DOWN — экран «Все приложения» (#263)
                                pressDown.longFired = false
                                pressDown.job?.cancel()
                                pressDown.job = scope.launch {
                                    delay(500)
                                    pressDown.longFired = true
                                    Ui.screen = Screen.APPS
                                }
                            } else if (!pressDown.longFired) {
                                // автоповтор, пока не сработало удержание
                                if (selRow == 0) {
                                    if (contentRows.isNotEmpty()) {
                                        selRow = 1
                                        c = c.coerceAtMost(contentRows[0].size - 1)
                                    }
                                } else if (contentRows.isNotEmpty() && selRow - 1 < contentRows.lastIndex) {
                                    selRow++
                                    clampTo()
                                }
                            }
                        } else {
                            pressDown.job?.cancel()
                            pressDown.job = null
                        }
                        true
                    }
                    AK.KEYCODE_DPAD_LEFT -> {
                        if (down) {
                            if (selRow == 0) {
                                if (c > cols - 3) c--
                            } else if (c > 0) c--
                        }
                        true
                    }
                    AK.KEYCODE_DPAD_RIGHT -> {
                        if (down) {
                            if (selRow == 0) {
                                if (c < cols - 1) c++
                            } else if (contentRows.getOrNull(selRow - 1)?.let { c < it.size - 1 } == true) c++
                        }
                        true
                    }
                    AK.KEYCODE_DPAD_CENTER, AK.KEYCODE_ENTER, AK.KEYCODE_NUMPAD_ENTER -> {
                        if (down) {
                            val ne = ev.nativeKeyEvent
                            if (ne.repeatCount == 0) {
                                press.longFired = false
                                press.at = SystemClock.uptimeMillis()
                                press.job?.cancel()
                                press.job = scope.launch {
                                    delay(450)
                                    press.longFired = true
                                    longRef.value()
                                }
                            } else if (!press.longFired) {
                                // автоповтор пульта (или --longpress) — это удержание
                                press.longFired = true
                                press.job?.cancel()
                                press.job = null
                                longRef.value()
                            }
                        } else {
                            val j = press.job
                            press.job = null
                            if (j != null && j.isActive) {
                                j.cancel()
                                if (!press.longFired && SystemClock.uptimeMillis() - press.at < 450) shortRef.value()
                            }
                        }
                        true
                    }
                    else -> false
                }
            },
    ) {
        val gap = 14.dp
        val pad = 40.dp
        // 12.dp = горизонтальный contentPadding LazyColumn (6dp×2) — иначе последняя плитка не влезает и ужимается
        val cellW = ((maxWidth - pad * 2 - gap * (cols - 1) - 12.dp) / cols).coerceAtLeast(64.dp)
        Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(horizontal = pad, vertical = 22.dp)) {
            Header(
                theme = theme,
                accent = accent,
                net = net,
                weather = weather,
                netFocused = (selRow == 0 && c == cols - 3),
                cleanFocused = (selRow == 0 && c == cols - 2),
                gearFocused = (selRow == 0 && c == cols - 1),
                cleaning = cleaning,
            )
            Spacer(Modifier.height(12.dp))
            if (loading) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    LoadingDots(accent.color)
                }
            } else LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(top = 10.dp, bottom = 8.dp, start = 6.dp, end = 6.dp),
                verticalArrangement = if (Prefs.alignBottom) Arrangement.spacedBy(gap, Alignment.Bottom)
                else Arrangement.spacedBy(gap),
            ) {
                itemsIndexed(
                    items = contentRows,
                    key = { _, row -> row.joinToString("|") { itemKey(it) } },
                ) { ri, row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                        row.forEachIndexed { ci, item ->
                            key(itemKey(item)) {
                                val snowKey = remember(item) { itemKey(item).hashCode() }
                                DisposableEffect(snowKey) { onDispose { SnowField.drop(snowKey) } }
                                Box(
                                    Modifier
                                        .width(cellW)
                                        .onGloballyPositioned { c -> SnowField.put(snowKey, c.boundsInRoot()) },
                                ) {
                                    val f = (selRow == ri + 1 && ci == c)
                                    // трапеции развёрнуты вершинами через одну карточку
                                    val flip = (ri + ci) % 2 == 1
                                    when (item) {
                                        is HItem.Fav -> AppTile(item.e, f, theme, accent, showLabels, moving = f && moving, flip = flip)
                                        is HItem.Recent -> AppTile(item.e, f, theme, accent, showLabels, small = true, flip = flip)
                                        HItem.AddApps -> ActionTile("Все приложения", f, theme, accent, showLabels, cellW, flip = flip)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (haNotify && notes.isNotEmpty()) {
                HaNotes(notes, theme, accent, Modifier.fillMaxWidth().padding(top = 10.dp))
            }
            HintBar(
                when {
                    moving -> "▲ ◀ — раньше  ·  ▼ ▶ — позже  ·  OK — готово"
                    cleaning -> "Очистка памяти…"
                    cleanNote.isNotEmpty() -> cleanNote
                    else -> "OK — открыть  ·  удерживайте OK — сортировка плитки  ·  ▲ — сеть, очистка и настройки"
                },
                theme,
            )
        }
        SnowOverlay()
        }
    }
}

/** Плашки уведомлений Home Assistant — в потоке под сеткой, в стиле карточек из настроек. */
@Composable
private fun HaNotes(notes: List<HaNote>, theme: BgTheme, accent: Accent, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        notes.take(2).forEach { n -> HaNoteCard(n, theme, accent) }
    }
}

@Composable
private fun HaNoteCard(n: HaNote, theme: BgTheme, accent: Accent, modifier: Modifier = Modifier) {
    val shape = remember(Prefs.cardShape) { cardShape(Prefs.cardShape) }
    val ca = Prefs.cardAlpha.coerceIn(0, 100) / 100f
    val glass = Prefs.glassMode >= 1
    val useBlur = Prefs.glassMode >= 2 && WpBlur.image != null
    val bg = if (useBlur) Color.Transparent else theme.panel.copy(alpha = ca)
    val bd = if (glass || useBlur) Color.White.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.10f)
    var pos by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier
            .fillMaxWidth()
            .onGloballyPositioned { pos = it.positionInRoot() }
            .cardBg(bg, shape)
            .cardOutline(bd, shape, 1.dp)
            .clip(shape),
    ) {
        if (useBlur) {
            Canvas(Modifier.matchParentSize()) {
                val img = WpBlur.image ?: return@Canvas
                drawTileGlass(img, pos.x, pos.y, WpBlur.areaW.toFloat(), WpBlur.areaH.toFloat(), ca)
            }
        }
        Column(Modifier.padding(horizontal = 18.dp, vertical = 10.dp)) {
            if (n.title.isNotEmpty()) {
                Text(
                    n.title,
                    color = accent.color,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (n.message.isNotEmpty()) {
                Text(
                    n.message,
                    color = theme.text,
                    fontSize = 14.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun appsPkgEq(stored: String, e: AppEntry): Boolean = stored == e.comp || AppsRepo.pkgOf(stored) == e.pkg

@Composable
private fun Header(
    theme: BgTheme,
    accent: Accent,
    net: NetInfo,
    weather: WeatherInfo?,
    netFocused: Boolean,
    cleanFocused: Boolean,
    gearFocused: Boolean,
    cleaning: Boolean,
) {
    val now = rememberTicker()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        // часы и погода — на одной вертикальной середине
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                OutlineText(
                    formatClock(now, Prefs.clock24),
                    color = theme.text,
                    fontSize = 58.sp,
                    lineHeight = 62.sp,
                    fontWeight = FontWeight.Medium,
                )
                if (Prefs.showDate) {
                    OutlineText(
                        formatDate(now),
                        color = theme.text2,
                        fontSize = 18.sp,
                    )
                }
                Spacer(Modifier.height(6.dp))
                NewYearLine(theme = theme)
            }
            if (weather != null) {
                Spacer(Modifier.width(18.dp))
                WeatherChip(weather, theme, accent)
            }
        }
        NetChip(net = net, focused = netFocused, theme = theme, accent = accent)
        Spacer(Modifier.width(10.dp))
        CleanChip(focused = cleanFocused, theme = theme, accent = accent, busy = cleaning)
        Spacer(Modifier.width(10.dp))
        GearButton(focused = gearFocused, theme = theme, accent = accent)
    }
}

/** Погода в шапке: без рамки и фона, только глиф и надписи. */
@Composable
private fun WeatherChip(w: WeatherInfo, theme: BgTheme, accent: Accent) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        WeatherGlyph(code = w.code, color = accent.color, size = 32.dp)
        Spacer(Modifier.width(10.dp))
        Column {
            OutlineText(
                if (w.label.isEmpty()) "${w.temp}°" else "${w.temp}°  ${w.label}",
                color = theme.text,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
            val second = buildList {
                if (w.city.isNotEmpty()) add(w.city)
                if (w.precip >= 0) add("осадки ${w.precip}%")
            }.joinToString(" · ")
            if (second.isNotEmpty()) {
                OutlineText(second, color = theme.text2, fontSize = 12.sp, maxLines = 1)
            }
            if (w.windSpeed >= 0f) {
                val dir = if (w.windDir >= 0) " " + rumbWord(w.windDir) else ""
                val speed = String.format(Locale.US, "%.1f", w.windSpeed)
                OutlineText(
                    "ветер$dir $speed м/с · ${beaufortWord(w.windSpeed)}",
                    color = theme.text2,
                    fontSize = 12.sp,
                    maxLines = 1,
                )
            }
        }
    }
}
