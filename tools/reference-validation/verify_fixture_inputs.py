#!/usr/bin/env python3
"""Check the 777 fixture inventory or a previously authorized independent rebuild.

Offline, read-only. No upstream dependencies, checkout or generator execution.
--inventory-only checks the repository snapshot, NOT official origin.
To compare locally, run :reference-validation:test and :reference-validation:runAdvancedConformance
with -PadvancedOutput=<absolute path> in the provisioned offline build, then use
--inventory-only --native-projection <that path>. This is native compatibility only.
The default gate needs --rebuild DIR with the two regenerated repository-relative
output trees plus receipt.json. Supply --trusted-receipt-sha256 from an independent
trusted build record, never calculated from the received directory itself.
The receipt must bind kind=upstream-rebuild-v1, a non-empty run_id, repository,
commit, and inputs/outputs SHA-256 maps (same paths as fixture-inventory.json).
A digest comparison does not authenticate the caller's chosen trust anchor.
Exit codes: 0 requested scope matched; 1 mismatch; 2 missing independent evidence.
"""
import argparse
import hashlib
import json
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[2]
INVENTORY = Path(__file__).with_name("fixture-inventory.json")
RES = "reference-validation/src/test/resources"
CASES = "reference-validation/src/test/kotlin/com/labteto/dshmobile/reference/ReferenceConformanceTest.kt"
LOCK = "upstream/deepseek-harness.lock.json"
FIXED = (LOCK, "tools/reference-validation/official-runner.ts",
         "tools/reference-validation/official-advanced-runner.ts",
         "tools/reference-validation/refresh-official-fixtures.sh")


def digest(path):
    if path.is_symlink() or not path.is_file():
        raise ValueError(f"缺少普通文件：{path}")
    return hashlib.sha256(path.read_bytes()).hexdigest()


def read_json(path):
    def unique(pairs):
        result = dict(pairs)
        if len(result) != len(pairs):
            raise ValueError(f"JSON 重复字段：{path}")
        return result
    return json.loads(path.read_text(encoding="utf-8"), object_pairs_hook=unique)


def files(root, folder):
    directory = root / RES / folder
    if not directory.is_dir() or directory.is_symlink() or not directory.resolve().is_relative_to(root.resolve()):
        raise ValueError(f"缺少独立的结果目录：{folder}")
    # The official generator writes only direct regular files. Include untracked
    # extras as well as deletions; a git diff alone cannot detect all of these.
    return {str(p.relative_to(root)): digest(p) for p in directory.iterdir()}


def compare(label, actual, expected):
    if not isinstance(actual, dict) or not isinstance(expected, dict):
        raise ValueError(label + " 必须是逐文件的摘要清单")
    different = [key for key in sorted(set(actual) | set(expected))
                 if key not in actual or key not in expected or actual[key] != expected[key]]
    if different:
        raise ValueError(label + " 不一致：" + ", ".join(different))


def output_digests(root):
    return {**files(root, "official"), **files(root, "official-semantic")}


def verify_inventory(root, inventory):
    if (inventory["kind"] != "repository-inventory-only"
            or inventory["snapshot"] != "313dd19e0def68c7128e7575e26a842c493d96c5"):
        raise ValueError("仓库快照身份不符")
    inputs = {p: digest(root / p) for p in FIXED}
    vectors = files(root, "vectors")
    compare("输入", {**inputs, **vectors}, inventory["inputs"])
    outputs = output_digests(root)
    compare("金样", outputs, inventory["outputs"])
    cases = re.search(r"val\s+CASES\s*=\s*listOf\((.*?)\)", (root / CASES).read_text(), re.S)
    names = re.findall(r'"([\w-]+)"', cases.group(1)) if cases else []
    if (len(names) != 22 or len(set(names)) != len(names)
            or set(vectors) != {f"{RES}/vectors/{name}.json" for name in names}
            or set(outputs) != ({f"{RES}/official/{name}.json" for name in names}
                                | {f"{RES}/official-semantic/advanced.json"})):
        raise ValueError("JVM 样本清单与输入或结果不对应")
    for path in vectors:
        if read_json(root / path)["id"] != Path(path).stem:
            raise ValueError(f"向量身份不符：{path}")


def verify_rebuild(directory, trusted, inventory, lock):
    if directory.resolve().is_relative_to(ROOT):
        raise ValueError("独立重建结果不可来自当前仓库")
    receipt = directory / "receipt.json"
    if digest(receipt) != trusted:
        raise ValueError("独立重建回执摘要不符")
    evidence = read_json(receipt)
    if (evidence.get("kind") != "upstream-rebuild-v1" or not isinstance(evidence.get("run_id"), str)
            or not evidence["run_id"].strip() or evidence.get("repository") != lock["repository"]
            or evidence.get("commit") != lock["commit"]):
        raise ValueError("独立重建来源、锁定提交或运行编号不符")
    compare("独立重建输入", evidence["inputs"], inventory["inputs"])
    outputs = output_digests(directory)
    compare("重建回执与实际产物", outputs, evidence["outputs"])
    compare("独立重建产物与仓库金样", outputs, inventory["outputs"])
    return evidence["run_id"]


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--inventory-only", action="store_true")
    parser.add_argument("--native-projection", type=Path, help="AdvancedConformanceMain output, not origin evidence")
    parser.add_argument("--rebuild", type=Path)
    parser.add_argument("--trusted-receipt-sha256")
    args = parser.parse_args(argv)
    if args.inventory_only and (args.rebuild or args.trusted_receipt_sha256):
        parser.error("仓内检查不能同时指定独立重建")
    result = {"scope": "repository" if args.inventory_only else "rebuild", "upstream_rebuild": "unverified"}
    try:
        inventory = read_json(INVENTORY)
        verify_inventory(ROOT, inventory)
        lock = read_json(ROOT / LOCK)
        result.update(snapshot=inventory["snapshot"], commit=lock["commit"], vectors=22, outputs=23)
        if args.native_projection:
            native = read_json(args.native_projection)["projection"]
            golden = read_json(ROOT / RES / "official-semantic/advanced.json")["projection"]
            if json.dumps(native, sort_keys=True) != json.dumps(golden, sort_keys=True):
                raise ValueError("本机高级投影与仓内金样不一致")
            result["native_projection"] = "matched"
        if not args.inventory_only:
            if not args.rebuild or not args.trusted_receipt_sha256:
                result.update(status="unverified", reason="缺少独立重建目录或可信回执摘要；仓内哈希不证明官方来源")
                print(json.dumps(result, ensure_ascii=False))
                return 2
            run_id = verify_rebuild(args.rebuild, args.trusted_receipt_sha256, inventory, lock)
            result.update(run_id=run_id, upstream_rebuild="matched-caller-pinned-record")
        result["status"] = "matched"
        return_code = 0
    except (OSError, ValueError, KeyError, TypeError, AttributeError) as exc:
        result.update(status="mismatch", reason=str(exc))
        return_code = 1
    print(json.dumps(result, ensure_ascii=False))
    return return_code


if __name__ == "__main__":
    sys.exit(main())
