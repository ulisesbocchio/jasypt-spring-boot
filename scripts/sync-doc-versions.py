#!/usr/bin/env python3
"""Sync or verify current-release version snippets and banners across READMEs and docs.

Targets only "current release" installation/dependency snippets and version banners on the
active major line (e.g., 7.x). Historical references (CHANGELOG.md, docs/migration/,
docs/explanation/, 'Since' tables, and '7.0+' / '7.1.0+' capability notes) are never touched.

Usage:
  python3 scripts/sync-doc-versions.py --check               # infers version from CHANGELOG.md
  python3 scripts/sync-doc-versions.py --version 7.2.0       # rewrites stale snippets in place
  python3 scripts/sync-doc-versions.py --check --version 7.2.0
"""

from __future__ import annotations

import argparse
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent

SEMVER_RE = re.compile(r"^(\d+)\.(\d+)\.(\d+)(?:-[0-9A-Za-z.-]+)?$")
CHANGELOG_RELEASE_RE = re.compile(r"^## \[(\d+\.\d+\.\d+(?:-[0-9A-Za-z.-]+)?)\]", re.MULTILINE)


def infer_latest_release_version(root: pathlib.Path) -> str:
    changelog = root / "CHANGELOG.md"
    if not changelog.is_file():
        raise SystemExit(f"CHANGELOG.md not found under {root}; pass --version explicitly.")
    m = CHANGELOG_RELEASE_RE.search(changelog.read_text(encoding="utf-8"))
    if not m:
        raise SystemExit("No released '## [X.Y.Z]' section found in CHANGELOG.md; pass --version explicitly.")
    return m.group(1)


def target_markdown_files(root: pathlib.Path) -> list[pathlib.Path]:
    files: list[pathlib.Path] = []
    if (root / "README.md").is_file():
        files.append(root / "README.md")
    for p in sorted(root.glob("*/README.md")):
        if p.parent.name not in (".git", "target", ".mvn", "node_modules"):
            files.append(p)
    docs_dir = root / "docs"
    if docs_dir.is_dir():
        for sub in ("how-to", "reference", "tutorials"):
            sub_dir = docs_dir / sub
            if sub_dir.is_dir():
                files.extend(sorted(sub_dir.glob("*.md")))
    # Preserve deterministic order and deduplicate
    seen: set[pathlib.Path] = set()
    unique: list[pathlib.Path] = []
    for f in files:
        if f not in seen:
            seen.add(f)
            unique.append(f)
    return unique


def build_rules(major: str, version: str, minor_line: str) -> list[tuple[re.Pattern[str], str]]:
    """Build exact regex replacement rules scoped to the active major line."""
    v = rf"{re.escape(major)}\.\d+\.\d+(?:-[0-9A-Za-z.-]+)?"
    mx = rf"{re.escape(major)}\.\d+\.x"
    return [
        # 1. Maven XML <artifactId>jasypt-...</artifactId>\n    <version>X.Y.Z</version>
        (
            re.compile(
                rf"(<artifactId>jasypt-[a-z0-9-]+</artifactId>\s*\n\s*<version>){v}(</version>)"
            ),
            rf"\g<1>{version}\g<2>",
        ),
        # 2. Gradle / Maven / JBang artifact coordinates on com.github.ulisesbocchio
        (
            re.compile(
                rf"(com\.github\.ulisesbocchio:jasypt-[a-z0-9-]+:){v}(?![0-9A-Za-z._-])"
            ),
            rf"\g<1>{version}",
        ),
        (
            re.compile(
                rf"(com\.github\.ulisesbocchio\.jasypt:){v}(?![0-9A-Za-z._-])"
            ),
            rf"\g<1>{version}",
        ),
        # 3. Gradle plugins DSL: id 'com.github.ulisesbocchio.jasypt' version 'X.Y.Z'
        (
            re.compile(
                rf"(id\s+['\"]com\.github\.ulisesbocchio\.jasypt['\"]\s+version\s+['\"]){v}(['\"])"
            ),
            rf"\g<1>{version}\g<2>",
        ),
        # 4. GitHub Release installer URL, install.sh --version, VERSION=X.Y.Z, CLI JAR, and # jasypt X.Y.Z
        (
            re.compile(rf"(releases/download/jasypt-spring-boot-parent-){v}(/)"),
            rf"\g<1>{version}\g<2>",
        ),
        (
            re.compile(rf"(install\.sh\s+--version\s+){v}(?![0-9A-Za-z._-])"),
            rf"\g<1>{version}",
        ),
        (
            re.compile(rf"(^VERSION=){v}$", re.MULTILINE),
            rf"\g<1>{version}",
        ),
        (
            re.compile(rf"(jasypt-cli-){v}(-exec\.jar)"),
            rf"\g<1>{version}\g<2>",
        ),
        (
            re.compile(rf"(#\s+jasypt\s+){v}$", re.MULTILINE),
            rf"\g<1>{version}",
        ),
        # 5. Prose current-version coordinates in how-to guides & plugin requirements
        (
            re.compile(rf"(Add `jasypt-spring-boot-starter` \(`){v}(`\))"),
            rf"\g<1>{version}\g<2>",
        ),
        (
            re.compile(rf"(with jasypt-spring-boot ){v}( and Spring Boot)"),
            rf"\g<1>{version}\g<2>",
        ),
        (
            re.compile(rf"(for version ){v}( of the library that means Spring Boot)"),
            rf"\g<1>{version}\g<2>",
        ),
        # 6. Current-version headers & compatibility table banners
        (
            re.compile(rf"(\*\*Docs & Samples by Version:\*\*\s+\*\*`){mx}(` \*\(current\)\*\*\*)"),
            rf"\g<1>{minor_line}\g<2>",
        ),
        (
            re.compile(rf"(^> \*\*Version:\*\*\s+\*\*`){mx}(` \*\(current\)\*\*\*)", re.MULTILINE),
            rf"\g<1>{minor_line}\g<2>",
        ),
        (
            re.compile(rf"(^> \*\*Applies to:\*\*\s+`){mx}(`)", re.MULTILINE),
            rf"\g<1>{minor_line}\g<2>",
        ),
        (
            re.compile(rf"(^\|\s+\*\*`){mx}(`\*\*\s+\*\(current\)\*\s+\|)", re.MULTILINE),
            rf"\g<1>{minor_line}\g<2>",
        ),
    ]


def apply_rules(text: str, rules: list[tuple[re.Pattern[str], str]]) -> str:
    updated = text
    for pattern, replacement in rules:
        updated = pattern.sub(replacement, updated)
    return updated


def diff_lines(rel_path: str, old: str, new: str) -> list[str]:
    out: list[str] = []
    old_lines = old.splitlines()
    new_lines = new.splitlines()
    for idx, (a, b) in enumerate(zip(old_lines, new_lines), start=1):
        if a != b:
            out.append(f"{rel_path}:{idx}: stale version snippet -> {a.strip()} (expected: {b.strip()})")
    return out


def check_or_sync(root: pathlib.Path, version: str, check_only: bool) -> list[str]:
    m = SEMVER_RE.match(version.strip())
    if not m:
        raise SystemExit(f"Invalid SemVer version: {version!r}")
    major, minor = m.group(1), m.group(2)
    minor_line = f"{major}.{minor}.x"
    rules = build_rules(major, version.strip(), minor_line)

    issues: list[str] = []
    changed_files: list[str] = []
    for path in target_markdown_files(root):
        original = path.read_text(encoding="utf-8")
        updated = apply_rules(original, rules)
        if updated != original:
            rel = str(path.relative_to(root))
            if check_only:
                issues.extend(diff_lines(rel, original, updated))
            else:
                path.write_text(updated, encoding="utf-8")
                changed_files.append(rel)

    if not check_only:
        if changed_files:
            print(f"Synced documentation version snippets to {version} ({minor_line}) in {len(changed_files)} file(s):")
            for rel in changed_files:
                print(f"  - {rel}")
        else:
            print(f"All documentation version snippets are already synced to {version} ({minor_line}).")
    return issues


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--version", help="Target release version (e.g., 7.2.0). Defaults to latest release in CHANGELOG.md.")
    parser.add_argument("--check", action="store_true", help="Check only without modifying files; exit non-zero on drift.")
    args = parser.parse_args()

    version = args.version or infer_latest_release_version(ROOT)
    issues = check_or_sync(ROOT, version, check_only=args.check)
    if args.check:
        if issues:
            print(f"Documentation version check FAILED against {version} ({len(issues)} stale snippet(s)):", file=sys.stderr)
            for item in issues:
                print(f"  - {item}", file=sys.stderr)
            print("Run: python3 scripts/sync-doc-versions.py --version " + version, file=sys.stderr)
            return 1
        print(f"Checked documentation version snippets against {version} (0 stale snippets).")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
