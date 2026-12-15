package com.labteto.dshmobile.ui.screens.local

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.screens.settings.PermissionSetupFlow
import com.shenyan.designsystem.components.SyOnboardingCarousel
import com.shenyan.designsystem.components.SyOnboardingPage
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.components.TrailListRow
import com.shenyan.designsystem.components.TrailRule
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight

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
    val colors = LocalTrailColors.current
    var step by rememberSaveable { mutableIntStateOf(0) }
    var choosingPermissions by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = !choosingPermissions) {
        if (step > 0) step = 0 else onSkip()
    }
    if (choosingPermissions) {
        PermissionSetupFlow(onFinished = onStart, onBack = { choosingPermissions = false })
        return
    }
    SyOnboardingCarousel(
        pages = listOf(
            SyOnboardingPage(
                title = stringResource(R.string.shenyan_onboarding_welcome),
                description = stringResource(R.string.trail_intro_model_explanation),
            ),
            SyOnboardingPage(
                title = stringResource(R.string.shenyan_onboarding_permission_later),
                description = stringResource(R.string.shenyan_onboarding_privacy_intro),
            ),
        ),
        modifier = Modifier.fillMaxSize().background(colors.paper).safeDrawingPadding(),
        selectedPage = step,
        onPageChanged = { step = it },
        onSkip = onSkip,
        onComplete = { choosingPermissions = true },
        pageLayout = { index, page, next, back ->
            FirstLaunchPage(
                page = page,
                welcome = index == 0,
                onPrimary = if (index == 0) onConfigureModel else next,
                onNavigate = if (index == 0) next else back,
                onSkip = onSkip,
            )
        },
    )
}

@Composable
private fun FirstLaunchPage(
    page: SyOnboardingPage,
    welcome: Boolean,
    onPrimary: () -> Unit,
    onNavigate: () -> Unit,
    onSkip: () -> Unit,
) {
    val colors = LocalTrailColors.current
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().testTag(if (welcome) "trail-intro-model" else "trail-intro-privacy"),
        contentAlignment = Alignment.TopCenter,
    ) {
        val inset = TrailSpace.pageInset(maxWidth)
        val skipWidth = maxWidth * .55f
        // Each page scrolls as a unit; at large text the footer follows the content.
        Column(
            Modifier.widthIn(max = 488.dp).fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(horizontal = inset, vertical = TrailSpace.gap16),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
            ) {
                Text(
                    stringResource(R.string.app_name),
                    modifier = Modifier.weight(1f),
                    style = TrailType.topBar.withTrailReadingWeight(),
                    color = colors.text,
                )
                TrailButton(
                    label = stringResource(R.string.shenyan_onboarding_skip),
                    onClick = onSkip,
                    modifier = Modifier.widthIn(max = skipWidth),
                    kind = TrailButtonKind.QUIET,
                )
            }
            Column(Modifier.padding(vertical = TrailSpace.gap32)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
                ) {
                    Icon(
                        if (welcome) FeatherIcons.MessageCircle else FeatherIcons.Shield,
                        contentDescription = null,
                        modifier = Modifier.size(TrailSpace.icon),
                        tint = colors.accent,
                    )
                    Text(
                        stringResource(if (welcome) R.string.sy_v5_model_unconfigured else R.string.trail_intro_optional),
                        style = TrailType.support.withTrailReadingWeight(),
                        color = colors.accent,
                    )
                }
                Text(
                    page.title,
                    modifier = Modifier.padding(top = TrailSpace.gap12).semantics { heading() },
                    style = TrailType.display.withTrailReadingWeight(),
                    color = colors.text,
                )
                Text(
                    page.description,
                    modifier = Modifier.padding(top = TrailSpace.gap16),
                    style = TrailType.body.withTrailReadingWeight(),
                    color = colors.supporting,
                )
                if (!welcome) PermissionOverview()
                TrailButton(
                    label = stringResource(
                        if (welcome) R.string.shenyan_onboarding_setup_model
                        else R.string.shenyan_onboarding_choose_permissions,
                    ),
                    onClick = onPrimary,
                    modifier = Modifier.fillMaxWidth().padding(top = TrailSpace.gap24),
                )
            }
            if (welcome) {
                Column {
                    TrailRule()
                    TrailListRow(
                        title = stringResource(R.string.shenyan_onboarding_permissions),
                        supporting = stringResource(R.string.trail_intro_optional_hint),
                        trailing = {
                            Icon(
                                FeatherIcons.ChevronRight,
                                contentDescription = null,
                                modifier = Modifier.size(TrailSpace.icon),
                                tint = colors.accent,
                            )
                        },
                        onClick = onNavigate,
                    )
                }
            } else {
                TrailButton(
                    label = stringResource(R.string.common_back),
                    onClick = onNavigate,
                    modifier = Modifier.fillMaxWidth(),
                    kind = TrailButtonKind.SECONDARY,
                )
            }
        }
    }
}

@Composable
private fun PermissionOverview() {
    Column(Modifier.fillMaxWidth().padding(top = TrailSpace.gap24)) {
        TrailRule()
        TrailListRow(
            title = stringResource(R.string.permission_setup_task_alerts),
            supporting = stringResource(R.string.trail_intro_alerts),
        )
        TrailRule()
        TrailListRow(
            title = stringResource(R.string.permission_setup_read_notifications),
            supporting = stringResource(R.string.trail_intro_read),
        )
        TrailRule()
        TrailListRow(
            title = stringResource(R.string.permission_setup_screen),
            supporting = stringResource(R.string.trail_intro_screen),
        )
    }
}
