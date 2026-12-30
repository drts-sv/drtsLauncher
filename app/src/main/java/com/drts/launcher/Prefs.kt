package com.drts.launcher

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray

/**
 * Настройки и списки лончера в SharedPreferences.
 * Избранное/недавние — строки "pkg/activity": обновление приложения пакет не меняет,
 * поэтому запись остаётся; чистка — только по сверке с установленными пакетами.
 */
object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(c: Context) {
        if (!::sp.isInitialized) {
            sp = c.applicationContext.getSharedPreferences("launcher", Context.MODE_PRIVATE)
        }
    }

    var clock24: Boolean
        get() = sp.getBoolean("clock24", true)
        set(v) { sp.edit().putBoolean("clock24", v).apply() }

    var showDate: Boolean
        get() = sp.getBoolean("showDate", true)
        set(v) { sp.edit().putBoolean("showDate", v).apply() }


    var showLabels: Boolean
        get() = sp.getBoolean("showLabels", true)
        set(v) { sp.edit().putBoolean("showLabels", v).apply() }

    var columns: Int
        get() = sp.getInt("columns", 5).coerceIn(4, 7)
        set(v) { sp.edit().putInt("columns", v.coerceIn(4, 7)).apply() }

    /** URI обоев из публичного хранилища (SAF), пусто — фон темы. */
    var wallpaper: String
        get() = sp.getString("wallpaper", "") ?: ""
        set(v) { sp.edit().putString("wallpaper", v).apply() }

    /** Прижать сетку карточек к нижнему краю экрана. */
    var alignBottom: Boolean
        get() = sp.getBoolean("alignBottom", false)
        set(v) { sp.edit().putBoolean("alignBottom", v).apply() }

    /** Кэш погоды: время обновления, температура, код WMO, город. */
    var weatherTs: Long
        get() = sp.getLong("weatherTs", 0L)
        set(v) { sp.edit().putLong("weatherTs", v).apply() }

    var weatherTemp: Int
        get() = sp.getInt("weatherTemp", 0)
        set(v) { sp.edit().putInt("weatherTemp", v).apply() }

    var weatherCode: Int
        get() = sp.getInt("weatherCode", 0)
        set(v) { sp.edit().putInt("weatherCode", v).apply() }

    var weatherCity: String
        get() = sp.getString("weatherCity", "") ?: ""
        set(v) { sp.edit().putString("weatherCity", v).apply() }

    /** Вероятность осадков, % (0..100). -1 — ещё не приходило. */
    var weatherPrecip: Int
        get() = sp.getInt("weatherPrecip", -1)
        set(v) { sp.edit().putInt("weatherPrecip", v).apply() }

    /** Скорость ветра, м/с. -1 — нет данных. */
    var weatherWindSpeed: Float
        get() = sp.getFloat("weatherWindSpeed", -1f)
        set(v) { sp.edit().putFloat("weatherWindSpeed", v).apply() }

    /** Направление ветра, градусы (откуда дует). -1 — нет данных. */
    var weatherWindDir: Int
        get() = sp.getInt("weatherWindDir", -1)
        set(v) { sp.edit().putInt("weatherWindDir", v).apply() }

    /** Результат последней очистки памяти, МБ (0 — ещё не чистили в этой сессии настроек). */
    var memFreed: Int
        get() = sp.getInt("memFreed", 0)
        set(v) { sp.edit().putInt("memFreed", v).apply() }

    var themeKey: String
        get() = sp.getString("theme", "aurora") ?: "aurora"
        set(v) { sp.edit().putString("theme", v).apply() }

    var accentIndex: Int
        get() = sp.getInt("accent", 0)
        set(v) { sp.edit().putInt("accent", v).apply() }

    /** Форма карточек на главном: rounded | rect | trapezoid | irregular. */
    var cardShape: String
        get() = sp.getString("cardShape", "rounded") ?: "rounded"
        set(v) { sp.edit().putString("cardShape", v).apply() }

    /** Прозрачность плиток, %: 0 — насквозь, 100 — плотные. */
    var cardAlpha: Int
        get() = sp.getInt("cardAlpha", 100)
        set(v) { sp.edit().putInt("cardAlpha", v.coerceIn(0, 100)).apply() }

    /** Эффект стекла: 0 — выкл, 1 — блик и светлая грань, 2 — то же + размытые обои под плиткой. */
    var glassMode: Int
        get() = sp.getInt(
            "glassMode",
            if (sp.getBoolean("glassBlur", false)) 2 else if (sp.getBoolean("cardGlass", false)) 1 else 0,
        ).coerceIn(0, 2)
        set(v) { sp.edit().putInt("glassMode", v.coerceIn(0, 2)).apply() }

    /** Когда последний раз предлагали выбрать лончер приложением «Дом» (uptimeMillis). */
    var homeAskAt: Long
        get() = sp.getLong("homeAskAt", 0L)
        set(v) { sp.edit().putLong("homeAskAt", v).apply() }

    /**
     * Новогодний декор главного экрана: снег на плитках и гирлянда в шапке — один переключатель.
     * Ключ остался «snow» (совместимость с бэкапами). Вне сезона декор не рисуется.
     */
    var newYearDecor: Boolean
        get() = sp.getBoolean("snow", true)
        set(v) { sp.edit().putBoolean("snow", v).apply() }

    /** Отображать погоду в шапке главного экрана. */
    var weatherShow: Boolean
        get() = sp.getBoolean("weatherShow", true)
        set(v) { sp.edit().putBoolean("weatherShow", v).apply() }

    /** Источник погоды: 0 — интернет (open-meteo), 1 — Home Assistant (температура и ветер) + интернет. */
    var weatherSource: Int
        get() = sp.getInt("weatherSource", 1).coerceIn(0, 1)
        set(v) { sp.edit().putInt("weatherSource", v.coerceIn(0, 1)).apply() }

    /** Город вручную: пусто — по сети (IP). Значение — имя из WEATHER_CITIES. */
    var weatherCityOverride: String
        get() = sp.getString("weatherCityOverride", "") ?: ""
        set(v) { sp.edit().putString("weatherCityOverride", v).apply() }

    /** Показывать город в шапке. */
    var weatherCityShow: Boolean
        get() = sp.getBoolean("weatherCityShow", true)
        set(v) { sp.edit().putBoolean("weatherCityShow", v).apply() }

    /** Показывать осадки по прогнозу (только когда они есть). */
    var weatherPrecipShow: Boolean
        get() = sp.getBoolean("weatherPrecipShow", true)
        set(v) { sp.edit().putBoolean("weatherPrecipShow", v).apply() }

    /** Показывать ветер в шапке. */
    var weatherWindShow: Boolean
        get() = sp.getBoolean("weatherWindShow", true)
        set(v) { sp.edit().putBoolean("weatherWindShow", v).apply() }

    /** Показывать уведомления из Home Assistant (persistent_notification) на главном экране. */
    var haNotify: Boolean
        get() = sp.getBoolean("haNotify", false)
        set(v) { sp.edit().putBoolean("haNotify", v).apply() }

    /** Home Assistant: все HA-функции (погода, уведомления). По умолчанию выключены. */
    var haEnabled: Boolean
        get() = sp.getBoolean("haEnabled", false)
        set(v) { sp.edit().putBoolean("haEnabled", v).apply() }

    /** Найденный сервер HA, например http://192.168.1.100:8123; пусто — берётся из сборки. */
    var haUrl: String
        get() = sp.getString("haUrl", "") ?: ""
        set(v) { sp.edit().putString("haUrl", v).apply() }

    fun favorites(): List<String> = readList("favorites")
    fun favorites(list: List<String>) = writeList("favorites", list)

    /** Снимок всех настроек (для бэкапа). */
    fun snapshot(): Map<String, Any?> = sp.all

    /** Записать настройки из бэкапа (значения org.json, типы сохраняем); вернуть число ключей. */
    fun restoreAll(pj: org.json.JSONObject): Int {
        val ed = sp.edit()
        // бэкап — полный снимок: сначала сбрасываем текущие ключи, иначе
        // настройки, отсутствовавшие в бэкапе (значение по умолчанию), останутся изменёнными
        ed.clear()
        var n = 0
        pj.keys().forEach { k ->
            when (val raw = pj.opt(k)) {
                is Boolean -> ed.putBoolean(k, raw)
                is Int -> ed.putInt(k, raw)
                is Long -> ed.putLong(k, raw)
                is Double -> if (raw == Math.floor(raw) && Math.abs(raw) < 2e9) ed.putInt(k, raw.toInt())
                            else ed.putFloat(k, raw.toFloat())
                else -> {
                    val str = raw?.toString() ?: return@forEach
                    val b = str.toBooleanStrictOrNull()
                    val l = str.toLongOrNull()
                    val f = str.toFloatOrNull()
                    when {
                        b != null -> ed.putBoolean(k, b)
                        l != null && l in Int.MIN_VALUE..Int.MAX_VALUE && str.none { it == '.' || it == 'e' } ->
                            ed.putInt(k, l.toInt())
                        l != null -> ed.putLong(k, l)
                        f != null -> ed.putFloat(k, f)
                        else -> ed.putString(k, str)
                    }
                }
            }
            n++
        }
        ed.apply()
        return n
    }

    private fun readList(key: String): List<String> {
        val raw = sp.getString(key, null) ?: return emptyList()
        return try {
            val a = JSONArray(raw)
            (0 until a.length()).mapNotNull { i -> a.optString(i, "").takeIf { it.isNotEmpty() } }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeList(key: String, list: List<String>) {
        sp.edit().putString(key, JSONArray(list as Collection<Any>).toString()).apply()
    }
}
