package com.labteto.dshmobile.local

import com.labteto.dshmobile.local.model.LocalModelDelta
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepSeekClientTest {
    private val client = DeepSeekClient(OkHttpClient(), Json { ignoreUnknownKeys = true })


    @Test
    fun deepSeekOutputBudgetReachesWireInStreamingAndNonStreaming() = runBlocking {
        val seen = mutableListOf<String>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val body = Buffer().also { chain.request().body?.writeTo(it) }.readUtf8()
            seen += body
            val stream = Json.parseToJsonElement(body).jsonObject["stream"]?.jsonPrimitive?.content == "true"
            val responseBody = if (stream) {
                """data: {"choices":[{"delta":{"content":"OK"},"finish_reason":"stop"}]}""" + "\n" +
                    "data: [DONE]\n"
            } else {
                """{"choices":[{"message":{"role":"assistant","content":"OK"},"finish_reason":"stop"}]}"""
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK")
                .body(responseBody.toResponseBody(
                    (if (stream) "text/event-stream" else "application/json").toMediaType(),
                )).build()
        }.build()
        val transport = DeepSeekClient(http, Json { ignoreUnknownKeys = true })
        val history = listOf(buildJsonObject { put("role", "user"); put("content", "test") })
        transport.complete(
            apiKey = "test", baseUrl = "https://api.deepseek.com",
            model = "deepseek-flash", messages = history, tools = JsonArray(emptyList()),
            reasoningEffort = "none", temperature = 0.7, maxTokens = 32_768,
        )
        val noThinking = Json.parseToJsonElement(seen.last()).jsonObject
        assertEquals("32768", noThinking["max_tokens"]?.jsonPrimitive?.content)
        assertEquals("0.7", noThinking["temperature"]?.jsonPrimitive?.content)
        transport.completeStreaming(
            apiKey = "test", baseUrl = "https://api.deepseek.com/v1",
            model = "deepseek-v4-pro", messages = history, tools = JsonArray(emptyList()),
            reasoningEffort = "high", temperature = 0.7, maxTokens = 131_072,
        )
        val thinking = Json.parseToJsonElement(seen.last()).jsonObject
        assertEquals("131072", thinking["max_tokens"]?.jsonPrimitive?.content)
        assertEquals("enabled", thinking["thinking"]?.jsonObject?.get("type")?.jsonPrimitive?.content)
        assertFalse("temperature has no effect with DeepSeek thinking", thinking.containsKey("temperature"))
        transport.complete(
            apiKey = "test", baseUrl = "https://proxy.example/v1",
            model = "deepseek-flash", messages = history, tools = JsonArray(emptyList()),
            reasoningEffort = "high", maxTokens = 131_072,
        )
        val proxy = Json.parseToJsonElement(seen.last()).jsonObject
        assertFalse(proxy.containsKey("max_tokens"))
        assertFalse(proxy.containsKey("thinking"))
        assertEquals("high", proxy["reasoning_effort"]?.jsonPrimitive?.content)
    }

    @Test
    fun chatCompletionsReassemblesMultilineEventAndAdjacentDone() = runBlocking {
        val response = "data: {\"choices\":[\n" +
            "data: {\"delta\":{\"content\":\"跨行成功\"},\"finish_reason\":\"stop\"}]}\n" +
            "data: [DONE]\n"
        val transport = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK")
                .body(response.toResponseBody("text/event-stream".toMediaType())).build()
        }.build()
        val reply = DeepSeekClient(transport, Json { ignoreUnknownKeys = true }).completeStreaming(
            apiKey = "mock-token", baseUrl = "https://example.com/v1", model = "model",
            messages = listOf(buildJsonObject {
                put("role", "user")
                put("content", "检查分帧")
            }), tools = JsonArray(emptyList()),
        )
        assertEquals("跨行成功", reply.content)
    }

    @Test
    fun invalidChatCompletionsFieldTypeReturnsCorrectableProtocolError() = runBlocking {
        val response = "data: {\"choices\":[{\"delta\":{\"reasoning_details\":[{\"index\":[],\"text\":\"x\"}]}}]}\n" +
            "data: [DONE]\n"
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK")
                .body(response.toResponseBody("text/event-stream".toMediaType())).build()
        }.build()
        val error = runCatching {
            DeepSeekClient(http, Json { ignoreUnknownKeys = true }).completeStreaming(
                apiKey = "test", baseUrl = "https://api.deepseek.com/v1", model = "deepseek-flash",
                messages = listOf(buildJsonObject { put("role", "user"); put("content", "查询") }),
                tools = JsonArray(emptyList()),
            )
        }.exceptionOrNull() as? LocalModelException
        assertEquals("MODEL_STREAM_PROTOCOL", error?.code)
        assertEquals(com.labteto.dshmobile.local.model.LocalModelAdmissionState.ADMITTED, error?.admissionState)
        assertTrue(error?.continuationEligible == true)
        assertFalse(error?.retryable ?: true)
        assertFalse(error?.cause?.message.orEmpty().contains("reasoning_details"))
    }

    @Test
    fun reasoningOverrideMatchesEachProviderWireContract() = runBlocking {
        val requests = mutableListOf<String>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            requests += Buffer().also { chain.request().body?.writeTo(it) }.readUtf8()
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(
                    """{"choices":[{"message":{"role":"assistant","content":"OK"},"finish_reason":"stop"}]}"""
                        .toResponseBody("application/json".toMediaType()),
                )
                .build()
        }.build()
        val testClient = DeepSeekClient(http, Json { ignoreUnknownKeys = true })
        val history = listOf(buildJsonObject {
            put("role", "user")
            put("content", "test")
        })
        testClient.complete(
            apiKey = "test", baseUrl = "https://api.deepseek.com", model = "deepseek-flash",
            messages = history, tools = JsonArray(emptyList()), reasoningEffort = "none",
        )
        val deepSeekPayload = Json.parseToJsonElement(requests.last()).jsonObject
        assertEquals("disabled", deepSeekPayload["thinking"]?.jsonObject
            ?.get("type")?.jsonPrimitive?.content)
        assertFalse(deepSeekPayload.containsKey("reasoning_effort"))

        testClient.complete(
            apiKey = "test", baseUrl = "https://api.deepseek.com", model = "deepseek-flash",
            messages = history, tools = JsonArray(emptyList()), reasoningEffort = "high",
        )
        val enabledDeepSeekPayload = Json.parseToJsonElement(requests.last()).jsonObject
        assertEquals("enabled", enabledDeepSeekPayload["thinking"]?.jsonObject
            ?.get("type")?.jsonPrimitive?.content)
        assertEquals("high", enabledDeepSeekPayload["reasoning_effort"]?.jsonPrimitive?.content)

        for (effort in listOf("low", "max")) {
            testClient.complete(
                apiKey = "test", baseUrl = "https://api.deepseek.com", model = "deepseek-flash",
                messages = history, tools = JsonArray(emptyList()), reasoningEffort = effort,
            )
            val request = Json.parseToJsonElement(requests.last()).jsonObject
            assertEquals("enabled", request["thinking"]?.jsonObject?.get("type")?.jsonPrimitive?.content)
            assertEquals(effort, request["reasoning_effort"]?.jsonPrimitive?.content)
        }

        testClient.complete(
            apiKey = "test", baseUrl = "https://api.openai.com/v1", model = "gpt-5.6-sol",
            messages = history, tools = JsonArray(emptyList()), reasoningEffort = "high",
        )
        val openAiPayload = Json.parseToJsonElement(requests.last()).jsonObject
        assertFalse("OpenAI Chat rejects DeepSeek thinking", openAiPayload.containsKey("thinking"))
        assertEquals("high", openAiPayload["reasoning_effort"]?.jsonPrimitive?.content)
    }

    @Test
    fun streamingDeepSeekModesUseTheSameNativeContract() = runBlocking {
        val requests = mutableListOf<String>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            requests += Buffer().also { chain.request().body?.writeTo(it) }.readUtf8()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(
                    ("data: {\"choices\":[{\"delta\":{\"content\":\"OK\"},\"finish_reason\":\"stop\"}]}\n" +
                        "data: [DONE]\n").toResponseBody("text/event-stream".toMediaType()),
                ).build()
        }.build()
        val testClient = DeepSeekClient(http, Json { ignoreUnknownKeys = true })
        listOf("none", "high").forEach { effort ->
            val reply = testClient.completeStreaming(apiKey = "test", baseUrl = "https://api.deepseek.com",
                model = "deepseek-flash", messages = listOf(buildJsonObject {
                    put("role", "user"); put("content", "test")
                }), tools = JsonArray(emptyList()), reasoningEffort = effort)
            assertEquals("OK", reply.content)
            val payload = Json.parseToJsonElement(requests.last()).jsonObject
            assertEquals(if (effort == "none") "disabled" else "enabled",
                payload["thinking"]!!.jsonObject["type"]!!.jsonPrimitive.content)
            if (effort == "none") assertFalse(payload.containsKey("reasoning_effort"))
            else assertEquals("high", payload["reasoning_effort"]!!.jsonPrimitive.content)
        }
    }

    @Test
    fun parsesToolCallAndReasoning() {
        val reply = client.parse(
            """
            {
              "choices": [{
                "message": {
                  "role": "assistant",
                  "content": null,
                  "reasoning_content": "先检查目录",
                  "tool_calls": [{
                    "id": "call-1",
                    "type": "function",
                    "function": {"name": "list_files", "arguments": "{\"path\":\".\"}"}
                  }]
                }
              }]
            }
            """.trimIndent(),
        )

        assertEquals("先检查目录", reply.reasoning)
        assertEquals("list_files", reply.toolCalls.single().name)
        assertEquals(".", reply.toolCalls.single().arguments["path"]?.toString()?.trim('"'))
    }

    @Test
    fun streamsTextReasoningAndToolArguments() = runBlocking {
        val body = listOf(
            "data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"先查\",\"content\":\"好\"}}]}",
            "data: {\"choices\":[{\"delta\":{\"content\":\"的\",\"tool_calls\":[{\"index\":0,\"id\":\"call-1\",\"function\":{\"name\":\"read\",\"arguments\":\"{\\\"path\\\":\"}}]}}]}",
            "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"function\":{\"arguments\":\"\\\"a.txt\\\"}\"}}]}}]}",
            "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"tool_calls\"}],\"usage\":{\"prompt_tokens\":100,\"prompt_cache_hit_tokens\":80,\"prompt_cache_miss_tokens\":20,\"completion_tokens\":12}}",
            "data: [DONE]",
        ).joinToString("\n")
        var requestBody = ""
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            requestBody = Buffer().also { chain.request().body?.writeTo(it) }.readUtf8()
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(body.toResponseBody("text/event-stream".toMediaType()))
                .build()
        }.build()
        val streamingClient = DeepSeekClient(http, Json { ignoreUnknownKeys = true })
        val deltas = mutableListOf<LocalModelDelta>()

        val reply = streamingClient.completeStreaming(
            apiKey = "test",
            baseUrl = "https://example.com",
            model = "deepseek-chat",
            messages = listOf(buildJsonObject { put("role", "user"); put("content", "test") }),
            temperature = 0.85,
            onDelta = { deltas += it },
        )

        assertEquals("好的", reply.content)
        assertEquals("先查", reply.reasoning)
        assertEquals("read", reply.toolCalls.single().name)
        assertEquals("a.txt", reply.toolCalls.single().arguments["path"]?.toString()?.trim('"'))
        assertTrue(deltas.any { it.content == "好" && it.reasoning == "先查" })
        assertEquals(100L, reply.usage.promptTokens)
        assertEquals(80L, reply.usage.cacheHitTokens)
        assertEquals(20L, reply.usage.cacheMissTokens)
        assertEquals(12L, reply.usage.completionTokens)
        assertTrue(reply.usage.reported)
        assertTrue(requestBody.contains("\"stream_options\":{\"include_usage\":true}"))
        assertTrue(requestBody.contains("\"temperature\":0.85"))
    }

    @Test
    fun capturesUsageBeforeSkippingEmptyChoicesChunk() = runBlocking {
        val body = listOf(
            "data: {\"choices\":[{\"delta\":{\"content\":\"完成\"}}]}",
            "data: {\"choices\":[],\"usage\":{\"prompt_tokens\":50,\"prompt_cache_hit_tokens\":10,\"prompt_cache_miss_tokens\":40,\"completion_tokens\":5}}",
            "data: [DONE]",
        ).joinToString("\n")
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(body.toResponseBody("text/event-stream".toMediaType()))
                .build()
        }.build()
        val streamingClient = DeepSeekClient(http, Json { ignoreUnknownKeys = true })

        val reply = streamingClient.completeStreaming(
            apiKey = "test",
            baseUrl = "https://example.com",
            model = "deepseek-chat",
            messages = listOf(buildJsonObject { put("role", "user"); put("content", "test") }),
        )

        assertEquals("完成", reply.content)
        assertEquals(50L, reply.usage.promptTokens)
        assertEquals(10L, reply.usage.cacheHitTokens)
        assertEquals(40L, reply.usage.cacheMissTokens)
        assertEquals(5L, reply.usage.completionTokens)
        assertTrue(reply.usage.reported)
    }

    @Test
    fun parsesDeepSeekUsageAndCacheBreakdown() {
        val reply = client.parse(
            """
            {
              "choices": [{
                "message": {
                  "role": "assistant",
                  "content": "完成"
                }
              }],
              "usage": {
                "prompt_tokens": 1000,
                "prompt_cache_hit_tokens": 800,
                "prompt_cache_miss_tokens": 200,
                "completion_tokens": 120,
                "completion_tokens_details": {
                  "reasoning_tokens": 60
                }
              }
            }
            """.trimIndent(),
        )

        assertEquals(1000L, reply.usage.promptTokens)
        assertEquals(800L, reply.usage.cacheHitTokens)
        assertEquals(200L, reply.usage.cacheMissTokens)
        assertEquals(120L, reply.usage.completionTokens)
        assertEquals(60L, reply.usage.reasoningTokens)
        assertEquals(true, reply.usage.reported)
    }

    @Test
    fun normalizesNullAssistantContentForToolReplay() {
        val reply = client.parse(
            """
            {
              "choices": [{
                "message": {
                  "role": "assistant",
                  "content": null,
                  "reasoning_content": "需要先读取文件",
                  "tool_calls": [{
                    "id": "call-1",
                    "type": "function",
                    "function": {"name": "read", "arguments": "{\"path\":\"a.txt\"}"}
                  }]
                }
              }]
            }
            """.trimIndent(),
        )

        assertEquals("", reply.message["content"]?.jsonPrimitive?.content)
        assertEquals("需要先读取文件", reply.message["reasoning_content"]?.jsonPrimitive?.content)
        assertEquals("read", reply.toolCalls.single().name)
    }

    @Test
    fun omitsToolChoiceForOfficialDeepSeekThinkingModels() {
        assertFalse(shouldSendToolChoice("https://api.deepseek.com", "deepseek-flash"))
        assertFalse(shouldSendToolChoice("https://api.deepseek.com/v1", "deepseek-v4-pro"))
        assertTrue(shouldSendToolChoice("https://api.deepseek.com", "deepseek-chat"))
        assertTrue(shouldSendToolChoice("https://proxy.example.com/v1", "deepseek-flash"))
    }

    @Test
    fun extractsProviderErrorAcrossCompatibleShapes() {
        val json = Json { ignoreUnknownKeys = true }
        assertEquals(
            "reasoning_content must be passed back",
            providerErrorDetail("""{"error":{"message":"reasoning_content must be passed back"}}""", json),
        )
        assertEquals(
            "bad request",
            providerErrorDetail("""{"message":"bad request"}""", json),
        )
    }


    @Test
    fun gpt6SolToolCallingUsesNoReasoningInChatCompletions() = runBlocking {
        val body = listOf(
            "data: {\"choices\":[{\"delta\":{\"content\":\"完成\"}}]}",
            "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}",
            "data: [DONE]",
        ).joinToString("\n")
        var requestBody = ""
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            requestBody = Buffer().also { chain.request().body?.writeTo(it) }.readUtf8()
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(body.toResponseBody("text/event-stream".toMediaType()))
                .build()
        }.build()
        val streamingClient = DeepSeekClient(http, Json { ignoreUnknownKeys = true })

        streamingClient.completeStreaming(
            apiKey = "test",
            baseUrl = "https://api.openai.com/v1",
            model = "gpt-6-sol",
            messages = listOf(buildJsonObject { put("role", "user"); put("content", "test") }),
        )

        assertTrue(requestBody.contains("\"reasoning_effort\":\"none\""))
        assertTrue(requestBody.contains("\"tool_choice\":\"auto\""))
    }

    @Test
    fun gpt6SolChatSamplingDisablesReasoningEvenWithoutTools() = runBlocking {
        val body = listOf(
            "data: {\"choices\":[{\"delta\":{\"content\":\"完成\"}}]}",
            "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}",
            "data: [DONE]",
        ).joinToString("\n")
        var requestBody = ""
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            requestBody = Buffer().also { chain.request().body?.writeTo(it) }.readUtf8()
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(body.toResponseBody("text/event-stream".toMediaType()))
                .build()
        }.build()
        val streamingClient = DeepSeekClient(http, Json { ignoreUnknownKeys = true })

        streamingClient.completeStreaming(
            apiKey = "test",
            baseUrl = "https://api.openai.com/v1",
            model = "gpt-6-sol",
            messages = listOf(buildJsonObject { put("role", "user"); put("content", "test") }),
            tools = kotlinx.serialization.json.JsonArray(emptyList()),
            temperature = 0.85,
        )

        assertTrue(requestBody.contains("\"reasoning_effort\":\"none\""))
        assertTrue(requestBody.contains("\"temperature\":0.85"))
        assertFalse(requestBody.contains("\"tools\""))
    }

    @Test
    fun gpt6AstraReturnsExplicitUnsupportedErrorForWorkTools() = runBlocking {
        val error = runCatching {
            client.complete(
                apiKey = "test",
                baseUrl = "https://api.openai.com/v1",
                model = "gpt-6-astra",
                messages = listOf(buildJsonObject { put("role", "user"); put("content", "test") }),
            )
        }.exceptionOrNull() as? LocalModelException

        assertEquals("MODEL_TOOL_CALLING_UNSUPPORTED", error?.code)
        assertTrue(error?.message.orEmpty().contains("Responses API"))
    }


    @Test
    fun socketReadResetAfterValidDeltaDoesNotReplayOrLoseErrorClassification() = runBlocking {
        assertResetAfterFrame(
            """data: {"choices":[{"delta":{"content":"半截"}}]}""" + "\n\n",
            com.labteto.dshmobile.local.model.LocalModelCompletionReason.INTERRUPTED,
        )
    }

    @Test
    fun resetAfterAnUndelimitedDeltaRetainsTextAndHonorsOnlyExplicitFinish() = runBlocking {
        assertResetAfterFrame(
            """data: {"choices":[{"delta":{"content":"半截"}}]}""" + "\n",
            com.labteto.dshmobile.local.model.LocalModelCompletionReason.INTERRUPTED,
        )
        assertResetAfterFrame(
            """data: {"choices":[{"delta":{"content":"半截"},"finish_reason":"stop"}]}""" + "\r",
            com.labteto.dshmobile.local.model.LocalModelCompletionReason.COMPLETED,
        )
    }

    private suspend fun assertResetAfterFrame(
        partial: String,
        expected: com.labteto.dshmobile.local.model.LocalModelCompletionReason,
    ) {
        var attempts = 0
        val responseBody = object : okhttp3.ResponseBody() {
            override fun contentType() = "text/event-stream".toMediaType()
            override fun contentLength(): Long = -1L
            override fun source(): okio.BufferedSource = object : okio.Source {
                val unread = Buffer().writeUtf8(partial)
                override fun read(sink: Buffer, byteCount: Long): Long =
                    if (unread.size > 0L) unread.read(sink, byteCount)
                    else throw java.io.IOException("simulated connection reset")
                override fun timeout(): okio.Timeout = okio.Timeout.NONE
                override fun close() {}
            }.buffer()
        }
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            attempts++
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(responseBody).build()
        }.build()
        val observed = mutableListOf<String>()
        val reply = run {
            DeepSeekClient(http, Json { ignoreUnknownKeys = true }).completeStreaming(
                apiKey = "test",
                baseUrl = "https://example.com",
                model = "deepseek-chat",
                messages = listOf(buildJsonObject {
                    put("role", "user"); put("content", "test")
                }),
                tools = JsonArray(emptyList()),
                onDelta = { observed += it.content },
            )
        }

        assertEquals(expected, reply.completionReason)
        assertEquals("半截", reply.content)
        assertEquals(listOf("半截"), observed)
        assertEquals(1, attempts)
    }

    @Test
    fun truncatedSseAfterAdmissionIsNotBlindlyReplayed() = runBlocking {
        val body = "data: {\"choices\":[{\"delta\":{\"content\":\"半截\"}}]}"
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(body.toResponseBody("text/event-stream".toMediaType()))
                .build()
        }.build()
        val streamingClient = DeepSeekClient(http, Json { ignoreUnknownKeys = true })

        val reply = run {
            streamingClient.completeStreaming(
                apiKey = "test",
                baseUrl = "https://example.com",
                model = "deepseek-chat",
                messages = listOf(buildJsonObject { put("role", "user"); put("content", "test") }),
            )
        }

        assertEquals(com.labteto.dshmobile.local.model.LocalModelCompletionReason.INTERRUPTED, reply.completionReason)
        assertEquals("半截", reply.content)
    }

    @Test
    fun malformedSseFrameAfterAdmissionIsNotBlindlyReplayed() = runBlocking {
        val body = "data: {not-json"
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(body.toResponseBody("text/event-stream".toMediaType()))
                .build()
        }.build()
        val streamingClient = DeepSeekClient(http, Json { ignoreUnknownKeys = true })

        val error = runCatching {
            streamingClient.completeStreaming(
                apiKey = "test",
                baseUrl = "https://example.com",
                model = "deepseek-chat",
                messages = listOf(buildJsonObject { put("role", "user"); put("content", "test") }),
            )
        }.exceptionOrNull() as? LocalModelException

        assertEquals("MODEL_STREAM_PROTOCOL", error?.code)
        assertFalse(error?.retryable ?: true)
    }

    @Test
    fun doneWithoutFinishReasonIsInterruptedNotSuccessful() = runBlocking {
        val body = listOf(
            """data: {"choices":[{"delta":{"content":"仍在生成"}}]}""",
            "data: [DONE]",
        ).joinToString("\n")
        var attempts = 0
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            attempts++
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK")
                .body(body.toResponseBody("text/event-stream".toMediaType())).build()
        }.build()
        val reply = DeepSeekClient(http, Json { ignoreUnknownKeys = true }).completeStreaming(
            apiKey = "test", baseUrl = "https://example.com", model = "deepseek-chat",
            messages = listOf(buildJsonObject { put("role", "user"); put("content", "test") }),
        )
        assertEquals(com.labteto.dshmobile.local.model.LocalModelCompletionReason.INTERRUPTED, reply.completionReason)
        assertEquals("仍在生成", reply.content)
        assertTrue(reply.toolCalls.isEmpty())
        assertEquals(1, attempts)
    }

    @Test
    fun terminalFinishReasonMayCloseStreamWithoutDoneMarker() = runBlocking {
        val body = listOf(
            "data: {\"choices\":[{\"delta\":{\"content\":\"完成\"}}]}",
            "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}",
        ).joinToString("\n")
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(body.toResponseBody("text/event-stream".toMediaType()))
                .build()
        }.build()
        val streamingClient = DeepSeekClient(http, Json { ignoreUnknownKeys = true })

        val reply = streamingClient.completeStreaming(
            apiKey = "test",
            baseUrl = "https://example.com",
            model = "deepseek-chat",
            messages = listOf(buildJsonObject { put("role", "user"); put("content", "test") }),
        )

        assertEquals("完成", reply.content)
    }


    @Test
    fun emptySuccessfulResponseAfterAdmissionIsNotBlindlyReplayed() = runBlocking {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("".toResponseBody("text/event-stream".toMediaType()))
                .build()
        }.build()
        val streamingClient = DeepSeekClient(http, Json { ignoreUnknownKeys = true })

        val error = runCatching {
            streamingClient.completeStreaming(
                apiKey = "test",
                baseUrl = "https://example.com",
                model = "deepseek-chat",
                messages = listOf(buildJsonObject { put("role", "user"); put("content", "test") }),
            )
        }.exceptionOrNull() as? LocalModelException

        assertEquals("MODEL_STREAM_INTERRUPTED_AFTER_ADMISSION", error?.code)
        assertFalse(error?.retryable ?: true)
    }

    @Test
    fun malformedNonSseFallbackAfterAdmissionIsNotBlindlyReplayed() = runBlocking {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("{not-json".toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
        val streamingClient = DeepSeekClient(http, Json { ignoreUnknownKeys = true })

        val error = runCatching {
            streamingClient.completeStreaming(
                apiKey = "test",
                baseUrl = "https://example.com",
                model = "deepseek-chat",
                messages = listOf(buildJsonObject { put("role", "user"); put("content", "test") }),
            )
        }.exceptionOrNull() as? LocalModelException

        assertEquals("MODEL_STREAM_PROTOCOL", error?.code)
        assertFalse(error?.retryable ?: true)
    }

    @Test
    fun outputLimitRetainsTextAndReportedUsageWithoutParsingHalfTool() {
        val reply = client.parse("""{"choices":[{"finish_reason":"length","message":{"role":"assistant","content":"第一段","tool_calls":[{"id":"c","type":"function","function":{"name":"write","arguments":"{"}}]}}],"usage":{"prompt_tokens":7,"completion_tokens":11,"total_tokens":18}}""")
        assertEquals(com.labteto.dshmobile.local.model.LocalModelCompletionReason.OUTPUT_LIMIT, reply.completionReason)
        assertEquals("length", reply.rawStopReason)
        assertEquals("第一段", reply.content)
        assertTrue(reply.toolCalls.isEmpty())
        assertFalse(reply.message.containsKey("tool_calls"))
        assertEquals(11L, reply.usage.completionTokens)
        assertTrue(reply.usage.reported)
    }

    @Test
    fun lengthWithOnlyHalfToolRetainsTerminalAndUsageWithoutFakeBody() {
        val reply = client.parse("""{"choices":[{"finish_reason":"length","message":{"role":"assistant","content":null,"tool_calls":[{"id":"c","function":{"name":"write","arguments":"{"}}]}}],"usage":{"prompt_tokens":3,"completion_tokens":9}}""")
        assertEquals(com.labteto.dshmobile.local.model.LocalModelCompletionReason.OUTPUT_LIMIT, reply.completionReason)
        assertTrue(reply.content.isNullOrBlank())
        assertTrue(reply.toolCalls.isEmpty())
        assertEquals(9L, reply.usage.completionTokens)
        assertTrue(reply.usage.reported)
    }

}
