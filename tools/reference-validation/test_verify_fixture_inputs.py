"""Local inventory and fail-closed evidence checks. No upstream execution."""
from contextlib import redirect_stdout
from io import StringIO
import json
from pathlib import Path
import shutil
import tempfile
import unittest

import verify_fixture_inputs as check


class FixtureInputsTest(unittest.TestCase):
    def output(self, *args):
        buffer = StringIO()
        with redirect_stdout(buffer):
            code = check.main(list(args))
        return code, json.loads(buffer.getvalue())

    def test_repository_snapshot_is_not_origin_evidence(self):
        code, result = self.output("--inventory-only")
        self.assertEqual((code, result["scope"], result["status"]), (0, "repository", "matched"))
        self.assertEqual((result["vectors"], result["outputs"]), (22, 23))
        self.assertEqual(result["upstream_rebuild"], "unverified")
        code, result = self.output()
        self.assertEqual((code, result["scope"], result["status"]), (2, "rebuild", "unverified"))

    def test_inputs_and_both_output_trees_are_exact(self):
        inventory = check.read_json(check.INVENTORY)
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            for path in [*inventory["inputs"], *inventory["outputs"], check.CASES]:
                target = root / path
                target.parent.mkdir(exist_ok=True, parents=True)
                shutil.copyfile(check.ROOT / path, target)
            check.verify_inventory(root, inventory)
            for name in (check.LOCK, check.CASES, "tools/reference-validation/official-runner.ts",
                         "tools/reference-validation/official-advanced-runner.ts",
                         check.RES + "/vectors/emoji-text.json", check.RES + "/official/plain-text.json",
                         check.RES + "/official-semantic/advanced.json"):
                with self.subTest(name=name):
                    target = root / name
                    original = target.read_bytes()
                    target.write_bytes(b"{}")
                    with self.assertRaises(ValueError):
                        check.verify_inventory(root, inventory)
                    target.write_bytes(original)
            for batch in ("vectors", "official", "official-semantic"):
                folder = root / check.RES / batch
                extra = folder / "unexpected.json"
                extra.write_text("{}")
                with self.assertRaises(ValueError):
                    check.verify_inventory(root, inventory)
                extra.unlink()
                target = next(folder.glob("*.json"))
                original = target.read_bytes()
                target.unlink()
                with self.assertRaises(ValueError):
                    check.verify_inventory(root, inventory)
                target.write_bytes(original)

    def test_local_copy_or_unpinned_receipt_never_supplies_independent_evidence(self):
        code, _ = self.output("--rebuild", str(check.ROOT), "--trusted-receipt-sha256", "0"*64)
        self.assertEqual(code, 1)
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            shutil.copyfile(check.INVENTORY, root / "receipt.json")
            self.assertEqual(self.output("--rebuild", directory)[0], 2)
            self.assertEqual(self.output("--rebuild", directory, "--trusted-receipt-sha256", "f"*64)[0], 1)
            digest = check.digest(root / "receipt.json")
            self.assertEqual(self.output("--rebuild", directory, "--trusted-receipt-sha256", digest)[0], 1)

    def test_rebuild_comparison_rejects_a_different_revision_or_extra_output(self):
        # Negative test only. A synthetic record can never establish real upstream origin.
        inventory = check.read_json(check.INVENTORY)
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            receipt = root / "receipt.json"
            for name in inventory["outputs"]:
                target = root / name
                target.parent.mkdir(exist_ok=True, parents=True)
                shutil.copyfile(check.ROOT / name, target)
            lock = check.read_json(check.ROOT / check.LOCK)
            evidence = dict(kind="upstream-rebuild-v1", run_id="synthetic", repository=lock["repository"],
                            commit="0"*40, inputs=inventory["inputs"], outputs=inventory["outputs"])
            def rejected(reason):
                receipt.write_text(json.dumps(evidence))
                with self.assertRaisesRegex(ValueError, reason):
                    check.verify_rebuild(root, check.digest(receipt), inventory, lock)
            rejected("锁定提交")
            evidence["commit"] = lock["commit"]
            evidence["inputs"] = {**inventory["inputs"], "extra": None}
            rejected("重建输入")
            evidence["inputs"] = inventory["inputs"]
            (root / check.RES / "official-semantic/extra.json").write_text("{}")
            rejected("实际产物")

    def test_projection_check_rejects_different_fields_and_type(self):
        with tempfile.TemporaryDirectory() as directory:
            sample = Path(directory) / "native.json"
            golden = check.read_json(check.ROOT / check.RES / "official-semantic/advanced.json")["projection"]
            for data in ({}, {**golden, "stateVersion": False}, {**golden, "value": 3}):
                sample.write_text(json.dumps({"projection": data}))
                self.assertEqual(self.output("--inventory-only", "--native-projection", str(sample))[0], 1)


if __name__ == "__main__":
    unittest.main()
