package app.nimbus

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.roundToInt

// Pirate Weather icon -> the WMO code the rest of the app understands; "wind", "none" and unknown -> cloudy
private val IconCode = mapOf(
    "clear" to 0, "clear-day" to 0, "clear-night" to 0, "partly-cloudy-day" to 2, "partly-cloudy-night" to 2,
    "cloudy" to 3, "fog" to 45, "rain" to 61, "sleet" to 66, "snow" to 71, "thunderstorm" to 95, "hail" to 96,
)
private fun code(icon: String) = IconCode[icon] ?: 3

fun fetchPirate(place: Place, key: String): Forecast = parsePirate(JSONObject(java.net.URL(
    "https://api.pirateweather.net/forecast/$key/${place.lat},${place.lon}?units=ca&extend=hourly&exclude=alerts").readText()))

/** units=ca: °C, km/h, km, hPa, mm/h; fractions (humidity, clouds, probability) are 0..1; times are unix seconds. */
fun parsePirate(j: JSONObject): Forecast {
    val zone = ZoneId.of(j.getString("timezone"))
    fun iso(t: Long) = LocalDateTime.ofInstant(Instant.ofEpochSecond(t), zone).toString().take(16) // 2026-12-18T15:00
    fun data(block: String) = j.optJSONObject(block)?.optJSONArray("data")?.let { a -> List(a.length()) { a.getJSONObject(it) } }.orEmpty()
    fun pct(o: JSONObject, k: String) = (o.optDouble(k, 0.0) * 100).roundToInt()

    val c = j.getJSONObject("currently")
    val now = c.getLong("time")
    val minutely = data("minutely").associate { it.getLong("time") to it.optDouble("precipIntensity", 0.0) }
    val hourly = data("hourly")
    val daily = data("daily")

    // 8 slots of 15 min: minute data covers the first hour, hourly intensity the second
    val precip15 = List(8) { i ->
        val start = now - now % 60 + i * 900L
        val mins = (0 until 15).mapNotNull { minutely[start + it * 60] }
        val mmH = if (mins.isNotEmpty()) mins.average()
        else hourly.firstOrNull { start - it.getLong("time") in 0 until 3600 }?.optDouble("precipIntensity", 0.0) ?: 0.0
        mmH / 4
    }
    val all = hourly.map {
        Hour(iso(it.getLong("time")), it.getDouble("temperature"), code(it.optString("icon")), pct(it, "precipProbability"),
            it.optDouble("apparentTemperature", 0.0), it.optDouble("windSpeed", 0.0), pct(it, "humidity"), it.optDouble("uvIndex", 0.0))
    }
    val icon = c.optString("icon")
    val today = daily.firstOrNull()
    return Forecast(
        temp = c.getDouble("temperature"),
        feels = c.optDouble("apparentTemperature", 0.0),
        code = code(icon),
        wind = c.optDouble("windSpeed", 0.0),
        humidity = pct(c, "humidity"),
        uv = c.optDouble("uvIndex", 0.0),
        dew = c.optDouble("dewPoint", 0.0),
        pressure = c.optDouble("pressure", 0.0),
        visibility = c.optDouble("visibility", 0.0) * 1000,
        clouds = pct(c, "cloudCover"),
        isDay = when {
            icon.endsWith("-night") -> false
            icon.endsWith("-day") || today == null -> true
            else -> now in today.getLong("sunriseTime") until today.getLong("sunsetTime")
        },
        precip15 = precip15,
        hours = all.take(24), // the first hourly entry is the current hour
        allHours = all,
        days = daily.map {
            Day(iso(it.getLong("time")).take(10), code(it.optString("icon")), it.getDouble("temperatureMin"),
                it.getDouble("temperatureMax"), pct(it, "precipProbability"), iso(it.getLong("sunriseTime")), iso(it.getLong("sunsetTime")))
        },
        source = "Pirate Weather",
    )
}
