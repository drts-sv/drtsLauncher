package com.drts.launcher

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Calendar

private fun newYearTarget(nowMs: Long): Long {
    val c = Calendar.getInstance()
    c.timeInMillis = nowMs
    val y = c.get(Calendar.YEAR)
    return Calendar.getInstance().apply {
        set(y + 1, Calendar.JANUARY, 1, 0, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

/** Строка под датой: обратный отсчёт до Нового года (без карточки, в стиле часов и даты). */
@Composable
fun NewYearLine(theme: BgTheme) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(500)
        }
    }
    val left = newYearTarget(now) - now
    val days = (left / 86_400_000L).toInt()
    val rest = left % 86_400_000L
    val hh = (rest / 3_600_000L).toInt()
    val mm = (rest / 60_000L % 60L).toInt()
    val ss = (rest / 1000L % 60L).toInt()

    Column(Modifier) {
        if (left <= 0) {
            Text("С Новым годом!", color = theme.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        } else {
            Text("До Нового года осталось", color = theme.text2, fontSize = 14.sp)
            Text(
                String.format("%d дн  %02d:%02d:%02d", days, hh, mm, ss),
                color = theme.text,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
