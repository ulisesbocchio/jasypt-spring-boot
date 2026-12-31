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
import datetime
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
    if (root / "SECURITY.md").is_file():
        files.append(root / "SECURITY.md")
    for p in sorted(root.glob("*/README.md")):
        if p.parent.name not in (".git", "target", ".mvn", "node_modules"):
            files.append(p)
    primer = root / "jasypt-spring-boot-crypto" / "ENCRYPTION-PRIMER.md"
    if primer.is_file():
        files.append(primer)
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


def build_rules(version: str, minor_line: str) -> list[tuple[re.Pattern[str], str]]:
    """Build exact regex replacement rules for current-release snippets (any prior major)."""
    v = r"\d+\.\d+\.\d+(?:-[0-9A-Za-z.-]+)?"
    mx = r"\d+\.\d+\.x"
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


def promote_changelog_if_needed(root: pathlib.Path, version: str) -> bool:
    """Promote ## [Unreleased] into ## [<version>] - YYYY-MM-DD when not already present."""
    changelog = root / "CHANGELOG.md"
    if not changelog.is_file():
        return False
    text = changelog.read_text(encoding="utf-8")
    if re.search(rf"^## \[{re.escape(version)}\]", text, re.MULTILINE):
        return False
    unreleased_match = re.search(r"^## \[Unreleased\]\s*$", text, re.MULTILINE)
    if not unreleased_match:
        raise SystemExit("CHANGELOG.md is missing '## [Unreleased]' section; cannot promote for " + version)
    prev_match = CHANGELOG_RELEASE_RE.search(text, unreleased_match.end())
    prev_version = prev_match.group(1) if prev_match else None
    today = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%d")

    # Insert separator + new release heading right below '## [Unreleased]'
    insert_at = unreleased_match.end()
    updated = text[:insert_at] + f"\n\n---\n\n## [{version}] - {today}" + text[insert_at:]

    # Update bottom [Unreleased] compare link and insert [<version>] link when present
    unrel_link_re = re.compile(
        r"^(\[Unreleased\]:\s+https://github\.com/[^/\s]+/[^/\s]+/compare/jasypt-spring-boot-parent-)\S+?(\.\.\.)(\S+)\s*$",
        re.MULTILINE,
    )
    m_link = unrel_link_re.search(updated)
    if m_link and prev_version:
        prefix, dots, branch_ref = m_link.group(1), m_link.group(2), m_link.group(3)
        base_url = prefix[len("[Unreleased]: "):]
        replacement = (
            f"[Unreleased]: {base_url}{version}{dots}{branch_ref}\n"
            f"[{version}]: {base_url}{prev_version}{dots}jasypt-spring-boot-parent-{version}"
        )
        updated = updated[: m_link.start()] + replacement + updated[m_link.end() :]

    changelog.write_text(updated, encoding="utf-8")
    print(f"Promoted CHANGELOG.md [Unreleased] -> [{version}] - {today}")
    return True


def check_or_sync(root: pathlib.Path, version: str, check_only: bool) -> list[str]:
    m = SEMVER_RE.match(version.strip())
    if not m:
        raise SystemExit(f"Invalid SemVer version: {version!r}")
    major, minor = m.group(1), m.group(2)
    minor_line = f"{major}.{minor}.x"
    rules = build_rules(version.strip(), minor_line)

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
    parser.add_argument(
        "--promote-changelog",
        action="store_true",
        help="Promote CHANGELOG.md '## [Unreleased]' to '## [<version>] - YYYY-MM-DD' if not already present.",
    )
    args = parser.parse_args()

    if args.check and args.promote_changelog:
        raise SystemExit("--check and --promote-changelog cannot be used together.")

    version = (args.version or infer_latest_release_version(ROOT)).strip()
    if not SEMVER_RE.match(version):
        raise SystemExit(f"Invalid SemVer version: {version!r}")
    if args.promote_changelog:
        promote_changelog_if_needed(ROOT, version)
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
