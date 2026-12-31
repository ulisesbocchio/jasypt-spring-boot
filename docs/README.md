# Documentation Index

> **Version:** **`7.2.x` *(current)*** · [Previous Version Docs: `6.2.x`](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/6.x/docs/README.md) · [`5.0.x`](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/jasypt-spring-boot-parent-5.0.0) · [`4.0.x` (Boot 3)](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/4.x) · [`3.0.x` (Boot 2)](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/jasypt-spring-boot-parent-3.0.5) · [Samples by Version](https://github.com/ulisesbocchio/jasypt-spring-boot-samples#version-compatibility--branches)

Documentation is organized by **what you are trying to do** (following [Diátaxis](https://diataxis.fr/)):

---

## Tutorials *(Learn by doing — one clear path)*

- [Your First Encrypted Spring Boot App](tutorials/first-encrypted-app.md) — 5-minute end-to-end walkthrough from installing the CLI to writing a passing `@SpringBootTest`.

---

## How-To Guides *(Small, self-contained recipes)*

### CLI & Encryption Tooling
- [Install the `jasypt` CLI](how-to/install-cli.md) — Homebrew (`brew install ulisesbocchio/tap/jasypt`), `install.sh` with automatic SHA-256 verification, direct GitHub Releases / Maven Central download, and JBang.
- [Encrypt Files, Rotate Keys & Load Properties](how-to/encrypt-files-and-rotate-keys.md) — In-place file encryption (`DEC(...)` → `ENC(...)`), `reencrypt` key rotation, `base64:` values containing `)`, and Maven `jasypt:load`.
- [Audit Ciphertexts, CycloneDX CBOM & Runtime Hygiene](how-to/audit-and-cbom-inspection.md) — Zero-key `jasypt inspect`, CycloneDX 1.6 CBOM generation, `--fail-on` CI gates, `stdin`/`file` secret inputs, Actuator sanitization, `cache-mode`, and `quantum-safe-only`.

### Encryption Modes *(Key Setup → Encrypt → Configure → Retrieve & Decrypt)*
- [Use `JSB\x03`: `XAES-256-GCM`, `Argon2id`, Live Key Rings & Post-Quantum `ML-KEM` (`7.2.0+`)](how-to/jsb3-keyring-argon2-and-pqc.md) — Agile `JSB\x03` envelope, zero-downtime `keys.<kid>.*` rotation rings, clean-room RFC 9106 `Argon2id`, CNSA 2.0 `ML-KEM-1024` / PQ-T hybrid, and compact two-tier `wrapped-dek`.
- [Encrypt with AES-256-GCM (256-Bit Key)](how-to/encrypt-with-aes-gcm-key.md) — **Recommended** for production & CI/CD.
- [Encrypt with AES-256-GCM (Password)](how-to/encrypt-with-aes-gcm-password.md) — **Default in `7.0+`** for `jasypt.encryptor.password` (authenticated encryption from a passphrase).
- [Encrypt with Asymmetric RSA & Hybrid Keys (PEM / DER)](how-to/encrypt-with-asymmetric-rsa.md) — Public-key encryption in dev/CI, private-key decryption in production (OAEP-SHA256 + authenticated hybrid v2 by default in `7.0+`).
- [Encrypt with Password-Based Encryption (PBE)](how-to/encrypt-with-pbe-password.md) — Classic Jasypt-compatible password mode (`algorithm: PBEWITHHMACSHA512ANDAES_256`, opt-in in `7.0+`).

### Spring Boot Integration & Customization
- [Choose an Integration Mode](how-to/integration-modes.md) — Starter vs `@EnableEncryptableProperties` vs `@EncryptablePropertySource` vs `StandardEncryptableEnvironment`.
- [Register a Custom `StringEncryptor`](how-to/custom-encryptor.md) — Zero-Spring crypto SPI (`com.ulisesbocchio.jasyptspringboot.crypto`), optional legacy `jasypt-spring-boot-jasypt-compat` bridge, and early-lifecycle rules.
- [Custom Delimiters, Embedded YAML (`decrypt-embedded`), Detector & Resolver](how-to/custom-delimiters-and-resolvers.md) — Custom prefix/suffix, Redisson multi-line YAML fragments, and custom SPI beans.
- [Filter Properties, Skip Sources, Proxy Mode & `early=true`](how-to/filtering-and-proxy-mode.md) — Controlling which properties and sources get decrypted.
- [Spring Cloud & Kubernetes Runtime Refresh](how-to/spring-cloud-and-kubernetes-refresh.md) — `/actuator/refresh`, `@RefreshScope`, Spring Cloud Config, and Kubernetes ConfigMaps.
- [Logging System Reset & GraalVM Native Image](how-to/logging-and-native-image.md) — `reset-logging-system`, JUL/Liquibase bridges, AOT hints, and JCA providers.

---

## Reference *(Objective lookup tables)*

- [Configuration Properties Reference](reference/configuration-properties.md) — Every `jasypt.encryptor.*` property, default value, `Since` version, and key-precedence rule.
- [CLI Flags, Maven Goals & Gradle Tasks](reference/cli-and-plugin-commands.md) — Complete flag, goal, DSL, and `Since` version reference.
- [Release, Branching & Multi-Version Policy](reference/release-and-versioning.md) — Maintenance trunks (`master`, `support/*.x`), breaking-change release notes, and `@since` policy.
- [Changelog (`CHANGELOG.md`)](../CHANGELOG.md) — Full version history with explicit `⚠️ Breaking Changes` sections.

---

## Migration & Upgrading

- [Upgrading to `7.0.0` (From `6.x`)](migration/upgrading-to-7.0.md) — Zero `org.jasypt` core dependency, `jasypt-spring-boot-jasypt-compat` bridge, `AES-256-GCM` & hardened RSA defaults, and removed `6.2.0` deprecations.
- [Preparing for `7.0.0` (Starting in `6.2+`)](migration/preparing-for-7.0.md) — Incremental preparation steps for teams still on `6.2.x`.
- [Upgrading to `6.x` (From `5.x` or `4.x`)](migration/upgrading-to-6.x.md) — Handling `CVE-2026-9370` iteration changes and Spring Boot 4 migration.

---

## Explanation *(Background & design)*

- [Architecture & Security Tradeoffs](explanation/architecture-and-security.md) — How property-source decoration works, caching, `jasypt-spring-boot-crypto`, and mode security tradeoffs.

---

## Module READMEs

- [`jasypt-cli`](../jasypt-cli/README.md) — Standalone command-line tool
- [`jasypt-maven-plugin`](../jasypt-maven-plugin/README.md) — Maven plugin goals & `jasypt:load`
- [`jasypt-gradle-plugin`](../jasypt-gradle-plugin/README.md) — Gradle plugin DSL & tasks
- [`jasypt-spring-boot-crypto`](../jasypt-spring-boot-crypto/README.md) — Standalone zero-Spring Java crypto library
- [`jasypt-spring-boot-jasypt-compat`](../jasypt-spring-boot-jasypt-compat/README.md) — Optional `7.0+` bridge for legacy `org.jasypt.encryption.StringEncryptor` beans

---

[← Back to Project README](../README.md)
