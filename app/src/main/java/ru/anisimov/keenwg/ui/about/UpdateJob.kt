package ru.anisimov.keenwg.ui.about

import android.Manifest
import android.app.*
import android.app.job.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.Request
import ru.anisimov.keenwg.BuildConfig
import ru.anisimov.keenwg.MainActivity
import ru.anisimov.keenwg.R

internal const val releases = "https://github.com/apex-intellect/keenwg/releases"
private const val channel = "app_updates"
private const val jobId = 23701
private val stable = Regex("""v(0|[1-9][0-9]{0,6})\.(0|[1-9][0-9]{0,6})\.(0|[1-9][0-9]{0,6})""")
internal fun apkLink(version: String): String {
    require(stable.matches("v$version"))
    return "$releases/download/v$version/KeenWG-$version.apk"
}

internal fun newerRelease(json: String, current: String): String? {
    val data = Json.parseToJsonElement(json).jsonObject
    require(listOf("draft", "prerelease").all { data.getValue(it).jsonPrimitive.boolean == false })
    val version = newerTag(data.getValue("tag_name").jsonPrimitive.content, current) ?: return null
    require(data.getValue("assets").jsonArray.any {
        it.jsonObject["browser_download_url"]?.jsonPrimitive?.content == apkLink(version)
    })
    return version
}

internal fun newerTag(tag: String, current: String): String? {
    require(stable.matches(tag) && stable.matches("v$current"))
    val version = tag.drop(1)
    val latest = version.split('.').map(String::toInt)
    val installed = current.split('.').map(String::toInt)
    val diff = latest.indices.firstOrNull { latest[it] != installed[it] } ?: return null
    if (latest[diff] < installed[diff]) return null
    return version
}

private val http by lazy {
    OkHttpClient.Builder().followRedirects(false).callTimeout(7, TimeUnit.SECONDS).build()
}

internal class UpdateHttpError(val code: Int, val limited: Boolean) : IOException()

private fun okhttp3.Response.content(): String {
    if (code != 200) throw UpdateHttpError(code, code == 429 ||
        (code == 403 && (header("X-RateLimit-Remaining") == "0" || header("Retry-After") != null)))
    val source = requireNotNull(body).source()
    check(!source.request(512L * 1024))
    return source.readUtf8()
}

internal fun findRelease(client: OkHttpClient, current: String): String? {
    fun request(url: String) = Request.Builder().url(url).header("User-Agent", "KeenWG")
    // Inspect GitHub's stable release redirect, never follow an arbitrary Location.
    // Read the listing, not the APK: periodic checks must not count as downloads.
    try {
        val tag = client.newCall(request("$releases/latest").head().build()).execute().use {
            check(it.code in listOf(301, 302, 303, 307, 308))
            val location = requireNotNull(it.header("Location"))
            val prefix = "$releases/tag/"
            require(location.startsWith(prefix))
            location.removePrefix(prefix)
        }
        val version = newerTag(tag, current) ?: return null
        val listing = client.newCall(request("$releases/expanded_assets/$tag").build())
            .execute().use { it.content() }
        val path = apkLink(version).removePrefix("https://github.com")
        check("href=\"$path\"" in listing)
        return version
    } catch (e: CancellationException) {
        throw e
    } catch (_: IOException) {
        // The REST endpoint can still be available on a different network path.
    } catch (_: IllegalArgumentException) {
        // Unknown redirect or tag format: only trust the independent API result.
    } catch (_: IllegalStateException) {
        // Missing asset or changed GitHub markup.
    }
    val api = request("https://api.github.com/repos/apex-intellect/keenwg/releases/latest")
        .header("Accept", "application/vnd.github+json").build()
    return client.newCall(api).execute().use { newerRelease(it.content(), current) }
}

internal suspend fun checkLatest() = withContext(Dispatchers.IO) {
    findRelease(http, BuildConfig.VERSION_NAME)
}

internal fun Context.newsPrefs(): SharedPreferences = getSharedPreferences("release_checks", Context.MODE_PRIVATE)

internal fun Context.notificationsReady(): Boolean {
    val nm = getSystemService(NotificationManager::class.java) ?: return false
    return nm.areNotificationsEnabled() && nm.getNotificationChannel(channel)?.importance != NotificationManager.IMPORTANCE_NONE
}

internal fun Context.scheduleNews(enabled: Boolean): Boolean {
    val scheduler = getSystemService(JobScheduler::class.java) ?: return false
    val nm = getSystemService(NotificationManager::class.java) ?: return false
    if (enabled) {
        nm.createNotificationChannel(NotificationChannel(channel, getString(R.string.update_title), NotificationManager.IMPORTANCE_DEFAULT))
        if (!notificationsReady()) return false
        val job = JobInfo.Builder(jobId, ComponentName(this, UpdateJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(TimeUnit.DAYS.toMillis(1)).setPersisted(true).build()
        if (scheduler.schedule(job) != JobScheduler.RESULT_SUCCESS) return false
    } else {
        scheduler.cancel(jobId)
        nm.cancel(jobId)
    }
    newsPrefs().edit().putBoolean("enabled", enabled).apply()
    return true
}

class UpdateJob : JobService() {
    private var running: Job? = null
    override fun onStartJob(params: JobParameters): Boolean {
        if (!newsPrefs().getBoolean("enabled", false) || !notificationsReady()) return false
        running = CoroutineScope(Dispatchers.Main).launch {
            try {
                val version = checkLatest()
                if (version != null && newsPrefs().getBoolean("enabled", false) &&
                    newsPrefs().getString("notified", null) != version && notificationsReady()) {
                    val open = Intent(this@UpdateJob, MainActivity::class.java)
                        .setAction(MainActivity.SHOW_VERSION)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    val pending = PendingIntent.getActivity(this@UpdateJob, 0, open, PendingIntent.FLAG_IMMUTABLE)
                    val notification = Notification.Builder(this@UpdateJob, channel)
                        .setSmallIcon(android.R.drawable.stat_sys_download_done)
                        .setContentTitle(getString(R.string.update_available, version))
                        .setContentText(getString(R.string.update_view))
                        .setAutoCancel(true).setContentIntent(pending).build()
                    if (Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
                        requireNotNull(getSystemService(NotificationManager::class.java)).notify(jobId, notification)
                        newsPrefs().edit().putString("notified", version).apply()
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* Offline or incomplete release: wait for the next scheduled check. */ }
            finally { if (isActive) jobFinished(params, false) }
        }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return false
    }
}
