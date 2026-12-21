package io.github.rt993.firetvjellyfin.data

import io.github.rt993.firetvjellyfin.data.local.CachedItem
import io.github.rt993.firetvjellyfin.data.local.CachedUserView
import io.github.rt993.firetvjellyfin.data.local.JellyfinDao
import io.github.rt993.firetvjellyfin.ui.playback.SideloadedSubtitles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jellyfin.sdk.api.client.ApiClient
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import org.jellyfin.sdk.api.client.extensions.authenticateUserByName
import org.jellyfin.sdk.api.client.extensions.authenticateWithQuickConnect
import org.jellyfin.sdk.api.client.extensions.imageApi
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.mediaInfoApi
import org.jellyfin.sdk.api.client.extensions.mediaSegmentsApi
import org.jellyfin.sdk.api.client.extensions.playStateApi
import org.jellyfin.sdk.api.client.extensions.quickConnectApi
import org.jellyfin.sdk.api.client.extensions.systemApi
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.api.client.extensions.userApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.api.client.extensions.userViewsApi
import org.jellyfin.sdk.model.UUID
import org.jellyfin.sdk.model.api.AuthenticationResult
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.MediaSegmentDto
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.PlaybackInfoDto
import org.jellyfin.sdk.model.api.PlaybackInfoResponse
import org.jellyfin.sdk.model.api.PlaybackOrder
import org.jellyfin.sdk.model.api.PlaybackProgressInfo
import org.jellyfin.sdk.model.api.PlaybackStartInfo
import org.jellyfin.sdk.model.api.PlaybackStopInfo
import org.jellyfin.sdk.model.api.QuickConnectResult
import org.jellyfin.sdk.model.api.RepeatMode
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.request.GetEpisodesRequest
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.jellyfin.sdk.model.api.request.GetNextUpRequest
import org.jellyfin.sdk.model.api.request.GetResumeItemsRequest
import org.jellyfin.sdk.model.api.request.GetSeasonsRequest
import io.github.rt993.firetvjellyfin.playback.buildDeviceProfile

/** A segment from the Intro Skipper plugin's own API, in milliseconds. */
data class PluginSegment(val startMs: Long, val endMs: Long)

// How long a cached list/item is trusted before re-asking the server - a real network fetch still
// happens at least once every 30 minutes per key, it's just skipped for repeat visits inside that
// window (Home -> a library -> back -> another library -> back again, all well under 30 minutes of
// normal browsing).
private const val CACHE_TTL_MILLIS = 30 * 60 * 1000L

/**
 * Thin, app-specific wrapper around the raw jellyfin-sdk-kotlin [ApiClient] calls this app needs.
 * Keeps call sites (fragments/activities) free of SDK request/response plumbing.
 *
 * One instance is shared for the whole signed-in session (see [io.github.rt993.firetvjellyfin
 * .data.JellyfinClientHolder.repository]) rather than a fresh one per screen, specifically so the
 * small in-memory caches below ([userViewsCache], [itemsCache], etc.) actually persist across
 * navigation instead of being thrown away and rebuilt empty every time a screen is opened.
 *
 * What's deliberately NOT cached: [getResumeItems] ("Pick up where you left off") and playback
 * info - both reflect state (watch position, what's next) that changes the moment you actually
 * watch something, where a stale answer would be actively misleading rather than just slightly
 * out of date.
 */
class JellyfinRepository(
    private val api: ApiClient,
    private val dao: JellyfinDao
) {

    private val userViewsCache = TtlCache<UUID, List<BaseItemDto>>(CACHE_TTL_MILLIS)
    private val itemsCache = TtlCache<Pair<UUID, Int>, List<BaseItemDto>>(CACHE_TTL_MILLIS)
    private val recentlyAddedCache = TtlCache<Int, List<BaseItemDto>>(CACHE_TTL_MILLIS)
    private val itemCache = TtlCache<UUID, BaseItemDto>(CACHE_TTL_MILLIS)
    private val seasonsCache = TtlCache<UUID, List<BaseItemDto>>(CACHE_TTL_MILLIS)
    private val episodesCache = TtlCache<Pair<UUID, UUID>, List<BaseItemDto>>(CACHE_TTL_MILLIS)

    suspend fun loginWithPassword(username: String, password: String): AuthenticationResult {
        val response = api.userApi.authenticateUserByName(username = username, password = password)
        return response.content
    }

    suspend fun initiateQuickConnect(): QuickConnectResult =
        api.quickConnectApi.initiateQuickConnect().content

    suspend fun getQuickConnectState(secret: String): QuickConnectResult =
        api.quickConnectApi.getQuickConnectState(secret).content

    suspend fun completeQuickConnectLogin(secret: String): AuthenticationResult =
        api.userApi.authenticateWithQuickConnect(secret = secret).content

    /** The server's own display name (e.g. "Rick's Jellyfin"), for the saved-servers list. Doesn't require auth. */
    suspend fun getPublicServerName(): String? =
        runCatching { api.systemApi.getPublicSystemInfo().content.serverName }.getOrNull()

    /**
     * Kicks off the same full library scan as the server dashboard's own "Scan All Libraries" -
     * this just asks the server to start one, it doesn't wait for it to finish or report progress
     * back (Jellyfin's own admin UI is still the place to watch that), so the newly found/updated
     * items simply show up once the server's done, no different from adding them any other way.
     */
    suspend fun refreshLibrary() {
        api.libraryApi.refreshLibrary()
    }

    /** The libraries (Movies, Shows, Music, …) visible to the signed-in user. */
    suspend fun getUserViews(userId: UUID): List<BaseItemDto> {
        userViewsCache.get(userId)?.let { return it }

        val result = api.userViewsApi.getUserViews(userId = userId).content.items.orEmpty()
        userViewsCache.put(userId, result)
        
        // Save to Room
        dao.insertUserViews(result.map { 
            CachedUserView(it.id.toString(), it.name ?: "Unknown") 
        })
        
        return result
    }

    /**
     * Items directly inside a library/folder, newest first. Not recursive: a Shows library's
     * direct children are series (not their episodes), and a Movies library's direct children
     * are movies - recursing would pull in every episode of every series instead of one card
     * per show. BOX_SET is included too, or a "Collections" library (Jellyfin's grouping of
     * related movies/shows into one entry) would filter out every single one of its own direct
     * children, showing up as an empty grid with nothing to open.
     */
    suspend fun getItems(userId: UUID, parentId: UUID, limit: Int = 50): List<BaseItemDto> {
        // Keyed on (parentId, limit), not just parentId - Home asks for 50 items per library for
        // its row previews, the library grid asks for up to 500 for the full browse view. Keying
        // on parentId alone would let whichever call happened first quietly cap the other one.
        val cacheKey = parentId to limit
        itemsCache.get(cacheKey)?.let { return it }
        val request = GetItemsRequest(
            userId = userId,
            parentId = parentId,
            includeItemTypes = listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES, BaseItemKind.BOX_SET),
            limit = limit,
        )
        val result = api.itemsApi.getItems(request).content.items.orEmpty()
        itemsCache.put(cacheKey, result)

        // Persist to Room
        dao.insertItems(result.map { 
            CachedItem(it.id.toString(), parentId.toString(), it.name ?: "Unknown", it.type.name, it.sortName) 
        })
        
        return result
    }

    /**
     * One page of a library, for the paged library grid. Starts at [startIndex] and returns up to
     * [limit] items, plus the library's total count so the grid knows when it has everything. Not
     * cached: the grid keeps the pages it has already loaded.
     */
    suspend fun getItemsPage(userId: UUID, parentId: UUID, startIndex: Int, limit: Int): Pair<List<BaseItemDto>, Int> {
        val request = GetItemsRequest(
            userId = userId,
            parentId = parentId,
            includeItemTypes = listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES, BaseItemKind.BOX_SET),
            startIndex = startIndex,
            limit = limit,
        )
        val response = api.itemsApi.getItems(request).content
        return response.items.orEmpty() to (response.totalRecordCount ?: 0)
    }

    /**
     * A single item with the fields the details screen needs. Jellyfin's /Items endpoint omits
     * overview, genres, cast, and media stream info by default (to keep list responses small)
     * unless explicitly requested via `fields` - without this, the details screen would silently
     * get an item with a name and not much else. MEDIA_STREAMS is what the technical badges
     * (resolution, Dolby Vision/HDR, Dolby Atmos/surround) are read from.
     */
    suspend fun getItem(userId: UUID, itemId: UUID): BaseItemDto? {
        itemCache.get(itemId)?.let { return it }
        val request = GetItemsRequest(
            userId = userId,
            ids = listOf(itemId),
            fields = listOf(ItemFields.OVERVIEW, ItemFields.GENRES, ItemFields.PEOPLE, ItemFields.MEDIA_STREAMS),
            enableUserData = true,
        )
        val result = api.itemsApi.getItems(request).content.items.orEmpty().firstOrNull()
        if (result != null) {
            itemCache.put(itemId, result)
            // Persist to Room
            dao.insertItems(listOf(
                CachedItem(result.id.toString(), result.parentId?.toString(), result.name ?: "Unknown", result.type.name, result.sortName)
            ))
        }
        return result
    }

    /**
     * Toggles the Watchlist-equivalent "favorite" flag Jellyfin itself tracks per user/item.
     * Invalidates the cached [getItem] entry for this item - otherwise reopening its details page
     * within the cache's TTL would show the favorite state from before this call.
     */
    suspend fun setFavorite(userId: UUID, itemId: UUID, isFavorite: Boolean): Boolean {
        val response = if (isFavorite) {
            api.userLibraryApi.markFavoriteItem(itemId = itemId, userId = userId)
        } else {
            api.userLibraryApi.unmarkFavoriteItem(itemId = itemId, userId = userId)
        }
        itemCache.invalidate(itemId)
        return response.content.isFavorite
    }

    /** The seasons of a series, in order. */
    suspend fun getSeasons(userId: UUID, seriesId: UUID): List<BaseItemDto> {
        seasonsCache.get(seriesId)?.let { return it }
        val request = GetSeasonsRequest(seriesId = seriesId, userId = userId)
        val result = api.tvShowsApi.getSeasons(request).content.items.orEmpty()
        seasonsCache.put(seriesId, result)
        return result
    }

    /** The episodes of one season, in order. */
    suspend fun getEpisodes(userId: UUID, seriesId: UUID, seasonId: UUID): List<BaseItemDto> {
        val cacheKey = seriesId to seasonId
        episodesCache.get(cacheKey)?.let { return it }
        val request = GetEpisodesRequest(
            seriesId = seriesId,
            userId = userId,
            seasonId = seasonId,
            fields = listOf(ItemFields.OVERVIEW),
            enableUserData = true,
        )
        val result = api.tvShowsApi.getEpisodes(request).content.items.orEmpty()
        episodesCache.put(cacheKey, result)
        return result
    }

    /**
     * The most recently added movies and series across the whole library, newest first, with the
     * overview/user-data (favorite state, resume position) the hero banner needs - the plain
     * per-library [getItems] above skips both to keep those responses small.
     */
    suspend fun getRecentlyAdded(userId: UUID, limit: Int = 20): List<BaseItemDto> {
        recentlyAddedCache.get(limit)?.let { return it }
        val request = GetItemsRequest(
            userId = userId,
            recursive = true,
            includeItemTypes = listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES),
            sortBy = listOf(ItemSortBy.DATE_CREATED),
            sortOrder = listOf(SortOrder.DESCENDING),
            // Just overview - the hero banner doesn't show genres. This is the one call gating
            // Home's first paint (see HomeScreen's initial LaunchedEffect), so keeping its response
            // as lean as the server can make it actually matters here.
            fields = listOf(ItemFields.OVERVIEW),
            enableUserData = true,
            limit = limit,
        )
        val result = api.itemsApi.getItems(request).content.items.orEmpty()
        recentlyAddedCache.put(limit, result)
        return result
    }

    /**
     * "Pick up where you left off": movies and episodes with an in-progress playback position for
     * this user, most recently played first (the server's own default ordering for this endpoint).
     */
    suspend fun getResumeItems(userId: UUID, limit: Int = 20): List<BaseItemDto> {
        val request = GetResumeItemsRequest(
            userId = userId,
            includeItemTypes = listOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE),
            fields = listOf(ItemFields.OVERVIEW),
            enableUserData = true,
            limit = limit,
        )
        return api.itemsApi.getResumeItems(request).content.items.orEmpty()
    }

    /**
     * The Intro/Recap/Outro segment for an item - null if the server has none tagged for that
     * type, which is expected unless it has a plugin (e.g. Intro Skipper) that actually detects
     * and tags them; this app only reads that data, it doesn't do any detection of its own.
     */
    suspend fun getIntroSegment(itemId: UUID): MediaSegmentDto? = getSegment(itemId, MediaSegmentType.INTRO)

    /** The "Previously on..." recap segment for an item, for the Skip Recap button. */
    suspend fun getRecapSegment(itemId: UUID): MediaSegmentDto? = getSegment(itemId, MediaSegmentType.RECAP)

    /**
     * The closing-credits segment for an item, used to know exactly when an episode's content
     * ends (and credits/the next episode's Up Next prompt should start) instead of guessing off
     * a fixed "last N seconds of the file" window.
     */
    suspend fun getOutroSegment(itemId: UUID): MediaSegmentDto? = getSegment(itemId, MediaSegmentType.OUTRO)

    /**
     * The Intro Skipper plugin's own segment data, as a fallback for servers where it doesn't
     * feed Jellyfin's Media Segments (older plugin versions, or the library's segment provider
     * not switched on). Keys are the plugin's names: "Introduction", "Credits", "Recap",
     * "Preview". Empty if the plugin isn't installed or has nothing for this episode.
     */
    suspend fun getIntroSkipperSegments(itemId: UUID): Map<String, PluginSegment> = withContext(Dispatchers.IO) {
        val base = api.baseUrl?.trimEnd('/') ?: return@withContext emptyMap()
        val token = api.accessToken ?: return@withContext emptyMap()
        val id = itemId.toString().replace("-", "")
        fun fetch(path: String): String? {
            val request = Request.Builder().url("$base$path").header("X-Emby-Token", token).build()
            return pluginHttp.newCall(request).execute().use { response ->
                if (response.isSuccessful) response.body?.string() else null
            }
        }
        fun parse(obj: JSONObject): PluginSegment? {
            if (obj.has("Valid") && !obj.optBoolean("Valid", true)) return null
            val start = obj.optDouble("IntroStart", obj.optDouble("Start", Double.NaN))
            val end = obj.optDouble("IntroEnd", obj.optDouble("End", Double.NaN))
            if (start.isNaN() || end.isNaN() || end <= start) return null
            return PluginSegment((start * 1000).toLong(), (end * 1000).toLong())
        }
        // Plugin 12.x: a list of {Type, Start, End} in seconds (admin accounts only).
        runCatching { fetch("/Episode/$id/Segments") }.getOrNull()?.let { body ->
            val list = runCatching { org.json.JSONArray(body) }.getOrNull() ?: return@let
            val result = LinkedHashMap<String, PluginSegment>()
            for (i in 0 until list.length()) {
                val obj = list.optJSONObject(i) ?: continue
                fun field(name: String) = obj.opt(name) ?: obj.opt(name.replaceFirstChar { it.lowercase() })
                if (field("Suppressed") == true) continue
                val type = field("Type")?.toString() ?: continue
                val start = (field("Start") as? Number)?.toDouble() ?: continue
                val end = (field("End") as? Number)?.toDouble() ?: continue
                if (end > start && type !in result) result[type] = PluginSegment((start * 1000).toLong(), (end * 1000).toLong())
            }
            if (result.isNotEmpty()) return@withContext result
        }
        // Plugin 1.10.x: every type at once.
        runCatching { fetch("/Episode/$id/IntroSkipperSegments") }.getOrNull()?.let { body ->
            val json = runCatching { JSONObject(body) }.getOrNull() ?: return@let
            val result = LinkedHashMap<String, PluginSegment>()
            for (key in json.keys()) {
                (json.opt(key) as? JSONObject)?.let(::parse)?.let { result[key] = it }
            }
            if (result.isNotEmpty()) return@withContext result
        }
        // Older plugin versions: the intro only.
        runCatching { fetch("/Episode/$id/IntroTimestamps") }.getOrNull()?.let { body ->
            runCatching { JSONObject(body) }.getOrNull()?.let(::parse)?.let { return@withContext mapOf("Introduction" to it) }
        }
        emptyMap()
    }

    /**
     * Deletes [itemId] from the server - for a film or episode its media file too, for a series
     * every season and episode and their files. Jellyfin only allows it if the user has "Allow
     * media deletion" on; otherwise this throws an InvalidStatusException (401/403). Clears the
     * caches that could still list it.
     */
    suspend fun deleteItem(itemId: UUID) {
        api.libraryApi.deleteItem(itemId)
        itemCache.invalidate(itemId)
        itemsCache.clear()
        recentlyAddedCache.clear()
        seasonsCache.clear()
        episodesCache.clear()
        DeletedItems.add(itemId)
    }

    /**
     * Starts downloading [item]'s text subtitles in the background (see SideloadedSubtitles), so
     * they're ready by the time it plays. The first request also makes Jellyfin extract every
     * embedded subtitle from the file in one pass, which is the slow part. Default track first.
     */
    suspend fun prefetchSubtitles(userId: UUID, item: BaseItemDto) {
        val withStreams = if (item.mediaStreams != null) item else getItem(userId, item.id) ?: return
        val base = api.baseUrl?.trimEnd('/') ?: return
        val token = api.accessToken ?: return
        val id = withStreams.id.toString().replace("-", "")
        val sourceId = withStreams.mediaSources?.firstOrNull()?.id ?: id
        val streams = withStreams.mediaStreams.orEmpty()
            .filter { it.type == org.jellyfin.sdk.model.api.MediaStreamType.SUBTITLE && it.isTextSubtitleStream }
            .sortedWith(compareByDescending<org.jellyfin.sdk.model.api.MediaStream> { it.isDefault }.thenByDescending { it.isForced }.thenBy { it.index })
        val sources = streams.map { stream ->
            val mime = SideloadedSubtitles.mimeTypeForCodec(stream.codec)
            SideloadedSubtitles.Source(
                key = SideloadedSubtitles.key(id, stream.index),
                url = "$base/Videos/$id/$sourceId/Subtitles/${stream.index}/0/Stream.${SideloadedSubtitles.extensionFor(mime)}",
                headers = mapOf("X-Emby-Token" to token),
                mimeType = mime,
            )
        }
        SideloadedSubtitles.prefetch(sources)
    }

    private val pluginHttp by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    private suspend fun getSegment(itemId: UUID, type: MediaSegmentType): MediaSegmentDto? {
        val request = api.mediaSegmentsApi.getItemSegments(
            itemId = itemId,
            includeSegmentTypes = listOf(type),
        )
        return request.content.items.orEmpty().firstOrNull()
    }

    /**
     * The episode that should play after [episode] for "Play Next" - the next episode in the same
     * season, or the first episode of the next season if [episode] was the season's last. Null if
     * there's no next episode (series finale) or [episode] is missing series/season linkage.
     */
    suspend fun getNextEpisode(userId: UUID, episode: BaseItemDto): BaseItemDto? {
        val seriesId = episode.seriesId ?: return null
        val seasonId = episode.seasonId ?: return null

        val seasonEpisodes = getEpisodes(userId, seriesId, seasonId).sortedBy { it.indexNumber ?: Int.MAX_VALUE }
        val currentIndex = seasonEpisodes.indexOfFirst { it.id == episode.id }
        if (currentIndex != -1 && currentIndex + 1 < seasonEpisodes.size) {
            return seasonEpisodes[currentIndex + 1]
        }

        // Last episode of the season - the next one (if any) is the first episode of the season after this one.
        val seasons = getSeasons(userId, seriesId).sortedBy { it.indexNumber ?: Int.MAX_VALUE }
        val seasonIndex = seasons.indexOfFirst { it.id == seasonId }
        if (seasonIndex == -1) return null
        for (i in seasonIndex + 1 until seasons.size) {
            val nextSeasonEpisodes = getEpisodes(userId, seriesId, seasons[i].id).sortedBy { it.indexNumber ?: Int.MAX_VALUE }
            if (nextSeasonEpisodes.isNotEmpty()) return nextSeasonEpisodes.first()
        }
        return null
    }

    /**
     * The episode Jellyfin itself considers "up next" for this series and user - the one they're
     * mid-way through if any, otherwise the next unwatched one (starting from S1E1 for a series
     * nobody's started). Used for the series' own Play/Resume action on the details screen.
     */
    suspend fun getNextUpEpisode(userId: UUID, seriesId: UUID): BaseItemDto? {
        val request = GetNextUpRequest(
            userId = userId,
            seriesId = seriesId,
            enableUserData = true,
            limit = 1,
        )
        return api.tvShowsApi.getNextUp(request).content.items.orEmpty().firstOrNull()
    }

    fun buildImageUrl(itemId: UUID, imageType: ImageType = ImageType.PRIMARY, maxWidth: Int = 440): String =
        api.imageApi.getItemImageUrl(itemId = itemId, imageType = imageType, maxWidth = maxWidth)

    /**
     * Asks the server which of an item's media sources can be direct-played on this device and
     * which need transcoding, based on the capabilities declared in [buildDeviceProfile].
     * See [io.github.rt993.firetvjellyfin.playback.PlaybackDecisionMaker] for how the result is used.
     *
     * [audioStreamIndex] only matters for a transcode: the output only ever carries the one audio
     * track the server was told to encode, so switching tracks mid-transcode means re-requesting
     * playback info with a different index here (see PlaybackActivity.selectAudioTrack) - it's
     * ignored for direct play, where every track in the file reaches the client either way and
     * ExoPlayer switches locally. [mediaSourceId] pins a re-request to the same media source
     * instead of letting the server pick again from scratch.
     *
     * [subtitleStreamIndex] defaults to -1 (Jellyfin's own "no subtitle" convention), not null -
     * leaving it unset makes the server fall back to the file's own default subtitle track, and
     * for an image-based one (PGS/VobSub, common on Blu-ray rips and often flagged default) that
     * means silently burning it into the video during any transcode, whether anyone asked for
     * subtitles or not. This client never needs the server to do that: every subtitle PlaybackActivity
     * shows is sideloaded client-side from MediaStream.deliveryUrl, so the server should never be
     * asked to touch subtitles at all.
     */
    suspend fun getPlaybackInfo(
        userId: UUID,
        itemId: UUID,
        audioStreamIndex: Int? = null,
        subtitleStreamIndex: Int? = -1,
        mediaSourceId: String? = null,
    ): PlaybackInfoResponse {
        val request = PlaybackInfoDto(
            userId = userId,
            deviceProfile = buildDeviceProfile(),
            autoOpenLiveStream = true,
            audioStreamIndex = audioStreamIndex,
            subtitleStreamIndex = subtitleStreamIndex,
            mediaSourceId = mediaSourceId,
        )
        return api.mediaInfoApi.getPostedPlaybackInfo(itemId = itemId, data = request).content
    }

    /**
     * Tells the server a playback session has begun - without this (and the two calls below), the
     * server has no idea this app is playing anything at all: [getResumeItems]'s "Continue
     * Watching" state, an item's played/unplayed flag, and its last-played date all come from these
     * three reports, not from anything client-side. Every other Jellyfin client sends these; this
     * app didn't, which is why a fully-watched episode kept reappearing in Continue Watching - the
     * server's records of it were never actually updated.
     */
    suspend fun reportPlaybackStart(
        itemId: UUID,
        mediaSourceId: String?,
        playSessionId: String?,
        positionTicks: Long,
        playMethod: PlayMethod,
        audioStreamIndex: Int?,
        subtitleStreamIndex: Int?,
    ) {
        api.playStateApi.reportPlaybackStart(
            PlaybackStartInfo(
                itemId = itemId,
                mediaSourceId = mediaSourceId,
                playSessionId = playSessionId,
                positionTicks = positionTicks,
                canSeek = true,
                playMethod = playMethod,
                audioStreamIndex = audioStreamIndex,
                subtitleStreamIndex = subtitleStreamIndex,
                isPaused = false,
                isMuted = false,
                repeatMode = RepeatMode.REPEAT_NONE,
                playbackOrder = PlaybackOrder.DEFAULT,
            ),
        )
    }

    /** Periodic heartbeat during playback - see [reportPlaybackStart]. */
    suspend fun reportPlaybackProgress(
        itemId: UUID,
        mediaSourceId: String?,
        playSessionId: String?,
        positionTicks: Long,
        isPaused: Boolean,
        playMethod: PlayMethod,
        audioStreamIndex: Int?,
        subtitleStreamIndex: Int?,
    ) {
        api.playStateApi.reportPlaybackProgress(
            PlaybackProgressInfo(
                itemId = itemId,
                mediaSourceId = mediaSourceId,
                playSessionId = playSessionId,
                positionTicks = positionTicks,
                isPaused = isPaused,
                canSeek = true,
                playMethod = playMethod,
                audioStreamIndex = audioStreamIndex,
                subtitleStreamIndex = subtitleStreamIndex,
                isMuted = false,
                repeatMode = RepeatMode.REPEAT_NONE,
                playbackOrder = PlaybackOrder.DEFAULT,
            ),
        )
    }

    /**
     * Reports the final position a playback session stopped at - this is what the server actually
     * uses to decide whether the item crosses its "played" threshold (and should drop off Continue
     * Watching entirely) versus staying resumable partway through. See [reportPlaybackStart].
     */
    suspend fun reportPlaybackStopped(itemId: UUID, mediaSourceId: String?, playSessionId: String?, positionTicks: Long) {
        api.playStateApi.reportPlaybackStopped(
            PlaybackStopInfo(
                itemId = itemId,
                mediaSourceId = mediaSourceId,
                playSessionId = playSessionId,
                positionTicks = positionTicks,
                failed = false,
            ),
        )
    }
}
