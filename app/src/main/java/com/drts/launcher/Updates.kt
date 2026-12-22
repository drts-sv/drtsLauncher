package com.drts.launcher

/** Проверка обновлений по последнему релизу на GitHub. */
object Updates {
    private const val API = "https://api.github.com/repos/drts-sv/drtsLauncher/releases/latest"

    /** Строка-статус для карточки «О приложении». */
    fun check(currentVersion: String): String {
        val body = httpGetText(API, 9000, mapOf("Accept" to "application/vnd.github+json"))
            ?: return "GitHub недоступен — нет связи"
        val tag = Regex("\"tag_name\"\\s*:\\s*\"([^\"]+)\"").find(body)?.groupValues?.get(1)
            ?: return "Релизы ещё не опубликованы"
        val latest = tag.removePrefix("v").trim()
        val cmp = compareVersions(latest, currentVersion)
        return when {
            cmp > 0 -> "Доступно обновление $tag"
            cmp == 0 -> "Установлена последняя версия"
            else -> "Установлена версия новее релиза"
        }
    }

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
