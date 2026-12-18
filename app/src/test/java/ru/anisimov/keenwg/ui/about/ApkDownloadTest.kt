package ru.anisimov.keenwg.ui.about

import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ApkDownloadTest {
    @get:Rule val folder = TemporaryFolder()
    private val version = "2.3.12"
    private val sample = ByteArray(150000) { (it % 250).toByte() }
    private val hash = MessageDigest.getInstance("SHA-256").digest(sample).joinToString("") { "%02x".format(it) }
    private val sums = "$hash  KeenWG-$version.apk\n"
    private val asset = "https://release-assets.githubusercontent.com/fixture"
    private val seen = mutableListOf<String>()

    private fun download(file: File, location: String = asset, list: String = sums,
                         progress: (Int) -> Unit = {}) {
        val fake = OkHttpClient.Builder().followRedirects(false).addInterceptor { chain ->
            val request = chain.request()
            seen += request.url.toString()
            val out = Response.Builder().request(request).message("fixture").protocol(Protocol.HTTP_1_1)
            when (request.url.toString()) {
                "$releases/download/v$version/SHA256SUMS-$version.txt" -> out.code(200).body(list.toResponseBody())
                apkLink(version) -> out.code(302).header("Location", location).body("".toResponseBody())
                asset -> out.code(200).body(sample.toResponseBody())
                else -> error("unexpected destination")
            }.build()
        }.build()
        runBlocking { downloadVerifiedBytes(file, version, progress, fake) }
    }

    @Test fun followsOnlyTrustedRedirectAndChecksDigest() {
        val file = folder.newFile()
        val progress = mutableListOf<Int>()
        download(file) { progress.add(it) }
        assertArrayEquals(sample, file.readBytes())
        assertEquals(100, progress.last())
        assertEquals(3, seen.size)
        assertThrows(InvalidUpdate::class.java) { download(file, list = sums.replace(hash, "0".repeat(64))) }
    }

    @Test fun rejectsUntrustedRedirectsAndInvalidManifestBeforeApk() {
        for (url in listOf("http://github.com/x", "https://github.com.example.com/x",
            "https://user@github.com/x", "https://github.com:444/x", "https://127.0.0.1/x")) {
            assertFalse(trustedAsset(url.toHttpUrl()))
            assertThrows(InvalidUpdate::class.java) { download(folder.newFile(), location = url) }
        }
        seen.clear()
        for (bad in listOf(sums + sums, sums.replace("apk", "zip"), sums.replace(version, "9.0.0"))) {
            assertThrows(InvalidUpdate::class.java) { download(folder.newFile(), list = bad) }
        }
        assertTrue(seen.none { it.endsWith(".apk") })
    }
}
