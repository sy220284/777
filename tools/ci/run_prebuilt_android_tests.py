#!/usr/bin/env python3
"""在模拟器上直接运行已校验的测试 APK，无需在设备任务中重新编译。"""
import argparse
import hashlib
import math
from pathlib import Path
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
APK_ROOT = ROOT / "app/build/outputs/apk"
APP_PACKAGE = "com.sy220284.dshmobile.debug"
TEST_PACKAGE = APP_PACKAGE + ".test/androidx.test.runner.AndroidJUnitRunner"
SESSION = "com.labteto.dshmobile.local.session."
RESTORE = SESSION + "SqliteCrossProcessRestoreAcceptanceAndroidTest"
STORAGE_LIFECYCLE = (
    SESSION + "LocalPendingSessionRegistryAndroidTest",
    SESSION + "SqliteSessionSafetyBoundariesAndroidTest",
    SESSION + "SqliteSessionEventDatabaseAndroidTest",
    SESSION + "SqliteSessionReplayPagingAndroidTest",
    SESSION + "SqliteHistoricalWorkArchiveAndroidTest",
    SESSION + "SqliteLegacyZipConversionAndroidTest",
    "com.labteto.dshmobile.local.model.LocalMediaStudioBackupInstallerAndroidTest",
)
VERSION_TESTS = {
    "com.labteto.dshmobile.local.BundledNodeRuntimeTest": "bundledNodeRunsJavaScriptAndChildProcessOnAndroid16",
    "com.labteto.dshmobile.local.BundledGitRuntimeTest": "bundledGitRunsCoreRepositoryWorkflowOnAndroid16",
    "com.labteto.dshmobile.local.BundledPythonRuntimeTest": "bundledPythonRunsStdlibAndAndroidShellOnAndroid16",
}
# A green class with a different subset of methods is not sufficient evidence.
JOURNEY_METHODS = {
    "com.labteto.dshmobile.ui.screens.local.TaskSourceReturnAndroidTest": (
        "taskDetailOpensTheStoredConversationAndSystemBackReturnsOnce",
        "historyLinkRestoresItsOffscreenRowButNotAReplacementReceipt",
    ),
    "com.labteto.dshmobile.ui.screens.local.MediaStudioCompactLayoutTest": (
        "allMediaModesRemainReachableAndSelected",
        "imageRatiosRemainIndependentlySelectable",
        "disabledSelectorDoesNotSwitchMode",
        "expandedPromptShowsMoreRowsAndStillAllowsSubmission",
        "shortViewportKeepsCreationActionReachableWithoutMaterialPlate",
        "archiveSeparatesVisitsAndLocatesOnlyCurrentConversationReceipts",
    ),
    "com.labteto.dshmobile.ui.screens.settings.SettingsSearchJourneyTest": (
        "motionResultExpandsItsRealControlAndSystemBackKeepsTheQuery",
        "updateAndSearchUsageOpenTheirActualTargetsWithoutInvokingActions",
    ),
    "com.labteto.dshmobile.ui.screens.tools.McpServiceStateTest": (
        "registrationAndToolCountsNeverImplyHealth",
        "mixedDependenciesRouteOnlyTheNamedFirstTarget",
        "delayedConsentCannotSurviveFailedReadsOrAReusedServiceId",
        "replacedRegistrationAndAmbiguousDeclarationsCannotRetargetActions",
    ),
    "com.labteto.dshmobile.ui.screens.local.FirstLaunchOnboardingTest": (
        "firstPageReachesModelSettingsWithoutChoosingAModeOrRequestingPermissions",
        "permissionChoiceIsOptionalAndReturningDoesNotFinishOnboarding",
        "darkPermissionChoicesStepsAndSkippedSummaryKeepTheirTitlesReadable",
        "backReturnsToWelcomeAndSkipDoesNotConfigureOrGrantAnything",
    ),
    "com.labteto.dshmobile.ui.screens.local.NativeV6DocumentGenerationDialogTest": (
        "openingAndCancelingDoesNotChargeOrCallModel",
        "explicitConfirmationGeneratesOnceAndClosesAfterPublishedReceipt",
    ),
    "com.labteto.dshmobile.ui.screens.local.NativeV6DocumentModalHostTest": (
        "opensOnDemandAndReturnsToCompactMessageAfterClosing",
        "multipleDocumentsShareOneLauncherAndSwitchInsideSheet",
        "deletingSelectedDocumentNeverSilentlyOpensAnother",
        "generatedSelectionUsesSharedMenuAndCommitsOnlyTheChosenValue",
        "invalidChartAndRejectedSaveBothKeepTheEditableValue",
    ),
    "com.labteto.dshmobile.ui.screens.local.LocalAttachmentSelectionRegressionTest": (
        "rotationKeepsOriginalLauncherAndProcessesOneSuccessfulResultExactlyOnce",
        "returningToTheSameSessionCannotDeliverAnOldResultToTheNewPicker",
        "recordingPickerReviewsOneFileAndNeverUploadsWhenCancelledOrRebound",
        "pdfSelectionChecksRealPageCountAndPreservesInvalidInput",
    ),
    "com.labteto.dshmobile.ui.screens.local.LocalWorkProjectsSheetUiTest": (
        "aMoveConfirmationCannotApplyAfterTheProjectRevisionChanges",
        "movingDirectoryIsSeparateFromChangingProjectAssociationAndNeedsConfirmation",
        "newProjectNeedsOnlyNameAndUsesAutomaticWorkspaceDirectory",
    ),
    "com.labteto.dshmobile.ui.screens.local.WorkspaceBrowseLayoutTest": (
        "projectChooserIsReachableWithoutEnumeratingWorkspaceOrWritingAssociation",
        "secondaryOperationsDoNotPushFoldersBelowTheFirstHalfOfThePhone",
    ),
    "com.labteto.dshmobile.ui.screens.tools.TrailCapabilitiesPresentationTest": (
        "paidPreferenceReviewCancelsWithoutEnablingAndConfirmsOnlyOnce",
        "directoryReadFailureNeverOffersAStaleToolOrLooksLikeNoMatch",
        "inventoryDistinguishesFirstFailureLastEmptySnapshotAndUnmatchedQuery",
        "failedRefreshKeepsRealRowsAndRetryPublishesTheRecoveredInventory",
        "staleSkillDetailRejectsOldWritesAndSameSkillRetryAllowsOneFreshWrite",
    ),
    "com.labteto.dshmobile.ui.screens.settings.SettingsSearchUiTest": (
        "noMatchOffersRecoveryAndClearsTheActualSearchInput",
        "aliasSearchOpensTheRealPermissionDestination",
        "searchTargetScrollsIntoViewAndHighlightsTheActualHeading",
    ),
    "com.labteto.dshmobile.ui.screens.settings.LocalSessionBackupScopeAndroidTest": (
        "initialStorageReadDoesNotPresentUnknownUsageOrAllowImport",
        "backupScopeWarningAppearsBeforeStorageStatsFinishLoading",
        "backupScopeWarningStaysVisibleWithActualStorageControls",
        "emptyLibraryCanOpenTheSeparateLegacyConversion",
        "pausedRestoreOffersCancellationInsteadOfAnotherImport",
    ),
    "com.labteto.dshmobile.ui.screens.settings.UsageCalculationPageTest": (
        "searchTabShowsOnlyRecordedRequestsAndCostsWithoutInventingTokens",
        "historyIsOneListWithDistinctSourceDestinationsAndNoModePicker",
        "modelSwitcherUpdatesHeroAndKeepsModelsSeparated",
        "requestDetailShowsCacheWriteAndReasoningWithoutInflatingTotals",
        "providerStreamPersistsSixCountersAndRendersFromRealLedger",
        "ledgerRoundTripPreservesMissingZeroAndKnownSubtotalAcrossModelFilters",
        "logAndRequestDetailsDoNotInventMeasuredTokensOrZeroCost",
        "usageLogRetryKeepsTheOlderCursorAndReturningDoesNotDiscardLoadedRecords",
        "conversationUsageAndSamplesRetainMissingAndTinyMeasurements",
        "compactMetricsRemainReadableWithoutNestedMaterialTiles",
        "recordedUsageShowsMeasuredHitRateAndOpensPricing",
        "freshInstallationShowsNoMeasuredHitRateOrWarning",
    ),
    "com.labteto.dshmobile.ui.screens.local.WorkspacePreviewTargetUiTest": (
        "sentFileReadsBeforeExternalHandoffAndCancelsWithoutASecondGrant",
        "externalReviewIsSingleUseAndCannotFollowTheNextFile",
        "assistantMarkdownOpensVerifiedConversationPreviewWithoutAnInjectedLinkHandler",
        "locatedMovedFileReturnsToOriginalReceiptAndRejectsAnExpiredMappingBeforeSave",
    ),
    "com.labteto.dshmobile.ui.screens.local.WorkArtifactTransferUiTest": (
        "changedVersionAndFailedRefreshRequireAnotherReadBeforeANewSave",
        "changedBytesDuringTheSaveCheckDoNotPublishOrReplayTheTap",
        "inlineFailureKeepsTheFullFileOwnerButDisablesSaveAndShare",
        "relocatedCardChecksAndSavesOnlyTheApprovedCurrentFile",
    ),
    "com.labteto.dshmobile.ui.screens.tasks.TaskBoardInteractionTest": (
        "cadenceControlsStayReachableAndExclusiveAtLargeText",
        "runNowReviewsTheWholePromptAndOnlyAFreshConfirmationCanSubmitOnce",
        "changeOfWaiterDismissesTheOldPromptAndRejectAndDismissAreDistinct",
        "pauseLeavesStopAvailableForTheSameDeliveryAndDoesNotDeleteThePlan",
    ),
    "com.labteto.dshmobile.notify.NotificationRoutingAndroidTest": (
        "oneNotificationKeyCannotRetargetAnOlderSessionOrReview",
        "notificationLaunchesManifestActivityAndKeepsExactLocalSessionRoute",
    ),
    "com.labteto.dshmobile.ui.screens.local.LocalWorkEvidenceSheetTest": (
        "linkedRequirementOpensTheLinkVersionEvenWhenTheFileHasChanged",
        "firstVerificationFailureKeepsTheSourceAndRetryOnlyReads",
        "acceptedLinkReadRetryDoesNotWriteAgain",
        "aLateFailureCannotFollowTheSameSessionIntoANewOverlayEpoch",
        "documentsListRemainsReachableFromSessionMenu",
        "openingHistoryDoesNotStartHistoricalFilePreviews",
        "concurrentCallsWithSharedExecutionIdHaveDistinctRows",
        "olderPageIsReachableAndUnknownOutcomeKeepsItsMeaning",
        "modelSecurityVerdictAndUserApprovalAreSeparateVisibleRows",
    ),
    "com.labteto.dshmobile.ui.screens.local.LocalTranscriptPagingAndroidTest": (
        "dragAtUnscrollableTopLoadsAndLoadingStateDoesNotCancelRequest",
        "visibleTopOfTallFinalReplyIsNotTheBottomWhenOpeningTheKeyboard",
        "keyboardResizeAndStreamGrowthFollowOnceWithoutMovingAPausedReader",
    ),
    "com.labteto.dshmobile.ui.screens.local.WorkReplyTimelineVisualTest": (
        "approvalBandProtectsTheExpandedScopeAndLeavesRevokeReachable",
        "waitingForNextModelStepRemainsVisibleAfterToolProgress",
        "narrowTimelineKeepsMarkdownStatusAndOnDemandDetails",
        "commandToolShowsNaturalActionWithReceiptAvailable",
        "chatStyleTimelineSeparatesNarrationAndSemanticActions",
        "groupedActionsShowOneReadableRowWithEveryOriginalReceiptInDetails",
        "darkLargeTextKeepsFailureAndRunningStatusReadable",
        "artifactReadFailureClearlyExplainsRestorationWithoutHidingOldResults",
        "statusFailureExplainsAutomaticRecoveryWithoutManualAction",
        "longPlanOpensAtItsTitleAndBothDecisionsStayReachableAt320Dp",
        "waitingForUserDoesNotAnnounceAnIndeterminateOperation",
        "markdownOffersHeadingAndIndividualLinkWithoutMakingPlainProseClickable",
        "historicalReplyKeepsImageCreationInOverflowUsingOnlyTheVisibleAnswer",
    ),
    "com.labteto.dshmobile.ui.screens.local.WorkspaceProjectActionsUiTest": (
        "registeringFolderDoesNotRebindAndAChangeFromAToBRequiresFreshConfirmation",
        "narrowProjectActionsWrapWithoutClippingOrCoveringEachOther",
        "unlinkOnlyChangesAssociationAndRemovingTheRegistrationStillRequiresConfirmation",
    ),
    "com.labteto.dshmobile.ui.screens.local.WorkspaceDirectoryLocationUiTest": (
        "secondPageIsLocatedWithoutManualScrollingAndBackReturnsToTheSourcePreview",
        "boundedLocationWaitsForAnotherClickAndRetryResumesOnlyTheFailedWindow",
        "enteringAnotherDirectoryCancelsTheOldLocationAndCannotPublishALatePage",
        "exhaustedDirectoryDoesNotMarkASameNamedFolderAsTheFile",
    ),
    "com.labteto.dshmobile.ui.screens.local.WorkspaceReadingBandUiTest": (
        "retryAndVersionNoticesFollowTheReadingFillWithoutCoveringTheWorkspace",
    ),
    "com.labteto.dshmobile.ui.screens.local.WorkspaceBrowserScopeUiTest": (
        "workspaceConversationSearchAndFolderBackShareOneFileAndKeepTheLabel",
        "locatingAReviewedVersionAndRestoringNeverSubstitutesTheNewReceipt",
        "switchingSessionsCannotRestoreThePreviousFolderOrSelection",
        "zeroMatchesStillShowsTheHiddenSelectionAndItsTransferScope",
    ),
    "com.labteto.dshmobile.ui.screens.local.WorkspaceFileOriginUiTest": (
        "restoredHistoricalSelectionKeepsOldDigestWhileOpeningCurrentBytes",
        "similarPathFromAnotherConversationCannotOpenAPreview",
    ),
    "com.labteto.dshmobile.ui.screens.local.LocalReplyCompositionVisualTest": (
        "narrowReplyEmbedsMediaAtFullReadingWidthWithoutDuplicateResultHeader",
        "longTextOnlyReplyAtTwiceTheTextSizeRetainsHeadingsAndTheLastParagraph",
        "realReplyAttachmentStillUsesTheReadOnlyWorkspaceOwnerAndOriginalPath",
        "imageGalleryKeepsFourImagesVisibleOnNarrowScreen",
        "threeImageGalleryHasBalancedLastRowInDarkTheme",
        "inlineFileHasOneMenuAndOwnerControlsOpening",
        "inlineAudioUsesOneContextualActionEntrance",
        "standaloneMediaPreservesTheOriginalNarrowerContentLayoutInDarkMode",
    ),
    "com.labteto.dshmobile.ui.screens.local.LocalSessionEntryRegressionTest": (
        "quickStartAppendsToRestoredDraftAndUndoLeavesTheAttachmentInPlace",
        "archivedGroupDisplaysOldSpeakersButCannotSendOrResume",
        "renamePinAndDeleteConfirmationRemainUsable",
        "sessionSampleMenuOpensTheRealFeatureAction",
        "unifiedActionSheetKeepsAllConversationActionsReachable",
        "modelConfigurationEntryClosesPickerThenOpensSettings",
        "loadedConversationSearchEntryReachesFullSearch",
        "conversationSearchFindsArchivedMessageOutsideLoadedRows",
        "leavingAConversationRetiresItsMenuAndDeleteConfirmationEvenAfterReturning",
        "sameNamedProfilesAreSelectedBySourceAndStableIdentity",
    ),
    "com.labteto.dshmobile.ui.screens.local.WorkspaceGitScopeUiTest": (
        "changingRepositoryOrReopeningStartsTrackedOnlyAndNeverAutomaticallyReviews",
    ),
    # Parameterized JUnit reports each profile with its actual method suffix.
    # Parameterized formats numeric scales as 1, 1.3 and 2 on both device APIs.
    "com.labteto.dshmobile.ui.audit.SettingsPageAuditTest": tuple(
        f"pageRendersWithItsBackActionAndKeepsNativeVisualEvidence[{page}-{profile}]"
        for page in (
            "ROOT", "SEARCH", "APPEARANCE", "MODELS", "MODEL_PERFORMANCE", "ACCOUNT",
            "MODEL_USAGE", "MINIMAX_QUOTA", "PRICING", "USAGE", "USAGE_LOG", "USAGE_DETAIL",
            "MEMORY", "MEMORY_SETTINGS", "MEMORY_MANAGEMENT", "PERMISSIONS", "NOTIFICATIONS",
            "ADVANCED", "SESSION_STORAGE", "DIAGNOSTICS",
        )
        for profile in ("LIGHT-1-390dp", "SYSTEM-2-320dp", "MATTE_BLACK-1.3-320dp") + (
            ("SYSTEM-1.3-320dp", "MATTE_BLACK-2-320dp")
            if page in {"ROOT", "APPEARANCE", "PERMISSIONS", "NOTIFICATIONS"} else ()
        )
    ),
    "com.labteto.dshmobile.ui.audit.ContentPagesAuditTest": tuple(
        f"productionContentKeepsItsNativeReadingLayout[{page}-{profile}]"
        for page in ("task-content", "extension-content", "usage-content")
        for profile in ("LIGHT-1-390dp", "LIGHT-2-320dp", "SYSTEM-2-320dp", "MATTE_BLACK-2-320dp")
    ),
    "com.labteto.dshmobile.ui.screens.local.UiPolishInteractionRegressionTest": (
        "fileSelectionAndMoreOperationsRemainReachable",
        "deepWorkspaceDirectoryProvidesExactAncestorNavigation",
        "fullscreenDialogHasOwnSceneBackground",
    ),
    "com.labteto.dshmobile.ui.screens.local.TrailActiveThemeAndroidTest": (
        "nativeAndRetainedControlsUseTheSameActualThemeAndSavedAccent",
    ),
    "com.labteto.dshmobile.ui.screens.local.TrailShellChromeAndroidTest": (
        "narrowDoubleTextKeepsThreeDistinctReachableAnchorsAndAReadableReviewStatus",
        "managementBackCancelsTheNativeOverlayWithoutSelectingEitherDestination",
    ),
    "com.labteto.dshmobile.ui.screens.local.LocalAgentTeamUiRegressionTest": (
        "standaloneChildUsesTheExistingCollaborationSheetAndUnifiedCommand",
        "dormantStandaloneWithoutPendingInputDoesNotOfferInvalidResume",
        "rebuildingPreservesExpandedMemberUntilASettledRemoval",
        "rebuildingStatusDoesNotPretendToRecruitMembers",
        "dismissedTeamCardIsNotRenderedInChat",
        "reviewedTeamSheetCanCollapseWithoutStoppingTheTeam",
        "inactiveMemberDisablesSendingAndOffersLeadHandoff",
        "stoppingStatusDoesNotPretendToWaitForWork",
        "memberOutputFailureShowsRetryAndKeepsThePanelAvailable",
        "completedMemberRetriesTypedFailuresWithoutShowingAnErrorAsOutput",
        "expandingOutputAndTaskDetailsRevealsHiddenContent",
        "doubleTextSeparatesActualTaskCompletionFromAnUnverifiedMemberResult",
        "stopCurrentRunUsesConfirmationAndNeverCallsTheBackendOnDismiss",
        "teamStopConfirmationCannotMigrateAcrossSessionsOrJobActivations",
    ),
    "com.labteto.dshmobile.ui.screens.local.TrailTaskOriginAndroidTest": (
        "openingAndClosingAPlanRestoresTheExactRowWithoutChangingEitherPlan",
    ),
    "com.labteto.dshmobile.ui.screens.local.LocalTrailMotionInteractionTest": (
        "physicalTapsDuringAnInterruptedEntranceBelongToTheLatestPageOnly",
        "predictivePreviewReversesAndIsStationaryWithReducedMotionOrDrawer",
    ),
    "com.labteto.dshmobile.ui.screens.local.V6SeamlessNavigationInteractionTest": (
        "drawerShowsOnlyFeatureEntriesWithoutInventoryBadges",
        "flatSettingsEntryRemainsClickable",
        "sharedTopBarBackActionRemainsAvailableWithoutABackgroundPanel",
        "workMessageMustNotExposeTheChatOnlyHandoffAction",
        "workAssistantStillOffersInteractiveDocumentGeneration",
        "latestAssistantShowsPrimaryToolsWithoutExtraTap",
    ),
    "com.labteto.dshmobile.ui.screens.local.LocalSessionDrawerRapidInteractionTest": (
        "separateDraftRowsOpenTheirOwnIdAndDiscardDoesNotAlsoOpen",
        "repeatedHomeWorkspaceAndTaskTapsRemainLiveTogether",
    ),
    "com.labteto.dshmobile.ui.screens.local.LocalSessionDrawerDialogTest": (
        "renameRejectsBlankAndCommitsOnlyTrimmedText",
        "confirmationShowsItsTargetAndRequiresAnExplicitTap",
    ),
    "com.labteto.dshmobile.ui.screens.local.LocalDrawerEntryVisibilityRegressionTest": (
        "historyHeaderAtDoubleTextSeparatesFilteringFromNavigation",
        "inlineManagementPushesTheSectionDownAndBackCollapsesOnlyItsOwnRows",
        "drawerDisplaysEntriesDirectlyWithoutExtraExpandButton",
        "oneDrawerKeepsAllWorkTargetsAtLargeTextWithoutAModeSwitch",
        "floatingDrawerKeepsConversationPixelsOutOfTheReadingArea",
        "sessionCannotBeDeletedBySwipeButLongPressOffersDelete",
        "longPressSessionOpensFingerAnchoredMenuAndKeepsActionsReachable",
        "narrowHeaderKeepsTitleNewSessionAndSearchReachable",
        "wideHeaderKeepsExecutionRecordOnTitleAndNeverDuplicatesItInActions",
        "archivedRowOpensItsReaderWithoutDisplayingActivity",
        "currentRowDoesNotReportACancelledRunAsSuccessful",
    ),
    "com.labteto.dshmobile.ui.audit.MainPagesAuditTourTest": (
        "allMainRoutesKeepTheirRealNavigationAndNativeAppearance",
    ),
    "com.labteto.dshmobile.ui.SidebarSystemBackRegressionTest": (
        "sidebarSearchAndSelectionConsumeOneBackEach",
    ),
    "com.labteto.dshmobile.ui.screens.local.ArchivedSessionReaderAndroidTest": (
        "retryReadsTheSameArchiveWithoutCreatingAConversation",
        "archiveReadFailureIsNotEmptyAndRecoveryStaysReadOnly",
        "pagingHistoryDoesNotStartOrActivateASession",
    ),
    "com.labteto.dshmobile.ui.screens.tools.GitHubRepositoryBrowserTest": (
        "tappingRepoOpensExactlyThatRepository",
        "selectingFileOpensRepositoryBranchAndEncodedPath",
        "refreshIsAlwaysAvailableForRetry",
        "openingDirectoryAndReturningUseNavigationCallbacks",
    ),
    "com.labteto.dshmobile.ui.screens.settings.DiagnosticReviewDialogTest": (
        "frozenPreviewIsShownBeforeAnyExportOrShare",
        "cancellingReviewSkipsBothSavingAndSharing",
    ),
    "com.labteto.dshmobile.ui.screens.settings.SettingsRowIconVisualTest": (
        "sixPricesFitInsideTheReadingColumnAcrossPhoneWidthsAndTypeSizes",
        "narrowStatusStacksEvenAtNormalFontScale",
        "largeTextKeepsTheSameOneTapTarget",
        "settingsIconKeepsAlignmentSlotAndWholeRowRemainsClickable",
    ),
    "com.labteto.dshmobile.ui.screens.settings.PermissionSetupFlowAndroidTest": (
        "taskAlertRowDistinguishesANotificationGrantFromItsChannel",
        "skippedPermissionReopensFromSummary",
        "retryAllRevisitsSkippedPermissions",
        "firstLaunchCanSkipWithoutOpeningSystemSettings",
        "selectedPermissionHasExplicitSkipAndAnIncompleteSummary",
    ),
    "com.labteto.dshmobile.ui.screens.settings.SettingsNavigationStateRestorationTest": (
        "rotationRetainsTheActualCrossLinkSourceAndBackOrder",
        "requestingApprovalReviewDoesNotSelectTheModeBeforeThePolicyUpdates",
    ),
    "com.shenyan.designsystem.components.MobileActionReadabilityTest": (
        "secondaryContentCentersWithoutStretchingCompactButtonsOrMovingCards",
        "descriptiveActionWrapsCompletelyAtLargeFontAndStillSubmitsOnce",
        "boundedSheetsKeepSaveVisibleWhileTheBodyScrolls",
        "switchLabelIsOneTargetAndDisabledControlsStayInactive",
        "selectedSheetChoiceExposesItsStateAndKeepsItsValueVisible",
        "overflowingTabsFollowExternalSelectionWithoutClippingTheLastChoice",
    ),
    "com.labteto.dshmobile.ui.screens.local.WorkspaceFileReadRaceTest": (
        "typingDuringFirstConversationReadFiltersTheSingleCompletedSnapshot",
        "clearingOrBackingOutDuringSlowReadsKeepsOnlyTheCurrentFolder",
        "changedPageCannotBeSavedOrSharedWhileReadingOrAfterItFails",
        "conversationPreviewIsInvalidatedWhenItsFileChanges",
    ),
    "com.labteto.dshmobile.ui.screens.tasks.TaskEmptyStateLayoutTest": (
        "narrowPhoneKeepsOneCreateControlAndBothWaysToCreate",
        "standardPhoneKeepsOneCreateControlAndBothWaysToCreate",
        "narrowLargeTextKeepsOneCreateControlAndBothWaysToCreate",
        "narrowLargeTextShowsFourSectionsInTwoRowsAndRemainsSelectable",
    ),
    "com.labteto.dshmobile.local.BundledCliAndroidTest": (
        "warmStartRepairsIncompleteToolsAndCertificateWithoutAVersionChange",
        "allFiveCommandsExecuteFromProcessAndWorkspaceShell",
    ),
    "com.labteto.dshmobile.local.BundledRuntimeUpgradeCleanupTest": (
        "legacyRuntimeLayoutIsRemovedAndRebuiltAfterUpgrade",
    ),
    "com.labteto.dshmobile.local.model.chatgpt.ChatGptAuthRecoveryAndroidTest": (
        "replayedInvalidationChecksCurrentAuthorizationWithoutPublishingAgain",
        "signedInWithoutPlanScopeStaysSavedAndSkipsModelDiscovery",
        "refreshScopeDowngradeImmediatelyBecomesSignedInPlanDisabledState",
        "removingOrDisconnectingOtherRegistrationsKeepsTheSelectedAccountAndItsCatalog",
        "failedModelProbeKeepsAuthorizationAndRecoversWithoutLogin",
    ),
    "com.labteto.dshmobile.ui.screens.local.LibraryNavigationInteractionTest": (
        "retiredLibraryRoutesRestoreOnlyLiveDestinationsAndReturnOneLevelPerBack",
        "sidebarSearchWaitsForOpenAndRetriesTheFailedPageWithoutDroppingEarlierFiles",
    ),
    "com.labteto.dshmobile.ui.screens.local.LocalConversationComposerRegressionTest": (
        "unconfiguredConversationKeepsDraftButCannotSubmitOrExecuteIt",
        "recoveryRefillsOnlyThroughExplicitRestoreAndHidesAfterANewRejection",
        "bindingSyncBlocksSendAndBothStopControlsWithoutLosingDraft",
        "sendExceptionKeepsDraftAndReportsUnknownDelivery",
        "sendReceiptDoesNotClearDraftEditedWhileWaiting",
        "narrowPhoneWithLargeTextKeepsModelTaskAndSendTargets",
        "pendingSubmissionDoesNotLockAnotherSessionOrClearReopenedDraft",
        "duplicateNamesHaveOrderedActionsAndUnavailablePreviewIsAnnouncedPolitely",
        "multipleFilesUseCompactChipsAndImportDisablesSend",
        "plusButtonOpensAttachmentPickerDirectly",
        "focusedPlusOpensFullPickerAndPreservesDraft",
        "workModeFocusedPlusOpensSamePicker",
        "focusChangeIsForwardedToConversationSurface",
        "explicitTaskIsConsumedOnceAndTheNextTextRemainsOrdinary",
        "reviewingTaskAdjustmentNeverChangesTheOrdinaryQueueAction",
        "unconfiguredWorkSendKeepsDraftAndDoesNotNavigate",
        "unconfiguredSendErrorOffersExplicitModelConnectionAction",
        "chatGptPlanComposerDoesNotShowManageUsageButton",
        "chatGptPlanUsageErrorOffersModelSwitchWithoutManageUsage",
        "focusRevealsReasoningActionAndPopupDoesNotReplaceDraft",
        "workComposerSwitchesOnePrimaryButtonAndPreservesQueuedDraft",
        "runningConversationCanQueueAnotherTurnWhileStopRemainsAvailable",
        "runningConversationCompactComposerOnlyShowsStop",
        "composerRestoresSendAfterStopWithoutExtraAction",
        "modelAndReasoningAreVisibleBeforeSending",
        "shortConversationPageKeepsRevokeAndStopReachableWithQueueAndDoubleText",
        "executionOptionsAreScopedToOneDraftAndNeverUpgradeOrdinarySend",
        "modelPickerReleasesTheEditorWithoutDiscardingItsText",
        "planSwitchAnnouncesCurrentStateRatherThanTheNextAction",
    ),
    SESSION + "SqliteRestoreCompatibilityAndroidTest": (
        "admissionRequiresContiguousEventsEvenIfTheSnapshotCursorIsInRange",
        "aFutureEventVersionOrMismatchedSnapshotCannotReplaceAnEmptyStore",
        "twoSurvivingBranchesDoNotShareTheirDeletedParentAcrossDevices",
        "generatedMediaAliasesNeverOccupyAnotherOriginalsName",
    ),
    "com.labteto.dshmobile.local.runtime.LocalRuntimeKernelAndroidTest": (
        "startIsIdempotentAndPersistsGeneratedSessionIdentity",
        "startReusesPersistedSessionIdentity",
        "bootstrapFailureIsProjectedWithoutRestartingKernel",
    ),
    "com.labteto.dshmobile.automation.AutomationDispatchEndToEndAndroidTest": (
        "scheduledTaskDispatchAndPersistedFailureReceiptLatency",
    ),
    "com.labteto.dshmobile.local.work.LocalRecursiveSubagentRunnerAndroidTest": (
        "threeRunnerLevelsPersistParentLinksAndReturnRealFileEvidence",
        "parentCancellationReleasesEveryDescendantAgentAndModelLease",
        "recursiveLeafCannotExecuteAnUnexposedWriteTool",
    ),
    "com.labteto.dshmobile.ui.screens.local.RetiredLibraryCompatibilityAndroidTest": (
        "installedAppHasNoRetiredDrawerActionsScenesOrScreenResources",
        "existingSidebarAvatarPathsStillResolveToDecodableBundledImages",
    ),
    "com.labteto.dshmobile.ui.screens.local.MediaImageDetailInteractionTest": (
        "failedImageRecoversTheOriginalWithoutASecondGeneration",
        "fullscreenImageUsesTopRightActionsWithoutLegacyButtons",
        "tappingPictureDoesNotDismissButBackgroundDoes",
        "messageOverflowContainsOnlySecondaryActions",
        "longPressImageRequestsConfirmedDeletionWithoutOpeningPreview",
        "videoAndAudioCardsKeepLongPressDeletionButPendingCannotDelete",
        "zoomedOverlayDoesNotDismissOnBackgroundTap",
        "remoteOnlyImageShowsShareWithoutPretendingLocalSave",
        "studioTabsPreserveFortyEightDpTouchTargets",
    ),
    "com.labteto.dshmobile.ui.screens.local.V6EditingSheetReachabilityTest": (
        "taskTimePickerUsesConstrainedScrollableBody",
    ),
    "com.labteto.dshmobile.local.chat.ChatExpressionFreedomDeviceTest": (
        "imaginedSceneDoesNotOverwriteARealLocation",
    ),
}


REQUIRED_METHODS = {
    **JOURNEY_METHODS,
    "com.labteto.dshmobile.ui.screens.tools.PluginInventoryBrowserRegressionTest": (
        "mcpCredentialDismissalDoesNotStartAnyOperation",
        "mcpCredentialReviewIsBoundToTheOriginalService",
        "mcpCredentialConfirmationCommitsEachActionOnce",
        "capabilityApprovalIsAlwaysANavigationLinkNeverAnEditableToggle",
    ),
    "com.labteto.dshmobile.local.tools.LocalMcpCredentialStoreAndroidTest": (
        "revocationRequiresTheExactStoredEndpointIncludingQuery",
    ),
}

# The target application must be installed before the instrumentation APK.
APK_FILES = (
    "debug/app-debug.apk",
    "androidTest/debug/app-debug-androidTest.apk",
)


def file_sha256(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def verify_apks(directory=APK_ROOT):
    """Return only measured digests in install order, independent of manifest order."""
    paths = {f"app/build/outputs/apk/{name}": directory / name for name in APK_FILES}
    expected = {}
    for line in (directory / "SHA256SUMS").read_text(encoding="utf-8").splitlines():
        match = re.fullmatch(r"([a-f0-9]{64})  (app/build/outputs/apk/\S+)", line)
        if not match or match.group(2) in expected:
            raise ValueError(f"APK 摘要清单含无效或重复条目：{line!r}")
        expected[match.group(2)] = match.group(1)
    if expected.keys() != paths.keys():
        raise ValueError(f"APK 清单与测试包契约不一致：{sorted(expected)}")
    verified = {}
    for relative, path in paths.items():
        digest = file_sha256(path)
        if digest != expected[relative]:
            raise ValueError(f"APK SHA-256 校验失败：{relative}")
        verified[path] = digest
    return verified


def parse_results(output, requested):
    if re.findall(r"^INSTRUMENTATION_CODE: (.+)$", output, re.MULTILINE) != ["-1"]:
        raise ValueError("Android 仪表测试未正常结束")
    if "FAILURES!!!" in output or "INSTRUMENTATION_ABORTED" in output:
        raise ValueError("Android 仪表测试报告失败或中止")
    match = re.search(r"\bOK \((\d+) tests?\)", output)
    if not match or int(match.group(1)) < 1:
        raise ValueError("Android 测试没有报告非零通过用例")
    fields = {}
    results = []
    for line in output.splitlines():
        if line.startswith("INSTRUMENTATION_STATUS: "):
            field, sep, value = line.removeprefix("INSTRUMENTATION_STATUS: ").partition("=")
            if sep:
                fields[field] = value
        elif line.startswith("INSTRUMENTATION_STATUS_CODE: "):
            code = int(line.removeprefix("INSTRUMENTATION_STATUS_CODE: "))
            if code in (-3, -4):
                raise ValueError(f"设备用例跳过：{fields.get('class')}#{fields.get('test')} {fields.get('stack', '')}")
            if code in (0, -1, -2) and "class" in fields and "test" in fields:
                results.append((fields["class"], fields["test"], code, fields.get("stack", "")))
            fields = {}
    if len(results) != int(match.group(1)):
        raise ValueError(f"用例数量与仪表测试报告不一致：{len(results)} / {match.group(1)}")
    missing = sorted(set(requested) - {item[0] for item in results})
    if missing:
        raise ValueError("以下测试类未执行：" + ", ".join(missing))
    for cls in requested:
        executed = {method for name, method, _, _ in results if name == cls}
        version = VERSION_TESTS.get(cls)
        if version and version not in executed:
            raise ValueError(f"设备版本校验方法未执行：{cls}#{version}")
        for method in REQUIRED_METHODS.get(cls, ()):
            if method not in executed:
                raise ValueError(f"设备回归方法未执行：{cls}#{method}")
    errors = [f"{cls}.{test}" for cls, test, code, _ in results if code != 0]
    if errors:
        raise ValueError("Android 测试断言失败：" + ", ".join(errors))
    return results


# These are sample counts in one instrumentation invocation, not speed budgets.
# A scroll scenario has variable frame count, so it has two independent minima.
PERFORMANCE = {
    "com.labteto.dshmobile.ui.screens.local.DeviceScrollFrameAndMemoryTest": {
        "work_transcript_glass_scroll": ("workTimelineScrollReportsFrameRateJankAndPeakPss", None),
        "chat_transcript_glass_scroll": ("chatTranscriptScrollReportsFrameRateJankAndPeakPss", None),
    },
    "com.labteto.dshmobile.local.DevicePerformanceBaselineTest": {
        "work_2000_events_cold_projection": ("longWorkEventLogColdAndIncrementalRecoveryPercentiles", 20),
        "work_2000_events_incremental_projection": ("longWorkEventLogColdAndIncrementalRecoveryPercentiles", 30),
        "chat_10000_tool_rows_timeline_materialization": ("largeChatAndToolTimelineMaterializationPercentiles", 20),
    },
    "com.labteto.dshmobile.automation.AutomationDispatchEndToEndAndroidTest": {
        "automation_real_workmanager_fail_closed_e2e": ("scheduledTaskDispatchAndPersistedFailureReceiptLatency", 3),
    },
}


def validate_sample(row, api, count):
    def number(key, integer=False):
        value = row.get(key, "")
        if not re.fullmatch(r"\d+" if integer else r"\d+(?:\.\d+)?", value) or not math.isfinite(float(value)):
            raise ValueError(f"{key} 无有效测量")
        return int(value) if integer else float(value)

    if api not in ("36", "37") or row.get("api") != api:
        raise ValueError("采样系统版本与设备不一致")
    size = number("samples", True)
    if count is None:
        if (row.get("sample_quality") != "valid" or size < 60
                or not 40 <= number("valid_vsync_intervals", True) < size
                or row.get("gesture_source") != "android_instrumentation_verified_touch"
                or not 2 < number("max_visible_index", True) < 400
                or number("peak_pss_kib", True) <= 0 or number("peak_java_used_kib", True) <= 0
                or number("refresh_hz") <= 0 or number("observed_fps_p50") <= 0 or number("jank_pct") > 100):
            raise ValueError("滚动帧、间隔、真实手势或内存采样不完整")
        return
    if size != count or not 0 < number("p50_ms") <= number("p95_ms"):
        raise ValueError("耗时样本数或分位值无效")
    if row["scenario"] == "automation_real_workmanager_fail_closed_e2e":
        return  # Dispatch currently reports latency only.
    if (number("p95_ms") > number("max_ms") or number("sample_pss_kib", True) <= 0
            or number("sample_java_used_kib", True) <= 0):
        raise ValueError("时间线耗时或内存采样无效")


def performance_samples(outputs, api):
    """Use current instrumentation streams only, never files left on a device."""
    samples = {}
    for cls, scenarios in PERFORMANCE.items():
        if cls not in outputs:
            raise ValueError(f"无本轮结果：{cls}")
        output = outputs[cls]
        completed = {(c, method) for c, method, _, _ in parse_results(output, [cls])}
        active, fields = None, {}
        for line in output.splitlines():
            if line.startswith("INSTRUMENTATION_STATUS: "):
                key, _, value = line.removeprefix("INSTRUMENTATION_STATUS: ").partition("=")
                fields[key] = value
            elif line.startswith("INSTRUMENTATION_STATUS_CODE: "):
                code = int(line.removeprefix("INSTRUMENTATION_STATUS_CODE: "))
                stream = fields.get("stream", "")
                if code == 1:
                    active = (fields.get("class"), fields.get("test"))
                elif code == 2 and stream.startswith("ANDROID_PERF "):
                    items = stream.split()[1:]
                    row = dict(item.split("=", 1) for item in items)
                    scenario = row.get("scenario")
                    if len(row) != len(items) or scenario in samples or scenario not in scenarios:
                        raise ValueError(f"重复或不匹配的采样：{scenario}")
                    method, count = scenarios[scenario]
                    if active != (cls, method) or active not in completed:
                        raise ValueError(f"采样没有对应的完成方法：{scenario}")
                    validate_sample(row, api, count)
                    samples[scenario] = row
                elif code <= 0:
                    active = None
                fields = {}
        missing = set(scenarios) - set(samples)
        if missing:
            raise ValueError("缺少本轮采样：" + ", ".join(sorted(missing)))
    return samples


def save_results(folder, suite, output, cases=None, error=None):
    folder.mkdir(parents=True, exist_ok=True)
    (folder / f"{suite}.log").write_text(output, encoding="utf-8")
    cases = cases or []
    group = ET.Element("testsuite", {
        "name": suite, "tests": str(len(cases) if error is None else len(cases) + 1),
        "failures": str(sum(code != 0 for _, _, code, _ in cases) + int(error is not None)),
    })
    for cls, test, code, stack in cases:
        case = ET.SubElement(group, "testcase", {"classname": cls, "name": test})
        if code != 0:
            ET.SubElement(case, "failure", {"message": "设备断言失败"}).text = stack
    if error is not None:
        case = ET.SubElement(group, "testcase", {"classname": suite, "name": "完整性检查"})
        ET.SubElement(case, "failure", {"message": str(error)}).text = output[-10000:]
    ET.ElementTree(group).write(folder / f"TEST-{suite}.xml", encoding="utf-8", xml_declaration=True)


def restart_acceptance(report):
    """Run the two witnesses on one install; ordinary discovery intentionally skips both."""
    for phase, method in (("stage", "stageRestoreForExternalProcessRestart"),
                          ("resume", "resumeRestoreAfterExternalProcessDeath")):
        suite = "session-storage-" + phase
        output = ""
        try:
            if phase == "resume":
                subprocess.run(["adb", "shell", "-n", "am", "force-stop", APP_PACKAGE],
                               check=True, capture_output=True, text=True, timeout=30)
                stopped = subprocess.run(["adb", "shell", "-n", "pidof", APP_PACKAGE],
                                         text=True, capture_output=True, timeout=30)
                if stopped.returncode != 1 or (stopped.stdout + stopped.stderr).strip():
                    raise RuntimeError("两段恢复之间未确认应用主进程已停止")
            result = subprocess.run([
                "adb", "shell", "-n", "am", "instrument", "-w", "-r",
                "-e", "dsh_acceptance", phase, "-e", "class", RESTORE + "#" + method, TEST_PACKAGE,
            ], text=True, capture_output=True, timeout=300)
            output = result.stdout + "\n" + result.stderr
            if result.returncode:
                raise RuntimeError(f"{phase} 仪表测试退出码：{result.returncode}")
            cases = parse_results(output, [RESTORE])
            if [(cls, name) for cls, name, _, _ in cases] != [(RESTORE, method)]:
                raise ValueError(f"恢复阶段 {phase} 未执行指定方法 {method}")
            save_results(report, suite, output, cases)
            print(f"{phase}: {RESTORE}#{method} 通过", flush=True)
        except (OSError, ValueError, subprocess.SubprocessError, RuntimeError) as exc:
            save_results(report, suite, output, error=exc)
            raise


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--suite", required=True, choices=["extension-market", "session-storage"])
    parser.add_argument("--classes", required=True, help="逗号分隔的 Android 测试类全名")
    args = parser.parse_args(argv)
    requested = args.classes.split(",")
    if not requested or any(not re.fullmatch(r"[A-Za-z_$][\w$]*(?:\.[A-Za-z_$][\w$]*)+", cls) for cls in requested):
        parser.error("--classes 必须提供完整类名，逗号之间不允许空条目")
    if len(requested) != len(set(requested)):
        parser.error("测试类重复")
    if RESTORE in requested:
        parser.error("跨进程恢复必须由分阶段执行器单独运行")
    if args.suite == "session-storage":
        requested.extend(cls for cls in STORAGE_LIFECYCLE if cls not in requested)
    report = ROOT / "app/build/outputs/androidTest-results/connected"
    output = ""
    try:
        verified = verify_apks()
        report.mkdir(parents=True, exist_ok=True)
        (report / f"{args.suite}-SHA256SUMS").write_text(
            "".join(f"{digest}  {path.relative_to(ROOT)}\n" for path, digest in verified.items()),
            encoding="utf-8",
        )
        for apk in verified:
            result = subprocess.run(["adb", "install", "--no-streaming", "-r", str(apk)], text=True, capture_output=True, check=True, timeout=180)
            print(result.stdout, flush=True)
        if args.suite == "session-storage":
            restart_acceptance(report)
        result = subprocess.run([
            "adb", "shell", "-n", "am", "instrument", "-w", "-r", "-e", "class",
            ",".join(requested), TEST_PACKAGE,
        ], text=True, capture_output=True, timeout=3300)
        output = result.stdout + "\n" + result.stderr
        print(output, flush=True)
        if result.returncode:
            raise RuntimeError(f"adb 仪表测试退出码：{result.returncode}")
        cases = parse_results(output, requested)
        save_results(report, args.suite, output, cases)
        print(f"{args.suite}：{len(cases)} 项真实 Android 测试通过，APK 未重新构建", flush=True)
        return 0
    except (OSError, ValueError, subprocess.SubprocessError, RuntimeError) as exc:
        save_results(report, args.suite, output, error=exc)
        print(f"{args.suite} 回归失败：{exc}", file=sys.stderr, flush=True)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
