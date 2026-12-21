package io.github.rt993.firetvjellyfin.util

import io.github.rt993.firetvjellyfin.data.AppSettings
import java.util.Calendar

/**
 * Seasonal theming. Christmas runs from 1 December to 6 January (Epiphany) inclusive, by the
 * device's own date: the splash switches to the Christmas intro and Home gets its snow, lights and
 * tint. Outside that window everything is as normal - nothing to switch off by hand. The Settings
 * page can also turn it always off, or on now (AppSettings.seasonalThemes).
 */
object Season {
    fun isChristmas(calendar: Calendar = Calendar.getInstance()): Boolean {
        when (AppSettings.seasonalThemes) {
            AppSettings.SeasonalMode.OFF -> return false
            AppSettings.SeasonalMode.ON -> return true
            AppSettings.SeasonalMode.AUTOMATIC -> Unit
        }
        val month = calendar.get(Calendar.MONTH)
        val day = calendar.get(Calendar.DAY_OF_MONTH)
        return month == Calendar.DECEMBER || (month == Calendar.JANUARY && day <= 6)
    }
}
