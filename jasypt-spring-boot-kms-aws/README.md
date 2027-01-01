# `jasypt-spring-boot-kms-aws`

Optional AWS KMS envelope encryption starter for [`jasypt-spring-boot`](../README.md) (`7.3.0+`).

Wraps freshly generated 256-bit Data Encryption Keys (DEKs) via AWS KMS SDK v2 (`KmsClient`) and encrypts property values with pure-JDK C2SP `XAES-256-GCM` inside the unified `JSB\x03` (`0x20`) authenticated envelope — keeping core `jasypt-spring-boot` modules free of AWS SDK dependencies.

## Dependency

```xml
<!-- Available starting in jasypt-spring-boot 7.3.0 -->
<dependency>
    <groupId>com.github.ulisesbocchio</groupId>
    <artifactId>jasypt-spring-boot-kms-aws</artifactId>
    <version>${jasypt-spring-boot.version}</version>
</dependency>
```

## Configuration

```yaml
jasypt:
  encryptor:
    kms:
      aws:
        key-id: arn:aws:kms:us-east-1:123456789012:key/your-key-id
        region: us-east-1
        key-alias-id: aws-prod-2026
        encryption-context:
          app: payments
          env: prod
        cache-ttl: 5m
        cache-max-entries: 64
```

- Pins `keyId` on both `Encrypt` and `Decrypt` requests (preventing cross-key ciphertext substitution).
- Automatically composes with two-tier `jasypt.encryptor.wrapped-dek` when configured.
- Provide a custom `KmsClient` bean to customize credentials, HTTP client, or FIPS endpoints.

See the full guide: [Cloud KMS & Vault Transit Envelopes](../docs/how-to/cloud-kms-and-vault-envelopes.md).
