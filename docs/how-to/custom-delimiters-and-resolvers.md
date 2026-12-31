[← Documentation Index](../README.md) · [Configuration Reference](../reference/configuration-properties.md#custom-beans-detection--filtering)

> **Applies to:** `7.0.x` ([`6.2.x` docs](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/6.x/docs/how-to/custom-delimiters-and-resolvers.md) · [`4.0.x` Boot 3](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/4.x)) · **Since:** Delimiters 1.16 · Detector/Resolver 2.0.0 · decrypt-embedded 6.1.4

# How to Customize Delimiters, Embedded YAML Fragments, Detector & Resolver

Change how `jasypt-spring-boot` detects `ENC(...)` values, decrypt secrets embedded inside multi-line YAML/connection strings, or take full control over resolution.

---

## 1. Custom Prefix & Suffix (e.g. `ENC@[...]`)

### Configure Spring Boot

```yaml
jasypt:
  encryptor:
    property:
      prefix: "ENC@["
      suffix: "]"

secret:
  property: ENC@[<ciphertext>]
```

### Encrypt with Matching Delimiters in the CLI

```bash
export JASYPT_ENCRYPTOR_PASSWORD="my-password"
jasypt encrypt-value \
  --password-env JASYPT_ENCRYPTOR_PASSWORD \
  --encrypt-prefix "ENC@[" --encrypt-suffix "]" \
  --value "my-secret"
# ENC@[...]
```

**Sample:** [`jasypt-spring-boot-demo-custom-prefix-suffix`](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo-custom-prefix-suffix)

---

## 2. Decrypt Embedded `ENC(...)` Fragments Inside Multi-Line Values (Redisson, URLs, JSON)

By default, only properties whose **entire** trimmed value is `ENC(...)` are decrypted. Set `decrypt-embedded: true` to decrypt one or more `ENC(...)` tokens inside larger single-line or multi-line strings:

```yaml
jasypt:
  encryptor:
    property:
      decrypt-embedded: true

spring:
  redis:
    redisson:
      config: |
        singleServerConfig:
          address: redis://localhost:6379
          password: ENC(<ciphertext>)
```

Key behaviors:
- Whole-value `ENC(...)` properties continue to work unchanged.
- Requires the default delimiter-based detector with non-empty `prefix` and `suffix`.
- Unterminated fragments, empty `ENC()`, or decryption failures throw `DecryptionException`.
- Complete `${...}` tokens inside decrypted secrets are automatically escaped against second-order placeholder injection and transparently unescaped back to the literal secret by Spring.

**Sample:** [`jasypt-spring-boot-demo-redisson`](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo-redisson)

---

## 3. Custom `EncryptablePropertyDetector` Bean

Register a bean named `encryptablePropertyDetector` (configurable via `jasypt.encryptor.property.detector-bean`) for custom detection rules (such as a prefix with no suffix):

```java
@Bean("encryptablePropertyDetector")
public EncryptablePropertyDetector encryptablePropertyDetector() {
    return new EncryptablePropertyDetector() {
        @Override
        public boolean isEncrypted(String value) {
            return value != null && value.startsWith("ENC@");
        }

        @Override
        public String unwrapEncryptedValue(String value) {
            return value.substring("ENC@".length());
        }
    };
}
```

**Sample:** [`jasypt-spring-boot-demo-custom-detector`](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo-custom-detector)

---

## 4. Custom `EncryptablePropertyResolver` Bean

Register a bean named `encryptablePropertyResolver` (configurable via `jasypt.encryptor.property.resolver-bean`) to control both detection and decryption:

```java
@Bean("encryptablePropertyResolver")
public EncryptablePropertyResolver encryptablePropertyResolver(
        @Qualifier("lazyJasyptStringEncryptor") org.jasypt.encryption.StringEncryptor encryptor) {
    return value -> {
        if (value != null && value.startsWith("{cipher}")) {
            return encryptor.decrypt(value.substring("{cipher}".length()));
        }
        return value;
    };
}
```

> `EncryptablePropertyFilter` still runs before your resolver is invoked — excluded properties are never passed to it.

**Samples:** [`jasypt-spring-boot-demo-custom-resolver-bean`](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo-custom-resolver-bean) · [`jasypt-spring-boot-demo-custom-resolver`](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo-custom-resolver)
