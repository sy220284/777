package com.labteto.dshmobile.ui.screens.local

import androidx.compose.ui.Modifier
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.ComposeContentTestRule

// Compose's semantics click plays a sound through the node before calling the app.
// Capture only the callback while the control is live, never the detached node.
internal fun ComposeContentTestRule.captureAttachedClick(target: SemanticsNodeInteraction): () -> Unit {
    val node = target.assertIsEnabled().assertHasClickAction().fetchSemanticsNode()
    return runOnIdle { clickHandler(node.layoutInfo.getModifierInfo().map { it.modifier }) }
}

private fun clickHandler(modifiers: List<Modifier>): () -> Unit {
    val clickable = modifiers.filterIsInstance<ModifierNodeElement<*>>().single { it.nameFallback == "clickable" }
    val callback = clickable.inspectableElements.single { it.name == "onClick" }.value
    check(callback is Function0<*>) { "Expected one clickable callback" }
    return { callback() }
}
