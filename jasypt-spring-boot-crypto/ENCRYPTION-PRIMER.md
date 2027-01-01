[← Crypto Module README](README.md) · [Project README](../README.md) · [Documentation Index](../docs/README.md) · [All Properties](../docs/reference/configuration-properties.md) · [CLI & Plugin Commands](../docs/reference/cli-and-plugin-commands.md)

# Encryption Primer & Mode Reference

New to `jasypt-spring-boot` encryption modes, or wondering whether a mode is **symmetric** or **asymmetric**, what the **default** is, or what **`--suite` / `jasypt.encryptor.suite`** does? This guide explains every cryptographic concept, wire format, mode, and option in plain English.

---

## Table of Contents

- [TL;DR: Defaults, Symmetric vs. Asymmetric & Suites](#tldr-defaults-symmetric-vs-asymmetric--suites)
- [Core Concepts in 2 Minutes](#core-concepts-in-2-minutes)
- [Decision Guide: Which Mode Should I Pick?](#decision-guide-which-mode-should-i-pick)
- [What Is `suite` (`JSB\x03`) vs. `algorithm`?](#what-is-suite-jsbx03-vs-algorithm)
- [Symmetric Modes (Shared Secret)](#symmetric-modes-shared-secret)
- [Asymmetric Modes (Public / Private Key Pair)](#asymmetric-modes-public--private-key-pair)
- [Key Management Patterns (Key Rings & Envelope `wrapped-dek`)](#key-management-patterns-key-rings--envelope-wrapped-dek)
- [Exact Mode Selection Precedence](#exact-mode-selection-precedence)
- [Standalone Java Usage (`jasypt-spring-boot-crypto`)](#standalone-java-usage-jasypt-spring-boot-crypto)

---

## TL;DR: Defaults, Symmetric vs. Asymmetric & Suites

1. **What is the default in `7.x`?**
   If you only set `jasypt.encryptor.password` (or `JASYPT_ENCRYPTOR_PASSWORD`) and nothing else, `jasypt-spring-boot` uses **Symmetric `AES-256-GCM` in password mode** (`PBKDF2WithHmacSHA256`, `600,000` iterations, authenticated `JSB\x02` format). No extra properties are required.
2. **Symmetric vs. Asymmetric:**
   - **Symmetric modes** use the **same secret** (either a password or a 256-bit key) to both encrypt and decrypt. Fastest and simplest, but anyone who can encrypt can also decrypt.
   - **Asymmetric modes** use a **key pair**: a **public key** to encrypt and a **private key** to decrypt. Developers and CI pipelines can encrypt new secrets using only the public key without ever holding production's private decryption key.
3. **What is `suite` (`jasypt.encryptor.suite` / `--suite`)?**
   A **suite** selects one of the **6 modern, self-describing `JSB\x03` encryption profiles** introduced in `7.2.0` (3 symmetric, 3 asymmetric post-quantum/hybrid). Each `JSB\x03` ciphertext carries an authenticated header declaring its exact suite, optional `key-id` (`kid`) for zero-downtime key rotation, KDF parameters, and nonce/KEM encapsulation — so the decryptor never has to guess settings.

### Master Comparison Table

| Mode | Type | Default / Selector | Cipher / KDF / KEM | Wire Format | Best For | Step-by-Step Guide |
|---|---|---|---|---|---|---|
| **AES-256-GCM (password)** | **Symmetric** | **Default** when only `password` is set | `PBKDF2WithHmacSHA256` (600k) + `AES-256-GCM` | `JSB\x02` | Simplest authenticated setup from a passphrase | [AES-256-GCM Password Guide](../docs/how-to/encrypt-with-aes-gcm-password.md) |
| **AES-256-GCM (256-bit key)** | **Symmetric** | `gcm-secret-key-*` | Raw 256-bit AES key + `AES-256-GCM` (96-bit IV) | Raw GCM | Fast production/CI setup with a secret manager | [AES-256-GCM Key Guide](../docs/how-to/encrypt-with-aes-gcm-key.md) |
| **`xaes-256-gcm`** | **Symmetric** | `suite: xaes-256-gcm` + 256-bit key | C2SP `XAES-256-GCM` (192-bit nonce, pure JDK 17) | `JSB\x03` (`0x01`) | Modern production symmetric mode with key rings, `kid` routing, and high random-nonce ceiling (192-bit) | [JSB3 & Key Rings Guide](../docs/how-to/jsb3-keyring-argon2-and-pqc.md) |
| **`argon2id-xaes-256-gcm`** | **Symmetric** | `suite: argon2id-xaes-256-gcm` + `password` | RFC 9106 `Argon2id` + `XAES-256-GCM` (pure JDK 17) | `JSB\x03` (`0x02`) | Strongest password-based mode (memory-hard against GPU/ASIC cracking) | [JSB3 & Key Rings Guide](../docs/how-to/jsb3-keyring-argon2-and-pqc.md) |
| **`pbkdf2-xaes-256-gcm`** | **Symmetric** | `suite: pbkdf2-xaes-256-gcm` + `password` | `PBKDF2-HMAC-SHA256/512` + `XAES-256-GCM` | `JSB\x03` (`0x03`) | FIPS-friendly PBKDF2 password mode with `JSB\x03` `kid` rotation & 192-bit nonces | [JSB3 & Key Rings Guide](../docs/how-to/jsb3-keyring-argon2-and-pqc.md) |
| **Legacy PBE (password)** | **Symmetric** | `password` + `algorithm: PBEWITHHMACSHA512ANDAES_256` *(opt-in)* | `PBKDF2` + `AES-256-CBC` *(unauthenticated)* | Jasypt 1.9.x | Interop with existing Jasypt 1.9.x / `6.x` ciphertexts | [Legacy PBE Guide](../docs/how-to/encrypt-with-pbe-password.md) |
| **RSA + Authenticated Hybrid** | **Asymmetric** | `public-key-*` / `private-key-*` | `RSA-OAEP-SHA256` + `AES-256-GCM` (Hybrid v2 default) | RSA Hybrid v2 | Classical public/private key separation (dev/CI encrypts, prod decrypts) | [Asymmetric RSA Guide](../docs/how-to/encrypt-with-asymmetric-rsa.md) |
| **`ml-kem-1024`** | **Asymmetric** *(PQC)* | `suite: ml-kem-1024` + `pq-*-key-*` | NIST FIPS 203 `ML-KEM-1024` + `HKDF-SHA-384` + `AES-256-GCM` | `JSB\x03` (`0x10`) | Pure post-quantum CNSA 2.0 public/private key separation (Level 5) | [JSB3 & Post-Quantum Guide](../docs/how-to/jsb3-keyring-argon2-and-pqc.md) |
| **`x25519-ml-kem-768`** | **Asymmetric** *(PQ/T Hybrid)* | `suite: x25519-ml-kem-768` + `pq-*-key-*` | `X25519` + `ML-KEM-768` + `HKDF-SHA-256` + `AES-256-GCM` | `JSB\x03` (`0x11`) | Best-practice hybrid classical + post-quantum (Level 3; alias `xwing`) | [JSB3 & Post-Quantum Guide](../docs/how-to/jsb3-keyring-argon2-and-pqc.md) |
| **`p384-ml-kem-1024`** | **Asymmetric** *(PQ/T Hybrid)* | `suite: p384-ml-kem-1024` + `pq-*-key-*` | `P-384` + `ML-KEM-1024` + `HKDF-SHA-384` + `AES-256-GCM` | `JSB\x03` (`0x12`) | CNSA 2.0 / FIPS-aligned classical + post-quantum hybrid (Level 5) | [JSB3 & Post-Quantum Guide](../docs/how-to/jsb3-keyring-argon2-and-pqc.md) |

---

## Core Concepts in 2 Minutes

### 1. Symmetric vs. Asymmetric Encryption
- **Symmetric:** One shared secret (a passphrase or a 32-byte random key) locks and unlocks the data. Because symmetric ciphers are extremely fast and produce compact ciphertexts, they are ideal when your runtime and your CI/secret manager share access to the same key (or when a single operator manages secrets).
- **Asymmetric:** Two mathematically linked keys — a **public key** (safe to check into a repo or hand to developers/CI) that can **only encrypt**, and a **private key** (kept strictly in production/KMS) that **decrypts**. Even if a developer's laptop or CI runner is compromised, attackers cannot decrypt existing secrets.

### 2. Authenticated Encryption (AEAD) vs. Unauthenticated CBC
- **AEAD (`AES-256-GCM`, `XAES-256-GCM`):** Provides both **confidentiality** (hides plaintext) and **integrity/authenticity** (a 128-bit authentication tag). If a single bit of the ciphertext, header, or `key-id` is altered, decryption fails immediately instead of returning garbage or leaking padding-oracle signals.
- **Unauthenticated CBC (Legacy PBE):** Only encrypts; it does not authenticate the ciphertext. Retained solely for backwards compatibility with pre-`7.0` Jasypt deployments.

### 3. Raw 256-Bit Keys vs. Passwords + KDFs (`PBKDF2` vs. `Argon2id`)
- **Raw 256-bit key** (32 random bytes, Base64-encoded): Full 256-bit entropy directly usable by AES-256 — **sub-millisecond startup**, no key-derivation overhead. Generate one with `jasypt keygen --suite xaes-256-gcm --out secret.key`.
- **Password + KDF (Key Derivation Function):** Human passwords have lower entropy, so a KDF deliberately burns CPU (and for `Argon2id`, RAM) to slow down offline brute-force attacks:
  - **`PBKDF2-HMAC-SHA256`** (`600,000` iterations by default): Built into every JDK and FIPS-validated providers, CPU-bound.
  - **`Argon2id`** (RFC 9106, `19,456` KiB RAM, `t=2`, `p=1` by default, pure JDK 17 clean-room implementation): **Memory-hard** — resists GPU and ASIC cracking far better than PBKDF2 while staying fast on normal servers.

### 4. Nonces / IVs: 96-Bit `AES-256-GCM` vs. 192-Bit `XAES-256-GCM`
Every AEAD encryption needs a unique random **nonce** (IV) per message under the same key:
- Standard `AES-256-GCM` uses a **96-bit (12-byte) nonce** (safe up to ~2^32 random encryptions per key before birthday-bound collision risk rises).
- **`XAES-256-GCM`** (C2SP extended-nonce construction built on standard JCA AES-256) uses a **192-bit (24-byte) nonce** to derive a fresh per-message AES-256 subkey — making random nonce collisions practically impossible even across billions of stateless CI encryptions.

### 5. Hybrid Asymmetric & Post-Quantum KEM (`ML-KEM`)
Asymmetric algorithms cannot directly encrypt arbitrarily large values (and RSA/ECC are vulnerable to future cryptographically relevant quantum computers under "harvest now, decrypt later" attacks):
- **RSA Hybrid v2:** Encrypts your property with a fresh random `AES-256-GCM` key and wraps that key with `RSA-OAEP-SHA256` (binding the envelope header via AAD).
- **Post-Quantum KEM (`ML-KEM`):** NIST FIPS 203 Key Encapsulation Mechanism derives a shared secret resistant to quantum attacks (`ML-KEM-1024`), or combines it with a classical elliptic curve (`X25519 + ML-KEM-768` or `P-384 + ML-KEM-1024`) so security holds as long as **either** classical or post-quantum math remains unbroken.
- **Java runtime note:** `ML-KEM` runs **natively with zero external dependencies on Java 24/25+** (OpenJDK JEP 496). On **Java 17/21**, `org.bouncycastle:bcprov-jdk18on` (`>= 1.79`) is **required** on the classpath (`KemBridge` auto-loads Bouncy Castle from the classpath; on Java 21 another JCA `KEM` provider also works if registered or explicitly configured, while Java 17 specifically requires Bouncy Castle because Java 17 lacks `javax.crypto.KEM`).

---

## Decision Guide: Which Mode Should I Pick?

```mermaid
flowchart TD
    Q1{"Should writers (devs/CI)\nbe unable to decrypt?"}
    Q1 -- "Yes (Direct Asymmetric)" --> Q2{"Need Post-Quantum\nresistance?"}
    Q2 -- "Yes (Hybrid classical + PQ)" --> M_PQT["suite: x25519-ml-kem-768\nor p384-ml-kem-1024\n(direct per-property encrypt)"]
    Q2 -- "Yes (Pure CNSA 2.0 PQ)" --> M_MLKEM["suite: ml-kem-1024\n(direct per-property encrypt)"]
    Q2 -- "No (Classical RSA)" --> M_RSA["Asymmetric RSA + Hybrid v2\n(public-key-* / private-key-*)"]

    Q1 -- "No (Symmetric)" --> Q3{"Do you have a 256-bit key\nor a passphrase?"}
    Q3 -- "256-bit key" --> Q4{"Need key rings (kid)\nor 192-bit nonces?"}
    Q4 -- "Yes (Recommended modern)" --> M_XAES["suite: xaes-256-gcm\n(or keys.<kid>.* ring)"]
    Q4 -- "Simple single key" --> M_GCMK["AES-256-GCM raw key\n(gcm-secret-key-*)"]

    Q3 -- "Passphrase" --> Q5{"Need Argon2id, key rings,\nor zero-config default?"}
    Q5 -- "Strongest KDF + JSB3" --> M_ARGON["suite: argon2id-xaes-256-gcm"]
    Q5 -- "Zero-config default" --> M_GCMP["AES-256-GCM password\n(jasypt.encryptor.password)"]
    Q5 -- "Legacy Jasypt 1.9.x interop" --> M_PBE["Legacy PBE\n(algorithm: PBEWITHHMACSHA512ANDAES_256)"]
```

---

## What Is `suite` (`JSB\x03`) vs. `algorithm`?

A common source of confusion is when to use **`jasypt.encryptor.suite`** (CLI `--suite`) versus **`jasypt.encryptor.algorithm`** (CLI `--algorithm`):

| Setting | CLI Flag | Purpose | When to Use |
|---|---|---|---|
| **`jasypt.encryptor.suite`** | `--suite <name>` | Selects one of the **6 `JSB\x03` agile cryptographic suites** (each bundles cipher + KDF/KEM + nonce size + authenticated wire header into a single canonical name). | Whenever you want `XAES-256-GCM`, `Argon2id`, `PBKDF2+XAES`, Post-Quantum `ML-KEM` / PQ-T hybrid, or multi-key rotation rings (`keys.<kid>.*`). |
| **`jasypt.encryptor.algorithm`** | `--algorithm <name>` | Selects the **classical (non-`JSB\x03`)** algorithm when `suite` is **not** set. Defaults to `AES-256-GCM` for password mode in `7.0+`; set to `PBEWITHHMACSHA512ANDAES_256` to opt into legacy Jasypt PBE. | Only for classical password `AES-256-GCM` (default) or legacy Jasypt PBE compatibility. |
| **`jasypt.encryptor.asymmetric-algorithm`** | `--asymmetric-algorithm <name>` | Selects the **RSA cipher padding** for classical RSA mode (default `RSA/ECB/OAEPWithSHA-256AndMGF1Padding`). | Only for classical RSA mode (`public-key-*` / `private-key-*`). |

### All `JSB\x03` Suites (`jasypt.encryptor.suite` / `--suite` & Optional KMS Modules)

| Canonical `suite` Name | Accepted Aliases | Wire ID | Type | Primitives | Nonce | NIST PQ Level | Runtime Dependency |
|---|---|---|---|---|---|---|---|
| `xaes-256-gcm` | `xaes`, `xaes256gcm` | `0x01` | **Symmetric** (raw key) | C2SP `XAES-256-GCM` | 192-bit | Level 5 *(symmetric)* | Pure JDK 17+ (zero deps) |
| `argon2id-xaes-256-gcm` | `argon2id` | `0x02` | **Symmetric** (password) | RFC 9106 `Argon2id` + `XAES-256-GCM` | 192-bit | Level 5 *(symmetric)* | Pure JDK 17+ (zero deps) |
| `pbkdf2-xaes-256-gcm` | `pbkdf2-xaes` | `0x03` | **Symmetric** (password) | `PBKDF2-HMAC-SHA256/512` + `XAES-256-GCM` | 192-bit | Level 5 *(symmetric)* | Pure JDK 17+ (zero deps) |
| `ml-kem-1024` | `mlkem1024`, `ml-kem-1024-aes-256-gcm` | `0x10` | **Asymmetric** (PQC KEM) | `ML-KEM-1024` + `HKDF-SHA-384` + `AES-256-GCM` | 96-bit *(ephemeral key)* | Level 5 | Native on Java 24/25+; requires `bcprov-jdk18on >= 1.79` on Java 17/21 (or a registered/configured `KEM` provider on Java 21) |
| `x25519-ml-kem-768` | `xwing`, `x-wing`, `ml-kem-768-x25519` | `0x11` | **Asymmetric** (PQ/T Hybrid) | `X25519` + `ML-KEM-768` + `HKDF-SHA-256` + `AES-256-GCM` | 96-bit *(ephemeral key)* | Level 3 | Native on Java 24/25+; requires `bcprov-jdk18on >= 1.79` on Java 17/21 (or a registered/configured `KEM` provider on Java 21) |
| `p384-ml-kem-1024` | `p-384-ml-kem-1024`, `ml-kem-1024-p384` | `0x12` | **Asymmetric** (PQ/T Hybrid) | `P-384` + `ML-KEM-1024` + `HKDF-SHA-384` + `AES-256-GCM` | 96-bit *(ephemeral key)* | Level 5 | Native on Java 24/25+; requires `bcprov-jdk18on >= 1.79` on Java 17/21 (or a registered/configured `KEM` provider on Java 21) |
| `kms-envelope` *(since `7.3.0`)* | `kms`, `kms-envelope-xaes-256-gcm` | `0x20` | **Envelope** (Cloud KMS / Vault) | KMS-wrapped 256-bit DEK + `XAES-256-GCM` | 192-bit | Payload AES-256 *(KMS-dependent)* | Optional starter (`kms-aws`, `kms-gcp`, `kms-azure`, or zero-dep `vault-transit`) |

> **Note on `jasypt keygen --suite`:** `keygen` generates raw key material, so it accepts `aes-256-gcm`, `xaes-256-gcm`, `ml-kem-1024`, `x25519-ml-kem-768`, and `p384-ml-kem-1024` (password suites `argon2id-xaes-256-gcm` and `pbkdf2-xaes-256-gcm` use a passphrase instead of a generated key file).

---

## Symmetric Modes (Shared Secret)

All symmetric modes use the **same secret** for encryption and decryption.

### 1. AES-256-GCM (Password Mode) — **Default in `7.0+`**

- **Type:** Symmetric (passphrase) · **Authenticated (`JSB\x02` wire format)**
- **Activated by:** Setting `jasypt.encryptor.password` (with default `algorithm: AES-256-GCM`) or `jasypt.encryptor.gcm-secret-key-password`
- **How it works:** Derives a 256-bit AES key using `PBKDF2WithHmacSHA256` (`600,000` iterations by default), encrypts with `AES-256-GCM` (12-byte random IV, 128-bit auth tag), and stores `JSB\x02 | iterations | salt | IV | ciphertext+tag`. Derived keys are cached in an LRU cache (`gcm-derived-key-cache-size`, default `512`) so startup stays fast.
- **Key options:**
  - `jasypt.encryptor.password` (or `gcm-secret-key-password`)
  - `jasypt.encryptor.gcm-secret-key-algorithm` (default `PBKDF2WithHmacSHA256`)
  - `jasypt.encryptor.key-obtention-iterations` (default `600000` for default `AES-256-GCM`)
  - `jasypt.encryptor.gcm-max-decryption-iterations` (DoS cap, default `1000000`)
  - `jasypt.encryptor.gcm-per-encryption-salt` (default `false`; set `true` for a fresh random salt per ciphertext)
- **CLI example:**
  ```bash
  jasypt encrypt-value --password-env JASYPT_ENCRYPTOR_PASSWORD --value "my-db-secret"
  ```
- **Full guide:** [Encrypt with AES-256-GCM (Password)](../docs/how-to/encrypt-with-aes-gcm-password.md)

### 2. AES-256-GCM (Raw 256-Bit Key)

- **Type:** Symmetric (raw 256-bit key) · **Authenticated (raw GCM)**
- **Activated by:** `jasypt.encryptor.gcm-secret-key-location` or `jasypt.encryptor.gcm-secret-key-string`
- **How it works:** Encrypts directly with the 256-bit AES key and a fresh 12-byte `SecureRandom` IV (`IV | ciphertext+tag`). Zero KDF overhead — instantaneous decryption regardless of secret count. Fixed/no-op IV generators are explicitly rejected.
- **Key options:**
  - `jasypt.encryptor.gcm-secret-key-location` (e.g. `file:/etc/secrets/gcm.key`) or `gcm-secret-key-string` (Base64)
  - `jasypt.encryptor.gcm-min-key-bits` (default `0` for compatibility with existing 128/192-bit keys; set `256` to enforce AES-256)
- **CLI example:**
  ```bash
  jasypt keygen --suite aes-256-gcm --out secret.key
  jasypt encrypt-value --gcm-secret-key-location file:secret.key --value "my-db-secret"
  ```
- **Full guide:** [Encrypt with AES-256-GCM (256-Bit Key)](../docs/how-to/encrypt-with-aes-gcm-key.md)

### 3. `JSB\x03` `xaes-256-gcm` (Extended-Nonce Raw 256-Bit Key)

- **Type:** Symmetric (raw 256-bit key) · **Authenticated (`JSB\x03`, suite `0x01`)**
- **Activated by:** `jasypt.encryptor.suite=xaes-256-gcm` + `gcm-secret-key-location` / `gcm-secret-key-string` (also the default suite for raw-key entries inside `jasypt.encryptor.keys.<kid>.*`)
- **Why choose it over classical raw AES-256-GCM:** Adds **192-bit random nonces** (C2SP `XAES-256-GCM`), an authenticated self-describing `JSB\x03` header, and optional **`key-id` (`kid`) tagging** for live zero-downtime key rings — still pure JDK 17 with zero runtime dependencies.
- **Key options:**
  - `jasypt.encryptor.suite=xaes-256-gcm`
  - `jasypt.encryptor.gcm-secret-key-location` or `gcm-secret-key-string` (must be 256-bit)
  - `jasypt.encryptor.key-id` (optional `kid`, e.g. `prod-2026`)
- **CLI example:**
  ```bash
  jasypt keygen --suite xaes-256-gcm --out xaes.key
  jasypt encrypt-value --suite xaes-256-gcm --key-id prod-2026 \
    --gcm-secret-key-location file:xaes.key --value "my-db-secret"
  ```
- **Full guide:** [Use JSB3 Suites, Key Rings & Post-Quantum KEM](../docs/how-to/jsb3-keyring-argon2-and-pqc.md)

### 4. `JSB\x03` `argon2id-xaes-256-gcm` (Memory-Hard Password Mode)

- **Type:** Symmetric (passphrase) · **Authenticated (`JSB\x03`, suite `0x02`)**
- **Activated by:** `jasypt.encryptor.suite=argon2id-xaes-256-gcm` + `jasypt.encryptor.password` (also the default suite for password entries inside `jasypt.encryptor.keys.<kid>.*`)
- **Why choose it:** Clean-room pure JDK 17 RFC 9106 **Argon2id** (memory-hard against GPU/ASIC password cracking) paired with 192-bit nonce `XAES-256-GCM` and untrusted-header DoS ceilings.
- **Key options:**
  - `jasypt.encryptor.suite=argon2id-xaes-256-gcm` + `jasypt.encryptor.password`
  - `jasypt.encryptor.argon2.memory-kib` (default `19456` KiB / 19 MiB), `iterations` (default `2`), `parallelism` (default `1`)
  - DoS ceilings on decrypt: `argon2.max-memory-kib` (default `65536`), `argon2.max-iterations` (default `10`), `argon2.max-parallelism` (default `4`)
- **CLI example:**
  ```bash
  jasypt encrypt-value --suite argon2id-xaes-256-gcm \
    --password-env JASYPT_ENCRYPTOR_PASSWORD --value "my-db-secret"
  ```
- **Full guide:** [Use JSB3 Suites, Key Rings & Post-Quantum KEM](../docs/how-to/jsb3-keyring-argon2-and-pqc.md)

### 5. `JSB\x03` `pbkdf2-xaes-256-gcm` (FIPS-Friendly PBKDF2 + Extended Nonce)

- **Type:** Symmetric (passphrase) · **Authenticated (`JSB\x03`, suite `0x03`)**
- **Activated by:** `jasypt.encryptor.suite=pbkdf2-xaes-256-gcm` + `jasypt.encryptor.password`
- **Why choose it:** Keeps standard JCA `PBKDF2WithHmacSHA256` / `PBKDF2WithHmacSHA512` (useful in FIPS-constrained environments) while gaining `JSB\x03` `kid` key-ring routing and 192-bit `XAES-256-GCM` nonces.
- **CLI example:**
  ```bash
  jasypt encrypt-value --suite pbkdf2-xaes-256-gcm \
    --password-env JASYPT_ENCRYPTOR_PASSWORD --value "my-db-secret"
  ```
- **Full guide:** [Use JSB3 Suites, Key Rings & Post-Quantum KEM](../docs/how-to/jsb3-keyring-argon2-and-pqc.md)

### 6. Legacy Password-Based Encryption (PBE) — *Opt-In Compatibility Only*

- **Type:** Symmetric (passphrase) · **Unauthenticated CBC (Jasypt 1.9.x wire format)**
- **Activated by:** `jasypt.encryptor.password` + explicit `jasypt.encryptor.algorithm=PBEWITHHMACSHA512ANDAES_256` (or another `PBE*` algorithm)
- **Why choose it:** Only when you must read or emit ciphertexts compatible with legacy Jasypt 1.9.x / `jasypt-spring-boot 3.x–6.x` deployments. Prefer `AES-256-GCM` or `JSB\x03` for all new secrets.
- **Key options:** `algorithm`, `key-obtention-iterations` (`210000` for HMAC-SHA512 PBE, `600000` for other PBKDF2), `salt-generator-classname`, `iv-generator-classname`, `string-output-type` (`base64` or `hexadecimal`).
- **Full guide:** [Encrypt with Password-Based Encryption (PBE)](../docs/how-to/encrypt-with-pbe-password.md)

---

## Asymmetric Modes (Public / Private Key Pair)

All direct asymmetric modes separate **encryption (public key)** from **decryption (private key)**: writers only need the public key, while only the decrypting runtime needs the private key. *(Note: if you opt into two-tier `wrapped-dek` below, encrypting new properties unwraps the shared DEK first, so writers need decryption access too.)*

### 7. Asymmetric RSA + Authenticated Hybrid v2

- **Type:** Asymmetric (classical RSA-2048+ key pair) · **Authenticated Hybrid AEAD**
- **Activated by:** `jasypt.encryptor.public-key-location` / `public-key-string` (to encrypt) and `private-key-location` / `private-key-string` (to decrypt)
- **How it works:** In `7.0+`, defaults to **`RSA/ECB/OAEPWithSHA-256AndMGF1Padding` + Authenticated Hybrid v2 (`AES-256-GCM`)**, enforces a minimum 2048-bit RSA key (`asymmetric-min-key-bits: 2048`), and handles arbitrarily long plaintexts safely.
- **Key options:**
  - `public-key-location` / `public-key-string`, `public-key-format` (`DER` or `PEM`)
  - `private-key-location` / `private-key-string`, `private-key-format` (`DER` or `PEM`)
  - `asymmetric-algorithm` (default `RSA/ECB/OAEPWithSHA-256AndMGF1Padding`)
  - `asymmetric-hybrid` (default `true`), `asymmetric-strict-hybrid` (default `true`), `asymmetric-hybrid-authenticated` (default `true`), `asymmetric-reject-v1-hybrid` (default `false`), `asymmetric-min-key-bits` (default `2048`)
- **CLI example:**
  ```bash
  jasypt encrypt-value --public-key-location file:public_key.pem \
    --public-key-format PEM --value "my-db-secret"
  ```
- **Full guide:** [Encrypt with Asymmetric RSA & Hybrid Keys](../docs/how-to/encrypt-with-asymmetric-rsa.md)

### 8–10. Post-Quantum `ML-KEM` & PQ/T Hybrid Suites (`JSB\x03`)

- **Type:** Asymmetric (Post-Quantum KEM key pair) · **Authenticated (`JSB\x03`, suites `0x10`, `0x11`, `0x12`)**
- **Suites:**
  - **`ml-kem-1024`** (`0x10`): Pure NIST FIPS 203 `ML-KEM-1024` + `HKDF-SHA-384` + `AES-256-GCM` (CNSA 2.0, NIST Level 5).
  - **`x25519-ml-kem-768`** (`0x11`, alias `xwing`): Classical `X25519` + `ML-KEM-768` + `HKDF-SHA-256` + `AES-256-GCM` (NIST Level 3 — recommended general-purpose PQ/T hybrid).
  - **`p384-ml-kem-1024`** (`0x12`): Classical `P-384` + `ML-KEM-1024` + `HKDF-SHA-384` + `AES-256-GCM` (CNSA 2.0 / FIPS-aligned PQ/T hybrid, NIST Level 5).
- **Activated by:** `jasypt.encryptor.suite=<suite>` + `pq-public-key-location` / `pq-public-key-string` (encrypt) and `pq-private-key-location` / `pq-private-key-string` (decrypt)
- **Java runtime note:** Native zero-dependency `javax.crypto.KEM` on **Java 24/25+**. On **Java 17/21**, `org.bouncycastle:bcprov-jdk18on` (`>= 1.79`) is **required** on the runtime classpath (on Java 21 a registered/explicitly configured `KEM` provider also works; Java 17 specifically requires Bouncy Castle). For the CLI exec JAR on Java 17/21, launch via `PropertiesLauncher` with `-Dloader.path=...` — see the guide below.
- **CLI example:**
  ```bash
  # Generate a hybrid PQ/T key pair (private key written 0600)
  jasypt keygen --suite x25519-ml-kem-768 --public-out pq-pub.pem --private-out pq-priv.pem

  # Encrypt using ONLY the public key
  jasypt encrypt-value --suite x25519-ml-kem-768 \
    --pq-public-key-location file:pq-pub.pem --value "my-db-secret"
  ```
- **Full guide:** [Use JSB3 Suites, Key Rings & Post-Quantum KEM](../docs/how-to/jsb3-keyring-argon2-and-pqc.md)

---

## Key Management Patterns (Key Rings & Envelope `wrapped-dek`)

These two patterns compose with the modes above to solve real-world operational problems:

### Live Multi-Key Rotation Ring (`jasypt.encryptor.keys.<kid>.*`)
Instead of a single global key that requires big-bang re-encryption on rotation, define multiple named keys (`keys.k2025.*`, `keys.k2026.*`) and point `active-key-id: k2026` at the newest key:
- New encryptions use `active-key-id` and embed `kid` in the authenticated `JSB\x03` header.
- Decryption routes automatically by `kid` in O(1) — old secrets encrypted with `k2025` keep working alongside new `k2026` secrets until you rotate them with `jasypt reencrypt`.
- You can even keep a classical `password`, RSA, or AES-GCM configuration alongside `keys.*` as an automatic fallback for pre-`JSB\x03` ciphertexts during migration.

### Two-Tier Envelope Encryption (`jasypt.encryptor.wrapped-dek`)
Post-quantum `ML-KEM` ciphertexts include a ~1.1–1.6 KB KEM encapsulation per value. If you have dozens of secrets in `application.yml`, you can trade per-property public-key-only writes for compact ciphertexts via SOPS-style two-tier envelope encryption:
1. Run `jasypt wrap-dek` to generate one random 256-bit Data Encryption Key (DEK) and wrap it with your asymmetric PQ KEM (or symmetric KEK) into a single `jasypt.encryptor.wrapped-dek: ENC(...)` property.
2. Every secret in the file is encrypted with that shared DEK using compact `XAES-256-GCM` (~60 bytes overhead per secret instead of ~1.6 KB), with only a single KEK unwrap at startup.
3. **Key-access tradeoff:** Because `WrappedDekStringEncryptor` must unwrap `wrapped-dek` before encrypting a new value, writers adding secrets to a `wrapped-dek` file **need decryption access** (e.g. the private key or symmetric KEK). If developers or CI writers must never be able to decrypt existing secrets, use **direct per-property asymmetric encryption** (without `wrapped-dek`) instead.

See [Use JSB3 Suites, Key Rings & Post-Quantum KEM](../docs/how-to/jsb3-keyring-argon2-and-pqc.md) for complete examples of both patterns.

---

## Exact Mode Selection Precedence

When `jasypt-spring-boot` constructs the default `StringEncryptor` (unless you register your own `@Bean StringEncryptor`), `StringEncryptorBuilder` checks configuration in this exact order:

1. **Multi-key rotation ring:** `jasypt.encryptor.keys.<kid>.*` (or `active-key-id`) is set → builds `KeyRingStringEncryptor` (with optional fallback to rule 3, 4, or 5 for pre-`JSB\x03` ciphertexts).
2. **`JSB\x03` agile suite:** `jasypt.encryptor.suite` or any `pq-public-key-*` / `pq-private-key-*` property is set → builds `Jsb3Encryptor`.
3. **Password mode:** `jasypt.encryptor.password` is set:
   - Default (`algorithm` unset or `AES-256-GCM`) → **Symmetric `AES-256-GCM` password mode (`JSB\x02`)**.
   - Explicit PBE algorithm (e.g. `PBEWITHHMACSHA512ANDAES_256`) → **Legacy PBE mode**.
4. **Asymmetric RSA:** `public-key-*` or `private-key-*` is set → builds `SimpleAsymmetricStringEncryptor` (OAEP-SHA256 + Authenticated Hybrid v2 by default).
5. **Raw-key AES-256-GCM:** `gcm-secret-key-string`, `gcm-secret-key-location`, or `gcm-secret-key-password` is set → builds `SimpleGCMStringEncryptor`.
- **Envelope wrapper overlay:** If `jasypt.encryptor.wrapped-dek` is also set, the selected encryptor above becomes the Key Encryption Key (KEK) inside `WrappedDekStringEncryptor`.

> **Audit what is actually in your repo without any keys:** Run `jasypt inspect --dir src/main/resources` (or `--format cbom` for a CycloneDX 1.6 Cryptography Bill of Materials) to inspect every `ENC(...)` wire format, suite, `kid`, and quantum-readiness flag — see [Audit Ciphertexts & CycloneDX CBOM](../docs/how-to/audit-and-cbom-inspection.md).

---

## Standalone Java Usage (`jasypt-spring-boot-crypto`)

All modern `JSB\x03` suites, zero-key inspection, and legacy Jasypt-compatible PBE live in `jasypt-spring-boot-crypto` with **zero Spring** and **zero `org.jasypt`** runtime dependencies:

```xml
<dependency>
    <groupId>com.github.ulisesbocchio</groupId>
    <artifactId>jasypt-spring-boot-crypto</artifactId>
    <version>7.2.1</version>
</dependency>
```

```java
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Encryptor;
import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.Jsb3Suite;
import com.ulisesbocchio.jasyptspringboot.crypto.jsb3.PostQuantumKeys;

// 1. Symmetric JSB3 XAES-256-GCM (raw 256-bit key, 192-bit random nonce)
String keyBase64 = PostQuantumKeys.generateRawAes256KeyBase64();
StringEncryptor xaes = new Jsb3Encryptor(
        Jsb3Encryptor.Config.builder(Jsb3Suite.XAES_256_GCM)
                .rawKeyBase64(keyBase64)
                .keyId("prod-2026")
                .build());
String ct = xaes.encrypt("my-secret");
String pt = xaes.decrypt(ct);

// 2. Symmetric JSB3 Argon2id + XAES-256-GCM (password-based, pure JDK 17)
StringEncryptor argon2 = new Jsb3Encryptor(
        Jsb3Encryptor.Config.builder(Jsb3Suite.ARGON2ID_XAES_256_GCM)
                .password("my-passphrase".toCharArray())
                .keyId("prod-2026")
                .build());

// 3. Asymmetric Post-Quantum / PQ-T Hybrid (native on Java 24/25+; requires Bouncy Castle >= 1.79 on Java 17/21)
PostQuantumKeys.GeneratedKeyPair kp = PostQuantumKeys.generateKeyPair(Jsb3Suite.X25519_ML_KEM_768_AES_256_GCM, null);
StringEncryptor pqEncryptor = new Jsb3Encryptor(
        Jsb3Encryptor.Config.builder(Jsb3Suite.X25519_ML_KEM_768_AES_256_GCM)
                .pqPublicKey(kp.publicKeyPem())
                .pqPrivateKey(kp.privateKeyPem())
                .keyId("pq-2026")
                .build());
```

---

## Where to Go Next

- **Browse all properties & defaults:** [Configuration Properties Reference](../docs/reference/configuration-properties.md)
- **Browse all CLI flags, Maven goals & Gradle tasks:** [CLI, Maven Plugin & Gradle Plugin Reference](../docs/reference/cli-and-plugin-commands.md)
- **Architectural & security tradeoffs:** [Architecture & Security Tradeoffs](../docs/explanation/architecture-and-security.md)
- **Step-by-step `JSB\x03`, Key Rings & Post-Quantum setup:** [Use JSB3 Suites, Key Rings & Post-Quantum KEM](../docs/how-to/jsb3-keyring-argon2-and-pqc.md)
