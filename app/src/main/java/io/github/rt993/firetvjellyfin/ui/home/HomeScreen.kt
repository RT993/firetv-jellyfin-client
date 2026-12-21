package io.github.rt993.firetvjellyfin.ui.home

import io.github.rt993.firetvjellyfin.ui.theme.ExitConfirmDialog
import androidx.activity.compose.BackHandler
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.rt993.firetvjellyfin.ui.theme.resumeTicks
import io.github.rt993.firetvjellyfin.ui.theme.ResumeChoiceDialog
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.foundation.Canvas
import io.github.rt993.firetvjellyfin.ui.theme.itemMenu
import io.github.rt993.firetvjellyfin.ui.theme.deleteFailureMessage
import io.github.rt993.firetvjellyfin.ui.theme.LocalItemMenu
import io.github.rt993.firetvjellyfin.ui.theme.DeleteItemDialog
import io.github.rt993.firetvjellyfin.data.DeletedItems
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.CompositionLocalProvider
import android.util.Log
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.tv.material3.Button
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import io.github.rt993.firetvjellyfin.R
import io.github.rt993.firetvjellyfin.data.JellyfinClientHolder
import io.github.rt993.firetvjellyfin.data.JellyfinRepository
import io.github.rt993.firetvjellyfin.data.ServerHealth
import io.github.rt993.firetvjellyfin.data.ServerHealthMonitor
import io.github.rt993.firetvjellyfin.ui.theme.FocusableCard
import io.github.rt993.firetvjellyfin.ui.theme.MetadataFont
import io.github.rt993.firetvjellyfin.util.Season
import io.github.rt993.firetvjellyfin.ui.theme.focusParallax
import io.github.rt993.firetvjellyfin.ui.theme.kenBurnsDrift
import io.github.rt993.firetvjellyfin.ui.theme.TreeHouseAccent
import io.github.rt993.firetvjellyfin.ui.theme.TreeHouseBackground
import io.github.rt993.firetvjellyfin.ui.theme.TreeHouseHealthy
import io.github.rt993.firetvjellyfin.ui.theme.TreeHouseSurface
import io.github.rt993.firetvjellyfin.ui.theme.TreeHouseTextPrimary
import io.github.rt993.firetvjellyfin.ui.theme.TreeHouseTextSecondary
import io.github.rt993.firetvjellyfin.ui.theme.TreeHouseTheme
import io.github.rt993.firetvjellyfin.ui.theme.TreeHouseUnreachable
import io.github.rt993.firetvjellyfin.util.formatRuntimeTicks
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import org.jellyfin.sdk.model.UUID
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType

private const val POSTER_ASPECT_RATIO = 2f / 3f
private const val SPOTLIGHT_ASPECT_RATIO = 16f / 9f

// A frosted glass bar whose focus highlight is a blob of the splash's blue liquid (see
// LiquidNavHighlight.kt) that stretches between items and wobbles as it settles. The frame itself is a plain
// translucent fill plus a 1px highlight border, not a real backdrop blur - see this app's other
// "glass" surfaces for why (RenderEffect needs API 31+, well above this app's target hardware).
private val NAV_BAR_CORNER = RoundedCornerShape(999.dp)
private val NAV_BAR_FRAME_PADDING = 8.dp
private val NAV_BAR_ITEM_PADDING_H = 20.dp
private val NAV_BAR_ITEM_PADDING_V = 12.dp
private const val NAV_BAR_FRAME_ALPHA = 0.45f

// A safe-zone margin so the nav bar and hero backdrop don't land flush against the physical top
// of the screen - many TVs overscan (crop) a few percent off every edge, which was cutting off
// the top of the content entirely.
private val HERO_TOP_SAFE_MARGIN = 32.dp

// Boxes the hero backdrop in from the screen edges with rounded corners, rather than having it
// bleed full-bleed into the sidebar/edge - reads as a distinct "card" rather than a raw background.
private val HERO_HORIZONTAL_MARGIN = 48.dp
private val HERO_CORNER_RADIUS = 20.dp

// Gap between the bottom of the boxed hero and the first row of content below it.
private val HERO_BOTTOM_GAP = 30.dp

private const val HERO_PANEL_LIMIT = 6

// A stack of poster cards receding/fanning to one side behind whichever one has D-pad focus -
// D-pad left/right moves focus between cards the same way it moves through any other row, each
// one reporting its own distance from focus so the whole stack reflows together (same idea as the
// sidebar's wheel curve, just horizontal). There's no real 3D scene or GPU blur here - Compose's
// graphicsLayer has no translateZ/perspective-camera equivalent, so "depth" is faked with the same
// arithmetic a CSS perspective transform would use (apparent size shrinks as
// DEPTH_PERSPECTIVE_PX / (DEPTH_PERSPECTIVE_PX + DEPTH_STEP_PX * steps-back)), and "blur" is a
// plain dark overlay instead of a real blur, which needs RenderEffect (API 31+) well above this
// app's target hardware.
private const val DEPTH_VISIBLE_STEPS = 5
// Fraction of the card's own width, not a flat dp value - a flat offset either buries the stack
// behind the front card (too small relative to a wide card) or blows it apart (too large for a
// narrow one), since the card's own size already scales with the hero's height.
private const val DEPTH_SPREAD_FRACTION = 0.76f
private const val DEPTH_TILT_DEGREES = 14f
private const val DEPTH_PERSPECTIVE_PX = 1150f
private const val DEPTH_STEP_PX = 220f
private const val DEPTH_DIM_STEP = 0.22f
private const val DEPTH_CAMERA_DISTANCE = 10f
private const val DEPTH_AUTOPLAY_DELAY_MS = 3200L

private const val TAG = "HomeScreen"

private data class HomeUiState(
    val isLoading: Boolean = true,
    val error: String? = null,
    val continueWatching: List<BaseItemDto> = emptyList(),
    val libraries: List<BaseItemDto> = emptyList(),
    val libraryItems: Map<UUID, List<BaseItemDto>> = emptyMap(),
    val trending: List<BaseItemDto> = emptyList(),
)

/**
 * Ground-up rewrite in Jetpack Compose for TV, replacing the Leanback [androidx.leanback.app
 * .BrowseSupportFragment]-based Home screen entirely. A frosted-glass nav bar sits fixed across
 * the top (Home, one item per library, Account) - see [TopNavBar] - above a depth-carousel of
 * trending movies/shows, D-pad focus bringing a card to the front of the stack (see
 * [HeroDepthCarousel]), one poster row per library, then a Continue Watching row last.
 */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
fun HomeScreen(
    repository: JellyfinRepository,
    userId: UUID,
    onOpenDetails: (BaseItemDto) -> Unit,
    onPlay: (item: BaseItemDto, startPositionTicks: Long) -> Unit,
    onOpenLibrary: (BaseItemDto) -> Unit,
    onShowAccountInfo: () -> Unit,
    onLogout: () -> Unit,
    onChangeServer: () -> Unit,
    hasMultipleServers: Boolean,
    onScanLibrary: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onExit: () -> Unit = {},
) {
    var state by remember { mutableStateOf(HomeUiState()) }
    LaunchedEffect(userId) {
        // These three were previously awaited one after another - each a full network round trip -
        // even though none depends on another's result. Running them concurrently cuts Home's load
        // time from roughly the sum of all requests to roughly the slowest single one, a real,
        // noticeable difference on a Fire Stick talking to a home server over Wi-Fi.
        val librariesDeferred = async { runCatching { repository.getUserViews(userId) }.onFailure { Log.e(TAG, "getUserViews failed", it) } }
        val trendingDeferred = async { runCatching { repository.getRecentlyAdded(userId) }.onFailure { Log.e(TAG, "getRecentlyAdded failed", it) } }
        val continueWatchingDeferred = async { runCatching { repository.getResumeItems(userId) }.onFailure { Log.e(TAG, "getResumeItems failed", it) } }

        val librariesResult = librariesDeferred.await()
        val libraries = librariesResult.getOrDefault(emptyList())
        // Jellyfin has no real "trending" concept to query - this is actually the most recently
        // added pool, sorted newest-first by the repository. Shuffled once here (not recomputed on
        // every recomposition - that would reshuffle mid-browse) so the hero carousel reads as a
        // varied selection instead of just whatever was downloaded last.
        val trending = trendingDeferred.await().getOrDefault(emptyList()).shuffled()
        val continueWatching = continueWatchingDeferred.await().getOrDefault(emptyList())

        // Unblocks the hero carousel and Continue Watching row as soon as this first batch
        // resolves, instead of making them wait on every library's own item fetch too - those
        // previously all had to finish (via awaitAll) before ANY part of Home could render, so the
        // whole screen sat on a loading spinner for the combined latency of two sequential network
        // round trips (this batch, then whichever library happened to be slowest) instead of one.
        state = state.copy(
            isLoading = false,
            error = librariesResult.exceptionOrNull()?.let { "${it.javaClass.simpleName}: ${it.message}" },
            continueWatching = continueWatching,
            libraries = libraries,
            trending = trending,
        )

        // Each library's own poster row now appears as soon as its own fetch resolves - launched
        // independently (not awaited together) so one slow library's row filling in doesn't hold
        // up any of the others.
        libraries.forEach { library ->
            launch {
                val items = runCatching { repository.getItems(userId, library.id) }
                    .onFailure { Log.e(TAG, "getItems failed for library ${library.name}", it) }
                    .getOrDefault(emptyList())
                state = state.copy(libraryItems = state.libraryItems + (library.id to items))
            }
        }
    }

    // Falls back to Continue Watching items if there's no trending data yet, so the gallery isn't
    // simply empty on a freshly-seeded server with little watch history.
    // Anything deleted this session (here or from Details / a library grid) drops out at once.
    fun List<BaseItemDto>.notDeleted() = filterNot { DeletedItems.contains(it.id, it.seriesId) }
    val continueWatching = state.continueWatching.notDeleted()
    val heroItems = state.trending.notDeleted().ifEmpty { continueWatching }

    // The Collections library's row sits at the very bottom; every other library keeps its order.
    val (collectionLibraries, mainLibraries) = state.libraries.partition { it.collectionType == CollectionType.BOXSETS }

    val heroFocusRequester = remember { FocusRequester() }
    LaunchedEffect(state.isLoading) {
        if (!state.isLoading) runCatching { heroFocusRequester.requestFocus() }
    }

    var showAccountMenu by remember { mutableStateOf(false) }
    var showServerStatusDialog by remember { mutableStateOf(false) }

    // Computed once from screen configuration rather than via BoxWithConstraints, which disables
    // Compose's recomposition-skipping for its entire content - on this app's low-end Fire Stick
    // target that meant the whole LazyColumn (every row, every card) re-executed on every
    // recomposition of this screen (e.g. every D-pad hero page), causing real, visible input lag.
    val heroHeight = LocalConfiguration.current.screenHeightDp.dp * 0.72f

    // A FocusRequester on the nav bar's own focus group, not one specific item inside it: Compose
    // remembers whichever child was last focused within a focus group, so requesting focus on the
    // group itself re-enters at that item (Home the first time, whatever the user last landed on
    // after that) instead of always snapping back to a fixed spot.
    val navBarFocusRequester = remember { FocusRequester() }

    // Christmas dressing (tint, lights on the menu, snow) from 1 Dec to 6 Jan - see Christmas.kt.
    // Re-checked whenever Home comes back to the front, so a change on the Settings page shows up.
    var christmas by remember { mutableStateOf(Season.isChristmas()) }
    LifecycleResumeEffect(Unit) {
        christmas = Season.isChristmas()
        onPauseOrDispose { }
    }

    // Menu (≡) on a card offers to delete it from the server.
    var pendingDelete by remember { mutableStateOf<BaseItemDto?>(null) }
    var resumeChoice by remember { mutableStateOf<BaseItemDto?>(null) }
    var confirmExit by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val deleteScope = rememberCoroutineScope()
    val context = LocalContext.current

    TreeHouseTheme {
        CompositionLocalProvider(LocalItemMenu provides { item -> if (!deleting) pendingDelete = item }) {
        Box(Modifier.fillMaxSize().background(TreeHouseBackground)) {
            if (christmas) ChristmasTint(Modifier.fillMaxSize())
            Column(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = HERO_TOP_SAFE_MARGIN, start = HERO_HORIZONTAL_MARGIN, end = HERO_HORIZONTAL_MARGIN)
                        .padding(bottom = 20.dp),
                ) {
                    TopNavBar(
                        libraries = state.libraries,
                        onLibrary = onOpenLibrary,
                        onSettings = { showAccountMenu = true },
                        focusRequester = navBarFocusRequester,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (christmas) {
                        TwinklingLights(Modifier.fillMaxWidth().height(34.dp).offset(y = (-10).dp))
                    }
                }

                Box(Modifier.weight(1f).fillMaxWidth()) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 48.dp),
                        verticalArrangement = Arrangement.spacedBy(HERO_BOTTOM_GAP),
                    ) {
                        item {
                            // Bundled into one LazyColumn item (not a static sibling of the list) so
                            // Compose can discard/recycle it like any other row once scrolled well
                            // past, instead of redrawing it on every single scroll frame regardless of
                            // position - same reasoning the old fixed backdrop was built around.
                            HeroDepthCarousel(
                                items = heroItems,
                                repository = repository,
                                height = heroHeight,
                                firstFocusRequester = heroFocusRequester,
                                navBarFocusRequester = navBarFocusRequester,
                                onPlay = { item ->
                                    // Part-watched: ask whether to resume or start again.
                                    if (item.resumeTicks() > 0L) resumeChoice = item else onPlay(item, 0L)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(heroHeight)
                                    .padding(start = HERO_HORIZONTAL_MARGIN, end = HERO_HORIZONTAL_MARGIN),
                            )
                        }
                        items(mainLibraries, key = { it.id }) { library ->
                            val libraryItems = state.libraryItems[library.id].orEmpty().notDeleted()
                            if (libraryItems.isNotEmpty()) {
                                MediaRow(title = library.name.orEmpty()) {
                                    itemsIndexed(libraryItems, key = { _, item -> item.id }) { _, mediaItem ->
                                        PosterCard(
                                            item = mediaItem,
                                            repository = repository,
                                            onClick = { onOpenDetails(mediaItem) },
                                        )
                                    }
                                }
                            }
                        }
                        if (continueWatching.isNotEmpty()) {
                            item {
                                MediaRow(title = stringResource(R.string.home_continue_watching)) {
                                    itemsIndexed(continueWatching, key = { _, item -> item.id }) { _, mediaItem ->
                                        SpotlightCard(
                                            item = mediaItem,
                                            repository = repository,
                                            onClick = { onOpenDetails(mediaItem) },
                                        )
                                    }
                                }
                            }
                        }
                        // Collections (box sets) go last, below Continue Watching.
                        items(collectionLibraries, key = { it.id }) { library ->
                            val libraryItems = state.libraryItems[library.id].orEmpty().notDeleted()
                            if (libraryItems.isNotEmpty()) {
                                MediaRow(title = library.name.orEmpty()) {
                                    itemsIndexed(libraryItems, key = { _, item -> item.id }) { _, mediaItem ->
                                        PosterCard(
                                            item = mediaItem,
                                            repository = repository,
                                            onClick = { onOpenDetails(mediaItem) },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (showAccountMenu) {
                        AccountMenu(
                            onLogout = { showAccountMenu = false; onLogout() },
                            onChangeServer = if (hasMultipleServers) {
                                { showAccountMenu = false; onChangeServer() }
                            } else {
                                null
                            },
                            onScanLibrary = { showAccountMenu = false; onScanLibrary() },
                            onSettings = { showAccountMenu = false; onOpenSettings() },
                            onInfo = { showAccountMenu = false; onShowAccountInfo() },
                            onShowServerStatus = { showAccountMenu = false; showServerStatusDialog = true },
                        )
                    }

                    if (showServerStatusDialog) {
                        ServerStatusDialog(onDismiss = { showServerStatusDialog = false })
                    }

                    state.error?.let { error ->
                        Text(
                            "${stringResource(R.string.home_error)}\n$error",
                            color = TreeHouseTextSecondary,
                            modifier = Modifier.align(Alignment.Center).padding(48.dp),
                        )
                    }
                }
            }
            // Over everything, but it's only drawing: it takes no focus or input.
            if (christmas) Snowfall(Modifier.fillMaxSize())

            // Back on Home: close the Account menu if it's open, otherwise ask before leaving.
            BackHandler {
                if (showAccountMenu) showAccountMenu = false else confirmExit = true
            }
            if (confirmExit) {
                ExitConfirmDialog(onExit = { confirmExit = false; onExit() }, onStay = { confirmExit = false })
            }

            resumeChoice?.let { item ->
                ResumeChoiceDialog(
                    item = item,
                    onResume = { resumeChoice = null; onPlay(item, item.resumeTicks()) },
                    onStartOver = { resumeChoice = null; onPlay(item, 0L) },
                    onDismiss = { resumeChoice = null },
                )
            }

            pendingDelete?.let { target ->
                DeleteItemDialog(
                    item = target,
                    deleting = deleting,
                    onDismiss = { pendingDelete = null },
                    onConfirm = {
                        deleting = true
                        deleteScope.launch {
                            runCatching { repository.deleteItem(target.id) }
                                .onSuccess {
                                    Toast.makeText(context, context.getString(R.string.delete_done, target.name.orEmpty()), Toast.LENGTH_SHORT).show()
                                }
                                .onFailure {
                                    Log.e(TAG, "deleteItem failed for ${target.id}", it)
                                    Toast.makeText(context, deleteFailureMessage(context, it), Toast.LENGTH_LONG).show()
                                }
                            deleting = false
                            pendingDelete = null
                        }
                    },
                )
            }
        }
        }
    }
}

@Composable
private fun BoxScope.AccountMenu(
    onLogout: () -> Unit,
    onChangeServer: (() -> Unit)?,
    onScanLibrary: () -> Unit,
    onInfo: () -> Unit,
    onShowServerStatus: () -> Unit,
    onSettings: () -> Unit,
) {
    // Dropping down from the Account item, which now sits at the right end of the top nav bar -
    // top-aligned, not the bottom-left corner this used to anchor to back when Account was the
    // last item at the bottom of a left-side rail.
    Column(
        modifier = Modifier
            .align(Alignment.TopEnd)
            .padding(top = 12.dp, end = 24.dp)
            .background(TreeHouseSurface, RoundedCornerShape(8.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(onClick = onShowServerStatus) {
            val health by ServerHealthMonitor.status.collectAsState()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(10.dp)
                        .background(healthColor(health), CircleShape),
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.user_menu_server_status))
            }
        }
        Button(onClick = onSettings) { Text(stringResource(R.string.user_menu_settings)) }
        Button(onClick = onLogout) { Text(stringResource(R.string.user_menu_logout)) }
        if (onChangeServer != null) {
            Button(onClick = onChangeServer) { Text(stringResource(R.string.user_menu_change_server)) }
        }
        Button(onClick = onScanLibrary) { Text(stringResource(R.string.user_menu_scan_library)) }
        Button(onClick = onInfo) { Text(stringResource(R.string.user_menu_info)) }
    }
}

/** Green/red/grey dot colors for [ServerHealth], shared by the Account menu's status row. */
private fun healthColor(health: ServerHealth): Color = when (health) {
    ServerHealth.HEALTHY -> TreeHouseHealthy
    ServerHealth.UNREACHABLE -> TreeHouseUnreachable
    ServerHealth.UNKNOWN -> TreeHouseTextSecondary
}

/**
 * A visual readout of [ServerHealthMonitor]'s current state - opened from the Account menu's
 * status row, not auto-shown, since this is diagnostic detail most sessions will never need to
 * look at. Replaced an earlier, plainer version that just listed raw log lines: this is meant to
 * be glanceable at a distance on a TV, not read line by line.
 */
@Composable
private fun BoxScope.ServerStatusDialog(onDismiss: () -> Unit) {
    // The Account menu's own button held D-pad focus right up until this dialog replaces it in
    // the same click handler - nothing automatically carries focus over to a composable that
    // only now entered composition, so without this the remote's input kept going to whatever
    // was left focused underneath, and Close was unreachable.
    val closeFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { closeFocusRequester.requestFocus() }

    val health by ServerHealthMonitor.status.collectAsState()
    val pingMs by ServerHealthMonitor.lastPingMs.collectAsState()
    val serverUrl = remember { JellyfinClientHolder.currentServerUrl() }

    val headline = when (health) {
        ServerHealth.HEALTHY -> stringResource(R.string.server_status_healthy)
        ServerHealth.UNREACHABLE -> stringResource(R.string.server_status_unreachable)
        ServerHealth.UNKNOWN -> stringResource(R.string.server_status_checking)
    }

    Column(
        modifier = Modifier
            .align(Alignment.Center)
            .widthIn(min = 360.dp)
            .background(TreeHouseSurface, RoundedCornerShape(16.dp))
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ServerRackIcon(health = health, modifier = Modifier.width(140.dp))
        Spacer(Modifier.height(24.dp))
        Text(headline, style = MaterialTheme.typography.headlineSmall, color = TreeHouseTextPrimary)
        if (pingMs != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.server_status_ping_format, pingMs ?: 0L),
                style = MaterialTheme.typography.bodyMedium,
                color = TreeHouseAccent,
            )
        }
        if (!serverUrl.isNullOrBlank()) {
            Spacer(Modifier.height(12.dp))
            Text(serverUrl, style = MaterialTheme.typography.bodySmall, color = TreeHouseTextSecondary)
        }
        Spacer(Modifier.height(28.dp))
        Button(onClick = onDismiss, modifier = Modifier.focusRequester(closeFocusRequester)) {
            Text(stringResource(R.string.server_status_close))
        }
    }
}

/**
 * A simple flat server-rack graphic - three bars with status lights, the top one pulsing in the
 * current [ServerHealth] color - standing in for a glanceable "is the server up" visual instead
 * of raw log text. Built from plain shapes rather than an imported icon asset, to avoid pulling in
 * a third-party icon library for one graphic.
 */
@Composable
private fun ServerRackIcon(health: ServerHealth, modifier: Modifier = Modifier) {
    val color = healthColor(health)
    val infiniteTransition = rememberInfiniteTransition(label = "serverStatusPulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(animation = tween(900), repeatMode = RepeatMode.Reverse),
        label = "serverStatusPulseAlpha",
    )
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(3) { index ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp)
                    .background(TreeHouseTextSecondary.copy(alpha = 0.16f), RoundedCornerShape(5.dp))
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(4.dp)
                        .background(TreeHouseTextSecondary.copy(alpha = 0.28f), RoundedCornerShape(2.dp)),
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .size(8.dp)
                        .background(color.copy(alpha = if (index == 0) pulseAlpha else 0.5f), CircleShape),
                )
            }
        }
    }
}

/**
 * A frosted-glass pill bar fixed across the top of the screen - Home, one item per library, then
 * Account pushed to the far end. A single liquid highlight behind the Row (not a background on
 * each item) springs to whichever item currently has D-pad focus - see [itemBounds] below and
 * LiquidNavHighlight.kt.
 */
@Composable
private fun TopNavBar(
    libraries: List<BaseItemDto>,
    onLibrary: (BaseItemDto) -> Unit,
    onSettings: () -> Unit,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier,
) {
    var focusedIndex by remember { mutableStateOf(0) }
    val accountIndex = libraries.size + 1
    // Each item reports its own x-offset/width (relative to the shared Row, which the pill is
    // also positioned relative to) once laid out, so the pill can animate straight to wherever
    // the currently-focused item actually sits instead of needing hardcoded widths per item.
    val itemBounds = remember { mutableStateMapOf<Int, Pair<Float, Float>>() }
    // The bar's own Box has no height of its own - it's meant to wrap the Row of nav items. A
    // fillMaxHeight() pill inside it used to blow that up to the full remaining screen height
    // instead (Box sizes itself to the largest child, and fillMaxHeight() greedily claims
    // whatever loose height the Column above hands down), so the pill measures the Row's actual
    // height itself and uses that directly rather than fillMaxHeight().
    var rowHeightPx by remember { mutableStateOf(0f) }
    val density = LocalDensity.current

    Box(
        modifier = modifier
            .clip(NAV_BAR_CORNER)
            .background(TreeHouseSurface.copy(alpha = NAV_BAR_FRAME_ALPHA))
            .border(1.dp, Color.White.copy(alpha = 0.12f), NAV_BAR_CORNER)
            .focusRequester(focusRequester)
            .focusGroup()
            .padding(NAV_BAR_FRAME_PADDING),
    ) {
        // The highlight: a blob of the splash's blue liquid that stretches to whichever item has
        // focus and wobbles as it settles (LiquidNavHighlight.kt). Stepped only while it moves;
        // the frame counter is read inside the draw block, so only this layer redraws.
        val motion = remember { LiquidNavMotion() }
        var frame by remember { mutableLongStateOf(0L) }
        val target = itemBounds[focusedIndex]
        LaunchedEffect(target, rowHeightPx) {
            val (xPx, widthPx) = target ?: return@LaunchedEffect
            if (rowHeightPx <= 0f) return@LaunchedEffect
            motion.moveTo(xPx, xPx + widthPx, rowHeightPx)
            var last = withFrameNanos { it }
            frame++
            while (motion.isMoving) {
                val now = withFrameNanos { it }
                motion.step((now - last) / 1_000_000_000f)
                last = now
                frame++
            }
            frame++
        }
        if (target != null && rowHeightPx > 0f) {
            Canvas(Modifier.fillMaxWidth().height(with(density) { rowHeightPx.toDp() })) {
                @Suppress("UNUSED_EXPRESSION") frame
                drawLiquidNavHighlight(motion)
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { coordinates -> rowHeightPx = coordinates.size.height.toFloat() },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NavBarItem(
                label = stringResource(R.string.nav_home),
                onFocused = { focusedIndex = 0 },
                onClick = {},
                onPositioned = { x, width -> itemBounds[0] = x to width },
            )
            libraries.forEachIndexed { i, library ->
                val index = i + 1
                NavBarItem(
                    label = library.name.orEmpty(),
                    onFocused = { focusedIndex = index },
                    onClick = { onLibrary(library) },
                    onPositioned = { x, width -> itemBounds[index] = x to width },
                )
            }
            Spacer(Modifier.weight(1f))
            NavBarItem(
                label = stringResource(R.string.nav_account),
                onFocused = { focusedIndex = accountIndex },
                onClick = onSettings,
                onPositioned = { x, width -> itemBounds[accountIndex] = x to width },
            )
        }
    }
}

@Composable
private fun NavBarItem(
    label: String,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onPositioned: (xPx: Float, widthPx: Float) -> Unit,
) {
    var isFocused by remember { mutableStateOf(false) }
    // The pill behind a focused item is a translucent glass highlight now, not a solid fill -
    // dark text doesn't have enough contrast against it anymore, so the label itself picks up the
    // accent color instead to show which item is focused.
    val textColor by animateColorAsState(if (isFocused) TreeHouseAccent else TreeHouseTextPrimary, label = "navItemTextColor")

    Row(
        modifier = Modifier
            .onGloballyPositioned { coordinates ->
                onPositioned(coordinates.positionInParent().x, coordinates.size.width.toFloat())
            }
            .clip(NAV_BAR_CORNER)
            .onFocusChanged {
                isFocused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .clickable(onClick = onClick)
            .padding(horizontal = NAV_BAR_ITEM_PADDING_H, vertical = NAV_BAR_ITEM_PADDING_V),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = textColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * A depth-carousel of trending movies/shows: every card is centered on the same spot and pushed
 * apart purely with [Modifier.offset] (see [HeroDepthCard]), so D-pad left/right moves focus
 * between them exactly like any other row. Distance wraps around (card 0 is also "one step after"
 * the last card), so the fan reads as a closed loop rather than a dead end at either side, and it
 * auto-advances on its own - pausing the moment real D-pad focus lands anywhere in the stack, and
 * resuming from wherever it's left once focus moves on - so the hero never just sits still while
 * nothing has focus on it yet. A dedicated info column next to the stack always shows whichever
 * item currently sits at the front - there's no room for synopsis text on a narrow poster card the
 * way the old full-width accordion panel had.
 */
@Composable
private fun HeroDepthCarousel(
    items: List<BaseItemDto>,
    repository: JellyfinRepository,
    height: Dp,
    firstFocusRequester: FocusRequester,
    navBarFocusRequester: FocusRequester,
    onPlay: (BaseItemDto) -> Unit,
    modifier: Modifier = Modifier,
) {
    val panelItems = remember(items) { items.take(HERO_PANEL_LIMIT) }
    if (panelItems.isEmpty()) return
    val count = panelItems.size

    var focusedIndex by remember { mutableStateOf(0) }
    var hasFocusWithinStack by remember { mutableStateOf(false) }
    val focusedItem = panelItems[focusedIndex.coerceIn(0, panelItems.lastIndex)]
    val cardWidth = height * POSTER_ASPECT_RATIO
    val maxDistance = count / 2

    // Auto-advances the front card on a loop, same as the autoplay prop this is modeled on -
    // restarted (and, since it starts by returning early, effectively paused) every time real
    // D-pad focus enters or leaves the stack, the same way autoplay there pauses on hover/focus.
    LaunchedEffect(count, hasFocusWithinStack) {
        if (hasFocusWithinStack || count <= 1) return@LaunchedEffect
        while (true) {
            delay(DEPTH_AUTOPLAY_DELAY_MS)
            focusedIndex = (focusedIndex + 1) % count
        }
    }

    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(cardWidth * (1f + 2f * maxDistance * DEPTH_SPREAD_FRACTION + 0.15f))
                .onFocusChanged { hasFocusWithinStack = it.hasFocus }
                .focusGroup(),
            contentAlignment = Alignment.Center,
        ) {
            panelItems.forEachIndexed { index, item ->
                var distance = index - focusedIndex
                if (count > 1) {
                    distance = ((distance % count) + count) % count
                    if (distance > count / 2) distance -= count
                }
                HeroDepthCard(
                    item = item,
                    repository = repository,
                    cardWidth = cardWidth,
                    distance = distance,
                    onFocused = { focusedIndex = index },
                    onClick = { onPlay(item) },
                    modifier = Modifier
                        .height(height)
                        .then(if (index == 0) Modifier.focusRequester(firstFocusRequester) else Modifier)
                        .then(topEdgeModifier(navBarFocusRequester))
                        .itemMenu(item),
                )
            }
        }
        Spacer(Modifier.width(32.dp))
        HeroDepthInfo(item = focusedItem, modifier = Modifier.weight(1f))
    }
}

/**
 * One card in the stack: a poster image, anchored at the same center spot as every other card in
 * the stack and pushed to its own position purely with [Modifier.offset] (a real layout-level
 * shift, not just a visual one) - so its placed bounds, not just its drawn pixels, land where the
 * stack visually puts it, which is what keeps D-pad left/right landing on the geometrically correct
 * neighbor despite every card starting from the same centered spot. Receding symmetrically either
 * side of the front card (a classic coverflow), not just fanning out one way, since [distance] now
 * wraps around a loop instead of running out at either end.
 */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun HeroDepthCard(
    item: BaseItemDto,
    repository: JellyfinRepository,
    cardWidth: Dp,
    distance: Int,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isFront = distance == 0
    val absDistance = abs(distance)
    val shown = absDistance <= DEPTH_VISIBLE_STEPS
    val density = LocalDensity.current.density

    val scale by animateFloatAsState(
        DEPTH_PERSPECTIVE_PX / (DEPTH_PERSPECTIVE_PX + DEPTH_STEP_PX * absDistance),
        label = "depthScale",
    )
    val tiltDegrees by animateFloatAsState(
        DEPTH_TILT_DEGREES * distance.coerceIn(-1, 1).toFloat(),
        label = "depthTilt",
    )
    val spreadOffset by animateDpAsState(cardWidth * DEPTH_SPREAD_FRACTION * distance, label = "depthSpread")
    // The outermost visible step fades rather than popping straight to invisible once a card
    // crosses DEPTH_VISIBLE_STEPS.
    val cardAlpha by animateFloatAsState(
        if (!shown) 0f else (DEPTH_VISIBLE_STEPS + 1 - absDistance).toFloat().coerceIn(0f, 1f),
        label = "depthAlpha",
    )
    val dimAlpha by animateFloatAsState((absDistance * DEPTH_DIM_STEP).coerceIn(0f, 0.86f), label = "depthDim")

    Box(
        modifier = modifier
            .aspectRatio(POSTER_ASPECT_RATIO)
            .zIndex(2000f - absDistance * 20f)
            .offset(x = spreadOffset)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                rotationY = tiltDegrees
                alpha = cardAlpha
                cameraDistance = DEPTH_CAMERA_DISTANCE * density
            }
            .clip(RoundedCornerShape(HERO_CORNER_RADIUS))
            .onFocusChanged { if (it.isFocused) onFocused() }
            .clickable(onClick = onClick, enabled = shown),
    ) {
        GlideImage(
            model = repository.buildImageUrl(item.id, imageType = ImageType.PRIMARY, maxWidth = 440),
            contentDescription = item.name,
            // The drift is only worth animating on the one card actually at the front right now -
            // every other card is already being scaled/dimmed/tilted back for the stack itself.
            modifier = if (isFront) Modifier.fillMaxSize().kenBurnsDrift() else Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
        )
        if (dimAlpha > 0f) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dimAlpha)))
        }
    }
}

/**
 * The stack's companion text column - title, rating/year/runtime/rating meta line, overview, and a
 * "press OK to play" hint for whichever card currently sits at the front. The card itself (not a
 * separate button) is what's actually focusable/clickable - this column is purely informational.
 */
@Composable
private fun HeroDepthInfo(item: BaseItemDto, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            item.name.orEmpty(),
            color = TreeHouseTextPrimary,
            fontFamily = MetadataFont,
            style = MaterialTheme.typography.headlineSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(6.dp))
        Text(buildMetaLine(item), color = TreeHouseTextSecondary, fontFamily = MetadataFont, style = MaterialTheme.typography.bodySmall)
        item.overview?.takeIf { it.isNotBlank() }?.let { overview ->
            Spacer(Modifier.height(10.dp))
            Text(
                overview,
                color = TreeHouseTextSecondary,
                fontFamily = MetadataFont,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.widthIn(max = 480.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(imageVector = ImageVector.vectorResource(id = R.drawable.ic_hero_play), contentDescription = null, tint = TreeHouseTextPrimary)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.playback_play), color = TreeHouseTextPrimary, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/**
 * Overrides D-pad Up from the hero stack to always re-enter the nav bar, instead of relying on
 * Compose's default geometry-based focus search - the same kind of cross-section jump that needed
 * an explicit override for Left-to-sidebar back when the nav rail lived on the left edge.
 */
private fun topEdgeModifier(navBarFocusRequester: FocusRequester): Modifier =
    Modifier.focusProperties { up = navBarFocusRequester }

private fun buildMetaLine(item: BaseItemDto): String {
    val parts = mutableListOf<String>()
    item.communityRating?.let { parts += "★ %.1f".format(it) }
    item.productionYear?.let { parts += it.toString() }
    formatRuntimeTicks(item.runTimeTicks)?.let { parts += it }
    item.officialRating?.let { parts += it }
    return parts.joinToString("  •  ")
}

@Composable
private fun MediaRow(title: String, content: LazyListScope.() -> Unit) {
    Column {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = TreeHouseTextPrimary,
            modifier = Modifier.padding(start = 48.dp, bottom = 12.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            content = content,
        )
    }
}

/** 2:3 vertical poster - the Tile Grid System's default shape for movies/TV shows. */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun PosterCard(
    item: BaseItemDto,
    repository: JellyfinRepository,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FocusableCard(modifier = modifier.width(140.dp).itemMenu(item), onClick = onClick) { isFocused ->
        GlideImage(
            model = repository.buildImageUrl(item.id, maxWidth = 280),
            contentDescription = item.name,
            modifier = Modifier.fillMaxWidth().aspectRatio(POSTER_ASPECT_RATIO).focusParallax(isFocused),
            contentScale = ContentScale.Crop,
        )
    }
}

/**
 * 16:9 landscape thumbnail with a watch-progress bar - the Continue Watching row's card shape.
 * Backdrops/episode stills rarely carry a readable title baked into the art the way a movie
 * poster does, so - unlike [PosterCard] - this one needs its own title/subtitle underneath, or a
 * resumed episode is just an unlabeled still frame. For an episode, the subtitle leads with its
 * season/episode number since the episode's own title is often an unfamiliar one-liner with no
 * obvious connection to the show.
 */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun SpotlightCard(
    item: BaseItemDto,
    repository: JellyfinRepository,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isEpisode = item.type == BaseItemKind.EPISODE
    val imageType = if (isEpisode) ImageType.PRIMARY else ImageType.BACKDROP
    val positionTicks = item.userData?.playbackPositionTicks ?: 0L
    val totalTicks = item.runTimeTicks ?: 0L
    val percent = if (totalTicks > 0) (positionTicks.toFloat() / totalTicks).coerceIn(0f, 1f) else 0f

    val title = if (isEpisode) item.seriesName ?: item.name else item.name
    val season = item.parentIndexNumber
    val episodeNumber = item.indexNumber
    val subtitle = when {
        !isEpisode -> item.productionYear?.toString().orEmpty()
        season != null && episodeNumber != null -> stringResource(R.string.continue_watching_episode_format, season, episodeNumber)
        else -> item.name.orEmpty()
    }

    Column(modifier = Modifier.width(280.dp)) {
        // Any focus-relevant modifier (e.g. a focusProperties() override) has to land on
        // FocusableCard itself, not this wrapping Column - focusProperties only reaches a focus
        // target further down the same modifier chain, and the Column and the Card's actual focus
        // node are separate composables, not links in one chain.
        FocusableCard(onClick = onClick, modifier = modifier.itemMenu(item)) { isFocused ->
            Box {
                GlideImage(
                    model = repository.buildImageUrl(item.id, imageType = imageType, maxWidth = 560),
                    contentDescription = item.name,
                    modifier = Modifier.fillMaxWidth().aspectRatio(SPOTLIGHT_ASPECT_RATIO).focusParallax(isFocused),
                    contentScale = ContentScale.Crop,
                )
                if (percent > 0f) {
                    Box(Modifier.fillMaxWidth().height(4.dp).background(Color.Black.copy(alpha = 0.4f)))
                    Box(
                        Modifier
                            .fillMaxWidth(percent)
                            .height(4.dp)
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(title.orEmpty(), color = TreeHouseTextPrimary, fontFamily = MetadataFont, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle, color = TreeHouseTextSecondary, fontFamily = MetadataFont, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
