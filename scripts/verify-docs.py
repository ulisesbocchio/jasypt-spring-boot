#!/usr/bin/env python3
"""Verify documentation links, strict GitHub heading anchors, and CLI flag parity."""

from __future__ import annotations

import pathlib
import re
import shlex
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
FENCE_OPEN_RE = re.compile(r"^\s{0,3}(`{3,}|~{3,})(.*)$")
REF_DEF_RE = re.compile(r'^\s{0,3}\[([^\]]+)\]:\s*(\S+)')


def github_slug(heading_text: str) -> str:
    text = re.sub(r"\[([^\]]+)\]\([^)]+\)", r"\1", heading_text.strip())
    text = text.replace("`", "").lower()
    cleaned = "".join(ch for ch in text if ch.isalnum() or ch in (" ", "-", "_"))
    return cleaned.replace(" ", "-")


def split_fenced_blocks(text: str) -> tuple[list[str], list[tuple[str, str]]]:
    """Return (non_fenced_lines, list of (info_string, code_body)) supporting ``` and ~~~ fences."""
    non_fenced: list[str] = []
    code_blocks: list[tuple[str, str]] = []
    in_fence = False
    fence_char = ""
    fence_len = 0
    block_info = ""
    block_lines: list[str] = []

    for line in text.splitlines():
        if not in_fence:
            m = FENCE_OPEN_RE.match(line)
            if m:
                marker = m.group(1)
                info = m.group(2).strip()
                # CommonMark: backtick info strings cannot contain backticks
                if marker[0] == "`" and "`" in info:
                    non_fenced.append(line)
                    continue
                in_fence = True
                fence_char = marker[0]
                fence_len = len(marker)
                block_info = info
                block_lines = []
                continue
            non_fenced.append(line)
        else:
            stripped = line.lstrip(" ")
            if (len(line) - len(stripped) <= 3
                    and len(stripped) >= fence_len
                    and set(stripped.rstrip()) == {fence_char}):
                code_blocks.append((block_info, "\n".join(block_lines)))
                in_fence = False
                continue
            block_lines.append(line)

    if in_fence:
        code_blocks.append((block_info, "\n".join(block_lines)))
    return non_fenced, code_blocks


def strip_inline_code(line: str) -> str:
    """Remove CommonMark inline code spans (`...`, ``...``) while preserving outer text."""
    out: list[str] = []
    i = 0
    n = len(line)
    while i < n:
        if line[i] == "`":
            j = i
            while j < n and line[j] == "`":
                j += 1
            ticks = line[i:j]
            end = line.find(ticks, j)
            if end != -1:
                i = end + len(ticks)
                continue
        out.append(line[i])
        i += 1
    return "".join(out)


def extract_link_destination(raw: str) -> str:
    """Strip optional angle brackets and link titles from a Markdown destination."""
    s = raw.strip()
    if s.startswith("<") and ">" in s:
        return s[1 : s.index(">")].strip()
    # Split off optional title ("...", '...', (...)) after whitespace
    return s.split()[0] if s else ""


def collect_anchors(md_path: pathlib.Path) -> set[str]:
    anchors: set[str] = set()
    assigned_headings: set[str] = set()
    non_fenced, _ = split_fenced_blocks(md_path.read_text(encoding="utf-8"))
    for line in non_fenced:
        for m in re.finditer(r'id="([^"]+)"', line):
            anchors.add(m.group(1))
        m = re.match(r"^#{1,6}\s+(.+)$", line)
        if m:
            raw_heading = re.sub(r"\s+#+\s*$", "", m.group(1).strip())
            base = github_slug(raw_heading)
            candidate = base
            suffix = 1
            while candidate in assigned_headings:
                candidate = f"{base}-{suffix}"
                suffix += 1
            assigned_headings.add(candidate)
            anchors.add(candidate)
    return anchors


def extract_cli_flags(cli_java: pathlib.Path) -> set[str]:
    text = cli_java.read_text(encoding="utf-8")
    flags = set(re.findall(r"--([a-z][a-z0-9-]*)", text))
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
        non_fenced, _ = split_fenced_blocks(md.read_text(encoding="utf-8"))
        destinations: list[str] = []

        for line in non_fenced:
            ref_match = REF_DEF_RE.match(line)
            if ref_match:
                destinations.append(extract_link_destination(ref_match.group(2)))
                continue
            cleaned = strip_inline_code(line)
            for m in re.finditer(r"(?<!!)\[[^\]]+\]\(([^)]+)\)", cleaned):
                destinations.append(extract_link_destination(m.group(1)))

        for url in destinations:
            if not url or url.startswith(("http://", "https://", "mailto:")):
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
        _, code_blocks = split_fenced_blocks(md.read_text(encoding="utf-8"))
        for info, block in code_blocks:
            lang = info.split()[0].lower() if info else ""
            if lang not in ("bash", "sh", "shell"):
                continue
            joined = re.sub(r"\\\n\s*", " ", block)
            for line in joined.splitlines():
                line = line.strip()
                if not line or line.startswith("#"):
                    continue
                if "jasypt" not in line or "install.sh" in line or "brew " in line:
                    continue
                try:
                    lex = shlex.shlex(line, posix=True, punctuation_chars=";&|")
                    lex.whitespace_split = True
                    all_tokens = list(lex)
                except ValueError:
                    all_tokens = line.split()
                segments: list[list[str]] = [[]]
                for tok in all_tokens:
                    if tok in ("|", "||", "&&", ";"):
                        segments.append([])
                    else:
                        segments[-1].append(tok)
                for seg in segments:
                    idx = 0
                    while idx < len(seg) and re.match(r"^[A-Za-z_][A-Za-z0-9_]*=", seg[idx]):
                        idx += 1
                    seg = seg[idx:]
                    if not seg:
                        continue
                    arg_start = None
                    if seg[0] == "jasypt" or seg[0].endswith("/jasypt"):
                        arg_start = 1
                    elif seg[0] == "java" and len(seg) >= 3 and seg[1] == "-jar" and "jasypt-cli" in seg[2] and seg[2].endswith(".jar"):
                        arg_start = 3
                    if arg_start is None:
                        continue
                    commands_checked += 1
                    skip_next = False
                    for tok in seg[arg_start:]:
                        if skip_next:
                            skip_next = False
                            continue
                        if tok.startswith(">") or tok.startswith("<"):
                            break
                        if tok.startswith("--") and len(tok) > 2:
                            flag_name = tok[2:].split("=", 1)[0]
                            if flag_name not in valid_flags:
                                errors.append(
                                    f"{md.relative_to(ROOT)}: unknown jasypt CLI flag '--{flag_name}' in: {line}"
                                )
                            if "=" not in tok and flag_name not in (
                                "help",
                                "version",
                                "value-stdin",
                                "password-stdin",
                                "old-password-stdin",
                                "gcm-secret-key-password-stdin",
                                "old-gcm-secret-key-password-stdin",
                            ):
                                skip_next = True
    print(f"Checked {commands_checked} documented jasypt CLI invocations against JasyptCli.java.")
    return errors


def check_changelog_and_since_metadata() -> list[str]:
    errors: list[str] = []
    changelog = ROOT / "CHANGELOG.md"
    extractor = ROOT / "scripts" / "extract-release-notes.py"
    if not changelog.is_file():
        errors.append("Missing root CHANGELOG.md")
    elif extractor.is_file():
        import subprocess
        res = subprocess.run([sys.executable, str(extractor), "--check", "--changelog", str(changelog)],
                             capture_output=True, text=True)
        if res.returncode != 0:
            errors.append(res.stderr.strip() or "CHANGELOG.md validation failed")
        else:
            print(res.stdout.strip())

    # Verify Since column exists in EVERY Markdown table in reference files (respecting CommonMark fences)
    sep_row_re = re.compile(r"^\s*\|?(?:\s*:?-+:?\s*\|)+\s*:?-+:?\s*\|?\s*$")
    open_fence_re = re.compile(r"^[ ]{0,3}(`{3,}|~{3,})(.*)$")
    for ref_rel in (
        "docs/reference/configuration-properties.md",
        "docs/reference/cli-and-plugin-commands.md",
    ):
        ref_path = ROOT / ref_rel
        if ref_path.is_file():
            lines = ref_path.read_text(encoding="utf-8").splitlines()
            table_count = 0
            fence_char: str | None = None
            fence_len = 0
            for idx in range(len(lines)):
                line = lines[idx]
                if fence_char is not None:
                    close_re = re.compile(rf"^[ ]{{0,3}}{re.escape(fence_char)}{{{fence_len},}}[ \t]*$")
                    if close_re.match(line):
                        fence_char = None
                        fence_len = 0
                    continue
                m_open = open_fence_re.match(line)
                if m_open:
                    marker, info = m_open.group(1), m_open.group(2)
                    # CommonMark: backtick fence info strings cannot contain backticks
                    if marker[0] == "~" or "`" not in info:
                        fence_char = marker[0]
                        fence_len = len(marker)
                        continue
                if idx + 1 < len(lines) and "|" in line and sep_row_re.match(lines[idx + 1]):
                    table_count += 1
                    headers = [cell.strip() for cell in line.strip().strip("|").split("|")]
                    if "Since" not in headers:
                        errors.append(
                            f"{ref_rel}:{idx + 1}: reference table header missing 'Since' column: {line.strip()}"
                        )
            if table_count == 0:
                errors.append(f"{ref_rel}: expected at least one reference table with a 'Since' column")

    # Verify @since Javadoc tags on public types in crypto & compat SPI modules
    checked_java = 0
    for pkg_dir in (
        ROOT / "jasypt-spring-boot-crypto/src/main/java/com/ulisesbocchio/jasyptspringboot/crypto",
        ROOT / "jasypt-spring-boot-jasypt-compat/src/main/java/com/ulisesbocchio/jasyptspringboot/compat",
    ):
        if pkg_dir.is_dir():
            for jf in sorted(pkg_dir.rglob("*.java")):
                checked_java += 1
                if "@since " not in jf.read_text(encoding="utf-8"):
                    errors.append(f"{jf.relative_to(ROOT)}: missing @since Javadoc tag")
    print(f"Checked CHANGELOG.md, reference 'Since' columns, and {checked_java} SPI Java files for @since tags.")
    return errors


def check_doc_versions(version: str | None = None) -> list[str]:
    sync_script = ROOT / "scripts" / "sync-doc-versions.py"
    if not sync_script.is_file():
        return []
    import subprocess
    cmd = [sys.executable, str(sync_script), "--check"]
    if version:
        cmd.extend(["--version", version])
    res = subprocess.run(cmd, capture_output=True, text=True)
    if res.returncode != 0:
        msg = res.stderr.strip() or "Documentation version check failed"
        return [line.lstrip(" -") for line in msg.splitlines() if line.strip()]
    if res.stdout.strip():
        print(res.stdout.strip())
    return []


def main() -> int:
    import argparse
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--version", help="Expected release version for doc snippet verification (defaults to CHANGELOG.md latest).")
    args = parser.parse_args()

    errors = (
        check_markdown_links()
        + check_cli_flags_in_docs()
        + check_changelog_and_since_metadata()
        + check_doc_versions(args.version)
    )
    if errors:
        print("Documentation verification FAILED:", file=sys.stderr)
        for err in errors:
            print(f"  - {err}", file=sys.stderr)
        return 1
    print("Documentation verification PASSED (0 errors).")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
