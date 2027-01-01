# `jasypt-spring-boot-vault-transit`

Zero-extra-dependency HashiCorp Vault Transit envelope encryption starter for [`jasypt-spring-boot`](../README.md) (`7.3.0+`).

Wraps freshly generated 256-bit Data Encryption Keys (DEKs) through Vault's Transit secrets engine (`/v1/{mount}/encrypt/{keyName}` and `/v1/{mount}/decrypt/{keyName}`) using pure JDK 17 `java.net.http.HttpClient` and encrypts property values with C2SP `XAES-256-GCM` inside the unified `JSB\x03` (`0x20`) authenticated envelope.

## Dependency

```xml
<!-- Available starting in jasypt-spring-boot 7.3.0 -->
<dependency>
    <groupId>com.github.ulisesbocchio</groupId>
    <artifactId>jasypt-spring-boot-vault-transit</artifactId>
    <version>${jasypt-spring-boot.version}</version>
</dependency>
```

## Configuration

```yaml
jasypt:
  encryptor:
    kms:
      vault:
        uri: https://vault.example.com:8200
        token-file: /vault/secrets/token   # or VAULT_TOKEN env var
        namespace: payments
        mount: transit
        key-name: app-secrets
        key-alias-id: vault-prod-2026
        cache-ttl: 5m
        cache-max-entries: 64
```

- Enforces `https://` for all non-loopback Vault URIs unless `allow-insecure-http: true` is explicitly set.
- Validates `mount` and `key-name` against path traversal and redacts `token` in `toString()`.
- Provide a custom `VaultTransitClient` bean to integrate custom auth (AppRole, Kubernetes auth, or Spring Vault).
- Automatically composes with two-tier `jasypt.encryptor.wrapped-dek` when configured.

See the full guide: [Cloud KMS & Vault Transit Envelopes](../docs/how-to/cloud-kms-and-vault-envelopes.md).
