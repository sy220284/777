package com.labteto.dshmobile.local.presentation

import com.labteto.dshmobile.local.model.LocalModelAuthKind
import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.local.model.LocalModelSelectionState
import com.labteto.dshmobile.uicontract.UiBalanceSearchTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The projection uses existing model state only. No credentials or provider calls. */
class SettingsBalanceSearchProjectionTest {
    private val deep = LocalModelProfile("deep", "deepseek-flash", "https://api.deepseek.com/v1", "DeepSeek")
    private val mini = LocalModelProfile("mini", "MiniMax-M3", "https://api.minimax.io/v1", "MiniMax")

    private fun state(profile: LocalModelProfile, vararg others: LocalModelProfile) =
        LocalHarnessSettingsState(
            loading = false, activeModelConfigured = true,
            modelSelection = LocalModelSelectionState(others.toList() + profile, profile.id),
        )

    @Test fun balancePointsOnlyToTheActualCardAndQuotaOfTheConfiguredAccount() {
        val deepSnapshot = state(deep, mini).toNeutralSnapshot()
        assertEquals(UiBalanceSearchTarget.DEEPSEEK, deepSnapshot.balanceSearchTarget)
        assertEquals(deep, deepSnapshot.deepSeekBalanceProfile)
        val miniSnapshot = state(mini, deep).toNeutralSnapshot()
        assertEquals(UiBalanceSearchTarget.MINIMAX, miniSnapshot.balanceSearchTarget)
        assertEquals(mini, miniSnapshot.miniMaxQuotaProfile)
        assertEquals(deep, miniSnapshot.deepSeekBalanceProfile)
        val another = deep.copy(id = "other")
        val differentCard = state(deep, another).toNeutralSnapshot()
        assertEquals(another, differentCard.deepSeekBalanceProfile)
        assertNull(differentCard.balanceSearchTarget)
    }

    @Test fun disconnectedLoadingOrFailedAccountsHaveNoDirectLookup() {
        for (profile in listOf(deep, mini)) {
            val saved = state(profile)
            assertNull(saved.copy(loading = true).toNeutralSnapshot().balanceSearchTarget)
            assertNull(saved.copy(error = "offline").toNeutralSnapshot().balanceSearchTarget)
            assertNull(saved.copy(activeModelConfigured = false).toNeutralSnapshot().balanceSearchTarget)
            assertNull(state(profile.copy(authKind = LocalModelAuthKind.CHATGPT_PLAN)).toNeutralSnapshot().balanceSearchTarget)
        }
        assertNull(LocalHarnessSettingsState(loading = false).toNeutralSnapshot().balanceSearchTarget)
    }

    @Test fun similarDomainsExplicitPortsAndNonOfficialPathsDoNotBecomeShortcuts() {
        val origin = "https://api.deepseek.com"
        for (suffix in listOf(".invalid/v1", ":443/v1", ":9443", "/custom", "/v1?proxy=x", "/v1#other")) {
            assertNull(suffix, state(deep.copy(baseUrl = origin + suffix)).toNeutralSnapshot().balanceSearchTarget)
        }
        assertNull(state(deep.copy(provider = "custom")).toNeutralSnapshot().balanceSearchTarget)
        assertNull(state(mini.copy(baseUrl = "https://api.minimax.io.invalid/v1")).toNeutralSnapshot().balanceSearchTarget)
        val completion = deep.copy(baseUrl = "$origin/v1/chat/completions")
        assertEquals(UiBalanceSearchTarget.DEEPSEEK, state(completion).toNeutralSnapshot().balanceSearchTarget)
    }
}
