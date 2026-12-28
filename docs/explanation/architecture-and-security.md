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

| Mode | Confidentiality | Integrity / Tamper Detection | Startup Latency | Operational Fit |
|---|---|---|---|---|
| **AES-256-GCM (256-bit key)** | AES-256-GCM | **Yes (128-bit GCM tag)** | Sub-millisecond | **Best overall** for production/CI with a secret manager or mounted key file |
| **AES-256-GCM (password)** | AES-256-GCM | **Yes (128-bit GCM tag)** | ~1 PBKDF2 derivation per unique `(salt, iterations)` (LRU cached, default 512) | Great when managing a human/env passphrase instead of raw key bytes |
| **Asymmetric RSA + Authenticated Hybrid v2** | RSA-OAEP-SHA256 + AES-256-GCM | **Yes (GCM tag + AAD over header & wrapped DEK)** | Fast (1 RSA unwrap per secret) | Best when writers (devs/CI) must **not** hold the decryption key |
| **PBE (`PBEWITHHMACSHA512ANDAES_256`)** | AES-256-CBC | **No (unauthenticated CBC)** | 1 PBKDF2 derivation per secret (no salt reuse) | Legacy compatibility (`7.0` will default password mode to AES-256-GCM) |

### Why PBKDF2 Iteration Counts Matter

- Default `6.x` PBE uses `210,000` iterations for `PBEWITHHMACSHA512ANDAES_256` and `600,000` for other PBKDF2 algorithms (per OWASP recommendations, addressing CVE-2026-9370).
- In **PBE**, every encrypted property has its own random salt, so decrypting `N` secrets performs `N` PBKDF2 derivations at startup.
- In **password-mode AES-256-GCM**, `SimpleGCMByteEncryptor` caches derived keys in a bounded LRU cache (`gcm-derived-key-cache-size`, default `512`, keyed by `(salt, iterations)`). Values encrypted by the same encryptor instance share a salt and derive the key only once; values encrypted separately with distinct random salts derive once each up to the cache bound.
- In **raw-key AES-256-GCM**, there is no PBKDF2 derivation at all — startup decryption is instantaneous regardless of how many secrets you have.

---

## The Zero-Spring Crypto Module (`jasypt-spring-boot-crypto`)

Introduced in `6.2.0`, [`jasypt-spring-boot-crypto`](../../jasypt-spring-boot-crypto/README.md) provides:
- Library-owned `StringEncryptor`, `ByteEncryptor`, `SaltGenerator`, and `IvGenerator` interfaces with **zero Spring** and **zero `org.jasypt:jasypt`** runtime dependencies.
- A clean-room MIT-licensed, byte-for-byte Jasypt-wire-compatible PBE implementation (`JasyptCompatiblePBEByteEncryptor` / `JasyptCompatiblePBEStringEncryptor`) verified bidirectionally against `org.jasypt:jasypt:1.9.3`.

This decouples `jasypt-spring-boot` from the unmaintained `org.jasypt:jasypt:1.9.3` artifact in preparation for `7.0.0`. Existing `ENC(...)` ciphertexts stay readable when the encryptor uses the same parameters that created them (values encrypted with pre-6.0 PBE defaults require `jasypt.encryptor.key-obtention-iterations=1000` or re-encryption — see [Upgrading to `6.x`](../migration/upgrading-to-6.x.md)).
