package com.labteto.dshmobile.local.model

import android.content.SharedPreferences
import com.labteto.dshmobile.persistence.CorruptPersistedJsonException
import java.lang.reflect.Proxy
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LocalModelProfileStoreRecoveryTest {
    @Test fun credentialBindingSurvivesProfileStorageAndSeparatesRekeyedRecoveryRoutes() {
        val fixture = fakePreferences()
        val store = LocalModelProfileStore(fixture.preferences, Json { ignoreUnknownKeys = true })
        fun read(binding: String): LocalModelProfile {
            fixture.values[LocalModelConfigContract.KEY_PROFILES_V3] =
                """[{"id":"same-profile","model":"model","baseUrl":"https://api.example/v1","credentialBinding":"$binding"}]"""
            return store.read().single()
        }
        val first = read("binding-a")
        val second = read("binding-b")
        org.junit.Assert.assertNotEquals("同id更换凭据必须隔离私有重放与恢复", first.routeFingerprint(), second.routeFingerprint())
        org.junit.Assert.assertTrue(store.encode(listOf(first)).contains("binding-a"))
    }

    @Test
    fun firstWriteAlreadyHasRecoverableBackup() {
        val fixture = fakePreferences()
        val store = LocalModelProfileStore(
            preferences = fixture.preferences,
            json = Json { ignoreUnknownKeys = true },
        )
        val profile = LocalModelProfile("profile-a", "model-a", "https://a.example/v1")

        store.write(listOf(profile))
        fixture.values[LocalModelConfigContract.KEY_PROFILES_V3] = "{broken-primary"

        assertEquals(listOf(profile), store.read())
    }

    @Test
    fun corruptPrimaryRecoversPreviousValidProfiles() {
        val fixture = fakePreferences()
        val store = LocalModelProfileStore(
            preferences = fixture.preferences,
            json = Json { ignoreUnknownKeys = true },
        )
        val first = LocalModelProfile("profile-a", "model-a", "https://a.example/v1")
        val second = LocalModelProfile("profile-b", "model-b", "https://b.example/v1")

        store.write(listOf(first))
        store.write(listOf(second))
        fixture.values[LocalModelConfigContract.KEY_PROFILES_V3] = "{broken-primary"

        assertEquals(listOf(first), store.read())
    }

    @Test
    fun committedRemovalDoesNotRestoreDeletedProfile() {
        val fixture = fakePreferences()
        val store = LocalModelProfileStore(
            preferences = fixture.preferences,
            json = Json { ignoreUnknownKeys = true },
        )
        val first = LocalModelProfile("profile-a", "model-a", "https://a.example/v1")
        val second = LocalModelProfile("profile-b", "model-b", "https://b.example/v1")

        store.write(listOf(first, second))
        store.writeAfterRemoval(listOf(second))
        fixture.values[LocalModelConfigContract.KEY_PROFILES_V3] = "{broken-primary"

        assertEquals(listOf(second), store.read())
    }

    @Test
    fun corruptPrimaryWithoutBackupFailsInsteadOfBecomingEmpty() {
        val fixture = fakePreferences()
        fixture.values[LocalModelConfigContract.KEY_PROFILES_V3] = "{broken-primary"
        val store = LocalModelProfileStore(
            preferences = fixture.preferences,
            json = Json { ignoreUnknownKeys = true },
        )

        assertThrows(CorruptPersistedJsonException::class.java) {
            store.read()
        }
    }

    @Test
    fun malformedProfileInOtherwiseValidJsonRecoversWholePreviousSnapshot() {
        val fixture = fakePreferences()
        val store = LocalModelProfileStore(fixture.preferences, Json { ignoreUnknownKeys = true })
        val previous = LocalModelProfile("plan", "gpt", "https://api.openai.com/v1",
            authKind = LocalModelAuthKind.CHATGPT_PLAN, protocol = LocalModelProtocol.RESPONSES)
        store.write(listOf(previous))
        val malformed = listOf(
            """{"id":"valid","model":"safe","baseUrl":"https://safe.example/v1"}""",
            """{"id":"missing-url","model":"must-not-vanish"}""",
        ).joinToString(",", prefix = "[", postfix = "]")
        fixture.values[LocalModelConfigContract.KEY_PROFILES_V3] = malformed

        assertEquals(listOf(previous), store.read())
        // Writing a new choice cannot turn a partially parsed document into permanent data loss.
        val next = LocalModelProfile("next", "next", "https://next.example/v1")
        store.write(listOf(previous, next))
        assertEquals(listOf(previous, next), store.read())
    }

    @Test
    fun unknownExplicitAuthOrProtocolFallsBackWithoutChangingCredentialIdentity() {
        val fixture = fakePreferences()
        val store = LocalModelProfileStore(fixture.preferences, Json { ignoreUnknownKeys = true })
        val original = LocalModelProfile("plan", "gpt", "https://api.openai.com/v1",
            authKind = LocalModelAuthKind.CHATGPT_PLAN, protocol = LocalModelProtocol.RESPONSES)
        store.write(listOf(original))
        val brokenAuth = """[{"id":"plan","model":"gpt","baseUrl":"https://api.openai.com/v1",
            "authKind":"UNRECOGNIZED_FUTURE_AUTH"}]""".replace("\n", "")
        fixture.values[LocalModelConfigContract.KEY_PROFILES_V3] = brokenAuth
        assertEquals(listOf(original), store.read())

        val brokenProtocol = """[{"id":"custom","model":"custom","baseUrl":"https://custom.example/v1",
            "authKind":"API_KEY","protocol":"UNRECOGNIZED_FUTURE_TRANSPORT"}]""".replace("\n", "")
        fixture.values[LocalModelConfigContract.KEY_PROFILES_V3] = brokenProtocol
        assertEquals(listOf(original), store.read())
    }

    @Test
    fun malformedProfileWithoutBackupFailsBeforeReplacingUserConfiguration() {
        val fixture = fakePreferences()
        val raw = """[{"id":"partial","model":"kept-name"}]"""
        fixture.values[LocalModelConfigContract.KEY_PROFILES_V3] = raw
        val store = LocalModelProfileStore(fixture.preferences, Json)
        assertThrows(CorruptPersistedJsonException::class.java) { store.read() }
        assertEquals(raw, fixture.values[LocalModelConfigContract.KEY_PROFILES_V3])
        assertThrows(CorruptPersistedJsonException::class.java) {
            store.write(listOf(LocalModelProfile("new", "new", "https://new.example/v1")))
        }
        assertEquals(raw, fixture.values[LocalModelConfigContract.KEY_PROFILES_V3])
    }

    @Test
    fun legacyMissingAuthAndProtocolStillDefaultsToApiKeyChatCompletions() {
        val fixture = fakePreferences()
        val raw = """[{"id":"legacy","model":"custom","baseUrl":"https://legacy.example/v1"}]"""
        fixture.values[LocalModelConfigContract.KEY_PROFILES_V2] = raw
        val store = LocalModelProfileStore(fixture.preferences, Json)
        val entry = store.read().single()
        assertEquals("legacy", entry.id)
        assertEquals(LocalModelAuthKind.API_KEY, entry.authKind)
        assertEquals(LocalModelProtocol.CHAT_COMPLETIONS, entry.protocol)
    }

    @Test
    fun failedConfigurationCommitRestoresMemoryAndDoesNotAdvanceTransaction() {
        var failNext = false
        val fixture = fakePreferences { if (failNext) { failNext = false; false } else true }
        val store = LocalModelProfileStore(fixture.preferences, Json)
        val old = LocalModelProfile("old", "old-model", "https://old.example/v1")
        val next = LocalModelProfile("next", "next-model", "https://next.example/v1")
        store.commitConfiguration(listOf(old), old, "confirmed")
        val before = store.configurationSnapshot()
        failNext = true
        assertThrows(java.io.IOException::class.java) { store.commitConfiguration(listOf(next), next, "failed") }
        assertEquals(before, store.configurationSnapshot())
        assertEquals(listOf(old), store.read())
        assertEquals("confirmed", store.transactionId())
        assertEquals(old, store.active(old.model, old.baseUrl))
    }

    @Test
    fun configurationAndActiveSelectionAreCommittedTogetherAndRemovalBackupCannotResurrect() {
        var commits = 0
        val fixture = fakePreferences { commits++; true }
        val store = LocalModelProfileStore(fixture.preferences, Json)
        val first = LocalModelProfile("first", "first", "https://first.example/v1")
        val second = LocalModelProfile("second", "second", "https://second.example/v1")
        store.commitConfiguration(listOf(first, second), first, "first-transaction")
        commits = 0
        store.commitConfiguration(listOf(second), second, "remove-transaction")
        assertEquals(1, commits)
        fixture.values[LocalModelConfigContract.KEY_PROFILES_V3] = "{broken"
        assertEquals(listOf(second), store.read())
        assertEquals(second, store.active(second.model, second.baseUrl))
    }

    @Test
    fun committedUnconfiguredStateCannotReopenAnUnselectedApiKeyByDefaultUrl() {
        val fixture = fakePreferences()
        val store = LocalModelProfileStore(fixture.preferences, Json)
        val api = LocalModelProfile("api", LocalModelConfigContract.DEFAULT_MODEL, LocalModelConfigContract.DEFAULT_BASE_URL)
        val plan = LocalModelProfile("plan", "gpt", "https://api.openai.com/v1",
            authKind = LocalModelAuthKind.CHATGPT_PLAN, protocol = LocalModelProtocol.RESPONSES)
        store.commitConfiguration(listOf(api, plan), plan, "selected")
        store.commitConfiguration(listOf(api), null, "plan-retired")
        val reloaded = LocalModelProfileStore(fixture.preferences, Json)
        assertEquals(listOf(api), reloaded.read())
        assertEquals(null, reloaded.active(api.model, api.baseUrl))
        reloaded.commitConfiguration(listOf(api), api, "user-selected")
        assertEquals(api, reloaded.active(api.model, api.baseUrl))
    }

    @Test
    fun legacyRouteWithoutASelectionStillRestoresOnlyTheUniqueMatchingProfile() {
        val fixture = fakePreferences()
        val store = LocalModelProfileStore(fixture.preferences, Json)
        val api = LocalModelProfile("legacy", "m", "https://model.example")
        store.write(listOf(api))
        assertEquals(api, store.active(api.model, api.baseUrl))
        store.write(listOf(api, api.copy(id = "other-account")))
        assertEquals(null, store.active(api.model, api.baseUrl))
    }

    @Test
    fun catalogRemovalPreservesOnlyThePreviouslySelectedIdentity() {
        val fixture = fakePreferences()
        val store = LocalModelProfileStore(fixture.preferences, Json)
        val api = LocalModelProfile("api", "m", "https://model.example")
        val plan = api.copy(id = "plan", authKind = LocalModelAuthKind.CHATGPT_PLAN, credentialRef = "user")
        val other = plan.copy(id = "other-plan", credentialRef = "other")
        val all = listOf(api, plan, other)
        // Even a legacy ambiguous route must not become unambiguous by deleting accounts.
        store.write(all)
        fixture.values[LocalModelConfigContract.KEY_MODEL] = api.model
        fixture.values[LocalModelConfigContract.KEY_BASE_URL] = api.baseUrl
        assertEquals(null, store.retainedActive(all, listOf(api)))
        store.commitConfiguration(all, plan, "selected")
        assertEquals(null, store.retainedActive(all, listOf(api, other)))
        val renamed = plan.copy(displayName = "new label")
        assertEquals(renamed, store.retainedActive(all, listOf(api, renamed)))
        assertEquals(plan, store.retainedActive(all, listOf(other, plan, api)))
    }

    private data class PreferencesFixture(
        val preferences: SharedPreferences,
        val values: MutableMap<String, Any?>,
    )

    private fun fakePreferences(commitResult: () -> Boolean = { true }): PreferencesFixture {
        val values = linkedMapOf<String, Any?>()
        val pending = linkedMapOf<String, Any?>()
        var clearPending = false
        fun flush() {
            if (clearPending) values.clear()
            pending.forEach { (key, value) -> if (value == null) values.remove(key) else values[key] = value }
            pending.clear()
            clearPending = false
        }
        val editor = Proxy.newProxyInstance(
            SharedPreferences.Editor::class.java.classLoader,
            arrayOf(SharedPreferences.Editor::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "putInt", "putString", "putBoolean", "putLong", "putFloat", "putStringSet" -> {
                    pending[args!![0] as String] = args[1]
                    proxy
                }
                "remove" -> {
                    pending[args!![0] as String] = null
                    proxy
                }
                "clear" -> {
                    clearPending = true
                    proxy
                }
                "apply" -> { flush(); null }
                "commit" -> { flush(); commitResult() }
                "toString" -> "FakeSharedPreferences.Editor"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.get(0)
                else -> error("Unexpected editor call: ${method.name}")
            }
        } as SharedPreferences.Editor

        val preferences = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "getInt" -> values[args!![0] as String] as? Int ?: args[1] as Int
                "getString" -> values[args!![0] as String] as? String ?: args[1] as String?
                "getBoolean" -> values[args!![0] as String] as? Boolean ?: args[1] as Boolean
                "getLong" -> values[args!![0] as String] as? Long ?: args[1] as Long
                "getFloat" -> values[args!![0] as String] as? Float ?: args[1] as Float
                "getStringSet" -> @Suppress("UNCHECKED_CAST")
                    ((values[args!![0] as String] as? Set<String>) ?: args[1] as? Set<String>)
                "contains" -> values.containsKey(args!![0] as String)
                "getAll" -> values.toMap()
                "edit" -> editor
                "registerOnSharedPreferenceChangeListener",
                "unregisterOnSharedPreferenceChangeListener" -> null
                "toString" -> "FakeSharedPreferences"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.get(0)
                else -> error("Unexpected preference call: ${method.name}")
            }
        } as SharedPreferences

        return PreferencesFixture(preferences, values)
    }
}
