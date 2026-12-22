package com.drts.launcher

import androidx.compose.ui.graphics.Color
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Фоновая тема лончера. */
data class BgTheme(
    val key: String,
    val name: String,
    val top: Color,
    val bottom: Color,
    val panel: Color,
    val panelHi: Color,
    val text: Color,
    val text2: Color,
    val glow: Color,
)

val BG_THEMES = listOf(
    BgTheme("aurora", "Aurora", Color(0xFF090E1C), Color(0xFF141B2E), Color(0xFF1A2133), Color(0xFF232C44), Color(0xFFF3F6FB), Color(0xFF98A4B8), Color(0xFF3EA6FF)),
    BgTheme("graphite", "Graphite", Color(0xFF0B0B0E), Color(0xFF17171C), Color(0xFF1C1C22), Color(0xFF27272F), Color(0xFFF2F2F4), Color(0xFF9A9AA5), Color(0xFF9AA3B2)),
    BgTheme("violet", "Violet", Color(0xFF0F0A1D), Color(0xFF1B1233), Color(0xFF221840), Color(0xFF2E2152), Color(0xFFF5F2FF), Color(0xFFAFA2CC), Color(0xFFA98BFF)),
    BgTheme("emerald", "Emerald", Color(0xFF06110F), Color(0xFF0F211C), Color(0xFF152A24), Color(0xFF1D3A30), Color(0xFFEFFBF6), Color(0xFF93AFA4), Color(0xFF3ED6A0)),
)

data class Accent(val name: String, val color: Color)

val ACCENTS = listOf(
    Accent("Синий", Color(0xFF3EA6FF)),
    Accent("Изумруд", Color(0xFF5FD68B)),
    Accent("Бирюза", Color(0xFF2ED3C6)),
    Accent("Оранж", Color(0xFFFF9E3D)),
    Accent("Янтарь", Color(0xFFFFD24D)),
    Accent("Роза", Color(0xFFFF74B3)),
    Accent("Фиалка", Color(0xFFA98BFF)),
    Accent("Красный", Color(0xFFFF5C5C)),
)

fun formatClock(ms: Long, clock24: Boolean): String =
    SimpleDateFormat(if (clock24) "HH:mm" else "h:mm", Locale.getDefault()).format(Date(ms))

fun formatDate(ms: Long): String =
    SimpleDateFormat("EEEE, d MMMM", Locale.getDefault())
        .format(Date(ms))
        .replaceFirstChar { it.titlecase(Locale.getDefault()) }
