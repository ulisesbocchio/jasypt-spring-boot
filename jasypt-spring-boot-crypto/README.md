# jasypt-spring-boot-crypto

Zero-Spring, zero-`org.jasypt` pure JDK 17 JCA cryptography SPI, modern `JSB\x03` agile suites (`XAES-256-GCM`, clean-room `Argon2id`, Post-Quantum `ML-KEM` / PQ-T hybrid), zero-key CBOM inspection, and clean-room MIT Jasypt-wire-compatible PBE codec introduced in **`6.2.0`**.

> **New here or choosing a mode?** Start with the **[Encryption Primer & Mode Reference](ENCRYPTION-PRIMER.md)** — plain-English guide to **symmetric vs. asymmetric** modes, the **`7.x` default**, what **`suite`** (`JSB\x03`) means, key rings, `wrapped-dek`, and exact mode selection precedence.

## Why This Module Exists

- **Minimal footprint:** Only compile dependency is `slf4j-api` — no Spring Framework and no `org.jasypt:jasypt` runtime dependency (`org.jasypt:1.9.3` is used strictly in `<scope>test</scope>` as a golden-vector interop oracle).
- **Library-owned SPI (`com.ulisesbocchio.jasyptspringboot.crypto`):**
  - `StringEncryptor` / `ByteEncryptor`
  - `SaltGenerator` / `IvGenerator` (`RandomSaltGenerator`, `ZeroSaltGenerator`, `FixedByteArraySaltGenerator`, `RandomIvGenerator`, `NoIvGenerator`, `FixedByteArrayIvGenerator`)
  - `EncryptionException`
  - `GeneratorRegistry` (resolves built-in and legacy `org.jasypt.{salt,iv}.*` generator names and loads custom classes safely with `Class.forName(..., false, cl)`)
- **Clean-room Jasypt-wire-compatible PBE codec:** `JasyptCompatiblePBEConfig`, `JasyptCompatiblePBEByteEncryptor`, and `JasyptCompatiblePBEStringEncryptor` provide lock-free thread-safe JCA PBE encryption/decryption that is byte-for-byte compatible with Jasypt 1.9.x ciphertexts (AES/DES/3DES/RC4, Unicode NFC normalization, whitespace-tolerant Base64 decoding, uppercase hexadecimal encoding, and JCA `Provider` routing).
- **Zero-key Ciphertext Inspector & CycloneDX 1.6 CBOM (`7.1.0+`, `com.ulisesbocchio.jasyptspringboot.crypto.inspect`):** `CiphertextInspector` decodes `JSB\x03`, `JSB\x02`, RSA hybrid v1/v2, and legacy PBE wire headers without keys or decryption.
- **`JSB\x03` Agile Envelope, `XAES-256-GCM`, `Argon2id` & Post-Quantum `ML-KEM` (`7.2.0+`, `com.ulisesbocchio.jasyptspringboot.crypto.jsb3`):**
  - Pure JDK 17 C2SP `XAES-256-GCM` (192-bit nonce), RFC 5869 `HKDF`, RFC 7693 `BLAKE2b`, and clean-room RFC 9106 `Argon2id` with zero third-party runtime dependencies.
  - Adaptive `KemBridge` supporting `ML-KEM-1024`, `X25519 + ML-KEM-768`, and `P-384 + ML-KEM-1024` natively on Java 24/25+ (OpenJDK JEP 496) with automatic Bouncy Castle fallback on Java 17/21.

## Usage

`jasypt-spring-boot-crypto` is pulled in transitively by `jasypt-spring-boot` and `jasypt-spring-boot-starter`, or can be used standalone in non-Spring Java 17+ projects:

```xml
<dependency>
    <groupId>com.github.ulisesbocchio</groupId>
    <artifactId>jasypt-spring-boot-crypto</artifactId>
    <version>7.3.0</version>
</dependency>
```

```java
JasyptCompatiblePBEConfig config = new JasyptCompatiblePBEConfig();
config.setPassword("my-master-password");
config.setAlgorithm("PBEWITHHMACSHA512ANDAES_256");
config.setKeyObtentionIterations(210_000);

StringEncryptor encryptor = new JasyptCompatiblePBEStringEncryptor(config);
String encrypted = encryptor.encrypt("secret-value");
String decrypted = encryptor.decrypt(encrypted);
```

See the [Encryption Primer & Mode Reference](ENCRYPTION-PRIMER.md) for all modes and standalone `Jsb3Encryptor` examples, [How to Register a Custom StringEncryptor](../docs/how-to/custom-encryptor.md), and [Upgrading to 7.0.0](../docs/migration/upgrading-to-7.0.md) for Spring Boot usage.
