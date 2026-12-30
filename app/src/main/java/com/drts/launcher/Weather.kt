package com.drts.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** Погода: ipinfo.io (координаты по IP) + open-meteo (текущая погода). Без ключей. */
data class WeatherInfo(
    val temp: Int,
    val code: Int,
    val city: String,
    val precip: Int = -1,
    val windSpeed: Float = -1f,
    val windDir: Int = -1,
) {
    val label: String get() = wmoLabel(code)
}

/** Румб направления ветра (8 сторон), как на «Шаре»: 0° — север, откуда дует. */
fun rumbWord(deg: Int): String {
    val dirs = arrayOf("С", "СВ", "В", "ЮВ", "Ю", "ЮЗ", "З", "СЗ")
    var i = Math.round(deg / 45.0).toInt() % 8
    if (i < 0) i += 8
    return dirs[i]
}

/** Слово по шкале Бофорта (м/с) — как на «Шаре». */
fun beaufortWord(ms: Float): String = when {
    ms < 0.3f -> "штиль"
    ms < 1.6f -> "тихий"
    ms < 3.4f -> "лёгкий"
    ms < 5.5f -> "слабый"
    ms < 8.0f -> "умеренный"
    ms < 10.8f -> "свежий"
    ms < 13.9f -> "сильный"
    ms < 17.2f -> "крепкий"
    ms < 20.8f -> "очень крепкий"
    ms < 24.5f -> "шторм"
    ms < 28.5f -> "сильный шторм"
    ms < 32.7f -> "жестокий шторм"
    else -> "ураган"
}

fun wmoLabel(code: Int): String = when (code) {
    0 -> "Ясно"
    1 -> "Почти ясно"
    2 -> "Облачно"
    3 -> "Пасмурно"
    45, 48 -> "Туман"
    51, 53, 55, 56, 57 -> "Морось"
    61, 63, 65, 66, 67 -> "Дождь"
    71, 73, 75, 77 -> "Снег"
    80, 81, 82 -> "Ливень"
    85, 86 -> "Снегопад"
    95, 96, 99 -> "Гроза"
    else -> ""
}

fun httpGetText(url: String, timeoutMs: Int = 9000, headers: Map<String, String> = emptyMap()): String? = try {
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = timeoutMs
    c.readTimeout = timeoutMs
    c.setRequestProperty("User-Agent", "drtsLauncher/1.0")
    headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
    c.inputStream.use { i -> i.readBytes().toString(Charsets.UTF_8) }
} catch (_: Exception) {
    null
}

fun httpGetBytes(url: String, timeoutMs: Int = 20000, maxBytes: Int = 8 * 1024 * 1024): ByteArray? = try {
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = timeoutMs
    c.readTimeout = timeoutMs
    c.setRequestProperty("User-Agent", "drtsLauncher/1.0")
    c.inputStream.use { i ->
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = i.read(buf)
            if (n <= 0) break
            out.write(buf, 0, n)
            // обрезанный файл не отдаём: битая картинка хуже, чем «не удалось»
            if (out.size() > maxBytes) return null
        }
        out.toByteArray()
    }
} catch (_: Exception) {
    null
}

object WeatherRepo {
    private const val TTL = 30 * 60 * 1000L

    fun cached(): WeatherInfo? {
        val ts = Prefs.weatherTs
        if (ts == 0L) return null
        return WeatherInfo(
            Prefs.weatherTemp, Prefs.weatherCode, Prefs.weatherCity, Prefs.weatherPrecip,
            Prefs.weatherWindSpeed, Prefs.weatherWindDir,
        )
    }

    fun stale(now: Long = System.currentTimeMillis()): Boolean =
        now - Prefs.weatherTs > TTL || Prefs.weatherWindSpeed < 0f || Prefs.weatherPrecip < 0

    /** Состояние сущности Home Assistant (sensor.*), как строка. null — нет связи / нет сущности. */
    private fun haState(entity: String): String? {
        if (!Prefs.haEnabled) return null
        val url = haBaseUrl()
        val tok = BuildConfig.HA_TOKEN.trim()
        if (url.isEmpty() || tok.isEmpty()) return null
        val txt = httpGetText(
            "$url/api/states/$entity",
            headers = mapOf("Authorization" to "Bearer $tok"),
        ) ?: return null
        return Regex("\"state\"\\s*:\\s*\"([^\"]*)\"").find(txt)?.groupValues?.get(1)
    }

    /** Температура на улице из Home Assistant (sensor.outdoor_temperature), °C. */
    fun haTemp(): Double? = haState("sensor.outdoor_temperature")?.toDoubleOrNull()

    /** Ветер из Home Assistant (порт Алексино, как на «Шаре»): скорость м/с и азимут °. */
    fun haWind(): Pair<Float, Int>? {
        val s = haState("sensor.aleksino_veter")?.toFloatOrNull() ?: return null
        val d = haState("sensor.aleksino_napravlenie")?.toFloatOrNull()?.let { Math.round(it) } ?: -1
        return s to d
    }

    /** Тянет погоду синхронно (вызывать из Dispatchers.IO). */
    fun fetch(): WeatherInfo? {
        // источник: HA даёт температуру и ветер; код, город и осадки — из open-meteo
        val useHa = Prefs.weatherSource == 1 && Prefs.haEnabled
        val ha = if (useHa) haTemp() else null
        var temp: Int? = ha?.let { Math.round(it).toInt() }
        var code = -1
        var city = ""
        var precip = -1
        var windSpeed = -1f
        var windDir = -1
        if (useHa) haWind()?.let { (s, d) ->
            windSpeed = s
            windDir = d
        }
        run {
            val chosen = WEATHER_CITIES.firstOrNull { it.name == Prefs.weatherCityOverride }
            val lat: String
            val lon: String
            if (chosen != null) {
                lat = chosen.lat
                lon = chosen.lon
                city = chosen.name
            } else {
                val ip = httpGetText("https://ipinfo.io/json")
                val loc = ip?.let { Regex("\"loc\"\\s*:\\s*\"([-0-9.]+),([-0-9.]+)\"").find(it) }
                if (loc != null) {
                    lat = loc.groupValues[1]
                    lon = loc.groupValues[2]
                    city = ip.let { Regex("\"city\"\\s*:\\s*\"([^\"]*)\"").find(it)?.groupValues?.get(1) } ?: ""
                } else {
                    lat = ""
                    lon = ""
                }
            }
            if (lat.isNotEmpty()) {
                val w = httpGetText(
                    "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                        "&current=temperature_2m,weather_code,wind_speed_10m,wind_direction_10m" +
                        "&wind_speed_unit=ms" +
                        "&hourly=precipitation_probability&forecast_hours=1&timezone=auto"
                )
                val cur = w?.let { Regex("\"current\"\\s*:\\s*\\{([^}]*)\\}").find(it)?.groupValues?.get(1) }
                if (cur != null) {
                    val t = Regex("\"temperature_2m\"\\s*:\\s*(-?[0-9.]+)").find(cur)?.groupValues?.get(1)?.toDoubleOrNull()
                    code = Regex("\"weather_code\"\\s*:\\s*([0-9]+)").find(cur)?.groupValues?.get(1)?.toIntOrNull() ?: -1
                    if (temp == null && t != null) temp = Math.round(t).toInt()
                    // ветер: если нет датчиков от HA — берём из open-meteo
                    if (windSpeed < 0f) {
                        windSpeed = Regex("\"wind_speed_10m\"\\s*:\\s*(-?[0-9.]+)").find(cur)
                            ?.groupValues?.get(1)?.toFloatOrNull() ?: -1f
                    }
                    if (windDir < 0) {
                        windDir = Regex("\"wind_direction_10m\"\\s*:\\s*(-?[0-9.]+)").find(cur)
                            ?.groupValues?.get(1)?.toFloatOrNull()?.let { Math.round(it) } ?: -1
                    }
                }
                precip = w?.let {
                    Regex("\"precipitation_probability\"\\s*:\\s*\\[\\s*([0-9]+)").find(it)?.groupValues?.get(1)?.toIntOrNull()
                } ?: -1
            }
        }
        if (temp == null) return null
        val info = WeatherInfo(temp, code, city, precip, windSpeed, windDir)
        Prefs.weatherTs = System.currentTimeMillis()
        Prefs.weatherTemp = info.temp
        Prefs.weatherCode = info.code
        Prefs.weatherCity = info.city
        Prefs.weatherPrecip = info.precip
        Prefs.weatherWindSpeed = info.windSpeed
        Prefs.weatherWindDir = info.windDir
        return info
    }

    /** Сбросить кэш — следующее обновление перечитает источник/город. */
    fun invalidate() {
        Prefs.weatherTs = 0L
    }
}

/** Город для ручного выбора координат (open-meteo). */
data class WeatherCity(val name: String, val lat: String, val lon: String)

/** Список городов в настройках «Погода» (пустой выбор — координаты по сети/IP). */
val WEATHER_CITIES = listOf(
    WeatherCity("Новороссийск", "44.72", "37.77"),
    WeatherCity("Анапа", "44.89", "37.32"),
    WeatherCity("Геленджик", "44.56", "37.77"),
    WeatherCity("Краснодар", "45.04", "38.98"),
    WeatherCity("Сочи", "43.60", "39.73"),
    WeatherCity("Ростов-на-Дону", "47.23", "39.72"),
    WeatherCity("Москва", "55.75", "37.62"),
    WeatherCity("Санкт-Петербург", "59.94", "30.31"),
    WeatherCity("Екатеринбург", "56.84", "60.65"),
    WeatherCity("Новосибирск", "55.03", "82.92"),
)

/** Глиф погоды: солнце / облако / дождь / снег / гроза. */
@Composable
fun WeatherGlyph(code: Int, color: Color, size: Dp = 22.dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.10f
        fun sun(cx: Float, cy: Float, r: Float) {
            drawCircle(color = color, radius = r, center = Offset(cx, cy), style = Stroke(width = sw))
            for (i in 0 until 8) {
                val a = Math.toRadians((i * 45).toDouble())
                val dx = kotlin.math.cos(a).toFloat()
                val dy = kotlin.math.sin(a).toFloat()
                drawLine(
                    color,
                    Offset(cx + dx * r * 1.45f, cy + dy * r * 1.45f),
                    Offset(cx + dx * r * 2.0f, cy + dy * r * 2.0f),
                    sw,
                    StrokeCap.Round,
                )
            }
        }
        fun cloud(cy: Float) {
            // три круга + база
            val r = w * 0.20f
            drawCircle(color, r, Offset(w * 0.34f, cy))
            drawCircle(color, r * 1.25f, Offset(w * 0.55f, cy - r * 0.35f))
            drawCircle(color, r, Offset(w * 0.74f, cy))
            drawRect(color, Offset(w * 0.22f, cy), Size(w * 0.62f, r))
        }
        when (code) {
            0, 1 -> {
                val r = w * 0.22f
                sun(w * 0.5f, h * 0.5f, r)
                if (code == 1) {
                    val c = color
                    val r2 = w * 0.18f
                    drawCircle(c, r2, Offset(w * 0.34f, h * 0.78f))
                    drawCircle(c, r2 * 1.2f, Offset(w * 0.55f, h * 0.70f))
                    drawCircle(c, r2, Offset(w * 0.74f, h * 0.78f))
                    drawRect(c, Offset(w * 0.24f, h * 0.78f), Size(w * 0.60f, r2))
                }
            }
            2, 3 -> cloud(h * 0.55f)
            45, 48 -> {
                cloud(h * 0.50f)
                for (x in listOf(0.28f, 0.50f, 0.72f)) drawLine(color, Offset(w * x, h * 0.76f), Offset(w * x, h * 0.92f), sw, StrokeCap.Round)
            }
            51, 53, 55, 56, 57 -> {
                cloud(h * 0.48f)
                for (x in listOf(0.32f, 0.52f, 0.72f)) drawLine(color, Offset(w * x, h * 0.76f), Offset(w * x, h * 0.86f), sw, StrokeCap.Round)
            }
            61, 63, 65, 66, 67, 80, 81, 82 -> {
                cloud(h * 0.45f)
                for (x in listOf(0.30f, 0.50f, 0.70f)) drawLine(color, Offset(w * x, h * 0.70f), Offset(w * x - w * 0.06f, h * 0.92f), sw, StrokeCap.Round)
            }
            71, 73, 75, 77, 85, 86 -> {
                cloud(h * 0.42f)
                for (x in listOf(0.30f, 0.50f, 0.70f)) drawCircle(color, w * 0.055f, Offset(w * x, h * 0.80f))
            }
            95, 96, 99 -> {
                cloud(h * 0.42f)
                drawLine(color, Offset(w * 0.55f, h * 0.62f), Offset(w * 0.42f, h * 0.82f), sw, StrokeCap.Round)
                drawLine(color, Offset(w * 0.42f, h * 0.82f), Offset(w * 0.60f, h * 0.82f), sw, StrokeCap.Round)
                drawLine(color, Offset(w * 0.60f, h * 0.82f), Offset(w * 0.47f, h * 0.98f), sw, StrokeCap.Round)
            }
            else -> cloud(h * 0.55f)
        }
    }
}
