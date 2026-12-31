package com.example

import com.example.nature.StoneIdentifierClient
import com.example.nature.WeatherForecastClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WeatherAndStoneTest {

    private fun sampleOpenMeteoJson(
        currentTemp: Double = 24.5,
        currentCode: Int = 2,
        currentRain: Double = 0.0,
        nextHourProb: Int = 70,
        nextHourRain: Double = 1.4,
        nextHourCode: Int = 61,
        tomorrowProb: Int = 80,
        tomorrowSum: Double = 8.2,
    ): String = """
        {
          "current": {
            "time": "2026-12-31T10:00",
            "temperature_2m": $currentTemp,
            "apparent_temperature": ${currentTemp + 1.0},
            "relative_humidity_2m": 74,
            "precipitation": $currentRain,
            "rain": $currentRain,
            "weather_code": $currentCode,
            "wind_speed_10m": 12.4
          },
          "hourly": {
            "time": ["2026-12-31T10:00", "2026-12-31T11:00", "2026-12-31T12:00"],
            "temperature_2m": [$currentTemp, 23.0, 22.0],
            "precipitation_probability": [20, $nextHourProb, 40],
            "precipitation": [0.0, $nextHourRain, 0.2],
            "weather_code": [2, $nextHourCode, 3]
          },
          "daily": {
            "time": ["2026-12-31", "2027-01-01", "2027-01-02"],
            "weather_code": [61, 63, 1],
            "temperature_2m_max": [27.0, 25.0, 28.0],
            "temperature_2m_min": [18.0, 17.5, 18.2],
            "precipitation_sum": [2.1, $tomorrowSum, 0.0],
            "precipitation_probability_max": [55, $tomorrowProb, 10],
            "wind_speed_10m_max": [18.0, 22.0, 14.0]
          }
        }
    """.trimIndent()

    @Test
    fun `parses Open-Meteo JSON accurately and detects upcoming rain today`() {
        val snap = WeatherForecastClient.parseOpenMeteoJson(
            rawJson = sampleOpenMeteoJson(),
            locationName = "Bujumbura, Burundi",
            latitude = -3.3822,
            longitude = 29.3644,
        )
        assertEquals(24.5, snap.currentTempC, 0.01)
        assertEquals(74, snap.humidityPercent)
        assertEquals(3, snap.hourly.size)
        assertEquals(3, snap.daily.size)
        assertEquals("Uyu musi", snap.daily[0].dayLabel)
        assertEquals("Ejo", snap.daily[1].dayLabel)

        val summary = WeatherForecastClient.buildRainSummary(snap)
        assertTrue(summary.isRainExpectedSoon)
        assertFalse(summary.isStormRisk)
        assertEquals("11:00", summary.nextRainDayLabel)
        assertEquals(70, summary.nextRainChance)
    }

    @Test
    fun `reports rain expected on upcoming day when today is dry`() {
        val snap = WeatherForecastClient.parseOpenMeteoJson(
            rawJson = sampleOpenMeteoJson(
                nextHourProb = 10,
                nextHourRain = 0.0,
                nextHourCode = 1,
                tomorrowProb = 75,
                tomorrowSum = 6.4,
            ).replace("\"precipitation_probability_max\": [55,", "\"precipitation_probability_max\": [15,")
                .replace("\"precipitation_sum\": [2.1,", "\"precipitation_sum\": [0.0,"),
            locationName = "Gitega, Burundi",
            latitude = -3.4271,
            longitude = 29.9246,
        )
        val summary = WeatherForecastClient.buildRainSummary(snap)
        assertFalse(summary.isRainExpectedSoon)
        assertEquals("Ejo", summary.nextRainDayLabel)
        assertTrue(summary.headline.contains("Ejo"))
    }

    @Test
    fun `detects storm alert, rain soon alert, temperature shift, and tomorrow rain shift`() {
        val stormSnap = WeatherForecastClient.parseOpenMeteoJson(
            rawJson = sampleOpenMeteoJson(nextHourCode = 95, nextHourProb = 85),
            locationName = "Ngozi",
            latitude = -2.9,
            longitude = 29.8,
        )
        val stormAlert = WeatherForecastClient.detectWeatherChangeAlert(stormSnap, previous = null)
        assertNotNull(stormAlert)
        assertTrue(stormAlert!!.isUrgentRainOrStorm)
        assertTrue(stormAlert.signature.startsWith("storm:"))

        val dryPrev = WeatherForecastClient.parseOpenMeteoJson(
            rawJson = sampleOpenMeteoJson(currentTemp = 20.0, nextHourProb = 5, nextHourRain = 0.0, nextHourCode = 0, tomorrowProb = 10, tomorrowSum = 0.0),
            locationName = "Kayanza",
            latitude = -2.9,
            longitude = 29.6,
        )
        val hotNow = WeatherForecastClient.parseOpenMeteoJson(
            rawJson = sampleOpenMeteoJson(currentTemp = 25.0, nextHourProb = 5, nextHourRain = 0.0, nextHourCode = 0, tomorrowProb = 10, tomorrowSum = 0.0),
            locationName = "Kayanza",
            latitude = -2.9,
            longitude = 29.6,
        )
        val tempAlert = WeatherForecastClient.detectWeatherChangeAlert(hotNow, dryPrev)
        assertNotNull(tempAlert)
        assertTrue(tempAlert!!.signature.startsWith("shift:temp:"))

        val tomorrowRainNow = WeatherForecastClient.parseOpenMeteoJson(
            rawJson = sampleOpenMeteoJson(currentTemp = 21.0, nextHourProb = 5, nextHourRain = 0.0, nextHourCode = 0, tomorrowProb = 70, tomorrowSum = 5.0),
            locationName = "Kayanza",
            latitude = -2.9,
            longitude = 29.6,
        )
        val tomorrowAlert = WeatherForecastClient.detectWeatherChangeAlert(tomorrowRainNow, dryPrev)
        assertNotNull(tomorrowAlert)
        assertTrue(tomorrowAlert!!.signature.startsWith("shift:tomorrow_rain:"))

        val calmNoChange = WeatherForecastClient.detectWeatherChangeAlert(dryPrev, dryPrev)
        assertNull(calmNoChange)
    }

    @Test
    fun `stone identifier parses fenced JSON safely and keeps look-alikes and verification tests`() {
        val raw = """
            ```json
            {
              "primaryName": "Pyrite",
              "scientificGroup": "Sulfide",
              "chemicalFormula": "FeS2",
              "kirundiName": "Pirite (zahabu y'ibinyoma)",
              "confidencePercent": 120,
              "category": "Mineral",
              "summaryKirundi": "Iri buye rifise ibara ry'umuhondo w'icuma n'impande zimeze nka cube.",
              "visibleTraits": ["Umuco w'icuma", "Impande za cube"],
              "alternatives": [
                {
                  "name": "Gold (Zahabu)",
                  "whySimilar": "Yose iraka umuhondo",
                  "howToDistinguish": "Kora streak test: pyrite isiga umurongo wirabura/icyatsi kibisi."
                }
              ],
              "verificationTests": ["Streak test ku ibuye ry'ibumba ritasizwe irangi."],
              "estimatedUseOrValue": "Si zahabu nyayo; ikoreshwa mu bumenyi bw'isi.",
              "uncertaintyNote": "Kora XRF kugira wemeze 100%.",
              "imageRetakeNeeded": false
            }
            ```
        """.trimIndent()

        val obj = StoneIdentifierClient.extractJsonObjectFromText(raw)
        assertNotNull(obj)
        val parsed = StoneIdentifierClient.parseIdentificationJson(obj!!, modelUsed = "gemini-3.8-flash")
        assertEquals("Pyrite", parsed.primaryName)
        assertEquals("FeS2", parsed.chemicalFormula)
        assertEquals(100, parsed.confidencePercent) // clamped to 0..100
        assertEquals(1, parsed.alternatives.size)
        assertEquals("Gold (Zahabu)", parsed.alternatives[0].name)
        assertEquals(1, parsed.verificationTests.size)
        assertFalse(parsed.imageRetakeNeeded)
    }
}
