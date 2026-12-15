package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.labteto.dshmobile.R
import com.labteto.dshmobile.ui.components.SyEntryIcons
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.theme.SyType
import com.shenyan.designsystem.components.SyLoadingState
import com.shenyan.designsystem.foundation.LocalSyColors
import com.shenyan.designsystem.foundation.SyMetric
import kotlinx.coroutines.launch

/** Keep cached cards and unsaved edits visible when a later refresh fails. */
@Composable
internal fun GalleryReadFeedback(
    gallery: PersonaGalleryUiState,
    onReload: suspend () -> Result<Unit>,
) {
    // This scope must survive FAILED -> LOADING or the retry cancels itself.
    val scope = rememberCoroutineScope()
    when (gallery.status) {
        GalleryReadStatus.READY -> Unit
        GalleryReadStatus.LOADING -> if (gallery.entries.isEmpty()) {
            SyLoadingState(icon = SyEntryIcons.Persona, label = stringResource(R.string.persona_gallery_reading))
        }
        GalleryReadStatus.FAILED -> {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = SyMetric.gapLg)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    stringResource(if (gallery.entries.isEmpty()) R.string.persona_gallery_read_failed
                        else R.string.persona_gallery_refresh_failed),
                    style = SyType.std14, color = LocalSyColors.current.dangerInk,
                )
                SyButton(
                    text = stringResource(R.string.persona_gallery_retry_read),
                    variant = SyButtonVariant.Ghost,
                    onClick = { scope.launch { onReload() } },
                )
            }
        }
    }
}
