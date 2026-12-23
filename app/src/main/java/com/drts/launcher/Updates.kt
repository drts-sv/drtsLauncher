package com.drts.launcher

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Проверка, скачивание и установка обновлений по последнему релизу на GitHub. */
object Updates {
    private const val API = "https://api.github.com/repos/drts-sv/drtsLauncher/releases/latest"

    data class Info(val tag: String, val apkUrl: String)

    /** Строка-статус для карточки «О приложении». */
    fun check(currentVersion: String): String {
        val body = fetchBody() ?: return "GitHub недоступен — нет связи"
        val tag = Regex("\"tag_name\"\\s*:\\s*\"([^\"]+)\"").find(body)?.groupValues?.get(1)
            ?: return "Релизы ещё не опубликованы"
        val latest = tag.removePrefix("v").trim()
        return when {
            compareVersions(latest, currentVersion) > 0 -> "Доступно обновление $tag"
            compareVersions(latest, currentVersion) == 0 -> "Установлена последняя версия"
            else -> "Установлена версия новее релиза"
        }
    }

    /** Сведения о последнем релизе (тег + ссылка на APK). null — нет связи/нет релиза. */
    fun latest(): Info? {
        val body = fetchBody() ?: return null
        val tag = Regex("\"tag_name\"\\s*:\\s*\"([^\"]+)\"").find(body)?.groupValues?.get(1) ?: return null
        val url = Regex("\"browser_download_url\"\\s*:\\s*\"([^\"]+\\.apk)\"").find(body)?.groupValues?.get(1)
            ?: return null
        return Info(tag, url)
    }

    private fun fetchBody(): String? =
        httpGetText(API, 9000, mapOf("Accept" to "application/vnd.github+json"))

    /** Скачать APK обновления в filesDir/update.apk. onProgress — проценты 0..100. */
    fun download(ctx: Context, info: Info, onProgress: (Int) -> Unit): File? {
        try {
            val c = URL(info.apkUrl).openConnection() as HttpURLConnection
            c.connectTimeout = 15000
            c.readTimeout = 30000
            c.setRequestProperty("User-Agent", "drtsLauncher/1.0")
            val total = c.contentLength.toLong()
            val dst = File(ctx.filesDir, "update.apk")
            val tmp = File(ctx.filesDir, "update.apk.part")
            c.inputStream.use { i ->
                tmp.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var last = -1
                    while (true) {
                        val n = i.read(buf)
                        if (n <= 0) break
                        o.write(buf, 0, n)
                        done += n
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt().coerceIn(0, 100)
                            if (pct != last) {
                                last = pct
                                onProgress(pct)
                            }
                        }
                    }
                }
            }
            if (dst.exists()) dst.delete()
            if (!tmp.renameTo(dst)) return null
            // страховка: вместо APK мог прийти HTML/обрывок
            if (dst.length() < 1_000_000L) return null
            val head = dst.inputStream().use { s -> ByteArray(2).also { s.read(it) } }
            if (head[0] != 'P'.code.toByte() || head[1] != 'K'.code.toByte()) return null
            return dst
        } catch (_: Exception) {
            return null
        }
    }

    /** Разрешена ли установка APK из этого приложения (Android 8+: «неизвестные источники»). */
    fun canInstall(ctx: Context): Boolean =
        runCatching { ctx.packageManager.canRequestPackageInstalls() }.getOrDefault(true)

    /** Открыть системный экран «Установка неизвестных приложений» для нашего пакета. */
    fun openInstallPermission(ctx: Context) {
        runCatching {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    /** Передать скачанный APK системному установщику. */
    fun install(ctx: Context, apk: File): Boolean = runCatching {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", apk)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    }.getOrDefault(false)

    private fun parts(v: String): List<Int> =
        v.split('.', '-', ' ').mapNotNull { it.toIntOrNull() }

    private fun compareVersions(a: String, b: String): Int {
        val pa = parts(a)
        val pb = parts(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }
}
