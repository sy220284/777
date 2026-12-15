package com.labteto.dshmobile.ui.screens.tools

import android.content.ContextWrapper
import androidx.lifecycle.viewModelScope
import com.labteto.dshmobile.uicontract.AppServerUiPort
import com.labteto.dshmobile.uicontract.ToolsManagementUiPort
import com.labteto.dshmobile.uicontract.UiSkillSnapshot
import com.labteto.dshmobile.uicontract.UiGitHubRepo
import com.labteto.dshmobile.uicontract.UiGitHubEntry
import java.io.IOException
import java.lang.reflect.Proxy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ToolsInventoryObserverTest {
    @Test fun firstReadAndObservedReadCanBothFailWithoutLosingTheNextChange() = observe {
        failSkills = true
        settle()
        check(reads == 2 && state.loadFailed && state.notice == ToolsNotice.LOAD_FAILED)
        check(!state.loading && state.feedback == null && state.localPlugins.isEmpty())
        failSkills = false
        revision.value++
        settle()
        check(reads == 3 && !state.loadFailed && state.notice == null)
        check(state.skills.single().name == "skill-1" && state.localPlugins == listOf("plugin-1"))
    }

    @Test fun aSuccessfulInitialObservationClearsOnlyTheInitialReadFailure() = observe {
        failFirst = true
        settle()
        check(reads == 2 && !state.loadFailed && state.notice == null)
        check(state.skills.single().name == "skill-0")
    }

    @Test fun repeatedLateReadFailuresRetainOneCompleteSnapshotAndUnrelatedFeedback() = observe {
        settle()
        vm.openSkillEditor("skill-0")
        settle()
        val before = state
        check(before.feedback == "Read permission denied" && !before.loadFailed)
        failLast = true
        revision.value++
        settle()
        check(state == before.copy(loadFailed = true, notice = ToolsNotice.LOAD_FAILED))
        vm.acknowledgeNotice(ToolsNotice.LOAD_FAILED)
        revision.value++
        settle()
        check(state == before.copy(loadFailed = true))
        failLast = false
        revision.value++
        settle()
        check(reads == 5 && !state.loadFailed && state.notice == null)
        check(state.feedback == before.feedback && state.skills.single().name == "skill-3")
        check(state.localPlugins == listOf("plugin-3"))
    }

    @Test fun manualRefreshNeverPublishesNewSkillsWithOldConnectorData() = observe {
        settle()
        vm.openSkillEditor("skill-0")
        settle()
        val before = state
        manualReadingVersion = "replacement"
        failLast = true
        vm.refresh()
        settle()
        check(state.loadFailed && state.notice == ToolsNotice.LOAD_FAILED)
        check(!state.loading)
        check(state.skills == before.skills && state.localPlugins == before.localPlugins) {
            "A failed complete read must not replace any part of the last successful inventory"
        }
        check(state.feedback == before.feedback)
        failLast = false
        vm.refresh()
        settle()
        check(!state.loadFailed && !state.loading && state.notice == null)
        check(state.skills.single().name == "skill-replacement")
        check(state.localPlugins == listOf("plugin-replacement"))
    }

    @Test fun githubErrorsKeepTheSafeLocationAndRetryTheExactPath() = observe {
        settle()
        vm.loadGitHubRepositories()
        settle()
        val repo = "owner/demo"
        check(vm.githubBrowse.value.repositories.single().fullName == repo)
        failGithubListing = true
        vm.refreshGitHubBrowse()
        settle()
        check(vm.githubBrowse.value.repositories.single().fullName == repo)
        check(vm.githubBrowse.value.errorRes != null)
        failGithubListing = false
        vm.openGitHubRepository(repo)
        settle()
        failGithubDirectory = true
        vm.openGitHubFolder("src")
        settle()
        check(vm.githubBrowse.value.currentDirectory.isEmpty() && vm.githubBrowse.value.entries.single().name == "src")
        check(vm.githubBrowse.value.failedTarget == GitHubBrowseTarget(repo, "src"))
        failGithubDirectory = false
        vm.refreshGitHubBrowse()
        settle()
        check(githubReadTargets == listOf(repo to "", repo to "src", repo to "src"))
        check(vm.githubBrowse.value.currentDirectory == "src" && vm.githubBrowse.value.entries.single().name == "readme.txt")
        check(vm.githubBrowse.value.errorRes == null && vm.githubBrowse.value.failedTarget == null)
    }

    @Test fun supersedingAnInFlightReadAndClosingThePageAreNotLoadFailures() = observe {
        settle()
        val before = state
        blockSkills = true
        revision.value++
        settle()
        check(reads == 3 && state == before)
        blockSkills = false
        revision.value++
        settle()
        check(cancelled == 1 && !state.loadFailed && state.notice == null)
        check(state.skills.single().name == "skill-2")
        val recovered = state
        blockSkills = true
        revision.value++
        settle()
        vm.viewModelScope.cancel()
        settle()
        check(cancelled == 2 && reads == 5 && state == recovered)
    }

    // The production serverChanges combines two StateFlows: even a fresh installation
    // produces an initial event in addition to the explicit refresh.
    private class Inventory(private val scope: TestScope) {
        fun settle() = scope.advanceUntilIdle()
        val revision = MutableStateFlow(0)
        var reads = 0
        var cancelled = 0
        var failFirst = false
        var failSkills = false
        var failLast = false
        var blockSkills = false
        var manualReadingVersion: String? = null
        var failGithubListing = false
        var failGithubDirectory = false
        val githubReadTargets = mutableListOf<Pair<String, String>>()
        private val readingVersion get() = manualReadingVersion ?: revision.value.toString()
        val unexpected = mutableListOf<String>()
        private val reader = proxy<ToolsManagementUiPort> { method ->
            when (method) {
                "getNetworkSearchEnabled", "getDeepSeekSearchPreferred" -> MutableStateFlow(false)
                "skillChanges" -> emptyFlow<Unit>()
                "serverChanges" -> combine(revision, MutableStateFlow(false)) { _, _ -> Unit }
                "servers", "presetSkills" -> emptyList<Any>()
                "installedPluginIds" -> listOf("plugin-$readingVersion")
                "githubConfigured" -> if (failLast) error("private inventory diagnostics") else false
                "readSkillDocument" -> throw SecurityException("Read permission denied")
                else -> unexpected(method)
            }
        }
        private val tools = object : ToolsManagementUiPort by reader {
            override suspend fun githubRepositories(): List<UiGitHubRepo> {
                if (failGithubListing) throw IOException("internal diagnostic")
                return listOf(UiGitHubRepo("owner/demo", "", true, "main"))
            }
            override suspend fun githubEntries(repoFullName: String, directory: String): List<UiGitHubEntry> {
                githubReadTargets += repoFullName to directory
                if (failGithubDirectory) throw IOException("internal diagnostic")
                return if (directory.isEmpty()) listOf(UiGitHubEntry("src", "src", true, 0))
                else listOf(UiGitHubEntry("readme.txt", "src/readme.txt", false, 12))
            }
            override suspend fun installedSkills(): List<UiSkillSnapshot> {
                reads++
                if (blockSkills) try { awaitCancellation() } finally { cancelled++ }
                if (failSkills || (failFirst && reads == 1)) throw IOException("private inventory diagnostics")
                return listOf(UiSkillSnapshot("skill-$readingVersion", "", false))
            }
        }
        private val server = proxy<AppServerUiPort> { method ->
            when (method) {
                "getTools" -> tools
                "noticesFor" -> emptyFlow<Any>()
                else -> unexpected(method)
            }
        }
        val vm = ToolsViewModel(server, ContextWrapper(null))
        val state get() = vm.state.value

        private fun unexpected(method: String): Nothing {
            unexpected += method
            error("Not an inventory read: " + method)
        }

        private inline fun <reified T> proxy(crossinline reply: (String) -> Any): T =
            Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
                reply(method.name)
            } as T
    }

    private fun observe(assertions: Inventory.() -> Unit) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val inventory = Inventory(this)
            try {
                inventory.assertions()
                check(inventory.unexpected.isEmpty()) { "No writes, authorizations or other commands expected" }
            } finally {
                inventory.vm.viewModelScope.cancel()
                advanceUntilIdle()
            }
        } finally {
            Dispatchers.resetMain()
        }
    }
}
