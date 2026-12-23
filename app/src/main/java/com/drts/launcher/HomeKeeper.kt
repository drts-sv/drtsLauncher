package com.drts.launcher

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock

/**
 * Выбор лончера «Дом».
 *
 * Android при обновлении пакета (install -r) снимает предпочтение HOME, и система
 * показывает другой лончер (Emotn). Само вернуть себе «Дом» приложение не может
 * (это делает только система), поэтому показываем системный выбор домашнего
 * приложения: после обновления (MY_PACKAGE_REPLACED) и при запуске, если мы не Дом.
 */
object HomeKeeper {
    private const val MIN_INTERVAL_MS = 60_000L

    fun isDefault(ctx: Context): Boolean {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val ri = runCatching {
            ctx.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
        }.getOrNull()
        return ri?.activityInfo?.packageName == ctx.packageName
    }

    /** Если мы не «Дом» — открыть системный выбор домашнего приложения. */
    fun ensure(ctx: Context) {
        if (isDefault(ctx)) return
        Prefs.init(ctx)
        val now = SystemClock.uptimeMillis()
        val last = Prefs.homeAskAt
        if (last != 0L && now >= last && now - last < MIN_INTERVAL_MS) return
        Prefs.homeAskAt = now
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(home) }
    }
}
