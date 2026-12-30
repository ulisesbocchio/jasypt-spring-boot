[← Documentation Index](../README.md) · [Back to Project README](../../README.md)

# Configuration Properties Reference

Complete reference for all `jasypt.encryptor.*` properties bound by `JasyptEncryptorConfigurationProperties`. A dash (`-`) means no default value.

> **Key Precedence:** When more than one encryption mode is configured, `jasypt.encryptor.password` wins first, then asymmetric keys (`private-key-*` / `public-key-*`), then AES-256-GCM (`gcm-secret-key-*`). `key-obtention-iterations`, `provider-name`, `provider-class-name`, and `iv-generator-classname` apply across modes as noted below.

---

## Core & Password-Based Encryption

| Property | Default | Description |
|---|---|---|
| `jasypt.encryptor.password` | `-` | Master password for the default password-based encryptor |
| `jasypt.encryptor.algorithm` | `AES-256-GCM` | Password-mode algorithm. Defaults to authenticated `AES-256-GCM` (`JSB\x02`) in `7.0+` (`AES/GCM/NoPadding` is an equivalent alias). Set to a PBE algorithm such as `PBEWITHHMACSHA512ANDAES_256` to opt into Jasypt-wire-compatible PBE |
| `jasypt.encryptor.password-gcm-dual-read` | `false` | Migration mode for `password` + `AES-256-GCM`: writes authenticated AES-256-GCM (`JSB\x02`) while decrypting legacy PBE ciphertexts |
| `jasypt.encryptor.password-gcm-legacy-algorithm` | `PBEWITHHMACSHA512ANDAES_256` | Legacy PBE algorithm used for non-`JSB\x02` fallback reads when `password-gcm-dual-read=true` |
| `jasypt.encryptor.key-obtention-iterations` | `600000` (`210000` for HMAC-SHA512 PBE) | PBKDF2 / key-derivation iterations (default `600000` for default `AES-256-GCM` / `PBKDF2WithHmacSHA256` and non-SHA512 PBE; `210000` for HMAC-SHA512 PBE) |
| `jasypt.encryptor.pool-size` | `1` | Positive integer pool size setting |
| `jasypt.encryptor.provider-name` | `-` | Registered JCA `Provider` name (PBE, AES-GCM, and Asymmetric) |
| `jasypt.encryptor.provider-class-name` | `-` | Fully-qualified JCA `Provider` class name (PBE, AES-GCM, and Asymmetric) |
| `jasypt.encryptor.salt-generator-classname` | `com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomSaltGenerator` | Salt generator class name (`com.ulisesbocchio.jasyptspringboot.crypto.*` and legacy `org.jasypt.salt.*` aliases supported) |
| `jasypt.encryptor.iv-generator-classname` | `com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomIvGenerator` | IV generator class name (`com.ulisesbocchio.jasyptspringboot.crypto.*` and legacy `org.jasypt.iv.*` aliases supported; also applies to AES-GCM) |
| `jasypt.encryptor.string-output-type` | `base64` | String encoding for PBE ciphertext: `base64` or `hexadecimal` |

---

## Asymmetric RSA & Hybrid Encryption

| Property | Default | Description |
|---|---|---|
| `jasypt.encryptor.private-key-string` | `-` | Inline private key string (PEM text or Base64 DER; takes precedence over `private-key-location`) |
| `jasypt.encryptor.private-key-location` | `-` | Local `classpath:` or `file:` Spring resource location for the private key |
| `jasypt.encryptor.private-key-format` | `DER` | Private key format: `DER` or `PEM` |
| `jasypt.encryptor.public-key-string` | `-` | Inline public key string (PEM text or Base64 DER; only required for encryption) |
| `jasypt.encryptor.public-key-location` | `-` | Local `classpath:` or `file:` Spring resource location for the public key |
| `jasypt.encryptor.public-key-format` | `DER` | Public key format: `DER` or `PEM` |
| `jasypt.encryptor.asymmetric-algorithm` | `RSA/ECB/OAEPWithSHA-256AndMGF1Padding` | JCA cipher transformation (default hardened OAEP-SHA256 in `7.0+`; set to `RSA` only when reading legacy `6.x` raw-RSA ciphertexts) |
| `jasypt.encryptor.asymmetric-hybrid` | `true` | Use versioned RSA-wrapped AES-GCM envelopes for arbitrary-length values (default `true` in `7.0+`) |
| `jasypt.encryptor.asymmetric-strict-hybrid` | `true` | Reject raw-RSA payloads in hybrid mode and reject hybrid envelopes when hybrid mode is disabled (default `true` in `7.0+`) |
| `jasypt.encryptor.asymmetric-hybrid-authenticated` | `true` | Write v2 hybrid envelopes (`JASYPT-HYBRID-GCM2\0`, AES-256 DEK, GCM AAD over header + wrapped key; default `true` in `7.0+`) |
| `jasypt.encryptor.asymmetric-min-key-bits` | `2048` | Minimum RSA modulus size in bits (default `2048` in `7.0+`; set `0` to disable validation) |

---

## Authenticated AES-256-GCM Encryption

| Property | Default | Description |
|---|---|---|
| `jasypt.encryptor.gcm-secret-key-string` | `-` | Base64-encoded 256-bit AES key |
| `jasypt.encryptor.gcm-secret-key-location` | `-` | Local `classpath:` or `file:` Spring resource location for a Base64 AES key |
| `jasypt.encryptor.gcm-secret-key-password` | `-` | Password used to derive the AES-256-GCM key via PBKDF2 |
| `jasypt.encryptor.gcm-secret-key-salt` | `-` | Optional Base64-encoded 16-byte salt (random salt generated per encryptor when omitted) |
| `jasypt.encryptor.gcm-secret-key-algorithm` | `PBKDF2WithHmacSHA256` | PBKDF2 algorithm used with `gcm-secret-key-password` or password-mode `AES-256-GCM` |
| `jasypt.encryptor.gcm-legacy-decryption` | `false` | Temporarily allow pre-6.0 password-based AES-GCM values during `upgrade` / migration |
| `jasypt.encryptor.gcm-max-decryption-iterations` | `1000000` | Maximum PBKDF2 iteration count accepted from password-mode AES-GCM ciphertext headers |
| `jasypt.encryptor.gcm-derived-key-cache-size` | `512` | Maximum distinct `(salt, iterations)` derived keys kept in the password-mode AES-GCM LRU cache *(6.2.0+)* |

---

## Custom Beans, Detection & Filtering

| Property | Default | Description |
|---|---|---|
| `jasypt.encryptor.bean` | `jasyptStringEncryptor` | Bean name for a custom `com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor` (or a legacy `org.jasypt.encryption.StringEncryptor` when `jasypt-spring-boot-jasypt-compat` is on the classpath) |
| `jasypt.encryptor.property.prefix` | `ENC(` | Prefix identifying an encrypted value |
| `jasypt.encryptor.property.suffix` | `)` | Suffix identifying an encrypted value |
| `jasypt.encryptor.property.decrypt-embedded` | `false` | Decrypt `prefix`...`suffix` fragments embedded inside larger single-line or multi-line property values *(6.1.4+)* |
| `jasypt.encryptor.property.detector-bean` | `encryptablePropertyDetector` | Bean name for a custom `EncryptablePropertyDetector` |
| `jasypt.encryptor.property.resolver-bean` | `encryptablePropertyResolver` | Bean name for a custom `EncryptablePropertyResolver` |
| `jasypt.encryptor.property.filter-bean` | `encryptablePropertyFilter` | Bean name for a custom `EncryptablePropertyFilter` |
| `jasypt.encryptor.property.filter.include-sources` | `-` | Full-match regex patterns for property source names to include |
| `jasypt.encryptor.property.filter.exclude-sources` | `-` | Full-match regex patterns for property source names to exclude |
| `jasypt.encryptor.property.filter.include-names` | `-` | Full-match regex patterns for property names to include |
| `jasypt.encryptor.property.filter.exclude-names` | `(?i)^jasypt[._]encryptor[._].*` | Full-match regex patterns for property names to exclude (setting replaces the default) |

---

## Lifecycle, Wrapping & Spring Cloud

| Property | Default | Description |
|---|---|---|
| `jasypt.encryptor.proxy-property-sources` | `false` | Use CGLIB proxies instead of wrapper classes when decorating `PropertySource`s |
| `jasypt.encryptor.skip-property-sources` | *(empty)* | Fully-qualified `PropertySource` class names to skip from wrapping (`DynamicValuesPropertySource` is always skipped by default) |
| `jasypt.encryptor.refreshed-event-classes` | *(empty)* | Extra `ApplicationEvent` class names that trigger decrypted-property cache invalidation |
| `jasypt.encryptor.reset-logging-system` | `true` | Re-initialize Spring Boot's `LoggingSystem` after wrapping property sources so logging config can use `ENC(...)` |
| `jasypt.encryptor.early` | `false` | Wrap property sources during environment preparation for integrations reading properties in a `BeanDefinitionRegistryPostProcessor` |
| `jasypt.encryptor.bootstrap` | `true` | Starter only: enables encryptable properties in a Spring Cloud bootstrap context |
