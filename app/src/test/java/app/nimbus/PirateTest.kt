package app.nimbus

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class PirateTest {
    private fun t(iso: String) = Instant.parse(iso).epochSecond

    @Test fun parse() {
        val start = t("2026-12-18T14:00:00Z") // 15:00 in Rome
        val j = JSONObject()
            .put("timezone", "Europe/Rome")
            .put("currently", JSONObject().put("time", start + 30).put("icon", "cloudy").put("temperature", 9.5)
                .put("apparentTemperature", 7.0).put("humidity", 0.8).put("cloudCover", 0.95).put("visibility", 10.0)
                .put("windSpeed", 12.0).put("pressure", 1012.0).put("dewPoint", 6.0).put("uvIndex", 0))
            // dry for 15 minutes, then 2 mm/h
            .put("minutely", JSONObject().put("data", JSONArray(List(60) {
                JSONObject().put("time", start + it * 60).put("precipIntensity", if (it < 15) 0.0 else 2.0)
            })))
            .put("hourly", JSONObject().put("data", JSONArray(listOf(
                JSONObject().put("time", start).put("temperature", 9.5).put("icon", "rain").put("precipProbability", 0.6),
                JSONObject().put("time", start + 3600).put("temperature", 9.0).put("icon", "rain").put("precipIntensity", 4.0),
            ))))
            .put("daily", JSONObject().put("data", JSONArray(listOf(
                JSONObject().put("time", t("2026-12-17T23:00:00Z")).put("icon", "rain").put("temperatureMin", 5.0)
                    .put("temperatureMax", 11.0).put("precipProbability", 0.9)
                    .put("sunriseTime", t("2026-12-18T06:30:00Z")).put("sunsetTime", t("2026-12-18T15:40:00Z")),
            ))))

        val f = parsePirate(j)
        assertEquals(listOf(0.0, 0.5, 0.5, 0.5, 1.0, 1.0, 1.0, 1.0), f.precip15) // mm per 15 min; second hour from hourly
        assertEquals(15, rainAlertMinutes(f.precip15))
        assertEquals(Sky.Cloudy, sky(f.code))
        assertEquals(80, f.humidity); assertEquals(95, f.clouds); assertEquals(10000.0, f.visibility, 0.0)
        assertEquals(true, f.isDay)
        assertEquals("2026-12-18T15:00", f.hours[0].time); assertEquals(60, f.hours[0].pop); assertEquals(Sky.Rain, sky(f.hours[0].code))
        assertEquals("2026-12-18", f.days[0].date); assertEquals("2026-12-18T07:30", f.days[0].sunrise)
        assertEquals("Pirate Weather", f.source)
    }
}
