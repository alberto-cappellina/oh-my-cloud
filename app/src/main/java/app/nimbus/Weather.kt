package app.nimbus

import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder
import kotlin.math.roundToInt
import androidx.annotation.StringRes

data class Place(val name: String, val lat: Double, val lon: Double)
data class Hour(
    val time: String, val temp: Double, val code: Int, val pop: Int,
    val feels: Double = 0.0, val wind: Double = 0.0, val humidity: Int = 0, val uv: Double = 0.0,
)
data class Day(val date: String, val code: Int, val min: Double, val max: Double, val pop: Int, val sunrise: String, val sunset: String)
data class Forecast(
    val temp: Double, val feels: Double, val code: Int, val wind: Double, val humidity: Int,
    val uv: Double, val dew: Double, val pressure: Double, val visibility: Double, val clouds: Int,
    val isDay: Boolean,
    val precip15: List<Double>, // mm per 15 min, starting now
    val hours: List<Hour>, // next 24 hours, starting with the current one
    val allHours: List<Hour>, // every hour of the 7 days, from midnight today
    val days: List<Day>,
    val source: String = "Open-Meteo.com", // shown in the data credit
)

/** Turns a string resource id and its format args into text; Resources::getString in the app, a fake in tests. */
typealias Fmt = (id: Int, args: Array<out Any>) -> String

enum class Sky(@StringRes val label: Int, val color: Long) {
    Clear(R.string.sky_clear, 0xFFF2B33D), Partly(R.string.sky_partly, 0xFF9DB4C9), Cloudy(R.string.sky_cloudy, 0xFF6F7F91),
    Fog(R.string.sky_fog, 0xFF8C8C9E), Drizzle(R.string.sky_drizzle, 0xFF5FB0D9), Rain(R.string.sky_rain, 0xFF2F7DE1),
    Snow(R.string.sky_snow, 0xFFE4ECF5), Storm(R.string.sky_storm, 0xFF8A5CF0),
}

// WMO weather interpretation codes, as returned by Open-Meteo
fun sky(code: Int): Sky = when (code) {
    0, 1 -> Sky.Clear
    2 -> Sky.Partly
    3 -> Sky.Cloudy
    45, 48 -> Sky.Fog
    in 51..57 -> Sky.Drizzle
    in 61..67, in 80..82 -> Sky.Rain
    in 71..77, 85, 86 -> Sky.Snow
    in 95..99 -> Sky.Storm
    else -> Sky.Cloudy
}

@StringRes
fun intensity(mmPer15: Double): Int {
    val mmH = mmPer15 * 4
    return when { mmH < 0.5 -> R.string.intensity_light; mmH < 4 -> R.string.intensity_moderate; else -> R.string.intensity_heavy }
}

/** Plain-language summary of the next two hours of precipitation (15-min steps). */
fun precipSummary(p: List<Double>, fmt: Fmt, threshold: Double = 0.02): String {
    val wet = p.map { it >= threshold }
    if (wet.none { it }) return fmt(R.string.precip_none, emptyArray())
    val first = wet.indexOf(true)
    val level = fmt(intensity(p.max()), emptyArray())
    if (first == 0) {
        val stop = wet.indexOf(false)
        return if (stop == -1) fmt(R.string.precip_all, arrayOf(level))
        else fmt(R.string.precip_stopping, arrayOf(level, stop * 15))
    }
    return fmt(R.string.precip_starting, arrayOf(level, first * 15))
}

private fun get(url: String) = JSONObject(URL(url).readText())

/** Pirate Weather when a key was built in (see README); Open-Meteo without a key, or if Pirate Weather fails. */
fun fetchForecast(place: Place): Forecast = BuildConfig.PIRATE_WEATHER_KEY.takeIf { it.isNotEmpty() }
    ?.let { key -> runCatching { fetchPirate(place, key) }.getOrNull() } // quota used up or outage: still show a forecast
    ?: fetchOpenMeteo(place)

fun fetchOpenMeteo(place: Place): Forecast {
    val j = get(
        "https://api.open-meteo.com/v1/forecast?latitude=${place.lat}&longitude=${place.lon}" +
            "&current=temperature_2m,apparent_temperature,weather_code,wind_speed_10m,relative_humidity_2m" +
            ",uv_index,dew_point_2m,pressure_msl,visibility,cloud_cover,is_day" +
            "&minutely_15=precipitation&forecast_minutely_15=8" +
            "&hourly=temperature_2m,weather_code,precipitation_probability" +
            ",apparent_temperature,wind_speed_10m,relative_humidity_2m,uv_index" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset" +
            "&timezone=auto&forecast_days=7"
    )
    val c = j.getJSONObject("current")
    val m = j.getJSONObject("minutely_15").getJSONArray("precipitation")
    val h = j.getJSONObject("hourly")
    val d = j.getJSONObject("daily")
    fun arr(o: JSONObject, k: String) = o.getJSONArray(k)
    val all = List(arr(h, "time").length()) {
        Hour(arr(h, "time").getString(it), arr(h, "temperature_2m").getDouble(it),
            arr(h, "weather_code").getInt(it), arr(h, "precipitation_probability").optInt(it, 0),
            arr(h, "apparent_temperature").optDouble(it, 0.0), arr(h, "wind_speed_10m").optDouble(it, 0.0),
            arr(h, "relative_humidity_2m").optInt(it, 0), arr(h, "uv_index").optDouble(it, 0.0))
    }
    // "2026-12-18T14:45" -> first hour "2026-12-18T14:00"
    val start = all.indexOfFirst { it.time == c.getString("time").take(13) + ":00" }.coerceAtLeast(0)
    return Forecast(
        temp = c.getDouble("temperature_2m"),
        feels = c.getDouble("apparent_temperature"),
        code = c.getInt("weather_code"),
        wind = c.getDouble("wind_speed_10m"),
        humidity = c.getInt("relative_humidity_2m"),
        uv = c.optDouble("uv_index", 0.0),
        dew = c.optDouble("dew_point_2m", 0.0),
        pressure = c.optDouble("pressure_msl", 0.0),
        visibility = c.optDouble("visibility", 0.0),
        clouds = c.optInt("cloud_cover", 0),
        isDay = c.optInt("is_day", 1) == 1,
        precip15 = List(m.length()) { m.optDouble(it, 0.0) },
        hours = all.drop(start).take(24),
        allHours = all,
        days = List(arr(d, "time").length()) {
            Day(arr(d, "time").getString(it), arr(d, "weather_code").getInt(it),
                arr(d, "temperature_2m_min").getDouble(it), arr(d, "temperature_2m_max").getDouble(it),
                arr(d, "precipitation_probability_max").optInt(it, 0),
                arr(d, "sunrise").getString(it), arr(d, "sunset").getString(it))
        },
    )
}

/** What the hourly timeline can show; value() is the text under each hour. */
enum class Metric(@StringRes val label: Int, val value: (Hour) -> String) {
    Temp(R.string.metric_temp, { "${it.temp.roundToInt()}°" }),
    Feels(R.string.metric_feels, { "${it.feels.roundToInt()}°" }),
    Precip(R.string.metric_rain, { "${it.pop}%" }),
    Wind(R.string.metric_wind, { "${it.wind.roundToInt()}" }), // unit in the label: "12 km/h" overflows an hour column
    Humidity(R.string.metric_humidity, { "${it.humidity}%" }),
    Uv(R.string.metric_uv, { "${it.uv.roundToInt()}" }),
}

/** One-line summary of a day from its hours: the dominant sky and when rain is most likely. */
fun daySummary(hours: List<Hour>, fmt: Fmt): String {
    if (hours.isEmpty()) return ""
    val main = hours.groupingBy { sky(it.code) }.eachCount().maxBy { it.value }.key
    val wettest = hours.maxBy { it.pop }
    val rain = if (wettest.pop >= 30) fmt(R.string.day_rain_peak, arrayOf(wettest.pop, wettest.time.substring(11, 16)))
    else fmt(R.string.day_rain_unlikely, emptyArray())
    return fmt(R.string.day_mostly, arrayOf(fmt(main.label, emptyArray()).lowercase())) + " " + rain
}

fun searchPlaces(query: String): List<Place> {
    val j = get("https://geocoding-api.open-meteo.com/v1/search?count=8&name=" + URLEncoder.encode(query, "UTF-8"))
    val r = j.optJSONArray("results") ?: return emptyList()
    return List(r.length()) {
        val o = r.getJSONObject(it)
        val sub = listOf(o.optString("admin1"), o.optString("country")).filter(String::isNotBlank)
        Place((listOf(o.getString("name")) + sub).joinToString(", "), o.getDouble("latitude"), o.getDouble("longitude"))
    }
}
