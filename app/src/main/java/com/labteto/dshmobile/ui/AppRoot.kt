package com.labteto.dshmobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.labteto.dshmobile.BuildConfig
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.LocalStartupPhase
import com.shenyan.designsystem.components.SyProgressRing
import com.shenyan.designsystem.foundation.LocalSyColors
import com.shenyan.designsystem.foundation.SyMetric
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.shenyan.SyDialog
import com.labteto.dshmobile.ui.screens.local.LocalHarnessScreen
import com.labteto.dshmobile.ui.theme.DshTheme
import com.labteto.dshmobile.ui.theme.ThemePreference
import com.labteto.dshmobile.connection.ThemePreferenceValues

/** Only the local product shell owns application navigation. */
@Composable
fun AppRoot(
    startup: LocalStartupPhase,
    retryStorage: () -> Unit,
    viewModel: AppViewModel = hiltViewModel(),
    requestedLocalSessionId: String? = null,
    requestedReviewReference: String? = null,
    notificationNonce: String? = null,
    onLocalSessionRequestConsumed: () -> Unit = {},
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val themePreference = remember(settings.themePreference) {
        ThemePreference.valueOf(ThemePreferenceValues.normalize(settings.themePreference).uppercase())
    }
    val updateInstallStatus by viewModel.updateInstallStatus.collectAsStateWithLifecycle()
    val updateCandidate by viewModel.updateCandidate.collectAsStateWithLifecycle()
    val downloadingUpdate by viewModel.downloadingUpdate.collectAsStateWithLifecycle()

    DshTheme(
        preference = themePreference,
        accentKey = settings.accentTheme,
        backgroundPath = settings.backgroundImagePath,
        backgroundAdaptiveContrast = settings.backgroundAdaptiveContrast,
        textScale = settings.textScale,
        textWeightAdjustment = settings.textWeightAdjustment,
        wallpaperSurfaceTransparency = settings.wallpaperSurfaceTransparency,
        ambientGlow = settings.ambientGlow,
        componentEmphasis = settings.componentEmphasis,
        motionDurationScale = settings.motionDurationScale,
    ) {
        // Do not request the session-bound Hilt ViewModels until their storage owner is ready.
        if (startup != LocalStartupPhase.READY) {
            StartupStatus(startup, retryStorage)
            return@DshTheme
        }
        LocalHarnessScreen(
            requestedSessionId = requestedLocalSessionId,
            requestedReviewReference = requestedReviewReference,
            notificationNonce = notificationNonce,
            onSessionRequestConsumed = onLocalSessionRequestConsumed,
            onCheckUpdate = { viewModel.checkForUpdate(BuildConfig.VERSION_NAME) },
            updateStatus = updateInstallStatus,
        )
        if (downloadingUpdate) SyDialog(
            title = stringResource(R.string.update_downloading_title),
            onDismiss = viewModel::cancelUpdateDownload,
            dismissOnScrimTap = false,
        ) {
            updateInstallStatus?.let { Text(it) }
            SyButton(stringResource(R.string.common_cancel), onClick = viewModel::cancelUpdateDownload)
        }
        updateCandidate?.let { update ->
            val isDelta = update.patchChain.isNotEmpty()
            val bytes = if (isDelta) update.patchChain.sumOf { it.size } else update.apkSize
            SyDialog(
                title = stringResource(R.string.update_confirm_title, update.version),
                onDismiss = viewModel::dismissUpdate,
            ) {
                Text(stringResource(if (isDelta) R.string.update_package_delta else R.string.update_package_full))
                if (bytes != null) Text(stringResource(R.string.update_package_size, bytes / (1024.0 * 1024.0)))
                Row {
                    SyButton(stringResource(R.string.common_cancel), onClick = viewModel::dismissUpdate,
                        variant = SyButtonVariant.Ghost)
                    SyButton(stringResource(R.string.update_confirm_download), onClick = viewModel::confirmUpdate)
                }
            }
        }
    }
}

@Composable
private fun StartupStatus(phase: LocalStartupPhase, retryStorage: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
            .padding(SyMetric.gapSection).semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(SyMetric.gapLg, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when (phase) {
            LocalStartupPhase.PENDING, LocalStartupPhase.OPENING_STORAGE ->
                SyProgressRing(progress = null, label = stringResource(R.string.local_storage_opening))
            LocalStartupPhase.BINDING ->
                SyProgressRing(progress = null, label = stringResource(R.string.local_harness_loading))
            LocalStartupPhase.STORAGE_FAILED -> {
                Text(stringResource(R.string.local_storage_open_failed), color = LocalSyColors.current.text)
                SyButton(text = stringResource(R.string.common_retry), onClick = retryStorage)
            }
            LocalStartupPhase.BINDING_FAILED ->
                Text(stringResource(R.string.local_binding_failed), color = LocalSyColors.current.text)
            LocalStartupPhase.READY -> Unit
        }
    }
}
