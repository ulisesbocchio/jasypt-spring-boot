[← Documentation Index](../README.md) · [Preparing for 7.0 (from 6.2+)](preparing-for-7.0.md) · [Upgrading to 6.x](upgrading-to-6.x.md)

# Upgrading to `7.0.0` (From `6.x`)

Version **`7.0.0`** removes the unmaintained `org.jasypt:jasypt:1.9.3` compile/runtime dependency from every core module and flips security defaults to authenticated encryption (`AES-256-GCM` for password mode and OAEP-SHA256 + strict authenticated v2 hybrid envelopes for asymmetric RSA).

Existing `6.x` PBE and raw-RSA ciphertexts remain **100% readable** via explicit opt-in configuration, zero-downtime dual-read migration, or one-command `jasypt upgrade`.

---

## Summary of Breaking Changes

| Area | `6.x` Behavior | `7.0.0` Behavior | How to Migrate |
|---|---|---|---|
| **`org.jasypt:jasypt` dependency** | Transitive compile dependency in core | **Removed** from core, starter, Maven plugin, CLI, and Gradle plugin | Switch custom beans to `com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor`, or add optional `jasypt-spring-boot-jasypt-compat` |
| **Password mode default (`jasypt.encryptor.password`)** | Unauthenticated `PBEWITHHMACSHA512ANDAES_256` (`210,000` iterations) | Authenticated **`AES-256-GCM`** (`JSB\x02`, `600,000` PBKDF2WithHmacSHA256 iterations) | Run `jasypt upgrade`, enable `password-gcm-dual-read=true`, or pin `algorithm=PBEWITHHMACSHA512ANDAES_256` |
| **Asymmetric RSA defaults** | `RSA`, `asymmetric-hybrid=false`, `asymmetric-strict-hybrid=false`, `asymmetric-hybrid-authenticated=false`, `asymmetric-min-key-bits=0` | `RSA/ECB/OAEPWithSHA-256AndMGF1Padding`, `asymmetric-hybrid=true`, `asymmetric-strict-hybrid=true`, `asymmetric-hybrid-authenticated=true`, `asymmetric-min-key-bits=2048` | Run `jasypt upgrade --old-major-version 6`, or pin legacy `6.x` asymmetric properties temporarily |
| **`upgrade` default version** | `--old-major-version 5` (`2\|3\|4\|5\|6`) | **`--old-major-version 6`** (`3\|4\|5\|6`; `2` removed) | For `2.x` ciphertexts, use `reencrypt` with explicit `--old-*` settings |
| **`6.2.0`-deprecated APIs & beans** | Deprecated with warnings | **Removed** (see [Removed APIs](#5-removed-apis--beans)) | Switch to replacements below |
| **Spring Boot / Cloud baseline** | Spring Boot `4.2.0`, Spring Cloud `2026.0.0` | Spring Boot `4.2.1`, Spring Cloud `2026.0.1` (Java `17`, `21`, `25`) | Update Spring Boot / Cloud BOMs |

---

## 1. Custom `StringEncryptor` Beans (No More `org.jasypt:jasypt` in Core)

Core modules now expose only `com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor`.

### Option A — Migrate to the Native Crypto SPI *(Recommended)*

Update your import and (if you used `PooledPBEStringEncryptor`) switch to the clean-room MIT `JasyptCompatiblePBEStringEncryptor` or `SimpleGCMStringEncryptor`:

```java
// Before (6.x)
import org.jasypt.encryption.StringEncryptor;
import org.jasypt.encryption.pbe.PooledPBEStringEncryptor;

// After (7.0+)
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import com.ulisesbocchio.jasyptspringboot.crypto.JasyptCompatiblePBEConfig;
import com.ulisesbocchio.jasyptspringboot.crypto.JasyptCompatiblePBEStringEncryptor;
```

See [How to Register a Custom `StringEncryptor`](../how-to/custom-encryptor.md).

### Option B — Keep Legacy `org.jasypt` Beans Temporarily via `jasypt-spring-boot-jasypt-compat`

If your application (or a third-party library) still registers a bean implementing `org.jasypt.encryption.StringEncryptor` under `jasypt.encryptor.bean`, `7.0.0` throws `IncompatibleEncryptorBeanException` (with an actionable Spring Boot `FailureAnalyzer` report) the first time an encrypted property is looked up (because encryptor resolution is lazy, startup fails when startup accesses an encrypted property, or the first runtime read fails otherwise).

To bridge legacy beans without rewriting them immediately, add the optional compat module:

```xml
<dependency>
    <groupId>com.github.ulisesbocchio</groupId>
    <artifactId>jasypt-spring-boot-jasypt-compat</artifactId>
    <version>7.0.0</version>
</dependency>
```

`JasyptCompatAutoConfiguration` automatically bridges legacy `org.jasypt.encryption.StringEncryptor` beans with bidirectional exception translation. See [`jasypt-spring-boot-jasypt-compat/README.md`](../../jasypt-spring-boot-jasypt-compat/README.md).

---

## 2. Password-Mode Ciphertexts (`PBE` → `AES-256-GCM`)

In `7.0.0`, setting only `jasypt.encryptor.password` uses authenticated `AES-256-GCM` (`JSB\x02`). Choose one of three paths for existing `6.x` PBE `ENC(...)` values:

### Path A — Upgrade Files In Place *(Fastest for Single-Service Apps)*

`upgrade` now defaults to `--old-major-version 6` (which reads implicit `6.x` PBE defaults and writes `7.0` `AES-256-GCM`). First remove any explicit PBE `jasypt.encryptor.algorithm` override from your config file (or pass `--algorithm AES-256-GCM` / `-Djasypt.encryptor.algorithm=AES-256-GCM`), otherwise `upgrade` will write PBE again instead of `AES-256-GCM`. If your config explicitly sets a lower legacy `key-obtention-iterations` (such as `1000` from `5.x`), use `jasypt reencrypt` with `--old-password-env`, `--old-algorithm <legacy PBE algorithm>`, any other legacy `--old-*` settings, separate `--old-key-obtention-iterations` and `--key-obtention-iterations 600000`, and `--password-env` / `--algorithm AES-256-GCM` (see the full example in [Preparing for 7.0: Step B](preparing-for-7.0.md#step-b--rotate-secrets-with-separate-old--new-iteration-counts)) instead of `upgrade`, so the legacy count is not embedded into the new GCM ciphertexts:

```bash
# CLI (7.0.0+)
jasypt upgrade --file src/main/resources/application.yml --password-env JASYPT_ENCRYPTOR_PASSWORD

# Maven (requires jasypt-maven-plugin 7.0.0+; on 6.2.x pass -Djasypt.plugin.old.major-version=6 -Djasypt.encryptor.algorithm=AES-256-GCM)
mvn jasypt:upgrade -Djasypt.plugin.path=file:src/main/resources/application.yml -Djasypt.encryptor.password="$JASYPT_ENCRYPTOR_PASSWORD"

# Gradle (requires jasypt-gradle-plugin 7.0.0+; set jasypt.file in build.gradle when targeting YAML — default is application.properties)
# jasypt { file = layout.projectDirectory.file('src/main/resources/application.yml') }
./gradlew jasyptUpgrade
```

### Path B — Zero-Downtime Rolling Upgrade *(Shared Config Stores)*

Deploy readers with `password-gcm-dual-read: true` first so they decrypt both old PBE and new `JSB\x02` AES-GCM values. If your `6.x` config explicitly sets `jasypt.encryptor.algorithm` to a PBE algorithm, remove that override (or set `algorithm: AES-256-GCM`) and move any non-default PBE algorithm to `password-gcm-legacy-algorithm` — dual-read is only active when the selected algorithm is AES-GCM:

```yaml
jasypt:
  encryptor:
    algorithm: AES-256-GCM # default in 7.0; required if an explicit 6.x PBE algorithm was set
    password-gcm-dual-read: true
    # Copy any non-default legacy PBE algorithm here (default: PBEWITHHMACSHA512ANDAES_256)
    password-gcm-legacy-algorithm: PBEWITHHMACSHA512ANDAES_256
```

Then rotate secrets:
- **Implicit `6.x` PBE-only files (no explicit `key-obtention-iterations` override):** run `jasypt upgrade` (with `7.0.0+` CLI/plugin).
- **Explicit legacy `key-obtention-iterations` (for example `1000` from `5.x`) or custom PBE algorithms:** use `jasypt reencrypt` with `--old-password-env <name>`, `--old-algorithm <legacy PBE algorithm>`, any other legacy `--old-*` settings, separate `--old-key-obtention-iterations` and `--key-obtention-iterations 600000`, and the new `--password-env` / `--algorithm AES-256-GCM` flags (see the complete example in [Preparing for 7.0: Step B](preparing-for-7.0.md#step-b--rotate-secrets-with-separate-old--new-iteration-counts)) so the lower legacy count is not embedded into the new `JSB\x02` AES-GCM ciphertexts (removing the property later does not re-encrypt existing ciphertexts).
- **Mixed PBE + GCM files:** `upgrade` and `reencrypt` apply a single old reader across the file (with dual-read disabled on the old side), so rotate remaining PBE entries value by value using `decrypt-value` / `encrypt-value` as described in [Preparing for 7.0: Step B](preparing-for-7.0.md#step-b--rotate-secrets-with-separate-old--new-iteration-counts).
- Once all PBE secrets are rotated and every instance is updated, remove `password-gcm-dual-read`, `password-gcm-legacy-algorithm`, and any temporary legacy PBE settings.

### Path C — Keep Legacy PBE Explicitly

Pin your PBE algorithm explicitly to keep reading and writing Jasypt-wire-compatible PBE ciphertexts with zero `org.jasypt` dependency:

```yaml
jasypt:
  encryptor:
    algorithm: PBEWITHHMACSHA512ANDAES_256
```

---

## 3. Asymmetric RSA Ciphertexts (Raw `RSA` → Hardened OAEP + Authenticated Hybrid v2)

In `7.0.0`, asymmetric encryption defaults to `RSA/ECB/OAEPWithSHA-256AndMGF1Padding`, `asymmetric-hybrid=true`, `asymmetric-strict-hybrid=true`, `asymmetric-hybrid-authenticated=true`, and `asymmetric-min-key-bits=2048`.

- **Upgrade `6.x` raw-RSA files in place** (provide both private key to decrypt old values and public key to encrypt new values):

```bash
jasypt upgrade \
  --file src/main/resources/application.yml \
  --private-key-location file:/etc/myapp/private_key.pem \
  --private-key-format PEM \
  --public-key-location file:src/main/resources/public_key.pem \
  --public-key-format PEM
```

- **Or keep reading `6.x` raw-RSA values temporarily:**

```yaml
jasypt:
  encryptor:
    asymmetric-algorithm: RSA
    asymmetric-hybrid: false
    asymmetric-strict-hybrid: false
    asymmetric-hybrid-authenticated: false
    asymmetric-min-key-bits: 0
```

---

## 4. `old-major-version=2` Removed from `upgrade`

`upgrade` supports `old-major-version` values `3`, `4`, `5`, and `6` (default `6`). If you still have `2.x` (`PBEWithMD5AndDES`, `1000` iterations, `NoIvGenerator`) ciphertexts, convert them with `reencrypt` using explicit old settings:

```bash
jasypt reencrypt \
  --file src/main/resources/application.yml \
  --old-password-env JASYPT_ENCRYPTOR_PASSWORD \
  --old-algorithm PBEWithMD5AndDES \
  --old-key-obtention-iterations 1000 \
  --old-iv-generator-classname com.ulisesbocchio.jasyptspringboot.crypto.NoIvGenerator \
  --password-env JASYPT_ENCRYPTOR_PASSWORD
```

---

## 5. Removed APIs & Beans

All items deprecated in `6.2.0` have been removed in `7.0.0`:

| Removed in `7.0.0` | Replacement |
|---|---|
| `EncryptablePropertyResolverConfiguration.envCopy` `@Bean` | `JasyptEncryptorConfigurationProperties.bindConfigProps(environment)` |
| `EncryptablePropertyResolverConfiguration.configProps` (`configPropsSingleton` `@Bean`) | `JasyptEncryptorConfigurationProperties.bindConfigProps(environment)` |
| `@ConditionalOnMissingBean` / `OnMissingBeanCondition` | Spring's `@Fallback` + lazy bean lookup |
| `BootstrapSpringApplicationListener.getApplicationEnvironmentPreparedEvent()` | Internal per-environment delivery (no global static access) |
| `SimpleGCMStringEncryptor(SimpleAsymmetricByteEncryptor)` | `SimpleAsymmetricStringEncryptor` or `SimpleGCMStringEncryptor(SimpleGCMByteEncryptor)` |
| `JasyptEncryptorConfigurationProperties.applyDefaultsBeforeVersion5()` | `applyDefaultsBeforeVersion6()` / `applyDefaultsBeforeVersion7()` |
| `EncryptionService.getEncryptableProperties()` | `EncryptionService.createDecryptingProperties([prefix, suffix])` |
| `org.jasypt.*` entries in `JasyptRuntimeHints` | Native `com.ulisesbocchio.jasyptspringboot.crypto.*` hints |
| `old-major-version=2` | `reencrypt` with explicit `--old-*` flags |

> **Note on `jasypt.encryptor.early`:** `jasypt.encryptor.early` intentionally remains `false` by default in `7.0.0` so custom `StringEncryptor`, `EncryptablePropertyDetector`, `EncryptablePropertyFilter`, and `EncryptablePropertyResolver` Spring beans continue to work out of the box.
