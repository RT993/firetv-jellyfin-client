package io.github.rt993.firetvjellyfin.ui.playback

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.analytics.AnalyticsListener
import io.github.rt993.firetvjellyfin.util.CrashLogger

/**
 * Writes what's needed to tell kinds of "lag" apart into crash_log.txt (see CrashLogger), so it
 * can be pulled off a stick after the fact:
 * - one line when a video starts: the stick model, how it's played (direct play / stream /
 *   transcode), the video's codec, size and bitrate, and which decoder took it;
 * - every buffering pause after the start, with how long it lasted (the network or buffer);
 * - bursts of dropped frames (the stick's decoder falling behind);
 * - a summary when playback stops.
 */
@OptIn(UnstableApi::class)
class PlaybackDiagnostics(private val context: Context, private val describe: () -> String) : AnalyticsListener {

    private var bufferingSince = 0L
    private var started = false
    private var stalls = 0
    private var stallMs = 0L
    private var droppedTotal = 0
    private var videoLine: String? = null

    private fun log(message: String) {
        Log.i(TAG, message)
        CrashLogger.logEvent(context, "PLAYBACK $message")
    }

    override fun onVideoInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
        val mbps = if (format.bitrate > 0) "%.1f Mbps".format(format.bitrate / 1_000_000f) else "bitrate ?"
        videoLine = "${format.sampleMimeType} ${format.width}x${format.height} ${if (format.frameRate > 0) "%.0ffps".format(format.frameRate) else ""} $mbps"
    }

    override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
        log("start device=${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}) ${describe()} video=${videoLine ?: "?"} decoder=$decoderName")
    }

    override fun onPlaybackStateChanged(eventTime: AnalyticsListener.EventTime, state: Int) {
        val now = SystemClock.elapsedRealtime()
        when (state) {
            Player.STATE_BUFFERING -> if (started) bufferingSince = now
            Player.STATE_READY -> {
                if (!started) {
                    started = true
                } else if (bufferingSince > 0) {
                    val ms = now - bufferingSince
                    stalls++
                    stallMs += ms
                    log("buffering pause #$stalls for ${ms}ms at ${eventTime.currentPlaybackPositionMs / 1000}s")
                }
                bufferingSince = 0
            }
        }
    }

    override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
        droppedTotal += droppedFrames
        if (droppedFrames >= DROPPED_BURST) {
            log("dropped $droppedFrames frames in ${elapsedMs}ms at ${eventTime.currentPlaybackPositionMs / 1000}s")
        }
    }

    /** Called when playback stops. */
    fun summary() {
        if (!started) return
        log("summary ${describe()} pauses=$stalls (${stallMs / 1000}s) droppedFrames=$droppedTotal")
    }

    private companion object {
        const val TAG = "PlaybackDiagnostics"
        const val DROPPED_BURST = 10
    }
}
