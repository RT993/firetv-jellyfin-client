package io.github.rt993.firetvjellyfin.ui.playback

import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.text.ssa.SsaParser
import androidx.media3.extractor.text.subrip.SubripParser
import androidx.media3.extractor.text.webvtt.WebvttParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Subtitles the player shows itself, instead of attaching them to ExoPlayer's media item.
 *
 * Attaching a subtitle URL to the media item means re-preparing the whole stream, and ExoPlayer
 * then won't play until the subtitle file has fully arrived. For a subtitle embedded in the video
 * file, Jellyfin has to extract it from the container first, which on a big file takes a long
 * time - so turning subtitles on looked like endless buffering. Here files are downloaded in the
 * background while the video keeps playing, parsed once, and the cues are looked up by position.
 *
 * App-wide, so downloads can start before playback does: the Details screen [prefetch]es the
 * subtitles of what's about to play (which also makes Jellyfin extract them all, in one pass),
 * and the player picks them up from here. Keyed by item and subtitle stream index.
 */
@OptIn(UnstableApi::class)
object SideloadedSubtitles {

    private const val TAG = "SideloadedSubtitles"
    private const val PREFETCH_LIMIT = 12
    private const val MAX_CACHED = 6

    /** One parsed subtitle file: cues in start order, times in microseconds. */
    class Track(private val cues: List<CuesWithTiming>) {
        private var lastIndex = 0

        /** The cues showing at [positionUs] (empty between lines). */
        fun cuesAt(positionUs: Long): List<Cue> {
            if (cues.isEmpty()) return emptyList()
            // Usually the position only moves forward a little, so start near the last match.
            if (lastIndex >= cues.size || cues[lastIndex].startTimeUs > positionUs) lastIndex = 0
            var result: ArrayList<Cue>? = null
            var i = lastIndex
            while (i < cues.size && cues[i].startTimeUs <= positionUs) {
                val cue = cues[i]
                val end = when {
                    cue.durationUs != C.TIME_UNSET -> cue.startTimeUs + cue.durationUs
                    i + 1 < cues.size -> cues[i + 1].startTimeUs
                    else -> Long.MAX_VALUE
                }
                if (positionUs < end) {
                    if (result == null) {
                        result = ArrayList(cue.cues)
                        lastIndex = i
                    } else {
                        result.addAll(cue.cues)
                    }
                }
                i++
            }
            return result ?: emptyList()
        }
    }

    /** What to fetch: cached under [key], downloaded from [url] with [headers], parsed as [mimeType]. */
    data class Source(val key: String, val url: String, val headers: Map<String, String>, val mimeType: String)

    fun key(itemId: String, streamIndex: Int) = "${itemId.replace("-", "").lowercase()}:$streamIndex"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        // Jellyfin extracts an embedded subtitle on the first request, which can take minutes.
        .readTimeout(5, TimeUnit.MINUTES)
        .build()

    private val done = LinkedHashMap<String, Track>()
    private val inFlight = HashMap<String, Deferred<Track>>()

    @Synchronized
    fun cached(key: String): Track? = done[key]

    /** Frees every parsed track except [keep] (the one on screen), when memory runs low. */
    @Synchronized
    fun trimTo(keep: String?) {
        done.keys.retainAll { it == keep }
    }

    /** Downloads and parses [source] (or joins a download already running). Throws on failure. */
    suspend fun load(source: Source): Track = start(source).await()

    /**
     * Downloads [sources] one after another in the background, skipping ones already here.
     * Failures are only logged - the player retries, and reports, when one is actually picked.
     */
    fun prefetch(sources: List<Source>) {
        if (sources.isEmpty()) return
        scope.launch {
            for (source in sources.take(PREFETCH_LIMIT)) {
                runCatching { start(source).await() }
                    .onFailure { Log.w(TAG, "Prefetch failed for ${source.key}", it) }
            }
        }
    }

    @Synchronized
    private fun start(source: Source): Deferred<Track> {
        done[source.key]?.let { return kotlinx.coroutines.CompletableDeferred(it) }
        inFlight[source.key]?.let { return it }
        val job = scope.async { fetch(source) }
        inFlight[source.key] = job
        job.invokeOnCompletion { error ->
            synchronized(this) {
                inFlight.remove(source.key)
                if (error == null) {
                    done[source.key] = job.getCompleted()
                    // Keep only the most recent few tracks parsed in memory.
                    while (done.size > MAX_CACHED) done.remove(done.keys.first())
                }
            }
        }
        return job
    }

    private fun fetch(source: Source): Track {
        val started = System.currentTimeMillis()
        val builder = Request.Builder().url(source.url)
        source.headers.forEach { (name, value) -> builder.header(name, value) }
        val bytes = http.newCall(builder.build()).execute().use { response ->
            check(response.isSuccessful) { "HTTP ${response.code}" }
            response.body?.bytes() ?: ByteArray(0)
        }
        val parser: SubtitleParser = when (source.mimeType) {
            MimeTypes.APPLICATION_SUBRIP -> SubripParser()
            MimeTypes.TEXT_SSA -> SsaParser()
            else -> WebvttParser()
        }
        val out = ArrayList<CuesWithTiming>()
        parser.parse(bytes, SubtitleParser.OutputOptions.allCues()) { out.add(it) }
        out.sortBy { it.startTimeUs }
        Log.i(TAG, "Loaded ${source.key}: ${out.size} cues in ${System.currentTimeMillis() - started}ms")
        return Track(out)
    }

    /** The parser format for a subtitle codec name as Jellyfin reports it. */
    fun mimeTypeForCodec(codec: String?): String = when (codec?.lowercase()) {
        "srt", "subrip" -> MimeTypes.APPLICATION_SUBRIP
        "ass", "ssa" -> MimeTypes.TEXT_SSA
        else -> MimeTypes.TEXT_VTT
    }

    /** The file extension Jellyfin's subtitle endpoint should convert to for [mimeType]. */
    fun extensionFor(mimeType: String): String = when (mimeType) {
        MimeTypes.APPLICATION_SUBRIP -> "srt"
        MimeTypes.TEXT_SSA -> "ass"
        else -> "vtt"
    }
}
