import hashlib
import importlib.util
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

SCRIPT = Path(__file__).with_name("run_prebuilt_android_tests.py")
spec = importlib.util.spec_from_file_location("run_prebuilt_android_tests", SCRIPT)
tool = importlib.util.module_from_spec(spec)
spec.loader.exec_module(tool)


def instrumentation(classes, methods=None):
    parts = []
    if methods is None:
        methods = ["works"] * len(classes)
    for index, (name, method) in enumerate(zip(classes, methods, strict=True), 1):
        parts += [
            f"INSTRUMENTATION_STATUS: class={name}",
            f"INSTRUMENTATION_STATUS: current={index}",
            f"INSTRUMENTATION_STATUS: test={method}",
            "INSTRUMENTATION_STATUS_CODE: 1",
            f"INSTRUMENTATION_STATUS: class={name}",
            f"INSTRUMENTATION_STATUS: current={index}",
            f"INSTRUMENTATION_STATUS: test={method}",
            "INSTRUMENTATION_STATUS_CODE: 0",
        ]
    return "\n".join(parts + [f"OK ({len(classes)} {'test' if len(classes) == 1 else 'tests'})", "INSTRUMENTATION_CODE: -1"])


def performance_fixtures():
    """Construct six independent status streams, without invoking Android."""
    scroll, timeline, automation = (
        "com.labteto.dshmobile.ui.screens.local.DeviceScrollFrameAndMemoryTest",
        "com.labteto.dshmobile.local.DevicePerformanceBaselineTest",
        "com.labteto.dshmobile.automation.AutomationDispatchEndToEndAndroidTest",
    )
    scroll_fields = ("samples=60 refresh_hz=60.0 observed_fps_p50=45.00 jank_pct=10.00 "
                     "sample_quality=valid gesture_source=android_instrumentation_verified_touch "
                     "valid_vsync_intervals=40 max_visible_index=3 peak_pss_kib=1000 peak_java_used_kib=200")
    time_fields = "p50_ms=1.5 p95_ms=2.0 max_ms=3.5 sample_pss_kib=2000 sample_java_used_kib=500"
    records = {
        scroll: {
            "workTimelineScrollReportsFrameRateJankAndPeakPss": [
                "work_transcript_glass_scroll " + scroll_fields],
            "chatTranscriptScrollReportsFrameRateJankAndPeakPss": [
                "chat_transcript_glass_scroll " + scroll_fields],
        },
        timeline: {
            "longWorkEventLogColdAndIncrementalRecoveryPercentiles": [
                "work_2000_events_cold_projection samples=20 " + time_fields,
                "work_2000_events_incremental_projection samples=30 " + time_fields],
            "largeChatAndToolTimelineMaterializationPercentiles": [
                "chat_10000_tool_rows_timeline_materialization samples=20 " + time_fields],
        },
        automation: {
            "scheduledTaskDispatchAndPersistedFailureReceiptLatency": [
                "automation_real_workmanager_fail_closed_e2e samples=3 p50_ms=12.5 p95_ms=5000.0"],
        },
    }
    results = {}
    for name, methods in records.items():
        chunks = []
        for method, reports in methods.items():
            raw = instrumentation([name]).replace("test=works", "test=" + method).split("\nOK ")[0]
            chunks.append(raw.replace("INSTRUMENTATION_STATUS_CODE: 1", "INSTRUMENTATION_STATUS_CODE: 1" +
                                      "".join("\nINSTRUMENTATION_STATUS: stream=ANDROID_PERF api=36 scenario=" +
                                              report + "\nINSTRUMENTATION_STATUS_CODE: 2" for report in reports)))
        results[name] = "\n".join(chunks + [f"OK ({len(methods)} tests)", "INSTRUMENTATION_CODE: -1"])
    return results


class SharedApkDeviceTests(unittest.TestCase):
    def test_all_requested_classes_really_passed(self):
        classes = ["example.FirstTest", "example.SecondTest"]
        self.assertEqual(len(tool.parse_results(instrumentation(classes), classes)), 2)

    def test_missing_class_must_fail(self):
        with self.assertRaisesRegex(ValueError, "未执行"):
            tool.parse_results(instrumentation(["example.FirstTest"]), ["example.FirstTest", "example.SecondTest"])

    def test_incomplete_instrumentation_must_fail(self):
        with self.assertRaisesRegex(ValueError, "未正常结束"):
            tool.parse_results("OK (1 test)", ["example.FirstTest"])

    def test_zero_cases_must_fail(self):
        with self.assertRaisesRegex(ValueError, "非零"):
            tool.parse_results("OK (0 tests)\nINSTRUMENTATION_CODE: -1", ["example.FirstTest"])

    def test_summary_count_mismatch_must_fail(self):
        with self.assertRaisesRegex(ValueError, "数量"):
            tool.parse_results(instrumentation(["example.FirstTest"]).replace("OK (1 test)", "OK (2 tests)"), ["example.FirstTest"])

    def test_apk_digest_and_manifest_enforced(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            names = ["app/build/outputs/apk/debug/app-debug.apk", "app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"]
            for i, name in enumerate(names):
                file = root / name
                file.parent.mkdir(parents=True, exist_ok=True)
                file.write_bytes(f"apk{i}".encode())
            manifest = root / "app/build/outputs/apk/SHA256SUMS"
            manifest.write_text("".join(f"{hashlib.sha256((root / p).read_bytes()).hexdigest()}  {p}\n" for p in names))
            with patch.object(tool, "ROOT", root):
                self.assertEqual(
                    [p.name for p in tool.verify_apks(manifest.parent)],
                    ["app-debug.apk", "app-debug-androidTest.apk"],
                )
                (root / names[0]).write_bytes(b"changed")
                with self.assertRaisesRegex(ValueError, "校验失败"):
                    tool.verify_apks(manifest.parent)

    def test_verified_receipt_keeps_install_order_and_rejects_incomplete_sets(self):
        with tempfile.TemporaryDirectory() as folder:
            directory = Path(folder) / "app/build/outputs/apk"
            files = [directory / "debug/app-debug.apk", directory / "androidTest/debug/app-debug-androidTest.apk"]
            digests = {}
            for index, path in enumerate(files):
                path.parent.mkdir(parents=True)
                path.write_bytes(bytes([index]))
                digests[path] = hashlib.sha256(path.read_bytes()).hexdigest()
            rows = [f"{digest}  {path.relative_to(folder)}\n" for path, digest in digests.items()]
            manifest = directory / "SHA256SUMS"
            with patch.object(tool, "ROOT", Path(folder)):
                manifest.write_text(rows[1] + rows[0])
                verified = tool.verify_apks(directory)
                self.assertEqual(list(verified), files)
                self.assertEqual(verified, digests)
                valid = "".join(rows)
                extra = rows[0].replace("app-debug.apk", "extra.apk")
                for bad in (rows[0], rows[1], valid + rows[0], valid + rows[1], valid + extra):
                    with self.subTest(bad=bad), self.assertRaises(ValueError):
                        manifest.write_text(bad)
                        tool.verify_apks(directory)

    def test_invalid_manifest_rejected(self):
        with tempfile.TemporaryDirectory() as folder:
            manifest = Path(folder) / "SHA256SUMS"
            manifest.write_text("untrusted\n")
            with self.assertRaisesRegex(ValueError, "无效"):
                tool.verify_apks(Path(folder))

    def test_report_writes_real_failure(self):
        with tempfile.TemporaryDirectory() as folder:
            tool.save_results(Path(folder), "extension-market", "device returned failure", error=RuntimeError("失效"))
            self.assertTrue((Path(folder) / "TEST-extension-market.xml").exists())
            self.assertIn("失效", (Path(folder) / "TEST-extension-market.xml").read_text())


    def test_emulator_workflows_pass_complete_suite_commands(self):
        import re
        import shlex
        workflow = (SCRIPT.parents[2] / ".github/workflows/android-capability-contract.yml").read_text(encoding="utf-8")
        script_blocks = re.findall(r"(?m)^          script: >-\n((?:            [^\n]+\n)+)", workflow)
        self.assertEqual(len(script_blocks), 2, "两组设备测试必须使用 YAML 单行折叠命令")
        commands = [
            shlex.split(" ".join(line.strip() for line in block.splitlines()))
            for block in script_blocks
        ]
        for command, suite, expected_classes in zip(
            commands, ("extension-market", "session-storage"), (5, 10)
        ):
            self.assertNotIn("\\", command, "模拟器执行器不能收到孤立的续行符")
            self.assertIn("--suite", command)
            self.assertEqual(command[command.index("--suite") + 1], suite)
            self.assertIn("--classes", command)
            index = command.index("--classes")
            self.assertEqual(len(command), index + 2, "测试类列表必须完整作为一个参数传入")
            classes = command[index + 1].split(",")
            self.assertEqual(len(classes), expected_classes)
            self.assertEqual(len(classes), len(set(classes)))
            self.assertTrue(all(re.fullmatch(r"[A-Za-z_$][\w$]*(?:\.[A-Za-z_$][\w$]*)+", name) for name in classes))


    def test_ui_journey_requires_real_runtime_methods_and_keeps_navigation_and_archive(self):
        import ast
        source = SCRIPT.parents[1] / "ui/run-native-ui-audit.py"
        tree = ast.parse(source.read_text(encoding="utf-8"))
        classes = next(ast.literal_eval(n.value) for n in tree.body if isinstance(n, ast.Assign)
                       and getattr(n.targets[0], "id", "") == "CLASSES")
        self.assertEqual(len(classes), len(set(classes)))
        for required in ("LocalRuntimeKernelAndroidTest", "LocalColdStartupRegressionTest", "SidebarSystemBackRegressionTest",
                         "V6SeamlessNavigationInteractionTest", "LocalSessionEntryRegressionTest",
                         "LocalSessionDraftPersistenceAndroidTest", "LocalAttachmentSelectionRegressionTest",
                         "LocalSessionDrawerRapidInteractionTest", "ArchivedSessionReaderAndroidTest",
                         "TaskEmptyStateLayoutTest",
                         "WorkspacePreviewTargetUiTest",
                         "WorkArtifactTransferUiTest",
                         "TaskBoardInteractionTest",
                         "NotificationRoutingAndroidTest",
                         "LocalWorkEvidenceSheetTest",
                         "LocalTranscriptPagingAndroidTest",
                         "WorkReplyTimelineVisualTest",
                         "WorkspaceProjectActionsUiTest",
                         "WorkspaceDirectoryLocationUiTest",
                         "WorkspaceReadingBandUiTest",
                         "WorkspaceBrowserScopeUiTest",
                         "WorkspaceFileOriginUiTest",
                         "WorkspaceGitScopeUiTest",
                         "LocalConversationComposerRegressionTest",
                         "UiPolishInteractionRegressionTest",
                         "LocalDrawerEntryVisibilityRegressionTest",
                         "MainPagesAuditTourTest",
                         "SettingsPageAuditTest",
                         "LibraryNavigationInteractionTest",
                         "RetiredLibraryCompatibilityAndroidTest",
                         "GitHubRepositoryBrowserTest",
                         "DiagnosticReviewDialogTest",
                         "SettingsRowIconVisualTest",
                         "PermissionSetupFlowAndroidTest",
                         "SettingsNavigationStateRestorationTest",
                         "MobileActionReadabilityTest",
                         "WorkspaceFileReadRaceTest",
                         "AutomationArchiveScreenTest", "LocalSessionBackupScopeAndroidTest"):
            self.assertIn(required, [name.split(".")[-1] for name in classes])
        for runtime, method in (("Git", "bundledGitRunsCoreRepositoryWorkflowOnAndroid16"),
                                ("Node", "bundledNodeRunsJavaScriptAndChildProcessOnAndroid16"),
                                ("Python", "bundledPythonRunsStdlibAndAndroidShellOnAndroid16")):
            name = "com.labteto.dshmobile.local.Bundled" + runtime + "RuntimeTest"
            self.assertIn(name, classes)
            with self.assertRaisesRegex(ValueError, "方法"):
                tool.parse_results(instrumentation([name]), [name])
            self.assertEqual(tool.parse_results(instrumentation([name]).replace("works", method),
                                                [name])[0][1], method)

    def test_performance_coverage_is_not_a_speed_threshold(self):
        records = performance_fixtures()
        samples = tool.performance_samples(records, "36")
        self.assertEqual(len(samples), 6)
        self.assertEqual(samples["work_transcript_glass_scroll"]["samples"], "60")
        self.assertEqual(samples["automation_real_workmanager_fail_closed_e2e"]["p95_ms"], "5000.0")
        api37 = {k: v.replace("api=36", "api=37") for k, v in records.items()}
        self.assertEqual(len(tool.performance_samples(api37, "37")), 6)

    def test_incomplete_or_misattributed_measurement_is_not_verified(self):
        records = performance_fixtures()
        for old, new in (
            ("samples=60", "samples=59"), ("valid_vsync_intervals=40", "valid_vsync_intervals=39"),
            ("valid_vsync_intervals=40", "valid_vsync_intervals=60"),
            ("sample_quality=valid", "sample_quality=insufficient"),
            ("observed_fps_p50=45.00", "observed_fps_p50=NA"), ("jank_pct=10.00", "jank_pct=101"),
            ("samples=20", "samples=19"), ("samples=30", "samples=29"), ("samples=3 ", "samples=2 "),
            ("p50_ms=1.5", "p50_ms=2.5"), ("p95_ms=2.0", "p95_ms=NaN"), ("max_ms=3.5", "max_ms=1.6"),
            ("peak_pss_kib=1000", "peak_pss_kib=0"), ("sample_pss_kib=2000", "sample_pss_kib=0"),
            ("max_visible_index=3", "max_visible_index=2"), ("api=36", "api=37"),
            ("samples=60", "samples=60 samples=60"), ("INSTRUMENTATION_STATUS_CODE: 2", "OTHER"),
            ("work_transcript_glass_scroll", "chat_transcript_glass_scroll"),
            ("test=workTimelineScrollReportsFrameRateJankAndPeakPss", "test=unrelated"),
        ):
            with self.subTest(old=old, new=new), self.assertRaises(ValueError):
                tool.performance_samples({k: v.replace(old, new, 1) for k, v in records.items()}, "36")
        for missing in records:
            with self.subTest(missing=missing), self.assertRaises(ValueError):
                tool.performance_samples({k: v for k, v in records.items() if k != missing}, "36")

    def test_all_settings_profiles_require_distinct_named_results(self):
        import re
        name = "com.labteto.dshmobile.ui.audit.SettingsPageAuditTest"
        src = SCRIPT.parents[2] / "app/src"
        source = (src / "androidTest/java" / (name.replace(".", "/") + ".kt")).read_text()
        method = "pageRendersWithItsBackActionAndKeepsNativeVisualEvidence"
        self.assertIn("@Test fun " + method + "(", source)
        self.assertIn('@Parameterized.Parameters(name = "{0}-{1}-{2}-{3}dp")', source)
        screen = (src / "main/java/com/labteto/dshmobile/ui/screens/settings/SettingsScreen.kt").read_text()
        enum = screen.split("enum class SettingsDestination {", 1)[1].split("}", 1)[0]
        pages = re.findall(r"(?m)^\s*([A-Z_]+),", enum)
        self.assertEqual(len(set(pages)), 20)
        methods = [f"{method}[{page}-LIGHT-1-390dp]" for page in pages]
        for page in pages:
            if page in {"ROOT", "APPEARANCE", "PERMISSIONS", "NOTIFICATIONS"}:
                for theme in ("SYSTEM", "MATTE_BLACK"):
                    for scale in ("1.3", "2"):
                        methods.append(f"{method}[{page}-{theme}-{scale}-320dp]")
            else:
                methods.extend((f"{method}[{page}-SYSTEM-2-320dp]",
                                f"{method}[{page}-MATTE_BLACK-1.3-320dp]"))
        self.assertEqual(len(set(methods)), 68)
        self.assertEqual(sum("[USAGE" in m for m in methods), 9)
        self.assertCountEqual(tool.JOURNEY_METHODS[name], methods)
        raw = instrumentation([name] * len(methods), methods)
        self.assertEqual(len(tool.parse_results(raw, [name])), 68)
        with self.assertRaises(ValueError):
            tool.parse_results(instrumentation([name]), [name])
        for lost in methods:
            with self.subTest(lost=lost), self.assertRaises(ValueError):
                tool.parse_results(raw.replace(lost, "other"), [name])

    def test_all_content_profiles_require_distinct_named_results(self):
        name = "com.labteto.dshmobile.ui.audit.ContentPagesAuditTest"
        source = (SCRIPT.parents[2] / "app/src/androidTest/java" / (name.replace(".", "/") + ".kt")).read_text()
        method = "productionContentKeepsItsNativeReadingLayout"
        self.assertIn("@Test fun " + method + "(", source)
        self.assertIn('@Parameterized.Parameters(name = "{0}-{1}-{2}-{3}dp")', source)
        methods = []
        for page in ("usage-content", "task-content", "extension-content"):
            self.assertIn('"' + page + '"', source)
            methods.append(f"{method}[{page}-LIGHT-1-390dp]")
            for theme in ("SYSTEM", "MATTE_BLACK", "LIGHT"):
                methods.append(f"{method}[{page}-{theme}-2-320dp]")
        self.assertCountEqual(tool.JOURNEY_METHODS[name], methods)
        raw = instrumentation([name] * len(methods), methods)
        self.assertEqual(len(tool.parse_results(raw, [name])), 12)
        for lost in methods:
            with self.subTest(lost=lost), self.assertRaises(ValueError):
                tool.parse_results(raw.replace(lost, "other"), [name])

    def test_changed_journeys_require_every_instrumented_method(self):
        import re
        # Include the startup identity fixture changed after the original coverage audit.
        # Check Kotlin independently of the runner; a stub/renamed test is not a witness.
        for name in (
            "com.labteto.dshmobile.ui.screens.local.TaskSourceReturnAndroidTest",
            "com.labteto.dshmobile.ui.screens.local.MediaStudioCompactLayoutTest",
            "com.labteto.dshmobile.ui.screens.settings.SettingsSearchJourneyTest",
            "com.labteto.dshmobile.ui.screens.tools.McpServiceStateTest",
            "com.labteto.dshmobile.ui.screens.local.FirstLaunchOnboardingTest",
            "com.labteto.dshmobile.ui.screens.local.NativeV6DocumentGenerationDialogTest",
            "com.labteto.dshmobile.ui.screens.local.NativeV6DocumentModalHostTest",
            "com.labteto.dshmobile.ui.screens.local.LocalAttachmentSelectionRegressionTest",
            "com.labteto.dshmobile.ui.screens.local.LocalWorkProjectsSheetUiTest",
            "com.labteto.dshmobile.ui.screens.local.WorkspaceBrowseLayoutTest",
            "com.labteto.dshmobile.ui.screens.tools.TrailCapabilitiesPresentationTest",
            "com.labteto.dshmobile.ui.screens.settings.SettingsSearchUiTest",
            "com.labteto.dshmobile.ui.screens.settings.LocalSessionBackupScopeAndroidTest",
            "com.labteto.dshmobile.ui.screens.settings.UsageCalculationPageTest",
            "com.labteto.dshmobile.local.BundledCliAndroidTest",
            "com.labteto.dshmobile.ui.screens.local.LibraryNavigationInteractionTest",
            "com.labteto.dshmobile.ui.screens.tasks.TaskEmptyStateLayoutTest",
            "com.labteto.dshmobile.ui.screens.local.WorkspacePreviewTargetUiTest",
            "com.labteto.dshmobile.ui.screens.local.WorkArtifactTransferUiTest",
            "com.labteto.dshmobile.ui.screens.tasks.TaskBoardInteractionTest",
            "com.labteto.dshmobile.notify.NotificationRoutingAndroidTest",
            "com.labteto.dshmobile.ui.screens.local.LocalWorkEvidenceSheetTest",
            "com.labteto.dshmobile.ui.screens.local.LocalTranscriptPagingAndroidTest",
            "com.labteto.dshmobile.ui.screens.local.WorkReplyTimelineVisualTest",
            "com.labteto.dshmobile.ui.screens.local.LocalReplyCompositionVisualTest",
            "com.labteto.dshmobile.ui.screens.local.WorkspaceProjectActionsUiTest",
            "com.labteto.dshmobile.ui.screens.local.WorkspaceDirectoryLocationUiTest",
            "com.labteto.dshmobile.ui.screens.local.WorkspaceReadingBandUiTest",
            "com.labteto.dshmobile.ui.screens.local.WorkspaceBrowserScopeUiTest",
            "com.labteto.dshmobile.ui.screens.local.WorkspaceFileOriginUiTest",
            "com.labteto.dshmobile.ui.screens.local.LocalSessionEntryRegressionTest",
            "com.labteto.dshmobile.ui.screens.local.WorkspaceGitScopeUiTest",
            "com.labteto.dshmobile.ui.screens.local.LocalConversationComposerRegressionTest",
            "com.labteto.dshmobile.ui.screens.local.UiPolishInteractionRegressionTest",
            "com.labteto.dshmobile.ui.screens.local.TrailActiveThemeAndroidTest",
            "com.labteto.dshmobile.ui.screens.local.TrailShellChromeAndroidTest",
            "com.labteto.dshmobile.ui.screens.local.LocalAgentTeamUiRegressionTest",
            "com.labteto.dshmobile.ui.screens.local.TrailTaskOriginAndroidTest",
            "com.labteto.dshmobile.ui.screens.local.LocalTrailMotionInteractionTest",
            "com.labteto.dshmobile.ui.screens.local.V6SeamlessNavigationInteractionTest",
            "com.labteto.dshmobile.ui.screens.local.LocalSessionDrawerRapidInteractionTest",
            "com.labteto.dshmobile.ui.screens.local.LocalSessionDrawerDialogTest",
            "com.labteto.dshmobile.ui.screens.local.LocalDrawerEntryVisibilityRegressionTest",
            "com.labteto.dshmobile.ui.audit.MainPagesAuditTourTest",
            "com.labteto.dshmobile.ui.SidebarSystemBackRegressionTest",
            "com.labteto.dshmobile.ui.screens.local.ArchivedSessionReaderAndroidTest",
            "com.labteto.dshmobile.ui.screens.tools.GitHubRepositoryBrowserTest",
            "com.labteto.dshmobile.ui.screens.settings.DiagnosticReviewDialogTest",
            "com.labteto.dshmobile.ui.screens.settings.SettingsRowIconVisualTest",
            "com.labteto.dshmobile.ui.screens.settings.PermissionSetupFlowAndroidTest",
            "com.labteto.dshmobile.ui.screens.settings.SettingsNavigationStateRestorationTest",
            "com.shenyan.designsystem.components.MobileActionReadabilityTest",
            "com.labteto.dshmobile.ui.screens.local.WorkspaceFileReadRaceTest",
            "com.labteto.dshmobile.local.model.chatgpt.ChatGptAuthRecoveryAndroidTest",
            "com.labteto.dshmobile.local.BundledRuntimeUpgradeCleanupTest",
            "com.labteto.dshmobile.local.runtime.LocalRuntimeKernelAndroidTest",
            "com.labteto.dshmobile.automation.AutomationDispatchEndToEndAndroidTest",
            "com.labteto.dshmobile.local.work.LocalRecursiveSubagentRunnerAndroidTest",
            "com.labteto.dshmobile.ui.screens.local.RetiredLibraryCompatibilityAndroidTest",
            "com.labteto.dshmobile.ui.screens.local.MediaImageDetailInteractionTest",
            "com.labteto.dshmobile.ui.screens.local.V6EditingSheetReachabilityTest",
            "com.labteto.dshmobile.local.chat.ChatExpressionFreedomDeviceTest",
        ):
            with self.subTest(name=name):
                src = SCRIPT.parents[2] / "app/src/androidTest/java" / (name.replace(".", "/") + ".kt")
                source = src.read_text(encoding="utf-8")
                self.assertIn("package " + name.rsplit(".", 1)[0], source)
                self.assertIn("class " + name.rsplit(".", 1)[1], source)
                methods = re.findall(r"@Test\s+fun\s+(\w+)\(", source)
                self.assertTrue(methods)
                self.assertCountEqual(tool.JOURNEY_METHODS[name], methods)
                raw = instrumentation([name] * len(methods), methods)
                self.assertEqual([r[1] for r in tool.parse_results(raw, [name])], methods)
                for method in methods:
                    with self.assertRaisesRegex(ValueError, method):
                        tool.parse_results(raw.replace("test=" + method, "test=anotherMethod"), [name])

    def test_storage_composer_and_market_cannot_pass_on_unrelated_methods(self):
        import re
        for name in (
            "com.labteto.dshmobile.local.session.SqliteRestoreCompatibilityAndroidTest",
            "com.labteto.dshmobile.ui.screens.local.LocalConversationComposerRegressionTest",
            "com.labteto.dshmobile.ui.screens.tools.PluginInventoryBrowserRegressionTest",
            "com.labteto.dshmobile.local.tools.LocalMcpCredentialStoreAndroidTest",
        ):
            with self.subTest(name=name):
                src = SCRIPT.parents[2] / "app/src/androidTest/java" / (name.replace(".", "/") + ".kt")
                methods = re.findall(r"@Test\s+fun\s+(\w+)\(", src.read_text(encoding="utf-8"))
                required = tool.REQUIRED_METHODS[name]
                self.assertTrue(required)
                self.assertTrue(set(required).issubset(methods))
                if name.endswith(".PluginInventoryBrowserRegressionTest"):
                    self.assertCountEqual(
                        [method for method in methods if method.startswith("mcpCredential")],
                        [method for method in required if method.startswith("mcpCredential")],
                    )
                raw = instrumentation([name] * len(methods), methods)
                self.assertEqual(len(tool.parse_results(raw, [name])), len(methods))
                for method in required:
                    with self.assertRaisesRegex(ValueError, method):
                        tool.parse_results(raw.replace("test=" + method, "test=other"), [name])

    def test_ui_script_passes_journeys_to_instrument_and_records_results(self):
        self.exercise_runner(insufficient=False)

    def test_green_functional_result_does_not_replace_insufficient_sampling(self):
        self.exercise_runner(insufficient=True)

    def test_prebuilt_journey_installs_the_measured_pair_without_rebuilding(self):
        self.exercise_runner(insufficient=False, prebuilt=True)

    def test_current_frame_receipts_survive_the_real_command_loop(self):
        self.exercise_runner(insufficient=False, prebuilt=True, with_frames=True)

    def exercise_runner(self, insufficient, prebuilt=False, with_frames=False):
        """Run the actual command loop with synthetic outputs, no network, video or adb."""
        import contextlib
        import io
        import json
        import os
        import runpy
        import subprocess
        import sys
        from unittest.mock import Mock
        invoked, tours, installed = [], [], []
        motion_class = "com.labteto.dshmobile.ui.screens.local.LocalTrailMotionInteractionTest"
        task_motion_class = "com.labteto.dshmobile.ui.screens.local.TrailTaskOriginAndroidTest"
        with patch.object(sys, "path", [str(SCRIPT.parents[1] / "ui"), *sys.path]):
            from device_video import MOTION_SCALE_KEYS, normal_animation_scales
        original_motion = dict.fromkeys(MOTION_SCALE_KEYS, "0")
        motion = original_motion.copy()
        settings_mutations = []
        streams = performance_fixtures()
        if insufficient:
            streams = {k: v.replace("sample_quality=valid", "sample_quality=insufficient", 1)
                       for k, v in streams.items()}
        tag = "v0.12.0-777.424"
        source = "15437765368eecfbdbee7d9e372a74195efff0e4"
        synthetic = b"x" * 1_000_000
        digest = hashlib.sha256(synthetic).hexdigest()
        metadata = {
            "tag_name": tag, "target_commitish": source, "draft": False, "prerelease": False,
            "assets": [{"name": "app-release.apk", "size": len(synthetic), "digest": "sha256:" + digest,
                        "browser_download_url": f"https://github.com/sy220284/777/releases/download/{tag}/app-release.apk"}],
        }

        if with_frames:
            import struct
            import zlib
            with patch.object(sys, "path", [str(SCRIPT.parents[1] / "ui"), *sys.path]):
                from component_evidence import expected_frames
            frames = expected_frames(tool.JOURNEY_METHODS)
            for scale in ("1.3", "2.0"):
                self.assertEqual(frames.get(f"sample-prices-MATTE_BLACK-{scale}-320.png"), (
                    "com.labteto.dshmobile.ui.screens.settings.SettingsRowIconVisualTest",
                    "sixPricesFitInsideTheReadingColumnAcrossPhoneWidthsAndTypeSizes",
                ))
            self.assertGreaterEqual(len(frames), 120)
            ime = {"main-task-editor-keyboard.png": "visible:882",
                   "main-task-editor-keyboard-dismissed.png": "hidden:0"}
            def chunk(kind, data):
                return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
            pixels = (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">II5B", 1, 1, 8, 2, 0, 0, 0)) +
                      chunk(b"IDAT", zlib.compress(bytes(4))) + chunk(b"IEND", b""))
            image_digest = hashlib.sha256(pixels).hexdigest()

        def run(argv, **kwargs):
            if argv[:4] == ["adb", "shell", "-n", "settings"]:
                action, namespace, key = argv[4:7]
                self.assertEqual(namespace, "global")
                self.assertIn(key, original_motion)
                if action == "get":
                    return subprocess.CompletedProcess(argv, 0, motion[key] + "\n", "")
                self.assertEqual(action, "put")
                motion[key] = argv[7]
                settings_mutations.append((key, argv[7]))
                return subprocess.CompletedProcess(argv, 0, "", "")
            if with_frames and argv[:2] == ["adb", "pull"]:
                for filename in frames:
                    (Path(argv[-1])/filename).write_bytes(pixels)
            if prebuilt:
                self.assertNotIn("./gradlew", argv)
            if argv[:2] == ["adb", "install"]:
                installed.append(Path(argv[-1]))
            if "tools/ui/native-page-audit.py" in argv:
                tours.append(argv)
                # Refuse the synthetic APK as a real baseline even after metadata checks.
                rejected = argv[argv.index("--package") + 1] != tool.APP_PACKAGE
                return subprocess.CompletedProcess(argv, int(rejected), "", "synthetic baseline" if rejected else "")
            if "getprop" in argv:
                value = {"ro.build.version.sdk": "36", "ro.product.model": "Synthetic",
                         "ro.product.cpu.abi": "x86_64"}[argv[-1]]
                return subprocess.CompletedProcess(argv, 0, value, "")
            if "instrument" in argv:
                self.assertEqual(argv[1:9], ["shell", "-n", "am", "instrument", "-w", "-r", "-e", "class"])
                self.assertEqual(argv[10:], [tool.TEST_PACKAGE])
                name = argv[9]
                invoked.append(name)
                if name in (motion_class, task_motion_class):
                    self.assertEqual(motion, dict.fromkeys(MOTION_SCALE_KEYS, "1.0"))
                else:
                    self.assertEqual(motion, original_motion)
                if name in streams:
                    return subprocess.CompletedProcess(argv, 0, streams[name], "")
                methods = tool.JOURNEY_METHODS.get(name, (tool.VERSION_TESTS.get(name, "smoke"),))
                raw = instrumentation([name] * len(methods), methods)
                if with_frames:
                    for filename, (suite, method) in frames.items():
                        if suite != name:
                            continue
                        start = f"INSTRUMENTATION_STATUS: test={method}\nINSTRUMENTATION_STATUS_CODE: 1\n"
                        raw = raw.replace(start, start + f"INSTRUMENTATION_STATUS: ui_frame={filename} "
                                          + image_digest + "\n"
                                          + (f"INSTRUMENTATION_STATUS: ui_ime={ime[filename]}\n" if filename in ime else "")
                                          + "INSTRUMENTATION_STATUS_CODE: 2\n")
                return subprocess.CompletedProcess(argv, 0, raw, "")
            return subprocess.CompletedProcess(argv, 0, "", "")

        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            script = root / "tools/ui/run-native-ui-audit.py"
            script.parent.mkdir(parents=True)
            script.write_bytes((SCRIPT.parents[1] / "ui" / script.name).read_bytes())
            for apk in ("debug/app-debug.apk", "androidTest/debug/app-debug-androidTest.apk"):
                fake = root / "app/build/outputs/apk" / apk
                fake.parent.mkdir(parents=True)
                fake.write_bytes(apk.encode())
            expected = {f"app/build/outputs/apk/{apk}": hashlib.sha256(apk.encode()).hexdigest()
                        for apk in ("debug/app-debug.apk", "androidTest/debug/app-debug-androidTest.apk")}
            if prebuilt:
                (root / "app/build/outputs/apk/SHA256SUMS").write_text(
                    "".join(f"{value}  {key}\n" for key, value in reversed(expected.items()))
                )
            video = Mock()
            video.normal_animation_scales = normal_animation_scales
            video.DeviceVideoRecorder.return_value.stop.return_value = {"clips": []}
            with patch.dict(sys.modules, {"device_video": video, "run_prebuilt_android_tests": tool}), \
                    patch.object(sys, "path", [str(SCRIPT.parents[1] / "ui"), *sys.path]), \
                    patch.dict(os.environ, {"DSH_NATIVE_UI_PREBUILT_APKS": str(int(prebuilt)), "GITHUB_TOKEN": ""}), \
                    patch.object(subprocess, "run", side_effect=run), \
                    patch("urllib.request.urlopen", side_effect=[io.BytesIO(json.dumps(metadata).encode()), io.BytesIO(synthetic)]), \
                    contextlib.redirect_stdout(io.StringIO()), self.assertRaises(SystemExit) as done:
                runpy.run_path(str(script), run_name="__main__")
            # The blocked baseline must fail the overall job even if every class passed.
            self.assertEqual(done.exception.code, 1)
            self.assertEqual(installed, [root / path for path in expected])
            receipt = root / "app/build/outputs/ui-audit/tested-apks.json"
            self.assertEqual(json.loads(receipt.read_text()), expected)
            steps = json.loads((root / "app/build/outputs/ui-audit/execution.json").read_text())
            expected = ["performance-sample-coverage"] if insufficient else []
            export, = [s for s in steps if s["phase"] == "export-native-component-images"]
            manifest = receipt.with_name("component-coverage.json")
            if with_frames:
                data = json.loads(manifest.read_text())
                self.assertEqual(data["apks"], json.loads(receipt.read_text()))
                self.assertEqual(set(data["frames"]), set(frames))
                self.assertEqual({n: f["ime"] for n, f in data["frames"].items() if "ime" in f}, ime)
                self.assertEqual(export["result"]["sha256"], tool.file_sha256(manifest))
            else:
                # Empty fake adb pull must independently fail, despite all methods passing.
                expected.append("export-native-component-images")
                self.assertIn("Missing current screenshot", export["error"])
                self.assertFalse(manifest.exists())
            self.assertEqual([s["phase"] for s in steps if not s["passed"]], expected + ["installed-release-page-tour"])
            motion_receipt, = [s for s in steps if s["phase"] == motion_class.rsplit(".", 1)[1]]
            self.assertEqual(motion_receipt["result"]["android_animation_scales"],
                             dict.fromkeys(MOTION_SCALE_KEYS, "1.0"))
            self.assertEqual(motion_receipt["result"]["motion_scope"], "compose-controls-and-injected-back-progress")
            task_motion_receipt, = [s for s in steps if s["phase"] == task_motion_class.rsplit(".", 1)[1]]
            self.assertEqual(task_motion_receipt["result"]["android_animation_scales"],
                             dict.fromkeys(MOTION_SCALE_KEYS,"1.0"))
            self.assertEqual(task_motion_receipt["result"]["motion_scope"], "native-task-row-detail-focus-return")
            full_animation_cycle = [(k,"1.0") for k in MOTION_SCALE_KEYS] + [(k,"0") for k in reversed(MOTION_SCALE_KEYS)]
            self.assertEqual(settings_mutations, full_animation_cycle * 2)
            self.assertEqual(motion, original_motion)
            measurement, = [s for s in steps if s["phase"] == "performance-sample-coverage"]
            if insufficient:
                self.assertIn("性能采样未验证", measurement["error"])
                scroll, = [s for s in steps if s["phase"] == "DeviceScrollFrameAndMemoryTest"]
                self.assertTrue(scroll["passed"])
            else:
                self.assertEqual(len(measurement["result"]["scenarios"]), 6)
            baseline, candidate = tours
            self.assertEqual(baseline[baseline.index("--baseline-tag")+1], tag)
            self.assertEqual(baseline[baseline.index("--baseline-commit")+1], source)
            self.assertEqual(baseline[baseline.index("--expected-sha256")+1], digest)
            self.assertNotIn("--trail-candidate", baseline)
            self.assertIn("--trail-candidate", candidate)
            self.assertNotIn("--baseline-tag", candidate)
            self.assertNotIn("--baseline-commit", candidate)
            for name, methods in tool.JOURNEY_METHODS.items():
                self.assertEqual(invoked.count(name), 1)
                entry, = [s for s in steps if s["phase"] == name.rsplit(".", 1)[1]]
                self.assertEqual(entry["result"]["class"], name)
                self.assertCountEqual(entry["result"]["methods"], methods)

    def test_skips_and_bad_terminal_status_are_not_passes(self):
        name = "example.One"
        output = instrumentation([name])
        for bad in (output.replace("STATUS_CODE: 0", "STATUS_CODE: -3"),
                    output.replace("STATUS_CODE: 0", "STATUS_CODE: -4"),
                    output.replace("CODE: -1", "CODE: -10")):
            with self.assertRaises(ValueError):
                tool.parse_results(bad, [name])

    def test_restore_forces_external_stop_between_exact_instrumentation_methods(self):
        import subprocess
        with tempfile.TemporaryDirectory() as folder:
            calls = []
            def run(argv, **kwargs):
                calls.append(argv)
                if "force-stop" in argv:
                    self.assertEqual(argv[-1], "com.sy220284.dshmobile.debug")
                    return subprocess.CompletedProcess(argv, 0, "", "")
                if "pidof" in argv:
                    return subprocess.CompletedProcess(argv, 1, "", "")
                name, method = argv[argv.index("class")+1].split("#")
                phase = argv[argv.index("dsh_acceptance")+1]
                self.assertEqual(name, "com.labteto.dshmobile.local.session.SqliteCrossProcessRestoreAcceptanceAndroidTest")
                self.assertEqual(method, {"stage": "stageRestoreForExternalProcessRestart",
                                          "resume": "resumeRestoreAfterExternalProcessDeath"}[phase])
                return subprocess.CompletedProcess(argv, 0, instrumentation([name]).replace("works", method), "")
            with patch.object(tool.subprocess, "run", side_effect=run):
                tool.restart_acceptance(Path(folder))
            self.assertEqual([("stage" if "stage" in c else "resume" if "resume" in c else c[-2])
                              for c in calls], ["stage", "force-stop", "pidof", "resume"])
            self.assertEqual(len(list(Path(folder).glob("TEST-*.xml"))), 2)

    def test_restart_does_not_continue_on_wrong_case_or_live_process(self):
        import subprocess
        for fail_at, count in (("stage", 1), ("pidof", 3)):
            def run(argv, **kwargs):
                if "instrument" in argv:
                    name, method = argv[argv.index("class")+1].split("#")
                    output = instrumentation([name]).replace("works", "wrong" if fail_at == "stage" else method)
                else:
                    output = "123" if "pidof" in argv else ""
                return subprocess.CompletedProcess(argv, 0, output, "")
            with tempfile.TemporaryDirectory() as folder, patch.object(tool.subprocess, "run", side_effect=run) as adb:
                with self.assertRaises((ValueError, RuntimeError)):
                    tool.restart_acceptance(Path(folder))
                self.assertEqual(adb.call_count, count)
                self.assertTrue(any("<failure" in p.read_text() for p in Path(folder).glob("TEST-*.xml")))

    def test_storage_runner_keeps_workflow_scope_and_adds_lifecycle_cases(self):
        import io
        from contextlib import redirect_stdout
        with tempfile.TemporaryDirectory() as folder, patch.object(tool, "ROOT", Path(folder)), \
                patch.object(tool, "APK_ROOT", Path(folder)), redirect_stdout(io.StringIO()), \
                patch.object(tool, "verify_apks", return_value={}), \
                patch.object(tool, "restart_acceptance") as restart, \
                patch.object(tool.subprocess, "run") as adb:
            (Path(folder) / "SHA256SUMS").write_text("mock manifest")
            def execute(argv, **kwargs):
                import subprocess
                classes = argv[argv.index("class")+1].split(",")
                return subprocess.CompletedProcess(argv, 0, instrumentation(classes), "")
            adb.side_effect = execute
            self.assertEqual(tool.main(["--suite", "session-storage", "--classes", "example.Original"]), 0)
            restart.assert_called_once()
            args = adb.call_args.args[0]
            actual = args[args.index("class")+1].split(",")
            self.assertIn("example.Original", actual)
            for name in ("LocalPendingSessionRegistryAndroidTest", "SqliteSessionSafetyBoundariesAndroidTest",
                         "SqliteHistoricalWorkArchiveAndroidTest", "SqliteLegacyZipConversionAndroidTest",
                         "SqliteSessionEventDatabaseAndroidTest", "SqliteSessionReplayPagingAndroidTest"):
                self.assertIn("com.labteto.dshmobile.local.session." + name, actual)
            self.assertNotIn(tool.RESTORE, actual)


if __name__ == "__main__":
    unittest.main()
