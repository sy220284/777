"""Bind device PNGs to their successful instrumentation methods, not to a directory glob."""
import hashlib
import re
import struct
import zlib


def expected_frames(journeys):
    root = "com.labteto.dshmobile.ui.audit."
    main = (root + "MainPagesAuditTourTest", "allMainRoutesKeepTheirRealNavigationAndNativeAppearance")
    frames = {f"main-{name}.png": main for name in (
        "work", "sidebar-work", "workspace", "tasks-work", "task-editor", "task-editor-keyboard",
        "task-editor-keyboard-dismissed", "task-editor-closed", "tools", "skills", "tools-discover",
        "connectors", "settings", "model-connection-form",
    )}
    frames["trail-main-management.png"] = main
    # JUnit formats 1.0 as '1' and 2.0 as '2', unlike Kotlin's PNG filenames.
    for suite, prefix in (("SettingsPageAuditTest", "settings"), ("ContentPagesAuditTest", "sample")):
        for method in journeys[root + suite]:
            scene, scale, width = method.split("[", 1)[1].removesuffix("dp]").rsplit("-", 2)
            frames[f"{prefix}-{scene}-{float(scale)}-{width}.png"] = (root + suite, method)
    frames["warm-usage-subtotal.png"] = (
        "com.labteto.dshmobile.ui.screens.settings.UsageCalculationPageTest",
        "ledgerRoundTripPreservesMissingZeroAndKnownSubtotalAcrossModelFilters",
    )
    frames["warm-usage-model-unknown.png"] = (
        "com.labteto.dshmobile.ui.screens.settings.UsageCalculationPageTest",
        "ledgerRoundTripPreservesMissingZeroAndKnownSubtotalAcrossModelFilters",
    )
    frames["warm-usage-requests.png"] = (
        "com.labteto.dshmobile.ui.screens.settings.UsageCalculationPageTest",
        "logAndRequestDetailsDoNotInventMeasuredTokensOrZeroCost",
    )
    frames["warm-usage-report-missing.png"] = (
        "com.labteto.dshmobile.ui.screens.settings.UsageCalculationPageTest",
        "logAndRequestDetailsDoNotInventMeasuredTokensOrZeroCost",
    )
    frames["journey-quick-start-undo.png"] = (
        "com.labteto.dshmobile.ui.screens.local.LocalSessionEntryRegressionTest",
        "quickStartAppendsToRestoredDraftAndUndoLeavesTheAttachmentInPlace",
    )
    frames["journey-project-rebind.png"] = (
        "com.labteto.dshmobile.ui.screens.local.WorkspaceProjectActionsUiTest",
        "registeringFolderDoesNotRebindAndAChangeFromAToBRequiresFreshConfirmation",
    )
    frames["journey-task-run-confirmation.png"] = (
        "com.labteto.dshmobile.ui.screens.tasks.TaskBoardInteractionTest",
        "runNowReviewsTheWholePromptAndOnlyAFreshConfirmationCanSubmitOnce",
    )
    frames["warm-preview-verified.png"] = (
        "com.labteto.dshmobile.ui.screens.local.WorkspacePreviewTargetUiTest",
        "assistantMarkdownOpensVerifiedConversationPreviewWithoutAnInjectedLinkHandler",
    )
    frames["warm-retry-original.png"] = (
        "com.labteto.dshmobile.ui.screens.local.MediaImageDetailInteractionTest",
        "failedImageRecoversTheOriginalWithoutASecondGeneration",
    )
    frames["warm-recording-review.png"] = (
        "com.labteto.dshmobile.ui.screens.local.LocalAttachmentSelectionRegressionTest",
        "recordingPickerReviewsOneFileAndNeverUploadsWhenCancelledOrRebound",
    )
    frames["warm-pdf-selection.png"] = (
        "com.labteto.dshmobile.ui.screens.local.LocalAttachmentSelectionRegressionTest",
        "pdfSelectionChecksRealPageCountAndPreservesInvalidInput",
    )
    frames["warm-document-edit.png"] = (
        "com.labteto.dshmobile.ui.screens.local.NativeV6DocumentModalHostTest",
        "invalidChartAndRejectedSaveBothKeepTheEditableValue",
    )
    frames["secondary-action-geometry.png"] = (
        "com.shenyan.designsystem.components.MobileActionReadabilityTest",
        "secondaryContentCentersWithoutStretchingCompactButtonsOrMovingCards",
    )
    frames["long-action-200pct.png"] = (
        "com.shenyan.designsystem.components.MobileActionReadabilityTest",
        "descriptiveActionWrapsCompletelyAtLargeFontAndStillSubmitsOnce",
    )
    frames["trail-management-MATTE_BLACK-2.0-248.png"] = (
        "com.labteto.dshmobile.ui.screens.local.LocalDrawerEntryVisibilityRegressionTest",
        "inlineManagementPushesTheSectionDownAndBackCollapsesOnlyItsOwnRows",
    )
    for scale in ("1.3", "2.0"):
        frames[f"sample-prices-MATTE_BLACK-{scale}-320.png"] = (
            "com.labteto.dshmobile.ui.screens.settings.SettingsRowIconVisualTest",
            "sixPricesFitInsideTheReadingColumnAcrossPhoneWidthsAndTypeSizes",
        )
    frames["permission-choose-MATTE_BLACK-2.0-320.png"] = (
        "com.labteto.dshmobile.ui.screens.local.FirstLaunchOnboardingTest",
        "darkPermissionChoicesStepsAndSkippedSummaryKeepTheirTitlesReadable",
    )
    frames["permission-step-MATTE_BLACK-2.0-320.png"] = (
        "com.labteto.dshmobile.ui.screens.local.FirstLaunchOnboardingTest",
        "darkPermissionChoicesStepsAndSkippedSummaryKeepTheirTitlesReadable",
    )
    frames["permission-skipped-MATTE_BLACK-2.0-320.png"] = (
        "com.labteto.dshmobile.ui.screens.local.FirstLaunchOnboardingTest",
        "darkPermissionChoicesStepsAndSkippedSummaryKeepTheirTitlesReadable",
    )
    frames["warm-mcp-mixed.png"] = (
        "com.labteto.dshmobile.ui.screens.tools.McpServiceStateTest",
        "mixedDependenciesRouteOnlyTheNamedFirstTarget",
    )
    frames["warm-mcp-target.png"] = (
        "com.labteto.dshmobile.ui.screens.tools.McpServiceStateTest",
        "mixedDependenciesRouteOnlyTheNamedFirstTarget",
    )
    frames["warm-settings-motion.png"] = (
        "com.labteto.dshmobile.ui.screens.settings.SettingsSearchJourneyTest",
        "motionResultExpandsItsRealControlAndSystemBackKeepsTheQuery",
    )
    frames["warm-settings-return.png"] = (
        "com.labteto.dshmobile.ui.screens.settings.SettingsSearchJourneyTest",
        "motionResultExpandsItsRealControlAndSystemBackKeepsTheQuery",
    )
    frames["warm-settings-search-usage.png"] = (
        "com.labteto.dshmobile.ui.screens.settings.SettingsSearchJourneyTest",
        "updateAndSearchUsageOpenTheirActualTargetsWithoutInvokingActions",
    )
    frames["warm-media-history.png"] = (
        "com.labteto.dshmobile.ui.screens.local.MediaStudioCompactLayoutTest",
        "archiveSeparatesVisitsAndLocatesOnlyCurrentConversationReceipts",
    )
    frames["trail-capabilities-empty-MATTE_BLACK-1.3-320.png"] = (
        "com.labteto.dshmobile.ui.screens.tools.TrailCapabilitiesPresentationTest",
        "inventoryDistinguishesFirstFailureLastEmptySnapshotAndUnmatchedQuery",
    )
    frames["trail-capabilities-stale-MATTE_BLACK-1.3-320.png"] = (
        "com.labteto.dshmobile.ui.screens.tools.TrailCapabilitiesPresentationTest",
        "failedRefreshKeepsRealRowsAndRetryPublishesTheRecoveredInventory",
    )
    frames["trail-work-record-version.png"] = (
        "com.labteto.dshmobile.ui.screens.local.LocalWorkEvidenceSheetTest",
        "linkedRequirementOpensTheLinkVersionEvenWhenTheFileHasChanged",
    )
    frames["trail-archive-retry.png"] = (
        "com.labteto.dshmobile.ui.screens.local.ArchivedSessionReaderAndroidTest",
        "retryReadsTheSameArchiveWithoutCreatingAConversation",
    )
    frames["trail-document-reading.png"] = (
        "com.labteto.dshmobile.ui.screens.local.NativeV6DocumentModalHostTest",
        "multipleDocumentsShareOneLauncherAndSwitchInsideSheet",
    )
    frames["trail-task-detail-arrival.png"] = (
        "com.labteto.dshmobile.ui.screens.local.TrailTaskOriginAndroidTest",
        "openingAndClosingAPlanRestoresTheExactRowWithoutChangingEitherPlan",
    )
    frames["trail-task-row-return.png"] = (
        "com.labteto.dshmobile.ui.screens.local.TrailTaskOriginAndroidTest",
        "openingAndClosingAPlanRestoresTheExactRowWithoutChangingEitherPlan",
    )
    frames["trail-session-sample.png"] = (
        "com.labteto.dshmobile.ui.screens.local.LocalSessionEntryRegressionTest",
        "sessionSampleMenuOpensTheRealFeatureAction",
    )
    frames["trail-team-summary-dark-large.png"] = (
        "com.labteto.dshmobile.ui.screens.local.LocalAgentTeamUiRegressionTest",
        "doubleTextSeparatesActualTaskCompletionFromAnUnverifiedMemberResult",
    )
    frames["trail-team-member-detail-dark-large.png"] = (
        "com.labteto.dshmobile.ui.screens.local.LocalAgentTeamUiRegressionTest",
        "doubleTextSeparatesActualTaskCompletionFromAnUnverifiedMemberResult",
    )
    return frames


def check_frames(directory, outputs, required):
    """outputs contains only streams accepted by parse_results in this run."""
    reports = {}
    for suite, output in outputs.items():
        fields, active, pending = {}, None, {}
        for line in output.splitlines():
            if line.startswith("INSTRUMENTATION_STATUS: "):
                key, _, value = line.removeprefix("INSTRUMENTATION_STATUS: ").partition("=")
                fields[key] = value
                continue
            if not line.startswith("INSTRUMENTATION_STATUS_CODE: "):
                continue
            code = int(line.removeprefix("INSTRUMENTATION_STATUS_CODE: "))
            method = (fields.get("class"), fields.get("test"))
            if code == 1:
                active, pending = method, {}
            if "ui_frame" in fields:
                filename, _, digest = fields["ui_frame"].partition(" ")
                if filename in required:
                    if (code != 2 or active != required[filename] or active[0] != suite
                            or filename in reports or filename in pending
                            or not re.fullmatch("[0-9a-f]{64}", digest)):
                        raise ValueError("Unexpected screenshot receipt: " + filename)
                    ime = fields.get('ui_ime')
                    if filename == "main-task-editor-keyboard.png" and not re.fullmatch(r"visible:[1-9][0-9]*", ime or ""):
                        raise ValueError("No visible keyboard in the editor's window")
                    if filename == "main-task-editor-keyboard-dismissed.png" and ime != "hidden:0":
                        raise ValueError("Unconfirmed keyboard dismissal in the editor's window")
                    pending[filename] = (digest, ime)
            if code <= 0:
                if code == 0 and method == active:
                    reports.update(pending)
                active, pending = None, {}
            fields = {}
    missing = required.keys() - reports.keys()
    if missing:
        raise ValueError("Missing current screenshot receipts: " + ", ".join(sorted(missing)))
    verified = {}
    for name, (suite, method) in required.items():
        data = (directory/name).read_bytes()
        verify_png(data)
        digest, ime = reports[name]
        if hashlib.sha256(data).hexdigest() != digest:
            raise ValueError("Transferred screenshot differs from device: " + name)
        verified[name] = {"class": suite, "method": method, "sha256": digest}
        if ime is not None:
            verified[name]["ime"] = ime
    return verified


def verify_png(data):
    if not data.startswith(b'\x89PNG\r\n\x1a\n'):
        raise RuntimeError('Missing native PNG')
    offset = 8
    has_pixels = False
    while offset + 12 <= len(data):
        size, kind = struct.unpack_from('>I4s', data, offset)
        end = offset + 8 + size
        if end + 4 > len(data) or zlib.crc32(data[offset+4:end]) != struct.unpack_from('>I', data, end)[0]:
            break
        if offset == 8 and (kind != b'IHDR' or size != 13 or not all(struct.unpack_from('>II', data, 16))):
            break
        if kind == b'IDAT' and size:
            has_pixels = True
        offset = end + 4
        if kind == b'IEND' and size == 0 and has_pixels and offset == len(data):
            return
    raise RuntimeError('Incomplete or damaged native PNG')
