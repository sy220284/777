package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.model.LocalModelPresets
import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet
import com.labteto.dshmobile.ui.shenyan.SySearchField
import com.labteto.dshmobile.ui.theme.SyShapes
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.withReadingWeight
import com.shenyan.designsystem.components.SyIconButton
import com.shenyan.designsystem.components.SyMaterialSurface
import com.shenyan.designsystem.components.SyMaterialTier
import com.shenyan.designsystem.foundation.LocalSyColors
import com.shenyan.designsystem.foundation.SyMetric

@Composable
internal fun LocalModelPickerSheet(
    profiles: List<LocalModelProfile>,
    activeProfileId: String?,
    onSelect: (String) -> Unit,
    onConfigure: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalSyColors.current
    val screen = LocalConfiguration.current.screenHeightDp.dp
    val list = rememberLazyListState()
    val catalog = remember(profiles, activeProfileId) { localModelPickerCatalog(profiles, activeProfileId) }
    val lookup = remember(profiles) { profiles.associateBy { it.id } }
    var query by remember(profiles.size > 1) { mutableStateOf("") }
    var editing by remember { mutableStateOf(false) }
    val matches = remember(catalog, query) { catalog.matchingModels(query) }
    val inlineSettings = profiles.isNotEmpty() &&
        (editing || screen < 420.dp || LocalDensity.current.fontScale > 1.5f)
    @Composable fun Settings() {
        SyButton(
            text = stringResource(if (profiles.isEmpty()) R.string.local_model_picker_configure
                else R.string.local_manage_model_config),
            onClick = { onDismiss(); onConfigure() },
            modifier = Modifier.fillMaxWidth(),
            variant = SyButtonVariant.Ghost,
        )
    }
    SyResponsiveSheet(
        title = stringResource(R.string.models_title),
        onDismiss = onDismiss,
        scrollable = false,
        footer = if (inlineSettings) null else { { Settings() } },
    ) {
        // Search is a list row too: it cannot consume the entire post-keyboard viewport.
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxWidth().heightIn(max = screen * .55f).selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
        ) {
            if (profiles.size > 1) item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        SySearchField(
                            value = query, placeholder = "搜索模型或来源",
                            onValueChange = { query = it; list.requestScrollToItem(0) },
                            modifier = Modifier.onFocusChanged { editing = it.hasFocus },
                        )
                    }
                    if (query.isNotEmpty()) SyIconButton(
                        icon = FeatherIcons.X, contentDescription = "清空搜索", bare = true,
                        onClick = { query = ""; list.requestScrollToItem(0) },
                    )
                }
            }
            if (profiles.isEmpty()) item {
                Text(stringResource(R.string.local_model_picker_empty_title),
                    style = SyType.base16Strong.withReadingWeight(), color = colors.text)
                Text(stringResource(R.string.local_model_picker_empty_body),
                    style = SyType.small13.withReadingWeight(), color = colors.textSecondary)
            } else if (matches.isEmpty()) item {
                Text("没有匹配的模型，请换个名称或来源",
                    style = SyType.std14.withReadingWeight(), color = colors.text)
            }
            items(matches, key = { it.id }) { entry ->
                ModelPickerRow(entry, lookup.getValue(entry.id)) {
                    onSelect(entry.id)
                    onDismiss()
                }
            }
            if (inlineSettings) item { Settings() }
        }
    }
}

@Composable
private fun ModelPickerRow(entry: LocalPickerModel, profile: LocalModelProfile, onChoose: () -> Unit) {
    val colors = LocalSyColors.current
    val image = remember(profile) { LocalModelPresets.documentedImageInputSupport(profile.model, profile.baseUrl) }
    val capabilities = when (image) {
        true -> "图片输入：预设支持"
        false -> "图片输入：预设不支持"
        null -> "图片输入：尚未验证"
    }
    SyMaterialSurface(
        onClick = onChoose,
        modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp).semantics {
            role = Role.RadioButton
            selected = entry.selected
        },
        tier = SyMaterialTier.L3_CARD, shape = SyShapes.row,
        tint = if (entry.selected) colors.selected.copy(alpha = .35f) else Color.Unspecified,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = SyMetric.gapLg, vertical = SyMetric.gapMd),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(entry.title, style = SyType.std14Strong.withReadingWeight(), color = colors.text)
                Text(entry.detail, style = SyType.small13.withReadingWeight(), color = colors.textSecondary)
                if (entry.selected) Text(stringResource(R.string.app_model_current),
                    style = SyType.small13Strong.withReadingWeight(), color = colors.linkInk)
                profile.contextWindowTokensOverride?.let { window ->
                    Text(stringResource(R.string.app_model_context, window),
                        style = SyType.small13.withReadingWeight(), color = colors.textSecondary)
                }
                Text(capabilities, style = SyType.small13.withReadingWeight(), color = colors.textSecondary)
            }
            if (entry.selected) Icon(
                painter = painterResource(R.drawable.ic_ui_check), contentDescription = null,
                tint = colors.linkInk, modifier = Modifier.size(20.dp),
            )
        }
    }
}
