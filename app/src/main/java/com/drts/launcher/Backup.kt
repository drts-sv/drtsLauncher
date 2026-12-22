package com.drts.launcher

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Process
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Бэкап настроек лончера (как в drtsTV): все prefs + избранное/недавние →
 * backupДДММГГ.json в папке приложения (Android/data/com.drts.launcher/files).
 */
object Backup {
    fun dir(ctx: Context): File = ctx.getExternalFilesDir(null) ?: ctx.filesDir

    /** Сохранить бэкап; вернуть путь к файлу. */
    fun export(ctx: Context): Result<String> = runCatching {
        Prefs.init(ctx)
        val f = File(dir(ctx), "backup" + SimpleDateFormat("ddMMyy", Locale.US).format(Date()) + ".json")
        val root = JSONObject()
        root.put("app", "drtsLauncher")
        root.put("version", BuildConfig.VERSION_NAME)
        root.put("created", System.currentTimeMillis())
        val pjson = JSONObject()
        Prefs.snapshot().forEach { (k, v) ->
            when (v) {
                is Boolean, is Int, is Long, is Float -> pjson.put(k, v)
                null -> {}
                else -> pjson.put(k, v.toString())
            }
        }
        root.put("prefs", pjson)
        f.writeText(root.toString(2), Charsets.UTF_8)
        f.absolutePath
    }

    /** Восстановить настройки из файла; вернуть строку-итог. */
    fun restore(ctx: Context, path: String): Result<String> = runCatching {
        Prefs.init(ctx)
        val root = JSONObject(File(path).readText(Charsets.UTF_8))
        if (root.optString("app") != "drtsLauncher") error("это не файл бэкапа drts Launcher")
        val pjson = root.optJSONObject("prefs") ?: error("в файле нет настроек")
        val n = Prefs.restoreAll(pjson)
        "Восстановлено настроек: $n. Перезапуск…"
    }

    /** Самый свежий backup*.json в папке приложения. */
    fun latest(ctx: Context): File? =
        dir(ctx).listFiles { f -> f.isFile && f.name.startsWith("backup") && f.name.endsWith(".json") }
            ?.maxByOrNull { it.lastModified() }

    /** Перезапуск лончера после восстановления бэкапа. */
    fun restartApp(ctx: Context) {
        runCatching {
            val i = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: return
            i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK)
            val pi = PendingIntent.getActivity(
                ctx, 0, i,
                PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.set(AlarmManager.RTC, System.currentTimeMillis() + 700, pi)
            Process.killProcess(Process.myPid())
        }
    }
}
