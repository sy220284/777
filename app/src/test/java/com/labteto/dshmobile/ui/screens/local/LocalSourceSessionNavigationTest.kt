package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.automation.AutomationTask
import com.labteto.dshmobile.ui.screens.tasks.TaskBoardSection
import com.labteto.dshmobile.ui.screens.tasks.TaskReturnLink
import com.labteto.dshmobile.ui.screens.tasks.TaskSessionVisit
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class LocalSourceSessionNavigationTest {
    @Test fun aSettledTaskCanReturnOnlyWhileItsOwnSourceVisitIsCurrent() = runTest {
        val task = AutomationTask("job", "private", 1L, 2L, workSessionId = "B")
        fun request() = LocalDrawerSessionRequest("B", TaskSessionVisit(5, TaskBoardSection.SCHEDULED, task))
        var pending: LocalDrawerSessionRequest? = null
        var foreground = "A"
        val links = mutableListOf<TaskReturnLink>()
        fun show(request: LocalDrawerSessionRequest) {
            pending = request
            launch {
                request.completeSourceWhenSettled({ pending }, { it == foreground }) { opened ->
                    if (opened) request.taskVisit?.arrived(request.sessionId, 5)?.let(links::add)
                }
            }
        }
        val failed = request()
        show(failed)
        failed.settled.complete(Unit)
        runCurrent()
        val replaced = request()
        val left = request()
        show(replaced)
        show(left)
        foreground = "B"
        replaced.settled.complete(Unit)
        left.taskVisit!!.retire()
        left.settled.complete(Unit)
        runCurrent()
        assertTrue(links.isEmpty())
        val visible = request()
        show(visible)
        runCurrent()
        assertTrue(links.isEmpty())
        visible.settled.complete(Unit)
        runCurrent()
        val link = links.single()
        assertEquals("job", link.consume("B", 5, listOf(task))?.taskId)
        assertEquals(null, link.consume("B", 5, listOf(task)))
        val notification = LocalDrawerSessionRequest("B")
        assertEquals(null, notification.taskVisit)
    }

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
