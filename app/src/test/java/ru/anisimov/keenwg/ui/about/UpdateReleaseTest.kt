package ru.anisimov.keenwg.ui.about

import org.junit.Assert.*
import org.junit.Test
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import ru.anisimov.keenwg.R

class UpdateReleaseTest {
    private val seen = mutableListOf<String>()

    private fun client(redirect: String = "$releases/tag/v2.10.0", listing: String = "", limited: Boolean = false) =
        OkHttpClient.Builder().followRedirects(false).addInterceptor { chain ->
            val request = chain.request()
            seen += request.method + " " + request.url
            val builder = Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("fixture")
            when (request.url.toString()) {
                "$releases/latest" -> builder.code(302).header("Location", redirect).body("".toResponseBody())
                "$releases/expanded_assets/v2.10.0" -> builder.code(200).body(listing.toResponseBody())
                "https://api.github.com/repos/apex-intellect/keenwg/releases/latest" -> if (limited)
                    builder.code(403).header("X-RateLimit-Remaining", "0").body("".toResponseBody())
                    else builder.code(200).body(sample.toResponseBody())
                else -> error("Unexpected URL")
            }.build()
        }.build()

    @Test fun webCheckUsesNeitherApiNorApk() {
        val html = """<a href="/apex-intellect/keenwg/releases/download/v2.10.0/KeenWG-2.10.0.apk">"""
        assertEquals("2.10.0", findRelease(client(listing = html, limited = true), "2.9.9"))
        assertEquals(listOf("HEAD $releases/latest", "GET $releases/expanded_assets/v2.10.0"), seen)
        seen.clear()
        assertNull(findRelease(client(limited = true), "2.10.0"))
        assertEquals(listOf("HEAD $releases/latest"), seen)
    }

    @Test fun foreignRedirectOrMissingAssetFallsBackToValidatedApi() {
        assertEquals("2.10.0", findRelease(client("https://example.org/tag/v8.0.0"), "2.9.9"))
        assertEquals("2.10.0", findRelease(client(), "2.9.9"))
        assertEquals(2, seen.count { it.startsWith("GET https://api.github.com/") })
    }

    @Test fun rateLimitIsNotReportedAsLatestOrBrowserFailure() {
        val failure = assertThrows(UpdateHttpError::class.java) {
            findRelease(client(limited = true), "2.9.9")
        }
        assertEquals(R.string.update_limited, updateError(failure))
        assertEquals(R.string.update_network, updateError(java.net.UnknownHostException()))
    }

    private val sample = """{"tag_name":"v2.10.0","draft":false,"prerelease":false,"assets":[{"browser_download_url":"${apkLink("2.10.0")}"}]}"""

    @Test fun comparesNumericParts() {
        assertEquals("2.10.0", newerRelease(sample, "2.9.9"))
        assertNull(newerRelease(sample, "2.10.0"))
        assertNull(newerRelease(sample, "3.0.0"))
    }

    @Test fun rejectsUnpublishedAndForeignLinks() {
        for (invalid in listOf(sample.replace("false", "true"), sample.replace("github.com", "example.org"),
            sample.replace("v2.10.0", "v2.10.0-rc"), "{}")) {
            assertTrue(runCatching { newerRelease(invalid, "2.3.6") }.isFailure)
        }
    }
}
