<div align="center">

# jasypt-spring-boot

**Transparent encryption for Spring Boot 4 property sources (`ENC(...)`) — Password-Based, Authenticated AES-256-GCM, and Asymmetric RSA / Hybrid v2.**

[![Java CI](https://github.com/ulisesbocchio/jasypt-spring-boot/actions/workflows/maven.yml/badge.svg?branch=master)](https://github.com/ulisesbocchio/jasypt-spring-boot/actions/workflows/maven.yml?query=branch%3Amaster)
[![Maven Central](https://img.shields.io/maven-central/v/com.github.ulisesbocchio/jasypt-spring-boot-starter.svg?style=flat-square)](https://central.sonatype.com/artifact/com.github.ulisesbocchio/jasypt-spring-boot-starter)
[![GitHub Release](https://img.shields.io/github/v/release/ulisesbocchio/jasypt-spring-boot.svg?style=flat-square)](https://github.com/ulisesbocchio/jasypt-spring-boot/releases)
[![Downloads](https://img.shields.io/github/downloads/ulisesbocchio/jasypt-spring-boot/total.svg?style=flat-square)](https://github.com/ulisesbocchio/jasypt-spring-boot/releases)
[![MIT License](https://img.shields.io/badge/license-MIT-blue.svg?style=flat-square)](LICENSE)

[**Quick Start**](#quick-start) · [**Documentation**](docs/README.md) · [**Encryption Modes**](docs/encryption-modes.md) · [**Plugins & CLI**](docs/tooling.md) · [**Migration**](docs/migration.md) · [**Properties Reference**](docs/configuration-reference.md) · [**Samples**](https://github.com/ulisesbocchio/jasypt-spring-boot-samples)

</div>

---

## Table of Contents

- [Why `jasypt-spring-boot`?](#why-jasypt-spring-boot)
- [Requirements & Compatibility](#requirements--compatibility)
- [Quick Start](#quick-start)
- [How It Works](#how-it-works)
- [Documentation Hub](#documentation-hub)
- [What's New in 6.2.0](#whats-new-in-620)
- [Demo Applications](#demo-applications)
- [Support & License](#support--license)

---

## Why `jasypt-spring-boot`?

Keep database passwords, API tokens, and service credentials encrypted in your `application.yml`, `application.properties`, environment variables, and Spring Cloud Config / Kubernetes secrets — and let Spring Boot decrypt them transparently at runtime:

- **Zero boilerplate:** Add `jasypt-spring-boot-starter` and read secrets via `@Value`, `@ConfigurationProperties`, or `Environment` as usual.
- **Three built-in encryption modes:**
  - **Authenticated AES-256-GCM** (raw 256-bit key, `gcm-secret-key-password`, or `6.2.0` opt-in `password` + `algorithm=AES-256-GCM` with zero-downtime `password-gcm-dual-read` migration).
  - **Asymmetric RSA & Hybrid v2** (DER/PEM keys, `OAEPWithSHA-256` with explicit MGF1-SHA256, authenticated v2 hybrid envelopes, 2048-bit key enforcement, JCA provider & HSM wrap/unwrap support).
  - **Password-Based Encryption (PBE)** powered by the clean-room, pure-JDK [`jasypt-spring-boot-crypto`](jasypt-spring-boot-crypto/README.md) module — byte-for-byte wire-compatible with Jasypt 1.9.x ciphertexts.
- **Built for real Spring Boot ecosystems:** Embedded secret decryption (`decrypt-embedded` for Redisson/JSON/YAML values), Spring Cloud `/actuator/refresh` & Kubernetes ConfigMap/Secret reloads, custom SPI beans (`com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor`), and GraalVM AOT hints.
- **Complete tooling:** Official **Maven Plugin** (including `jasypt:load` for downstream Maven plugins), **Gradle Plugin**, and **Standalone CLI** for encrypting, decrypting, rotating (`reencrypt`), and upgrading (`upgrade`) secrets.

---

## Requirements & Compatibility

| `jasypt-spring-boot` | Spring Boot | Spring Cloud | Java |
|---|---|---|---|
| **6.2.x** *(current)* | 4.0, 4.1, 4.2 *(built against 4.2.0)* | 2026.0.0 | 17, 21, 25 |
| **5.0.x** | 4.0, 4.1, 4.2 | 2026.0.0 | 17, 21, 25 |
| **4.0.x** | 3.5 | — | 17+ |

> [!NOTE]
> Versions `5.x` and `6.x` require **Spring Boot 4** (stay on `4.0.x` for Spring Boot 3.5). Upgrading from an older major version? See the [**Upgrading & Migration Guide**](docs/migration.md).

---

## Quick Start

### 1. Add the starter dependency

<details open>
<summary><b>Maven</b></summary>

```xml
<dependency>
    <groupId>com.github.ulisesbocchio</groupId>
    <artifactId>jasypt-spring-boot-starter</artifactId>
    <version>6.2.0</version>
</dependency>
```

</details>

<details>
<summary><b>Gradle (Groovy / Kotlin)</b></summary>

```groovy
// build.gradle
implementation 'com.github.ulisesbocchio:jasypt-spring-boot-starter:6.2.0'
```

```kotlin
// build.gradle.kts
implementation("com.github.ulisesbocchio:jasypt-spring-boot-starter:6.2.0")
```

</details>

### 2. Encrypt a secret

Use the Maven plugin, Gradle plugin, or standalone CLI (`DEC(...)` in files is replaced with `ENC(...)`, or encrypt a single value directly):

```bash
# Maven plugin (single value, authenticated AES-256-GCM)
mvn com.github.ulisesbocchio:jasypt-maven-plugin:6.2.0:encrypt-value \
  -Djasypt.encryptor.password="my-master-password" \
  -Djasypt.encryptor.algorithm="AES-256-GCM" \
  -Djasypt.plugin.value="s3cret-db-password"

# Or Standalone CLI (without exposing the password on the command line)
JASYPT_ENCRYPTOR_PASSWORD="my-master-password" java -jar jasypt-cli-6.2.0-exec.jar encrypt-value \
  --password-env JASYPT_ENCRYPTOR_PASSWORD \
  --algorithm AES-256-GCM \
  --value "s3cret-db-password"
```

### 3. Store `ENC(...)` in `application.yml` and pass the password at runtime

```yaml
# src/main/resources/application.yml
jasypt:
  encryptor:
    algorithm: AES-256-GCM # Recommended authenticated mode (6.2.0+ opt-in; omit for legacy PBE default)

spring:
  datasource:
    password: ENC(SlNC...your-encrypted-value...)
```

```bash
JASYPT_ENCRYPTOR_PASSWORD="my-master-password" java -jar target/my-app.jar
```

> [!TIP]
> **Never commit your master password or private key to Git.** Pass `JASYPT_ENCRYPTOR_PASSWORD` via your secret manager, container environment, or JVM system properties. See [Getting Started](docs/getting-started.md#passing-the-master-password-safely) for all options.

### 4. Inject normally — Spring decrypts transparently

```java
@Service
public class SecretService {

    @Value("${spring.datasource.password}")
    private String dbPassword; // Automatically decrypted!
}
```

---

## How It Works

When the starter (or `@EnableEncryptableProperties`) is active, `jasypt-spring-boot` wraps eligible `PropertySource`s in Spring's `Environment` without changing precedence (skipping `DynamicValuesPropertySource` by default and any sources excluded via `skip-property-sources`):

```mermaid
flowchart LR
    PS["Spring PropertySources<br/>(application.yml, Env, Cloud Config)"] --> W["EncryptablePropertySourceWrapper<br/>(or CGLIB Proxy)"]
    W --> C["CachingResolver<br/>(Raw-Value Cache + Refresh Events)"]
    C --> F{"EncryptablePropertyFilter<br/>(include / exclude regex)"}
    F -- "Excluded" --> RAW["Return Raw Value"]
    F -- "Included" --> D{"EncryptablePropertyDetector<br/>(ENC(...) or Embedded Fragments)"}
    D -- "Not Encrypted" --> RAW
    D -- "Encrypted" --> E["StringEncryptor<br/>(AES-256-GCM / RSA Hybrid / PBE / Custom SPI)"]
    E --> APP["@Value · @ConfigurationProperties · Environment"]
```

---

## Documentation Hub

<a id="customEncryptor"></a><a id="early-property-source-wrapping"></a><a id="using-filters"></a><a id="refreshing-configuration-at-runtime"></a><a id="logging-system-reset"></a><a id="maven-plugin"></a><a id="asymmetric-encryption"></a><a id="aes-256-gcm-encryption"></a><a id="upgrading-encrypted-values-to-60"></a><a id="re-encrypt-existing-values"></a><a id="configuration-properties-reference"></a>

Every feature has a focused guide with copy-pasteable examples:

| Guide | What You'll Learn |
|---|---|
| [**Getting Started**](docs/getting-started.md) | All 4 integration modes (Starter, `@EnableEncryptableProperties`, `@EncryptablePropertySource`, `StandardEncryptableEnvironment` for Logback), safe password injection, demo apps |
| [**Encryption Modes**](docs/encryption-modes.md) | Mode comparison, **Authenticated AES-256-GCM** (key, password, `6.2.0` `password` + `AES-256-GCM` dual-read), **Asymmetric RSA & Hybrid v2** (DER/PEM, OAEP-SHA256, HSM), and **PBE** |
| [**Customization & Advanced Integration**](docs/customization.md) | Custom `StringEncryptor` beans (`6.2.0` zero-Spring SPI & legacy Jasypt), custom delimiters & detectors, `decrypt-embedded`, custom resolvers, regex filters, proxy mode, `early=true`, Spring Cloud & Kubernetes refresh, logging reset, GraalVM AOT hints |
| [**Build Plugins & Standalone CLI**](docs/tooling.md) | Encrypt, decrypt, rotate (`reencrypt`), and upgrade (`upgrade --old-major-version=6`) across Maven, CLI, and Gradle, plus Maven-only `load`, `base64:` marker, and atomic file writes |
| [**Upgrading & Migration Guide**](docs/migration.md) | **Preparing for `7.0.0` (on `6.2.0`)**, upgrading `5.0.x -> 6.x` (CVE-2026-9370, keep-reading & re-encrypting), and upgrading `4.x -> 5.0.0` (Spring Boot 4) |
| [**Configuration Properties Reference**](docs/configuration-reference.md) | Exhaustive table of all `jasypt.encryptor.*` properties, defaults, and key-precedence rules |

### Module READMEs
- [**`jasypt-spring-boot-crypto`**](jasypt-spring-boot-crypto/README.md) — Zero-Spring, zero-`org.jasypt` pure-JDK JCA crypto SPI and clean-room Jasypt-wire-compatible PBE codec.
- [**`jasypt-maven-plugin` & `jasypt-cli`**](jasypt-maven-plugin/README.md) — Complete Maven goal parameters, Invoker behavior, and standalone CLI reference.
- [**`jasypt-gradle-plugin`**](jasypt-gradle-plugin/README.md) — Gradle extension, tasks, environment-variable password options, and re-encrypt/upgrade settings.

---

## What's New in 6.2.0

See the full changelog on [**GitHub Releases**](https://github.com/ulisesbocchio/jasypt-spring-boot/releases). Highlights in `6.2.0`:

- **Zero-Spring Crypto Module & SPI (`jasypt-spring-boot-crypto`):** Clean-room MIT Jasypt-wire-compatible PBE codec and library-owned `com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor` SPI accepted alongside `org.jasypt.encryption.StringEncryptor`.
- **Opt-In Authenticated Password `AES-256-GCM`:** Set `jasypt.encryptor.algorithm=AES-256-GCM` with `jasypt.encryptor.password` (plus optional `password-gcm-dual-read=true` for zero-downtime migration from PBE-CBC).
- **Asymmetric & Provider Hardening:** Explicit OAEP MGF1-SHA256/384/512 matching (with MGF1-SHA1 decrypt fallback), JCA provider routing + HSM `WRAP_MODE`/`UNWRAP_MODE` fallback in `AsymmetricCryptography`, configurable GCM `DerivedKeyCache` (`512` default), and full asymmetric `reencrypt` + `old-major-version=6` `upgrade` parity across Maven, CLI, and Gradle.
- **7.0.0 Deprecation Runway:** Single-shot startup advisories and `@Deprecated(since = "6.2.0", forRemoval = true)` annotations to give teams a smooth path to `7.0.0`. See [Preparing for 7.0.0](docs/migration.md#preparing-for-700-starting-in-620).

---

## Demo Applications

Explore **28 working Spring Boot integration examples** in [**`jasypt-spring-boot-samples`**](https://github.com/ulisesbocchio/jasypt-spring-boot-samples) — covering the starter, custom encryptors, AES-GCM, asymmetric DER/PEM, Spring Cloud Config/Refresh/Kubernetes, Redisson (`decrypt-embedded`), H2, Tomcat SSL, custom detectors/resolvers, and Logback.

---

## Support & License

If `jasypt-spring-boot` saves you time in production, consider supporting its maintenance:

[![PayPal](https://www.paypalobjects.com/en_US/i/btn/btn_donateCC_LG.gif)](https://www.paypal.com/cgi-bin/webscr?cmd=_s-xclick&hosted_button_id=9J2V5HJT8AZF8)
&nbsp;
[![Buy Me A Coffee](https://www.buymeacoffee.com/assets/img/custom_images/yellow_img.png)](https://www.buymeacoffee.com/ulisesbd)

Distributed under the [**MIT License**](LICENSE).
