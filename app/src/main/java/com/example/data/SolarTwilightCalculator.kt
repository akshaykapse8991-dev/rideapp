package com.example.data

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

/**
 * Computes astronomical sunrise and sunset local times from GPS coordinates and current date
 * using the NOAA solar position equations (solar zenith = 90.833 deg).
 */
object SolarTwilightCalculator {

    data class SunTimesMinutes(
        val sunriseMinuteOfDay: Double,
        val sunsetMinuteOfDay: Double
    )

    fun isNightTime(
        latitude: Double,
        longitude: Double,
        hasLocationFix: Boolean,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): Boolean {
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = nowMillis }
        val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60.0 + cal.get(Calendar.MINUTE)

        if (!hasLocationFix || (latitude == 0.0 && longitude == 0.0)) {
            val hour = cal.get(Calendar.HOUR_OF_DAY)
            return hour < 6 || hour >= 18
        }

        val sun = computeSunTimes(
            latitude = latitude,
            longitude = longitude,
            dayOfYear = cal.get(Calendar.DAY_OF_YEAR),
            tzOffsetHours = timeZone.getOffset(nowMillis) / 3_600_000.0
        ) ?: run {
            // Polar day / polar night fallback
            val hour = cal.get(Calendar.HOUR_OF_DAY)
            return hour < 6 || hour >= 18
        }

        return minuteOfDay < sun.sunriseMinuteOfDay || minuteOfDay >= sun.sunsetMinuteOfDay
    }

    fun computeSunTimes(
        latitude: Double,
        longitude: Double,
        dayOfYear: Int,
        tzOffsetHours: Double
    ): SunTimesMinutes? {
        val latRad = Math.toRadians(latitude.coerceIn(-89.9, 89.9))
        // Fractional year in radians
        val gamma = (2.0 * Math.PI / 365.0) * (dayOfYear - 1)

        // Equation of time (minutes)
        val eqTime = 229.18 * (
            0.000075 +
                0.001868 * cos(gamma) -
                0.032077 * sin(gamma) -
                0.014615 * cos(2 * gamma) -
                0.040849 * sin(2 * gamma)
            )

        // Solar declination angle (radians)
        val decl = 0.006918 -
            0.399912 * cos(gamma) +
            0.070257 * sin(gamma) -
            0.006758 * cos(2 * gamma) +
            0.000907 * sin(2 * gamma) -
            0.002697 * cos(3 * gamma) +
            0.00148 * sin(3 * gamma)

        val zenithRad = Math.toRadians(90.833)
        val cosHa = (cos(zenithRad) / (cos(latRad) * cos(decl))) - tan(latRad) * tan(decl)
        if (cosHa > 1.0 || cosHa < -1.0) return null

        val haDeg = Math.toDegrees(acos(cosHa))
        val sunriseUtcMin = 720.0 - 4.0 * (longitude + haDeg) - eqTime
        val sunsetUtcMin = 720.0 - 4.0 * (longitude - haDeg) - eqTime

        val sunriseLocal = normalizeMinutes(sunriseUtcMin + tzOffsetHours * 60.0)
        val sunsetLocal = normalizeMinutes(sunsetUtcMin + tzOffsetHours * 60.0)
        return SunTimesMinutes(sunriseLocal, sunsetLocal)
    }

    private fun normalizeMinutes(minutes: Double): Double {
        return minutes - 1440.0 * floor(minutes / 1440.0)
    }
}
