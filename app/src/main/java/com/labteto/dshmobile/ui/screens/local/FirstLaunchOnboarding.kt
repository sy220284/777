package com.labteto.dshmobile.ui.screens.local

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.screens.settings.PermissionSetupFlow
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonSize
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.theme.rootSurface
import com.shenyan.designsystem.components.SyFlatSurface
import com.shenyan.designsystem.components.SyOnboardingCarousel
import com.shenyan.designsystem.components.SyOnboardingPage
import com.shenyan.designsystem.foundation.LocalSyColors
import com.shenyan.designsystem.foundation.SyMetric

/** Existing installations with sessions or a configured model keep their current entry. */
internal fun shouldPresentFirstLaunch(
    dismissed: Boolean,
    hasUserContent: Boolean,
    hasConfiguredModel: Boolean,
): Boolean = !dismissed && !hasUserContent && !hasConfiguredModel

/** The first page opens the actual model setup. Device permissions are always optional. */
@Composable
internal fun FirstLaunchOnboarding(
    onSkip: () -> Unit,
    onStart: () -> Unit,
    onConfigureModel: () -> Unit,
) {
    val colors = LocalSyColors.current
    var step by rememberSaveable { mutableIntStateOf(0) }
    var choosingPermissions by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = !choosingPermissions) {
        if (step > 0) step = 0 else onSkip()
    }
    if (choosingPermissions) {
        PermissionSetupFlow(onFinished = onStart, onBack = { choosingPermissions = false })
        return
    }
    val pages = listOf(
        SyOnboardingPage(
            title = stringResource(R.string.shenyan_onboarding_welcome),
            description = stringResource(R.string.shenyan_onboarding_intro),
            illustration = { WelcomeMark(FeatherIcons.MessageCircle) },
        ),
        SyOnboardingPage(
            title = stringResource(R.string.shenyan_onboarding_permission_later),
            description = stringResource(R.string.shenyan_onboarding_privacy_intro),
            illustration = { WelcomeMark(FeatherIcons.Shield) },
        ),
    )
    SyFlatSurface(Modifier.fillMaxSize(), color = colors.rootSurface()) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding()
                .verticalScroll(rememberScrollState()).padding(SyMetric.gapSection),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            SyOnboardingCarousel(
                pages = pages,
                modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth(),
                selectedPage = step,
                onPageChanged = { step = it },
                onSkip = onSkip,
                onComplete = { choosingPermissions = true },
                actions = { index, next, back ->
                    val welcome = index == 0
                    Column(
                        Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(SyMetric.gapSm),
                    ) {
                        SyButton(
                            text = stringResource(
                                if (welcome) R.string.shenyan_onboarding_setup_model
                                else R.string.shenyan_onboarding_choose_permissions,
                            ),
                            onClick = if (welcome) onConfigureModel else next,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(SyMetric.gapSm),
                        ) {
                            SyButton(
                                text = stringResource(
                                    if (welcome) R.string.shenyan_onboarding_permissions
                                    else R.string.common_back,
                                ),
                                onClick = if (welcome) next else back,
                                modifier = Modifier.weight(1f),
                                variant = SyButtonVariant.Ghost,
                                size = SyButtonSize.Small,
                            )
                            SyButton(
                                text = stringResource(R.string.shenyan_onboarding_skip),
                                onClick = onSkip,
                                modifier = Modifier.weight(1f),
                                variant = SyButtonVariant.Ghost,
                                size = SyButtonSize.Small,
                            )
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun WelcomeMark(icon: ImageVector) {
    val colors = LocalSyColors.current
    SyFlatSurface(
        modifier = Modifier.padding(top = SyMetric.gapSection, bottom = SyMetric.gapSm),
        shape = RoundedCornerShape(SyMetric.radiusCard),
        color = colors.materialL2,
    ) {
        Box(Modifier.padding(SyMetric.gapSection), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = colors.linkInk, modifier = Modifier.size(36.dp))
        }
    }
}
