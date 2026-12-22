package com.drts.launcher

import android.app.ActivityManager
import android.content.Context
import android.content.pm.ApplicationInfo

/** Свободно / всего оперативной памяти. */
fun memStats(ctx: Context): Pair<Long, Long> {
    val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val mi = ActivityManager.MemoryInfo()
    am.getMemoryInfo(mi)
    return mi.availMem to mi.totalMem
}

fun fmtMem(bytes: Long): String {
    val mb = bytes / (1024L * 1024L)
    return if (mb >= 1024) {
        val gb = mb / 1024.0
        String.format(java.util.Locale.US, "%.1f ГБ", gb)
    } else "$mb МБ"
}

/** Закрывает фоновые пользовательские приложения; возвращает освобождённые байты. */
fun cleanMemory(ctx: Context): Long {
    val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val pm = ctx.packageManager
    val before = memStats(ctx).first
    val me = android.os.Process.myPid()
    val procs = try {
        am.runningAppProcesses ?: emptyList()
    } catch (_: Exception) {
        emptyList()
    }
    for (p in procs) {
        if (p.pid == me) continue
        val pkg = p.pkgList?.firstOrNull() ?: continue
        if (pkg == ctx.packageName) continue
        val sys = try {
            (pm.getApplicationInfo(pkg, 0).flags and ApplicationInfo.FLAG_SYSTEM) != 0
        } catch (_: Exception) {
            true
        }
        if (!sys && p.pid != 0) {
            try {
                am.killBackgroundProcesses(pkg)
            } catch (_: Exception) {
            }
        }
    }
    try {
        Runtime.getRuntime().gc()
    } catch (_: Exception) {
    }
    try {
        Thread.sleep(500)
    } catch (_: Exception) {
    }
    val after = memStats(ctx).first
    return (after - before).coerceAtLeast(0)
}
