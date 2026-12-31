# Changelog (`support/6.x` Maintenance Trunk)

All notable changes to the `6.x` maintenance line of `jasypt-spring-boot` are documented in this file.

The format follows [Keep a Changelog 1.1.0](https://keepachangelog.com/en/1.1.0/) and [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

> **Multi-Version Maintenance Trunk:** This branch (`support/6.x`) tracks security and bug-fix releases for `6.2.x` (Spring Boot `4.0+`, transitional line with `org.jasypt` still on classpath). Active feature development runs on [`master`](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/master) (`7.x`). See [Release & Multi-Version Policy](https://github.com/ulisesbocchio/jasypt-spring-boot/blob/master/docs/reference/release-and-versioning.md).

---

## [Unreleased]

---

## [6.2.2] - 2026-12-31

### Security
- **Embedded-fragment boundary placeholder hardening (`GHSA-24pg-x5hq-7v4j`, #520):** Backported the `DefaultPropertyResolver` fix for `jasypt.encryptor.property.decrypt-embedded=true` preventing cross-boundary placeholder collisions with trailing `\` or `$`, unclosed `${`, adjacent secrets, and empty-secret collapses, while preserving chained encrypted lookups. Thanks to `@harshkumarse92-ship-it` for the responsible disclosure.

### Changed
- Enabled multi-version CI and Maven Central / GitHub Release automation on the `support/6.x` maintenance trunk (`--latest=false` when `7.x` is higher, paired with `jasypt-spring-boot-samples@support/6.x`).

---

## [6.2.1] - 2026-12-28

### Added
- Standalone `jasypt` CLI distribution via Homebrew (`brew install ulisesbocchio/tap/jasypt`), auditable `scripts/install.sh` with mandatory SHA-256 verification, GitHub Release executable JAR & tarball assets, and Maven Central publication.
- Instant `--version` / `-V` flag and full symmetric AES-GCM / RSA / PBE CLI option parity.
- Diátaxis documentation architecture (`docs/tutorials/`, `docs/how-to/`, `docs/reference/`, `docs/migration/`, `docs/explanation/`) with automated link & CLI-flag verification (`scripts/verify-docs.py`) and cross-platform Ubuntu/macOS E2E CI (`scripts/test-cli-e2e.sh`).

---

## [6.2.0] - 2026-12-27

### Added
- Zero-Spring, zero-`org.jasypt` `jasypt-spring-boot-crypto` module providing library-owned `StringEncryptor` / `ByteEncryptor` / `SaltGenerator` / `IvGenerator` SPIs, `GeneratorRegistry`, and a clean-room MIT Jasypt-wire-compatible PBE codec.
- Opt-in authenticated `AES-256-GCM` under `jasypt.encryptor.password` (`algorithm=AES-256-GCM`) and zero-downtime `password-gcm-dual-read=true` migration mode.
- Full `old-asymmetric-*` reencrypt parity across Maven, CLI, and Gradle plugins plus `old-major-version=6` upgrade preset.

### Deprecated
- Deprecated legacy `envCopy` / `configPropsSingleton` `@Bean`s, `@ConditionalOnMissingBean` / `OnMissingBeanCondition`, `BootstrapSpringApplicationListener.getApplicationEnvironmentPreparedEvent()`, `SimpleGCMStringEncryptor(SimpleAsymmetricByteEncryptor)`, `applyDefaultsBeforeVersion5()`, `EncryptionService.getEncryptableProperties()`, and `old-major-version=2` for removal in `7.0.0`.

---

## [6.1.4] - 2026-12-28

### Security
- Added opt-in hardened asymmetric properties: `asymmetric-strict-hybrid`, `asymmetric-hybrid-authenticated` (`JASYPT-HYBRID-GCM2\0`), and `asymmetric-min-key-bits`.
- Added `jasypt.encryptor.gcm-max-decryption-iterations` cap on PBKDF2 iterations accepted from ciphertext headers.
- Restricted key-location loading via `KeyResourceLocations` to local `classpath:` and `file:` resources.

### Added
- Embedded encrypted fragment decryption (`jasypt.encryptor.property.decrypt-embedded=true`) for multi-line values.

---

## [6.1.1] - 2026-12-24

### Added
- `jasypt-gradle-plugin` (`com.github.ulisesbocchio.jasypt`) with `jasyptEncrypt`, `jasyptDecrypt`, `jasyptEncryptValue`, `jasyptDecryptValue`, `jasyptReencrypt`, and `jasyptUpgrade` tasks.

---

## [6.1.0] - 2026-12-23

### Added
- Standalone `jasypt-cli` module (`encrypt`, `decrypt`, `encrypt-value`, `decrypt-value`, `reencrypt`, `upgrade`).

---

## [6.0.0] - 2026-12-06

### ⚠️ Breaking Changes
- **Strengthened PBKDF2 defaults (CVE-2026-9370):** Default `key-obtention-iterations` increased from `1000` to `210000` (`PBEWITHHMACSHA512ANDAES_256`) / `600000` (other PBKDF2 algorithms), and password-based AES-GCM switched to per-ciphertext `JSB\x02` salted headers.
  - *Migration:* See [`docs/migration/upgrading-to-6.x.md`](docs/migration/upgrading-to-6.x.md) (`jasypt upgrade --old-major-version 5` or `key-obtention-iterations=1000` / `gcm-legacy-decryption=true`).

### Added
- Early property wrapping (`jasypt.encryptor.early`) and `5.x` upgrade preset (`mvn jasypt:upgrade -Djasypt.plugin.old.major-version=5`).

---

## [5.0.0] - 2026-12-05

### ⚠️ Breaking Changes
- **Spring Boot 4.0+ baseline:** Upgraded to Spring Boot 4 / Spring Framework 7 (`4.x` maintenance line remains available for Spring Boot 3.5).
- **`DynamicValuesPropertySource` skipped by default:** `@DynamicPropertySource` / `DynamicPropertyRegistrar` values remain undecrypted unless explicitly configured.

---

## [4.0.4] - 2026-01-25

### Maintenance Line (`support/4.x`)
- Spring Boot `3.5.x` / Java `17+` maintenance line. See [`support/4.x` docs](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/4.x).

---

## [3.0.5] - 2022-12-15

### Legacy Line
- Final Spring Boot `2.x` release.

[Unreleased]: https://github.com/ulisesbocchio/jasypt-spring-boot/compare/jasypt-spring-boot-parent-6.2.2...support/6.x
[6.2.2]: https://github.com/ulisesbocchio/jasypt-spring-boot/compare/jasypt-spring-boot-parent-6.2.1...jasypt-spring-boot-parent-6.2.2
[6.2.1]: https://github.com/ulisesbocchio/jasypt-spring-boot/compare/jasypt-spring-boot-parent-6.2.0...jasypt-spring-boot-parent-6.2.1
[6.2.0]: https://github.com/ulisesbocchio/jasypt-spring-boot/compare/jasypt-spring-boot-parent-6.1.4...jasypt-spring-boot-parent-6.2.0
[6.1.4]: https://github.com/ulisesbocchio/jasypt-spring-boot/compare/jasypt-spring-boot-parent-6.1.3...jasypt-spring-boot-parent-6.1.4
[6.1.1]: https://github.com/ulisesbocchio/jasypt-spring-boot/compare/jasypt-spring-boot-parent-6.1.0...jasypt-spring-boot-parent-6.1.1
[6.1.0]: https://github.com/ulisesbocchio/jasypt-spring-boot/compare/jasypt-spring-boot-parent-6.0.0...jasypt-spring-boot-parent-6.1.0
[6.0.0]: https://github.com/ulisesbocchio/jasypt-spring-boot/compare/jasypt-spring-boot-parent-5.0.0...jasypt-spring-boot-parent-6.0.0
[5.0.0]: https://github.com/ulisesbocchio/jasypt-spring-boot/compare/jasypt-spring-boot-parent-4.0.4...jasypt-spring-boot-parent-5.0.0
[4.0.4]: https://github.com/ulisesbocchio/jasypt-spring-boot/compare/jasypt-spring-boot-parent-4.0.3...jasypt-spring-boot-parent-4.0.4
[3.0.5]: https://github.com/ulisesbocchio/jasypt-spring-boot/compare/jasypt-spring-boot-parent-3.0.4...jasypt-spring-boot-parent-3.0.5
