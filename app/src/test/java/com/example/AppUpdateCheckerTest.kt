package com.example

import com.example.core.AppUpdateChecker
import com.example.core.AppUpdateState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppUpdateCheckerTest {

    @Test
    fun parseGitHubRepo_handlesVariousFormatsAndRejectsUnsafe() {
        val fromRepo = AppUpdateChecker.parseGitHubRepo("https://github.com/alice/V2Failover", "")
        assertEquals("alice", fromRepo?.owner)
        assertEquals("V2Failover", fromRepo?.repo)

        val fromTag = AppUpdateChecker.parseGitHubRepo("", "https://github.com/alice/V2Failover/releases/tag/v1.3.0")
        assertEquals("alice", fromTag?.owner)
        assertEquals("V2Failover", fromTag?.repo)
        assertEquals("https://api.github.com/repos/alice/V2Failover/releases/latest", fromTag?.apiLatestReleaseUrl)

        val fromGit = AppUpdateChecker.parseGitHubRepo("github.com/bob/fork.git/", "")
        assertEquals("bob", fromGit?.owner)
        assertEquals("fork", fromGit?.repo)

        assertNull(AppUpdateChecker.parseGitHubRepo("javascript:alert(1)", ""))
        assertNull(AppUpdateChecker.parseGitHubRepo("https://gitlab.com/alice/V2Failover", ""))
        assertNull(AppUpdateChecker.parseGitHubRepo("", ""))
    }

    @Test
    fun isNewerVersion_comparesSemverCorrectly() {
        assertTrue(AppUpdateChecker.isNewerVersion("v1.4.0", "1.3.0"))
        assertTrue(AppUpdateChecker.isNewerVersion("1.10.0", "1.9.9"))
        assertTrue(AppUpdateChecker.isNewerVersion("2.0", "1.9.9"))
        assertTrue(AppUpdateChecker.isNewerVersion("1.4.0", "1.4.0-beta1"))
        assertFalse(AppUpdateChecker.isNewerVersion("v1.3.0", "1.3.0"))
        assertFalse(AppUpdateChecker.isNewerVersion("1.2.9", "1.3.0"))
        assertFalse(AppUpdateChecker.isNewerVersion("1.4.0-alpha", "1.4.0"))
    }

    @Test
    fun parseLatestReleaseJson_detectsNewVersionAndApkAsset() {
        val json = """
            {
              "tag_name": "v1.5.0",
              "html_url": "https://github.com/alice/V2Failover/releases/tag/v1.5.0",
              "body": "Добавлена новая функция",
              "published_at": "2027-01-01T12:00:00Z",
              "assets": [
                {
                  "name": "checksums.txt",
                  "browser_download_url": "https://github.com/alice/V2Failover/releases/download/v1.5.0/checksums.txt",
                  "size": 128
                },
                {
                  "name": "V2Failover-v1.5.0.apk",
                  "browser_download_url": "https://github.com/alice/V2Failover/releases/download/v1.5.0/V2Failover-v1.5.0.apk",
                  "size": 15728640
                }
              ]
            }
        """.trimIndent()

        val state = AppUpdateChecker.parseLatestReleaseJson(
            rawJson = json,
            currentVersion = "1.4.0",
            fallbackReleaseUrl = "https://github.com/alice/V2Failover/releases"
        )
        assertTrue(state is AppUpdateState.UpdateAvailable)
        val avail = state as AppUpdateState.UpdateAvailable
        assertEquals("v1.5.0", avail.release.tagName)
        assertEquals("V2Failover-v1.5.0.apk", avail.release.apkFileName)
        assertEquals(
            "https://github.com/alice/V2Failover/releases/download/v1.5.0/V2Failover-v1.5.0.apk",
            avail.release.apkDownloadUrl
        )
        assertNotNull(avail.release.apkSizeBytes)
        assertEquals("Добавлена новая функция", avail.release.notes)

        val upToDate = AppUpdateChecker.parseLatestReleaseJson(
            rawJson = json,
            currentVersion = "1.5.0",
            fallbackReleaseUrl = "https://github.com/alice/V2Failover/releases"
        )
        assertTrue(upToDate is AppUpdateState.UpToDate)
    }
}
