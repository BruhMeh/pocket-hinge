package com.brumeh.pockethinge

import com.brumeh.pockethinge.update.AppUpdater
import com.brumeh.pockethinge.update.Release
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {
    @Test fun comparesVersionsByNumber() {
        assertTrue(AppUpdater.isNewer("0.6.0", "0.5.0"))
        assertTrue(AppUpdater.isNewer("v0.5.10", "0.5.9"))
        assertTrue(AppUpdater.isNewer("1.0", "0.9.9"))
        assertFalse(AppUpdater.isNewer("0.5.0", "0.5.0"))
        assertFalse(AppUpdater.isNewer("0.4.1", "0.5.0"))
        assertFalse(AppUpdater.isNewer("0.5.0", "0.5.0-debug"))
        assertFalse(AppUpdater.isNewer("nightly", "0.5.0"))
    }

    @Test fun readsTheLatestReleaseAndItsApk() {
        // Trimmed from the GitHub API for v0.5.0.
        val body = """
            {"tag_name":"v0.5.0","html_url":"https://github.com/BruhMeh/pocket-hinge/releases/tag/v0.5.0",
             "draft":false,"prerelease":false,"body":"…","assets":[
              {"name":"PocketHinge-0.5.0-release.apk","size":1,
               "browser_download_url":"https://github.com/BruhMeh/pocket-hinge/releases/download/v0.5.0/PocketHinge-0.5.0-release.apk"}]}
        """.trimIndent()
        assertEquals(
            Release(
                "0.5.0",
                "https://github.com/BruhMeh/pocket-hinge/releases/tag/v0.5.0",
                "https://github.com/BruhMeh/pocket-hinge/releases/download/v0.5.0/PocketHinge-0.5.0-release.apk",
            ),
            AppUpdater.parseLatest(body),
        )
    }

    @Test fun ignoresReleasesWithoutAnApkOrNotFinal() {
        assertNull(AppUpdater.parseLatest("""{"tag_name":"v0.6.0","html_url":"x","assets":[]}"""))
        assertNull(
            AppUpdater.parseLatest(
                """{"tag_name":"v0.6.0","html_url":"x","prerelease":true,"assets":[{"name":"a.apk","browser_download_url":"https://github.com/a.apk"}]}""",
            ),
        )
        // An APK hosted anywhere but GitHub is never downloaded.
        assertNull(
            AppUpdater.parseLatest(
                """{"tag_name":"v0.6.0","html_url":"x","assets":[{"name":"a.apk","browser_download_url":"https://example.com/a.apk"}]}""",
            ),
        )
    }

    @Test fun onlyASuccessfulInstallKeepsTheReopenMark() {
        // Success arrives just before the package-replaced broadcast, which reopens the app.
        assertTrue(AppUpdater.keepsReopen(android.content.pm.PackageInstaller.STATUS_SUCCESS))
        assertFalse(AppUpdater.keepsReopen(android.content.pm.PackageInstaller.STATUS_FAILURE_ABORTED))
        assertFalse(AppUpdater.keepsReopen(android.content.pm.PackageInstaller.STATUS_FAILURE))
        assertFalse(AppUpdater.keepsReopen(android.content.pm.PackageInstaller.STATUS_FAILURE_CONFLICT))
    }

    @Test fun reopensTheFirstWayThatCanWork() {
        // Its own start needs the overlay permission or the bound helper; then a shell's am start; then a notification.
        assertEquals(AppUpdater.Reopen.OWN, AppUpdater.reopenWay(own = true, shell = true, notifications = true))
        assertEquals(AppUpdater.Reopen.SHELL, AppUpdater.reopenWay(own = false, shell = true, notifications = true))
        assertEquals(AppUpdater.Reopen.NOTIFY, AppUpdater.reopenWay(own = false, shell = false, notifications = true))
        assertEquals(AppUpdater.Reopen.NONE, AppUpdater.reopenWay(own = false, shell = false, notifications = false))
    }
}
