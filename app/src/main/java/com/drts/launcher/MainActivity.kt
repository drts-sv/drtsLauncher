package com.drts.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    private val pkgReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val a = intent?.action ?: return
            if (a.startsWith("android.intent.action.PACKAGE_")) Events.pkg++
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        ensureHome()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val f = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(this, pkgReceiver, f, ContextCompat.RECEIVER_NOT_EXPORTED)

        setContent { LauncherRoot() }
    }

    /**
     * После обновления пакета система может снять выбор «Дом» и показать другой лончер.
     * Если мы не домашнее приложение — показываем системный выбор «Дом» (не чаще раза в 6 ч).
     */
    private fun ensureHome() {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val ri = runCatching { packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY) }.getOrNull()
        if (ri?.activityInfo?.packageName == packageName) return
        val now = SystemClock.uptimeMillis()
        val last = Prefs.homeAskAt
        if (last != 0L && now >= last && now - last < 6 * 3600_000L) return
        Prefs.homeAskAt = now
        runCatching { startActivity(Intent(home).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    override fun onResume() {
        super.onResume()
        Events.resume++
    }

    /** Уходя с лончера — автосохранение настроек в публичную папку (переживает переустановку). */
    override fun onStop() {
        super.onStop()
        Thread { runCatching { Backup.auto(applicationContext) } }.start()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) Ui.screen = Screen.HOME
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(pkgReceiver)
        } catch (_: Exception) {
        }
        super.onDestroy()
    }
}
