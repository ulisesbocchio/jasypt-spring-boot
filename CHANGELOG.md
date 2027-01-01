# Changelog

All notable changes to `jasypt-spring-boot` are documented in this file.

The format follows [Keep a Changelog 1.1.0](https://keepachangelog.com/en/1.1.0/) and [Semantic Versioning](https://semver.org/spec/v2.0.0.html). Breaking changes are highlighted explicitly at the top of every release that introduces them, together with migration instructions.

> **Multi-Version Maintenance Trunks:** Active development runs on [`master`](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/master) (`7.x`). Maintenance trunks live on `support/<major>.x` branches (e.g., [`support/6.x`](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/6.x), [`support/4.x`](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/4.x)) — see [Release & Multi-Version Policy](docs/reference/release-and-versioning.md).

---

## [Unreleased]


---

## [7.3.0] - 2027-01-01
### Added
- **Unified `JSB\x03` (`0x20`) Cloud KMS & HashiCorp Vault Transit envelope encryption:**
  - Added vendor-agnostic `KmsKeyWrapper` SPI and `KmsEnvelopeEncryptor` (`XAES-256-GCM` payload, authenticated header/providerId/kid/wrappedDek AAD, bounded LRU + TTL unwrapped-DEK cache with zeroing on eviction/close) in `jasypt-spring-boot-crypto` with zero third-party runtime dependencies, plus zero-key `CiphertextInspector` / CycloneDX 1.6 CBOM decoding for `0x20` envelopes.
  - Added four optional zero-bloat Spring Boot starter modules — `jasypt-spring-boot-kms-aws` (AWS KMS SDK v2), `jasypt-spring-boot-kms-gcp` (Google Cloud KMS), `jasypt-spring-boot-kms-azure` (Azure Key Vault Keys + `DefaultAzureCredential`), and zero-extra-dependency `jasypt-spring-boot-vault-transit` (pure JDK 17 `HttpClient` with HTTPS enforcement and path validation) — each composing seamlessly with `jasypt.encryptor.wrapped-dek` and safe `EnvCopy` property binding.
- **Early vendor `ConfigData` bootstrap decryption (`jasypt.encryptor.early=true`):** Registered `EarlyEncryptablePropertiesBootstrapRegistryInitializer` and `EarlyEncryptablePropertiesBindHandler` via `META-INF/spring.factories` (`BootstrapRegistryInitializer`) so `ENC(...)` values are decrypted during Spring Boot `ConfigDataLocationResolver` binding (such as Nacos, Consul, and Vault) while respecting source precedence, typed conversion recovery (`Integer`, `Duration`, `char[]`, custom converters), `jasypt.encryptor.*` exclusion, `EncryptablePropertyFilter` (including original camelCase and env-var keys), `skip-property-sources`, and `decrypt-embedded`.

### Documentation
- **Encryption Primer & Mode Reference (#522):** Added `jasypt-spring-boot-crypto/ENCRYPTION-PRIMER.md`, split `README.md` into clear Symmetric vs. Asymmetric mode tables with defaults and `JSB\x03` `suite` explanations.
- **Early `ConfigData`, Cloud KMS / Vault & Spring Architecture Guides (#525):** Expanded `docs/how-to/filtering-and-proxy-mode.md` (Section 4), `docs/how-to/cloud-kms-and-vault-envelopes.md`, and all four optional KMS/Vault module READMEs (when to use each starter, cloud auth chains & IAM roles, zero-wiring auto-configuration & custom bean escape hatches, lifecycle), and expanded `docs/explanation/architecture-and-security.md` with the Spring Boot 4 startup timeline, a complete map of Spring classes registered/extended by the library, and a walkthrough of `EarlyEncryptablePropertiesBootstrapRegistryInitializer` / `EarlyEncryptablePropertiesBindHandler`.


---

## [7.2.1] - 2026-12-31
### Security
- **Embedded-fragment boundary placeholder hardening (`GHSA-24pg-x5hq-7v4j`, #519):** Fixed cross-boundary placeholder collisions in `DefaultPropertyResolver` under `jasypt.encryptor.property.decrypt-embedded=true` when decrypted values end with `\` or `$`, contain unclosed `${`, or collapse via empty secrets adjacent to template placeholders; chained encrypted lookups across trailing escapes decrypt cleanly. Thanks to `@harshkumarse92-ship-it` for the responsible disclosure.
- **AES-GCM IV generator hardening (#521):** `SimpleGCMByteEncryptor` now explicitly rejects `FixedByteArrayIvGenerator`, `NoIvGenerator`, and any non-plain-IV `IvGenerator` before encryption.
- **Security policy & CodeQL workflow hardening (#518, #521):** Added `SECURITY.md`, migrated CodeQL to `.github/workflows/codeql.yml` + `.github/codeql/codeql-config.yml` (manual production-only Java build + test exclusions), and hardened `jasypt-spring-boot-samples` CI checkout against cache poisoning (`CWE-349`).

### Changed
- **Automated documentation version parity (#516):** Synced all documentation version snippets and added `scripts/sync-doc-versions.py` verification + release-time promotion to `verify-docs.py` and `release.yml`.

---

## [7.2.0] - 2026-12-30

### Security
- **Unified `JSB\x03` agile cryptographic envelope (`jasypt-spring-boot-crypto`, zero third-party runtime dependencies):** Self-describing binary wire format supporting authenticated `kid` key-ID routing, suite agility, and six suites (`jasypt.encryptor.suite`):
  - `xaes-256-gcm` (`0x01`): Pure JDK 17 C2SP `XAES-256-GCM` with 192-bit random nonces (immune to 96-bit GCM nonce-collision limits).
  - `argon2id-xaes-256-gcm` (`0x02`): Clean-room pure JDK 17 RFC 9106 `Argon2id` (OWASP default `19456` KiB, `t=2`, `p=1`) + `XAES-256-GCM` with untrusted-header DoS ceilings (`max-memory-kib=65536`, `max-iterations=10`, `max-parallelism=4`).
  - `pbkdf2-xaes-256-gcm` (`0x03`): `PBKDF2-HMAC-SHA256/512` + `XAES-256-GCM`.
  - `ml-kem-1024` (`0x10`): CNSA 2.0 pure Post-Quantum `ML-KEM-1024` + `HKDF-SHA-384` + `AES-256-GCM`.
  - `x25519-ml-kem-768` (`0x11`): PQ/T Hybrid `X25519` + `ML-KEM-768` + `HKDF-SHA-256` + `AES-256-GCM`.
  - `p384-ml-kem-1024` (`0x12`): CNSA 2.0 PQ/T Hybrid `P-384` + `ML-KEM-1024` + `HKDF-SHA-384` + `AES-256-GCM`.
  - Adaptive `KemBridge` runs Post-Quantum `ML-KEM` natively with zero dependencies on Java 24/25+ (OpenJDK JEP 496) and automatically routes to optional `org.bouncycastle:bcprov-jdk18on >= 1.79` when present on Java 17/21.
- **Full `JSB\x03` zero-key inspection & CycloneDX 1.6 CBOM support:** `CiphertextInspector` decodes all six `JSB\x03` wire suites, extracts `kid` and Argon2id/PBKDF2 work factors without keys or decryption, and emits CycloneDX 1.6 CBOM components with `primitive: "kem"` / `"ae"` and NIST quantum security levels (`3` / `5`).

### Added
- **Live multi-key rotation rings (`KeyRingStringEncryptor`):** Configure `jasypt.encryptor.active-key-id` and `jasypt.encryptor.keys.<kid>.*` for zero-downtime key rotation with $O(1)$ `kid` header dispatch and automatic fallback to top-level legacy settings for non-`JSB\x03` ciphertexts.
- **Two-tier SOPS-style shared DEK mode (`WrappedDekStringEncryptor`):** Configure `jasypt.encryptor.wrapped-dek` to wrap a 256-bit DEK once with a Post-Quantum KEM (or key ring) master encryptor while keeping per-property ciphertexts compact (~116-char `XAES-256-GCM`).
- **CLI, Maven & Gradle parity for `7.2.0`:** Added `jasypt keygen`, `jasypt wrap-dek`, `mvn jasypt:keygen`, `./gradlew jasyptKeygen`, and full `--suite`, `--key-id`, `--active-key-id`, `--pq-*`, `--wrapped-dek`, and `--argon2-*` options (private & symmetric keys written atomically with `0600` POSIX permissions and symlink refusal).
- How-to guide [`docs/how-to/jsb3-keyring-argon2-and-pqc.md`](docs/how-to/jsb3-keyring-argon2-and-pqc.md) covering `XAES-256-GCM`, `Argon2id`, live rotation rings, Post-Quantum `ML-KEM`, and compact `wrapped-dek` deployments.

---

## [7.1.0] - 2026-12-30

### Security
- **Zero-key cryptographic inspection & CycloneDX 1.6 CBOM (`jasypt inspect`, `mvn jasypt:inspect`, `./gradlew jasyptInspect`):** Inspects `ENC(...)` wire headers without keys or plaintext decryption, emits text/JSON/CycloneDX 1.6 CBOM reports, and enforces CI policy gates (`--fail-on legacy,quantum-vulnerable,unauthenticated,weak-kdf,weak-key,invalid,any`).
- **Actuator `ENC(...)` & encryption-config sanitization (`jasypt.encryptor.sanitize-actuator=true` by default):** Auto-configures `EncryptablePropertySanitizingFunction` when Spring Boot Actuator is present to mask every `ENC(...)`-backed property (including `${...}` placeholder aliases and relaxed `/actuator/configprops` bindings) as well as all `jasypt.encryptor.*` encryption settings and master secrets in `/actuator/env` and `/actuator/configprops` regardless of property name.
- **Secret-hygiene hardening:** Added `@ToString.Exclude` to all secret fields in `JasyptEncryptorConfigurationProperties`, `SimpleGCMConfig`, and `SimpleAsymmetricConfig`; stopped logging `bean.toString()` in `DefaultLazyEncryptor`; redacted `originalValue`/`resolvedValue` from `DefaultPropertyResolver` `DecryptionException` messages across all modes.
- **Cryptographic tightening & policy controls:** Added 12-byte GCM IV validation and opt-in raw AES-GCM minimum key length enforcement (`jasypt.encryptor.gcm-min-key-bits`, `0` by default in `7.1.x` for backwards compatibility with existing 128/192-bit keys; set to `256` or enable `quantum-safe-only=true` to enforce 256-bit keys; HSM non-extractable keys preserved); added opt-in `jasypt.encryptor.asymmetric-reject-v1-hybrid=true`, `jasypt.encryptor.gcm-per-encryption-salt=true`, and fail-fast `jasypt.encryptor.quantum-safe-only=true` policy guard.

### Added
- **Bounded plaintext caching (`jasypt.encryptor.cache-mode` & `cache-ttl`):** Supports `MEMORY` (default), `TTL` (time-bounded, default `PT5M`), and `NONE` (zero heap retention) via `CachePolicy`.
- **Secret-safe CLI & plugin inputs:** Added `--value-stdin`, `--value-env`, `--password-stdin`, `--password-file`, `--old-password-stdin`, `--old-password-file`, `--gcm-secret-key-password-stdin`, and `--gcm-secret-key-password-file` in `jasypt-cli`, plus `passwordEnv` / `valueEnv` parity in `jasypt-maven-plugin` and `passwordFile` / `valueEnv` / `jasyptInspect` parity in `jasypt-gradle-plugin`.
- Multi-version release pipeline (`master` + `support/*.x` trunks) with automatic `--latest` calculation on GitHub Releases and explicit `CHANGELOG.md` breaking-change injection.
- Versioned documentation switcher linking back to `6.2.x`, `5.0.x`, `4.0.x`, and `3.0.x` docs and paired `jasypt-spring-boot-samples` branches/tags.
- Systematic `Since` version metadata across reference tables, how-to guides, Javadoc (`@since`), and Spring Boot configuration metadata.

---

## [7.0.0] - 2026-12-30

### ⚠️ Breaking Changes
- **Removed `org.jasypt:jasypt:1.9.3` from core runtime dependencies:** `jasypt-spring-boot`, `jasypt-spring-boot-starter`, `jasypt-maven-plugin`, `jasypt-cli`, and `jasypt-gradle-plugin` now have **zero** compile/runtime dependency on `org.jasypt:jasypt`.
  - *Migration:* Update custom `StringEncryptor` beans from `org.jasypt.encryption.StringEncryptor` to `com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor`, or add the optional [`jasypt-spring-boot-jasypt-compat`](jasypt-spring-boot-jasypt-compat/README.md) module. Without the compat bridge, registering a legacy `org.jasypt.encryption.StringEncryptor` bean throws `IncompatibleEncryptorBeanException` with an actionable Spring Boot `FailureAnalyzer` report on first encrypted-property lookup.
- **Default password encryption flipped from PBE-CBC to authenticated `AES-256-GCM`:** Setting only `jasypt.encryptor.password` now defaults `jasypt.encryptor.algorithm` to `AES-256-GCM` (`JSB\x02`, `600,000` `PBKDF2WithHmacSHA256` iterations).
  - *Migration:* Upgrade files in place with `jasypt upgrade`, roll out zero-downtime `password-gcm-dual-read=true`, or pin `jasypt.encryptor.algorithm=PBEWITHHMACSHA512ANDAES_256` to keep Jasypt-wire-compatible PBE.
- **Hardened asymmetric RSA defaults:** `asymmetric-algorithm` now defaults to `RSA/ECB/OAEPWithSHA-256AndMGF1Padding`, `asymmetric-hybrid=true`, `asymmetric-strict-hybrid=true`, `asymmetric-hybrid-authenticated=true` (`JASYPT-HYBRID-GCM2\0`, AES-256 DEK + GCM AAD), and `asymmetric-min-key-bits=2048`.
  - *Migration:* Upgrade `6.x` raw-RSA files with `jasypt upgrade`, or pin `asymmetric-algorithm=RSA`, `asymmetric-hybrid=false`, `asymmetric-strict-hybrid=false`, `asymmetric-hybrid-authenticated=false`, `asymmetric-min-key-bits=0` temporarily.
- **`upgrade` default major version changed to `6` and `old-major-version=2` removed:** `jasypt upgrade`, `mvn jasypt:upgrade`, and `./gradlew jasyptUpgrade` now default `old-major-version` to `6` (`3|4|5|6`). Use `reencrypt` with explicit `--old-*` settings for `2.x` values.
- **Removed all `6.2.0`-deprecated APIs & beans:** `EncryptablePropertyResolverConfiguration.envCopy` `@Bean`, `configPropsSingleton` `@Bean`, `@ConditionalOnMissingBean` / `OnMissingBeanCondition`, `BootstrapSpringApplicationListener.getApplicationEnvironmentPreparedEvent()`, `SimpleGCMStringEncryptor(SimpleAsymmetricByteEncryptor)`, `JasyptEncryptorConfigurationProperties.applyDefaultsBeforeVersion5()`, `EncryptionService.getEncryptableProperties()`, and `org.jasypt.*` entries in `JasyptRuntimeHints`.
- **Full Migration Guide:** [`docs/migration/upgrading-to-7.0.md`](docs/migration/upgrading-to-7.0.md)

### Added
- Optional [`jasypt-spring-boot-jasypt-compat`](jasypt-spring-boot-jasypt-compat/README.md) module (`LegacyStringEncryptorBridge`, `JasyptCompatAutoConfiguration`, `JasyptCompatAdapters`) bridging legacy `org.jasypt.encryption.StringEncryptor` beans with bidirectional exception translation.
- `IncompatibleEncryptorBeanException` and Spring Boot `IncompatibleEncryptorBeanFailureAnalyzer` for clear diagnostics when a legacy `org.jasypt` bean is present without the compat bridge.
- `JasyptEncryptorConfigurationProperties.applyDefaultsBeforeVersion7()`.

### Changed
- Upgraded Spring Boot `4.2.0` → `4.2.1`, Spring Cloud `2026.0.0` → `2026.0.1`, Gradle API `8.10` → `8.11.1`, Maven API `3.9.6` → `3.9.16`, and Maven build/release plugins (Java `17` baseline preserved; tested on Java `17`, `21`, and `25`).
- Made `JasyptGradlePluginTest` hermetic with XML-validated plugin-marker POM assertions (`JasyptGradlePluginLiveCentralTest` opt-in via `-Djasypt.test.liveCentral=true`).

---

## [6.2.1] - 2026-12-28

### Added
- Standalone `jasypt` CLI distribution via Homebrew (`brew install ulisesbocchio/tap/jasypt`), auditable `scripts/install.sh` with mandatory SHA-256 verification, GitHub Release executable JAR & tarball assets, and Maven Central publication.
- Instant `--version` / `-V` flag and full symmetric AES-GCM / RSA / PBE CLI option parity.
- Diátaxis documentation architecture (`docs/tutorials/`, `docs/how-to/`, `docs/reference/`, `docs/migration/`, `docs/explanation/`) with automated link & CLI-flag verification (`scripts/verify-docs.py`) and cross-platform Ubuntu/macOS E2E CI (`scripts/test-cli-e2e.sh`).

---

## [6.2.0] - 2026-12-27

### Added
- Zero-Spring, zero-`org.jasypt` [`jasypt-spring-boot-crypto`](jasypt-spring-boot-crypto/README.md) module providing library-owned `StringEncryptor` / `ByteEncryptor` / `SaltGenerator` / `IvGenerator` SPIs, `GeneratorRegistry`, and a clean-room MIT Jasypt-wire-compatible PBE codec.
- Opt-in authenticated `AES-256-GCM` under `jasypt.encryptor.password` (`algorithm=AES-256-GCM`) and zero-downtime `password-gcm-dual-read=true` migration mode.
- Full `old-asymmetric-*` reencrypt parity across Maven, CLI, and Gradle plugins plus `old-major-version=6` upgrade preset.
- Configurable `jasypt.encryptor.gcm-derived-key-cache-size` (default `512`), explicit OAEP-SHA256 `OAEPParameterSpec`, JCA provider routing for asymmetric keys, and HSM/PKCS#11 `Cipher.WRAP_MODE` fallback.

### Deprecated
- Deprecated legacy `envCopy` / `configPropsSingleton` `@Bean`s, `@ConditionalOnMissingBean` / `OnMissingBeanCondition`, `BootstrapSpringApplicationListener.getApplicationEnvironmentPreparedEvent()`, `SimpleGCMStringEncryptor(SimpleAsymmetricByteEncryptor)`, `applyDefaultsBeforeVersion5()`, `EncryptionService.getEncryptableProperties()`, and `old-major-version=2` for removal in `7.0.0`.

---

## [6.1.4] - 2026-12-28

### Security
- Added opt-in hardened asymmetric properties: `asymmetric-strict-hybrid`, `asymmetric-hybrid-authenticated` (`JASYPT-HYBRID-GCM2\0`), and `asymmetric-min-key-bits`.
- Added `jasypt.encryptor.gcm-max-decryption-iterations` cap on PBKDF2 iterations accepted from ciphertext headers.
- Restricted key-location loading via `KeyResourceLocations` to local `classpath:` and `file:` resources.

### Added
- Embedded encrypted fragment decryption (`jasypt.encryptor.property.decrypt-embedded=true`) for multi-line values (such as Redisson YAML configs).
- `passwordEnv`, `oldPasswordEnv`, `profile`, and `old*` asymmetric/GCM parity in `jasypt-gradle-plugin` + `AtomicFileWriter` safe file replacement.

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
- Spring Boot `3.5.x` / Java `17+` maintenance line. See [`support/4.x` docs](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/4.x) and [`support/4.x` samples](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/support/4.x).

---

## [3.0.5] - 2022-12-15

### Legacy Line
- Final Spring Boot `2.x` release. See [`jasypt-spring-boot-parent-3.0.5` docs](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/jasypt-spring-boot-parent-3.0.5).

[Unreleased]: https://github.com/ulisesbocchio/jasypt-spring-boot/compare/jasypt-spring-boot-parent-7.3.0...master
[7.3.0]: https://github.com/ulisesbocchio/jasypt-spring-boot/compare/jasypt-spring-boot-parent-7.2.1...jasypt-spring-boot-parent-7.3.0
[7.2.1]: https://github.com/ulisesbocchio/jasypt-spring-boot/compare/jasypt-spring-boot-parent-7.2.0...jasypt-spring-boot-parent-7.2.1
[7.2.0]: https://github.com/ulisesbocchio/jasypt-spring-boot/compare/jasypt-spring-boot-parent-7.1.0...jasypt-spring-boot-parent-7.2.0
[7.1.0]: https://github.com/ulisesbocchio/jasypt-spring-boot/compare/jasypt-spring-boot-parent-7.0.0...jasypt-spring-boot-parent-7.1.0
[7.0.0]: https://github.com/ulisesbocchio/jasypt-spring-boot/compare/jasypt-spring-boot-parent-6.2.1...jasypt-spring-boot-parent-7.0.0
[6.2.1]: https://github.com/ulisesbocchio/jasypt-spring-boot/compare/jasypt-spring-boot-parent-6.2.0...jasypt-spring-boot-parent-6.2.1
[6.2.0]: https://github.com/ulisesbocchio/jasypt-spring-boot/compare/jasypt-spring-boot-parent-6.1.4...jasypt-spring-boot-parent-6.2.0
[6.1.4]: https://github.com/ulisesbocchio/jasypt-spring-boot/compare/jasypt-spring-boot-parent-6.1.3...jasypt-spring-boot-parent-6.1.4
[6.1.1]: https://github.com/ulisesbocchio/jasypt-spring-boot/compare/jasypt-spring-boot-parent-6.1.0...jasypt-spring-boot-parent-6.1.1
[6.1.0]: https://github.com/ulisesbocchio/jasypt-spring-boot/compare/jasypt-spring-boot-parent-6.0.0...jasypt-spring-boot-parent-6.1.0
[6.0.0]: https://github.com/ulisesbocchio/jasypt-spring-boot/compare/jasypt-spring-boot-parent-5.0.0...jasypt-spring-boot-parent-6.0.0
[5.0.0]: https://github.com/ulisesbocchio/jasypt-spring-boot/compare/jasypt-spring-boot-parent-4.0.4...jasypt-spring-boot-parent-5.0.0
[4.0.4]: https://github.com/ulisesbocchio/jasypt-spring-boot/compare/jasypt-spring-boot-parent-4.0.3...jasypt-spring-boot-parent-4.0.4
[3.0.5]: https://github.com/ulisesbocchio/jasypt-spring-boot/compare/jasypt-spring-boot-parent-3.0.4...jasypt-spring-boot-parent-3.0.5
