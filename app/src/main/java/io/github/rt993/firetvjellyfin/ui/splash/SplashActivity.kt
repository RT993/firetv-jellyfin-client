package io.github.rt993.firetvjellyfin.ui.splash

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.widget.FrameLayout
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import io.github.rt993.firetvjellyfin.R
import io.github.rt993.firetvjellyfin.data.JellyfinClientHolder
import io.github.rt993.firetvjellyfin.ui.login.LoginActivity
import io.github.rt993.firetvjellyfin.ui.home.openHomeAsLastProfile
// Profile picker disabled - see openHomeAsLastProfile.
// import io.github.rt993.firetvjellyfin.ui.profile.ProfileSelectActivity
import io.github.rt993.firetvjellyfin.ui.theme.fadeToNextScreen
import io.github.rt993.firetvjellyfin.util.Season
import io.github.rt993.firetvjellyfin.util.StartupTrace
import io.github.rt993.firetvjellyfin.util.createLoader
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Launcher activity: plays the intro video (res/raw/splash_intro.mp4: a blue liquid splash that
 * ends on the TREEHOUSE wordmark), then opens Home as the last-used profile (the profile picker is
 * disabled), or Login for first-time setup.
 *
 * The splash stays underneath Home as the task's root, and the manifest gives it
 * clearTaskOnLaunch: opening the app from the launcher while it's still in memory clears
 * everything above the splash and comes back here, so the intro replays every time (see
 * [onRestart]). Without this, Fire OS just brought the old Home screen back and skipped the intro.
 *
 * The video is a convenience, never a gate: if it fails to play or stalls, the splash moves on
 * anyway, at the latest after [INTRO_SAFETY_TIMEOUT_MS].
 */
class SplashActivity : FragmentActivity(R.layout.activity_splash) {

    private var prefetchJob: Job? = null
    private lateinit var loadingSpinner: FrameLayout
    private var player: ExoPlayer? = null
    private var introDone = false
    private val handler = Handler(Looper.getMainLooper())
    private val introSafetyTimeout = Runnable { onIntroFinished() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        StartupTrace.mark("splash onCreate")
        // The video first, so it can start as early as possible. The loading spinner (a Compose
        // view, slow to build the first time) is only created if it's actually needed.
        playIntro(findViewById(R.id.splash_video))
        loadingSpinner = findViewById(R.id.splash_loading)
        prefetchJob = JellyfinClientHolder.prefetchHome()
        StartupTrace.mark("splash onCreate done")
    }

    /** Back here from the launcher (Home was cleared off the top): play the intro again. */
    override fun onRestart() {
        super.onRestart()
        introDone = false
        loadingSpinner.visibility = View.GONE
        if (player == null) playIntro(findViewById(R.id.splash_video))
        prefetchJob = JellyfinClientHolder.prefetchHome()
    }

    /** Home covers the splash while the app is in use: don't keep a video decoder around for it. */
    override fun onStop() {
        super.onStop()
        handler.removeCallbacks(introSafetyTimeout)
        player?.release()
        player = null
    }

    private fun playIntro(view: PlayerView) {
        val exoPlayer = ExoPlayer.Builder(this).build().also { player = it }
        view.player = exoPlayer
        exoPlayer.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) onIntroFinished()
            }

            override fun onRenderedFirstFrame() {
                StartupTrace.mark("splash video first frame")
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.w(TAG, "Intro video failed (${error.errorCodeName}); skipping it", error)
                onIntroFinished()
            }
        })
        // The Christmas intro (snow, a liquid tree, a Santa hat on the title) from 1 Dec to 6 Jan.
        val intro = if (Season.isChristmas()) R.raw.splash_christmas else R.raw.splash_intro
        exoPlayer.setMediaItem(MediaItem.fromUri("android.resource://$packageName/$intro"))
        exoPlayer.volume = 0f
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
        handler.postDelayed(introSafetyTimeout, INTRO_SAFETY_TIMEOUT_MS)
    }

    /** Called once, when the video ends, fails, or the safety timeout fires - whichever is first. */
    private fun onIntroFinished() {
        if (introDone) return
        introDone = true
        handler.removeCallbacks(introSafetyTimeout)
        // The player holds its last frame, so the finished logo stays up while Home data loads.
        proceedWhenHomeReady()
    }

    /**
     * Holds on the splash (spinner visible) until the home prefetch has cached everything Home
     * needs, so the first Home screen opens with its data already in place. Capped by a timeout so a
     * slow or unreachable server can't trap the user here.
     */
    private fun proceedWhenHomeReady() {
        val job = prefetchJob
        if (job == null || job.isCompleted) {
            proceed()
            return
        }
        if (loadingSpinner.childCount == 0) loadingSpinner.addView(createLoader())
        loadingSpinner.visibility = View.VISIBLE
        lifecycleScope.launch {
            withTimeoutOrNull(PREFETCH_TIMEOUT_MS) { job.join() }
            proceed()
        }
    }

    private fun proceed() {
        if (isFinishing) return
        // Profile picker disabled: straight to Home as the last-used profile (or Login if none).
        openHomeAsLastProfile(keepCaller = true)
        // val destination = if (JellyfinClientHolder.hasAnyProfiles()) {
        //     ProfileSelectActivity::class.java
        // } else {
        //     LoginActivity::class.java
        // }
        // startActivity(Intent(this, destination).putExtra(EXTRA_FROM_SPLASH, true))
        // fadeToNextScreen()
        // finish()
    }

    override fun onDestroy() {
        handler.removeCallbacks(introSafetyTimeout)
        player?.release()
        player = null
        super.onDestroy()
    }

    companion object {
        // A cached/stale launcher shortcut can hold a direct reference to LoginActivity, skipping
        // this intro entirely - LoginActivity checks for this extra and, if it's missing, forwards
        // to Splash itself instead of showing the login step straight away.
        const val EXTRA_FROM_SPLASH = "from_splash"

        private const val TAG = "SplashActivity"
        private const val PREFETCH_TIMEOUT_MS = 10_000L

        // The intro is 5.5 s (6.6 s at Christmas); this only matters if the video stalls or never starts.
        private const val INTRO_SAFETY_TIMEOUT_MS = 10_000L
    }
}
