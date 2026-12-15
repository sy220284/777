package com.labteto.dshmobile.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf

/** Outgoing pages remain composed for their transition, as do pages underneath the drawer.
 * Only the foreground feature can consume Back for one of its own nested layers.
 */
internal val LocalFeatureBackEnabled = compositionLocalOf { true }

@Composable
internal fun FeatureBackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    BackHandler(enabled = LocalFeatureBackEnabled.current && enabled, onBack = onBack)
}
