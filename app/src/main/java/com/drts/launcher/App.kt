package com.drts.launcher

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class Screen { HOME, APPS, SETTINGS, WALLPAPERS, FILES, WEATHER }

/** Счётчики-события: перезапускают загрузку/перечитку префов. */
object Events {
    var resume by mutableIntStateOf(0)
    var pkg by mutableIntStateOf(0)
    var settings by mutableIntStateOf(0)
}

object Ui {
    var screen by mutableStateOf(Screen.HOME)
}

@Composable
fun LauncherRoot() {
    val rev = Events.settings
    val theme = remember(rev) { BG_THEMES.firstOrNull { it.key == Prefs.themeKey } ?: BG_THEMES[0] }
    val accent = remember(rev) { ACCENTS.getOrElse(Prefs.accentIndex) { ACCENTS[0] } }
    val wpUri = remember(rev) { Prefs.wallpaper }

    BackHandler(enabled = Ui.screen == Screen.APPS || Ui.screen == Screen.SETTINGS || Ui.screen == Screen.FILES) { Ui.screen = Screen.HOME }
    BackHandler(enabled = Ui.screen == Screen.HOME) { /* на главном BACK игнорируем */ }

    Box(Modifier.fillMaxSize()) {
        Background(theme, accent, wpUri)
        when (Ui.screen) {
            Screen.HOME -> HomeScreen(theme, accent)
            Screen.APPS -> AppsScreen(theme, accent)
            Screen.SETTINGS -> SettingsScreen(theme, accent)
            Screen.WALLPAPERS -> WallpaperScreen(theme, accent)
            Screen.FILES -> FilesScreen(theme, accent)
            Screen.WEATHER -> WeatherScreen(theme, accent)
        }
    }
}

/** Обои из файла (копия в filesDir/wallpapers): декодируем с понижением под 1920px. */
@Composable
private fun loadWallpaper(path: String): ImageBitmap? {
    val st = produceState<ImageBitmap?>(initialValue = null, path) {
        value = null
        if (path.isEmpty()) return@produceState
        value = withContext(Dispatchers.IO) {
            try {
                val f = java.io.File(path)
                if (!f.exists()) return@withContext null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(f.absolutePath, bounds)
                var sample = 1
                // ограничиваем и по ширине, и по высоте: большие PNG иначе декодируются десятки секунд
                while (bounds.outWidth / (sample * 2) >= 1920 || bounds.outHeight / (sample * 2) >= 1080) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeFile(f.absolutePath, opts)?.asImageBitmap()
            } catch (_: Exception) {
                null
            }
        }
    }
    return st.value
}

@Composable
private fun Background(theme: BgTheme, accent: Accent, wallpaperUri: String) {
    val wp = loadWallpaper(wallpaperUri)
    LaunchedEffect(wallpaperUri, wp) {
        if (wp != null) WpBlur.prepare(wallpaperUri, wp) else WpBlur.clear()
    }
    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned {
                WpBlur.areaW = it.size.width
                WpBlur.areaH = it.size.height
            }
    ) {
        if (wp != null) {
            Image(
                bitmap = wp,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
        // поверх: градиент/затемнение и свечения
        Canvas(Modifier.fillMaxSize()) {
            if (wp != null) {
                drawRect(Color.Black.copy(alpha = 0.42f))
            } else {
                drawRect(brush = Brush.verticalGradient(listOf(theme.top, theme.bottom)))
            }
            val r1 = size.width * 0.55f
            val c1 = Offset(size.width * 0.84f, -size.height * 0.10f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accent.color.copy(alpha = if (wp != null) 0.14f else 0.20f), Color.Transparent),
                    center = c1,
                    radius = r1,
                ),
                radius = r1,
                center = c1,
            )
            val r2 = size.width * 0.50f
            val c2 = Offset(size.width * 0.06f, size.height * 0.95f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(theme.glow.copy(alpha = if (wp != null) 0.10f else 0.14f), Color.Transparent),
                    center = c2,
                    radius = r2,
                ),
                radius = r2,
                center = c2,
            )
        }
    }
}
