# `jasypt-spring-boot-kms-azure`

Optional Azure Key Vault Keys envelope encryption starter for [`jasypt-spring-boot`](../README.md) (`7.3.0+`).

Wraps freshly generated 256-bit Data Encryption Keys (DEKs) via Azure Key Vault `CryptographyClient` and encrypts property values with pure-JDK C2SP `XAES-256-GCM` inside the unified `JSB\x03` (`0x20`) authenticated envelope — keeping core `jasypt-spring-boot` modules free of Azure SDK dependencies.

## Dependency

```xml
<!-- Available starting in jasypt-spring-boot 7.3.0 -->
<dependency>
    <groupId>com.github.ulisesbocchio</groupId>
    <artifactId>jasypt-spring-boot-kms-azure</artifactId>
    <version>${jasypt-spring-boot.version}</version>
</dependency>
```

## Configuration

```yaml
jasypt:
  encryptor:
    kms:
      azure:
        key-identifier: https://my-vault.vault.azure.net/keys/app-key/0123456789abcdef
        wrap-algorithm: RSA-OAEP-256
        key-alias-id: azure-prod-2026
        cache-ttl: 5m
        cache-max-entries: 64
```

- Authenticates using `DefaultAzureCredential` (Managed Identity / Workload Identity / Azure CLI) by default; override by registering a custom `CryptographyClient` bean.
- Automatically composes with two-tier `jasypt.encryptor.wrapped-dek` when configured.

See the full guide: [Cloud KMS & Vault Transit Envelopes](../docs/how-to/cloud-kms-and-vault-envelopes.md).
