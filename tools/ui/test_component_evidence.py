"""Synthetic Android instrumentation logs; no device or CI screenshots are generated."""
import hashlib
from pathlib import Path
import tempfile
import unittest

from component_evidence import check_frames, expected_frames
from test_device_video import PageEvidenceTest as _Fixture

PNG = _Fixture.png()
del _Fixture
DIGEST = hashlib.sha256(PNG).hexdigest()
NAME = "com.labteto.dshmobile.ui.audit.MainPagesAuditTourTest"
METHOD = "allMainRoutesKeepTheirRealNavigationAndNativeAppearance"


def reported(name="main-skills.png", method=METHOD, digest=DIGEST):
    start = f"INSTRUMENTATION_STATUS: class={NAME}\nINSTRUMENTATION_STATUS: test={method}\n"
    return (start + "INSTRUMENTATION_STATUS_CODE: 1\n"
            f"INSTRUMENTATION_STATUS: ui_frame={name} {digest}\nINSTRUMENTATION_STATUS_CODE: 2\n"
            + start + "INSTRUMENTATION_STATUS_CODE: 0\n")


class ComponentEvidenceTest(unittest.TestCase):
    def test_current_test_and_transferred_png_must_agree(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            required = {"main-skills.png": (NAME, METHOD)}
            with self.assertRaises((ValueError, FileNotFoundError)):
                check_frames(root, {NAME: reported()}, required)
            (root/"main-skills.png").write_bytes(PNG)
            result = check_frames(root, {NAME: reported()}, required)
            self.assertEqual(result["main-skills.png"], {"class": NAME, "method": METHOD, "sha256": DIGEST})
            # A matching old file, duplicate capture, wrong method, wrong phase, changed
            # bytes or a failed test must never satisfy this head's coverage receipt.
            for output in ({}, {NAME: ""}, {NAME: reported(method="another")},
                           {NAME: reported(digest="0"*64)}, {"another": reported()},
                           {NAME: reported() + reported()}, {NAME: reported(name="main-connectors.png")},
                           {NAME: reported().replace("STATUS_CODE: 0", "STATUS_CODE: -2")},
                           {NAME: reported().replace("STATUS_CODE: 2", "STATUS_CODE: 1")},
                           {NAME: reported().replace("STATUS_CODE: 1", "STATUS_CODE: 2")}):
                with self.subTest(output=output), self.assertRaises(ValueError):
                    check_frames(root, output, required)
            for broken in (b"", PNG[:-2], b"not a screenshot"):
                (root/"main-skills.png").write_bytes(broken)
                raw = reported(digest=hashlib.sha256(broken).hexdigest())
                with self.assertRaises((ValueError, RuntimeError)):
                    check_frames(root, {NAME: raw}, required)

    def test_original_parameterized_scenes_keep_decimal_pixel_names(self):
        settings = "com.labteto.dshmobile.ui.audit.SettingsPageAuditTest"
        content = "com.labteto.dshmobile.ui.audit.ContentPagesAuditTest"
        cases = {
            settings: ("render[ROOT-MATTE_BLACK-2-320dp]", "render[MODELS-LIGHT-1-390dp]"),
            content: ("content[task-content-SYSTEM-2-320dp]",),
        }
        required = expected_frames(cases)
        self.assertEqual(required["settings-ROOT-MATTE_BLACK-2.0-320.png"], (settings, cases[settings][0]))
        self.assertEqual(required["settings-MODELS-LIGHT-1.0-390.png"], (settings, cases[settings][1]))
        self.assertEqual(required["sample-task-content-SYSTEM-2.0-320.png"], (content, cases[content][0]))
        for item in ("main-skills.png", "main-connectors.png", "main-tools-discover.png", "main-workspace.png"):
            self.assertEqual(required[item], (NAME, METHOD))
