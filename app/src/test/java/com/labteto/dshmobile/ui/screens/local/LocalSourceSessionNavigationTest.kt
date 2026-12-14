package com.labteto.dshmobile.ui.screens.local

import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class LocalSourceSessionNavigationTest {
    @Test fun admissionIsNotSuccessUntilTheTargetIsActuallyVisible() = runTest {
        val outcomes = mutableListOf<Boolean>()
        var foreground = "A"
        val rejected = LocalDrawerSessionRequest("B")
        launch {
            rejected.completeSourceWhenSettled({ rejected }, { it == foreground }, outcomes::add)
        }
        runCurrent()
        assertTrue(outcomes.isEmpty())
        rejected.settled.complete(Unit)
        runCurrent()
        assertEquals(listOf(false), outcomes)

        val accepted = LocalDrawerSessionRequest("B")
        launch {
            accepted.completeSourceWhenSettled({ accepted }, { it == foreground }, outcomes::add)
        }
        runCurrent()
        foreground = "B"
        accepted.settled.complete(Unit)
        runCurrent()
        assertEquals(listOf(false, true), outcomes)
    }

    @Test fun oldResultCannotNotifyTheNewTapOrAFeatureTheUserLeft() = runTest {
        val first = LocalDrawerSessionRequest("same")
        val newer = LocalDrawerSessionRequest("same")
        val outcomes = mutableListOf<Boolean>()
        var current: LocalDrawerSessionRequest? = first
        launch { first.completeSourceWhenSettled({ current }, { false }, outcomes::add) }
        runCurrent()
        current = newer
        first.settled.complete(Unit)
        runCurrent()
        assertTrue(outcomes.isEmpty())
        launch { newer.completeSourceWhenSettled({ current }, { false }, outcomes::add) }
        runCurrent()
        current = null
        newer.settled.complete(Unit)
        runCurrent()
        assertTrue(outcomes.isEmpty())
    }
}
