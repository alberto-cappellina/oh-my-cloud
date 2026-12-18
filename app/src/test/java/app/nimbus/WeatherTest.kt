package app.nimbus

import org.junit.Assert.assertEquals
import org.junit.Test

class WeatherTest {
    // stands in for Resources.getString: "<resource id>(<args>)" so tests check which sentence and which values
    private val names = mapOf(
        R.string.precip_none to "none", R.string.precip_all to "all", R.string.precip_stopping to "stopping",
        R.string.precip_starting to "starting", R.string.intensity_light to "light", R.string.intensity_moderate to "moderate",
        R.string.intensity_heavy to "heavy", R.string.day_mostly to "mostly", R.string.day_rain_peak to "peak",
        R.string.day_rain_unlikely to "unlikely", R.string.sky_rain to "Rain", R.string.sky_clear to "Clear",
    )
    private val fmt: Fmt = { id, args -> names.getValue(id) + if (args.isEmpty()) "" else args.joinToString(",", "(", ")") }

    @Test fun summary() {
        assertEquals("none", precipSummary(List(8) { 0.0 }, fmt))
        assertEquals("starting(light,30)", precipSummary(listOf(0.0, 0.0, 0.05, 0.1, 0.1, 0.0, 0.0, 0.0), fmt))
        assertEquals("stopping(heavy,45)", precipSummary(listOf(2.0, 1.5, 0.5, 0.0, 0.0, 0.0, 0.0, 0.0), fmt))
        assertEquals("all(moderate)", precipSummary(List(8) { 0.3 }, fmt))
    }

    @Test fun day() {
        val rainy = listOf(Hour("2026-12-19T09:00", 5.0, 61, 40), Hour("2026-12-19T15:00", 6.0, 63, 85), Hour("2026-12-19T21:00", 4.0, 3, 10))
        assertEquals("mostly(rain) peak(85,15:00)", daySummary(rainy, fmt))
        assertEquals("mostly(clear) unlikely", daySummary(listOf(Hour("2026-12-19T12:00", 9.0, 0, 5)), fmt))
        assertEquals("", daySummary(emptyList(), fmt))
    }

    @Test fun rainAlert() {
        assertEquals(15, rainAlertMinutes(listOf(0.0, 0.1, 0.2, 0.0, 0.0, 0.0, 0.0, 0.0)))
        assertEquals(30, rainAlertMinutes(listOf(0.0, 0.0, 0.1, 0.0, 0.0, 0.0, 0.0, 0.0)))
        assertEquals(null, rainAlertMinutes(listOf(0.5, 0.5, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0))) // already raining
        assertEquals(null, rainAlertMinutes(listOf(0.0, 0.0, 0.0, 0.0, 0.3, 0.0, 0.0, 0.0))) // too far ahead
        assertEquals(null, rainAlertMinutes(List(8) { 0.0 }))
    }

    @Test fun codes() {
        assertEquals(Sky.Clear, sky(0)); assertEquals(Sky.Rain, sky(81))
        assertEquals(Sky.Snow, sky(73)); assertEquals(Sky.Storm, sky(95))
    }
}
