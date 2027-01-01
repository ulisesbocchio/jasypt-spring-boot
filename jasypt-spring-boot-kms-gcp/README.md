# `jasypt-spring-boot-kms-gcp`

Optional Google Cloud KMS envelope encryption starter for [`jasypt-spring-boot`](../README.md) (`7.3.0+`).

Wraps freshly generated 256-bit Data Encryption Keys (DEKs) via Google Cloud KMS (`KeyManagementServiceClient`) and encrypts property values with pure-JDK C2SP `XAES-256-GCM` inside the unified `JSB\x03` (`0x20`) authenticated envelope — keeping core `jasypt-spring-boot` modules free of Google Cloud SDK dependencies.

## Dependency

```xml
<!-- Available starting in jasypt-spring-boot 7.3.0 -->
<dependency>
    <groupId>com.github.ulisesbocchio</groupId>
    <artifactId>jasypt-spring-boot-kms-gcp</artifactId>
    <version>${jasypt-spring-boot.version}</version>
</dependency>
```

## Configuration

```yaml
jasypt:
  encryptor:
    kms:
      gcp:
        key-resource-name: projects/my-project/locations/global/keyRings/app-ring/cryptoKeys/app-key
        additional-authenticated-data: payments-prod
        key-alias-id: gcp-prod-2026
        cache-ttl: 5m
        cache-max-entries: 64
```

- Uses Application Default Credentials (Workload Identity / service account) by default; override by registering a custom `KeyManagementServiceClient` bean.
- Automatically composes with two-tier `jasypt.encryptor.wrapped-dek` when configured.

See the full guide: [Cloud KMS & Vault Transit Envelopes](../docs/how-to/cloud-kms-and-vault-envelopes.md).
