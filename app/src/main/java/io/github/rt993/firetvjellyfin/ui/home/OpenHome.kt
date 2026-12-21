package io.github.rt993.firetvjellyfin.ui.home

import android.app.Activity
import android.content.Intent
import io.github.rt993.firetvjellyfin.data.JellyfinClientHolder
import io.github.rt993.firetvjellyfin.ui.login.LoginActivity
import io.github.rt993.firetvjellyfin.ui.splash.SplashActivity
import io.github.rt993.firetvjellyfin.ui.theme.fadeToNextScreen

/**
 * Opens Home signed in as the last-used profile, in place of the profile picker.
 *
 * The picker (ui/profile/ProfileSelectActivity.kt) is kept in the codebase but no longer shown:
 * every place that used to open it calls this instead, with the old navigation left commented
 * out next to it. To bring the picker back, restore those commented lines.
 *
 * With no saved profile it opens Login instead: onboarding, or with [currentServerOnly] (after
 * switching to a server that has no saved profile yet) the add-profile step for that server.
 * Clears the back stack, so Back from Home exits the app as before.
 *
 * With [keepCaller] (used by the splash) the caller stays underneath Home instead, when Home is
 * opened: the splash is the task's root with clearTaskOnLaunch, so opening the app from the
 * launcher always returns to it and replays the intro. Back from Home closes the whole task.
 */
fun Activity.openHomeAsLastProfile(currentServerOnly: Boolean = false, keepCaller: Boolean = false) {
    val profile = if (currentServerOnly) {
        JellyfinClientHolder.lastUsedProfileOnCurrentServer()
    } else {
        JellyfinClientHolder.lastUsedProfile()
    }
    val next = when {
        profile != null -> {
            JellyfinClientHolder.activateProfile(profile)
            Intent(this, HomeActivity::class.java)
        }
        currentServerOnly ->
            Intent(this, LoginActivity::class.java).putExtra(LoginActivity.EXTRA_MODE, LoginActivity.MODE_ADD_PROFILE)
        else ->
            Intent(this, LoginActivity::class.java).putExtra(SplashActivity.EXTRA_FROM_SPLASH, true)
    }
    if (keepCaller && profile != null) {
        startActivity(next)
        fadeToNextScreen()
        return
    }
    startActivity(next.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
    fadeToNextScreen()
    finish()
}
