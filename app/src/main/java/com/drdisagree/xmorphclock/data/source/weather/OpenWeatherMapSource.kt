package com.drdisagree.xmorphclock.data.source.weather

import android.content.Context
import com.drdisagree.xmorphclock.domain.model.WeatherSnapshot
import kotlin.math.roundToInt

internal object OpenWeatherMapSource {

    private const val BASE = "https://api.openweathermap.org/data/2.5/weather"
    private const val MS_TO_KMH = 3.6
    private const val SECOND_MS = 1000L

    suspend fun fetch(
        context: Context,
        latitude: Double,
        longitude: Double,
        metric: Boolean,
        key: String,
        location: String
    ): WeatherSnapshot? {
        if (key.isBlank()) return null
        val url = "$BASE?lat=$latitude&lon=$longitude&units=${if (metric) "metric" else "imperial"}&appid=$key"
        val root = HttpJson.get(url) ?: return null
        val main = root.optJSONObject("main") ?: return null
        val condition = root.optJSONArray("weather")?.optJSONObject(0)
        val icon = condition?.optString("icon").orEmpty()
        val isDay = !icon.endsWith("n")
        val code = WeatherCodes.fromOpenWeatherMap(condition?.optInt("id") ?: -1, isDay)
        val temp = main.optDouble("temp", Double.NaN)
        if (temp.isNaN()) return null
        val tempMax = main.optDouble("temp_max", Double.NaN)
        val tempMin = main.optDouble("temp_min", Double.NaN)
        val rawSpeed = root.optJSONObject("wind")?.optDouble("speed", 0.0) ?: 0.0
        val speed = if (rawSpeed.isNaN()) 0.0 else rawSpeed
        val windCalculated = if (metric) speed * MS_TO_KMH else speed
        val windInt = if (windCalculated.isFinite()) windCalculated.roundToInt().coerceAtLeast(0) else 0

        return WeatherSnapshot(
            temperature = temp.roundToInt(),
            high = if (!tempMax.isNaN()) tempMax.roundToInt() else temp.roundToInt(),
            low = if (!tempMin.isNaN()) tempMin.roundToInt() else temp.roundToInt(),
            conditionCode = code,
            condition = WeatherCodes.condition(context, code),
            isDay = isDay,
            humidity = main.optInt("humidity", 0).coerceIn(0, 100),
            wind = windInt,
            windUnit = if (metric) "km/h" else "mph",
            location = location.ifEmpty { root.optString("name") },
            metric = metric,
            timestamp = System.currentTimeMillis(),
            sunrises = listOfNotNull(root.optJSONObject("sys")?.optLong("sunrise")?.takeIf { it > 0L }?.times(SECOND_MS)),
            sunsets = listOfNotNull(root.optJSONObject("sys")?.optLong("sunset")?.takeIf { it > 0L }?.times(SECOND_MS))
        )
    }
}
