#!/usr/bin/env python3
"""Read-only inventory of installed skills.

Reads skill directories only; writes only explicitly given output paths.
No network, no workspace-wide scan. Usage is reported as unknown because
this script has no call-record source.
"""
import argparse
import json
import re
import sys
from pathlib import Path

DEFAULT_DIRS = ["./skills", "~/skills"]
EXEC_SUFFIXES = {".py", ".js", ".mjs", ".cjs", ".sh", ".rb", ".pl"}
KEY_HINTS = ("api key", "api_key", "密钥", "付费", "订阅")
SIZE_FLAG_BYTES = 20000


def parse_yaml_flat(text):
    meta = {}
    for line in text.splitlines():
        m = re.match(r"^([A-Za-z_-]+):\s*(.*)$", line)
        if m:
            meta[m.group(1)] = m.group(2).strip().strip("'\"")
    return meta


def parse_frontmatter(text):
    if not text.startswith("---"):
        return {}
    end = text.find("\n---", 3)
    if end == -1:
        return {}
    return parse_yaml_flat(text[3:end])


def first_paragraph(text):
    body = re.sub(r"^---.*?\n---", "", text, flags=re.S)
    for para in body.split("\n\n"):
        para = para.strip()
        if para and not para.startswith("#"):
            return re.sub(r"\s+", " ", para)[:240]
    return ""


def scan_dir(root):
    root = Path(root).expanduser()
    skills, warning = [], None
    if not root.is_dir():
        return skills, f"directory not found: {root}"
    for skill_md in sorted(root.glob("*/SKILL.md")):
        folder = skill_md.parent
        try:
            text = skill_md.read_text(encoding="utf-8", errors="replace")
            size = skill_md.stat().st_size
        except OSError as exc:
            skills.append({"folder": folder.name, "path": str(folder),
                           "error": str(exc), "flags": ["unreadable"]})
            continue
        meta = {}
        yaml_path = folder / "skill.yaml"
        if yaml_path.is_file():
            try:
                meta = parse_yaml_flat(
                    yaml_path.read_text(encoding="utf-8", errors="replace"))
            except OSError:
                meta = {}
        if not meta.get("description"):
            meta = {**parse_frontmatter(text), **meta}
        description = meta.get("description") or first_paragraph(text)
        exec_files = sorted(
            str(p.relative_to(folder)) for p in folder.rglob("*")
            if p.is_file() and p.suffix in EXEC_SUFFIXES)
        flags = []
        if not description:
            flags.append("missing-description")
        if size > SIZE_FLAG_BYTES:
            flags.append("oversized-body")
        if exec_files:
            flags.append("bundled-executables")
        skills.append({
            "name": meta.get("name") or folder.name,
            "folder": folder.name,
            "path": str(folder),
            "source": "custom" if "custom-skills" in str(root) else "system",
            "description": description,
            "skill_md_bytes": size,
            "executable_files": exec_files,
            "mentions_key_or_payment": any(
                k in description.lower() for k in KEY_HINTS),
            "last_used": "unknown",
            "use_count": "unknown",
            "flags": flags,
        })
    return skills, warning


def main():
    parser = argparse.ArgumentParser(description="Read-only skill inventory")
    parser.add_argument("--dir", action="append", default=[],
                        help="extra skill directory (repeatable)")
    parser.add_argument("--json", default="", help="JSON output path")
    parser.add_argument("--md", default="", help="Markdown output path")
    args = parser.parse_args()

    skills, warnings = [], []
    for d in DEFAULT_DIRS + args.dir:
        found, warn = scan_dir(d)
        skills.extend(found)
        if warn:
            warnings.append(warn)

    by_name = {}
    for s in skills:
        by_name.setdefault(s.get("name", s["folder"]).lower(), []).append(s)
    for s in skills:
        if len(by_name.get(s.get("name", s["folder"]).lower(), [])) > 1:
            s.setdefault("flags", []).append("duplicate-name")

    summary = {
        "total": len(skills),
        "custom": sum(1 for s in skills if s.get("source") == "custom"),
        "system": sum(1 for s in skills if s.get("source") == "system"),
        "flagged": sum(1 for s in skills if s.get("flags")),
        "duplicates": sorted(n for n, v in by_name.items() if len(v) > 1),
        "warnings": warnings,
        "usage_note": "last_used/use_count unknown: no call-record source",
    }
    payload = {"summary": summary, "skills": skills}
    if args.json:
        Path(args.json).write_text(
            json.dumps(payload, ensure_ascii=False, indent=2),
            encoding="utf-8")
    if args.md:
        lines = ["# Skill inventory", "",
                 f"- total: {summary['total']} "
                 f"(custom {summary['custom']}, system {summary['system']})",
                 f"- flagged: {summary['flagged']}",
                 "- usage: unknown (no call-record source)", "",
                 "| skill | source | bytes | flags |",
                 "|---|---|---|---|"]
        for s in skills:
            lines.append(
                f"| {s.get('name', s['folder'])} | {s.get('source', '?')} "
                f"| {s.get('skill_md_bytes', 0)} "
                f"| {', '.join(s.get('flags', [])) or '-'} |")
        Path(args.md).write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(json.dumps(summary, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
