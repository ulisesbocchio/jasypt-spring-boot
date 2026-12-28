# Upgrading & Migration Guide

Step-by-step guidance for migrating across major versions of `jasypt-spring-boot` and preparing smoothly for **`7.0.0`**.

> **Contents**
> - [Preparing for 7.0.0 (Starting in 6.2.0)](#preparing-for-700-starting-in-620)
>   - [1. Migrate Custom Beans to the Zero-Spring Crypto SPI](#1-migrate-custom-beans-to-the-zero-spring-crypto-spi)
>   - [2. Opt In to Hardened Asymmetric Defaults](#2-opt-in-to-hardened-asymmetric-defaults)
>   - [3. Opt In to Authenticated Password AES-256-GCM](#3-opt-in-to-authenticated-password-aes-256-gcm)
>   - [4. Replace Legacy `org.jasypt.*` Generator Class Names](#4-replace-legacy-orgjasypt-generator-class-names)
>   - [5. APIs Deprecated in 6.2.0 for Removal in 7.0.0](#5-apis-deprecated-in-620-for-removal-in-700)
> - [Upgrading from 5.0.x to 6.x](#upgrading-from-50x-to-6x)
>   - [Keep Reading Existing Values Temporarily](#keep-reading-existing-values-temporarily)
>   - [Re-encrypt Existing Values](#re-encrypt-existing-values)
> - [Upgrading from 4.x to 5.0.0](#upgrading-from-4x-to-500)

---

## Preparing for 7.0.0 (Starting in 6.2.0)

Version **`6.2.0`** is 100% backwards-compatible with `6.0.x`–`6.1.x` while giving you every bridge, opt-in flag, deprecation annotation, and migration tool needed for **`7.0.0`** (which will drop the unmaintained `org.jasypt:jasypt:1.9.3` dependency from core and tighten encryption defaults).

In `6.2.0`, `StringEncryptorBuilder` emits concise **single-shot startup advisories** (`WARN`, once per category) whenever you rely on 6.x compatibility defaults that will change in `7.0.0`. Adopting the steps below silences those advisories and makes your future `7.0.0` upgrade effortless.

### 1. Migrate Custom Beans to the Zero-Spring Crypto SPI

`6.2.0` introduces `jasypt-spring-boot-crypto` with a library-owned `com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor` interface that requires zero `org.jasypt.*` imports. `DefaultLazyEncryptor` accepts both the new SPI and the legacy `org.jasypt.encryption.StringEncryptor` interface:

```java
// Before (6.x legacy)
import org.jasypt.encryption.StringEncryptor;

// After (6.2+ & 7.0 ready)
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
```

See [Custom `StringEncryptor` Bean](customization.md#using-the-zero-spring-crypto-spi-recommended-in-62) for a full example.

### 2. Opt In to Hardened Asymmetric Defaults

`7.0.0` will change asymmetric defaults from raw PKCS#1 `RSA` to OAEP-SHA256 + strict authenticated v2 hybrid envelopes + 2048-bit minimum key size. Adopt them now and re-encrypt in one command:

```yaml
jasypt:
  encryptor:
    asymmetric-algorithm: RSA/ECB/OAEPWithSHA-256AndMGF1Padding
    asymmetric-hybrid: true
    asymmetric-strict-hybrid: true
    asymmetric-hybrid-authenticated: true
    asymmetric-min-key-bits: 2048
```

```bash
# Maven (specify -Djasypt.plugin.path when targeting application.yml; defaults to application.properties)
mvn jasypt:upgrade -Djasypt.plugin.old.major-version=6 -Djasypt.plugin.path=file:src/main/resources/application.yml
# or CLI:
java -jar jasypt-cli-6.2.0-exec.jar upgrade --old-major-version 6 --file src/main/resources/application.yml
```

### 3. Opt In to Authenticated Password AES-256-GCM

`7.0.0` will switch `jasypt.encryptor.password` from unauthenticated PBE-CBC to authenticated AES-256-GCM.

> [!IMPORTANT]
> **Deploy dual-read to every reader first.** PBE-only instances cannot decrypt `JSB\x02` AES-256-GCM values. Roll out `password-gcm-dual-read: true` to all instances sharing configuration before writing or rotating any shared secrets to `AES-256-GCM`.

```yaml
jasypt:
  encryptor:
    password: ${JASYPT_ENCRYPTOR_PASSWORD}
    algorithm: AES-256-GCM
    password-gcm-dual-read: true
    # If your old jasypt.encryptor.algorithm was not PBEWITHHMACSHA512ANDAES_256, copy it here
    # before rollout so legacy values remain readable:
    # password-gcm-legacy-algorithm: <your-previous-pbe-algorithm>
    # Retain any non-default legacy PBE settings (such as custom key-obtention-iterations,
    # salt/IV generators, or key-obtention-iterations: 1000 for pre-6.0 values written with
    # the old implicit default) until all legacy PBE values are rotated.
```

Once all readers have dual-read enabled, rotate legacy PBE-only files in place with `jasypt:reencrypt`, passing your actual legacy settings (password, algorithm, iteration count, and any custom salt/IV generators) via `-Djasypt.plugin.old.*` (since `reencrypt` builds a fresh old configuration rather than inheriting from application config) and `AES-256-GCM` with `600000` iterations on the new side. Because each GCM ciphertext embeds its iteration count, writing GCM values under a temporary or explicit legacy `key-obtention-iterations` (including `1000` or an explicitly configured `210000`) permanently embeds that lower count and requires re-encrypting those GCM values later (see [Dual-Read Zero-Downtime Migration](encryption-modes.md#dual-read-zero-downtime-migration-from-pbe-cbc)):

```bash
# Replace the -Djasypt.plugin.old.* values below with your actual legacy PBE settings
# (and pass -Djasypt.plugin.old.salt-generator-classname / iv-generator-classname if customized)
mvn jasypt:reencrypt \
  -Djasypt.plugin.path=file:src/main/resources/application.yml \
  -Djasypt.plugin.old.password="the password" \
  -Djasypt.plugin.old.algorithm=PBEWITHHMACSHA512ANDAES_256 \
  -Djasypt.plugin.old.key-obtention-iterations=1000 \
  -Djasypt.encryptor.password="the password" \
  -Djasypt.encryptor.algorithm=AES-256-GCM \
  -Djasypt.encryptor.key-obtention-iterations=600000
```

For files using implicit 6.x PBE defaults (with no explicit `key-obtention-iterations` configured), `mvn jasypt:upgrade -Djasypt.plugin.old.major-version=6 -Djasypt.plugin.path=file:src/main/resources/application.yml` rotates in one command. For files that already mix PBE and GCM values, migrate remaining PBE entries individually via `decrypt-value` / `encrypt-value` (passing `-Djasypt.encryptor.key-obtention-iterations=600000` on the `encrypt-value` call). If any GCM values were already written with a temporary lower iteration count, decrypt and re-encrypt them with `600000` iterations (removing the property alone only affects future writes). When all secrets use `AES-256-GCM` at the intended iteration count, remove `password-gcm-dual-read`, `password-gcm-legacy-algorithm`, and any temporary legacy PBE settings.

### 4. Replace Legacy `org.jasypt.*` Generator Class Names

`GeneratorRegistry` maps legacy `org.jasypt.*` names with a one-time deprecation warning. Update explicit config properties to the native classes:

| Legacy Class Name | Native Replacement (`6.2+`) |
|---|---|
| `org.jasypt.salt.RandomSaltGenerator` | `com.ulisesbocchio.jasyptspringboot.crypto.RandomSaltGenerator` |
| `org.jasypt.salt.ZeroSaltGenerator` | `com.ulisesbocchio.jasyptspringboot.crypto.ZeroSaltGenerator` |
| `org.jasypt.iv.RandomIvGenerator` | `com.ulisesbocchio.jasyptspringboot.crypto.RandomIvGenerator` |
| `org.jasypt.iv.NoIvGenerator` | `com.ulisesbocchio.jasyptspringboot.crypto.NoIvGenerator` |

### 5. APIs Deprecated in 6.2.0 for Removal in 7.0.0

| Deprecated API / Setting | Replacement |
|---|---|
| `EncryptablePropertyResolverConfiguration.envCopy` `@Bean` | `JasyptEncryptorConfigurationProperties.bindConfigProps(environment)` |
| `EncryptablePropertyResolverConfiguration.configProps` (`configPropsSingleton` `@Bean`) | `JasyptEncryptorConfigurationProperties.bindConfigProps(environment)` |
| `@ConditionalOnMissingBean` / `OnMissingBeanCondition` | Spring's `@Fallback` + lazy bean lookup |
| `BootstrapSpringApplicationListener.getApplicationEnvironmentPreparedEvent()` | Internal per-environment delivery (no global static access) |
| `SimpleGCMStringEncryptor(SimpleAsymmetricByteEncryptor)` | `SimpleAsymmetricStringEncryptor` or `SimpleGCMStringEncryptor(SimpleGCMByteEncryptor)` |
| `JasyptEncryptorConfigurationProperties.applyDefaultsBeforeVersion5()` | `applyDefaultsBeforeVersion6()` |
| `EncryptionService.getEncryptableProperties()` | `EncryptionService.createDecryptingProperties([prefix, suffix])` |
| `jasypt.encryptor.gcm-legacy-decryption=true` | Re-encrypt pre-6.0 password GCM values and remove the setting |
| `old-major-version=2` | Upgrade 2.x ciphertexts now, or use `reencrypt` with explicit old settings in `7.0+` |

---

## Upgrading from 5.0.x to 6.x

> [!WARNING]
> Version `6.0.0` strengthened password-based key derivation defaults to address [CVE-2026-9370](https://nvd.nist.gov/vuln/detail/CVE-2026-9370). This is a breaking change for values encrypted with pre-6.0 password defaults (`1000` iterations, or pre-6.0 `gcm-secret-key-password` format). Raw AES-GCM keys and asymmetric values are unaffected.

1. Upgrade `jasypt-spring-boot-starter`, `jasypt-spring-boot`, and `jasypt-maven-plugin` (or Gradle/CLI) to `6.2.0`.
2. Re-encrypt existing files with `old-major-version=5`:

```bash
mvn jasypt:upgrade -Djasypt.plugin.old.major-version=5 -Djasypt.encryptor.password="the password"
# OR for password-mode AES-GCM:
mvn jasypt:upgrade -Djasypt.plugin.old.major-version=5 -Djasypt.encryptor.gcm-secret-key-password="the password"
```

### Keep Reading Existing Values Temporarily

If you cannot re-encrypt all values at once:
- **`jasypt.encryptor.password`:** Set `jasypt.encryptor.key-obtention-iterations=1000` (logs a warning; new values are also written with `1000` iterations until removed).
- **`jasypt.encryptor.gcm-secret-key-password`:** Leave your settings as-is and add `jasypt.encryptor.gcm-legacy-decryption=true` (or `SimpleGCMConfig.setLegacyDecryption(true)`). Old and new values can coexist while you rotate one source at a time.

### Re-encrypt Existing Values

Key things to know when running `jasypt:upgrade`:
- **Remove `key-obtention-iterations=1000` before running `upgrade`**, otherwise values will be re-encrypted with `1000` iterations again. If you used another custom iteration count and want the new default, use `jasypt:reencrypt` with both the old credentials and old iteration count (for example `-Djasypt.plugin.old.password="the password" -Djasypt.plugin.old.key-obtention-iterations=<old>` or the matching `-Djasypt.plugin.old.gcm-secret-key-password` settings).
- With `gcm-secret-key-password`, `upgrade` is idempotent and can be re-run safely. With `password` (PBE), a second run fails once values use the new iteration count.
- `upgrade` expects every `ENC(...)` in the file to be a raw ciphertext (not `ENC(${PLACEHOLDER})`). For single values in environment variables or config servers, use `decrypt-value` (with old settings) and `encrypt-value` (explicitly passing the new iteration count if a temporary `key-obtention-iterations=1000` is still in your config files):

```bash
# Password-based (PBE) single-value migration
mvn jasypt:decrypt-value -Djasypt.encryptor.password="the password" -Djasypt.encryptor.key-obtention-iterations=1000 -Djasypt.plugin.value="ENC(...)"
# Default algorithm (PBEWITHHMACSHA512ANDAES_256): 210000 iterations.
# For PBEWITHHMACSHA256ANDAES_256 or another non-SHA-512 algorithm, use 600000 iterations.
mvn jasypt:encrypt-value -Djasypt.encryptor.password="the password" -Djasypt.encryptor.key-obtention-iterations=210000 -Djasypt.plugin.value="DEC(the decrypted value)"

# Password-mode AES-GCM single-value migration (do not set jasypt.encryptor.password, which takes precedence)
mvn jasypt:decrypt-value -Djasypt.encryptor.gcm-secret-key-password="the password" -Djasypt.encryptor.gcm-legacy-decryption=true -Djasypt.plugin.value="ENC(...)"
mvn jasypt:encrypt-value -Djasypt.encryptor.gcm-secret-key-password="the password" -Djasypt.encryptor.key-obtention-iterations=600000 -Djasypt.plugin.value="DEC(the decrypted value)"
```

Once everything is rotated, remove `key-obtention-iterations=1000` or `gcm-legacy-decryption=true`.

---

## Upgrading from 4.x to 5.0.0

Artifact coordinates, annotations, property names, and encryption formats stayed the same between `4.x` and `5.0.0`. Key changes:

1. **Spring Boot 4.0+ required:** Move your application to Spring Boot 4 first ([Spring Boot 4.0 Migration Guide](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.0-Migration-Guide)). Spring Boot 3.5 applications must stay on `4.0.x`. Java 17 remains the minimum.
2. **`@DynamicPropertySource` and `DynamicPropertyRegistrar` values are not decrypted:** `DynamicValuesPropertySource` is skipped by default to preserve Spring's dynamic supplier behavior.
3. **Self-referential placeholders fail with Spring's standard error:** Circular property references propagate Spring's `PlaceholderResolutionException` cleanly instead of recursing.
4. **Maven plugin behavior:** `EncryptionService.decryptValue` throws `IllegalStateException` (wrapping the cause) on decryption failure; `jasypt.plugin.encoding` defaults to `project.build.sourceEncoding` / UTF-8 instead of `file.encoding`.
5. **Internal API tightening:** `DefaultPropertyResolver` and `DefaultLazyPropertyResolver` require non-null `Environment`; `Singleton` rejects null suppliers.
6. **New in 5.0.0 (no action needed):** `jasypt.encryptor.reset-logging-system`, Java 25 support, and automatic `SLF4JBridgeHandler` preservation.

> [!TIP]
> Jumping directly from **4.x to 6.2.0**? Complete the Spring Boot 4 upgrade first, then run the `old-major-version=5` upgrade step above (or opt straight into `algorithm=AES-256-GCM` with `old-major-version=5`!).

---

**Next:** [Configuration Properties Reference →](configuration-reference.md) | [← Documentation Home](README.md)
