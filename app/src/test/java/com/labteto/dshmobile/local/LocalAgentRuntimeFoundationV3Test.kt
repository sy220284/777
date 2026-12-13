package com.labteto.dshmobile.local

import com.labteto.dshmobile.local.agent.LocalAgentModelStepRecovery
import com.labteto.dshmobile.local.agent.LocalAgentModelStepRecoveryPolicy
import com.labteto.dshmobile.local.agent.LocalAgentModelStepRuntime
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Test

class LocalAgentRuntimeFoundationV3Test {
    @Test
    fun modelStepRuntimeOwnsRetryAndRecoveryLifecycle() = runTest {
        val runtime = LocalAgentModelStepRuntime()
        var calls = 0
        var recoveries = 0
        val initial = listOf(buildJsonObject {
            put("role", "user")
            put("content", "原始请求")
        })

        val result = runtime.execute(
            initialMessages = initial,
            maxAttempts = 2,
            retryable = { it.message == "retry" },
            backoffMillis = { _, _ -> 0L },
            recoveryPolicy = LocalAgentModelStepRecoveryPolicy { error, active, _ ->
                if (error.message != "recover") {
                    null
                } else {
                    recoveries += 1
                    LocalAgentModelStepRecovery(
                        messages = active + buildJsonObject {
                            put("role", "user")
                            put("content", "恢复后继续")
                        },
                        reason = "test",
                    )
                }
            },
        ) { active ->
            calls += 1
            when (calls) {
                1 -> throw IllegalStateException("retry")
                2 -> throw IllegalStateException("recover")
                else -> active.size
            }
        }

        assertEquals(3, calls)
        assertEquals(1, recoveries)
        assertEquals(2, result)
    }

}
