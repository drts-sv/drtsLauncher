package com.drts.launcher

import android.view.KeyEvent as AK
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private fun onOffW(v: Boolean): String = if (v) "Вкл" else "Выкл"

private val WEATHER_SOURCES = listOf("Интернет (open-meteo)", "Home Assistant + интернет")

/** Все погодные настройки одним экраном: показ, источник, город, осадки, ветер. */
@Composable
fun WeatherScreen(theme: BgTheme, accent: Accent) {
    var sel by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val rev = Events.settings

    val rows = remember(rev, note, busy) {
        fun boolW(title: String, hint: String, icon: String, get: () -> Boolean, set: (Boolean) -> Unit): SettingRow {
            val t: () -> Unit = { set(!get()); Events.settings++ }
            return SettingRow(title, hint, onOffW(get()), onOk = t, onLeft = t, onRight = t, icon = icon)
        }
        fun optW(title: String, hint: String, icon: String, names: List<String>, idx: () -> Int, set: (Int) -> Unit): SettingRow {
            val step: (Int) -> Unit = { d ->
                val n = names.size
                set(((idx() + d) % n + n) % n)
                Events.settings++
            }
            return SettingRow(title, hint, names.getOrElse(idx()) { names.first() }, onOk = { step(1) }, onLeft = { step(-1) }, onRight = { step(1) }, icon = icon)
        }

        val cached = WeatherRepo.cached()
        val cityNames = listOf("По сети (IP)") + WEATHER_CITIES.map { it.name }
        val cityIdx: () -> Int = {
            val o = Prefs.weatherCityOverride
            if (o.isEmpty()) 0 else (WEATHER_CITIES.indexOfFirst { it.name == o } + 1).coerceAtLeast(0)
        }

        listOf<SettingRow?>(
            boolW(
                "Отображать погоду",
                "Погода в шапке главного экрана",
                "weather",
                { Prefs.weatherShow },
                { Prefs.weatherShow = it },
            ),
            optW(
                "Источник погоды",
                "Температура и ветер из датчиков Home Assistant или из сети",
                "ha",
                WEATHER_SOURCES,
                { Prefs.weatherSource },
                { Prefs.weatherSource = it; WeatherRepo.invalidate() },
            ),
            optW(
                "Город",
                "Координаты для прогноза: по сети (IP) или вручную",
                "city",
                cityNames,
                cityIdx,
                { i ->
                    Prefs.weatherCityOverride = if (i <= 0) "" else WEATHER_CITIES[i - 1].name
                    WeatherRepo.invalidate()
                },
            ),
            boolW("Город в шапке", "Показывать название города под температурой", "city", { Prefs.weatherCityShow }, { Prefs.weatherCityShow = it }),
            boolW(
                "Осадки по прогнозу",
                "Показывать только когда осадки реально есть по прогнозу",
                "rain",
                { Prefs.weatherPrecipShow },
                { Prefs.weatherPrecipShow = it },
            ),
            boolW("Ветер в шапке", "Скорость, направление и слово по шкале Бофорта", "wind", { Prefs.weatherWindShow }, { Prefs.weatherWindShow = it }),
            SettingRow(
                "Обновить сейчас",
                when {
                    busy -> "Запрашиваю прогноз…"
                    note.isNotEmpty() -> note
                    cached != null -> "Сейчас: ${cached.temp}° ${cached.label}".trim()
                    else -> "Данных ещё нет"
                },
                if (busy) "…" else "Обновить",
                onOk = {
                    if (!busy) {
                        busy = true
                        note = ""
                        scope.launch {
                            val w = withContext(Dispatchers.IO) { WeatherRepo.fetch() }
                            note = if (w != null) {
                                buildList {
                                    add("${w.temp}°")
                                    if (w.label.isNotEmpty()) add(w.label)
                                    if (w.precip >= 0) add("осадки ${w.precip}%")
                                }.joinToString(" · ")
                            } else "Нет связи или не задан город"
                            busy = false
                            Events.settings++
                        }
                    }
                },
                icon = "weather",
            ),
        ).filterNotNull()
    }

    val focus = remember { FocusRequester() }
    grabRootFocus(focus)
    val listState = rememberLazyListState()
    LaunchedEffect(sel) { runCatching { listState.animateScrollToItem(sel) } }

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
                            if (sel > 0) sel--
                        }
                        true
                    }
                    AK.KEYCODE_DPAD_DOWN -> {
                        if (down) {
                            editing = false
                            if (sel < rows.lastIndex) sel++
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
                            val r = rows.getOrNull(sel)
                            val param = r != null && (r.onLeft != null || r.onRight != null)
                            when {
                                editing -> editing = false
                                param -> editing = true
                                else -> okRef.value()
                            }
                        }
                        true
                    }
                    AK.KEYCODE_BACK -> {
                        if (down) {
                            if (editing) editing = false else Ui.screen = Screen.SETTINGS
                        }
                        true
                    }
                    else -> false
                }
            },
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 24.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Glyph("weather", color = accent.color, size = 26.dp)
                Spacer(Modifier.width(12.dp))
                Text("Погода", color = theme.text, fontSize = 32.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.weight(1f))
                Text(
                    if (editing) "← → — изменить  ·  OK — подтвердить" else "↑↓ — выбор  ·  OK — выбрать",
                    color = theme.text2.copy(alpha = 0.75f),
                    fontSize = 13.sp,
                )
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
            HintBar("BACK — в настройки", theme)
        }
    }
}
