#!/usr/bin/env python3
"""Extract release notes for a specific version from CHANGELOG.md (Keep a Changelog format).

Used by .github/workflows/release.yml to prepend explicit Breaking Changes and curated
release summaries above GitHub's auto-generated categorized PR changelog, and by
scripts/verify-docs.py (--check) to validate CHANGELOG.md formatting.
"""

from __future__ import annotations

import argparse
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
DEFAULT_CHANGELOG = ROOT / "CHANGELOG.md"
SECTION_RE = re.compile(r"^##\s+\[([^\]]+)\](?:\s*-\s*(\d{4}-\d{2}-\d{2}))?\s*$")


def parse_sections(text: str) -> dict[str, str]:
    sections: dict[str, list[str]] = {}
    current: str | None = None
    for line in text.splitlines():
        if re.match(r"^\[[^\]]+\]:\s+https?://", line):
            current = None
            continue
        m = SECTION_RE.match(line)
        if m:
            current = m.group(1).strip()
            sections[current] = []
            continue
        if current is not None:
            sections[current].append(line)
    return {k: "\n".join(v).strip().rstrip("-").strip() for k, v in sections.items()}


def validate_changelog(path: pathlib.Path) -> int:
    if not path.is_file():
        print(f"ERROR: {path} not found.", file=sys.stderr)
        return 1
    text = path.read_text(encoding="utf-8")
    sections = parse_sections(text)
    errors: list[str] = []
    if "Unreleased" not in sections:
        errors.append("Missing required '## [Unreleased]' section.")
    if not any(re.match(r"^\d+\.\d+\.\d+", k) for k in sections):
        errors.append("No SemVer release sections (e.g. '## [7.0.0] - YYYY-MM-DD') found.")
    for ver, body in sections.items():
        if re.match(r"^\d+\.0\.0$", ver) and "Breaking Changes" not in body:
            errors.append(f"Major release [{ver}] must include an explicit 'Breaking Changes' section.")
    if errors:
        for e in errors:
            print(f"CHANGELOG validation error: {e}", file=sys.stderr)
        return 1
    print(f"CHANGELOG.md validated ({len(sections)} sections, all major releases document Breaking Changes).")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--changelog", type=pathlib.Path, default=DEFAULT_CHANGELOG)
    parser.add_argument("--version", help="Release version to extract (e.g. 7.0.0)")
    parser.add_argument("--check", action="store_true", help="Validate CHANGELOG.md structure and exit")
    parser.add_argument("--fallback-unreleased", action="store_true",
                        help="If --version section is absent, fall back to [Unreleased] when non-empty")
    args = parser.parse_args()

    if args.check:
        return validate_changelog(args.changelog)

    if not args.version:
        parser.error("Provide --version <ver> or --check.")

    if not args.changelog.is_file():
        return 0

    sections = parse_sections(args.changelog.read_text(encoding="utf-8"))
    body = sections.get(args.version)
    if not body and args.fallback_unreleased:
        body = sections.get("Unreleased")
    if body:
        print(body)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
