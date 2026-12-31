## Summary
<!-- Concise user-facing description of what changed and why. Reference issues with Fixes #123 or Refs #123. -->

## Breaking Changes
<!-- Explicitly list every breaking API, behavior, default, or dependency change with a before/after migration note, OR write "None — backwards compatible." Apply the `breaking-change` label ONLY when this PR introduces an actual breaking change (do not apply it for "None — backwards compatible."). -->

## Compatibility / Migration
<!-- Note new opt-in flags, defaults, deprecations (`@Deprecated(since = "...", forRemoval = true)`), or migration guide links. -->

## Validation
<!-- List exact commands run, JDK version, and outcomes (library verify, Maven Invoker, Gradle TestKit, CLI E2E, docs verify, samples). -->

## Documentation & Versioning Checklist
<!-- Keep docs organized by Diátaxis quadrant (docs/tutorials, docs/how-to, docs/reference, docs/migration, docs/explanation) and verify with `python3 scripts/verify-docs.py`: -->
- [ ] Added `@since <version>` Javadoc to new public classes, SPI interfaces, methods, and configuration properties
- [ ] Updated `Since` column in `docs/reference/` tables (if properties, CLI flags, Maven goals, or Gradle tasks were added or changed)
- [ ] Updated relevant `docs/how-to/` guide(s) with copy-pasteable Configuration + Encryption + Retrieval examples (if behavior/mode changed)
- [ ] Updated `CHANGELOG.md` under `## [Unreleased]` (with `### ⚠️ Breaking Changes` if applicable)
- [ ] Kept migration edge cases in `docs/migration/` rather than cluttering happy-path guides

## Release Notes
<!-- Apply the primary release-note label matching .github/release.yml so this PR lands in the right changelog section:
     breaking-change | security | feature / enhancement | bug / spring cloud refresh | performance | doc update | ci / dependencies | ignore-for-release -->
