package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.uicontract.UiSessionIdentity
import com.shenyan.designsystem.foundation.TrailMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalTrailMotionTest {
    private val owner = SessionOverlaySource(UiSessionIdentity("s", "visit-A", 7, null, "project"), 2)
    private val origin = WorkspaceFileOrigin("s", "a/report.md", 19, "write-3", "digest", sourceExecutionId = "run")

    @Test fun workspaceAndFileAreNotAColonDelimitedNamespace() {
        assertNotEquals(
            localArtifactTransitionKey("project:a", "b"),
            localArtifactTransitionKey("project", "a:b"),
        )
    }

    @Test fun onlyVerifiedOriginInTheCurrentSessionCanMorph() {
        val key = trailArtifactKey(owner, "dir", origin.path, origin, "digest")
        assertNotNull(key)
        assertEquals(key, trailArtifactKey(owner, "dir", origin.path, origin.copy(), "digest"))
        assertNull(trailArtifactKey(null, "dir", origin.path, origin, "digest"))
        assertNull(trailArtifactKey(owner, " ", origin.path, origin, "digest"))
        assertNull(trailArtifactKey(owner, "dir", origin.path, null, "digest"))
        assertNull(trailArtifactKey(owner, "dir", origin.path, origin.copy(sessionId = "old"), "digest"))
        assertNull(trailArtifactKey(owner, "dir", "b/report.md", origin, "digest"))
        assertNull(trailArtifactKey(owner, "dir", origin.path, origin, "new"))
        assertNull(trailArtifactKey(owner, "dir", origin.path, origin, null))
        assertNull(trailArtifactKey(owner, "dir", origin.path, origin.copy(versionAtSource = null), null))
    }

    @Test fun theSamePathIsNotEnoughAcrossVisitsSourcesOrVersions() {
        val key = trailArtifactKey(owner, "dir", origin.path, origin, "digest")
        val nextVisit = owner.copy(identity = owner.identity.copy(activationId = "visit-B"))
        val nextGeneration = owner.copy(identity = owner.identity.copy(contextGeneration = 8))
        for (different in listOf(
            trailArtifactKey(nextVisit, "dir", origin.path, origin, "digest"),
            trailArtifactKey(nextGeneration, "dir", origin.path, origin, "digest"),
            trailArtifactKey(owner.copy(epoch = 3), "dir", origin.path, origin, "digest"),
            trailArtifactKey(owner, "dir-2", origin.path, origin, "digest"),
            trailArtifactKey(owner, "dir", origin.path, origin.copy(artifactSequence = 20), "digest"),
            trailArtifactKey(owner, "dir", origin.path, origin.copy(linkSequence = 33), "digest"),
            trailArtifactKey(owner, "dir", origin.path, origin.copy(sourceExecutionId = "other"), "digest"),
            trailArtifactKey(owner, "dir", origin.path, origin.copy(versionAtSource = "different"), "different"),
        )) {
            assertNotNull(different)
            assertNotEquals(key, different)
        }
    }

    @Test fun onlyAnActualAncestorChainIsAPushOrPop() {
        val root = localFeatureHome()
        val task = localFeaturePush(root, LocalFeaturePage.TASKS)
        val file = localFeaturePush(root, LocalFeaturePage.WORKSPACE)
        val nested = localFeaturePush(task, LocalFeaturePage.WORKSPACE)
        assertEquals(TrailStep.ENTER, trailStep(root, task))
        assertEquals(TrailStep.ENTER, trailStep(root, nested))
        assertEquals(TrailStep.EXIT, trailStep(nested, task))
        assertEquals(TrailStep.PEER, trailStep(task, file))
        assertEquals(TrailStep.PEER, trailStep(file, nested))
    }

    @Test fun aCoveredRootOrReducedMotionNeverRespondsToAnOldGesture() {
        assertEquals(0f, trailBackProgress(.81f, reduced = true, foreground = true), 0f)
        assertEquals(0f, trailBackProgress(.81f, reduced = false, foreground = false), 0f)
        assertEquals(0f, trailBackProgress(Float.NaN, false, true), 0f)
        assertEquals(-1f, trailBackProgress(-7f, false, true), 0f)
        assertEquals(0f, trailBackProgress(Float.NEGATIVE_INFINITY, false, true), 0f)
        assertEquals(1f, trailBackProgress(7f, false, true), 0f)
        assertEquals(.42f, trailBackProgress(.42f, false, true), 0f)
        assertEquals(-.42f, trailBackProgress(-.42f, false, true), 0f)
        assertEquals(0f, trailBackProgress(-.81f, reduced = true, foreground = true), 0f)
        assertEquals(0f, trailBackProgress(-.81f, reduced = false, foreground = false), 0f)
    }

    @Test fun timingAndProgressHaveIndependentCurvesAndRespectSystemPreferences() {
        assertEquals(270, TrailMotion.spec<Float>(TrailMotion.enterMs, false).durationMillis)
        assertEquals(195, TrailMotion.spec<Float>(TrailMotion.exitMs, false).durationMillis)
        assertEquals(235, TrailMotion.spec<Float>(TrailMotion.drawerEnterMs, false).durationMillis)
        assertEquals(195, TrailMotion.spec<Float>(TrailMotion.drawerExitMs, false).durationMillis)
        assertEquals(160, TrailMotion.spec<Float>(TrailMotion.pageMs, false).durationMillis)
        assertEquals(240, TrailMotion.spec<Float>(TrailMotion.progressMs, false).durationMillis)
        assertSame(TrailMotion.pageEase, TrailMotion.spec<Float>(TrailMotion.pageMs, false).easing)
        assertSame(TrailMotion.progressEase, TrailMotion.spec<Float>(TrailMotion.progressMs, false).easing)
        assertEquals(.875f, TrailMotion.objectEase.transform(.5f), .00001f)
        assertEquals(0, TrailMotion.spec<Float>(TrailMotion.enterMs, true, 1.3f).durationMillis)
        assertEquals(189, TrailMotion.spec<Float>(TrailMotion.enterMs, false, .1f).durationMillis)
        assertEquals(351, TrailMotion.spec<Float>(TrailMotion.enterMs, false, 4f).durationMillis)
        assertEquals(270, TrailMotion.spec<Float>(TrailMotion.enterMs, false, Float.NaN).durationMillis)
        for (easing in listOf(TrailMotion.objectEase, TrailMotion.pageEase, TrailMotion.progressEase)) {
            val times = (0..100).map { easing.transform(it / 100f) }
            assertEquals(0f, times.first(), .001f)
            assertEquals(1f, times.last(), .001f)
            assertTrue(times.zipWithNext().all { (before, after) -> after >= before })
        }
    }
}
