package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.session.LocalHarnessMessage
import com.labteto.dshmobile.local.session.LocalSessionSummary
import kotlin.random.Random
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cold, long and out-of-order histories; sidebar and feature routes share these entry decisions. */
class LocalNavigationAndTimelineStressTest {
    @Test fun failedRestoreDismissesOnlyItsOwnPreviewEvenForRepeatedTapsOnB() = runTest {
        val first = LocalDrawerSessionRequest("B")
        val latest = LocalDrawerSessionRequest("B")
        var pending: LocalDrawerSessionRequest? = latest
        first.settled.complete(Unit)
        first.dismissWhenSettled({ pending }) { pending = null }
        assertEquals(latest, pending)
        latest.settled.complete(Unit)
        latest.dismissWhenSettled({ pending }) { pending = null }
        assertEquals(null, pending)
    }

    @Test fun coldNotificationMayAskSessionOwnerToResolveWithoutTreatingTheCurrentPageAsItsSource() {
        val submitted = mutableListOf<String>()
        var consumed = 0
        assertTrue(acceptLocalSessionNavigation(
            "other", "cold", emptyList(), onShowCurrent = { error("wrong conversation") },
            onConsumed = { consumed++ }, resolveUnlistedSource = true,
        ) { submitted += it; true })
        assertEquals(listOf("cold"), submitted)
        assertEquals(1, consumed)
    }

    @Test fun currentSessionNotificationRevealsConversationWithoutRebindingItOrTheArchive() {
        val archived = LocalSessionSummary("old", "archive", 1L, usageMode = LocalUsageMode.CHAT)
        var archiveId: String? = archived.id
        var consumed = 0
        val accepted = acceptLocalSessionNavigation(
            currentSessionId = "active",
            targetSessionId = "active",
            sessions = listOf(archived),
            onShowCurrent = { archiveId = null },
            onConsumed = { consumed++ },
            switchSession = { error("neither the current nor the archived session should be loaded") },
        )
        assertTrue(accepted)
        assertEquals(1, consumed)
        assertEquals(null, archiveId)
    }

    @Test fun notificationIsConsumedOnSubmissionEvenWhenRestoreKeepsAVisible() {
        val sessions = listOf(LocalSessionSummary(id = "B", title = "B", updatedAt = 1L))
        var requested: String? = "B"
        val submitted = mutableListOf<String>()
        repeat(3) {
            requested?.let { target ->
                acceptLocalSessionNavigation("A", target, sessions,
                    onShowCurrent = { error("another session was requested") },
                    onConsumed = { requested = null },
                ) {
                    assertEquals(null, requested)
                    submitted += it
                    true
                }
            }
        }
        assertEquals(listOf("B"), submitted)
        assertEquals(null, requested)
    }

    private fun legacyOrder(input: List<LocalHarnessMessage>): List<String> {
        val ordered = input.toMutableList()
        val completed = ordered.filter { it.toolDeclaredAt != null }
            .sortedWith(compareBy<LocalHarnessMessage> { it.toolDeclaredAt ?: Long.MAX_VALUE }
                .thenBy { it.toolDeclaredSequence ?: Long.MAX_VALUE })
        ordered.removeAll { it.toolDeclaredAt != null }
        completed.forEach { tool ->
            val time = tool.toolDeclaredAt ?: Long.MAX_VALUE
            val index = ordered.indexOfFirst {
                (it.toolDeclaredAt ?: it.createdAt) > time
            }
            ordered.add(if (index < 0) ordered.size else index, tool)
        }
        return ordered.map { it.id }
    }

    private fun tool(i: Int, created: Long, declared: Long?): LocalHarnessMessage =
        LocalHarnessMessage(
            id = "tool-$i", role = "tool", content = "tool-result-$i",
            createdAt = created, toolDeclaredAt = declared, toolDeclaredSequence = (i % 9).toLong(),
        )

    @Test fun optimizedInsertionAgreesWithLegacyAcrossUnsortedTiesAndExtremeTimestamps() {
        val random = Random(20261021)
        repeat(250) { iteration ->
            val inputs = List(80) { i ->
                val time = when (i % 19) {
                    0 -> Long.MIN_VALUE
                    1 -> Long.MAX_VALUE
                    else -> random.nextLong(-10L, 25L)
                }
                tool(i + iteration * 80, random.nextLong(-10L, 25L),
                    if (random.nextBoolean()) time else null)
            }
            val actual = buildLocalTranscript(inputs).map { (it as LocalTranscriptItem.WorkStep).message.id }
            assertEquals("seed case $iteration", legacyOrder(inputs), actual)
        }
    }

    @Test fun twentyThousandToolRowsRetainEveryIdentityWithoutQuadraticReinsertion() {
        val random = Random(67)
        val input = List(20_000) { i ->
            tool(i, i.toLong(), if (i % 3 != 0) random.nextLong(0L, 25_000L) else null)
        }
        val items = buildLocalTranscript(input)
        assertEquals(20_000, items.size)
        val keys = items.map { it.key }
        assertEquals(20_000, keys.toSet().size)
        assertEquals(input.map { "work-step:${it.id}" }.toSet(), keys.toSet())
    }

    @Test fun rapidDrawerNavigationRetainsCorrectBackOriginAndRejectsMissingHistory() {
        val all = List(1_500) { n ->
            LocalSessionSummary(id = "session-$n", title = "对话 $n",
                updatedAt = n.toLong(), usageMode = if (n % 2 == 0) LocalUsageMode.WORK else LocalUsageMode.CHAT)
        }
        var accepted = ""
        repeat(10_000) { n ->
            val id = "session-${n % all.size}"
            val ok = acceptLocalSessionNavigation("current", id, all,
                onShowCurrent = { error("a different session must be loaded") },
            ) {
                accepted = it
                true
            }
            assertTrue(ok)
            assertEquals(id, accepted)
            val drawer = localFeatureOpenFromDrawer(
                stack = localFeatureHome(),
                originStack = null,
                page = if (n % 2 == 0) LocalFeaturePage.SETTINGS else LocalFeaturePage.TASKS,
            )
            val back = localFeatureBack(drawer.stack, drawer.originStack)
            assertTrue(back.reopenDrawer)
            assertEquals(localFeatureHome(), back.stack)
            assertEquals(null, back.drawerOriginStack)
        }
        val before = accepted
        assertFalse(acceptLocalSessionNavigation("current", "deleted", all,
            onShowCurrent = { error("a missing session must not close the archive") },
        ) {
            accepted = it
            true
        })
        assertEquals(before, accepted)
    }

    @Test fun rapidModeTabInterleavingsDoNotChangeFeatureNavigationOwnership() {
        val stack = localFeatureHome() + LocalFeaturePage.SETTINGS.name
        repeat(10_000) { n ->
            val mode = if (n % 2 == 0) LocalUsageMode.CHAT else LocalUsageMode.WORK
            assertTrue(localModeTabPreservesNavigation(mode, LocalUsageMode.WORK.name, mode))
            assertFalse(localModeTabPreservesNavigation(null, LocalUsageMode.WORK.name, mode))
            assertEquals(LocalFeaturePage.SETTINGS, localFeatureCurrent(stack))
            assertEquals(localFeatureHome(), localFeaturePop(stack))
        }
    }
}
