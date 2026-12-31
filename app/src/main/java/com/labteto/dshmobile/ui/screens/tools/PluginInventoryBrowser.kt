package com.labteto.dshmobile.ui.screens.tools

import com.shenyan.designsystem.foundation.SyMetric



import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.graphics.vector.ImageVector
import com.labteto.dshmobile.ui.shenyan.SySegment
import com.labteto.dshmobile.ui.shenyan.SySegmented
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import com.shenyan.designsystem.components.SyFlatSurface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.isActive
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import android.content.Intent
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import com.labteto.dshmobile.uicontract.UiMcpServerSnapshot as McpServerSnapshot
import com.labteto.dshmobile.uicontract.UiSkillSnapshot
import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.shenyan.SyButtonSize
import com.shenyan.designsystem.components.SyTextField
import com.shenyan.designsystem.components.SyInlineBanner
import com.shenyan.designsystem.components.SyBannerKind
import com.shenyan.designsystem.components.SyMaterialSurface
import com.shenyan.designsystem.components.SyMaterialTier
import com.shenyan.designsystem.components.SySwitchControl
import com.labteto.dshmobile.ui.components.SyEntryIcons
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.components.TrailIconAction
import com.shenyan.designsystem.components.TrailTopBar
import com.shenyan.designsystem.components.TrailRule
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight
import com.labteto.dshmobile.ui.screens.settings.TrailManagementHeading
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.withReadingWeight

private data class InventorySection(
    val id: String,
    val title: String,
    val entries: List<InventoryRow>,
)

private class SkillMutationReview(val skill: UiSkillSnapshot)

private data class InventoryRow(
    val id: String,
    val name: String,
    val detail: String,
    val connectedService: Boolean,
    val icon: ImageVector = FeatherIcons.Globe,
    val group: ExtensionGroup,
    val documentIcon: Int? = null,
    val available: Boolean = true,
    val modelInvocable: Boolean = true,
    val installedSkill: Boolean = false,
    val installablePreset: Boolean = false,
    val sourceUrl: String? = null,
    val sourceWarning: String? = null,
    val rollbackAvailable: Boolean = false,
    val sourceLabel: String = "",
    val marketState: ExtensionMarketState = ExtensionMarketState(ExtensionMarketStatus.BUILTIN, "内置能力 · 按需授权"),
    val requirements: List<SkillDependency> = emptyList(),
    val service: McpServerSnapshot? = null,
    val installedSnapshot: UiSkillSnapshot? = null,
)

/** Browses real installed/connected plugin inventory; does not advertise unsupported storefront apps. */
@Composable
internal fun PluginInventoryBrowser(
    localIds: List<String>,
    destination: CapabilityDestination = CapabilityDestination.OVERVIEW,
    connectedServices: List<McpServerSnapshot> = emptyList(),
    skills: List<com.labteto.dshmobile.local.presentation.LocalSkillUiEntry> = emptyList(),
    presets: List<com.labteto.dshmobile.local.presentation.LocalPresetSkillUiEntry> = emptyList(),
    pendingSkillUpdates: Map<String, String> = emptyMap(),
    upToDateSkills: Set<String> = emptySet(),
    createdSkillId: String? = null,
    skillEditor: com.labteto.dshmobile.local.presentation.LocalSkillEditorUiEntry? = null,
    savedSkillId: String? = null,
    embedded: Boolean = false,
    loading: Boolean = false,
    error: String? = null,
    inventoryRefreshing: Boolean = loading,
    hasInventorySnapshot: Boolean = localIds.isNotEmpty() || connectedServices.isNotEmpty() ||
        skills.isNotEmpty() || presets.isNotEmpty() || (!inventoryRefreshing && error == null),
    onRetry: (() -> Unit)? = null,
    onBack: () -> Unit,
    onManageConnections: (McpServerSnapshot?) -> Unit,
    onOpenSettings: () -> Unit = {},
    githubConfigured: Boolean = false,
    onGitHub: () -> Unit = {},
    onAddMcp: () -> Unit = {},
    onReturnToChat: () -> Unit,
    onUseCapability: ((String) -> Unit)? = null,
    onInstallPreset: ((String) -> Unit)? = null,
    onCreateSkill: ((String, String, String, String) -> Unit)? = null,
    onImportSkill: (() -> Unit)? = null,
    onInstallGitHubSkill: ((String) -> Unit)? = null,
    onConnectSkillMcp: ((String, String) -> Unit)? = null,
    onRemoveSkill: ((String) -> Unit)? = null,
    onShareSkillPackage: ((String) -> Unit)? = null,
    onCheckSkillUpdate: ((String) -> Unit)? = null,
    onUpgradeSkill: ((String, String) -> Unit)? = null,
    onRollbackSkill: ((String) -> Unit)? = null,
    onOpenSkillEditor: ((String) -> Unit)? = null,
    onCloseSkillEditor: (() -> Unit)? = null,
    onSaveSkillDocument: ((String, String) -> Unit)? = null,
    onSetSkillModelInvocable: ((String, Boolean) -> Unit)? = null,
    verifyInstalledSkill: ((UiSkillSnapshot) -> Boolean)? = null,
) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    val context = LocalContext.current
    val skillCreationPrompt = stringResource(R.string.skills_create_in_chat_prompt)
    var showMarketActions by remember { mutableStateOf(false) }
    var addedOnly by rememberSaveable(destination) { mutableStateOf(true) }
    var kindFilter by rememberSaveable(destination) {
        mutableStateOf(when (destination) {
            CapabilityDestination.SKILLS -> ExtensionKind.SKILL
            CapabilityDestination.PLUGINS -> ExtensionKind.PLUGIN
            CapabilityDestination.GITHUB, CapabilityDestination.MCP -> ExtensionKind.CONNECTOR
            else -> null
        })
    }
    var catalogueQuery by rememberSaveable { mutableStateOf("") }
    var showOwnedInDiscover by rememberSaveable { mutableStateOf(false) }
    var selectedRow by remember { mutableStateOf<InventoryRow?>(null) }
    var showCreateSkill by remember { mutableStateOf(false) }
    var removeSkillChoice by remember { mutableStateOf<SkillMutationReview?>(null) }
    var sharePackageSkillName by remember { mutableStateOf<String?>(null) }
    var upgradeSkillChoice by remember { mutableStateOf<Pair<UiSkillSnapshot, String>?>(null) }
    var rollbackSkillChoice by remember { mutableStateOf<SkillMutationReview?>(null) }
    var editorSkill by remember { mutableStateOf<SkillMutationReview?>(null) }
    var newSkillId by remember { mutableStateOf("") }
    var showGitHubImport by remember { mutableStateOf(false) }
    var githubImportUrl by remember { mutableStateOf("") }
    var newSkillDisplayName by remember { mutableStateOf("") }
    var newSkillDescription by remember { mutableStateOf("") }
    var newSkillBody by remember { mutableStateOf("") }
    var editedSkillBody by remember { mutableStateOf("") }
    var editedSkillDisplayName by remember { mutableStateOf("") }
    val inventoryActionable = hasInventorySnapshot && !inventoryRefreshing && !loading && error == null
    val writeEpoch = remember(inventoryActionable, skills) { Any() }
    val currentWriteEpoch by rememberUpdatedState(writeEpoch)
    val currentPendingUpdates by rememberUpdatedState(pendingSkillUpdates)
    val writesScope = rememberCoroutineScope()
    fun skillAvailable(skill: UiSkillSnapshot) =
        canWriteInstalledSkill(skill, inventoryActionable, skills)
    fun writeSkill(skill: UiSkillSnapshot, action: () -> Unit) {
        if (writesScope.isActive && currentWriteEpoch === writeEpoch && skillAvailable(skill) &&
            verifyInstalledSkill?.invoke(skill) != false
        ) action()
    }
    @Composable fun InventoryReviewStatus(skill: UiSkillSnapshot? = null) {
        when {
            inventoryRefreshing || !hasInventorySnapshot && error == null ->
                TrailCapabilityReadStatus("detail-refreshing", stringResource(R.string.trail_capability_refreshing))
            error != null -> TrailCapabilityReadStatus(
                "detail-stale", error, stringResource(R.string.trail_skill_inventory_read_only),
                onRetry?.let { stringResource(R.string.common_retry) to it }, error = true,
            )
            skill != null && !canWriteInstalledSkill(skill, true, skills) ->
                TrailCapabilityReadStatus("detail-target-changed", stringResource(R.string.mcp_inventory_changed), error = true)
        }
    }
    LaunchedEffect(createdSkillId) {
        if (showCreateSkill && createdSkillId != null && createdSkillId == newSkillId) {
            showCreateSkill = false
            newSkillId = ""
            newSkillDisplayName = ""
            newSkillDescription = ""
            newSkillBody = ""
        }
    }
    LaunchedEffect(skillEditor?.id, skillEditor?.document) {
        if (skillEditor != null) {
            editedSkillBody = skillEditor.document
            editedSkillDisplayName = skills.firstOrNull { it.name == skillEditor.id }?.displayName.orEmpty()
        }
    }
    // The built-in skill runtime is represented by individual installed skills.
    // GitHub's built-in service is managed from the single canonical connector card.
    val local = localIds.filterNot { it == "android-local-builtins" || it == "github-connector" }
        .distinct().sorted().map { id ->
        val label = when (id) {
            "android-local-builtins" -> stringResource(R.string.skills_title)
            "android-runtime" -> stringResource(R.string.tools_capability_terminal)
            "local-language-server" -> stringResource(R.string.tools_capability_code)
            "android-device" -> stringResource(R.string.tools_capability_device)
            "local-vision" -> stringResource(R.string.tools_capability_vision)
            "android-automation", "android-webhook" -> stringResource(R.string.tools_capability_automation)
            else -> id
        }
        val (hint, icon) = when (id) {
            "android-local-builtins" -> R.string.plugin_skills_hint to FeatherIcons.BookOpen
            "android-runtime" -> R.string.plugin_terminal_hint to FeatherIcons.Terminal
            "local-language-server" -> R.string.plugin_code_hint to FeatherIcons.Code
            "android-device" -> R.string.plugin_device_hint to FeatherIcons.Device
            "local-vision" -> R.string.plugin_vision_hint to FeatherIcons.Image
            "android-automation", "android-webhook" -> R.string.plugin_automation_hint to FeatherIcons.Clock
            else -> R.string.plugin_external_hint to FeatherIcons.Tool
        }
        val copy = extensionPresentation(id, label, stringResource(hint), ExtensionKind.PLUGIN)
        InventoryRow("local:$id", copy.title, copy.description, connectedService = false,
            icon = copy.icon, group = copy.group, documentIcon = copy.documentIcon,
            sourceLabel = "777 · 随应用安装",
            marketState = ExtensionMarketState(
                ExtensionMarketStatus.BUILTIN, "已内置", "调用时核验实际授权",
            ))
    }
    val connected = connectedServices.sortedBy { it.id }.map { server ->
        val copy = extensionPresentation(server.id, server.id, "", ExtensionKind.CONNECTOR)
        InventoryRow(
            id = "service:" + server.id,
            name = if (server.id.equals("github", ignoreCase = true)) "GitHub · MCP" else copy.title,
            detail = stringResource(R.string.tools_server_summary, server.transport.uppercase(), server.tools.size),
            service = server,
            connectedService = true,
            available = false,
            sourceLabel = "MCP · ${server.transport.uppercase()}",
            marketState = connectorMarketState(server.registration, server.connection),
            icon = copy.icon,
            group = copy.group,
        )
    }
    val installedSkills = skills.map { skill ->
        val dependencies = remember(skill.requirements, connectedServices, onConnectSkillMcp != null) {
            skillDependencyPlan(skill.requirements, connectedServices, canAuthorize = onConnectSkillMcp != null)
        }
        val copy = extensionPresentation(skill.name, skill.displayName, skill.description, ExtensionKind.SKILL)
        InventoryRow("skill:" + skill.name, copy.title, copy.description,
            connectedService = false, icon = copy.icon, group = copy.group,
            documentIcon = copy.documentIcon,
            available = true, modelInvocable = skill.modelInvocable, installedSkill = true,
            sourceUrl = skill.sourceUrl,
            installedSnapshot = skill,
            sourceWarning = skill.sourceWarning,
            rollbackAvailable = skill.rollbackAvailable,
            requirements = dependencies,
            sourceLabel = if (skill.sourceUrl != null) "GitHub · 已固定来源" else "777 · 本地技能",
            marketState = installedSkillMarketState(skill.modelInvocable, skill.sourceWarning, dependencies))
    }
    val installedSkillIds = skills.mapTo(hashSetOf()) { it.name }
    val availablePresets = presets.filterNot { it.installed || it.id in installedSkillIds }.map { preset ->
        val copy = extensionPresentation(preset.id, preset.title, preset.description, ExtensionKind.SKILL)
        InventoryRow("skill:" + preset.id, copy.title, copy.description,
            connectedService = false, icon = copy.icon, group = copy.group,
            documentIcon = copy.documentIcon,
            available = false, installablePreset = true,
            sourceLabel = "777 · 内置精选",
            marketState = ExtensionMarketState(ExtensionMarketStatus.INSTALLABLE, "待安装"))
    }
    val githubVisual = extensionPresentation("github", "GitHub", "", ExtensionKind.CONNECTOR)
    val github = InventoryRow(
        id = "connector:github",
        name = "GitHub",
        detail = if (githubConfigured) "代码仓库与开发协作 · 已配置" else "连接代码仓库，浏览与管理项目",
        connectedService = githubConfigured,
        available = false,
        icon = githubVisual.icon,
        group = githubVisual.group,
        documentIcon = githubVisual.documentIcon,
        sourceLabel = "777 · GitHub 连接器",
        marketState = if (githubConfigured)
            ExtensionMarketState(ExtensionMarketStatus.INSTALLED, "已配置")
        else ExtensionMarketState(ExtensionMarketStatus.NEEDS_SETUP, "待连接"),
    )
    val addMcpVisual = extensionPresentation("new-mcp", "添加 MCP 连接器", "", ExtensionKind.CONNECTOR)
    val addMcp = InventoryRow(
        id = "connector:add-mcp",
        name = "添加 MCP 连接器",
        detail = "连接新的外部工具服务",
        connectedService = false,
        available = false,
        icon = FeatherIcons.Plus,
        group = addMcpVisual.group,
        sourceLabel = "777 · MCP",
        marketState = ExtensionMarketState(ExtensionMarketStatus.INSTALLABLE, "可添加"),
    )
    val catalogue = when (kindFilter) {
        ExtensionKind.SKILL -> installedSkills + availablePresets
        ExtensionKind.PLUGIN -> local
        ExtensionKind.CONNECTOR -> connected + listOf(github, addMcp)
        null -> local + connected + installedSkills + availablePresets + listOf(github, addMcp)
    }
    val isAdded: (InventoryRow) -> Boolean = { item ->
        marketplaceTabAllows(
            addedOnly = true,
            installedSkill = item.installedSkill,
            connectedService = item.connectedService,
            localPlugin = item.id.startsWith("local:"),
            configuredConnector = item.id == "connector:github" && githubConfigured,
        )
    }
    val query = catalogueQuery.trim()
    val originalSkillText = buildMap {
        skills.forEach { put("skill:${it.name}", listOf(it.displayName.orEmpty(), it.description)) }
        presets.filterNot { it.id in installedSkillIds }.forEach {
            put("skill:${it.id}", listOf(it.title, it.description))
        }
    }
    val matchesSearch: (InventoryRow) -> Boolean = { item ->
        (listOf(item.id, item.name, item.detail, item.sourceLabel, item.marketState.label) + originalSkillText[item.id].orEmpty())
            .any { it.contains(query, ignoreCase = true) }
    }
    val owned = catalogue.filter(isAdded).filter(matchesSearch).sortedBy { it.name }
    val discoverable = catalogue.filterNot(isAdded).filter(matchesSearch).sortedBy { it.name }
    val visible = if (addedOnly) owned else discoverable
    val isConnector: (InventoryRow) -> Boolean = {
        it.id.startsWith("service:") || it.id.startsWith("connector:")
    }
    val needsAttention = visible.filter { it.marketState.status in listOf(
        ExtensionMarketStatus.NEEDS_SETUP, ExtensionMarketStatus.FAILED, ExtensionMarketStatus.UNSUPPORTED,
    ) }
    val sections = if (addedOnly) {
        listOf(
            InventorySection("owned-attention", stringResource(R.string.trail_capability_needs_attention), needsAttention),
            InventorySection("owned-extensions", stringResource(R.string.trail_capability_extensions),
                visible.minus(needsAttention.toSet()).filterNot(isConnector)),
            InventorySection("owned-connectors", stringResource(R.string.trail_capability_connectors),
                visible.minus(needsAttention.toSet()).filter(isConnector)),
        )
    } else {
        listOf(
            InventorySection("discover-extensions", stringResource(R.string.trail_capability_available_extensions), visible.filterNot(isConnector)),
            InventorySection("discover-connectors", stringResource(R.string.trail_capability_available_connectors), visible.filter(isConnector)),
        ) + if (showOwnedInDiscover) listOf(
            InventorySection("discover-owned-extensions", "已添加的技能与插件", owned.filterNot(isConnector)),
            InventorySection("discover-owned-connectors", "已登记或内置的服务", owned.filter(isConnector)),
        ) else emptyList()
    }

    val trail = LocalTrailColors.current
    SyFlatSurface(Modifier.fillMaxSize(), color = trail.paper) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
        val inset = TrailSpace.pageInset(maxWidth)
        Column(if (embedded) Modifier.fillMaxSize() else Modifier.fillMaxSize().safeDrawingPadding()) {
            if (!embedded) TrailTopBar(
                title = stringResource(R.string.tools_catalog_title),
                onBack = onBack,
            )
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth()
                    .testTag("capability-inventory-list"),
                contentPadding = PaddingValues(
                    horizontal = inset,
                    vertical = TrailSpace.gap8,
                ),
                verticalArrangement = Arrangement.spacedBy(TrailSpace.gap4),
            ) {
                item(key = "inventory-navigation") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
                    ) {
                        TrailOwnershipTabs(addedOnly, { addedOnly = it },
                            Modifier.weight(1f).testTag("plugin-ownership-tabs"))
                        TrailIconAction(
                            icon = SyEntryIcons.Settings,
                            label = stringResource(R.string.capability_settings_action),
                            onClick = onOpenSettings,
                            modifier = Modifier.testTag("capability-settings-entry"),
                        )
                    }
                }
                item(key = "inventory-search") {
                    SyTextField(
                        value = catalogueQuery,
                        onValueChange = { catalogueQuery = it.take(128) },
                        modifier = Modifier.fillMaxWidth().testTag("plugin-inventory-search"),
                        placeholder = {
                            Text(stringResource(R.string.tools_catalog_search),
                                style = TrailType.support.withTrailReadingWeight(), color = trail.supporting)
                        },
                        singleLine = true,
                    )
                }
                item(key = "inventory-filter") {
                    val label = when (kindFilter) {
                        ExtensionKind.SKILL -> R.string.capability_filter_skills
                        ExtensionKind.PLUGIN -> R.string.capability_filter_plugins
                        ExtensionKind.CONNECTOR -> R.string.capability_filter_connectors
                        null -> R.string.capability_filter_skill_action
                    }
                    TrailButton(
                        stringResource(label),
                        { kindFilter = if (kindFilter == null) ExtensionKind.SKILL else null },
                        modifier = Modifier.testTag(if (kindFilter == null) "capability-filter-skills" else "capability-clear-kind-filter"),
                        kind = TrailButtonKind.QUIET,
                    )
                }
                if (!addedOnly) {
                    item(key = "inventory-add") {
                        TrailButton(
                            stringResource(R.string.capability_add_action), { showMarketActions = true },
                            modifier = Modifier.fillMaxWidth().testTag("plugin-inventory-more"),
                        )
                    }
                }
                if (inventoryRefreshing) {
                    item(key = "inventory-refreshing") {
                        TrailCapabilityReadStatus(
                            state = if (hasInventorySnapshot) "refreshing" else "loading",
                            title = stringResource(if (hasInventorySnapshot) R.string.trail_capability_refreshing
                                else R.string.trail_capability_loading),
                        )
                    }
                } else if (error != null) {
                    item(key = "inventory-error") {
                        TrailCapabilityReadStatus(
                            state = if (hasInventorySnapshot) "stale" else "unavailable",
                            title = error,
                            detail = stringResource(if (hasInventorySnapshot) R.string.trail_capability_stale
                                else R.string.trail_capability_unavailable),
                            recovery = onRetry?.let { stringResource(R.string.common_retry) to it },
                            error = true,
                        )
                    }
                }
                if (!inventoryRefreshing && error == null && sections.none { it.entries.isNotEmpty() }) {
                    item(key = "inventory-empty") {
                        when {
                            query.isNotEmpty() -> TrailCapabilityReadStatus(
                                "no-match", stringResource(R.string.tools_catalog_no_match),
                                stringResource(R.string.trail_capability_no_match_next),
                                stringResource(R.string.trail_capability_search_clear) to { catalogueQuery = "" },
                            )
                            kindFilter != null -> TrailCapabilityReadStatus(
                                "filtered-empty", stringResource(R.string.capability_filter_empty),
                                stringResource(R.string.trail_capability_filter_empty_next),
                                stringResource(R.string.trail_capability_search_clear) to { kindFilter = null },
                            )
                            addedOnly -> TrailCapabilityReadStatus(
                                "empty", stringResource(R.string.trail_capability_empty),
                                stringResource(R.string.trail_capability_empty_next),
                                stringResource(R.string.trail_capability_discover_next) to { addedOnly = false },
                            )
                            else -> TrailCapabilityReadStatus(
                                "discover-empty", stringResource(R.string.trail_capability_discover_empty),
                                stringResource(R.string.trail_capability_discover_empty_next),
                            )
                        }
                    }
                }
                sections.filter { hasInventorySnapshot && it.entries.isNotEmpty() }.forEach { section ->
                    item(key = "heading:" + section.id) {
                        TrailManagementHeading(section.title,
                            Modifier.fillMaxWidth().padding(top = TrailSpace.gap16, bottom = TrailSpace.gap4))
                    }
                    items(section.entries, key = { it.id }) { item ->
                        TrailRule()
                        ExtensionCatalogCard(
                            id = item.id,
                            title = item.name,
                            description = item.detail,
                            icon = item.icon,
                            accent = item.group.accent(colors),
                            documentIcon = item.documentIcon,
                            marketState = item.marketState,
                            onOpen = {
                                when (item.id) {
                                    "connector:github" -> onGitHub()
                                    "connector:add-mcp" -> onAddMcp()
                                    else -> selectedRow = item
                                }
                            },
                        )
                    }
                }
                if (!addedOnly && owned.isNotEmpty()) {
                    item(key = "discover-owned-toggle") {
                        SyButton(
                            text = if (showOwnedInDiscover) "收起已添加（${owned.size}）"
                                   else "查看已添加（${owned.size}）",
                            variant = SyButtonVariant.Ghost,
                            onClick = { showOwnedInDiscover = !showOwnedInDiscover },
                            modifier = Modifier.fillMaxWidth().testTag("discover-owned-toggle"),
                        )
                    }
                }
            }
        }
        }
    }
    selectedRow?.let { selected ->
        // Reproject from the authoritative inventory after installs or connection changes.
        val live = catalogue.firstOrNull { it.id == selected.id }
        val selectedSkill = selected.installedSnapshot
        if ((live == null && selectedSkill == null) ||
            (selected.service != null && selected.service.resolveIn(connectedServices) == null)) {
            ExtensionDetailPage(
                title = selected.name,
                onDismiss = { selectedRow = null },
                footer = {
                    SyButton(
                        text = stringResource(R.string.common_back),
                        onClick = { selectedRow = null },
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
            ) { Text(stringResource(R.string.mcp_inventory_changed)) }
            return@let
        }
        // Keep the reviewed skill readable on failure or replacement, never render the
        // replacement's controls under a detail opened for the old skill.
        val item = if (selectedSkill != null && live?.installedSnapshot != selectedSkill) selected
            else checkNotNull(live)
        val installed = item.installedSnapshot
        var requirementsExpanded by remember(item.id) { mutableStateOf(false) }
        val primary = item.requirements.firstNotNullOfOrNull { it.action }
        // An old click must not authorize a different service, even after A → B → A.
        val revision = remember(item.id, item.requirements, connectedServices, inventoryActionable, installed) { Any() }
        val current by rememberUpdatedState(revision)
        val scope = rememberCoroutineScope()
        val actionable = inventoryActionable && (installed == null || skillAvailable(installed))
        fun perform(action: DependencyAction) {
            if (!actionable || !scope.isActive || current !== revision || selectedRow !== selected) return
            action.perform(
                connect = { id, endpoint ->
                    selectedRow = null
                    onConnectSkillMcp?.invoke(id, endpoint)
                },
                inspect = { service ->
                    selectedRow = null
                    onManageConnections(service)
                },
                review = { requirementsExpanded = true },
            )
        }
        ExtensionDetailPage(
            title = item.name,
            onDismiss = { selectedRow = null },
            footer = {
                val usePrompt = if (item.installedSkill)
                    "@skill:${item.id.substringAfter(":")}\n"
                else stringResource(R.string.plugin_use_prompt, item.name, item.id.substringAfter(":"))
                val canInstallPreset = item.installablePreset && onInstallPreset != null
                SyButton(
                    text = when {
                        loading -> "正在安装或授权…"
                        canInstallPreset -> "安装"
                        primary != null -> primary.label
                        item.installedSkill -> "使用"
                        item.service != null -> "管理连接 · ${item.service.id}"
                        onUseCapability != null && item.available -> "使用"
                        else -> "返回对话"
                    },
                    modifier = Modifier.fillMaxWidth().testTag("plugin-detail-primary-action"),
                    enabled = !loading && if (canInstallPreset || primary != null || item.service != null)
                        actionable else true,
                    size = SyButtonSize.Large,
                    onClick = {
                        when {
                            canInstallPreset -> {
                                if (actionable && scope.isActive && current === revision && selectedRow === selected) {
                                    onInstallPreset(item.id.substringAfter(":"))
                                }
                            }
                            primary != null -> perform(primary)
                            item.service != null -> perform(DependencyAction.Inspect(item.service))
                            onUseCapability != null && item.available -> {
                                selectedRow = null
                                onUseCapability(usePrompt)
                            }
                            else -> { selectedRow = null; onReturnToChat() }
                        }
                    },
                )
            },
        ) {
            InventoryReviewStatus(installed)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap12),
            ) {
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    if (item.documentIcon != null) androidx.compose.foundation.Image(
                        painter = painterResource(item.documentIcon), contentDescription = null,
                        modifier = Modifier.size(36.dp),
                    ) else Icon(item.icon, contentDescription = null,
                        tint = trail.accentStrong, modifier = Modifier.size(TrailSpace.icon))
                }
                Text(item.detail, modifier = Modifier.weight(1f),
                    style = TrailType.body.withTrailReadingWeight(), color = trail.text)
            }
            if (item.sourceLabel.isNotBlank()) {
                Text(item.sourceLabel, style = SyType.caption11.withReadingWeight(), color = colors.textTertiary)
            }
            Text(item.marketState.label, style = SyType.small13Strong.withReadingWeight(),
                color = if (item.marketState.status in setOf(ExtensionMarketStatus.NEEDS_SETUP,
                    ExtensionMarketStatus.FAILED, ExtensionMarketStatus.UNSUPPORTED,
                    ExtensionMarketStatus.REGISTERED, ExtensionMarketStatus.CONNECTING))
                    colors.warningInk else colors.successInk)
            if (item.marketState.advice.isNotBlank() && item.requirements.isEmpty()) {
                Text(item.marketState.advice, style = SyType.small13.withReadingWeight(),
                    color = colors.textSecondary)
            }
            if (item.requirements.isNotEmpty()) {
                SyMaterialSurface(
                    modifier = Modifier.fillMaxWidth().testTag("skill-dependency-summary"),
                    tier = SyMaterialTier.L2_BAR,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(SyMetric.radiusControl),
                    onClick = { requirementsExpanded = !requirementsExpanded },
                ) {
                    Row(Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("运行依赖 · ${item.requirements.size} 项",
                            style = SyType.std14Strong, color = colors.text)
                        Icon(FeatherIcons.ChevronDown, contentDescription = "展开运行依赖",
                            tint = colors.textSecondary)
                    }
                }
                if (requirementsExpanded) {
                    item.requirements.forEach { step ->
                        val requirement = step.requirement
                        val action = step.action
                        Text(
                            "${step.label} · ${requirement.description.ifBlank { requirement.value }}",
                            style = SyType.small13.withReadingWeight(),
                            color = if (action == null && !requirement.type.equals("mcp", true)) {
                                colors.successInk
                            } else colors.warningInk,
                        )
                        if (action != null && action !== primary && action !is DependencyAction.Review) {
                            SyButton(
                                text = action.label,
                                enabled = actionable,
                                variant = SyButtonVariant.Info,
                                onClick = { perform(action) },
                            )
                        }
                    }
                    if (item.requirements.any { it.action is DependencyAction.Review }) {
                        Text("请核对技能声明，确认目标后再手动管理连接。", style = SyType.small13, color = colors.textSecondary)
                        SyButton(
                            text = "查看连接器",
                            enabled = actionable,
                            variant = SyButtonVariant.Ghost,
                            onClick = { selectedRow = null; onManageConnections(null) },
                        )
                    }
                }
            }
            if (item.installedSkill && !item.modelInvocable) {
                Text(stringResource(R.string.skills_manual_only), style = SyType.small13.withReadingWeight(), color = colors.textTertiary)
            }
            item.sourceWarning?.let { warning ->
                Text(
                    warning,
                    style = SyType.small13.withReadingWeight(),
                    color = colors.textSecondary,
                    modifier = Modifier.testTag("skill-source-warning"),
                )
            }
            if (installed != null && item.sourceUrl != null) {
                Text(
                    "已固定 GitHub 来源版本：${item.sourceUrl.substringAfter("/tree/").substringBefore('/').take(12)}",
                    style = SyType.small13.withReadingWeight(),
                    color = colors.textSecondary,
                )
                if (onCheckSkillUpdate != null) {
                    SyButton(
                        text = "检查更新",
                        variant = SyButtonVariant.Info,
                        enabled = actionable,
                        modifier = Modifier.testTag("skill-check-update"),
                        onClick = { if (selectedRow === selected) writeSkill(installed) { onCheckSkillUpdate(installed.name) } },
                    )
                    val skillId = item.id.substringAfter(":")
                    val revision = pendingSkillUpdates[skillId]
                    if (revision != null && onUpgradeSkill != null) {
                        Text(
                            "发现新版本：${revision.take(12)}",
                            style = SyType.small13.withReadingWeight(),
                            color = colors.textSecondary,
                            modifier = Modifier.testTag("skill-update-available"),
                        )
                        SyButton(
                            text = "升级到此版本",
                            variant = SyButtonVariant.Info,
                            enabled = actionable,
                            modifier = Modifier.testTag("skill-upgrade"),
                            onClick = {
                                if (selectedRow === selected) writeSkill(installed) {
                                    upgradeSkillChoice = installed to revision
                                    selectedRow = null
                                }
                            },
                        )
                    } else if (skillId in upToDateSkills) {
                        Text(
                            "当前已是最新版本",
                            style = SyType.small13.withReadingWeight(),
                            color = colors.textSecondary,
                            modifier = Modifier.testTag("skill-update-current"),
                        )
                    }
                }
                SyButton(
                    text = "分享原始来源",
                    variant = SyButtonVariant.Ghost,
                    enabled = !loading,
                    modifier = Modifier.testTag("skill-share-source"),
                    onClick = {
                        val share = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, item.sourceUrl)
                        }
                        context.startActivity(Intent.createChooser(share, "分享技能来源"))
                    },
                )
            }

            if (installed != null && item.rollbackAvailable && onRollbackSkill != null) {
                SyButton(
                    text = "恢复上一版本",
                    variant = SyButtonVariant.Ghost,
                    enabled = actionable,
                    modifier = Modifier.testTag("skill-rollback"),
                    onClick = {
                        if (selectedRow === selected) writeSkill(installed) {
                            rollbackSkillChoice = SkillMutationReview(installed)
                            selectedRow = null
                        }
                    },
                )
            }
            if (item.installedSkill && onShareSkillPackage != null) {
                SyButton(
                    text = "分享完整技能包",
                    variant = SyButtonVariant.Info,
                    enabled = !loading,
                    modifier = Modifier.testTag("skill-share-package"),
                    onClick = {
                        sharePackageSkillName = item.id.substringAfter(":")
                        selectedRow = null
                    },
                )
            }

            if (installed != null && onOpenSkillEditor != null) {
                SyButton(
                    text = stringResource(R.string.skills_edit),
                    variant = SyButtonVariant.Info,
                    enabled = actionable,
                    onClick = {
                        if (selectedRow === selected) writeSkill(installed) {
                            editorSkill = SkillMutationReview(installed)
                            onOpenSkillEditor(installed.name)
                            selectedRow = null
                        }
                    },
                )
            }
            if (installed != null && onSetSkillModelInvocable != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        stringResource(R.string.skills_auto_invocation),
                        style = SyType.std14.withReadingWeight(),
                        color = colors.textSecondary,
                    )
                    SySwitchControl(
                        modifier = Modifier.testTag("skill-model-invocable"),
                        enabled = actionable,
                        checked = item.modelInvocable,
                        onCheckedChange = {
                            if (selectedRow === selected) writeSkill(installed) {
                                onSetSkillModelInvocable(installed.name, it)
                                selectedRow = null
                            }
                        },
                    )
                }
            }
            if (installed != null && onRemoveSkill != null) {
                SyButton(
                    text = stringResource(R.string.common_remove),
                    variant = SyButtonVariant.Info,
                    enabled = actionable,
                    modifier = Modifier.testTag("skill-remove"),
                    onClick = {
                        if (selectedRow === selected) writeSkill(installed) {
                            removeSkillChoice = SkillMutationReview(installed)
                            selectedRow = null
                        }
                    },
                )
            }
        }
    }
    if (showMarketActions) {
        SyResponsiveSheet(title = stringResource(R.string.capability_add_action),
            onDismiss = { showMarketActions = false }, scrollable = true) {
            if (onImportSkill != null) SyButton(
                text = "导入技能文件",
                onClick = { showMarketActions = false; onImportSkill() },
                modifier = Modifier.fillMaxWidth().testTag("skill-import-file"),
            )
            if (onUseCapability != null) SyButton(
                text = "对话创建技能", variant = SyButtonVariant.Ghost,
                onClick = { showMarketActions = false; onUseCapability(skillCreationPrompt) },
                modifier = Modifier.fillMaxWidth().testTag("skill-create-in-chat"),
            )
            if (onInstallGitHubSkill != null) SyButton(
                text = "从 GitHub 安装技能", variant = SyButtonVariant.Ghost,
                onClick = { showMarketActions = false; showGitHubImport = true },
                modifier = Modifier.fillMaxWidth().testTag("skill-install-github"),
            )
            if (onCreateSkill != null) SyButton(
                text = "手动创建技能", variant = SyButtonVariant.Ghost,
                onClick = { showMarketActions = false; showCreateSkill = true },
                modifier = Modifier.fillMaxWidth().testTag("skill-create-manual"),
            )
            SyButton(text = "添加 MCP 连接器", variant = SyButtonVariant.Ghost,
                onClick = { showMarketActions = false; onAddMcp() },
                modifier = Modifier.fillMaxWidth().testTag("capability-menu-add-mcp"))
        }
    }
    if (showGitHubImport && onInstallGitHubSkill != null) {
        SyResponsiveSheet(
            title = "从 GitHub 安装技能",
            subtitle = "选择包含 SKILL.md 的公开仓库目录；安装后检查工具和授权",
            onDismiss = { showGitHubImport = false },
            footer = {
                SyButton(
                    text = "确认安装",
                    enabled = !loading && githubImportUrl.trim().let {
                        it.startsWith("https://github.com/", ignoreCase = true) ||
                            it.startsWith("github.com/", ignoreCase = true)
                    },
                    onClick = {
                        val source = githubImportUrl.trim()
                        showGitHubImport = false
                        onInstallGitHubSkill(source)
                    },
                    modifier = Modifier.fillMaxWidth().testTag("skill-install-github-confirm"),
                )
            },
        ) {
            SyTextField(
                value = githubImportUrl,
                onValueChange = { githubImportUrl = it.take(2048) },
                label = { Text("GitHub 技能目录链接") },
                supportingText = { Text("例如 github.com/owner/repo/tree/main/skills/skill-name") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    if (showCreateSkill && onCreateSkill != null) {
        val validId = newSkillId.matches(Regex("[a-z][a-z0-9-]{1,47}"))
        val validName = newSkillDisplayName.trim().length in 1..40 &&
            newSkillDisplayName.any { it in '\u4e00'..'\u9fff' }
        val canCreate = validId && validName && newSkillDescription.isNotBlank() &&
            newSkillDescription.length <= 240 &&
            newSkillBody.isNotBlank()
        SyResponsiveSheet(
            title = stringResource(R.string.skills_create),
            onDismiss = { showCreateSkill = false },
            scrollable = true,
            footer = {
                SyButton(
                    text = stringResource(R.string.skills_install),
                    onClick = {
                        onCreateSkill(newSkillId, newSkillDisplayName.trim(), newSkillDescription, newSkillBody)
                    },
                    enabled = canCreate && !loading,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
        ) {
            SyTextField(
                value = newSkillId,
                onValueChange = { newSkillId = it },
                label = { Text(stringResource(R.string.skills_id_label)) },
                supportingText = { Text(stringResource(R.string.skills_id_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            SyTextField(
                value = newSkillDisplayName,
                onValueChange = { newSkillDisplayName = it },
                label = { Text(stringResource(R.string.skills_display_name_label)) },
                supportingText = { Text(stringResource(R.string.skills_display_name_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            SyTextField(
                value = newSkillDescription,
                onValueChange = { newSkillDescription = it },
                label = { Text(stringResource(R.string.skills_description_label)) },
                modifier = Modifier.fillMaxWidth(),
            )
            SyTextField(
                value = newSkillBody,
                onValueChange = { newSkillBody = it },
                label = { Text(stringResource(R.string.skills_instruction_label)) },
                minLines = 5,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    upgradeSkillChoice?.let { reviewed ->
        val (skill, revision) = reviewed
        SyResponsiveSheet(
            title = "确认升级技能",
            onDismiss = { upgradeSkillChoice = null },
            scrollable = true,
            footer = {
                SyButton(
                    text = "确认升级",
                    enabled = skillAvailable(skill) && pendingSkillUpdates[skill.name] == revision,
                    modifier = Modifier.fillMaxWidth().testTag("skill-upgrade-confirm"),
                    onClick = {
                        if (upgradeSkillChoice === reviewed && currentPendingUpdates[skill.name] == revision) writeSkill(skill) {
                            upgradeSkillChoice = null
                            onUpgradeSkill?.invoke(skill.name, revision)
                        }
                    },
                )
            },
        ) {
            InventoryReviewStatus(skill)
            Text(
                "将升级 ${skill.name} 到版本 ${revision.take(12)}。安装前会验证新包，并保存当前完整技能作为上一版本；如果修改过本地规则，可通过“恢复上一版本”找回。",
                style = SyType.std14.withReadingWeight(), color = colors.textSecondary,
            )
        }
    }
    rollbackSkillChoice?.let { review ->
        val skill = review.skill
        SyResponsiveSheet(
            title = "恢复上一版本",
            onDismiss = { rollbackSkillChoice = null },
            scrollable = true,
            footer = {
                SyButton(
                    text = "确认恢复",
                    enabled = skillAvailable(skill),
                    modifier = Modifier.fillMaxWidth().testTag("skill-rollback-confirm"),
                    onClick = {
                        if (rollbackSkillChoice === review) writeSkill(skill) {
                            rollbackSkillChoice = null
                            onRollbackSkill?.invoke(skill.name)
                        }
                    },
                )
            },
        ) {
            InventoryReviewStatus(skill)
            Text(
                "将 ${skill.name} 恢复为上次升级前的完整技能内容。当前版本会保留，可再次恢复回来。",
                style = SyType.std14.withReadingWeight(), color = colors.textSecondary,
            )
        }
    }
    sharePackageSkillName?.let { id ->
        SyResponsiveSheet(
            title = "分享完整技能包",
            onDismiss = { sharePackageSkillName = null },
            footer = {
                SyButton(
                    text = "生成并分享",
                    enabled = !loading,
                    modifier = Modifier.fillMaxWidth().testTag("skill-share-package-confirm"),
                    onClick = {
                        onShareSkillPackage?.invoke(id)
                        sharePackageSkillName = null
                    },
                )
            },
        ) {
            Text(
                "将导出 SKILL.md 及技能目录下的全部附属资料，请先确认其中没有需要保密的内容。",
                style = SyType.std14.withReadingWeight(),
                color = colors.textSecondary,
            )
        }
    }
    removeSkillChoice?.let { review ->
        val skill = review.skill
        SyResponsiveSheet(
            title = stringResource(R.string.skills_remove_title),
            onDismiss = { removeSkillChoice = null },
            seamlessBackground = false,
            scrollable = true,
            footer = {
                SyButton(
                    text = stringResource(R.string.common_remove),
                    onClick = {
                        if (removeSkillChoice === review) writeSkill(skill) {
                            removeSkillChoice = null
                            onRemoveSkill?.invoke(skill.name)
                        }
                    },
                    enabled = skillAvailable(skill),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
        ) {
            InventoryReviewStatus(skill)
            Text(stringResource(R.string.skills_remove_message, skill.name),
                style = SyType.std14.withReadingWeight(), color = colors.textSecondary)
        }
    }

    if (skillEditor != null && onSaveSkillDocument != null) {
        val review = editorSkill?.takeIf { it.skill.name == skillEditor.id }
        val reviewedSkill = review?.skill
        SyResponsiveSheet(
            title = stringResource(R.string.skills_edit),
            onDismiss = { editorSkill = null; onCloseSkillEditor?.invoke() },
            scrollable = true,
            footer = {
                SyButton(
                    text = stringResource(R.string.common_save),
                    onClick = {
                        if (reviewedSkill != null && editorSkill === review) writeSkill(reviewedSkill) {
                            onSaveSkillDocument(reviewedSkill.name, withLocalSkillDisplayName(editedSkillBody, editedSkillDisplayName))
                        }
                    },
                    enabled = reviewedSkill?.let(::skillAvailable) == true && editedSkillBody.isNotBlank() &&
                        editedSkillDisplayName.trim().length in 1..40 &&
                        editedSkillDisplayName.any { it in '\u4e00'..'\u9fff' },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
        ) {
            InventoryReviewStatus(reviewedSkill)
            Text(
                stringResource(R.string.skills_edit_hint),
                style = SyType.small13.withReadingWeight(),
                color = colors.textSecondary,
            )
            SyTextField(
                value = editedSkillDisplayName,
                onValueChange = { editedSkillDisplayName = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringResource(R.string.skills_display_name_label)) },
            )
            SyTextField(
                value = editedSkillBody,
                onValueChange = { editedSkillBody = it },
                modifier = Modifier.fillMaxWidth(),
                minLines = 10,
                label = { Text(stringResource(R.string.skills_instruction_label)) },
            )
        }
    }

}

/** Edit the existing SKILL.md rather than keeping a second copy of the display name. */
internal fun withLocalSkillDisplayName(document: String, displayName: String): String {
    val name = displayName.trim()
    require(name.length in 1..40 && name.any { it in '\u4e00'..'\u9fff' } && '\n' !in name && '\r' !in name)
    val field = "display-name: \"" + name.replace('"', '\'') + "\""
    val lines = document.lines().toMutableList()
    if (lines.firstOrNull()?.trim() == "---") {
        val end = lines.drop(1).indexOfFirst { it.trim() == "---" } + 1
        if (end > 0) {
            val index = (1 until end).firstOrNull { lines[it].trimStart().startsWith("display-name:") }
            if (index != null) lines[index] = field else lines.add(end, field)
            return lines.joinToString("\n")
        }
    }
    return "---\n$field\n---\n$document"
}
