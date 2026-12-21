package io.github.rt993.firetvjellyfin

import io.github.rt993.firetvjellyfin.data.AppSettings
import android.app.Application
import com.bumptech.glide.Glide
import com.bumptech.glide.integration.okhttp3.OkHttpUrlLoader
import com.bumptech.glide.load.model.GlideUrl
import io.github.rt993.firetvjellyfin.data.JellyfinClientHolder
import io.github.rt993.firetvjellyfin.util.CrashLogger
import io.github.rt993.firetvjellyfin.util.StartupTrace
import java.io.InputStream

class JellyfinTvApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        AppSettings.init(this)
        // Glide's own default network loader is HttpURLConnection-based - a separate, more
        // primitive stack from the OkHttp-backed client the Jellyfin SDK already uses for every
        // other request, and independently paying its own slow first-connection cost (DNS lookup,
        // TLS/TCP setup) is what was behind images taking a very long time to even start loading:
        // the SDK's own client was already warm from sign-in, Glide's never had a reason to be.
        // Glide.get() is the normal, safe lazy-init call (unlike the Glide.init() approach tried
        // earlier - no startup-timing dependency, no "already initialized" failure mode), so this
        // just swaps the loader on the singleton Glide already creates for itself.
        //
        // The remaining delay after this (confirmed via a logged timing capture, since multiple
        // guesses at client-side causes didn't pan out) turned out to be a stale cache on the
        // router, not anything in this app - resolved by a router restart, nothing left to fix here.
        //
        // Initialised on a background thread: setting Glide up is slow on a Fire Stick and was
        // holding up the very first frame of the splash. Nothing loads an image until well after
        // the splash, and Glide.get() is synchronized, so an early caller just waits for it.
        StartupTrace.mark("application start")
        Thread({
            Glide.get(this).registry.replace(GlideUrl::class.java, InputStream::class.java, OkHttpUrlLoader.Factory())
            StartupTrace.mark("glide ready (background)")
        }, "glide-init").start()
        CrashLogger.install(this)
        JellyfinClientHolder.initialize(this)
        StartupTrace.mark("application ready")
    }
}
