package io.github.rt993.firetvjellyfin.ui.playback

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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Subtitles the player shows itself, instead of attaching them to ExoPlayer's media item.
 *
 * Attaching a subtitle URL to the media item means re-preparing the whole stream, and ExoPlayer
 * then won't play until the subtitle file has fully arrived. For a subtitle embedded in the video
 * file, Jellyfin has to extract it from the container first, which on a big file takes a long
 * time - so turning subtitles on looked like endless buffering. Here the file is downloaded in the
 * background while the video keeps playing, parsed once, and the cues are looked up by position.
 */
@OptIn(UnstableApi::class)
class SideloadedSubtitles {

    /** One parsed subtitle file: cues in start order, times in microseconds. */
    class Track(private val cues: List<CuesWithTiming>) {
        private var lastIndex = 0

        /** The cues showing at [positionUs] (empty between lines). */
        fun cuesAt(positionUs: Long): List<Cue> {
            if (cues.isEmpty()) return emptyList()
            // Usually the position only moves forward a little, so start near the last match.
            if (lastIndex >= cues.size || cues[lastIndex].startTimeUs > positionUs) lastIndex = 0
            var result: List<Cue>? = null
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
                        (result as ArrayList).addAll(cue.cues)
                    }
                }
                i++
            }
            return result ?: emptyList()
        }
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        // Jellyfin extracts an embedded subtitle on the first request, which can take minutes.
        .readTimeout(5, TimeUnit.MINUTES)
        .build()

    private val cache = HashMap<String, Track>()

    fun cached(url: String): Track? = cache[url]

    /** Downloads and parses the subtitle at [url]. Throws on a network or parse failure. */
    suspend fun load(url: String, authHeader: String, mimeType: String): Track = withContext(Dispatchers.IO) {
        cache[url]?.let { return@withContext it }
        val request = Request.Builder().url(url).header("Authorization", authHeader).build()
        val bytes = http.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "HTTP ${response.code}" }
            response.body?.bytes() ?: ByteArray(0)
        }
        val parser: SubtitleParser = when (mimeType) {
            MimeTypes.APPLICATION_SUBRIP -> SubripParser()
            MimeTypes.TEXT_SSA -> SsaParser()
            else -> WebvttParser()
        }
        val out = ArrayList<CuesWithTiming>()
        parser.parse(bytes, SubtitleParser.OutputOptions.allCues()) { out.add(it) }
        out.sortBy { it.startTimeUs }
        Track(out).also { cache[url] = it }
    }
}
