package com.labteto.dshmobile.ui.screens.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class McpCredentialReviewTest {
    private val endpoint = "https://example.invalid/service?key=private"
    private val noNetwork: (String, () -> Unit) -> Unit = { _, _ -> error("Unexpected network request") }
    private val noRevoke: (String, String) -> Unit = { _, _ -> error("Unexpected revoke") }
    private val noClear: (String) -> Unit = { error("Unexpected clear") }

    @Test fun serviceLabelIsMaskedAndNeverFallsBackToEndpointOrArbitraryInput() {
        val review = McpCredentialReview(McpCredentialAction.REVOKE, "service-01", endpoint) { true }
        assertEquals("ser…01", review.serviceLabel)
        assertFalse(review.toString().contains("private"))
        for (bad in listOf("", endpoint, "abc?key=secret", "a\nb", "a".repeat(25))) {
            val invalid = McpCredentialReview(McpCredentialAction.CLEAR, bad, endpoint) { true }
            assertNull(invalid.serviceLabel)
            invalid.confirm(noNetwork, noRevoke, noClear)
        }
    }

    @Test fun dismissedOrReplacedTargetCannotDispatchEitherAction() {
        for (action in McpCredentialAction.entries) {
            val cancelled = McpCredentialReview(action, "service-01", endpoint) { true }
            cancelled.cancel()
            cancelled.confirm(noNetwork, noRevoke, noClear)
            var current = false
            val stale = McpCredentialReview(action, "service-01", endpoint) { current }
            stale.confirm(noNetwork, noRevoke, noClear)
            current = true
            stale.confirm(noNetwork, noRevoke, noClear)
        }
    }

    @Test fun localClearOnlyUsesTheServiceIdAndNeverRequestsNetworkAccess() {
        val called = mutableListOf<String>()
        val review = McpCredentialReview(McpCredentialAction.CLEAR, "service-01", "") { true }
        repeat(2) { review.confirm(noNetwork, noRevoke) { called.add(it) } }
        assertEquals(listOf("service-01"), called)
    }

    @Test fun revokeUsesExactEndpointAndConsumesPermissionReplyOnce() {
        val requests = mutableListOf<String>()
        val calls = mutableListOf<Pair<String, String>>()
        val review = McpCredentialReview(McpCredentialAction.REVOKE, "service-01", endpoint) { true }
        repeat(2) {
            review.confirm(
                { address, granted -> requests += address; granted(); granted() },
                { id, address -> calls += id to address },
                noClear,
            )
        }
        assertEquals(listOf(endpoint), requests)
        assertEquals(listOf("service-01" to endpoint), calls)
    }

    @Test fun delayedPermissionCannotOperateOnAChangedOrDismissedService() {
        for (cancel in listOf(false, true)) {
            var current = true
            lateinit var granted: () -> Unit
            val review = McpCredentialReview(McpCredentialAction.REVOKE, "service-01", endpoint) { current }
            review.confirm({ _, callback -> granted = callback }, noRevoke, noClear)
            if (cancel) review.cancel() else current = false
            granted()
            current = true
            granted()
        }
    }

    @Test fun missingEndpointBlocksRevokeBeforePermission() {
        McpCredentialReview(McpCredentialAction.REVOKE, "service-01", " ") { true }
            .confirm(noNetwork, noRevoke, noClear)
    }

    @Test fun localRemovalDoesNotProveThatTheServerInvalidatedAManualToken() {
        assertEquals("本机 MCP 凭据已清除。手动填写的令牌需到服务端另行撤销。", mcpRevocationFeedback(true))
    }

    @Test fun unconfirmedRevocationAndUnknownCleanupAreDifferentOutcomes() {
        assertEquals("本机 MCP 凭据已清除，服务端未确认撤销。请到服务账户页核实。", mcpRevocationFeedback(false))
        assertEquals("MCP 凭据清理结果未确认。请检查本机凭据和服务端授权状态。", mcpRevocationFeedback(null))
    }
}
