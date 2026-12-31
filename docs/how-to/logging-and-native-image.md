[← Documentation Index](../README.md) · [Configuration Reference](../reference/configuration-properties.md#lifecycle-wrapping--spring-cloud)

> **Applies to:** `7.2.x` ([`6.2.x` docs](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/6.x/docs/how-to/logging-and-native-image.md) · [`4.0.x` Boot 3](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/4.x)) · **Since:** reset-logging-system 5.0.0 · AOT RuntimeHints 4.0.0

# How to Configure Logging System Reset & GraalVM Native Image

---

## 1. Logging System Reset (`reset-logging-system`)

Spring Boot initializes logging before `jasypt-spring-boot` wraps property sources. By default (`reset-logging-system: true`), `jasypt-spring-boot` resets and re-initializes Spring Boot's `LoggingSystem` afterward so encrypted properties in logging config get decrypted, while preserving `java.util.logging` bridges (`SLF4JBridgeHandler`, e.g. for Liquibase).

If your logging config contains **no** encrypted properties and you register custom appenders or filters in an `ApplicationContextInitializer`, disable the reset so those early customizations stay attached:

```yaml
jasypt:
  encryptor:
    reset-logging-system: false
```

**Sample:** [`jasypt-spring-boot-demo-logging`](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo-logging)

---

## 2. GraalVM Native Image & AOT Hints

- **Built-in AOT reflection hints:** `JasyptRuntimeHints` automatically registers reflection hints for all built-in salt/IV generators (`com.ulisesbocchio.jasyptspringboot.crypto.*`, `SecureRandom*`, and legacy `org.jasypt.*` names).
- **Native-image-safe randomness:** Built-in generators and `AsymmetricCryptography` use lazily initialized `new SecureRandom()` (never `SHA1PRNG`), avoiding build-time `SecureRandom` seeding errors in GraalVM Native Image.
- **Custom classes:** If you configure a custom generator class or JCA provider class by name, register a Spring AOT `RuntimeHintsRegistrar` for that class.

---

## 3. Custom JCA Security Providers (Bouncy Castle, FIPS, PKCS#11 HSM)

PBE, AES-256-GCM, and Asymmetric RSA modes all honor `provider-name` and `provider-class-name`:

```yaml
jasypt:
  encryptor:
    provider-name: BC
    provider-class-name: org.bouncycastle.jce.provider.BouncyCastleProvider
```

In asymmetric hybrid mode, if an HSM provider refuses direct `ENCRYPT_MODE`/`DECRYPT_MODE` on the DEK, `jasypt-spring-boot` automatically falls back to JCA `WRAP_MODE`/`UNWRAP_MODE`.
