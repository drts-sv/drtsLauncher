package com.drts.launcher

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Calendar

/**
 * Сезон новогоднего декора (снег, гирлянда и их переключатель): декабрь и 1–10 января.
 * После 10 января декор и пункт настроек скрываются.
 */
fun newYearSeason(now: Long = System.currentTimeMillis()): Boolean {
    val c = Calendar.getInstance().apply { timeInMillis = now }
    val m = c.get(Calendar.MONTH)
    val d = c.get(Calendar.DAY_OF_MONTH)
    return m == Calendar.DECEMBER || (m == Calendar.JANUARY && d <= 10)
}

/** Сколько дней после Нового года ещё показываем поздравление. */
private const val CONGRATS_DAYS = 7

/** Склонение: 1 день, 2–4 дня, 5+ дней. */
private fun daysWord(n: Int): String {
    val m10 = n % 10
    val m100 = n % 100
    return when {
        m10 == 1 && m100 != 11 -> "день"
        m10 in 2..4 && m100 !in 12..14 -> "дня"
        else -> "дней"
    }
}

/**
 * Строка под датой (в стиле часов и даты, без карточки):
 * - с 1 декабря (за месяц) по 31 декабря — обратный отсчёт;
 * - 1–7 января — «С Новым годом!»;
 * - всё остальное время — ничего.
 */
@Composable
fun NewYearLine(theme: BgTheme, accent: Accent) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(500)
        }
    }
    val c = Calendar.getInstance().apply { timeInMillis = now }
    val month = c.get(Calendar.MONTH)
    val day = c.get(Calendar.DAY_OF_MONTH)
    val showCount = month == Calendar.DECEMBER
    val showCongrats = month == Calendar.JANUARY && day <= CONGRATS_DAYS
    if (!showCount && !showCongrats) return

    Column(Modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        if (showCongrats) {
            OutlineText("С Новым годом!", color = theme.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        } else {
            val target = Calendar.getInstance().apply {
                set(c.get(Calendar.YEAR) + 1, Calendar.JANUARY, 1, 0, 0, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val left = (target - now).coerceAtLeast(0L)
            val days = (left / 86_400_000L).toInt()
            val rest = left % 86_400_000L
            val hh = (rest / 3_600_000L).toInt()
            val mm = (rest / 60_000L % 60L).toInt()
            val ss = (rest / 1000L % 60L).toInt()
            OutlineText("До Нового года осталось", color = theme.text2, fontSize = 14.sp)
            when {
                // часов не осталось — только минуты, ещё крупнее и цветом акцента
                days == 0 && hh == 0 -> OutlineText(
                    String.format("%02d:%02d", mm, ss),
                    color = accent.color,
                    fontSize = 40.sp,
                    fontWeight = FontWeight.Bold,
                )
                // дни не показываем — только часы, крупнее и цветом акцента
                days == 0 -> OutlineText(
                    String.format("%02d:%02d:%02d", hh, mm, ss),
                    color = accent.color,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                )
                else -> OutlineText(
                    String.format("%d %s  %02d:%02d:%02d", days, daysWord(days), hh, mm, ss),
                    color = theme.text,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}
