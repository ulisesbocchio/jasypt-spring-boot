[← Documentation Index](../README.md) · [Back to Project README](../../README.md) · [CHANGELOG](../../CHANGELOG.md)

# Release, Branching & Multi-Version Policy

`jasypt-spring-boot` uses a **multi-version trunk architecture** so active feature development, security backports, documentation, and runnable samples each have a clean, independent release path.

---

## 1. Release Trunks & Branching Model

| Branch | Purpose | Maven Version Pattern | Paired Samples Branch / Tag | GitHub Release `--latest` |
|---|---|---|---|---|
| **`master`** | Current active major line (`7.x`) | `7.y.z-SNAPSHOT` | `master` (and tag `v7.y.z`) | **Yes** (when highest SemVer) |
| **`support/6.x`** | Maintenance trunk for `6.x` (Spring Boot 4 + legacy `org.jasypt` compat) | `6.y.z-SNAPSHOT` | `support/6.x` (and tag `v6.y.z`) | **No** (`--latest=false`) |
| **`support/4.x`** | Maintenance trunk for `4.x` (Spring Boot `3.5.x`) | `4.y.z-SNAPSHOT` | `support/4.x` (and tag `v4.y.z`) | **No** (`--latest=false`) |

### Creating a New Maintenance Trunk (When Starting a New Major Version)
Before bumping `master` to a new major snapshot (e.g., `8.0.0-SNAPSHOT`), branch the previous major line from its latest post-release snapshot commit:

```bash
# In jasypt-spring-boot
git checkout -b support/7.x <last-7.x-snapshot-commit>
git push -u origin support/7.x

# In jasypt-spring-boot-samples
git checkout -b support/7.x <last-7.x-samples-commit>
git push -u origin support/7.x
```

### Backporting Bug & Security Fixes
1. Fix and verify on `master` first (unless the bug only affects an older line).
2. Cherry-pick to `support/<major>.x` via a PR targeting `support/<major>.x`.
3. Library CI (`.github/workflows/maven.yml`) automatically tests `support/<major>.x` against `jasypt-spring-boot-samples` branch `support/<major>.x` across Java `17`, `21`, and `25` (Zulu & Temurin).

---

## 2. Cutting a Release from Any Trunk

`.github/workflows/release.yml` supports releasing directly from **`master`** or any **`support/<major>.x`** branch:

1. Ensure `CHANGELOG.md` has a section for the target version (or up-to-date `[Unreleased]` notes) with an explicit `### ⚠️ Breaking Changes` block for any breaking change.
2. Verify `Java CI` (`release-ready`) is green on the target trunk (`master` or `support/<major>.x`).
3. Dispatch `.github/workflows/release.yml` from GitHub Actions targeting that branch (`gh workflow run release.yml --ref support/6.x` or `--ref master`).
4. The workflow automatically:
   - Validates secrets, credentials, tag uniqueness, and non-conflict push to `refs/heads/<branch>`.
   - Runs `mvn release:prepare` (`-Prelease -Dinvoker.offline=true`), tags `jasypt-spring-boot-parent-<version>`, and publishes all artifacts to Maven Central.
   - Packages CLI JAR, tarball, `install.sh`, and SHA-256 checksums.
   - Extracts curated release notes (including **`⚠️ Breaking Changes`**) from `CHANGELOG.md` via `scripts/extract-release-notes.py`, appends GitHub's categorized PR list (`.github/release.yml`), and creates the GitHub Release with **`--latest=true`** *only* when `<version>` is the highest SemVer release (maintenance patches on `support/6.x` or `support/4.x` automatically use **`--latest=false`** and never downgrade Homebrew `ulisesbocchio/homebrew-tap`).
5. After Maven Central replication completes, tag the matching `jasypt-spring-boot-samples` commit (`v<version>`) and pin `<jasypt.spring.boot.version>` on that trunk.

---

## 3. Versioning Documentation, Examples & `@since` Metadata

To make every version self-contained and easy to navigate:
- **Version Switcher:** Root `README.md`, `docs/README.md`, and `jasypt-spring-boot-samples/README.md` link directly to every supported major line's docs, samples, and migration guides.
- **Explicit `Since` in Docs:** Every property in [Configuration Properties Reference](configuration-properties.md), every command/flag in [CLI & Plugin Reference](cli-and-plugin-commands.md), and every guide in `docs/how-to/` records the version that introduced it (`Since`).
- **Explicit `@since` in Java Code:** Public classes, SPI interfaces, configuration properties (`JasyptEncryptorConfigurationProperties`), and public methods added in new releases must include `@since <version>` Javadoc tags (which `spring-boot-configuration-processor` also surfaces in IDE autocomplete metadata).
- **Automated Verification:** Run `python3 scripts/verify-docs.py` on every PR to validate links, anchors, CLI flags, `CHANGELOG.md` structure, `Since` reference columns, and Javadoc `@since` coverage.
