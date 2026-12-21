package io.github.rt993.firetvjellyfin.ui.settings

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Asks GitHub for the newest TreeHouse release. Only works while the repository is public: GitHub
 * answers 404 for a private one without a token, and the app deliberately carries no token.
 */
object UpdateCheck {
    private const val LATEST_URL = "https://api.github.com/repos/RT993/firetv-jellyfin-client/releases/latest"

    sealed interface Result {
        data class Latest(val version: String) : Result
        data object Private : Result
        data object Failed : Result
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    suspend fun latest(): Result = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder().url(LATEST_URL).header("Accept", "application/vnd.github+json").build()
            http.newCall(request).execute().use { response ->
                when {
                    response.code == 404 -> Result.Private
                    !response.isSuccessful -> Result.Failed
                    else -> {
                        val tag = JSONObject(response.body?.string().orEmpty()).optString("tag_name")
                        if (tag.isBlank()) Result.Failed else Result.Latest(tag.removePrefix("v"))
                    }
                }
            }
        }.getOrDefault(Result.Failed)
    }

    /** True if [candidate] (e.g. "0.9.5") is a later version than [installed]. */
    fun isNewer(candidate: String, installed: String): Boolean {
        fun parts(v: String) = v.removePrefix("v").split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val a = parts(candidate)
        val b = parts(installed)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}
