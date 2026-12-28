## Summary
<!-- Concise user-facing description of what changed and why. Reference issues with Fixes #123 or Refs #123. -->

## Compatibility / Migration
<!-- Note any breaking changes, new defaults, opt-in flags, or "None — backwards compatible." -->

## Validation
<!-- List exact commands run, JDK version, and outcomes (library verify, Maven Invoker, Gradle TestKit, CLI E2E, docs verify, samples). -->

## Documentation Checklist
<!-- Keep docs organized by Diátaxis quadrant (docs/tutorials, docs/how-to, docs/reference, docs/migration, docs/explanation) and verify with `python3 scripts/verify-docs.py`: -->
- [ ] Updated relevant `docs/how-to/` guide(s) with copy-pasteable Configuration + Encryption + Retrieval examples (if behavior/mode changed)
- [ ] Updated `docs/reference/` tables (if properties, CLI flags, Maven goals, or Gradle tasks changed)
- [ ] Kept migration edge cases in `docs/migration/` rather than cluttering happy-path guides

## Release Notes
<!-- Apply the primary release-note label matching .github/release.yml so this PR lands in the right changelog section:
     breaking-change | security | feature / enhancement | bug / spring cloud refresh | performance | doc update | ci / dependencies | ignore-for-release -->
