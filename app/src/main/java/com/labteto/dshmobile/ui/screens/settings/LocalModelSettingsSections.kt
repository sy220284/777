package com.labteto.dshmobile.ui.screens.settings

import com.labteto.dshmobile.local.model.LocalModelProbe
import com.shenyan.designsystem.foundation.SyMetric


import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import com.shenyan.designsystem.components.SyFlatSurface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shenyan.designsystem.foundation.LocalSyColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight
import com.shenyan.designsystem.components.TrailRule
import com.labteto.dshmobile.R
import com.shenyan.designsystem.components.SyTextField
import com.labteto.dshmobile.core.wire.dto.LlmConfigurableProvider
import com.labteto.dshmobile.core.wire.dto.SettingsNamespaceView
import com.labteto.dshmobile.local.memory.MemoryKind
import com.labteto.dshmobile.local.memory.MemoryRecord
import com.labteto.dshmobile.local.memory.MemoryScope
import com.labteto.dshmobile.local.model.DeepSeekBillingSchedule
import com.labteto.dshmobile.local.model.DeepSeekPricePeriod
import com.labteto.dshmobile.local.model.DeepSeekPricingState
import com.labteto.dshmobile.local.model.LocalImageInputMode
import com.labteto.dshmobile.local.model.LocalModelAuthKind
import com.labteto.dshmobile.local.model.LocalMediaCatalog
import com.labteto.dshmobile.local.model.LocalMediaKind
import com.labteto.dshmobile.local.model.LocalModelCapability
import com.labteto.dshmobile.local.model.LocalEffectiveModelContracts
import com.labteto.dshmobile.local.model.LocalModelPresets
import com.labteto.dshmobile.local.model.LocalModelProtocol
import com.labteto.dshmobile.uicontract.UiSettingsSnapshot
import com.labteto.dshmobile.ui.components.DisclosureRow
import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonSize
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.shenyan.SyMenu
import com.shenyan.designsystem.components.SyPill
import com.labteto.dshmobile.ui.shenyan.SySegment
import com.labteto.dshmobile.ui.shenyan.SySegmented
import com.labteto.dshmobile.ui.shenyan.SyStatus
import com.labteto.dshmobile.ui.shenyan.SyStatusPill
import com.labteto.dshmobile.ui.shenyan.SyMenuItem
import com.labteto.dshmobile.ui.components.StateDot
import com.labteto.dshmobile.ui.components.StateDotState
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.theme.SyShapes
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.WallpaperSurfaceLevel
import com.labteto.dshmobile.ui.theme.wallpaperSurface
import com.labteto.dshmobile.ui.theme.withReadingWeight
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.text.DateFormat
import java.util.Date
import kotlin.math.abs
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

@Composable
internal fun LocalModelSettingsCard(
    local: UiSettingsSnapshot,
    viewModel: SettingsViewModel,
    report: (String) -> Unit,
    requestAddModel: Boolean,
    onAddModelRequestHandled: () -> Unit,
) {
    val colors = LocalSyColors.current
    val modelSavedMessage = stringResource(R.string.advanced_model_saved)
    val catalogEmptyMessage = stringResource(R.string.local_model_catalog_empty)
    val catalogSuccessFormat = stringResource(R.string.local_model_catalog_success)
    val catalogFailureFormat = stringResource(R.string.local_model_catalog_failure)
    val catalogUnavailable = stringResource(R.string.local_model_catalog_unavailable)
    val catalogTestFailureFormat = stringResource(R.string.local_model_catalog_test_failure)
    val kimiK3ContextInvalid = stringResource(R.string.local_model_kimi_k3_context_invalid)
    val scope = rememberCoroutineScope()
    val apiProfiles = local.modelProfiles.apiModelSettingsProfiles()
    var showEditor by viewModel.apiModelEditor.showEditor
    var model by viewModel.apiModelEditor.model
    var baseUrl by viewModel.apiModelEditor.baseUrl
    var protocol by viewModel.apiModelEditor.protocol
    var custom by viewModel.apiModelEditor.custom
    var editingProfileId by viewModel.apiModelEditor.editingProfileId
    var editorGeneration by viewModel.apiModelEditor.editorGeneration
    var apiKey by viewModel.apiModelEditor.apiKey
    var credentialSourceProfileId by viewModel.apiModelEditor.credentialSourceProfileId
    var contextWindowTokens by viewModel.apiModelEditor.contextWindowTokens
    var testStatus by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    var discoveredModels by remember { mutableStateOf<List<String>>(emptyList()) }
    var catalogSearch by remember { mutableStateOf("") }
    val visibleCatalogModels = discoveredModels.asSequence()
        .filter { it.contains(catalogSearch.trim(), ignoreCase = true) }
        .take(60)
        .toList()
    var catalogStatus by remember { mutableStateOf<String?>(null) }
    var catalogError by remember { mutableStateOf(false) }
    var refreshingModels by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saveAttempted by remember { mutableStateOf(false) }
    var pendingRemoveId by remember { mutableStateOf<String?>(null) }
    val matchingRoutes = local.modelProfiles.filter {
        it.authKind == LocalModelAuthKind.API_KEY &&
            it.model == model.trim() && it.baseUrl == baseUrl.trim().trimEnd('/')
    }
    val savedProfile = editingProfileId?.let { id ->
        matchingRoutes.firstOrNull { it.id == id }
    }
    val savedRoute = savedProfile != null
    val fieldErrors = if (saveAttempted) validateApiModelEditorForm(
        model, baseUrl, apiKey, savedRoute || credentialSourceProfileId != null,
    ) else ApiModelEditorFormErrors()
    val selectedPreset = LocalModelPresets.find(model, baseUrl)
    val advertisedProtocols = LocalModelPresets.editorProtocolsFor(model, baseUrl)
    val contextWindowOptions = LocalModelPresets.editorContextWindowOptionsFor(model, baseUrl)
    val recommendedProtocol = LocalModelPresets.editablePresetFor(model, baseUrl)?.protocol
    val editRoute: (String, String, String?) -> Unit = { name, url, id ->
        saveAttempted = false
        editorGeneration++
        editingProfileId = id
        credentialSourceProfileId = id
        discoveredModels = emptyList()
        catalogSearch = ""
        catalogStatus = null
        model = name
        baseUrl = url
        protocol = id?.let { profileId ->
            local.modelProfiles.firstOrNull {
                it.authKind == LocalModelAuthKind.API_KEY && it.id == profileId &&
                    it.model == name && it.baseUrl == url
            }?.protocol
        } ?: LocalModelPresets.protocolFor(name, url)
        contextWindowTokens = id?.let { profileId -> local.modelProfiles.firstOrNull { it.id == profileId }?.contextWindowTokensOverride?.toString() }.orEmpty()
        apiKey = ""
        testStatus = null
    }

    val refreshModels: () -> Unit = refresh@{
        if (refreshingModels || saving || baseUrl.isBlank()) return@refresh
        refreshingModels = true
        catalogError = false
        catalogStatus = null
        val queriedKey = apiKey
        val queriedUrl = baseUrl
        val queriedProtocol = protocol
        val sourceProfileId = credentialSourceProfileId
        val generation = editorGeneration
        scope.launch {
            try {
                val found = viewModel.discoverApiModels(
                    queriedKey, queriedUrl, queriedProtocol, sourceProfileId,
                )
                if (showEditor && editorGeneration == generation) {
                    discoveredModels = found
                    catalogSearch = ""
                    catalogStatus = if (found.isEmpty()) {
                        catalogEmptyMessage
                    } else {
                        catalogSuccessFormat.format(found.size)
                    }
                }
            } catch (timeout: TimeoutCancellationException) {
                if (showEditor && editorGeneration == generation) {
                    discoveredModels = emptyList()
                    catalogError = true
                    catalogStatus = catalogFailureFormat.format(catalogUnavailable)
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (showEditor && editorGeneration == generation) {
                    discoveredModels = emptyList()
                    catalogError = true
                    catalogStatus = catalogFailureFormat.format(error.message ?: catalogUnavailable)
                }
            } finally {
                refreshingModels = false
            }
        }
    }

    LaunchedEffect(requestAddModel) {
        if (requestAddModel) {
            editRoute(LocalModelPresets.entries.first().model, LocalModelPresets.entries.first().baseUrl, null)
            custom = false
            showEditor = true
            onAddModelRequestHandled()
        }
    }

    SettingsCard(stringResource(R.string.local_api_models_title)) {
        val selectedProfiles = apiProfiles.count { local.modelSelection.isActive(it) }
        if (!local.loading && (apiProfiles.isNotEmpty() || local.error == null)) Text(
            stringResource(
                R.string.local_model_inventory_summary,
                apiProfiles.size,
                selectedProfiles,
            ),
            style = TrailType.rowTitle.withTrailReadingWeight(),
            color = colors.text,
        )
        Text(stringResource(R.string.local_model_list_hint), style = SyType.small13.withReadingWeight(),
            color = colors.textSecondary)
        if (local.loading) {
            Text(stringResource(R.string.common_loading), style = TrailType.support.withTrailReadingWeight(),
                color = colors.textSecondary)
        } else if (apiProfiles.isEmpty() && local.error == null) {
            Text(stringResource(R.string.advanced_model_unconfigured), style = SyType.small13.withReadingWeight(),
                color = colors.textTertiary)
        }
        local.error?.let { Text(it, style = SyType.small13.withReadingWeight(), color = colors.dangerInk) }
        apiProfiles.forEachIndexed { index, profile ->
            if (index > 0) TrailRule()
            val isSelectedProfile = local.modelSelection.isActive(profile)
            SyFlatSurface(
                shape = SyShapes.row,
                color = if (isSelectedProfile) colors.selected
                    else androidx.compose.ui.graphics.Color.Transparent,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.fillMaxWidth().heightIn(min = TrailSpace.rowMin)
                    .padding(horizontal = TrailSpace.gap8, vertical = TrailSpace.gap12),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8)) {
                    val modelContract = LocalEffectiveModelContracts.forProfile(profile)
                    val creatorKinds = modelContract.mediaOffers.map { it.kind }.toSet()
                    val duplicated = apiProfiles.count {
                        it.model == profile.model && it.baseUrl == profile.baseUrl
                    } > 1
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(TrailSpace.gap4),
                    ) {
                        Text(
                            (profile.displayName ?: profile.model) +
                                if (duplicated) " · ${profile.id.takeLast(4)}" else "",
                            style = TrailType.rowTitle.withTrailReadingWeight(),
                            color = colors.text,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (isSelectedProfile) {
                            SyStatusPill(SyStatus.Done, stringResource(R.string.local_model_in_use))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8)) {
                            // Small capability glyphs are intentionally AFTER the active-status pill.
                            // Display only actual client transport/creation abilities, not provider ads.
                            if (LocalModelCapability.IMAGE in modelContract.clientModalities ||
                                LocalMediaKind.IMAGE in creatorKinds) {
                                Icon(
                                    FeatherIcons.Image,
                                    contentDescription = if (LocalMediaKind.IMAGE in creatorKinds)
                                        stringResource(R.string.local_model_capability_image_or_generate) else stringResource(R.string.local_model_capability_image_understand),
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                            if (LocalModelCapability.VIDEO in modelContract.clientModalities ||
                                LocalMediaKind.VIDEO in creatorKinds) {
                                Icon(
                                    FeatherIcons.Video,
                                    contentDescription = if (LocalMediaKind.VIDEO in creatorKinds)
                                        stringResource(R.string.local_model_capability_video_or_generate) else stringResource(R.string.local_model_capability_video_understand),
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                            if (LocalMediaKind.SPEECH in creatorKinds ||
                                LocalMediaKind.TRANSCRIBE in creatorKinds) {
                                Icon(
                                    FeatherIcons.Activity,
                                    contentDescription = stringResource(R.string.local_model_capability_speech_services),
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                    }
                    SyMenu(
                        anchor = {
                            androidx.compose.foundation.layout.Box(Modifier.size(TrailSpace.hit),
                                contentAlignment = Alignment.Center) {
                                Icon(FeatherIcons.MoreVertical,
                                    contentDescription = stringResource(R.string.trail_settings_model_actions),
                                    tint = colors.textSecondary, modifier = Modifier.size(TrailSpace.icon))
                            }
                        },
                        items = listOfNotNull(
                            if (!local.modelSelection.isActive(profile))
                                SyMenuItem(text = stringResource(R.string.local_model_use),
                                    onClick = { viewModel.selectLocalModel(profile.id) }) else null,
                            SyMenuItem(text = stringResource(R.string.local_model_edit), onClick = {
                                editRoute(profile.model, profile.baseUrl, profile.id)
                                custom = LocalModelPresets.editablePresetFor(
                                    profile.model, profile.baseUrl,
                                ) == null
                                showEditor = true
                            }),
                            SyMenuItem(text = stringResource(R.string.local_model_remove), danger = true,
                                onClick = { pendingRemoveId = profile.id }),
                        ),
                    )
                }
            }
        }
    }
    SettingsCard(stringResource(R.string.local_model_image_mode_title)) {
        SySegmented(
            segments = listOf(
                SySegment(LocalImageInputMode.AUTO.name, stringResource(R.string.local_model_image_mode_auto)),
                SySegment(LocalImageInputMode.NATIVE.name, stringResource(R.string.local_model_image_mode_native)),
                SySegment(LocalImageInputMode.TOOL.name, stringResource(R.string.local_model_image_mode_tool)),
            ),
            selectedKey = local.imageInputMode.name,
            onSelect = { key ->
                runCatching { LocalImageInputMode.valueOf(key) }
                    .getOrNull()
                    ?.let(viewModel::configureImageInputMode)
            },
            modifier = Modifier.fillMaxWidth(),
            stretch = true,
        )
        Text(
            stringResource(
                when (local.imageInputMode) {
                    LocalImageInputMode.AUTO -> R.string.local_model_image_mode_auto_hint
                    LocalImageInputMode.NATIVE -> R.string.local_model_image_mode_native_hint
                    LocalImageInputMode.TOOL -> R.string.local_model_image_mode_tool_hint
                },
            ),
            style = SyType.caption11.withReadingWeight(),
            color = colors.textTertiary,
        )
    }

    if (showEditor) {
        SyResponsiveSheet(
            title = stringResource(if (editingProfileId == null) R.string.local_model_add else R.string.local_model_edit),
            subtitle = stringResource(R.string.local_model_preset_hint),
            onDismiss = { viewModel.apiModelEditor.close() },
            dismissEnabled = !saving,
            scrollable = true,
            footer = {
                SyButton(stringResource(R.string.advanced_save_model_settings), onClick = {
                    saveAttempted = true
                    val errors = validateApiModelEditorForm(
                        model, baseUrl, apiKey, savedRoute || credentialSourceProfileId != null,
                    )
                    if (!errors.valid) {
                        testStatus = errors.model ?: errors.baseUrl ?: errors.apiKey
                    } else if (contextWindowOptions.isNotEmpty() &&
                        contextWindowTokens.isNotBlank() &&
                        contextWindowTokens.toIntOrNull()?.let {
                            it in contextWindowOptions
                        } != true
                    ) {
                        testStatus = kimiK3ContextInvalid
                    } else {
                        saving = true
                        val savedGeneration = editorGeneration
                        val savedKey = apiKey
                        val savedModel = model
                        val savedUrl = baseUrl
                        val savedProtocol = protocol
                        val savedProfileId = editingProfileId
                        val savedCredentialSourceProfileId = credentialSourceProfileId
                        val savedContextWindowOverride = contextWindowTokens.toIntOrNull() ?: 0
                        scope.launch {
                            try {
                                viewModel.saveLocalModel(savedKey, savedModel, savedUrl, savedProtocol, savedProfileId, savedContextWindowOverride, savedCredentialSourceProfileId)
                                if (showEditor && editorGeneration == savedGeneration) {
                                    apiKey = ""
                                    showEditor = false
                                }
                                report(modelSavedMessage)
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                if (showEditor && editorGeneration == savedGeneration) testStatus = error.message ?: "保存失败"
                            } finally {
                                saving = false
                            }
                        }
                    }
                }, modifier = Modifier.fillMaxWidth(), size = SyButtonSize.Large, loading = saving,
                    enabled = !testing && !saving && !refreshingModels)
            },
        ) {
            Column(Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(SyMetric.gapMd)) {
                Text(stringResource(R.string.local_model_choose), style = SyType.small13Strong.withReadingWeight(),
                    color = colors.text)
                SyMenu(
                    anchor = {
                        SyFlatSurface(shape = SyShapes.row,
                            color = androidx.compose.ui.graphics.Color.Transparent,
                            modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth().padding(SyMetric.gapSection),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(if (custom) model.ifBlank { stringResource(R.string.local_model_custom) }
                                    else LocalModelPresets.entries.firstOrNull {
                                        it.model == model && it.baseUrl == baseUrl
                                    }?.let { "${it.provider} · ${it.model}" } ?: model,
                                    style = SyType.std14Strong.withReadingWeight(), color = colors.text,
                                    modifier = Modifier.weight(1f))
                                Icon(FeatherIcons.ChevronRight, contentDescription = null)
                            }
                        }
                    },
                    items = LocalModelPresets.entries.map { preset ->
                        SyMenuItem("${preset.provider} · ${preset.model}") {
                            custom = false
                            editRoute(preset.model, preset.baseUrl, null)
                        }
                    } + SyMenuItem(stringResource(R.string.local_model_custom)) {
                        custom = true
                        editRoute("", "", null)
                    },
                )
                if (custom) {
                    SyTextField(model, onValueChange = {
                        if (editingProfileId != null) credentialSourceProfileId = editingProfileId
                        model = it.take(160); editingProfileId = null; editorGeneration++; testStatus = null
                    },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(R.string.advanced_default_model)) },
                        isError = fieldErrors.model != null,
                        supportingText = { fieldErrors.model?.let { Text(it) } })
                    SyTextField(baseUrl, onValueChange = {
                        baseUrl = it.take(1000); editingProfileId = null
                        credentialSourceProfileId = null
                        discoveredModels = emptyList(); catalogStatus = null
                        editorGeneration++; testStatus = null
                    },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(R.string.advanced_endpoint)) },
                        isError = fieldErrors.baseUrl != null,
                        supportingText = { fieldErrors.baseUrl?.let { Text(it) } })
                    if (selectedPreset == null) {
                        LocalModelContextWindowField(contextWindowTokens) {
                            contextWindowTokens = it
                            editorGeneration++
                            testStatus = null
                        }
                    }
                } else {
                    Text(baseUrl, style = SyType.caption11.withReadingWeight(), color = colors.textTertiary)
                    selectedPreset?.let { preset ->
                        if (protocol in advertisedProtocols) {
                            Text(
                                stringResource(R.string.local_model_request_endpoint,
                                    LocalModelPresets.editorRequestEndpointFor(model, baseUrl, protocol)),
                                style = SyType.caption11.withReadingWeight(),
                                color = colors.textTertiary,
                            )
                        }
                        preset.modelsEndpoint?.let { endpoint ->
                            Text(
                                stringResource(R.string.local_model_models_endpoint, endpoint),
                                style = SyType.caption11.withReadingWeight(),
                                color = colors.textTertiary,
                            )
                        }
                        val currentInputs = if (protocol in advertisedProtocols) {
                            LocalModelPresets.clientCapabilitiesFor(model, baseUrl, protocol)
                        } else emptySet()
                        ModelCapabilityTags(currentInputs)
                        if (LocalModelCapability.VIDEO in preset.capabilities) {
                            val status = when {
                                LocalModelCapability.VIDEO in currentInputs ->
                                    R.string.local_model_video_input_available
                                preset.provider == "Kimi Code" && protocol == LocalModelProtocol.RESPONSES ->
                                    R.string.local_model_video_kimi_chat_only
                                else -> R.string.local_model_video_input_unavailable
                            }
                            Text(stringResource(status), style = SyType.caption11.withReadingWeight(),
                                color = colors.textTertiary)
                        } else if (LocalModelCapability.AUDIO in preset.capabilities) {
                            Text(stringResource(R.string.local_model_media_not_connected),
                                style = SyType.caption11.withReadingWeight(), color = colors.textTertiary)
                        }
                    }
                }
                if (contextWindowOptions.size == 2) {
                    val extended = contextWindowOptions.last().toString()
                    SySegmented(
                        segments = listOf(
                            SySegment("default", "256K · 默认"),
                            SySegment(extended, "1M · 会员"),
                        ),
                        selectedKey = if (contextWindowTokens == extended) extended else "default",
                        onSelect = { choice ->
                            contextWindowTokens = if (choice == extended) choice else ""
                            editorGeneration++
                            testStatus = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        stretch = true,
                    )
                    Text("K3 / K3.1 Pro 可选择 256K 或 1M；1M 需相应会员权益。",
                        style = SyType.caption11.withReadingWeight(), color = colors.textTertiary)
                }
                if (protocol !in advertisedProtocols) {
                    Text("当前保存的协议与官方模型不匹配，请在下方选择支持的协议并重新测试连接。",
                        style = SyType.caption11.withReadingWeight(), color = colors.dangerInk)
                }
                LocalModelProtocolPicker(protocol, available = advertisedProtocols) { selected ->
                    baseUrl = LocalModelPresets.editorBaseUrlForProtocol(model, baseUrl, selected)
                    protocol = selected
                    editorGeneration++
                    testStatus = null
                    discoveredModels = emptyList()
                    catalogStatus = null
                }
                if (recommendedProtocol != null && recommendedProtocol != protocol) {
                    Text("当前协议已偏离预置推荐值：${recommendedProtocol.name}。切换协议后请测试连接。",
                        style = SyType.caption11.withReadingWeight(), color = colors.textSecondary)
                }
                SyTextField(apiKey, onValueChange = {
                    apiKey = it.take(8000); editorGeneration++; testStatus = null
                    discoveredModels = emptyList(); catalogStatus = null
                },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(if (savedRoute) R.string.advanced_replace_model_key
                        else R.string.advanced_model_key)) },
                    supportingText = {
                        fieldErrors.apiKey?.let { Text(it) }
                            ?: if (savedRoute) Text(stringResource(R.string.local_model_keep_key)) else Unit
                    },
                    isError = fieldErrors.apiKey != null,
                    visualTransformation = PasswordVisualTransformation())
                SyButton(
                    if (refreshingModels) stringResource(R.string.local_model_catalog_fetching)
                    else stringResource(R.string.local_model_catalog_refresh),
                    onClick = refreshModels,
                    enabled = !refreshingModels && !testing && !saving && baseUrl.isNotBlank() &&
                        (apiKey.isNotBlank() || credentialSourceProfileId != null),
                    modifier = Modifier.fillMaxWidth(),
                    variant = SyButtonVariant.Outline,
                )
                catalogStatus?.let { status ->
                    Text(status, style = SyType.small13.withReadingWeight(),
                        color = if (catalogError) colors.dangerInk else colors.textSecondary)
                }
                if (discoveredModels.isNotEmpty()) {
                    if (discoveredModels.size > 20) {
                        SyTextField(catalogSearch, onValueChange = { catalogSearch = it.take(128) },
                            modifier = Modifier.fillMaxWidth(), singleLine = true,
                            label = { Text(stringResource(R.string.local_model_catalog_search)) })
                        if (discoveredModels.size > 60) {
                            Text(stringResource(R.string.local_model_catalog_search_hint),
                                style = SyType.caption11.withReadingWeight(), color = colors.textTertiary)
                        }
                    }
                    SyMenu(
                        anchor = {
                            SyFlatSurface(shape = SyShapes.row,
                                color = androidx.compose.ui.graphics.Color.Transparent,
                                modifier = Modifier.fillMaxWidth()) {
                                Row(Modifier.fillMaxWidth().padding(SyMetric.gapSection),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text(stringResource(R.string.local_model_catalog_selector, discoveredModels.size),
                                        style = SyType.std14Strong.withReadingWeight(),
                                        color = colors.text, modifier = Modifier.weight(1f))
                                    Icon(FeatherIcons.ChevronRight, contentDescription = null)
                                }
                            }
                        },
                        items = visibleCatalogModels.map { discovered ->
                            SyMenuItem(discovered) {
                                if (editingProfileId != null) credentialSourceProfileId = editingProfileId
                                editingProfileId = null
                                model = discovered
                                custom = true
                                testStatus = null
                                editorGeneration++
                            }
                        },
                    )
                    Text(stringResource(R.string.local_model_catalog_hint),
                        style = SyType.caption11.withReadingWeight(), color = colors.textTertiary)
                }
                testStatus?.let { Text(it, style = SyType.small13.withReadingWeight(),
                    color = if (it.startsWith("连接成功")) colors.textSecondary else colors.dangerInk) }
                if (testing) Text(stringResource(R.string.local_model_testing))
                listOf(
                    LocalModelProbe.TEXT to R.string.local_model_test,
                    LocalModelProbe.TOOL to R.string.local_model_test_tools,
                    LocalModelProbe.IMAGE to R.string.local_model_test_image,
                ).forEach { (probe, label) ->
                    SyButton(stringResource(label),
                        onClick = {
                            testing = true
                            testStatus = null
                            val testedModel = model
                            val testedUrl = baseUrl
                            val testedKey = apiKey
                            val testedProtocol = protocol
                            val testedProfileId = editingProfileId
                            val testedCredentialSourceProfileId = credentialSourceProfileId
                            val testedGeneration = editorGeneration
                            // A connection probe verifies inference only; do not also call /models.
                            // Model catalog discovery has its own explicit action and error state.
                            scope.launch {
                                try {
                                    val result = viewModel.testLocalModel(testedKey, testedModel, testedUrl, testedProtocol, testedProfileId, testedCredentialSourceProfileId, probe)
                                    if (showEditor && editorGeneration == testedGeneration) testStatus = result
                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                    throw cancelled
                                } catch (error: Exception) {
                                    if (showEditor && editorGeneration == testedGeneration) {
                                        testStatus = catalogTestFailureFormat.format(error.message ?: catalogUnavailable)
                                    }
                                } finally {
                                    testing = false
                                }
                            }
                        }, enabled = !testing && model.isNotBlank() && baseUrl.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(), variant = SyButtonVariant.Outline)
                }

            }
        }
    }
    pendingRemoveId?.let { id ->
        SyResponsiveSheet(title = stringResource(R.string.local_model_remove),
            subtitle = stringResource(R.string.local_model_remove_confirm),
            onDismiss = { pendingRemoveId = null }, seamlessBackground = false) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(SyMetric.gapMd)) {
                SyButton(stringResource(R.string.common_cancel), onClick = { pendingRemoveId = null },
                    modifier = Modifier.weight(1f), variant = SyButtonVariant.Ghost)
                SyButton(stringResource(R.string.local_model_remove), onClick = {
                    viewModel.removeLocalModel(id)
                    pendingRemoveId = null
                }, modifier = Modifier.weight(1f), variant = SyButtonVariant.Danger)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ModelCapabilityTags(capabilities: Set<LocalModelCapability>) {
    if (capabilities.isEmpty()) return
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(SyMetric.gapXs),
        verticalArrangement = Arrangement.spacedBy(SyMetric.gapXs),
    ) {
        capabilities.sortedBy { it.ordinal }.forEach { capability ->
            SyPill(text = stringResource(modelCapabilityLabel(capability)))
        }
    }
}

private fun modelCapabilityLabel(capability: LocalModelCapability): Int = when (capability) {
    LocalModelCapability.TEXT -> R.string.local_model_capability_text
    LocalModelCapability.IMAGE -> R.string.local_model_capability_image
    LocalModelCapability.VIDEO -> R.string.local_model_capability_video
    LocalModelCapability.AUDIO -> R.string.local_model_capability_audio
    LocalModelCapability.MUSIC -> R.string.local_model_capability_music
}

@Composable
internal fun DeepSeekPricingCard(
    state: DeepSeekPricingState,
    viewModel: SettingsViewModel,
) {
    val colors = LocalSyColors.current
    val currentPeriod = DeepSeekBillingSchedule.periodAt(System.currentTimeMillis())
    val periodLabel = stringResource(
        if (currentPeriod == DeepSeekPricePeriod.PEAK) R.string.pricing_period_peak
        else R.string.pricing_period_off_peak,
    )
    val sourceLabel = if (state.lastUpdatedAt > 0L) {
        stringResource(
            R.string.pricing_updated_at,
            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                .format(Date(state.lastUpdatedAt)),
        )
    } else {
        stringResource(R.string.pricing_builtin_source)
    }

    SettingsCard(stringResource(R.string.pricing_deepseek_title)) {
        Text(
            stringResource(R.string.pricing_current_period, periodLabel),
            style = SyType.small13Strong.withReadingWeight(),
            color = colors.text,
        )
        Text(sourceLabel, style = SyType.caption11.withReadingWeight(), color = colors.textTertiary)
        Text(
            stringResource(R.string.pricing_source_official),
            style = SyType.caption11.withReadingWeight(),
            color = colors.textTertiary,
        )

        state.models.forEachIndexed { index, model ->
            if (index > 0) TrailRule()
            Column(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(vertical = TrailSpace.gap12),
                    verticalArrangement = Arrangement.spacedBy(TrailSpace.gap4),
                ) {
                    Text(model.displayName, style = TrailType.title.withTrailReadingWeight(), color = colors.text)
                    Text(
                        "${model.modelId} · ${model.version}",
                        style = SyType.caption11.withReadingWeight(),
                        color = colors.textTertiary,
                    )
                    Text(
                        stringResource(R.string.pricing_same_thinking),
                        style = SyType.caption11.withReadingWeight(),
                        color = colors.textSecondary,
                    )
                    Text(stringResource(R.string.pricing_unit_per_million),
                        style = SyType.small13.withReadingWeight(), color = colors.textSecondary)
                    PriceComparisonTable(
                        offPeak = PricePeriodValues(
                            label = stringResource(R.string.pricing_period_off_peak),
                            cacheHit = formatDeepSeekPrice(model.offPeak.cacheHitCnyPerMillion),
                            cacheMiss = formatDeepSeekPrice(model.offPeak.cacheMissCnyPerMillion),
                            output = formatDeepSeekPrice(model.offPeak.outputCnyPerMillion),
                            active = currentPeriod == DeepSeekPricePeriod.OFF_PEAK,
                        ),
                        peak = PricePeriodValues(
                            label = stringResource(R.string.pricing_period_peak),
                            cacheHit = formatDeepSeekPrice(model.peak.cacheHitCnyPerMillion),
                            cacheMiss = formatDeepSeekPrice(model.peak.cacheMissCnyPerMillion),
                            output = formatDeepSeekPrice(model.peak.outputCnyPerMillion),
                            active = currentPeriod == DeepSeekPricePeriod.PEAK,
                        ),
                    )
                }
            }
        }

        Text(
            stringResource(R.string.pricing_holiday_hint),
            style = SyType.caption11.withReadingWeight(),
            color = colors.textTertiary,
        )
        state.error?.let { error ->
            Text(
                stringResource(R.string.pricing_refresh_failed, error),
                style = SyType.caption11.withReadingWeight(),
                color = colors.dangerInk,
            )
        }
        SyButton(
            text = stringResource(
                if (state.refreshing) R.string.pricing_refreshing else R.string.pricing_refresh,
            ),
            onClick = viewModel::refreshDeepSeekPricing,
            enabled = !state.refreshing,
            variant = SyButtonVariant.Outline,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private val priceDisplayPrecision = MathContext(15, RoundingMode.HALF_EVEN)

/** A rate per million tokens is not a bill rounded to cents. Only tidy a floating-point tail
 * next to a shorter decimal (e.g. 0.1 + 0.2); keep genuine long rates and never imply free. */
internal fun formatDeepSeekPrice(value: Double?): String {
    if (value == null || !value.isFinite() || value < 0) return "—"
    val rate = BigDecimal.valueOf(value).stripTrailingZeros()
    val tidy = rate.round(priceDisplayPrecision).stripTrailingZeros()
    val floatNoise = tidy.precision() < priceDisplayPrecision.precision &&
        abs(tidy.toDouble() - value) <= 2 * Math.ulp(value)
    return (if (floatNoise) tidy else rate).toPlainString()
}

/** Client-side required-field feedback; canonical credential and endpoint checks remain in the model gateway. */
internal data class ApiModelEditorFormErrors(
    val model: String? = null,
    val baseUrl: String? = null,
    val apiKey: String? = null,
) {
    val valid: Boolean get() = model == null && baseUrl == null && apiKey == null
}

internal fun validateApiModelEditorForm(
    model: String,
    baseUrl: String,
    apiKey: String,
    hasSavedCredential: Boolean,
): ApiModelEditorFormErrors = ApiModelEditorFormErrors(
    model = if (model.isBlank()) "请输入模型名称" else null,
    baseUrl = if (baseUrl.isBlank()) "请输入模型接口地址" else null,
    apiKey = if (!hasSavedCredential && apiKey.isBlank()) "请填写该模型的密钥" else null,
)
