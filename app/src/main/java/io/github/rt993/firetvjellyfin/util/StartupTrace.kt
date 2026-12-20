package io.github.rt993.firetvjellyfin.util

import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.util.Log

/**
 * Logs how long after process start each launch step happens, under the tag "TreeHouseStartup":
 *   adb logcat -s TreeHouseStartup
 * Cheap enough to leave in: a handful of log lines per launch.
 */
object StartupTrace {
    private const val TAG = "TreeHouseStartup"
    private val fallbackStart = SystemClock.uptimeMillis()

    fun mark(step: String) {
        val start = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) Process.getStartUptimeMillis() else fallbackStart
        Log.i(TAG, "$step at +${SystemClock.uptimeMillis() - start} ms")
    }
}
