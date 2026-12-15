#!/usr/bin/env python3
"""Package current Android V6 source of truth and validate actual editable icon inventory.

Usage: python docs/design/v6/sync-design-package.py \
  --source docs/design/v6 --output /tmp/shenyan-v6.3-design.zip

This utility packages only tracked-design deliverables, not APKs, old previews, or fonts.
The resulting ZIP is a reproducible design hand-off, NOT device/Figma acceptance.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import zipfile
from pathlib import Path
from xml.etree import ElementTree

# Check the editable master; never silently prune a stale export.
SVG_NS = "{http://www.w3.org/2000/svg}"
RETIRED = {"Projects", "RunCenter", "Gallery", "Diary"}


def active_entry_icon_sheet(raw: bytes) -> bytes:
    root = ElementTree.fromstring(raw)
    tiles = root.findall(f"{SVG_NS}g")
    labels = [node.text for node in root.iter(f"{SVG_NS}text")
              if node.text and re.fullmatch(r"[A-Za-z][A-Za-z0-9]+", node.text)]
    if not len(tiles) == len(labels) == len(set(labels)) == 22 or RETIRED.intersection(labels):
        raise ValueError("The active icon sheet contains missing, duplicate or retired labels")
    return raw


parser = argparse.ArgumentParser(description="Package current V6 mobile design and semantic sources")
parser.add_argument("--source", type=Path, required=True, help="Repository docs/design/v6 directory")
parser.add_argument("--output", type=Path, required=True, help="Destination ZIP archive")
args = parser.parse_args()
source, output = args.source.resolve(), args.output.resolve()
if source.name == "mobile" and (source.parent / "current-ui.json").is_file():
    source = source.parent
required = (
    "mobile/app.html", "mobile/index.html", "mobile/v6.css", "mobile/v6.js", "build-standalone.py", "current-ui.json",
    "icon-gallery.html", "paper-ink-icon-catalog.json", "audit-all-icons.py", "V6.3-ICON-SYSTEM.zh-CN.md", "V6-CURRENT-IMPLEMENTATION.zh-CN.md",
    "README.zh-CN.md", "STATUS.zh-CN.md", "SY-ENTRY-ICONS.zh-CN.md",
    "sy-entry-icons.svg", "file-icons.json", "assets/file-icons-preview.svg",
)
if any(not (source / name).is_file() for name in required):
    parser.error("Expected current checked-in docs/design/v6 with V6 spec, manifest and editable sources")
manifest = json.loads((source / "current-ui.json").read_text(encoding="utf-8"))
routes = [item["id"] for item in manifest["routes"]]
html = (source / "mobile/app.html").read_text(encoding="utf-8")
match = re.search(r"const\s+V6_ROUTES\s*=\s*(\[[^\]]+\])", html)
if not match or json.loads(match.group(1)) != routes:
    parser.error("V6 prototype routes differ from current-ui.json")
if routes != ["HOME", "WORKSPACE", "TASKS", "TOOLS", "SETTINGS"]:
    parser.error("V6 route inventory changed; audit and update package contract before exporting")
if any(s in html for s in ("PERSONA_GALLERY", "DIARY", "renderGallery", "renderDiary", "S03Board", "S02v2Work", "mobile-screen-tabs", "38 场景")):
    parser.error("Obsolete design screens/controls re-entered current prototype")


# The menu is a disclosure control, not a sixth product route.
for key, entries, expected in (
    ("DRAWER_SHORTCUTS", manifest["visibleDrawerShortcuts"], ["HOME", "WORKSPACE", "TASKS"]),
    ("MANAGEMENT_ROUTES", manifest["managementMenu"]["routes"], ["TOOLS", "SETTINGS"]),
):
    declaration = re.search(rf"const\s+{key}\s*=\s*\[([^\]]*)\]", html)
    if not declaration or re.findall(r"'([A-Z_]+)'", declaration.group(1)) != entries or entries != expected:
        parser.error(f"Drawer navigation mismatch: {key}")
if (manifest["managementMenu"]["label"] != "管理" or
        manifest["managementMenu"].get("phonePresentation") != "inline" or
        'data-action="management-toggle"' not in html or 'aria-expanded="${state.managementOpen}"' not in html or
        '${links}${management}' not in html or "sheet:management" in html):
    parser.error("Phone management must expand inside the drawer, after the three shortcuts")

# Only the four home groups are direct navigation. The update action is not a destination.
groups = manifest["settingsHome"]["groups"]
if [group["label"] for group in groups] != ["模型与账户", "数据与记忆", "外观与体验", "系统与维护"]:
    parser.error("Settings group titles or order changed")
settings_groups = [[group["label"], [row["id"] for row in group["items"]]] for group in groups]
if [ids for _, ids in settings_groups] != [
    ["MODELS", "ACCOUNT", "MODEL_PERFORMANCE", "MODEL_USAGE"], ["SESSION_STORAGE", "MEMORY"],
    ["APPEARANCE", "NOTIFICATIONS"], ["PERMISSIONS", "ADVANCED"],
]:
    parser.error("Settings page belongs to the wrong group")
decl = re.search(r"const ROOT_SETTINGS_GROUPS=(.+);", html)
if not decl or json.loads(decl.group(1)) != settings_groups:
    parser.error("Settings groups differ between standalone and current-ui.json")
settings_table = re.search(r"const SETTINGS=\{([^}]+)\};", html)
if not settings_table:
    parser.error("Missing settings destination labels")
labels = dict(re.findall(r"([A-Z_]+):'([^']+)'", settings_table.group(1)))
if set(labels) != set(manifest["settingsDestinations"]):
    parser.error("Preview destinations do not match the native settings manifest")
for group in groups:
    for row in group["items"]:
        if labels.get(row["id"]) != row["label"]:
            parser.error(f"Settings label mismatch: {row['id']}")
if groups[-1].get("actions") != ["检查更新"] or "sheet:update" not in html:
    parser.error("Check for updates must remain an action")
if "tool:approval" not in html or "list('自动审批'," in html or "state.settingsReturnToTools=true" not in html:
    parser.error("Capability approval must link to the settings policy editor")

task_sections = next(route["sections"] for route in manifest["routes"] if route["id"] == "TASKS")
task_tabs = [[item["id"], item["label"]] for item in task_sections]
decl = re.search(r"const TASK_SECTIONS=(.+);", html)
if task_tabs != [["PENDING", "待处理"], ["RUNNING", "运行中"], ["SCHEDULED", "定时"], ["HISTORY", "历史"]] or not decl or json.loads(decl.group(1)) != task_tabs:
    parser.error("Task board must keep all four in-page destinations in order")
for term in ("查看待确认操作", "停止本次", "暂停后续", "本次会话的工作记录", "立即运行一次", "确认运行一次"):
    if term not in html:
        parser.error(f"Missing task board projection: {term}")

composer = manifest["composer"]
if any(value not in html for value in (
    composer["ordinary"], composer["once"], composer["options"], composer["team"],
    composer["teamHint"], composer["pendingStop"], 'data-action="sheet:executionOptions"',
)):
    parser.error("Missing one-shot execution, team, or pending stop action")
if 'data-action="team"' in html or re.search(r"\b(?:session|s)\.team\b", html):
    parser.error("Persistent team toggle would change the meaning of ordinary send")

catalog = json.loads((source / "paper-ink-icon-catalog.json").read_text(encoding="utf-8"))
route_labels = {item["id"]: item["label"] for item in manifest["routes"]}
for route, glyph in (("WORKSPACE", "WorkspaceFiles"), ("TASKS", "Tasks"), ("TOOLS", "Tools"), ("SETTINGS", "Settings")):
    asset = ElementTree.parse(source / "assets/icons" / f"{glyph}.svg").getroot()
    if not route_labels[route] == catalog["labels"][glyph] == asset.get("aria-label"):
        parser.error(f"Navigation and icon labels differ for {route}")

# Review the actual generated icon assets, not the advertised count in a Markdown file.
entry_svg = source / "sy-entry-icons.svg"
root = ElementTree.parse(entry_svg).getroot()
ns = "{http://www.w3.org/2000/svg}"
icon_labels = [node.text for node in root.iter(ns + "text") if node.text and re.fullmatch(r"[A-Za-z][A-Za-z0-9]+", node.text)]
expected_icons = int(manifest["iconInventory"]["activeCount"])
retired_names = set(manifest["iconInventory"]["retired"])
if retired_names != RETIRED or expected_icons != 22:
    parser.error("Audit and update the icon inventory before exporting")
if len(icon_labels) != expected_icons or len(set(icon_labels)) != expected_icons:
    parser.error("Active SVG sprite must contain exactly 22 distinct named entry glyphs")
if retired_names.intersection(icon_labels):
    parser.error("Retired entry icons re-entered current V6 SVG sheet")
asset_match = re.search(r'window\.V6_ASSET_DATA\s*=\s*(\{.*?\})\s*;', html, re.S)
if not asset_match:
    parser.error("V6 standalone HTML missing embedded offline icon sources")
icons = json.loads(asset_match.group(1))
if set(icon_labels) != set(icons):
    parser.error("Standalone HTML and editable SVG sheet have different active icon sets")
if 'data-v6-authoritative="compose-' not in html:
    parser.error("Offline design lost Compose source marker")

allowed_files = [source / name for name in required]
allowed_files += sorted(p for p in (source / "assets").rglob("*") if p.is_file() and "portraits" not in p.relative_to(source).parts)
allowed_files = sorted(set(allowed_files), key=lambda p: p.relative_to(source).as_posix())
if any(not p.is_relative_to(source) for p in allowed_files):
    parser.error("Packaging path escapes design root")
for item in allowed_files:
    name = item.relative_to(source).as_posix()
    if item.is_symlink():
        parser.error("Symlinks are forbidden: " + name)
    if re.search(r"(?:^|/)(?:compose-v[2-5]|history-v\d|_preview-v|references|supplements)(?:/|$)", name, re.I):
        parser.error("Old edition design artifact is forbidden: " + name)
    if item.suffix.lower() in {".apk", ".ttf", ".otf", ".zip"}:
        parser.error("Binary or nested archive is forbidden: " + name)
    if item.suffix.lower() in {".svg", ".xml"}:
        ElementTree.parse(item)

payload = {p.relative_to(source).as_posix(): p.read_bytes() for p in allowed_files}
# Reject stale editable assets rather than altering an inconsistent export.
payload["sy-entry-icons.svg"] = active_entry_icon_sheet(payload["sy-entry-icons.svg"])
rows = [hashlib.sha256(data).hexdigest() + "  " + name for name, data in payload.items()]
output.parent.mkdir(parents=True, exist_ok=True)
with zipfile.ZipFile(output, "w", zipfile.ZIP_DEFLATED, compresslevel=8) as z:
    for name, data in payload.items():
        z.writestr(name, data)
    z.writestr("MANIFEST.sha256", "\n".join(rows) + "\n")
with zipfile.ZipFile(output) as z:
    if z.testzip() is not None:
        raise SystemExit("ZIP CRC validation failed")
    for line in z.read("MANIFEST.sha256").decode("utf-8").splitlines():
        sha, filename = line.split("  ", 1)
        if hashlib.sha256(z.read(filename)).hexdigest() != sha:
            raise SystemExit("ZIP manifest checksum mismatch: " + filename)
print(json.dumps({
    "archive": str(output), "files": len(payload)+1, "activeEntryIcons": expected_icons,
    "bytes": output.stat().st_size, "routes": routes,
    "sourceOfTruth": manifest["sourceOfTruth"], "designVersion": manifest["designVersion"],
    "warning": "HTML preview and ZIP are not Android device/Figma verification",
}, ensure_ascii=False))
