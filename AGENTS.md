# Agent guide

## Scope and sources of truth
This repository provides transparent decryption of Spring property sources, starter auto-configuration, a Maven plugin,
an executable CLI, and a Gradle plugin. Keep changes focused on the requested behavior.

- Read the root `pom.xml`, relevant module POM, and tests before changing behavior. POMs and source are authoritative for versions and defaults.
- Consult `README.md` for the public configuration and compatibility contract.
- Existing contributor guidance: `.github/copilot-instructions.md`.
- Module playbooks: `.github/copilot-jasypt-spring-boot.md`, `.github/copilot-jasypt-spring-boot-starter.md`, and `.github/copilot-jasypt-maven-plugin.md`. Consult the relevant playbook; reconcile older descriptions with current source and tests.
- `CLAUDE.md` imports this file. Keep shared instructions here rather than duplicating them.

## Toolchain and compatibility
- Maven multi-module build; use an installed Maven (`mvn`), not an assumed wrapper.
- Java source/release baseline is 17. CI tests Java 17, 21, and 25 on Zulu and Temurin; a successful run on one JDK is not the full matrix.
- The 7.x line builds against Spring Boot `4.2.1`, Spring Cloud `2026.0.1`, Gradle `8.11.1`, and Maven `3.9.16`, with **zero** `org.jasypt:jasypt` compile/runtime dependency in core modules (`org.jasypt:1.9.3` is `<scope>test</scope>` only in `jasypt-spring-boot-crypto` and an optional bridge dependency in `jasypt-spring-boot-jasypt-compat`). Check the POM for the exact project version.
- The 5.x, 6.x, and 7.x lines target Spring Boot 4; do not claim Boot 3 support. The 4.x line serves Boot 3.5.
- Use BOM-managed dependencies and existing test utilities. Preserve Java 17 compatibility and the explicit annotation-processor configuration for newer JDKs.

## Repository map
- `jasypt-spring-boot-crypto/`: zero-Spring, zero-`org.jasypt` pure-JDK JCA crypto SPI (`com.ulisesbocchio.jasyptspringboot.crypto`), generators, and clean-room MIT Jasypt-wire-compatible PBE codec (`org.jasypt:1.9.3` is `<scope>test</scope>` only as an interop oracle).
- `jasypt-spring-boot/`: core package `com.ulisesbocchio.jasyptspringboot`; annotations, property-source conversion, wrappers/proxies, lazy resolution, caching, encryption, `LegacyStringEncryptorBridge` SPI + `IncompatibleEncryptorBeanFailureAnalyzer`, and environment initialization. Zero `org.jasypt` compile/runtime dependency.
- `jasypt-spring-boot-starter/`: package `com.ulisesbocchio.jasyptspringbootstarter`; Spring Boot auto-configuration and Spring Cloud bootstrap wiring.
- `jasypt-spring-boot-jasypt-compat/`: optional `7.0+` bridge module auto-configuring `LegacyStringEncryptorBridge` for legacy `org.jasypt.encryption.StringEncryptor` beans.
- `jasypt-maven-plugin/`: package `com.ulisesbocchio.jasyptmavenplugin`; Maven goals and their isolated Spring context. See its `README.md`.
- `jasypt-cli/`: standalone executable and shared operations used by the Gradle plugin; its executable jar uses the `exec` classifier.
- `jasypt-gradle-plugin/` and `jasypt-gradle-plugin-marker/`: Gradle tasks, extension, and plugin marker for Maven Central resolution. See the Gradle plugin README.
- Each module's unit tests live in `src/test`; real Maven plugin integration fixtures live in `jasypt-maven-plugin/src/it`.
- The separate `../jasypt-spring-boot-samples` repository is the library's application-level integration-test suite, not merely optional examples. Its test projects exercise external dependencies, configuration flavors, and technologies that users integrate with the library. Read its `AGENTS.md` when working across repositories.

## Coupled repositories and CI
Both repositories are integral to library validation. Library unit tests alone are not sufficient evidence that application integrations work.

- Library CI (`.github/workflows/maven.yml`) checks out the same-named samples branch when it exists, otherwise samples `master`. It runs library `verify` including the plugin fixtures, installs with `-DskipTests -Dinvoker.skip=true` to avoid repeating tests, then runs the samples against that exact build.
- Samples CI (`../jasypt-spring-boot-samples/.github/workflows/test.yml`) builds library `master` for samples `master`. Other branches build a matching library branch if present, otherwise use the release in the parent POM. Selected library commits and versions are logged. Library unit tests remain enabled there, but Invoker fixtures are skipped because library CI owns that coverage.
- Both workflows use Java 17, 21, and 25 on Zulu and Temurin. Matching branch names allow coordinated implementation and integration-regression changes to be tested together.
- For changes affecting application behavior, validate the locally built library against the samples and extend the relevant integration test. Do not replace meaningful integration coverage with mocks or remove external dependencies just to make a build pass.
- Keep application integration tests in the samples distinct from the Maven plugin's Invoker fixtures in `jasypt-maven-plugin/src/it`; both supply coverage, but run in different Maven phases.

## Architecture and invariants
- Activation comes from the starter, `@EnableEncryptableProperties`, individual `@EncryptablePropertySource` annotations, or a custom encryptable environment for early initialization.
- `EncryptablePropertySourceConverter` decorates sources without changing precedence. Wrapper/proxy selection must preserve Spring source semantics; proxy mode falls back to wrappers for final and command-line sources.
- Property reads pass through wrappers/interceptors, `CachingResolver`, the lazy resolver, and `DefaultPropertyResolver`. Only eligible string values are detected/unwrapped (normally `ENC(...)`) and decrypted.
- Preserve placeholder resolution, circular-reference behavior, lazy bean lookup, raw-value-aware caching, cache invalidation, and refresh-event handling. Avoid eager bean initialization and bootstrap/decryption recursion.
- In embedded-fragment mode (`jasypt.encryptor.property.decrypt-embedded=true`), preserve Spring `PlaceholderParser`-aligned brace/escape handling, filter enforcement across `${...}` references, and escaping of decrypted `${...}` tokens via `AbstractPropertyResolver.getDefaultEscapeCharacter()` to block second-order expansion.
- Key-location resources (`*-key-location`, `gcm-secret-key-location`) are restricted via `KeyResourceLocations` to local `classpath:`/`file:` locations (filesystem keys require `file:/path` or `file:///path` because bare paths resolve on the classpath; `http:`/`https:`/`ftp:`/`jar:` and remote-host `file://host/...` URLs are rejected). `SimpleGCMByteEncryptor` (current-format decryption and encryption, excluding legacy key derivation) and `SimplePBEByteEncryptor` enforce positive bounded `maxDecryptionIterations` (default `1_000_000`) before key derivation and normalize decryption failures to `EncryptionOperationNotPossibleException`.
- Runtime source replacement is handled by `NewPropertySourcesListener` on application events; an encryptable environment can wrap sources immediately on mutation. Preserve composite/nested source discovery for Spring Cloud Kubernetes and keep annotation-only activation from globally wrapping unrelated sources.
- An undecryptable value may remain encrypted only while a higher-precedence source overrides that property. Effective undecryptable values must still fail, and cached suppression must be rechecked when precedence changes. Do not turn this into a general ignore-decryption-errors mode.
- Preserve the default skipped source types, including Spring's `DynamicValuesPropertySource`. In 5.x, values supplied by `@DynamicPropertySource` or `DynamicPropertyRegistrar` intentionally remain undecrypted.
- Keep custom encryptor, detector, resolver, and filter SPIs and bean-name/property overrides stable. Preserve existing ciphertext compatibility; do not silently change algorithms, defaults, or key formats.
- Preserve the `jasyptInitializer` property-source hook and `jasypt.initializer.instance` key used across bootstrap phases.
- Keep `META-INF/spring.factories` and the starter's `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` consistent with the registered classes.
- Bootstrap timing, logging reset (including its opt-out), JUL bridging, relaxed environment binding, and actuator behavior need regression coverage when affected.
- Encryptor configuration (`jasypt.encryptor.*`) must be bound from the live environment at first use through `JasyptEncryptorConfigurationProperties.bindConfigProps`, which binds an unwrapped `EnvCopy` so binding never decrypts. Never bind it with `Binder.get(liveEnvironment)` (Boot copies the system-environment map, decrypting `ENC(...)` environment variables and recursing into the encryptor being created, #485), and never bind it from an `EnvCopy` snapshot taken at bean-creation time (sources added later, e.g. by a configuration-center client, would be invisible, #484).

## Maven plugin contracts
- Preserve goal names and parameters: `encrypt`, `decrypt`, `encrypt-value`, `decrypt-value`, `reencrypt`, `upgrade`, `load`, `inspect`, and `keygen`.
- `encrypt`, `reencrypt`, and `upgrade` can modify input files. `decrypt` prints rather than rewriting the file; `load` populates Maven project properties.
- File encoding follows `jasypt.plugin.encoding` / project source encoding with a UTF-8 fallback. Preserve strict decoding failures, no-op behavior that avoids needless rewrites, and `AtomicFileWriter` (strict encoding, symlink refusal, best-effort atomic sibling replace with non-atomic fallback, and best-effort POSIX permission preservation). Keep `AtomicFileWriter` in `com.ulisesbocchio.jasyptmavenplugin.encrypt` free of Maven API imports because `jasypt-cli` shares it without `maven-plugin-api` on its runtime classpath.
- Preserve literal delimiter escaping, multiline handling, and the existing first-closing-suffix behavior. Change parsing only with explicit scope, regression tests, and documentation.
- Encryption accepts a `base64:` UTF-8 plaintext marker, decoded once; malformed encoding must fail before writing. Do not interpret markers when decrypting or re-encrypting existing ciphertext.
- Keep the plugin context lightweight and isolated from the application's `spring.main.*` and `logging.*`. Do not add logback/log4j implementations.

## Build and validation
Run from this repository root; `-B -ntp` makes output suitable for automation.

```sh
mvn -B -ntp test
mvn -B -ntp -pl jasypt-spring-boot -am test
mvn -B -ntp -pl jasypt-spring-boot-starter -am test
mvn -B -ntp -pl jasypt-maven-plugin -am verify
mvn -B -ntp -pl jasypt-gradle-plugin -am test
mvn -B -ntp verify
```

- Use focused tests while iterating, then validate all affected modules. Tests use JUnit 5 and AssertJ; follow nearby conventions.
- The Gradle TestKit suite exercises all eight tasks against the current reactor classes via `runner()` (including value-only tasks without `application.properties`, `passwordEnv`/old-encryptor parity, and `6 → 7` upgrades) plus a hermetic plugin-marker POM check (`pluginMarkerPomMatchesGradlePluginCoordinates`). The live Maven Central lookup test (`resolvesPublishedPluginMarkerFromMavenCentral`) is gated behind `-Djasypt.test.liveCentral=true` to avoid CI network flakes. It uses Gradle 8.11.1 on Java 17/21 and Gradle 9.1 on Java 25; CI verifies that at least five tests ran with none skipped on each JDK. Gradle supplies its own API and Groovy, so the injected plugin classpath must not include Maven's Gradle API, TestKit, or Groovy jars.
- CI also checks that the Maven goal test suites and every configured Maven Invoker fixture ran successfully on each JDK. Keep coverage for all seven Maven goals and update the CI gate when intentionally changing the fixture inventory.
- `verify` runs the plugin's Maven Invoker fixtures in addition to unit tests. `test` and `package` do not provide that coverage. `install` also runs them; `-DskipTests` alone does not skip Invoker. Library CI runs them explicitly through `verify` on every matrix leg.
- Invoker keeps an isolated `target/local-repo`, cached separately from `~/.m2/repository`. Never cache this build's installed `com.github.ulisesbocchio` artifacts or fixture workspaces. Nested Maven invocations have a 180-second timeout; investigate rate limits/timeouts rather than deleting fixtures or silently retrying.
- Library CI passes `-Dinvoker.offline=true`: the outer build and Invoker preparation still resolve dependencies online, while child Maven builds use the isolated repository and cached file fallback. If a new fixture needs another external artifact, prepare it explicitly rather than silently skipping the fixture or relying on network access in every child process.
- To exercise a paired samples checkout against this exact library:

```sh
mvn -B -ntp install
LIBRARY_VERSION=$(mvn -q -DforceStdout help:evaluate -Dexpression=project.version)
mvn -B -ntp -f ../jasypt-spring-boot-samples/pom.xml test "-Djasypt.spring.boot.version=$LIBRARY_VERSION"
```

- Do not skip tests to report a passing build. Report exact commands, JDK, failures, skipped checks, and any dependency/network blockers.
- There is no root `build.sh` or Maven wrapper in this checkout. Do not invent formatter/linter commands; inspect project configuration first.

## Pull requests, multi-version trunks, and release notes
This repository maintains multiple release trunks (`master` for `7.x`, `support/6.x` for `6.x`, `support/4.x` for `4.x`). See `docs/reference/release-and-versioning.md` for full details.

GitHub release notes combine curated `CHANGELOG.md` entries (extracted via `scripts/extract-release-notes.py`) with `gh release create` / `.github/release.yml` categorized PR lists. Every PR title, label, and `CHANGELOG.md` entry directly controls the published changelog:

- **Title**: Write a clear, concise, user-facing PR title describing the change (avoid vague titles or internal-only jargon — the PR title becomes the release-notes bullet).
- **Breaking Changes**: Any breaking API, behavior, default, or dependency change MUST:
  1. Carry the `breaking-change` label,
  2. Fill out the `## Breaking Changes` section in `.github/pull_request_template.md` with before/after migration steps, and
  3. Add a bullet under `## [Unreleased]` → `### ⚠️ Breaking Changes` in `CHANGELOG.md`.
- **Labels**: Always apply the matching release-note label(s) from `.github/release.yml` when opening or updating a PR (GitHub places each PR in the first matching category):
  - `breaking-change` — ⚠️ Breaking Changes
  - `security` — 🔒 Security (security fixes and cryptographic hardening)
  - `feature` or `enhancement` — 🚀 New Features & Enhancements
  - `bug` or `spring cloud refresh` — 🐛 Bug Fixes
  - `performance` — ⚡ Performance (measured improvements)
  - `doc update` — 📚 Documentation
  - `ci` or `dependencies` — 🧰 CI & Build
  - `ignore-for-release` — Exclude internal/noise PRs from release notes
  - Unlabeled PRs fall into `Other Changes`; do not leave user-facing PRs unlabeled.
- **`@since` & `Since` Versioning**:
  - Every new public class, SPI interface, public method, and configuration property (`JasyptEncryptorConfigurationProperties`) MUST include a `@since <version>` Javadoc tag (also exposed to IDE tooltips by `spring-boot-configuration-processor`).
  - Every new property, CLI flag, Maven goal, Gradle task, or how-to guide MUST include its `Since` version in `docs/reference/` and its guide header.
- **Structure**: Follow `.github/pull_request_template.md` with `## Summary`, `## Breaking Changes`, `## Compatibility / Migration`, `## Validation`, and `## Documentation & Versioning Checklist`.
- **Release-notes preview**: Before cutting a release from `master` or `support/<major>.x`, preview both curated and auto-generated notes:
  ```sh
  python3 scripts/extract-release-notes.py --version <version> --fallback-unreleased
  gh api repos/ulisesbocchio/jasypt-spring-boot/releases/generate-notes \
    -f tag_name="jasypt-spring-boot-parent-<version>" \
    -f target_commitish=<branch> --jq .body
  ```

## Documentation structure and maintenance
Documentation follows Diátaxis strictly under `docs/`:
- `docs/tutorials/` — single safe opinionated walkthrough (no forks or migration caveats).
- `docs/how-to/` — small, example-first, task-oriented recipes (~80–150 lines each). Every encryption-flavor guide must cover the complete loop: **Key Setup → Encrypt Properties (CLI / Maven / Gradle) → Spring Boot Configuration → Retrieve & Decrypt (+ Runnable Sample)**.
- `docs/reference/` — dry, objective lookup tables (`configuration-properties.md`, `cli-and-plugin-commands.md`).
- `docs/migration/` — all version-to-version caveats, dual-read rollout nuances, and deprecation tables (keep these out of happy-path how-to guides).
- `docs/explanation/` — architecture internals and security tradeoffs.
- Run `python3 scripts/verify-docs.py` whenever editing Markdown docs or CLI flags to verify single-line relative Markdown links, reference-link definitions, strict GitHub heading anchors, and CLI flag parity against `JasyptCli.java`.

## Security and change discipline
- Never print, commit, or copy real passwords, private keys, tokens, or decrypted configuration values. Use synthetic test fixtures and environment/secret-store inputs.
- Sample runners and decrypt goals can print plaintext by design. Plugin conversion logs omit input/replacement values, but Maven's own verbose diagnostics and command-line arguments can still expose secrets. Use synthetic fixtures for debugging and do not claim all `mvn -X` output is value-safe.
- Do not run mutating encryption goals against user configuration without explicit approval; use disposable fixture copies.
- Preserve module boundaries, public APIs, configuration names, and encryption defaults. Update relevant tests and public documentation for intentional behavior changes.
- Do not deploy, publish, trigger a release, commit, or push unless explicitly requested. Read release workflow configuration before any release work.
- Finish with a concise summary of changes and actual validation. Never describe unrun tests as passing.
