package com.drts.launcher

import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

/** Уведомление Home Assistant (persistent_notification). */
data class HaNote(val id: String, val title: String, val message: String)

/**
 * Уведомления из Home Assistant через /api/template: ответ крошечный (в отличие от /api/states).
 * Создаются в HA сервисом persistent_notification.create (title/message).
 */
object HaNotify {
    // двойных кавычек в шаблоне нет — вставляется в JSON как есть
    private const val TPL =
        "{% set ns = namespace(i=[]) %}{% for s in states.persistent_notification %}" +
            "{% set ns.i = ns.i + [{'id': s.object_id, 'title': s.attributes.title | default(''), " +
            "'message': s.attributes.message | default('')}] %}" +
            "{% endfor %}{{ ns.i | to_json }}"

    /** null — нет связи с HA; пустой список — уведомлений нет. */
    fun fetch(): List<HaNote>? {
        if (!Prefs.haEnabled) return null
        val url = haBaseUrl()
        val tok = BuildConfig.HA_TOKEN.trim()
        if (url.isEmpty() || tok.isEmpty()) return null
        val body = httpPostJson(
            "$url/api/template",
            "{\"template\":\"" + TPL + "\"}",
            headers = mapOf("Authorization" to "Bearer $tok"),
        ) ?: return null
        return try {
            val arr = JSONArray(body.trim())
            val out = ArrayList<HaNote>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val title = o.optString("title", "").trim()
                val msg = o.optString("message", "").trim()
                if (title.isEmpty() && msg.isEmpty()) continue
                out.add(HaNote(o.optString("id", ""), title, msg))
            }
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
