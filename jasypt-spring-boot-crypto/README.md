# jasypt-spring-boot-crypto

Zero-Spring, zero-`org.jasypt` pure JDK 17 JCA cryptography SPI and clean-room MIT Jasypt-wire-compatible PBE codec introduced in **`6.2.0`**.

## Why This Module Exists

- **Minimal footprint:** Only compile dependency is `slf4j-api` — no Spring Framework and no `org.jasypt:jasypt` runtime dependency (`org.jasypt:1.9.3` is used strictly in `<scope>test</scope>` as a golden-vector interop oracle).
- **Library-owned SPI (`com.ulisesbocchio.jasyptspringboot.crypto`):**
  - `StringEncryptor` / `ByteEncryptor`
  - `SaltGenerator` / `IvGenerator` (`RandomSaltGenerator`, `ZeroSaltGenerator`, `FixedByteArraySaltGenerator`, `RandomIvGenerator`, `NoIvGenerator`, `FixedByteArrayIvGenerator`)
  - `EncryptionException`
  - `GeneratorRegistry` (resolves built-in and legacy `org.jasypt.{salt,iv}.*` generator names and loads custom classes safely with `Class.forName(..., false, cl)`)
- **Clean-room Jasypt-wire-compatible PBE codec:** `JasyptCompatiblePBEConfig`, `JasyptCompatiblePBEByteEncryptor`, and `JasyptCompatiblePBEStringEncryptor` provide lock-free thread-safe JCA PBE encryption/decryption that is byte-for-byte compatible with Jasypt 1.9.x ciphertexts (AES/DES/3DES/RC4, Unicode NFC normalization, whitespace-tolerant Base64 decoding, uppercase hexadecimal encoding, and JCA `Provider` routing).

## Usage

`jasypt-spring-boot-crypto` is pulled in transitively by `jasypt-spring-boot` and `jasypt-spring-boot-starter`, or can be used standalone in non-Spring Java 17+ projects:

```xml
<dependency>
    <groupId>com.github.ulisesbocchio</groupId>
    <artifactId>jasypt-spring-boot-crypto</artifactId>
    <version>6.2.0</version>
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

See [Custom `StringEncryptor` Bean](../docs/customization.md#using-the-zero-spring-crypto-spi-recommended-in-62) and the [7.0.0 Migration Guide](../docs/migration.md#preparing-for-700-starting-in-620) for Spring Boot usage.
