package com.drts.launcher

import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

/** Уведомление Home Assistant (persistent_notification). */
data class HaNote(val id: String, val title: String, val message: String, val createdAt: String = "")

/**
 * Уведомления из Home Assistant (persistent_notification).
 * Читаем через WebSocket API (persistent_notification/get): с HA 2023.6 постоянные
 * уведомления не попадают в state machine, поэтому /api/states их не видит.
 */
object HaNotify {
    /** null — нет связи с HA; пустой список — уведомлений нет. Свежие сверху. */
    fun fetch(): List<HaNote>? {
        if (!Prefs.haEnabled) return null
        val url = haBaseUrl()
        val tok = BuildConfig.HA_TOKEN.trim()
        if (url.isEmpty() || tok.isEmpty()) return null
        val body = HaWs.notifications(url, tok) ?: return null
        return try {
            val arr = JSONArray(body)
            val out = ArrayList<HaNote>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val title = o.optString("title", "").trim()
                val msg = o.optString("message", "").trim()
                if (title.isEmpty() && msg.isEmpty()) continue
                out.add(
                    HaNote(
                        o.optString("notification_id", ""),
                        title,
                        msg,
                        o.optString("created_at", ""),
                    ),
                )
            }
            out.sortByDescending { it.createdAt }
            out
        } catch (_: Exception) {
            null
        }
    }
}

/** Адрес сервера Home Assistant: найденный в настройках или зашитый при сборке. */
fun haBaseUrl(): String {
    val found = Prefs.haUrl.trim().trimEnd('/')
    return if (found.isNotEmpty()) found else BuildConfig.HA_URL.trim().trimEnd('/')
}

fun httpPostJson(
    url: String,
    body: String,
    timeoutMs: Int = 9000,
    headers: Map<String, String> = emptyMap(),
): String? = try {
    val c = URL(url).openConnection() as HttpURLConnection
    c.requestMethod = "POST"
    c.connectTimeout = timeoutMs
    c.readTimeout = timeoutMs
    c.doOutput = true
    c.setRequestProperty("User-Agent", "drtsLauncher/1.0")
    c.setRequestProperty("Content-Type", "application/json")
    headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
    c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
    c.inputStream.use { i -> i.readBytes().toString(Charsets.UTF_8) }
} catch (_: Exception) {
    null
}
