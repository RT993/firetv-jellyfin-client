package io.github.rt993.firetvjellyfin.ui.playback

import androidx.media3.common.Tracks
import io.github.rt993.firetvjellyfin.ui.theme.deleteFailureMessage
import io.github.rt993.firetvjellyfin.data.AppSettings
import io.github.rt993.firetvjellyfin.ui.theme.resumeTicks
import io.github.rt993.firetvjellyfin.ui.theme.formatResumeTime
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.text.Cue
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.SubtitleView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target
import io.github.rt993.firetvjellyfin.R
import io.github.rt993.firetvjellyfin.data.JellyfinClientHolder
import io.github.rt993.firetvjellyfin.data.JellyfinRepository
import io.github.rt993.firetvjellyfin.playback.PlaybackDecisionMaker
import io.github.rt993.firetvjellyfin.playback.PlaybackMode
import io.github.rt993.firetvjellyfin.playback.PlaybackSelection
import io.github.rt993.firetvjellyfin.playback.resolveJellyfinUrl
import io.github.rt993.firetvjellyfin.ui.theme.fadeToNextScreen
import io.github.rt993.firetvjellyfin.util.CrashLogger
import io.github.rt993.firetvjellyfin.util.createLoader
import io.github.rt993.firetvjellyfin.util.formatRuntimeTicks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.util.AuthorizationHeaderBuilder
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.MediaSegmentDto
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.PersonKind
import org.jellyfin.sdk.model.api.PlayMethod
import java.util.Locale
import java.util.UUID

/**
 * A minimal, Apple-TV-style playback screen: full-bleed video with a bottom gradient overlay
 * (title, thin scrubber, rewind/play-pause/forward/next) that auto-hides after a few seconds of
 * no input and reappears on any remote press. Built by hand on a raw [SurfaceView] + [ExoPlayer]
 * rather than Leanback's boxier PlaybackTransportControlGlue row, which doesn't offer this look -
 * [AspectRatioFrameLayout] (the one piece pulled from media3-ui) is what keeps the video itself
 * letterboxed/pillarboxed correctly instead of stretched to fill the screen.
 *
 * Also drives Skip Intro and Skip Recap (via the server's Media Segments API - only populated if
 * the server has a plugin, e.g. Intro Skipper, that actually detects and tags them; this app only
 * reads that data, it does no audio/video analysis of its own) and Play Next (auto-computed
 * sibling episode, with both a manual button and an auto-shown "Up Next" prompt with a live
 * countdown that auto-advances once it hits zero - timed off the server's tagged OUTRO segment
 * when there is one, or a fixed window before the file's own end when there isn't).
 */
private data class Segment(val startMs: Long, val endMs: Long)

private fun MediaSegmentDto.toSegment(): Segment? =
    Segment(startTicks / 10_000L, endTicks / 10_000L).takeIf { it.endMs > it.startMs }

@OptIn(UnstableApi::class)
class PlaybackActivity : FragmentActivity(R.layout.activity_playback) {

    private var player: ExoPlayer? = null
    private val uiHandler = Handler(Looper.getMainLooper())

    private var api: ApiClient? = null
    private var repository: JellyfinRepository? = null
    private var itemId: UUID? = null
    private var userId: UUID? = null
    private var introSegment: Segment? = null
    private var recapSegment: Segment? = null
    private var outroSegment: Segment? = null
    private var nextEpisode: BaseItemDto? = null
    private var nextEpisodeStarted = false

    // The active selection's own state - re-populated by applySelection() whenever playback
    // (re)starts, including the audio-track-triggered restarts described on selectAudioTrack().
    private var currentMode: PlaybackMode = PlaybackMode.DIRECT_PLAY
    private var currentStreamUrl: String = ""
    private var currentMediaSourceId: String? = null
    private var mediaStreams: List<MediaStream> = emptyList()
    private var currentAudioStreamIndex: Int? = null
    private var currentSubtitleStreamIndex: Int? = null
    private var pendingAudioStreamIndex: Int? = null
    private var playbackDiagnostics: PlaybackDiagnostics? = null
    private var autoSkippedIntro = false
    private var autoSkippedRecap = false
    private var deleteOfferShown = false
    private var currentPlaySessionId: String? = null
    private var hasReportedPlaybackStart = false

    // Tracks a rewind/forward button's own "streak" of quick repeat presses - see handleSeekPress.
    private var seekStreakDirection = 0
    private var seekStreakIndex = 0
    private var lastSeekPressUptimeMs = 0L

    // Deliberately not lifecycleScope: reportPlaybackStopped() runs from onStop(), which fires
    // right as this Activity is finishing - a coroutine on lifecycleScope would very likely get
    // cancelled before its network call actually completes, silently dropping exactly the report
    // that tells the server this item was watched. This scope has no such lifecycle tied to it, so
    // the one-shot stop report gets to finish even after the screen itself is gone.
    private val reportingScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private lateinit var aspectContainer: AspectRatioFrameLayout
    private lateinit var playerSurface: SurfaceView
    private lateinit var subtitleView: SubtitleView
    private var activeSubtitles: SideloadedSubtitles.Track? = null
    private var shownCues: List<Cue> = emptyList()
    private var subtitleGeneration = 0
    private var authHeader: String = ""
    private val subtitleRunnable = object : Runnable {
        override fun run() {
            val track = activeSubtitles ?: return
            val positionUs = (player?.currentPosition ?: return) * 1000L
            val cues = track.cuesAt(positionUs)
            if (cues != shownCues) {
                shownCues = cues
                subtitleView.setCues(cues)
            }
            uiHandler.postDelayed(this, SUBTITLE_TICK_MS)
        }
    }
    private lateinit var controls: View
    private lateinit var titleText: TextView
    private lateinit var subtitleText: TextView
    private lateinit var positionLabel: TextView
    private lateinit var durationLabel: TextView
    private lateinit var progressBar: LiquidProgressBar
    private lateinit var btnRewind: View
    private lateinit var btnPlayPause: ImageButton
    private lateinit var btnForward: View
    private lateinit var btnAudioTrack: View
    private lateinit var btnSubtitleTrack: View
    private lateinit var btnSkipIntro: View
    private lateinit var btnEpisodes: View
    private var currentItem: BaseItemDto? = null
    private var episodesPanel: EpisodesPanel? = null
    private val episodesOpen get() = episodesPanel?.isOpen == true
    private lateinit var btnSkipRecap: View
    private lateinit var upNextOverlay: View
    private lateinit var upNextTitle: TextView
    private lateinit var upNextCountdown: TextView
    private lateinit var btnUpNextPlay: View
    private lateinit var pauseInfo: View
    private lateinit var infoOverview: TextView
    private lateinit var infoCast: TextView
    private lateinit var loadingSpinner: FrameLayout
    private lateinit var titleLogo: ImageView

    // False until the first frame is ready. Until then the overlay stays hidden and the spinner shows.
    private var playerReady = false

    // Never auto-hides while paused - the overlay stays up so the info panel stays readable.
    private val hideControlsRunnable = Runnable {
        if (player?.playWhenReady != false) controls.visibility = View.GONE
    }
    private val progressRunnable = object : Runnable {
        override fun run() {
            updateProgress()
            uiHandler.postDelayed(this, PROGRESS_UPDATE_MS)
        }
    }
    // Reads currentMediaSourceId/currentPlaySessionId/currentAudioStreamIndex fresh on every tick,
    // so it keeps reporting correctly for whatever the active session is - including across an
    // audio-track restart, which swaps all three - without needing to be restarted itself.
    private val reportProgressRunnable = object : Runnable {
        override fun run() {
            reportPlaybackProgress()
            uiHandler.postDelayed(this, PROGRESS_REPORT_INTERVAL_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // D-pad input to ExoPlayer doesn't count as "user activity" to the OS, so the Fire TV
        // screensaver/sleep timer would otherwise kick in mid-playback as if the screen were idle.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        aspectContainer = findViewById(R.id.player_aspect_container)
        playerSurface = findViewById(R.id.player_surface)
        subtitleView = findViewById(R.id.player_subtitles)
        // White text with no background box at all, just a soft shadow to keep it readable over
        // bright scenes.
        subtitleView.setStyle(
            CaptionStyleCompat(
                Color.WHITE,
                SUBTITLE_BACKGROUND,
                Color.TRANSPARENT,
                CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
                0xCC000000.toInt(),
                null,
            ),
        )
        controls = findViewById(R.id.playback_controls)
        controls.visibility = View.GONE // revealed once the first frame is ready - see onFirstReady()
        loadingSpinner = findViewById(R.id.playback_loading)
        loadingSpinner.addView(createLoader())
        titleText = findViewById(R.id.playback_title)
        titleLogo = findViewById(R.id.playback_title_logo)
        subtitleText = findViewById(R.id.playback_subtitle)
        positionLabel = findViewById(R.id.playback_position)
        durationLabel = findViewById(R.id.playback_duration)
        progressBar = findViewById(R.id.playback_progress)
        btnRewind = findViewById(R.id.btn_rewind)
        btnPlayPause = findViewById(R.id.btn_play_pause)
        btnForward = findViewById(R.id.btn_forward)
        btnAudioTrack = findViewById(R.id.btn_audio_track)
        btnSubtitleTrack = findViewById(R.id.btn_subtitle_track)
        btnSkipIntro = findViewById(R.id.btn_skip_intro)
        btnEpisodes = findViewById(R.id.btn_episodes)
        btnEpisodes.setOnClickListener { openEpisodes() }
        btnSkipRecap = findViewById(R.id.btn_skip_recap)
        upNextOverlay = findViewById(R.id.up_next_overlay)
        upNextTitle = findViewById(R.id.up_next_title)
        upNextCountdown = findViewById(R.id.up_next_countdown)
        btnUpNextPlay = findViewById(R.id.btn_up_next_play)
        // Liquid pill backgrounds (stateful, so one each): fill with blue liquid on focus.
        listOf(btnSkipIntro, btnSkipRecap, btnUpNextPlay).forEach { it.background = LiquidPillDrawable(this) }
        pauseInfo = findViewById(R.id.pause_info)
        infoOverview = findViewById(R.id.info_overview)
        infoCast = findViewById(R.id.info_cast)

        val rewindIcon = findViewById<LiquidSkipIcon>(R.id.skip_icon_rewind).apply { direction = -1 }
        val forwardIcon = findViewById<LiquidSkipIcon>(R.id.skip_icon_forward)
        btnRewind.setOnClickListener {
            rewindIcon.spin()
            handleSeekPress(-1)
        }
        btnForward.setOnClickListener {
            forwardIcon.spin()
            handleSeekPress(1)
        }
        btnPlayPause.setOnClickListener { togglePlayPause() }
        btnAudioTrack.setOnClickListener { showTrackPopup() }
        btnSubtitleTrack.setOnClickListener { showTrackPopup() }
        btnUpNextPlay.setOnClickListener { playNextEpisodeIfAvailable() }
        btnSkipIntro.setOnClickListener { skipIntro() }
        btnSkipRecap.setOnClickListener { skipRecap() }

        val resolvedApi = JellyfinClientHolder.api ?: return finishWithError("no ApiClient (session lost?)")
        api = resolvedApi
        val itemIdString = intent.getStringExtra(EXTRA_ITEM_ID)
        val userIdString = JellyfinClientHolder.currentUserId()
        val resolvedItemId = itemIdString?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            ?: return finishWithError("bad/missing item id: $itemIdString")
        val resolvedUserId = userIdString?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            ?: return finishWithError("bad/missing user id: $userIdString")
        itemId = resolvedItemId
        userId = resolvedUserId

        val repo = JellyfinClientHolder.repository ?: return finishWithError("no repository (session lost?)")
        repository = repo
        val decisionMaker = PlaybackDecisionMaker(resolvedApi)
        val startPositionTicks = intent.getLongExtra(EXTRA_START_POSITION_TICKS, 0L)
        titleText.text = intent.getStringExtra(EXTRA_ITEM_NAME)

        lifecycleScope.launch {
            // Kicked off alongside the essential playback-info call, not after it, so fetching the
            // full item (for Play Next) and its intro/recap/outro segments doesn't delay when the
            // video starts.
            val itemDeferred = async { runCatching { repo.getItem(resolvedUserId, resolvedItemId) }.getOrNull() }
            val introDeferred = async {
                runCatching { repo.getIntroSegment(resolvedItemId) }
                    .onFailure { Log.w(TAG, "Intro segment request failed", it) }
                    .getOrNull()
            }
            val recapDeferred = async {
                runCatching { repo.getRecapSegment(resolvedItemId) }
                    .onFailure { Log.w(TAG, "Recap segment request failed", it) }
                    .getOrNull()
            }
            val outroDeferred = async {
                runCatching { repo.getOutroSegment(resolvedItemId) }
                    .onFailure { Log.w(TAG, "Outro segment request failed", it) }
                    .getOrNull()
            }
            val pluginDeferred = async { runCatching { repo.getIntroSkipperSegments(resolvedItemId) }.getOrDefault(emptyMap()) }

            // The server only applies our audioStreamIndex/subtitleStreamIndex overrides when
            // mediaSourceId names an actual media source of the item (see JellyfinRepository.
            // getPlaybackInfo) - without it the equality check it does internally never matches,
            // so subtitleStreamIndex=-1 is silently ignored and the file's own default subtitle
            // track is used instead. That's both why PGS burn-in kept happening despite that fix,
            // and why a file with many subtitle tracks could hang for minutes: Jellyfin extracts
            // every embedded subtitle in one pass the first time *any* of them is fetched, and our
            // client was auto-sideloading the (wrongly-defaulted) subtitle at startup. mediaSourceId
            // isn't known before the first call, so this first request exists purely to discover
            // it - only the second call's result is actually used for playback.
            val discoveryInfo = runCatching { repo.getPlaybackInfo(resolvedUserId, resolvedItemId) }
                .onFailure { Log.e(TAG, "Discovery getPlaybackInfo failed", it) }
                .getOrNull()
            val discoveredMediaSourceId = discoveryInfo?.mediaSources?.firstOrNull()?.id
            // The Settings page's audio language, if this file has a track in it: asked for up
            // front, so a transcode is built with the right track from the start.
            val preferredAudioIndex = preferredAudioStreamIndex(discoveryInfo?.mediaSources?.firstOrNull()?.mediaStreams.orEmpty())
            val playbackInfo = if (discoveredMediaSourceId != null) {
                runCatching {
                    repo.getPlaybackInfo(
                        resolvedUserId,
                        resolvedItemId,
                        audioStreamIndex = preferredAudioIndex,
                        mediaSourceId = discoveredMediaSourceId,
                    )
                }.onFailure { Log.e(TAG, "getPlaybackInfo failed", it) }.getOrNull()
            } else {
                discoveryInfo
            }
            val selection = playbackInfo?.let { decisionMaker.decide(resolvedItemId, it) }
            if (selection == null) {
                finishWithError("no playable selection (playbackInfo=${playbackInfo != null})")
                return@launch
            }
            applySelection(selection)
            currentAudioStreamIndex = selection.defaultAudioStreamIndex
            // Direct play gets every track in the file, so the preferred one is chosen locally
            // once ExoPlayer has read the tracks (see onTracksChanged).
            pendingAudioStreamIndex = preferredAudioIndex?.takeIf { it != selection.defaultAudioStreamIndex && currentMode == PlaybackMode.DIRECT_PLAY }
            currentSubtitleStreamIndex = preferredSubtitleStreamIndex(selection.defaultSubtitleStreamIndex, preferredAudioIndex ?: selection.defaultAudioStreamIndex)
            startPlayback(resolvedApi, startPositionTicks)
            setupTrackButtons()

            val serverIntro = introDeferred.await()?.toSegment()
            val serverRecap = recapDeferred.await()?.toSegment()
            val serverOutro = outroDeferred.await()?.toSegment()
            val item = itemDeferred.await()
            // Episodes usually carry no genres, cast or rating of their own, so the panel fills those
            // in from the parent series. Runtime and the episode's own overview stay episode-specific.
            val series = item?.takeIf { it.type == BaseItemKind.EPISODE }?.seriesId
                ?.let { sid -> runCatching { repo.getItem(resolvedUserId, sid) }.getOrNull() }
            item?.let { bindPauseInfo(it.withSeriesFallbacks(series)) }
            // Only the item's own logo: an episode's title is its episode name, which a series logo would replace.
            item?.takeIf { it.imageTags?.containsKey(ImageType.LOGO) == true }
                ?.let { showTitleLogo(repo.buildImageUrl(it.id, imageType = ImageType.LOGO, maxWidth = 800)) }
            // Jellyfin's Media Segments first, then the Intro Skipper plugin's own API, then the
            // file's chapter names.
            val plugin = pluginDeferred.await()
            fun pluginSegment(key: String) = plugin[key]?.let { Segment(it.startMs, it.endMs) }
            introSegment = serverIntro ?: pluginSegment("Introduction") ?: item?.let { chapterSegment(it, INTRO_CHAPTER) }
            recapSegment = serverRecap ?: pluginSegment("Recap") ?: item?.let { chapterSegment(it, RECAP_CHAPTER) }
            outroSegment = serverOutro ?: pluginSegment("Credits") ?: item?.let { chapterSegment(it, OUTRO_CHAPTER) }
            Log.i(
                TAG,
                "Segments for $resolvedItemId: intro=$introSegment (server=${serverIntro != null}, " +
                    "plugin=${plugin.keys}), recap=$recapSegment, outro=$outroSegment, chapters=${item?.chapters?.size ?: 0}",
            )
            // Kept for the Episodes panel and delete-after-watching (films too).
            currentItem = item
            if (item?.type == BaseItemKind.EPISODE) {
                btnEpisodes.visibility = if (item.seriesId != null) View.VISIBLE else View.GONE
                nextEpisode = runCatching { repo.getNextEpisode(resolvedUserId, item) }.getOrNull()
            }
        }
    }

    /** The audio track in the Settings page's language, or null to keep the file's default. */
    private fun preferredAudioStreamIndex(streams: List<MediaStream>): Int? {
        val language = AppSettings.audioLanguage ?: return null
        val audio = streams.filter { it.type == MediaStreamType.AUDIO }
        val matches = audio.filter { AppSettings.sameLanguage(it.language, language) }
        return (matches.firstOrNull { it.isDefault } ?: matches.firstOrNull())?.index
    }

    /**
     * The subtitle to start with, from the Settings page: none, always one in the chosen language,
     * or one only when the audio isn't in that language (otherwise just its forced subtitles, if
     * any). "As in the file" keeps [fileDefault]. Only text subtitles can be shown.
     */
    private fun preferredSubtitleStreamIndex(fileDefault: Int?, audioIndex: Int?): Int? {
        val texts = mediaStreams.filter { it.type == MediaStreamType.SUBTITLE && it.isTextSubtitleStream }
        val language = AppSettings.subtitleLanguage
        val inLanguage = texts.filter { AppSettings.sameLanguage(it.language, language) }
        val full = inLanguage.firstOrNull { !it.isForced } ?: inLanguage.firstOrNull()
        val forced = inLanguage.firstOrNull { it.isForced }
        return when (AppSettings.subtitleMode) {
            AppSettings.SubtitleMode.SERVER_DEFAULT -> fileDefault
            AppSettings.SubtitleMode.OFF -> null
            AppSettings.SubtitleMode.ALWAYS -> full?.index
            AppSettings.SubtitleMode.FOREIGN_ONLY -> {
                val audioLanguage = mediaStreams.firstOrNull { it.type == MediaStreamType.AUDIO && it.index == audioIndex }?.language
                if (AppSettings.sameLanguage(audioLanguage, language)) forced?.index else full?.index
            }
        }
    }

    /** Captures a decision's mode/URL/track metadata - called on initial load and on every audio-triggered restart. */
    private fun applySelection(selection: PlaybackSelection) {
        currentMode = selection.mode
        currentStreamUrl = selection.streamUrl
        currentMediaSourceId = selection.mediaSourceId
        mediaStreams = selection.mediaStreams
        currentPlaySessionId = selection.playSessionId
    }

    private fun playMethodFor(mode: PlaybackMode): PlayMethod = when (mode) {
        PlaybackMode.DIRECT_PLAY -> PlayMethod.DIRECT_PLAY
        PlaybackMode.DIRECT_STREAM -> PlayMethod.DIRECT_STREAM
        PlaybackMode.TRANSCODE -> PlayMethod.TRANSCODE
    }

    private fun setupTrackButtons() {
        val audioTrackCount = mediaStreams.count { it.type == MediaStreamType.AUDIO }
        btnAudioTrack.visibility = if (audioTrackCount > 1) View.VISIBLE else View.GONE
        // Image-based subtitle formats (PGS/VobSub) aren't offered - see DeviceProfileFactory for why.
        val hasTextSubtitles = mediaStreams.any { it.type == MediaStreamType.SUBTITLE && it.isTextSubtitleStream }
        btnSubtitleTrack.visibility = if (hasTextSubtitles) View.VISIBLE else View.GONE
    }

    private fun startPlayback(api: ApiClient, startPositionTicks: Long) {
        // A direct-play URL is one request, and the query-string access token
        // (PlaybackDecisionMaker.withAccessToken) covers that fine. An HLS transcode is a *chain*
        // of requests instead - master playlist, then the sub-playlist it references, then each
        // segment - and there's no guarantee Jellyfin carries that query param into every URL it
        // generates along the way (it doesn't: this is exactly what was producing the 401s on
        // transcoded playback while direct play always worked). Attaching the same Authorization
        // header the SDK itself sends on every one of its own requests, as a default header on
        // ExoPlayer's HTTP data source, covers every request in the chain instead of just the first
        // - sideloaded subtitle fetches included, since they share this same data source factory.
        authHeader = AuthorizationHeaderBuilder.buildHeader(
            api.clientInfo.name,
            api.clientInfo.version,
            api.deviceInfo.id,
            api.deviceInfo.name,
            api.accessToken,
        )
        // ExoPlayer's default 8s connect/read timeouts are far too short for this server: the first
        // request for a subtitle track makes Jellyfin extract it from the container on demand, which
        // on a large file can take well over 8s. A sideloaded subtitle that times out fails the whole
        // playback, so the timeouts match the API client's own 2-minute allowance.
        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setConnectTimeoutMs(SUBTITLE_FETCH_TIMEOUT_MS)
            .setReadTimeoutMs(SUBTITLE_FETCH_TIMEOUT_MS)
            .setDefaultRequestProperties(mapOf("Authorization" to authHeader))
        val mediaSourceFactory = DefaultMediaSourceFactory(this).setDataSourceFactory(httpDataSourceFactory)

        // A smaller buffer than ExoPlayer's default: that allows ~130 MB of video in memory, which
        // on a 1 GB Fire Stick drove the system to RUNNING_CRITICAL memory warnings during long,
        // high-bitrate direct plays and, at worst, got the app killed mid-film ("app died" in
        // logcat - see the onTrimMemory breadcrumbs in crash_log.txt). Capped by bytes first: a
        // 4K remux still gets several seconds, a typical 1080p file the better part of a minute,
        // which a home network refills far faster than it plays.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(BUFFER_MIN_MS, BUFFER_MAX_MS, BUFFER_FOR_PLAYBACK_MS, BUFFER_AFTER_REBUFFER_MS)
            .setTargetBufferBytes(BUFFER_TARGET_BYTES)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()
        val exoPlayer = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .build()
            .also { player = it }
        // Records how this video plays (mode, size, bitrate, buffering pauses, dropped frames) to
        // crash_log.txt, to tell network lag from decoding lag - see PlaybackDiagnostics.
        val diagnostics = PlaybackDiagnostics(this) {
            val video = mediaStreams.firstOrNull { it.type == MediaStreamType.VIDEO }
            "mode=$currentMode file=${video?.codec}/${video?.width}x${video?.height}/${(video?.bitRate ?: 0) / 1_000_000}Mbps" +
                " range=${video?.videoRangeType} item=$itemId"
        }
        playbackDiagnostics = diagnostics
        exoPlayer.addAnalyticsListener(diagnostics)
        // Subtitles are shown by SideloadedSubtitles, never by ExoPlayer: otherwise a text track
        // embedded in a direct-played file could show up on its own, on top of ours.
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        exoPlayer.setVideoSurfaceView(playerSurface)
        exoPlayer.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width == 0 || videoSize.height == 0) return
                aspectContainer.setAspectRatio(videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                progressBar.isPlaying = isPlaying
                btnPlayPause.setImageResource(if (isPlaying) R.drawable.ic_playback_pause else R.drawable.ic_hero_play)
                btnPlayPause.contentDescription =
                    getString(if (isPlaying) R.string.playback_pause else R.string.playback_play)
            }

            // playWhenReady (not isPlaying) so a mid-playback buffer stall doesn't flash the info panel.
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                updatePauseInfo(playWhenReady)
            }

            override fun onTracksChanged(tracks: Tracks) {
                val wanted = pendingAudioStreamIndex ?: return
                if (tracks.groups.none { it.type == C.TRACK_TYPE_AUDIO }) return
                pendingAudioStreamIndex = null
                mediaStreams.firstOrNull { it.type == MediaStreamType.AUDIO && it.index == wanted }?.let(::selectAudioTrack)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && !playerReady) onFirstReady()
                if (playbackState == Player.STATE_ENDED) {
                    when {
                        nextEpisode == null -> offerDeleteAfterWatching()
                        AppSettings.nextEpisodeCountdownSeconds > 0 -> playNextEpisodeIfAvailable()
                        // "Don't start automatically": the Up Next card stays up with Play Now.
                    }
                }
            }

            // Without this, a failed stream (a stalled/broken transcode session, a bad segment, a
            // network drop) just goes quiet - ExoPlayer stops, nothing plays, and there is no
            // other signal that anything went wrong at all. Logging errorCodeName here is what
            // tells you whether a given "it doesn't play" is a source/network problem
            // (e.g. IO errors reaching the transcode URL) versus something ExoPlayer itself
            // couldn't decode.
            override fun onPlayerError(error: PlaybackException) {
                Log.e(TAG, "Playback error (mode=$currentMode): ${error.errorCodeName}", error)
                finishWithError("player error: ${error.errorCodeName}")
            }
        })

        // Ticks are Jellyfin's own 100-ns unit; ExoPlayer wants milliseconds - 10,000 ticks/ms.
        val startPositionMs = if (startPositionTicks > 0) startPositionTicks / 10_000L else 0L
        setMediaItemAndPrepare(startPositionMs)
        exoPlayer.playWhenReady = true
        applySubtitles()
        prefetchOtherSubtitles()

        reportPlaybackStart(startPositionMs * 10_000L)
        uiHandler.post(progressRunnable)
        uiHandler.postDelayed(reportProgressRunnable, PROGRESS_REPORT_INTERVAL_MS)
    }

    /**
     * See [JellyfinRepository.reportPlaybackStart] for why this matters - without it, the server
     * never learns this app started playing anything, and its "Continue Watching" / played-state
     * records for the item never move past whatever they already were.
     */
    private fun reportPlaybackStart(positionTicks: Long) {
        val resolvedItemId = itemId ?: return
        val repo = repository ?: return
        hasReportedPlaybackStart = true
        lifecycleScope.launch {
            runCatching {
                repo.reportPlaybackStart(
                    itemId = resolvedItemId,
                    mediaSourceId = currentMediaSourceId,
                    playSessionId = currentPlaySessionId,
                    positionTicks = positionTicks,
                    playMethod = playMethodFor(currentMode),
                    audioStreamIndex = currentAudioStreamIndex,
                    subtitleStreamIndex = currentSubtitleStreamIndex,
                )
            }.onFailure { Log.e(TAG, "reportPlaybackStart failed", it) }
        }
    }

    private fun reportPlaybackProgress() {
        val exoPlayer = player ?: return
        val resolvedItemId = itemId ?: return
        val repo = repository ?: return
        lifecycleScope.launch {
            runCatching {
                repo.reportPlaybackProgress(
                    itemId = resolvedItemId,
                    mediaSourceId = currentMediaSourceId,
                    playSessionId = currentPlaySessionId,
                    positionTicks = exoPlayer.currentPosition * 10_000L,
                    isPaused = !exoPlayer.playWhenReady,
                    playMethod = playMethodFor(currentMode),
                    audioStreamIndex = currentAudioStreamIndex,
                    subtitleStreamIndex = currentSubtitleStreamIndex,
                )
            }.onFailure { Log.e(TAG, "reportPlaybackProgress failed", it) }
        }
    }

    /**
     * The report that actually matters for "Continue Watching" correctness - see
     * [JellyfinRepository.reportPlaybackStopped]. Guarded by [hasReportedPlaybackStart] so this
     * never fires for a session that never really started (e.g. [finishWithError] before playback
     * began), and so it never double-reports if called more than once.
     */
    private fun reportPlaybackStopped(mediaSourceId: String?, playSessionId: String?, positionTicks: Long) {
        if (!hasReportedPlaybackStart) return
        hasReportedPlaybackStart = false
        val resolvedItemId = itemId ?: return
        val repo = repository ?: return
        reportingScope.launch {
            runCatching { repo.reportPlaybackStopped(resolvedItemId, mediaSourceId, playSessionId, positionTicks) }
                .onFailure { Log.e(TAG, "reportPlaybackStopped failed", it) }
        }
    }

    /**
     * (Re)builds the [MediaItem] from [currentStreamUrl] plus whatever text subtitle is currently
     * selected, and re-prepares at [startPositionMs]. Used both for the initial start and for a
     * subtitle-only switch (selectSubtitleTrack) - a subtitle sideload attaches at MediaItem
     * creation time in ExoPlayer, there's no "just swap this one track" API, but re-preparing the
     * existing player instance (rather than tearing it down) is still cheap and needs no server
     * round trip, unlike switching audio mid-transcode (see selectAudioTrack).
     */
    private fun setMediaItemAndPrepare(startPositionMs: Long) {
        val exoPlayer = player ?: return
        // No subtitle on the media item - see SideloadedSubtitles for why.
        exoPlayer.setMediaItem(MediaItem.fromUri(currentStreamUrl), startPositionMs)
        exoPlayer.prepare()
    }

    /** Where to get subtitle stream [index], or null if it has no external delivery URL (see DeviceProfileFactory). */
    private fun subtitleSourceFor(index: Int?): SideloadedSubtitles.Source? {
        val resolvedApi = api ?: return null
        val resolvedItemId = itemId ?: return null
        val stream = index?.let { i -> mediaStreams.firstOrNull { it.type == MediaStreamType.SUBTITLE && it.index == i } }
        val deliveryUrl = stream?.deliveryUrl ?: return null
        return SideloadedSubtitles.Source(
            key = SideloadedSubtitles.key(resolvedItemId.toString(), stream.index),
            url = resolveJellyfinUrl(resolvedApi, deliveryUrl),
            headers = mapOf("Authorization" to authHeader),
            mimeType = subtitleMimeType(stream, deliveryUrl),
        )
    }

    /** Fetches every other text subtitle in the background, so switching to one is instant. */
    private fun prefetchOtherSubtitles() {
        val others = mediaStreams
            .filter { it.type == MediaStreamType.SUBTITLE && it.isTextSubtitleStream && it.index != currentSubtitleStreamIndex }
            .sortedBy { it.index }
            .mapNotNull { subtitleSourceFor(it.index) }
        SideloadedSubtitles.prefetch(others)
    }

    /**
     * Shows the subtitle in [currentSubtitleStreamIndex] (or none), without touching the video:
     * it's downloaded in the background while playback carries on, then drawn by position.
     */
    private fun applySubtitles() {
        val generation = ++subtitleGeneration
        activeSubtitles = null
        uiHandler.removeCallbacks(subtitleRunnable)
        shownCues = emptyList()
        subtitleView.setCues(emptyList())
        val source = subtitleSourceFor(currentSubtitleStreamIndex) ?: return
        fun show(track: SideloadedSubtitles.Track) {
            activeSubtitles = track
            uiHandler.post(subtitleRunnable)
        }
        SideloadedSubtitles.cached(source.key)?.let { return show(it) }
        Toast.makeText(this, R.string.playback_subtitles_loading, Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val started = SystemClock.uptimeMillis()
            runCatching { SideloadedSubtitles.load(source) }
                .onSuccess { track ->
                    Log.i(TAG, "Subtitles loaded in ${SystemClock.uptimeMillis() - started}ms")
                    if (generation == subtitleGeneration) show(track)
                }
                .onFailure {
                    Log.e(TAG, "Subtitle load failed (${source.key})", it)
                    if (generation == subtitleGeneration) {
                        Toast.makeText(this@PlaybackActivity, R.string.playback_subtitles_failed, Toast.LENGTH_SHORT).show()
                    }
                }
        }
    }

    /**
     * The format ExoPlayer should parse a sideloaded subtitle as. Taken from the delivery URL's
     * extension, which is what the server actually sends, then from the codec as a fallback.
     */
    private fun subtitleMimeType(stream: MediaStream, deliveryUrl: String): String {
        val extension = deliveryUrl.substringBefore('?').substringAfterLast('.', "").lowercase()
        val format = extension.ifEmpty { stream.codec.orEmpty().lowercase() }
        return when (format) {
            "srt", "subrip" -> MimeTypes.APPLICATION_SUBRIP
            "ass", "ssa" -> MimeTypes.TEXT_SSA
            else -> MimeTypes.TEXT_VTT
        }
    }

    private fun trackLabel(stream: MediaStream): String =
        stream.displayTitle
            ?: listOfNotNull(stream.language, stream.codec).joinToString(" · ").takeIf { it.isNotBlank() }
            ?: "Track ${stream.index}"

    /**
     * A small anchored popup listing the audio tracks and the text subtitle tracks together, so
     * either button opens the same list. The current selection is marked with a check.
     */
    private fun showTrackPopup() {
        val audioStreams = mediaStreams.filter { it.type == MediaStreamType.AUDIO }.sortedBy { it.index }
        val subtitleStreams = mediaStreams.filter { it.type == MediaStreamType.SUBTITLE && it.isTextSubtitleStream }.sortedBy { it.index }
        val content = layoutInflater.inflate(R.layout.popup_track_picker, null)
        val audioList = content.findViewById<LinearLayout>(R.id.track_audio_list)
        val subtitleList = content.findViewById<LinearLayout>(R.id.track_subtitle_list)
        val popup = PopupWindow(content, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            isOutsideTouchable = true
        }

        var firstSelected: View? = null
        fun addRow(list: LinearLayout, label: String, selected: Boolean, onPick: () -> Unit) {
            val row = TextView(this).apply {
                text = if (selected) "✓  $label" else label
                // Track names come from the server: system font, like the rest of the metadata.
                typeface = Typeface.DEFAULT
                setTextColor(getColor(R.color.text_primary))
                textSize = 16f
                background = LiquidPillDrawable(this@PlaybackActivity)
                setPadding(dp(16), dp(12), dp(16), dp(12))
                isFocusable = true
                isClickable = true
                setOnClickListener {
                    popup.dismiss()
                    onPick()
                }
            }
            list.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(6)
            })
            if (selected && firstSelected == null) firstSelected = row
        }

        audioStreams.forEach { stream ->
            addRow(audioList, trackLabel(stream), stream.index == currentAudioStreamIndex) { selectAudioTrack(stream) }
        }
        addRow(subtitleList, getString(R.string.playback_subtitles_off), currentSubtitleStreamIndex == null) { selectSubtitleTrack(null) }
        subtitleStreams.forEach { stream ->
            addRow(subtitleList, trackLabel(stream), stream.index == currentSubtitleStreamIndex) { selectSubtitleTrack(stream) }
        }

        popup.showAtLocation(btnSubtitleTrack.rootView, Gravity.BOTTOM or Gravity.END, dp(56), dp(140))
        (firstSelected ?: audioList.getChildAt(0) ?: subtitleList.getChildAt(0))?.requestFocus()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun selectSubtitleTrack(stream: MediaStream?) {
        val exoPlayer = player ?: return
        currentSubtitleStreamIndex = stream?.index
        applySubtitles()
    }

    /**
     * Direct play sends the whole file through, so every audio track ExoPlayer parsed out of the
     * container is already available locally - a plain track-selection override switches it with
     * no server involvement. Direct stream and transcode, though, only ever contain the one audio
     * track Jellyfin was told to build the stream with (a remux still only copies a single audio
     * track, same as a real transcode) - the other tracks were never sent to the client at all, so
     * switching means asking the server for a new stream with the chosen index, which needs a
     * restart either way.
     */
    private fun selectAudioTrack(stream: MediaStream) {
        val exoPlayer = player ?: return
        if (currentMode != PlaybackMode.DIRECT_PLAY) {
            restartWithAudioTrack(stream.index)
            return
        }
        val audioStreamsInOrder = mediaStreams.filter { it.type == MediaStreamType.AUDIO }.sortedBy { it.index }
        val position = audioStreamsInOrder.indexOf(stream)
        val group = exoPlayer.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.getOrNull(position)?.mediaTrackGroup ?: return
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(group, 0))
            .build()
        currentAudioStreamIndex = stream.index
    }

    private fun restartWithAudioTrack(audioStreamIndex: Int) {
        val resolvedApi = api ?: return
        val repo = repository ?: return
        val resolvedItemId = itemId ?: return
        val resolvedUserId = userId ?: return
        val exoPlayer = player ?: return
        val resumePositionMs = exoPlayer.currentPosition
        val previousMediaSourceId = currentMediaSourceId
        val previousPlaySessionId = currentPlaySessionId
        lifecycleScope.launch {
            val playbackInfo = runCatching {
                repo.getPlaybackInfo(resolvedUserId, resolvedItemId, audioStreamIndex = audioStreamIndex, mediaSourceId = currentMediaSourceId)
            }.onFailure { Log.e(TAG, "getPlaybackInfo failed during audio track switch", it) }.getOrNull()
            val selection = playbackInfo?.let { PlaybackDecisionMaker(resolvedApi).decide(resolvedItemId, it) }
            if (selection == null) {
                // A failed track switch shouldn't cost the user the whole movie - finishWithError()
                // (used for a failed *initial* load, where there's nothing to lose) would exit
                // playback entirely over what might just be a transient network hiccup. The
                // current stream is untouched, so leave it playing and only report the failure.
                Toast.makeText(this@PlaybackActivity, R.string.playback_error, Toast.LENGTH_SHORT).show()
                return@launch
            }
            // A getPlaybackInfo call mints a new playSessionId - as far as the server's concerned,
            // this is a distinct playback session from the one before it, so it needs its own
            // start/stop pair rather than pretending the old session just kept going.
            reportPlaybackStopped(previousMediaSourceId, previousPlaySessionId, resumePositionMs * 10_000L)
            applySelection(selection)
            currentAudioStreamIndex = audioStreamIndex
            setMediaItemAndPrepare(resumePositionMs)
            reportPlaybackStart(resumePositionMs * 10_000L)
        }
    }

    /**
     * A single press skips [SEEK_INCREMENT_TIERS_MS]'s first tier (10s). Pressing the *same*
     * button again within [SEEK_STREAK_TIMEOUT_MS] advances to the next tier instead of repeating
     * the first - so pressing forward twice in quick succession lands at a 30s total skip (10s +
     * 20s), and three quick presses at 60s (10s + 20s + 30s), matching how a physical remote's
     * repeated clicks are meant to accelerate a skip rather than crawl forward 10s at a time.
     * Switching direction, or pausing longer than the window, drops back to the base 10s tier -
     * so correcting an overshoot with the other button is always a small nudge, never another
     * big jump.
     */
    private fun handleSeekPress(direction: Int) {
        val now = SystemClock.uptimeMillis()
        seekStreakIndex = if (direction == seekStreakDirection && now - lastSeekPressUptimeMs <= SEEK_STREAK_TIMEOUT_MS) {
            (seekStreakIndex + 1).coerceAtMost(SEEK_INCREMENT_TIERS_MS.lastIndex)
        } else {
            0
        }
        seekStreakDirection = direction
        lastSeekPressUptimeMs = now
        seekBy(direction * SEEK_INCREMENT_TIERS_MS[seekStreakIndex])
    }

    private fun seekBy(deltaMs: Long) {
        val exoPlayer = player ?: return
        val duration = exoPlayer.duration.coerceAtLeast(0L)
        exoPlayer.seekTo((exoPlayer.currentPosition + deltaMs).coerceIn(0L, duration))
        updateProgress()
    }

    private fun togglePlayPause() {
        val exoPlayer = player ?: return
        exoPlayer.playWhenReady = !exoPlayer.playWhenReady
    }

    private fun skipIntro() {
        val segment = introSegment ?: return
        player?.seekTo(segment.endMs)
        hideSkipIntro()
        updateProgress()
    }

    private fun skipRecap() {
        val segment = recapSegment ?: return
        player?.seekTo(segment.endMs)
        hideSkipRecap()
        updateProgress()
    }

    /**
     * Starts the next episode (if one was found) in a fresh instance of this same screen. Guarded
     * against firing twice - the manual buttons and the auto-advance-on-end listener could
     * otherwise both fire for the same transition (e.g. pressing "Play Now" right as playback
     * reaches its natural end), which would stack two next-episode screens instead of one.
     */
    private fun playNextEpisodeIfAvailable() {
        if (nextEpisodeStarted) return
        val next = nextEpisode ?: return
        nextEpisodeStarted = true
        startActivity(
            Intent(this, PlaybackActivity::class.java)
                .putExtra(EXTRA_ITEM_ID, next.id.toString())
                .putExtra(EXTRA_ITEM_NAME, next.name),
        )
        fadeToNextScreen()
        finish()
    }

    private fun updateProgress() {
        val exoPlayer = player ?: return
        val duration = exoPlayer.duration
        val position = exoPlayer.currentPosition
        if (duration <= 0) return

        positionLabel.text = formatTime(position)
        durationLabel.text = formatTime(duration)

        progressBar.setProgress(
            position.toFloat() / duration.toFloat(),
            exoPlayer.bufferedPosition.toFloat() / duration.toFloat(),
        )

        updateSkipIntroVisibility(position)
        updateSkipRecapVisibility(position)
        updateUpNextVisibility(position, duration)
    }

    private fun updateSkipIntroVisibility(positionMs: Long) {
        val segment = introSegment ?: return hideSkipIntro()
        val startMs = segment.startMs
        val endMs = segment.endMs
        when (AppSettings.skipIntro) {
            AppSettings.SkipMode.OFF -> return hideSkipIntro()
            AppSettings.SkipMode.AUTOMATIC -> {
                // Once per episode, so seeking back into the intro on purpose lets it play.
                if (!autoSkippedIntro && positionMs in startMs until endMs - AUTO_SKIP_MARGIN_MS) {
                    autoSkippedIntro = true
                    player?.seekTo(endMs)
                    Toast.makeText(this, R.string.skip_intro_auto_done, Toast.LENGTH_SHORT).show()
                }
                return hideSkipIntro()
            }
            AppSettings.SkipMode.BUTTON -> Unit
        }
        if (positionMs in startMs until endMs) {
            if (btnSkipIntro.visibility != View.VISIBLE) {
                btnSkipIntro.visibility = View.VISIBLE
                if (!episodesOpen) btnSkipIntro.requestFocus()
            }
        } else {
            hideSkipIntro()
        }
    }

    private fun hideSkipIntro() {
        btnSkipIntro.visibility = View.GONE
    }

    private fun updateSkipRecapVisibility(positionMs: Long) {
        val segment = recapSegment ?: return hideSkipRecap()
        val startMs = segment.startMs
        val endMs = segment.endMs
        when (AppSettings.skipIntro) {
            AppSettings.SkipMode.OFF -> return hideSkipRecap()
            AppSettings.SkipMode.AUTOMATIC -> {
                if (!autoSkippedRecap && positionMs in startMs until endMs - AUTO_SKIP_MARGIN_MS) {
                    autoSkippedRecap = true
                    player?.seekTo(endMs)
                    Toast.makeText(this, R.string.skip_recap_auto_done, Toast.LENGTH_SHORT).show()
                }
                return hideSkipRecap()
            }
            AppSettings.SkipMode.BUTTON -> Unit
        }
        if (positionMs in startMs until endMs) {
            if (btnSkipRecap.visibility != View.VISIBLE) {
                btnSkipRecap.visibility = View.VISIBLE
                if (!episodesOpen) btnSkipRecap.requestFocus()
            }
        } else {
            hideSkipRecap()
        }
    }

    private fun hideSkipRecap() {
        btnSkipRecap.visibility = View.GONE
    }

    /**
     * Shows the Up Next prompt with the Settings page's countdown (10 s by default), then starts the
     * next episode. It appears when the credits start - the tagged OUTRO segment (server or Intro
     * Skipper), or, with none, that many seconds before the end of the file. The countdown
     * follows the playback position, so pausing pauses it. The STATE_ENDED listener (see
     * onPlaybackStateChanged) stays as a fallback for files shorter than the window.
     */
    private fun updateUpNextVisibility(positionMs: Long, durationMs: Long) {
        val next = nextEpisode ?: return
        // From the Settings page: how long to count down, or 0 to never start it automatically.
        val countdownMs = AppSettings.nextEpisodeCountdownSeconds * 1000L
        val endMs = outroSegment?.endMs?.coerceAtMost(durationMs) ?: durationMs
        val windowMs = if (countdownMs > 0) countdownMs else MANUAL_UP_NEXT_WINDOW_MS
        val triggerAtMs = outroSegment?.startMs ?: (durationMs - windowMs)
        val autoPlayAtMs = if (countdownMs > 0) (triggerAtMs + countdownMs).coerceAtMost(endMs) else Long.MAX_VALUE

        if (positionMs >= triggerAtMs && positionMs < autoPlayAtMs) {
            if (upNextOverlay.visibility != View.VISIBLE) {
                upNextTitle.text = getString(R.string.playback_up_next_format, next.name)
                upNextOverlay.visibility = View.VISIBLE
                if (!episodesOpen) btnUpNextPlay.requestFocus()
            }
            if (countdownMs > 0) {
                val secondsLeft = ((autoPlayAtMs - positionMs + 999) / 1000L)
                upNextCountdown.text = getString(R.string.playback_up_next_countdown_format, secondsLeft)
                upNextCountdown.visibility = View.VISIBLE
            } else {
                upNextCountdown.visibility = View.GONE
            }
        } else {
            upNextOverlay.visibility = View.GONE
            if (positionMs >= autoPlayAtMs) playNextEpisodeIfAvailable()
        }
    }

    /**
     * A segment built from the item's own chapter markers: from the matching chapter's start to
     * the next chapter's start, or to the end of the file if it's the last chapter. Null if no
     * chapter matches, or the file has no chapters at all.
     */
    private fun chapterSegment(item: BaseItemDto, pattern: Regex): Segment? {
        val chapters = item.chapters.orEmpty().sortedBy { it.startPositionTicks }
        val index = chapters.indexOfFirst { chapter -> chapter.name?.let { pattern.containsMatchIn(it) } == true }
        if (index == -1) return null
        val startMs = chapters[index].startPositionTicks / 10_000L
        val endTicks = chapters.getOrNull(index + 1)?.startPositionTicks ?: item.runTimeTicks ?: return null
        return Segment(startMs, endTicks / 10_000L).takeIf { it.endMs > it.startMs }
    }

    private fun formatTime(ms: Long): String {
        val totalSeconds = ms / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format(Locale.getDefault(), "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.getDefault(), "%d:%02d", minutes, seconds)
        }
    }

    /** Paused: keep the overlay up and show the info panel. Playing: hide the panel and resume auto-hide. */
    private fun updatePauseInfo(playing: Boolean) {
        pauseInfo.visibility = if (playing) View.GONE else View.VISIBLE
        if (playing) {
            showControls()
        } else if (playerReady) {
            controls.visibility = View.VISIBLE
            uiHandler.removeCallbacks(hideControlsRunnable)
        }
    }

    /**
     * Swaps the plain title text for the title's logo artwork once it has loaded. If the image fails,
     * the text stays as it was.
     */
    private fun showTitleLogo(url: String) {
        Glide.with(this)
            .load(url)
            // The logo view stays GONE until the image arrives, and a GONE view is never measured, so
            // Glide would wait forever for a size. Loading at the image's own size avoids that; the
            // view's maxWidth/maxHeight still scale it down on screen.
            .override(Target.SIZE_ORIGINAL)
            .listener(object : RequestListener<Drawable> {
                override fun onLoadFailed(
                    e: GlideException?,
                    model: Any?,
                    target: Target<Drawable>,
                    isFirstResource: Boolean,
                ): Boolean = false

                override fun onResourceReady(
                    resource: Drawable,
                    model: Any,
                    target: Target<Drawable>?,
                    dataSource: DataSource,
                    isFirstResource: Boolean,
                ): Boolean {
                    titleLogo.visibility = View.VISIBLE
                    titleText.visibility = View.GONE
                    return false
                }
            })
            .into(titleLogo)
    }

    /** Fills any field the episode itself lacks from its parent series. */
    private fun BaseItemDto.withSeriesFallbacks(series: BaseItemDto?): BaseItemDto {
        if (series == null) return this
        return copy(
            productionYear = productionYear ?: series.productionYear,
            officialRating = officialRating?.takeIf { it.isNotBlank() } ?: series.officialRating,
            communityRating = communityRating ?: series.communityRating,
            genres = genres?.takeIf { it.isNotEmpty() } ?: series.genres,
            overview = overview?.takeIf { it.isNotBlank() } ?: series.overview,
            people = people?.takeIf { it.isNotEmpty() } ?: series.people,
        )
    }

    /** Fills the paused info panel from the full item. Quality/audio badges are deliberately left out. */
    private fun bindPauseInfo(item: BaseItemDto) {
        val meta = listOfNotNull(
            item.productionYear?.toString(),
            formatRuntimeTicks(item.runTimeTicks),
            item.officialRating?.takeIf { it.isNotBlank() },
            item.communityRating?.let { String.format(Locale.getDefault(), "★ %.1f", it) },
            item.genres?.take(3)?.takeIf { it.isNotEmpty() }?.joinToString(", "),
        ).joinToString("  ·  ")
        // The metadata line lives under the title only - the paused panel doesn't repeat it.
        subtitleText.text = meta

        val overview = item.overview.orEmpty()
        infoOverview.text = overview
        infoOverview.visibility = if (overview.isBlank()) View.GONE else View.VISIBLE

        val cast = item.people?.filter { it.type == PersonKind.ACTOR }?.take(6)?.mapNotNull { it.name }.orEmpty()
        infoCast.text = if (cast.isEmpty()) "" else getString(R.string.details_starring_format, cast.joinToString(", "))
        infoCast.visibility = if (cast.isEmpty()) View.GONE else View.VISIBLE
    }

    /** The stream is ready to show: drop the loading spinner and bring the overlay up. */
    private fun onFirstReady() {
        playerReady = true
        loadingSpinner.visibility = View.GONE
        showControls()
        btnPlayPause.requestFocus()
    }

    /**
     * At the end of a film, or of a show's last episode, offers to delete it from the server - if
     * that's switched on in Settings. For the last episode it offers the whole show. Keep is the
     * default, so nothing goes unless Delete is pressed.
     */
    private fun offerDeleteAfterWatching() {
        if (deleteOfferShown || !AppSettings.offerDeleteAfterWatching) return
        val item = currentItem ?: return
        val repo = repository ?: return
        val isEpisode = item.type == BaseItemKind.EPISODE
        val targetId = if (isEpisode) item.seriesId ?: return else item.id
        val targetName = if (isEpisode) item.seriesName ?: item.name else item.name
        val message = getString(if (isEpisode) R.string.delete_message_series else R.string.delete_message_movie)
        deleteOfferShown = true
        val dialog = android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(getString(R.string.delete_after_title))
            .setMessage("${targetName.orEmpty()}\n\n$message")
            .setNegativeButton(R.string.delete_keep) { _, _ -> finish() }
            .setPositiveButton(R.string.delete_confirm) { _, _ ->
                val appContext = applicationContext
                lifecycleScope.launch {
                    runCatching { repo.deleteItem(targetId) }
                        .onSuccess { Toast.makeText(appContext, appContext.getString(R.string.delete_done, targetName.orEmpty()), Toast.LENGTH_SHORT).show() }
                        .onFailure {
                            Log.e(TAG, "delete after watching failed for $targetId", it)
                            Toast.makeText(appContext, deleteFailureMessage(appContext, it), Toast.LENGTH_LONG).show()
                        }
                    finish()
                }
            }
            .setOnCancelListener { finish() }
            .create()
        // Start on Keep.
        dialog.setOnShowListener { dialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE)?.requestFocus() }
        dialog.show()
    }

    /** Opens the Episodes panel over the video, which keeps playing underneath. */
    private fun openEpisodes() {
        val item = currentItem ?: return
        val repo = repository ?: return
        val user = userId ?: return
        uiHandler.removeCallbacks(hideControlsRunnable)
        controls.visibility = View.GONE
        val panel = EpisodesPanel(
            activity = this,
            root = findViewById(android.R.id.content),
            repository = repo,
            userId = user,
            current = item,
            onPick = ::playEpisode,
            onClosed = {
                showControls()
                btnEpisodes.requestFocus()
            },
        )
        episodesPanel = panel
        panel.open()
    }

    /** Starts [episode] from the Episodes panel - asking Resume or Start over if it was part-watched. */
    private fun playEpisode(episode: BaseItemDto) {
        if (nextEpisodeStarted) return
        val resumeTicks = episode.resumeTicks()
        if (resumeTicks <= 0L) {
            startEpisode(episode, 0L)
            return
        }
        val dialog = android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(episode.name.orEmpty())
            .setItems(
                arrayOf(
                    getString(R.string.resume_from_format, formatResumeTime(resumeTicks)),
                    getString(R.string.start_over),
                ),
            ) { _, which -> startEpisode(episode, if (which == 0) resumeTicks else 0L) }
            .create()
        dialog.show()
    }

    private fun startEpisode(episode: BaseItemDto, resumeTicks: Long) {
        if (nextEpisodeStarted) return
        nextEpisodeStarted = true
        startActivity(
            Intent(this, PlaybackActivity::class.java)
                .putExtra(EXTRA_ITEM_ID, episode.id.toString())
                .putExtra(EXTRA_ITEM_NAME, episode.name)
                .putExtra(EXTRA_START_POSITION_TICKS, resumeTicks),
        )
        fadeToNextScreen()
        finish()
    }

    private fun showControls() {
        if (!playerReady) return
        controls.visibility = View.VISIBLE
        uiHandler.removeCallbacks(hideControlsRunnable)
        uiHandler.postDelayed(hideControlsRunnable, HIDE_DELAY_MS)
    }

    /**
     * Any remote input should keep the controls up and reset the auto-hide timer - but the press
     * that wakes a hidden overlay only reveals it rather than also acting (e.g. pressing center to
     * unhide shouldn't also toggle play/pause the instant the button appears under it). Back is
     * exempted entirely so it always exits playback immediately, never just dismisses the overlay.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // While the Episodes panel is up, the remote drives the panel; Back closes it.
        if (episodesOpen) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_UP) episodesPanel?.close()
                return true
            }
            return super.dispatchKeyEvent(event)
        }
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode != KeyEvent.KEYCODE_BACK) {
            val wasHidden = controls.visibility != View.VISIBLE
            showControls()
            if (wasHidden) {
                btnPlayPause.requestFocus()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    /**
     * [reason] is always logged - every call site used to finish silently with no record at all of
     * *why* playback ended, which made a real on-device failure impossible to diagnose after the
     * fact (logcat's ring buffer and dropbox both turned out to have already lost it by the time
     * anyone went looking - see CrashLogger for the same lesson applied to uncaught exceptions).
     */
    private fun finishWithError(reason: String) {
        Log.e(TAG, "finishWithError: $reason")
        Toast.makeText(this, R.string.playback_error, Toast.LENGTH_LONG).show()
        finish()
    }

    /**
     * The OS calls this as a warning before it kills a process for memory pressure - unlike an
     * exception, that kind of kill isn't a crash: it doesn't show a toast, doesn't hit
     * CrashLogger's uncaught-exception handler, and doesn't appear in dropbox or a crash-only log
     * buffer, so from the outside it looks like total silence (a movie that "just quit" with no
     * error, mid-playback, no crash record anywhere). Logging this - persistently, not just to
     * logcat - is the only way to tell that apart from every other kind of silent failure.
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val levelName = when (level) {
            TRIM_MEMORY_RUNNING_MODERATE -> "RUNNING_MODERATE"
            TRIM_MEMORY_RUNNING_LOW -> "RUNNING_LOW"
            TRIM_MEMORY_RUNNING_CRITICAL -> "RUNNING_CRITICAL"
            TRIM_MEMORY_UI_HIDDEN -> "UI_HIDDEN"
            TRIM_MEMORY_BACKGROUND -> "BACKGROUND"
            TRIM_MEMORY_MODERATE -> "MODERATE"
            TRIM_MEMORY_COMPLETE -> "COMPLETE"
            else -> level.toString()
        }
        val message = "PlaybackActivity.onTrimMemory($levelName) itemId=$itemId mode=$currentMode position=${player?.currentPosition}ms"
        Log.w(TAG, message)
        CrashLogger.logEvent(this, message)
        // Give memory back before the system has to kill something: drop every parsed subtitle
        // track except the one on screen, and Glide's in-memory images (Home's posters, which
        // aren't visible during playback and reload from its disk cache).
        if (level >= TRIM_MEMORY_RUNNING_LOW && level < TRIM_MEMORY_UI_HIDDEN) {
            val keep = subtitleSourceFor(currentSubtitleStreamIndex)?.key
            SideloadedSubtitles.trimTo(keep)
            Glide.get(this).clearMemory()
        }
    }

    override fun onStop() {
        super.onStop()
        val finalPositionMs = player?.currentPosition ?: 0L
        Log.i(TAG, "onStop isFinishing=$isFinishing position=${finalPositionMs}ms")
        playbackDiagnostics?.summary()
        playbackDiagnostics = null
        reportPlaybackStopped(currentMediaSourceId, currentPlaySessionId, finalPositionMs * 10_000L)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        uiHandler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
    }

    companion object {
        const val EXTRA_ITEM_ID = "extra_item_id"
        const val EXTRA_ITEM_NAME = "extra_item_name"
        /** Where to start playback from, in Jellyfin's 100-ns ticks - 0 (the default) starts from the beginning. */
        const val EXTRA_START_POSITION_TICKS = "extra_start_position_ticks"

        private const val TAG = "PlaybackActivity"
        private const val HIDE_DELAY_MS = 4000L
        private const val PROGRESS_UPDATE_MS = 500L
        private const val SUBTITLE_FETCH_TIMEOUT_MS = 120_000
        private const val SUBTITLE_TICK_MS = 100L
        private const val BUFFER_MIN_MS = 15_000
        private const val BUFFER_MAX_MS = 40_000
        private const val BUFFER_FOR_PLAYBACK_MS = 2_500
        private const val BUFFER_AFTER_REBUFFER_MS = 5_000
        private const val BUFFER_TARGET_BYTES = 48 * 1024 * 1024
        private const val SUBTITLE_BACKGROUND = Color.TRANSPARENT

        // Chapter names are free text from whoever made the file, so these match loosely. "Opening
        // Credits" counts as an intro, not an outro, which is why the outro pattern excludes it.
        private val INTRO_CHAPTER = Regex("(?i)(intro|opening|theme|title sequence)")
        private val RECAP_CHAPTER = Regex("(?i)(recap|previously)")
        private val OUTRO_CHAPTER = Regex("(?i)^(?!.*opening)(?=.*(credit|outro|ending|closing))")
        // How often the server hears about this session's position - separate from the 500ms UI
        // progress tick above, which is purely local and far too chatty to also send over the
        // network on every one of its firings.
        private const val PROGRESS_REPORT_INTERVAL_MS = 10_000L
        // Per-press deltas, not cumulative totals - tier 0 alone skips 10s; landing on tier 1 after
        // a second quick press means the two presses together skipped 10s + 20s = 30s, and tier 2
        // after a third means 10s + 20s + 30s = 60s. Any further quick press stays on tier 2,
        // adding another 30s each time rather than escalating indefinitely.
        private val SEEK_INCREMENT_TIERS_MS = longArrayOf(10_000L, 20_000L, 30_000L)
        private const val SEEK_STREAK_TIMEOUT_MS = 1500L
        private const val MANUAL_UP_NEXT_WINDOW_MS = 15_000L
        private const val AUTO_SKIP_MARGIN_MS = 1_500L
    }
}
