package com.labteto.dshmobile.local

import com.labteto.dshmobile.local.agent.LocalForegroundAction
import com.labteto.dshmobile.local.agent.subagentRunPolicy
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalAgentRunPolicyTest {
    @Test
    fun ordinaryReplyKeepsSharedRuntimeButHasNoExecutableCapabilities() {
        val policy = LocalForegroundAction.REPLY.policy

        assertFalse(policy.toolsEnabled)
        assertFalse(policy.allowToolExecution)
    }

    @Test
    fun explicitTaskKeepsExecutableCapabilities() {
        val policy = LocalForegroundAction.TASK.policy

        assertTrue(policy.toolsEnabled)
        assertTrue(policy.allowToolExecution)
    }

    @Test
    fun subagentToolsDoNotMarkAUserTurnOrGrantItForegroundRecovery() {
        assertTrue(subagentRunPolicy.toolsEnabled)
        assertTrue(subagentRunPolicy.allowToolExecution)
        assertNull(subagentRunPolicy.foregroundAction)
    }
}
