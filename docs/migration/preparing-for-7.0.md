[← Documentation Index](../README.md) · [Upgrading to 6.x](upgrading-to-6.x.md)

# Preparing for `7.0.0` (Starting in `6.2+`)

Version **`6.2.x`** is 100% backwards-compatible with `6.0.x`–`6.1.x` while providing every bridge, opt-in flag, deprecation annotation, and migration tool needed for **`7.0.0`** (which will drop the unmaintained `org.jasypt:jasypt:1.9.3` dependency from core and tighten default encryption algorithms).

In `6.2+`, `StringEncryptorBuilder` emits concise **single-shot startup advisories** (`WARN`, once per category) whenever you rely on `6.x` compatibility defaults that will change in `7.0.0`. Adopting the five steps below silences those advisories and makes your `7.0.0` upgrade effortless.

---

## 1. Migrate Custom Beans to the Zero-Spring Crypto SPI

`6.2+` ships `jasypt-spring-boot-crypto` with a library-owned `com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor` interface requiring zero `org.jasypt.*` imports. `DefaultLazyEncryptor` accepts both interfaces throughout `6.2.x`:

```java
// Before (6.x legacy)
import org.jasypt.encryption.StringEncryptor;

// After (6.2+ & 7.0 ready)
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
```

See [How to Register a Custom `StringEncryptor`](../how-to/custom-encryptor.md).

---

## 2. Opt In to Hardened Asymmetric Defaults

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
# CLI
jasypt upgrade --old-major-version 6 --file src/main/resources/application.yml

# Or Maven (specify -Djasypt.plugin.path for YAML; defaults to application.properties)
mvn jasypt:upgrade -Djasypt.plugin.old.major-version=6 -Djasypt.plugin.path=file:src/main/resources/application.yml
```

---

## 3. Opt In to Authenticated Password AES-256-GCM

`7.0.0` will switch `jasypt.encryptor.password` from unauthenticated PBE-CBC to authenticated AES-256-GCM (`JSB\x02`).

> [!IMPORTANT]
> **Always deploy readers first.** PBE-only instances cannot decrypt `JSB\x02` AES-256-GCM values. Roll out `password-gcm-dual-read: true` to **every** reader instance sharing a configuration store before encrypting or rotating any shared secrets to `AES-256-GCM`.

### Step A — Roll Out Dual-Read Configuration

```yaml
jasypt:
  encryptor:
    password: ${JASYPT_ENCRYPTOR_PASSWORD}
    algorithm: AES-256-GCM
    password-gcm-dual-read: true
    # Copy any non-default legacy PBE algorithm here (default: PBEWITHHMACSHA512ANDAES_256)
    password-gcm-legacy-algorithm: PBEWITHHMACSHA512ANDAES_256
    # Retain any non-default legacy PBE settings (custom key-obtention-iterations,
    # salt-generator-classname, iv-generator-classname, string-output-type) until all legacy
    # values are rotated. For pre-6.0 (5.x) values written with the old implicit default,
    # explicitly set key-obtention-iterations: 1000 (if 5.x explicitly configured a different
    # count, retain that count). Note: key-obtention-iterations also applies to new GCM writes.
```

How dual-read behaves:
- **Encryption** always writes authenticated `JSB\x02` AES-256-GCM.
- **Decryption** inspects the decoded header: `JSB\x02` payloads are decrypted strictly with AES-GCM (and **never** downgraded to PBE on authentication failure), while older PBE ciphertexts decrypt transparently via the legacy PBE codec.
- If migrating from a `NoIvGenerator` PBE algorithm (such as `PBEWithMD5AndDES`), GCM automatically uses `SecureRandomIvGenerator` for writes while preserving `NoIvGenerator` for legacy reads.
- If your legacy PBE setup uses a custom IV generator implementing only `com.ulisesbocchio.jasyptspringboot.crypto.IvGenerator` (not `org.jasypt.iv.IvGenerator`), `SimpleGCMConfig` requires a Jasypt `IvGenerator` for GCM writes — either implement `org.jasypt.iv.IvGenerator` during the transition, or rotate offline with `reencrypt` passing the custom class only on the `--old-iv-generator-classname` side (and `SecureRandomIvGenerator` on the new side) while keeping application-side GCM writes disabled until the legacy property is removed.

### Step B — Rotate Secrets with Separate Old & New Iteration Counts

Because each `JSB\x02` GCM ciphertext embeds its iteration count, writing GCM values while a temporary or explicit legacy `key-obtention-iterations` (such as `1000`, or an explicitly configured `210000`) is active permanently embeds that lower count in the new GCM ciphertexts (removing the config later only affects future writes).

- **PBE-only files (recommended — explicit old vs new settings):** Use `reencrypt` passing your actual legacy settings on the `--old-*` / `-Djasypt.plugin.old.*` side (since `reencrypt` builds a fresh old configuration rather than inheriting from application config) and `AES-256-GCM` with `600000` iterations on the new side:

```bash
# CLI (replace --old-* values with your actual legacy PBE settings)
export JASYPT_ENCRYPTOR_PASSWORD="the password"
jasypt reencrypt \
  --file src/main/resources/application.yml \
  --old-password-env JASYPT_ENCRYPTOR_PASSWORD \
  --old-algorithm PBEWITHHMACSHA512ANDAES_256 \
  --old-key-obtention-iterations 1000 \
  --password-env JASYPT_ENCRYPTOR_PASSWORD \
  --algorithm AES-256-GCM \
  --key-obtention-iterations 600000
```

```bash
# Or Maven
mvn jasypt:reencrypt \
  -Djasypt.plugin.path=file:src/main/resources/application.yml \
  -Djasypt.plugin.old.password="the password" \
  -Djasypt.plugin.old.algorithm=PBEWITHHMACSHA512ANDAES_256 \
  -Djasypt.plugin.old.key-obtention-iterations=1000 \
  -Djasypt.encryptor.password="the password" \
  -Djasypt.encryptor.algorithm=AES-256-GCM \
  -Djasypt.encryptor.key-obtention-iterations=600000
```

- **Implicit `6.x` PBE-only files (no explicit `key-obtention-iterations` configured):** `jasypt upgrade --old-major-version 6 --file src/main/resources/application.yml` rotates in one command.
- **Mixed PBE + GCM files:** Migrate remaining PBE entries individually via `decrypt-value` (legacy PBE settings) and `encrypt-value` (`--algorithm AES-256-GCM --key-obtention-iterations 600000`), because `reencrypt` / `upgrade` apply a single old reader across the file.
- **Already wrote GCM values with a temporary lower count?** Decrypt and re-encrypt them with `600000` iterations; removing the temporary config alone does not upgrade existing ciphertexts.

### Step C — Clean Up

Once every PBE secret is rotated and all instances have deployed, remove `password-gcm-dual-read`, `password-gcm-legacy-algorithm`, and any temporary legacy PBE settings.

---

## 4. Replace Legacy `org.jasypt.*` Generator Class Names

`GeneratorRegistry` maps legacy `org.jasypt.*` names with a one-time deprecation warning. Update explicit config properties to the native classes:

| Legacy Class Name | Native Replacement (`6.2+`) |
|---|---|
| `org.jasypt.salt.RandomSaltGenerator` | `com.ulisesbocchio.jasyptspringboot.crypto.RandomSaltGenerator` |
| `org.jasypt.salt.ZeroSaltGenerator` | `com.ulisesbocchio.jasyptspringboot.crypto.ZeroSaltGenerator` |
| `org.jasypt.iv.RandomIvGenerator` | `com.ulisesbocchio.jasyptspringboot.crypto.RandomIvGenerator` |
| `org.jasypt.iv.NoIvGenerator` | `com.ulisesbocchio.jasyptspringboot.crypto.NoIvGenerator` |

---

## 5. APIs Deprecated in `6.2.0` for Removal in `7.0.0`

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
| `old-major-version=2` | Upgrade `2.x` ciphertexts now, or use `reencrypt` with explicit old settings in `7.0+` |
