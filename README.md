<div align="center">

# jasypt-spring-boot

**Zero-boilerplate property encryption for Spring Boot 4 — authenticated AES-256-GCM, RSA hybrid, and PBE, with a standalone CLI, Maven plugin, and Gradle plugin.**

> **Maintenance Trunk (`6.2.x`):** You are viewing docs for the `6.2.x` maintenance branch (`support/6.x`). Looking for the latest release? Switch to **[`7.0.x` (Current, zero `org.jasypt` runtime dependency)](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/master)** ([Upgrading to `7.0`](https://github.com/ulisesbocchio/jasypt-spring-boot/blob/master/docs/migration/upgrading-to-7.0.md)) · [`4.0.x` (Spring Boot 3.5)](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/4.x) · [`6.2.x` Samples](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/support/6.x) · [Changelog](CHANGELOG.md).

[![Java CI](https://github.com/ulisesbocchio/jasypt-spring-boot/actions/workflows/maven.yml/badge.svg)](https://github.com/ulisesbocchio/jasypt-spring-boot/actions/workflows/maven.yml)
[![Maven Central](https://img.shields.io/maven-central/v/com.github.ulisesbocchio/jasypt-spring-boot-starter?style=flat-square&label=Maven%20Central)](https://central.sonatype.com/artifact/com.github.ulisesbocchio/jasypt-spring-boot-starter)
[![Java](https://img.shields.io/badge/Java-17%20%7C%2021%20%7C%2025-ED8B00?style=flat-square)](https://adoptium.net/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.0%2B-6DB33F?style=flat-square&logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue?style=flat-square)](LICENSE)

[60-Second Quick Start](#quick-start) · [Choose an Encryption Mode](#choose-an-encryption-mode) · [How-To Guides](#how-to-guides) · [CLI & Plugins](docs/how-to/install-cli.md) · [Reference](docs/reference/configuration-properties.md) · [Samples](https://github.com/ulisesbocchio/jasypt-spring-boot-samples)

</div>

---

`jasypt-spring-boot` transparently decrypts `ENC(...)` secrets stored in `application.yml`, `application.properties`, `@PropertySource`, environment variables, Spring Cloud Config, and Kubernetes ConfigMaps/Secrets — without changing how your application reads properties (`@Value`, `@ConfigurationProperties`, `Environment`).

## Table of Contents

- [Quick Start](#quick-start)
- [Choose an Encryption Mode](#choose-an-encryption-mode)
- [How-To Guides](#how-to-guides)
- [How It Works](#how-it-works)
- [Reference, Migration & Architecture](#reference-migration--architecture)
- [Sample Projects](#sample-projects)
- [Compatibility & Versions](#compatibility--versions)
- [Support & License](#support--license)

---

## Quick Start

Complete loop in under 60 seconds: **add starter → encrypt a secret → configure → read decrypted value**.

### 1. Add the starter dependency

<details open>
<summary><b>Maven (<code>pom.xml</code>)</b></summary>

```xml
<dependency>
    <groupId>com.github.ulisesbocchio</groupId>
    <artifactId>jasypt-spring-boot-starter</artifactId>
    <version>6.2.1</version>
</dependency>
```

</details>

<details>
<summary><b>Gradle (<code>build.gradle</code>)</b></summary>

```groovy
dependencies {
    implementation 'com.github.ulisesbocchio:jasypt-spring-boot-starter:6.2.1'
}
```

</details>

### 2. Encrypt a secret

Using the standalone CLI (install via `brew install ulisesbocchio/tap/jasypt` or [`install.sh`](docs/how-to/install-cli.md)):

```bash
export JASYPT_ENCRYPTOR_PASSWORD="change-me-in-prod"
jasypt encrypt-value --password-env JASYPT_ENCRYPTOR_PASSWORD --algorithm AES-256-GCM --value "my-db-secret"
# ENC(SlNCA...)
```

<details>
<summary><b>Or encrypt with Maven without installing the CLI</b></summary>

```bash
mvn com.github.ulisesbocchio:jasypt-maven-plugin:6.2.1:encrypt-value \
  -Djasypt.encryptor.password="change-me-in-prod" \
  -Djasypt.encryptor.algorithm="AES-256-GCM" \
  -Djasypt.plugin.value="my-db-secret"
```

</details>

### 3. Put `ENC(...)` in `application.yml`

Replace `<ciphertext-from-step-2>` below with the exact `ENC(...)` output printed in Step 2:

```yaml
jasypt:
  encryptor:
    algorithm: AES-256-GCM

spring:
  datasource:
    password: ENC(<ciphertext-from-step-2>)
```

### 4. Run with the secret in an environment variable & read normally

```bash
JASYPT_ENCRYPTOR_PASSWORD="change-me-in-prod" mvn spring-boot:run
```

```java
@Value("${spring.datasource.password}")
private String dbPassword; // "my-db-secret"
```

Want a full 5-minute guided walkthrough with tests? Follow the [First Encrypted Spring Boot App Tutorial →](docs/tutorials/first-encrypted-app.md).

---

## Choose an Encryption Mode

Every flavor guide is self-contained and walks through **Key Setup → Encrypting Properties (CLI / Maven / Gradle) → Spring Boot Configuration → Retrieval & Decryption**:

| Mode | Security | Best For | Self-Contained Guide |
|---|---|---|---|
| **AES-256-GCM (256-bit key)** | Authenticated (AEAD) | **Recommended for production & CI/CD** — fastest, tamper-evident, key injected from secret manager or file | [Encrypt with AES-256-GCM Key →](docs/how-to/encrypt-with-aes-gcm-key.md) |
| **AES-256-GCM (password)** | Authenticated (AEAD + PBKDF2) | Authenticated encryption when you prefer a passphrase over a raw key file | [Encrypt with AES-256-GCM Password →](docs/how-to/encrypt-with-aes-gcm-password.md) |
| **Asymmetric RSA + Hybrid** | Public/Private + AEAD | Teams where developers/CI encrypt with a **public key** and only production holds the **private key** | [Encrypt with Asymmetric RSA →](docs/how-to/encrypt-with-asymmetric-rsa.md) |
| **Password-Based (PBE)** | Unauthenticated CBC (default in `6.x`) | Existing Jasypt deployments; `7.0` will default password mode to AES-256-GCM | [Encrypt with PBE Password →](docs/how-to/encrypt-with-pbe-password.md) |

---

## How-To Guides

<a id="documentation-hub"></a>
<a id="custom-encryptor"></a>
<a id="customEncryptor"></a>
<a id="custom-detector"></a>
<a id="custom-resolver"></a>
<a id="using-filters"></a>
<a id="early-property-source-wrapping"></a>
<a id="refreshing-configuration-at-runtime"></a>
<a id="logging-system-reset"></a>
<a id="maven-plugin"></a>
<a id="gradle-plugin"></a>
<a id="asymmetric-encryption"></a>
<a id="gcm-encryption"></a>
<a id="aes-256-gcm-encryption"></a>
<a id="configuration-properties-reference"></a>
<a id="re-encrypt-existing-values"></a>
<a id="upgrading-encrypted-values-to-60"></a>
<a id="demo-apps"></a>

| Category | Task-Focused Guides |
|---|---|
| **CLI & Build Plugins** | [Install the `jasypt` CLI (Homebrew, `install.sh`, SHA-256, Maven Central, JBang)](docs/how-to/install-cli.md) · [Encrypt Files, Rotate Keys (`reencrypt`) & `jasypt:load`](docs/how-to/encrypt-files-and-rotate-keys.md) |
| **Spring Boot Wiring** | [Choose an Integration Mode (Starter, `@EnableEncryptableProperties`, `@EncryptablePropertySource`, Custom `Environment`)](docs/how-to/integration-modes.md) |
| **Customizing Decryption** | [Register a Custom `StringEncryptor`](docs/how-to/custom-encryptor.md) · [Custom Delimiters, Embedded YAML (`decrypt-embedded`), Detector & Resolver](docs/how-to/custom-delimiters-and-resolvers.md) |
| **Filtering & Lifecycle** | [Filter Properties, Skip Sources, Proxy Mode & `early=true`](docs/how-to/filtering-and-proxy-mode.md) · [Spring Cloud & Kubernetes Runtime Refresh](docs/how-to/spring-cloud-and-kubernetes-refresh.md) · [Logging Reset & GraalVM Native Image](docs/how-to/logging-and-native-image.md) |

Browse the complete index in [docs/README.md](docs/README.md).

---

## How It Works

```mermaid
flowchart LR
    A["Property Sources\n(application.yml, env vars,\nCloud Config, K8s)"] --> B["EncryptablePropertySource\nWrapper / Proxy"]
    B --> C{"Filter matches?\n(include / exclude)"}
    C -- No --> F["Return raw value"]
    C -- Yes --> D{"Detector matches?\nENC(...) or embedded"}
    D -- No --> F
    D -- Yes --> E["Lazy StringEncryptor\n(AES-GCM / RSA / PBE / Custom)"]
    E --> G["Cached Plaintext\n(@Value, @ConfigurationProperties,\nEnvironment)"]
```

For architectural internals and security tradeoffs, see [Architecture & Security Explained](docs/explanation/architecture-and-security.md).

---

## Reference, Migration & Architecture

- **Lookup Reference:** [All `jasypt.encryptor.*` Properties](docs/reference/configuration-properties.md) · [CLI Flags, Maven Goals & Gradle Tasks](docs/reference/cli-and-plugin-commands.md)
- **Upgrading & 7.0 Prep:** [Preparing for `7.0.0` (Starting in `6.2+`)](docs/migration/preparing-for-7.0.md) · [Upgrading from `5.x` or `4.x` to `6.x`](docs/migration/upgrading-to-6.x.md)
- **Module READMEs:** [`jasypt-cli`](jasypt-cli/README.md) · [`jasypt-maven-plugin`](jasypt-maven-plugin/README.md) · [`jasypt-gradle-plugin`](jasypt-gradle-plugin/README.md) · [`jasypt-spring-boot-crypto`](jasypt-spring-boot-crypto/README.md)

---

## Sample Projects

Explore **28 runnable Spring Boot sample applications** (also executed as our CI integration suite) in [`jasypt-spring-boot-samples`](https://github.com/ulisesbocchio/jasypt-spring-boot-samples#sample-catalog) — covering starter setup, AES-GCM profiles, PEM/DER asymmetric keys, custom SPIs, Redisson embedded YAML, Spring Cloud Config/Refresh, Kubernetes ConfigMaps, Spring Security, H2 JPA, and Liquibase logging.

---

## Compatibility & Versions

| `jasypt-spring-boot` | Spring Boot | Java | Notes |
|---|---|---|---|
| **`6.2.x`** *(current)* | `4.0+` | `17`, `21`, `25` | Zero-Spring `jasypt-spring-boot-crypto`, opt-in password `AES-256-GCM`, hardened RSA hybrid, enhanced `jasypt` CLI + Homebrew |
| `5.0.x` | `4.0+` | `17`, `21`, `25` | Initial Spring Boot 4 release (upgrade to `6.x` for CVE-2026-9370 defaults) |
| `4.0.x` | `3.5.x` | `17+` | Maintenance line for Spring Boot 3 |

---

## Support & License

- **Issues & Discussions:** [GitHub Issues](https://github.com/ulisesbocchio/jasypt-spring-boot/issues)
- **Sponsor:** [Buy me a beer](https://www.paypal.com/cgi-bin/webscr?cmd=_s-xclick&hosted_button_id=H8W3W8V7G474J) · [GitHub Sponsors](https://github.com/sponsors/ulisesbocchio)
- **License:** [MIT License](LICENSE)
