package com.labteto.dshmobile

import android.app.UiModeManager
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import com.labteto.dshmobile.connection.HostsStore
import com.labteto.dshmobile.connection.ThemePreferenceValues
import com.labteto.dshmobile.local.LocalStartupPhase
import com.labteto.dshmobile.local.presentation.ChatGptSettingsController
import com.labteto.dshmobile.local.runtime.LocalRuntimeKernel
import com.labteto.dshmobile.notify.DshNotifications
import com.labteto.dshmobile.ui.AppRoot
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Provider
import javax.inject.Inject

// 朝夕 E8.17 独立界面未进入现行功能树；当前唯一启动入口由 V6 原生页面接管。
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    @Inject lateinit var hostsStore: HostsStore
    @Inject lateinit var runtimeKernel: LocalRuntimeKernel
    @Inject lateinit var chatGptAccounts: Provider<ChatGptSettingsController>
    @Inject lateinit var notifications: DshNotifications

    private class NotificationRequest(val sessionId: String, val reviewReference: String?) {
        val nonce = java.util.UUID.randomUUID().toString()
    }
    private val requestedLocalSession = mutableStateOf<NotificationRequest?>(null)
    private var appliedApplicationNightMode: Int? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        val storedTheme = DshApplication.storedThemePreference(this)
        val uiModeManager = getSystemService(UiModeManager::class.java)
        appliedApplicationNightMode =
            DshApplication.applicationNightModeFor(storedTheme, uiModeManager.nightMode)
        // A saved null means that the original intent has already been consumed.
        requestedLocalSession.value = if (savedInstanceState?.containsKey("pending_local_session") == true) {
            notificationRequest(savedInstanceState.getString("pending_local_session"),
                savedInstanceState.getString("pending_local_review"))
        } else notificationLocalSession(intent)
        applyWindowBackground(storedTheme)
        enableEdgeToEdge()
        notifications.ensureChannels()

        // Keep runtime appearance aligned with persisted settings.
        lifecycleScope.launch {
            hostsStore.settings.collect { settings ->
                applyWindowBackground(settings.themePreference)
                applyNightMode(settings.themePreference)
            }
        }

        // Account reconciliation depends on the session owner. Collection stops on pause,
        // without cancelling process initialization or consuming a pending notification.
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                runtimeKernel.startup.first { it == LocalStartupPhase.READY }
                chatGptAccounts.get().refresh()
            }
        }
        setContent {
            val startup by runtimeKernel.startup.collectAsStateWithLifecycle()
            val request = requestedLocalSession.value
            AppRoot(
                startup = startup,
                retryStorage = runtimeKernel::retryStorage,
                requestedLocalSessionId = request?.sessionId,
                requestedReviewReference = request?.reviewReference,
                notificationNonce = request?.nonce,
                onLocalSessionRequestConsumed = {
                    if (requestedLocalSession.value === request) {
                        requestedLocalSession.value = null
                        intent.removeExtra(DshNotifications.EXTRA_LOCAL_SESSION_ID)
                        intent.removeExtra(DshNotifications.EXTRA_REVIEW_REFERENCE)
                    }
                },
            )
        }
        // Permission is requested by an explicit user action in Settings,
        // after an explanation, rather than interrupting first launch.
    }

    private fun notificationRequest(sessionId: String?, review: String?): NotificationRequest? {
        val id = sessionId?.takeIf { it.matches(Regex("[A-Za-z0-9._-]{1,128}")) } ?: return null
        return NotificationRequest(id, review?.takeIf { it.matches(Regex("[a-f0-9]{64}")) })
    }

    private fun notificationLocalSession(intent: Intent) = notificationRequest(
        intent.getStringExtra(DshNotifications.EXTRA_LOCAL_SESSION_ID),
        intent.getStringExtra(DshNotifications.EXTRA_REVIEW_REFERENCE),
    )

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        requestedLocalSession.value = notificationLocalSession(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pending_local_session", requestedLocalSession.value?.sessionId)
        outState.putString("pending_local_review", requestedLocalSession.value?.reviewReference)
        super.onSaveInstanceState(outState)
    }

    /** Persist the app-local qualifier so the platform splash uses the same day/night scheme. */
    private fun applyNightMode(themePreference: String) {
        val uiModeManager = getSystemService(UiModeManager::class.java)
        val mode = DshApplication.applicationNightModeFor(themePreference, uiModeManager.nightMode)
        if (appliedApplicationNightMode == mode) return
        appliedApplicationNightMode = mode
        uiModeManager.setApplicationNightMode(mode)
    }

    /** Match the post-splash window to the exact Compose canvas, including Matte black. */
    private fun applyWindowBackground(themePreference: String?) {
        val color = when (ThemePreferenceValues.normalize(themePreference)) {
            ThemePreferenceValues.LIGHT -> getColor(R.color.window_background_light)
            ThemePreferenceValues.MATTE_BLACK -> getColor(R.color.window_background_matte_black)
            else -> getColor(R.color.window_background)
        }
        window.setBackgroundDrawable(ColorDrawable(color))
    }
}
