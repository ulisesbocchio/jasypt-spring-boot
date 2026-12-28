#!/usr/bin/env python3
"""Verify documentation links, strict GitHub heading anchors, and CLI flag parity."""

from __future__ import annotations

import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent


def github_slug(heading_text: str) -> str:
    text = re.sub(r"\[([^\]]+)\]\([^)]+\)", r"\1", heading_text.strip())
    text = text.replace("`", "").lower()
    cleaned = "".join(ch for ch in text if ch.isalnum() or ch in (" ", "-", "_"))
    return cleaned.strip().replace(" ", "-")


def collect_anchors(md_path: pathlib.Path) -> set[str]:
    anchors: set[str] = set()
    counts: dict[str, int] = {}
    in_code = False
    for line in md_path.read_text(encoding="utf-8").splitlines():
        if line.strip().startswith("```"):
            in_code = not in_code
            continue
        if in_code:
            continue
        for m in re.finditer(r'id="([^"]+)"', line):
            anchors.add(m.group(1))
        m = re.match(r"^#{1,6}\s+(.+)$", line)
        if m:
            slug = github_slug(m.group(1))
            count = counts.get(slug, 0)
            anchors.add(slug if count == 0 else f"{slug}-{count}")
            counts[slug] = count + 1
    return anchors


def extract_cli_flags(cli_java: pathlib.Path) -> set[str]:
    text = cli_java.read_text(encoding="utf-8")
    flags = set(re.findall(r"--([a-z][a-z0-9-]*)", text))
    # Also include every option listed in DIRECT_ENCRYPTOR_OPTIONS
    m = re.search(r"DIRECT_ENCRYPTOR_OPTIONS\s*=\s*List\.of\((.*?)\);", text, flags=re.S)
    if m:
        flags.update(re.findall(r'"([a-z][a-z0-9-]*)"', m.group(1)))
    return flags


def check_markdown_links() -> list[str]:
    cache: dict[pathlib.Path, set[str]] = {}

    def anchors_for(path: pathlib.Path) -> set[str]:
        if path not in cache:
            cache[path] = collect_anchors(path)
        return cache[path]

    errors: list[str] = []
    checked = 0
    for md in sorted(ROOT.rglob("*.md")):
        if any(part in (".git", "target", ".mvn", "node_modules") for part in md.parts):
            continue
        text = md.read_text(encoding="utf-8")
        cleaned = re.sub(r"```.*?```", "", text, flags=re.S)
        for m in re.finditer(r"(?<!!)\[[^\]]+\]\(([^)]+)\)", cleaned):
            url = m.group(1).strip()
            if url.startswith(("http://", "https://", "mailto:")):
                continue
            checked += 1
            path_part, _, frag = url.partition("#")
            target = (md.parent / path_part).resolve() if path_part else md.resolve()
            if not target.exists():
                errors.append(f"{md.relative_to(ROOT)}: broken file link -> {url}")
            elif frag and target.suffix == ".md" and frag not in anchors_for(target):
                errors.append(f"{md.relative_to(ROOT)}: broken anchor -> {url}")
    print(f"Checked {checked} relative Markdown links & anchors.")
    return errors


def check_cli_flags_in_docs() -> list[str]:
    cli_java = ROOT / "jasypt-cli/src/main/java/com/ulisesbocchio/jasyptcli/JasyptCli.java"
    valid_flags = extract_cli_flags(cli_java)
    errors: list[str] = []
    commands_checked = 0

    for md in sorted(ROOT.rglob("*.md")):
        if any(part in (".git", "target", ".mvn", "node_modules") for part in md.parts):
            continue
        text = md.read_text(encoding="utf-8")
        for block in re.findall(r"```(?:bash|sh|shell)\n(.*?)```", text, flags=re.S):
            # Join line continuations
            joined = re.sub(r"\\\n\s*", " ", block)
            for line in joined.splitlines():
                line = line.strip()
                if not line or line.startswith("#"):
                    continue
                if re.search(r"(?:^|\s)(?:jasypt|java\s+-jar\s+\S*jasypt-cli\S*\.jar)\s+", line):
                    commands_checked += 1
                    # Extract CLI flags after the jasypt invocation, ignoring install.sh lines
                    if "install.sh" in line or "brew " in line:
                        continue
                    after_cmd = re.split(r"(?:jasypt-cli\S*\.jar|\bjasypt)\s+", line, maxsplit=1)[-1]
                    for flag in re.findall(r"(?:^|\s)--([a-z][a-z0-9-]*)(?:=|\s|$)", after_cmd):
                        if flag not in valid_flags:
                            errors.append(
                                f"{md.relative_to(ROOT)}: unknown jasypt CLI flag '--{flag}' in: {line}"
                            )
    print(f"Checked {commands_checked} documented jasypt CLI invocations against JasyptCli.java.")
    return errors


def main() -> int:
    errors = check_markdown_links() + check_cli_flags_in_docs()
    if errors:
        print("Documentation verification FAILED:", file=sys.stderr)
        for err in errors:
            print(f"  - {err}", file=sys.stderr)
        return 1
    print("Documentation verification PASSED (0 errors).")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
