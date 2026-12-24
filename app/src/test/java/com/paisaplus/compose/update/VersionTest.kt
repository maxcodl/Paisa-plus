package com.paisaplus.compose.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionTest {
    @Test fun numericNotLexical() = assertTrue(newer("v0.10.0", "0.9.2"))
    @Test fun patchBump() = assertTrue(newer("v0.8.2", "0.8.1"))
    @Test fun sameIsNotNewer() = assertFalse(newer("v0.8.1", "0.8.1"))
    @Test fun olderIsNotNewer() = assertFalse(newer("v0.7.9", "0.8.1"))
    @Test fun missingPartIsZero() = assertFalse(newer("v1.0", "1.0.0"))
    @Test fun releaseReplacesItsDebugBuild() = assertTrue(newer("v0.9.3", "0.9.3-dev"))
    @Test fun olderReleaseDoesNotReplaceDebug() = assertFalse(newer("v0.9.2", "0.9.3-dev"))
    @Test fun stableReplacesItsBeta() = assertTrue(newer("v0.12.0", "0.12.0-beta1"))
    @Test fun betaDoesNotReplaceItsStable() = assertFalse(newer("v0.12.0-beta2", "0.12.0"))
    @Test fun laterBetaReplacesEarlier() = assertTrue(newer("v0.12.0-beta10", "0.12.0-beta2"))
    @Test fun sameBetaIsNotNewer() = assertFalse(newer("v0.12.0-beta1", "0.12.0-beta1"))
    @Test fun nextBetaReplacesStable() = assertTrue(newer("v0.13.0-beta1", "0.12.0"))
    @Test fun appTagsIncludeBetasNotModels() {
        assertTrue(appTag.matches("v0.12.0"))
        assertTrue(appTag.matches("v0.12.0-beta1"))
        assertFalse(appTag.matches("models-v1"))
    }
}

class ReleaseNotesTest {
    @Test fun keepsChangelogDropsGeneratedParts() {
        val body = "- Review fixes\n- **Bell** badge\n\n## Download\n\n- pick an APK\n\n## What's Changed\n* PR #1"
        org.junit.Assert.assertEquals("• Review fixes\n• Bell badge", releaseNotes(body))
    }
}
