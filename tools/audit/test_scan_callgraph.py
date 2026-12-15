"""Exercise the tracked Kotlin callgraph, not just its symbol table."""
import json
from pathlib import Path
import subprocess
import sys
import unittest

ROOT = Path(__file__).resolve().parents[2]


class CallgraphTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        subprocess.run([sys.executable, "tools/audit/scan-callgraph.py"], cwd=ROOT, check=True)
        data = json.loads((ROOT / "build/callgraph-audit/callgraph.json").read_text(encoding="utf-8"))
        cls.files = {row["path"]: row for row in data["files"]}

    def test_type_alias_does_not_shadow_same_package_constructor(self):
        local = "app/src/main/java/com/labteto/dshmobile/local/"
        caller = self.files["app/src/test/java/com/labteto/dshmobile/local/context/ContextOwnershipContractTest.kt"]
        self.assertIn(local + "model/LocalPromptPressureType.kt", caller["import_edges"])
        self.assertIn(local + "context/LocalPromptPressure.kt", caller["call_edges"])
        self.assertNotIn(local + "model/LocalPromptPressureType.kt", caller["call_edges"])

    def test_aliased_policy_calls_still_reach_the_feature(self):
        local = "app/src/main/java/com/labteto/dshmobile/local/"
        caller = self.files[local + "presentation/LocalChatUiPolicies.kt"]
        src = (ROOT / caller["path"]).read_text(encoding="utf-8")
        for alias in ("featureChatMessageHasAttachmentContext", "featureEditableChatUserText"):
            self.assertIn(" as " + alias, src)
            self.assertRegex(src, r"\b" + alias + r"\s*\(")
        self.assertIn(local + "chat/LocalChatBranching.kt", caller["call_edges"])

    def test_trailing_lambda_retains_the_network_policy_call(self):
        di = "app/src/main/java/com/labteto/dshmobile/di/"
        module = di + "AppModule.kt"
        self.assertRegex((ROOT / module).read_text(encoding="utf-8"), r"\.enforceManagedNetworkDestinations\s*\{")
        self.assertIn(di + "ManagedNetworkPolicyInterceptors.kt", self.files[module]["call_edges"])


if __name__ == "__main__":
    unittest.main()
