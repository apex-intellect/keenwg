package ru.anisimov.keenwg.ui.about

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import ru.anisimov.keenwg.BuildConfig

internal class InvalidUpdate : Exception()
private const val MAX_APK = 128L * 1024 * 1024
private val client by lazy {
    OkHttpClient.Builder().followRedirects(false).callTimeout(5, TimeUnit.MINUTES)
        .readTimeout(25, TimeUnit.SECONDS).build()
}

internal fun trustedAsset(url: HttpUrl): Boolean =
    url.isHttps && url.port == 443 && url.username.isEmpty() && url.password.isEmpty() &&
        url.host in setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")

private inline fun <T> OkHttpClient.asset(url: String, read: (ResponseBody) -> T): T {
    var request = Request.Builder().url(url).header("User-Agent", "KeenWG").build()
    repeat(4) {
        if (!trustedAsset(request.url)) throw InvalidUpdate()
        newCall(request).execute().use { response ->
            if (response.code == 200) return read(response.body ?: throw InvalidUpdate())
            if (!response.isRedirect) throw UpdateHttpError(response.code, response.code == 429)
            val next = response.header("Location")?.let { request.url.resolve(it) } ?: throw InvalidUpdate()
            request = request.newBuilder().url(next).build()
        }
    }
    throw InvalidUpdate()
}

internal fun apkDigest(text: String, version: String): String {
    val name = "KeenWG-$version.apk"
    val hash = text.lineSequence().map { it.trim().split(Regex("\\s+")) }
        .filter { it.size == 2 && it[1] == name }.singleOrNull()?.first()
    if (hash == null || !hash.matches(Regex("[a-f0-9]{64}"))) throw InvalidUpdate()
    return hash
}

internal suspend fun downloadVerifiedBytes(
    file: File, version: String, progress: (Int) -> Unit, http: OkHttpClient = client,
) {
    val context = currentCoroutineContext()
    val url = apkLink(version)
    val digest = http.asset("$releases/download/v$version/SHA256SUMS-$version.txt") { body ->
        val source = body.source()
        if (source.request(16384L)) throw InvalidUpdate()
        apkDigest(source.readUtf8(), version)
    }
    context.ensureActive()
    http.asset(url) { body ->
        val size = body.contentLength()
        if (size == 0L || size > MAX_APK) throw InvalidUpdate()
        val sha = MessageDigest.getInstance("SHA-256")
        var count = 0L
        file.outputStream().use { out ->
            val input = body.byteStream()
            val buffer = ByteArray(65536)
            while (true) {
                context.ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                count += n
                if (count > MAX_APK) throw InvalidUpdate()
                sha.update(buffer, 0, n)
                out.write(buffer, 0, n)
                if (size > 0) progress((count * 100 / size).toInt().coerceAtMost(100))
            }
        }
        if (count == 0L || (size > 0 && count != size) ||
            sha.digest().joinToString("") { "%02x".format(it) } != digest) throw InvalidUpdate()
    }
}

@Suppress("DEPRECATION")
internal fun Context.verifyArchive(file: File, version: String) {
    val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
    val info = packageManager.getPackageArchiveInfo(file.absolutePath,
        if (modern) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES)
        ?: throw InvalidUpdate()
    val certificates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        info.signingInfo?.apkContentsSigners
    } else info.signatures
    val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()
    if (info.packageName != packageName || info.versionName != version || code <= BuildConfig.VERSION_CODE ||
        newerTag("v$version", BuildConfig.VERSION_NAME) != version ||
        classifyBuildProvenance(certificates.orEmpty().map { it.toByteArray() }, BuildConfig.OFFICIAL_SIGNER_SHA256)
            != BuildProvenance.OFFICIAL) throw InvalidUpdate()
}
