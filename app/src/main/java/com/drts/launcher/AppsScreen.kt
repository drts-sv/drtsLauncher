package com.drts.launcher

import android.os.SystemClock
import android.view.KeyEvent as AK
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AppsScreen(theme: BgTheme, accent: Accent) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val press = remember { Press() }
    var all by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var favs by remember { mutableStateOf(Prefs.favorites()) }
    val cols = Prefs.columns
    val showLabels = Prefs.showLabels

    LaunchedEffect(Events.pkg) {
        all = withContext(Dispatchers.IO) { AppsRepo.all(ctx) }
    }
    var sel by remember { mutableIntStateOf(0) }
    LaunchedEffect(all.size) {
        if (all.isNotEmpty() && sel > all.lastIndex) sel = all.lastIndex
    }
    val grid = rememberLazyGridState()
    val focus = remember { FocusRequester() }
    grabRootFocus(focus)
    LaunchedEffect(sel, cols) {
        if (all.isNotEmpty()) runCatching { grid.animateScrollToItem(sel) }
    }

    val shortRef = rememberUpdatedState(newValue = {
        val e = all.getOrNull(sel)
        if (e != null) {
            Prefs.addRecent(e.comp)
            AppsRepo.launch(ctx, e)
        }
    })
    val longRef = rememberUpdatedState(newValue = {
        val e = all.getOrNull(sel)
        if (e != null) {
            val cur = Prefs.favorites().toMutableList()
            if (!cur.remove(e.comp)) cur.add(e.comp)
            Prefs.favorites(cur)
            favs = cur
        }
    })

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
                        if (down && sel < all.lastIndex) sel++
                        true
                    }
                    AK.KEYCODE_DPAD_UP -> {
                        if (down) sel = (sel - cols).coerceAtLeast(0)
                        true
                    }
                    AK.KEYCODE_DPAD_DOWN -> {
                        if (down && all.isNotEmpty()) sel = (sel + cols).coerceAtMost(all.lastIndex)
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
        Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 24.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Text("Приложения", color = theme.text, fontSize = 32.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(14.dp))
                Text("${all.size}", color = theme.text2, fontSize = 18.sp)
                Spacer(Modifier.weight(1f))
                Text(
                    "OK — открыть  ·  удерживайте OK — закрепить/открепить",
                    color = theme.text2.copy(alpha = 0.75f),
                    fontSize = 13.sp,
                )
            }
            Spacer(Modifier.height(12.dp))
            LazyVerticalGrid(
                columns = GridCells.Fixed(cols),
                state = grid,
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(vertical = 10.dp, horizontal = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                itemsIndexed(all, key = { _, e -> e.comp }) { i, e ->
                    AppTile(
                        entry = e,
                        focused = i == sel,
                        theme = theme,
                        accent = accent,
                        showLabel = showLabels,
                        badge = if (favs.contains(e.comp)) "★" else null,
                    )
                }
            }
            HintBar("BACK — на главный экран", theme)
        }
    }
}
