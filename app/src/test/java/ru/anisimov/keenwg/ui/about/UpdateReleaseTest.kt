package ru.anisimov.keenwg.ui.about

import org.junit.Assert.*
import org.junit.Test

class UpdateReleaseTest {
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
