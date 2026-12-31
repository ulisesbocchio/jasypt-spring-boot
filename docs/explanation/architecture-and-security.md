[← Documentation Index](../README.md) · [Back to Project README](../../README.md)

# Architecture & Security Tradeoffs

Background on how `jasypt-spring-boot` integrates with Spring Boot's `Environment`, how caching and lazy initialization work, and how to weigh the security tradeoffs across encryption modes.

---

## How Property-Source Decoration Works

When Spring Boot starts, `EnableEncryptablePropertiesBeanFactoryPostProcessor` inspects every `PropertySource` in `ConfigurableEnvironment` and decorates eligible sources with an encryptable wrapper (or CGLIB proxy when `proxy-property-sources=true`).

Each lookup flows through a 4-stage lazy pipeline:

1. **Filter (`EncryptablePropertyFilter`):** Decides whether a `(PropertySource, propertyName)` pair should be inspected at all. By default, `jasypt.encryptor.*` properties are excluded so the encryptor's own configuration is never recursively decrypted.
2. **Cache (`CachingDelegateEncryptablePropertySource`):** Caches decrypted values keyed by property name and raw ciphertext. If the underlying source changes on refresh, the cache misses automatically; Spring Cloud refresh events clear the cache explicitly.
3. **Detector (`EncryptablePropertyDetector`):** Checks whether the raw value matches `ENC(...)` (or extracts embedded `ENC(...)` tokens when `decrypt-embedded=true`).
4. **Encryptor (`DefaultLazyEncryptor`):** Instantiated lazily on the **first** encrypted property read. If your application has no `ENC(...)` values, the encryptor is never created — so omitting `jasypt.encryptor.password` never breaks startup.

---

## Choosing Between Encryption Modes

For a complete plain-English guide to **symmetric vs. asymmetric** encryption, what **`suite` (`JSB\x03`)** means, every option/default, and mode selection precedence, see the **[Encryption Primer & Mode Reference](../../jasypt-spring-boot-crypto/ENCRYPTION-PRIMER.md)**.

| Mode | Type | Confidentiality | Integrity / Tamper Detection | Startup Latency | Operational Fit |
|---|---|---|---|---|---|
| **`JSB\x03` `xaes-256-gcm` (256-bit key)** | **Symmetric** | C2SP `XAES-256-GCM` (192-bit nonce) | **Yes (128-bit GCM tag + AAD over header & `kid`)** | Sub-millisecond | **Recommended modern symmetric mode (`7.2.0+`)** — 192-bit nonce raises the safe random-nonce limit far beyond 96-bit GCM & supports live `keys.<kid>.*` rotation rings |
| **`JSB\x03` `argon2id-xaes-256-gcm` (password)** | **Symmetric** | RFC 9106 `Argon2id` + `XAES-256-GCM` | **Yes (128-bit GCM tag + AAD)** | ~1 Argon2id derivation per unique `(salt, params)` (LRU cached) | **Strongest password mode (`7.2.0+`)** — memory-hard KDF resists GPU/ASIC cracking, pure JDK 17 |
| **`JSB\x03` `pbkdf2-xaes-256-gcm` (password)** | **Symmetric** | `PBKDF2-HMAC-SHA256/512` + `XAES-256-GCM` | **Yes (128-bit GCM tag + AAD)** | ~1 PBKDF2 derivation per unique `(salt, iters)` (LRU cached) | FIPS-friendly PBKDF2 password mode with `JSB\x03` `kid` routing & 192-bit nonces |
| **AES-256-GCM (256-bit key)** | **Symmetric** | `AES-256-GCM` (96-bit IV) | **Yes (128-bit GCM tag)** | Sub-millisecond | Fast single-key production/CI setup with a secret manager or mounted key file |
| **AES-256-GCM (password)** | **Symmetric** | `PBKDF2WithHmacSHA256` (600k) + `AES-256-GCM` (`JSB\x02`) | **Yes (128-bit GCM tag + AAD)** | ~1 PBKDF2 derivation per unique `(salt, iterations)` (LRU cached, default 512) | **Default in `7.0+`** when setting `jasypt.encryptor.password` — authenticated encryption from a passphrase |
| **`JSB\x03` `ml-kem-1024` / PQ-T Hybrid** | **Asymmetric** *(PQC)* | `ML-KEM` (+ optional `X25519` / `P-384`) + `AES-256-GCM` | **Yes (128-bit GCM tag + AAD)** | Fast (or 1 KEM unwrap total with `wrapped-dek`) | **Post-quantum public/private key separation (`7.2.0+`)** — native on Java 24/25+; requires `bcprov-jdk18on >= 1.79` on Java 17/21 (or a registered `KEM` provider on Java 21) |
| **Asymmetric RSA + Authenticated Hybrid v2** | **Asymmetric** | `RSA-OAEP-SHA256` + `AES-256-GCM` | **Yes (GCM tag + AAD over header & wrapped DEK)** | Fast (1 RSA unwrap per secret) | **Default in `7.0+`** for RSA keys — writers (devs/CI) never hold the private decryption key |
| **PBE (`PBEWITHHMACSHA512ANDAES_256`)** | **Symmetric** | `AES-256-CBC` | **No (unauthenticated CBC)** | 1 PBKDF2 derivation per secret (no salt reuse) | Legacy compatibility (`algorithm: PBEWITHHMACSHA512ANDAES_256`, opt-in in `7.0+`) |

### Why PBKDF2 Iteration Counts Matter

- Default `7.0+` password mode (`AES-256-GCM` / `PBKDF2WithHmacSHA256`) uses `600,000` iterations; opt-in PBE uses `210,000` iterations for `PBEWITHHMACSHA512ANDAES_256` and `600,000` for other PBKDF2 algorithms (per OWASP recommendations, addressing CVE-2026-9370).
- In **PBE**, every encrypted property has its own random salt, so decrypting `N` secrets performs `N` PBKDF2 derivations at startup.
- In **password-mode AES-256-GCM**, `SimpleGCMByteEncryptor` caches derived keys in a bounded LRU cache (`gcm-derived-key-cache-size`, default `512`, keyed by `(salt, iterations)`). Values encrypted by the same encryptor instance share a salt and derive the key only once; values encrypted separately with distinct random salts derive once each up to the cache bound.
- In **raw-key AES-256-GCM**, there is no PBKDF2 derivation at all — startup decryption is instantaneous regardless of how many secrets you have.

---

## The Zero-Spring Crypto Module (`jasypt-spring-boot-crypto`)

Introduced in `6.2.0`, [`jasypt-spring-boot-crypto`](../../jasypt-spring-boot-crypto/README.md) provides:
- Library-owned `StringEncryptor`, `ByteEncryptor`, `SaltGenerator`, and `IvGenerator` interfaces with **zero Spring** and **zero `org.jasypt:jasypt`** runtime dependencies.
- A clean-room MIT-licensed, byte-for-byte Jasypt-wire-compatible PBE implementation (`JasyptCompatiblePBEByteEncryptor` / `JasyptCompatiblePBEStringEncryptor`) verified bidirectionally against `org.jasypt:jasypt:1.9.3`.

In `7.0.0`, `org.jasypt:jasypt:1.9.3` is completely removed from every core module (`jasypt-spring-boot`, starter, Maven plugin, CLI, and Gradle plugin). Applications that still register legacy `org.jasypt.encryption.StringEncryptor` beans can opt into [`jasypt-spring-boot-jasypt-compat`](../../jasypt-spring-boot-jasypt-compat/README.md). Existing `ENC(...)` ciphertexts stay readable when the encryptor uses the same parameters that created them (see [Upgrading to `7.0.0`](../migration/upgrading-to-7.0.md) and [Upgrading to `6.x`](../migration/upgrading-to-6.x.md)).
