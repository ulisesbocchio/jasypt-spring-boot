[← Documentation Index](../README.md) · [Encryption Primer & Mode Reference](../../jasypt-spring-boot-crypto/ENCRYPTION-PRIMER.md) · [Back to Project README](../../README.md)

> **Version:** **`7.3.x` *(current)*** · [Previous Version Docs: `6.2.x`](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/6.x/docs/reference/configuration-properties.md) · [`4.0.x` (Boot 3)](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/4.x)

# Configuration Properties Reference

Complete reference for all `jasypt.encryptor.*` properties bound by `JasyptEncryptorConfigurationProperties`. A dash (`-`) means no default value.

> **Key Precedence:** When `jasypt.encryptor.keys.*` is non-empty, `KeyRingStringEncryptor` takes precedence (dispatching `JSB\x03` ciphertexts by `kid` in $O(1)$ and optionally falling back to top-level legacy settings for non-`JSB\x03` ciphertexts). Otherwise, an explicit `jasypt.encryptor.suite` (`JSB\x03`) takes precedence, followed by `jasypt.encryptor.password`, then asymmetric RSA keys (`private-key-*` / `public-key-*`), then AES-256-GCM (`gcm-secret-key-*`). When `jasypt.encryptor.wrapped-dek` is set, the resulting master encryptor wraps/unwraps the shared 256-bit DEK (`WrappedDekStringEncryptor`). `key-obtention-iterations`, `provider-name`, `provider-class-name`, and `iv-generator-classname` apply across modes as noted below.

---

## Core & Password-Based Encryption

| Property | Default | Since | Description |
|---|---|---|---|
| `jasypt.encryptor.password` | `-` | `1.0.0` | Master password for the default password-based encryptor |
| `jasypt.encryptor.algorithm` | `AES-256-GCM` | `1.0.0` *(default changed `7.0.0`)* | Password-mode algorithm. Defaults to authenticated `AES-256-GCM` (`JSB\x02`) in `7.0+` (`AES/GCM/NoPadding` is an equivalent alias; opt-in since `6.2.0`). Set to a PBE algorithm such as `PBEWITHHMACSHA512ANDAES_256` to opt into Jasypt-wire-compatible PBE |
| `jasypt.encryptor.password-gcm-dual-read` | `false` | `6.2.0` | Migration mode for `password` + `AES-256-GCM`: writes authenticated AES-256-GCM (`JSB\x02`) while decrypting legacy PBE ciphertexts |
| `jasypt.encryptor.password-gcm-legacy-algorithm` | `PBEWITHHMACSHA512ANDAES_256` | `6.2.0` | Legacy PBE algorithm used for non-`JSB\x02` fallback reads when `password-gcm-dual-read=true` |
| `jasypt.encryptor.key-obtention-iterations` | `600000` (`210000` for HMAC-SHA512 PBE) | `1.0.0` *(hardened `6.0.0`)* | PBKDF2 / key-derivation iterations (default `600000` for default `AES-256-GCM` / `PBKDF2WithHmacSHA256` and non-SHA512 PBE; `210000` for HMAC-SHA512 PBE) |
| `jasypt.encryptor.pool-size` | `1` | `1.0.0` | Positive integer pool size setting |
| `jasypt.encryptor.provider-name` | `-` | `1.0.0` | Registered JCA `Provider` name (PBE; AES-GCM since `6.0.0`; Asymmetric since `6.2.0`) |
| `jasypt.encryptor.provider-class-name` | `-` | `2.1.2` | Fully-qualified JCA `Provider` class name (PBE; AES-GCM since `6.0.0`; Asymmetric since `6.2.0`) |
| `jasypt.encryptor.salt-generator-classname` | `com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomSaltGenerator` | `1.0.0` | Salt generator class name (`com.ulisesbocchio.jasyptspringboot.crypto.*` since `6.2.0`; legacy `org.jasypt.salt.*` aliases supported) |
| `jasypt.encryptor.iv-generator-classname` | `com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomIvGenerator` | `2.1.1` | IV generator class name (`com.ulisesbocchio.jasyptspringboot.crypto.*` since `6.2.0`; legacy `org.jasypt.iv.*` aliases supported; also applies to AES-GCM) |
| `jasypt.encryptor.string-output-type` | `base64` | `1.0.0` | String encoding for PBE ciphertext: `base64` or `hexadecimal` |

---

## Asymmetric RSA & Hybrid Encryption

| Property | Default | Since | Description |
|---|---|---|---|
| `jasypt.encryptor.private-key-string` | `-` | `2.1.1` | Inline private key string (PEM text or Base64 DER; takes precedence over `private-key-location`) |
| `jasypt.encryptor.private-key-location` | `-` | `2.1.1` | Local `classpath:` or `file:` Spring resource location for the private key |
| `jasypt.encryptor.private-key-format` | `DER` | `2.1.1` | Private key format: `DER` or `PEM` |
| `jasypt.encryptor.public-key-string` | `-` | `3.0.3` | Inline public key string (PEM text or Base64 DER; only required for encryption) |
| `jasypt.encryptor.public-key-location` | `-` | `3.0.3` | Local `classpath:` or `file:` Spring resource location for the public key |
| `jasypt.encryptor.public-key-format` | `DER` | `3.0.3` | Public key format: `DER` or `PEM` |
| `jasypt.encryptor.asymmetric-algorithm` | `RSA/ECB/OAEPWithSHA-256AndMGF1Padding` | `6.0.0` *(default hardened `7.0.0`)* | JCA cipher transformation (default hardened OAEP-SHA256 in `7.0+`; set to `RSA` only when reading legacy `6.x` raw-RSA ciphertexts) |
| `jasypt.encryptor.asymmetric-hybrid` | `true` | `6.0.0` *(default `true` since `7.0.0`)* | Use versioned RSA-wrapped AES-GCM envelopes for arbitrary-length values |
| `jasypt.encryptor.asymmetric-strict-hybrid` | `true` | `6.1.4` *(default `true` since `7.0.0`)* | Reject raw-RSA payloads in hybrid mode and reject hybrid envelopes when hybrid mode is disabled |
| `jasypt.encryptor.asymmetric-hybrid-authenticated` | `true` | `6.1.4` *(default `true` since `7.0.0`)* | Write v2 hybrid envelopes (`JASYPT-HYBRID-GCM2\0`, AES-256 DEK, GCM AAD over header + wrapped key) |
| `jasypt.encryptor.asymmetric-min-key-bits` | `2048` | `6.1.4` *(default `2048` since `7.0.0`)* | Minimum RSA modulus size in bits (`0` disables validation) |
| `jasypt.encryptor.asymmetric-reject-v1-hybrid` | `false` | `7.1.0` | Reject legacy v1 `JASYPT-HYBRID-GCM\0` envelopes (128-bit DEK, no AAD). For a strict v2-only reader, also keep `asymmetric-hybrid=true` and `asymmetric-strict-hybrid=true` (both default `true` in `7.0+`) |

---

## Authenticated AES-256-GCM Encryption

| Property | Default | Since | Description |
|---|---|---|---|
| `jasypt.encryptor.gcm-secret-key-string` | `-` | `3.0.4` | Base64-encoded 256-bit AES key |
| `jasypt.encryptor.gcm-secret-key-location` | `-` | `3.0.4` | Local `classpath:` or `file:` Spring resource location for a Base64 AES key |
| `jasypt.encryptor.gcm-secret-key-password` | `-` | `3.0.4` | Password used to derive the AES-256-GCM key via PBKDF2 |
| `jasypt.encryptor.gcm-secret-key-salt` | `-` | `3.0.4` | Optional Base64-encoded 16-byte salt (random salt generated per encryptor when omitted) |
| `jasypt.encryptor.gcm-secret-key-algorithm` | `PBKDF2WithHmacSHA256` | `3.0.4` | PBKDF2 algorithm used with `gcm-secret-key-password` or password-mode `AES-256-GCM` |
| `jasypt.encryptor.gcm-legacy-decryption` | `false` | `6.0.0` | Temporarily allow pre-6.0 password-based AES-GCM values during `upgrade` / migration |
| `jasypt.encryptor.gcm-max-decryption-iterations` | `1000000` | `6.1.4` | Maximum PBKDF2 iteration count accepted from password-mode AES-GCM ciphertext headers |
| `jasypt.encryptor.gcm-derived-key-cache-size` | `512` | `6.2.0` | Maximum distinct `(salt, iterations)` derived keys kept in the password-mode AES-GCM LRU cache |
| `jasypt.encryptor.gcm-min-key-bits` | `0` | `7.1.0` | Minimum raw AES key size in bits for `gcm-secret-key-*` (`0` disables validation for backwards compatibility; set to `256` to enforce the NIST/CNSA 2.0 AES-256 baseline — automatically enforced as `256` when `quantum-safe-only=true`) |
| `jasypt.encryptor.gcm-per-encryption-salt` | `false` | `7.1.0` | Derive a fresh random 16-byte PBKDF2 salt on every `encrypt()` call in password-based AES-256-GCM mode when no explicit `gcm-secret-key-salt` is configured (remove `gcm-secret-key-salt` when enabling) |
| `jasypt.encryptor.quantum-safe-only` | `false` | `7.1.0` | Fail fast if configured with quantum-vulnerable RSA (`private-key-*`/`public-key-*`), legacy PBE, legacy fallback flags, or `gcm-min-key-bits < 256` (permits `JSB\x03` symmetric & Post-Quantum `ML-KEM` / PQ-T hybrid suites in `7.2.0+`) |

---

## `JSB\x03` Agile Suites, `Argon2id`, Post-Quantum KEM, Key Rings & Wrapped DEK

| Property | Default | Since | Description |
|---|---|---|---|
| `jasypt.encryptor.suite` | `-` | `7.2.0` | Explicit `JSB\x03` cryptographic suite: `xaes-256-gcm`, `argon2id-xaes-256-gcm`, `pbkdf2-xaes-256-gcm`, `ml-kem-1024`, `x25519-ml-kem-768`, or `p384-ml-kem-1024` |
| `jasypt.encryptor.key-id` | `-` | `7.2.0` | Optional authenticated `kid` (1–64 UTF-8 bytes) stamped into every `JSB\x03` header for $O(1)$ key-ring routing and CBOM attribution |
| `jasypt.encryptor.pq-public-key-string` | `-` | `7.2.0` | Inline PEM or Base64 DER public key for Post-Quantum / PQ-T hybrid `JSB\x03` suites (takes precedence over `pq-public-key-location`) |
| `jasypt.encryptor.pq-public-key-location` | `-` | `7.2.0` | Local `classpath:` or `file:` Spring resource location for a Post-Quantum / PQ-T hybrid public key |
| `jasypt.encryptor.pq-private-key-string` | `-` | `7.2.0` | Inline PEM or Base64 DER private key for Post-Quantum / PQ-T hybrid `JSB\x03` suites (takes precedence over `pq-private-key-location`) |
| `jasypt.encryptor.pq-private-key-location` | `-` | `7.2.0` | Local `classpath:` or `file:` Spring resource location for a Post-Quantum / PQ-T hybrid private key |
| `jasypt.encryptor.wrapped-dek` | `-` | `7.2.0` | SOPS-style two-tier wrapped 256-bit Data Encryption Key (`ENC(...)`) encrypted with the configured master encryptor (e.g., `p384-ml-kem-1024` or a key ring); keeps individual property ciphertexts compact (~116-char `XAES-256-GCM`) |
| `jasypt.encryptor.active-key-id` | `-` | `7.2.0` | Active key ID in `jasypt.encryptor.keys` used to encrypt new values in a live multi-key rotation ring |
| `jasypt.encryptor.keys.<kid>.suite` | `-` | `7.2.0` | `JSB\x03` suite for ring entry `<kid>` (defaults to `xaes-256-gcm` when a raw key is supplied, `argon2id-xaes-256-gcm` when a password is supplied) |
| `jasypt.encryptor.keys.<kid>.gcm-secret-key-string` | `-` | `7.2.0` | Inline Base64 256-bit symmetric key for ring entry `<kid>` |
| `jasypt.encryptor.keys.<kid>.gcm-secret-key-location` | `-` | `7.2.0` | Local `classpath:` or `file:` resource location for the 256-bit key of ring entry `<kid>` |
| `jasypt.encryptor.keys.<kid>.password` | `-` | `7.2.0` | Password for password-based `JSB\x03` ring entry `<kid>` |
| `jasypt.encryptor.keys.<kid>.pq-public-key-string` / `pq-public-key-location` | `-` | `7.2.0` | Post-Quantum / PQ-T hybrid public key for ring entry `<kid>` |
| `jasypt.encryptor.keys.<kid>.pq-private-key-string` / `pq-private-key-location` | `-` | `7.2.0` | Post-Quantum / PQ-T hybrid private key for ring entry `<kid>` |
| `jasypt.encryptor.argon2.memory-kib` | `19456` | `7.2.0` | RFC 9106 `Argon2id` memory cost in KiB for encryption (`19456` = 19 MiB per OWASP) |
| `jasypt.encryptor.argon2.iterations` | `2` | `7.2.0` | RFC 9106 `Argon2id` time cost / iterations for encryption |
| `jasypt.encryptor.argon2.parallelism` | `1` | `7.2.0` | RFC 9106 `Argon2id` lanes / parallelism for encryption |
| `jasypt.encryptor.argon2.max-memory-kib` | `65536` | `7.2.0` | Maximum `Argon2id` memory cost in KiB accepted from untrusted ciphertext headers (DoS ceiling) |
| `jasypt.encryptor.argon2.max-iterations` | `10` | `7.2.0` | Maximum `Argon2id` iterations accepted from untrusted ciphertext headers (DoS ceiling) |
| `jasypt.encryptor.argon2.max-parallelism` | `4` | `7.2.0` | Maximum `Argon2id` parallelism accepted from untrusted ciphertext headers (DoS ceiling) |

---

## Custom Beans, Detection & Filtering

| Property | Default | Since | Description |
|---|---|---|---|
| `jasypt.encryptor.bean` | `jasyptStringEncryptor` | `1.5` *(native SPI since `6.2.0`; compat module since `7.0.0`)* | Bean name for a custom `com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor` (or a legacy `org.jasypt.encryption.StringEncryptor` when `jasypt-spring-boot-jasypt-compat` is on the classpath) |
| `jasypt.encryptor.property.prefix` | `ENC(` | `1.10` | Prefix identifying an encrypted value |
| `jasypt.encryptor.property.suffix` | `)` | `1.10` | Suffix identifying an encrypted value |
| `jasypt.encryptor.property.decrypt-embedded` | `false` | `6.1.4` | Decrypt `prefix`...`suffix` fragments embedded inside larger single-line or multi-line property values |
| `jasypt.encryptor.property.detector-bean` | `encryptablePropertyDetector` | `1.10` | Bean name for a custom `EncryptablePropertyDetector` |
| `jasypt.encryptor.property.resolver-bean` | `encryptablePropertyResolver` | `1.10` | Bean name for a custom `EncryptablePropertyResolver` |
| `jasypt.encryptor.property.filter-bean` | `encryptablePropertyFilter` | `2.1.0` | Bean name for a custom `EncryptablePropertyFilter` |
| `jasypt.encryptor.property.filter.include-sources` | `-` | `2.1.0` | Full-match regex patterns for property source names to include |
| `jasypt.encryptor.property.filter.exclude-sources` | `-` | `2.1.0` | Full-match regex patterns for property source names to exclude |
| `jasypt.encryptor.property.filter.include-names` | `-` | `2.1.0` | Full-match regex patterns for property names to include |
| `jasypt.encryptor.property.filter.exclude-names` | `(?i)^jasypt[._]encryptor[._].*` | `2.1.0` | Full-match regex patterns for property names to exclude (setting replaces the default) |

---

## Lifecycle, Wrapping & Spring Cloud

| Property | Default | Since | Description |
|---|---|---|---|
| `jasypt.encryptor.proxy-property-sources` | `false` | `1.15` | Use CGLIB proxies instead of wrapper classes when decorating `PropertySource`s |
| `jasypt.encryptor.skip-property-sources` | *(empty)* | `3.0.1` | Fully-qualified `PropertySource` class names to skip from wrapping (`DynamicValuesPropertySource` is always skipped by default since `5.0.0`) |
| `jasypt.encryptor.refreshed-event-classes` | *(empty)* | `3.0.4` | Extra `ApplicationEvent` class names that trigger decrypted-property cache invalidation |
| `jasypt.encryptor.reset-logging-system` | `true` | `5.0.0` | Re-initialize Spring Boot's `LoggingSystem` after wrapping property sources so logging config can use `ENC(...)` |
| `jasypt.encryptor.early` | `false` | `6.0.0` *(ConfigData bootstrap binding since `7.3.0`)* | Wrap property sources during environment preparation (for `BeanDefinitionRegistryPostProcessor` integrations) and decrypt `ENC(...)` values during Spring Boot `ConfigData` bootstrap binding (e.g., Nacos, Consul, Vault `ConfigDataLocationResolver`) |
| `jasypt.encryptor.sanitize-actuator` | `true` | `7.1.0` | Auto-configure a Spring Boot Actuator `SanitizingFunction` that masks `ENC(...)`-backed properties (and their `${...}` aliases) plus all `jasypt.encryptor.*` encryption settings in `/actuator/env` and `/actuator/configprops` |
| `jasypt.encryptor.cache-mode` | `MEMORY` | `7.1.0` | Decrypted property cache policy: `MEMORY` (cache until refresh), `NONE` (never retain plaintext in cache), or `TTL` (evict after `cache-ttl`) |
| `jasypt.encryptor.cache-ttl` | `5m` | `7.1.0` | Time-to-live for cached decrypted values when `cache-mode=TTL` (Spring Boot `Duration`, e.g., `30s`, `5m`) |
| `jasypt.encryptor.bootstrap` | `true` | `1.17` | Starter only: enables encryptable properties in a Spring Cloud bootstrap context |

---

## Optional Cloud KMS & Vault Transit Starters (`7.3.0+`)

These properties apply only when the corresponding optional starter module is on the classpath. See [Cloud KMS & Vault Transit Envelopes](../how-to/cloud-kms-and-vault-envelopes.md).

| Property | Default | Since | Description |
|---|---|---|---|
| `jasypt.encryptor.kms.aws.key-id` | `-` | `7.3.0` | AWS KMS key ID, key ARN, alias name, or alias ARN (activates `jasypt-spring-boot-kms-aws`) |
| `jasypt.encryptor.kms.aws.region` | `-` | `7.3.0` | Optional AWS region override (defaults to AWS SDK region provider chain) |
| `jasypt.encryptor.kms.aws.endpoint-override` | `-` | `7.3.0` | Optional custom AWS KMS endpoint URI (VPC endpoint or LocalStack) |
| `jasypt.encryptor.kms.aws.encryption-context.*` | *(empty)* | `7.3.0` | Optional AWS KMS encryption context key-value pairs bound to wrap/unwrap requests |
| `jasypt.encryptor.kms.aws.key-alias-id` | `-` | `7.3.0` | Optional short `kid` stamped into `JSB\x03` headers (1–64 UTF-8 bytes) |
| `jasypt.encryptor.kms.aws.cache-ttl` | `5m` | `7.3.0` | TTL for bounded unwrapped-DEK cache (`0s` disables caching) |
| `jasypt.encryptor.kms.aws.cache-max-entries` | `64` | `7.3.0` | Maximum unwrapped DEKs cached in memory (`0` disables caching) |
| `jasypt.encryptor.kms.gcp.key-resource-name` | `-` | `7.3.0` | Full Google Cloud KMS CryptoKey resource name (activates `jasypt-spring-boot-kms-gcp`) |
| `jasypt.encryptor.kms.gcp.additional-authenticated-data` | `-` | `7.3.0` | Optional UTF-8 AAD forwarded to GCP KMS Encrypt and Decrypt calls |
| `jasypt.encryptor.kms.gcp.key-alias-id` | `-` | `7.3.0` | Optional short `kid` stamped into `JSB\x03` headers |
| `jasypt.encryptor.kms.gcp.cache-ttl` | `5m` | `7.3.0` | TTL for bounded unwrapped-DEK cache (`0s` disables caching) |
| `jasypt.encryptor.kms.gcp.cache-max-entries` | `64` | `7.3.0` | Maximum unwrapped DEKs cached in memory (`0` disables caching) |
| `jasypt.encryptor.kms.azure.key-identifier` | `-` | `7.3.0` | Full Azure Key Vault key identifier URL (activates `jasypt-spring-boot-kms-azure`) |
| `jasypt.encryptor.kms.azure.wrap-algorithm` | `RSA-OAEP-256` | `7.3.0` | Azure Key Vault key-wrap algorithm (`RSA-OAEP-256`, `A256KW`, etc.) |
| `jasypt.encryptor.kms.azure.key-alias-id` | `-` | `7.3.0` | Optional short `kid` stamped into `JSB\x03` headers |
| `jasypt.encryptor.kms.azure.cache-ttl` | `5m` | `7.3.0` | TTL for bounded unwrapped-DEK cache (`0s` disables caching) |
| `jasypt.encryptor.kms.azure.cache-max-entries` | `64` | `7.3.0` | Maximum unwrapped DEKs cached in memory (`0` disables caching) |
| `jasypt.encryptor.kms.vault.uri` | `-` | `7.3.0` | Vault server base URI (`https://` enforced for non-loopback hosts; activates `jasypt-spring-boot-vault-transit` alongside `key-name`) |
| `jasypt.encryptor.kms.vault.token` | `-` | `7.3.0` | Vault authentication token (optional when `token-file` or `VAULT_TOKEN` env var is set) |
| `jasypt.encryptor.kms.vault.token-file` | `-` | `7.3.0` | Path to a file containing the Vault token (e.g. Vault Agent sink) |
| `jasypt.encryptor.kms.vault.namespace` | `-` | `7.3.0` | Optional Vault Enterprise / HCP Vault namespace (`X-Vault-Namespace`) |
| `jasypt.encryptor.kms.vault.mount` | `transit` | `7.3.0` | Vault Transit secrets engine mount path |
| `jasypt.encryptor.kms.vault.key-name` | `-` | `7.3.0` | Vault Transit encryption key name |
| `jasypt.encryptor.kms.vault.context` | `-` | `7.3.0` | Optional UTF-8 key-derivation context (Base64-encoded before sending to Vault) |
| `jasypt.encryptor.kms.vault.allow-insecure-http` | `false` | `7.3.0` | Explicitly allow plaintext `http://` for non-loopback Vault URIs |
| `jasypt.encryptor.kms.vault.connect-timeout` | `5s` | `7.3.0` | HTTP connect timeout for Vault Transit requests |
| `jasypt.encryptor.kms.vault.read-timeout` | `10s` | `7.3.0` | HTTP read timeout for Vault Transit requests |
| `jasypt.encryptor.kms.vault.key-alias-id` | `-` | `7.3.0` | Optional short `kid` stamped into `JSB\x03` headers |
| `jasypt.encryptor.kms.vault.cache-ttl` | `5m` | `7.3.0` | TTL for bounded unwrapped-DEK cache (`0s` disables caching) |
| `jasypt.encryptor.kms.vault.cache-max-entries` | `64` | `7.3.0` | Maximum unwrapped DEKs cached in memory (`0` disables caching) |
