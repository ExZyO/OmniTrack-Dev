package com.omnitrack.app.updater

import okhttp3.OkHttpClient
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateCheckerVersionTest {
    private val checker = AppUpdateChecker(client = OkHttpClient())

    @Test fun publicPatchIsNewer() =
        assertTrue(checker.isNewerVersion("1.2.3", 0, "1.2.2", 24))

    @Test fun devBuildIsNewerThanOlderSemver() =
        assertTrue(checker.isNewerVersion("1.2.3-b627", 627, "1.2.2-b626", 626))

    @Test fun oldBuildNumberDoesNotBeatNewerSemver() =
        assertFalse(checker.isNewerVersion("1.0.0-b999", 999, "1.2.2", 24))

    @Test fun newerSemverBeatsHigherOldBuild() =
        assertTrue(checker.isNewerVersion("1.2.3-b627", 627, "1.0.0-b700", 700))

    @Test fun sameSemverHigherBuildIsNewer() =
        assertTrue(checker.isNewerVersion("1.2.3-b628", 628, "1.2.3-b627", 627))

    @Test fun sameVersionIsNotNewer() =
        assertFalse(checker.isNewerVersion("1.2.3", 30, "1.2.3", 30))
}
