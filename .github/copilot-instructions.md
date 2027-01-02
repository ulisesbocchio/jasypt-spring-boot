# GitHub Copilot instructions (JetBrains IntelliJ)

This repo is a multi-module Maven build.

- Java: 17 (code should compile on Java 17).
- Frameworks: Spring Boot 4.2.x (minimum supported: 4.0), Spring Cloud 2026.0.x, Jasypt 1.9.3.
- Prefer BOM-managed dependency versions from the parent `pom.xml`; avoid adding new dependencies unless necessary.
- Preserve module boundaries (`jasypt-spring-boot`, `jasypt-spring-boot-starter`, `jasypt-maven-plugin`, `jasypt-cli`, `jasypt-gradle-plugin`); don’t move code across modules unless required.
- Keep public API stable: prefer additive changes, avoid breaking signatures/behavior without tests and docs updates.
- Testing: use JUnit 5; prefer existing test utilities already used in the project.
- Security: never log secrets (passwords, private keys, or decrypted property values).
- Pull requests & release notes: follow `.github/pull_request_template.md` (`Summary`, `Compatibility / Migration`, `Validation`), write a clear user-facing PR title, and apply the appropriate label from `.github/release.yml` (`breaking-change`, `security`, `feature`/`enhancement`, `bug`, `performance`, `doc update`, `ci`/`dependencies`, or `ignore-for-release`) so `gh release create --generate-notes` categorizes the PR accurately. See `AGENTS.md` for full guidance.

Module notes:

- jasypt-spring-boot: core library that wraps Spring `PropertySource` so `ENC(...)` values decrypt transparently; keep Spring bootstrapping listeners (`META-INF/spring.factories`) intact.
- jasypt-spring-boot-starter: starter wiring for auto-configuration + Spring Cloud bootstrap; keep metadata files (`spring.factories`, `AutoConfiguration.imports`) consistent with class names and keep tests green.
- jasypt-maven-plugin: Maven plugin goals (encrypt/decrypt/encrypt-value/decrypt-value/reencrypt/upgrade/load/inspect/keygen); keep goal names/parameters stable and keep plugin lightweight (no logback/log4j).

For deeper module-specific guidance, see:
- `.github/copilot-jasypt-spring-boot.md`
- `.github/copilot-jasypt-spring-boot-starter.md`
- `.github/copilot-jasypt-maven-plugin.md`
