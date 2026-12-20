package io.github.rt993.firetvjellyfin.ui.splash

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import io.github.rt993.firetvjellyfin.R
import io.github.rt993.firetvjellyfin.data.JellyfinClientHolder
import io.github.rt993.firetvjellyfin.ui.login.LoginActivity
import io.github.rt993.firetvjellyfin.ui.profile.ProfileSelectActivity
import io.github.rt993.firetvjellyfin.ui.theme.fadeToNextScreen
import io.github.rt993.firetvjellyfin.util.createLoader
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Launcher activity: plays the "signal lock" wordmark reveal ([SplashReveal]), then hands off to the profile
 * picker (if at least one profile has ever been saved) or Login for first-time setup - the
 * routing LoginActivity used to do on its own onCreate. The picker shows every time, regardless of
 * whether a session happens to already be pre-warmed - see [JellyfinClientHolder.hasAnyProfiles].
 */
class SplashActivity : FragmentActivity(R.layout.activity_splash) {

    private var prefetchJob: Job? = null
    private lateinit var loadingSpinner: FrameLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefetchJob = JellyfinClientHolder.prefetchHome()
        loadingSpinner = findViewById(R.id.splash_loading)
        loadingSpinner.addView(createLoader())
        val wordmark = getString(R.string.app_logo).uppercase()
        findViewById<ComposeView>(R.id.splash_logo).setContent {
            SplashReveal(
                wordmark = wordmark,
                fontFamily = FontFamily(Font(R.font.royalty_criminals)),
                onFinished = ::proceedWhenHomeReady,
            )
        }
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
        loadingSpinner.visibility = View.VISIBLE
        lifecycleScope.launch {
            withTimeoutOrNull(PREFETCH_TIMEOUT_MS) { job.join() }
            proceed()
        }
    }

    private fun proceed() {
        if (isFinishing) return
        val destination = if (JellyfinClientHolder.hasAnyProfiles()) {
            ProfileSelectActivity::class.java
        } else {
            LoginActivity::class.java
        }
        startActivity(Intent(this, destination).putExtra(EXTRA_FROM_SPLASH, true))
        fadeToNextScreen()
        finish()
    }

    companion object {
        // A cached/stale launcher shortcut can hold a direct reference to LoginActivity, skipping
        // this intro entirely - LoginActivity checks for this extra and, if it's missing, forwards
        // to Splash itself instead of showing the login step straight away.
        const val EXTRA_FROM_SPLASH = "from_splash"

        private const val PREFETCH_TIMEOUT_MS = 10_000L
    }
}
