package com.labteto.dshmobile.ui.screens.local

import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.core.app.ActivityOptionsCompat
import com.labteto.dshmobile.local.attachment.LocalImportedAttachment
import com.labteto.dshmobile.uicontract.UiAttachmentReceipt
import com.labteto.dshmobile.uicontract.UiSessionIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Only the platform chooser is substituted. Compose owns registration, rebind and disposal. */
class LocalAttachmentSelectionRegressionTest {
    @get:Rule val compose = createComposeRule()
    private val launches = mutableListOf<Int>()
    private val owner = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?,
            ) { launches.add(requestCode) }
        }
    }
    private val draft = LocalSessionAttachmentDraftCache()
    private val a = UiSessionIdentity("a", "launch", 1L, null, null)
    private val active = mutableStateOf(a)
    private val calls = mutableListOf<UiSessionIdentity>()
    private val errors = mutableListOf<String>()
    private lateinit var selection: LocalAttachmentSelection

    private fun open(): StateRestorationTester {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                selection = rememberLocalAttachmentSelection(active.value, draft, true, { command ->
                    calls.add(command.identity)
                    val file = LocalImportedAttachment("test", "inputs/test", "text/plain", 3)
                    UiAttachmentReceipt.Imported(file, command.identity)
                }) { if (it != null) errors.add(it) }
            }
        }
        compose.runOnIdle { selection.open(LocalAttachmentSource.FILES) }
        compose.runOnIdle { assertEquals(1, launches.size) }
        return restoration
    }

    @Test fun rotationKeepsOriginalLauncherAndProcessesOneSuccessfulResultExactlyOnce() {
        val restored = open()
        restored.emulateSavedInstanceStateRestore()
        compose.runOnIdle {
            assertEquals(1, launches.size)
            owner.activityResultRegistry.dispatchResult(launches.single(), listOf(Uri.parse("content://test/one")))
        }
        compose.runOnIdle {
            assertEquals(listOf(a), calls)
            assertEquals("test", draft.forSession("a").single().name)
            assertTrue(errors.isEmpty())
        }
    }

    @Test fun returningToTheSameSessionCannotDeliverAnOldResultToTheNewPicker() {
        open()
        compose.runOnIdle { active.value = a.copy(sessionId = "b", activationId = "second") }
        compose.runOnIdle { active.value = a.copy(activationId = "returned") }
        compose.runOnIdle { selection.open(LocalAttachmentSource.IMAGES) }
        compose.runOnIdle {
            assertEquals(2, launches.size)
            owner.activityResultRegistry.dispatchResult(launches.first(), listOf(Uri.parse("content://test/old")))
            owner.activityResultRegistry.dispatchResult(launches.last(), emptyList<Uri>())
        }
        compose.runOnIdle {
            assertTrue(calls.isEmpty())
            assertTrue(errors.isEmpty())
            assertTrue(draft.forSession("a").isEmpty())
            assertTrue(draft.forSession("b").isEmpty())
        }
    }
}
