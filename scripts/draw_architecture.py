"""Generate and verify a source-owned tree of the actual CloudTea repository."""

from __future__ import annotations

import argparse
from collections import defaultdict
from html import escape
import json
from pathlib import Path
import subprocess
import sys
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parents[1]
INVENTORY = ROOT / "docs/diagrams/architecture-inventory.json"
OUTPUT = ROOT / "docs/diagrams/cloudtea-architecture.svg"
WIDTH = 1900
ROW = 82
TOP = 214
BOTTOM = 72


def tracked_files() -> list[str]:
    raw = subprocess.check_output(["git", "ls-files", "-z"], cwd=ROOT)
    return sorted(filter(None, raw.decode("utf-8").split("\0")))


def read_inventory() -> tuple[list[dict], dict[str, list[str]]]:
    data = json.loads(INVENTORY.read_text(encoding="utf-8"))
    sections = data["sections"]
    files = tracked_files()
    owners: dict[str, list[str]] = defaultdict(list)
    resolved: dict[str, list[str]] = {}
    remaining_owners: dict[str, str] = {}
    if data.get("schemaVersion") != 1:
        raise ValueError("Unsupported inventory schema")
    for section_no, section in enumerate(sections, 1):
        if section["id"] != str(section_no):
            raise ValueError(f"Section numbering mismatch: {section['id']}")
        if not section["modules"]:
            raise ValueError(f"Empty section: {section['id']}")
        for module_no, module in enumerate(section["modules"], 1):
            expected = f"{section_no}.{module_no}"
            if module["id"] != expected or not module["leaves"]:
                raise ValueError(f"Module numbering/contents mismatch: {expected}")
            for leaf_no, leaf in enumerate(module["leaves"], 1):
                expected = f"{section_no}.{module_no}.{leaf_no}"
                if leaf["id"] != expected or not leaf["label"] or not leaf["tech"]:
                    raise ValueError(f"Leaf numbering/contents mismatch: {expected}")
                if not leaf["sources"]:
                    raise ValueError(f"No sources: {expected}")
                matching: list[str] = []
                for source in leaf["sources"]:
                    path = ROOT / source
                    if not path.exists():
                        raise ValueError(f"Missing source for {expected}: {source}")
                    matches = [name for name in files if name.startswith(source)] if source.endswith("/") else [name for name in files if name == source]
                    if not matches:
                        raise ValueError(f"No tracked files for {expected}: {source}")
                    matching.extend(matches)
                resolved[expected] = sorted(matching)
                for name in matching:
                    owners[name].append(expected)
                for prefix in leaf.get("remainingSources", []):
                    if not prefix.endswith("/") or not (ROOT / prefix).is_dir() or prefix in remaining_owners:
                        raise ValueError(f"Invalid or duplicate remaining-source prefix: {prefix}")
                    remaining_owners[prefix] = expected
    # Explicit leaves retain ownership; reviewed package fallbacks accept new files
    # in those same modules without silently swallowing unknown top-level modules.
    for name in sorted(set(files) - set(owners)):
        matches = sorted((prefix for prefix in remaining_owners if name.startswith(prefix)), key=len, reverse=True)
        if matches:
            owner = remaining_owners[matches[0]]
            owners[name].append(owner)
            resolved[owner].append(name)
    resolved = {key: sorted(value) for key, value in resolved.items()}
    missing = sorted(set(files) - set(owners))
    duplicate = {name: ids for name, ids in owners.items() if len(ids) != 1}
    if missing or duplicate:
        raise ValueError(f"Inventory ownership error; unowned={missing}; duplicate={duplicate}")
    return sections, resolved


def render(sections: list[dict], resolved: dict[str, list[str]]) -> str:
    count = sum(len(module["leaves"]) for section in sections for module in section["modules"])
    height = TOP + ROW * count + BOTTOM
    lines = [f'<svg xmlns="http://www.w3.org/2000/svg" width="{WIDTH}" height="{height}" viewBox="0 0 {WIDTH} {height}" role="img" aria-labelledby="title description">',
             '<title id="title">CloudTea V2 真实代码结构树</title>',
             '<desc id="description">按仓库目录、模块、源文件路径展开的结构树，叶节点列出技术选型和代码位置；全部已跟踪文件恰好归属一个叶节点。</desc>',
             '<style>text{font-family:"Microsoft YaHei","PingFang SC","Noto Sans CJK SC",sans-serif}.branch{fill:none;stroke:#83a095;stroke-width:2.3;stroke-linecap:round;stroke-linejoin:round}.muted{fill:#52675e}</style>',
             f'<rect width="{WIDTH}" height="{height}" fill="#f5f6f0"/>']

    def rect(x: int, y: int, w: int, h: int, fill: str, stroke: str = "none", radius: int = 12) -> None:
        lines.append(f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{radius}" fill="{fill}" stroke="{stroke}"/>')

    def text(x: int, y: int, value: str, size: int, color: str = "#193f36", weight: int = 400) -> None:
        lines.append(f'<text x="{x}" y="{y}" font-size="{size}" fill="{color}" font-weight="{weight}">{escape(value)}</text>')

    def edge(x1: int, y1: int, x2: int, y2: int) -> None:
        middle = (x1 + x2) // 2
        lines.append(f'<path class="branch" d="M{x1} {y1} H{middle} V{y2} H{x2}"/>')

    text(54, 55, "CLOUDTEA V2 / 源码结构", 18, "#60746c", 700)
    text(54, 112, "真实项目架构树", 38, weight=700)
    text(54, 151, "仓库 → 实际目录/模块 → 实现叶节点；每片叶子标注技术与可定位的代码路径", 18, "#52675e")
    text(54, 183, f"{len(sections)} 个仓库分区 · {sum(len(s['modules']) for s in sections)} 个模块 · {count} 个实现叶节点", 17, "#52675e")

    row = 0
    section_positions: list[tuple[int, dict]] = []
    module_positions: list[tuple[int, dict]] = []
    leaf_positions: list[tuple[int, dict]] = []
    for section in sections:
        section_start = row
        for module in section["modules"]:
            module_start = row
            for leaf in module["leaves"]:
                leaf_positions.append((TOP + row * ROW, leaf))
                row += 1
            module_positions.append((TOP + (module_start + row - 1) * ROW // 2 + 34, module))
        section_positions.append((TOP + (section_start + row - 1) * ROW // 2 + 34, section))

    root_y = (section_positions[0][0] + section_positions[-1][0]) // 2
    rect(40, root_y - 41, 190, 82, "#193f36")
    text(62, root_y - 4, "CloudTea V2", 20, "#ffffff", 700)
    text(62, root_y + 23, "代码仓库", 15, "#dcf0e5")

    for y, section in section_positions:
        edge(230, root_y, 268, y)
        rect(268, y - 36, 282, 72, "#dceae2", "#c5d9ce")
        text(282, y - 5, section["id"] + "  " + section["label"], 16, weight=700)
        text(282, y + 20, f"{len(section['modules'])} 个模块", 13, "#52675e")

    section_by_module = {m["id"]: s["id"] for s in sections for m in s["modules"]}
    section_y = {s["id"]: y for y, s in section_positions}
    for y, module in module_positions:
        edge(550, section_y[section_by_module[module["id"]]], 598, y)
        rect(598, y - 32, 290, 64, "#e9eee9", "#d5dfd5")
        text(613, y - 5, module["id"] + "  " + module["label"], 16, weight=700)
        text(613, y + 19, f"{len(module['leaves'])} 个实现叶节点", 13, "#52675e")

    module_y = {m["id"]: y for y, m in module_positions}
    for y, leaf in leaf_positions:
        edge(888, module_y[leaf["id"].rsplit(".", 1)[0]], 916, y + 34)
        lines.append('<g>')
        paths = resolved[leaf["id"]]
        title = "\n".join(paths)
        lines.append(f'<title>{escape(leaf["id"] + " " + leaf["label"] + "\n" + title)}</title>')
        rect(916, y, 942, 68, "#ffffff", "#d8e3da")
        text(931, y + 22, leaf["id"] + "  " + leaf["label"], 16, weight=700)
        text(931, y + 43, "技术：" + leaf["tech"], 13, "#2c6854")
        source = leaf["sources"][0]
        suffix = f"  等 {len(paths)} 个文件" if len(paths) > 1 else ""
        text(931, y + 61, "位置：" + source + suffix, 12, "#52675e")
        lines.append('</g>')

    text(54, height - 29, "来源：docs/diagrams/architecture-inventory.json  ·  路径完整清单见叶节点悬浮提示及 JSON 文件", 15, "#52675e")
    lines.append("</svg>")
    result = "\n".join(lines) + "\n"
    ElementTree.fromstring(result)
    return result


def architecture(check: bool = False) -> None:
    sections, resolved = read_inventory()
    expected = render(sections, resolved)
    if check:
        if not OUTPUT.exists() or OUTPUT.read_text(encoding="utf-8") != expected:
            raise ValueError("Architecture SVG is out of date; run python scripts/draw-diagrams.py")
        print(f"Architecture inventory verified: {len(tracked_files())} tracked files, {len(resolved)} leaves")
    else:
        OUTPUT.write_text(expected, encoding="utf-8")
        print(f"Generated {OUTPUT.relative_to(ROOT)} from {len(resolved)} source-owned leaves")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="check ownership and SVG reproducibility")
    args = parser.parse_args()
    try:
        architecture(args.check)
    except (ValueError, subprocess.CalledProcessError) as exc:
        print(exc, file=sys.stderr)
        raise SystemExit(1) from exc
