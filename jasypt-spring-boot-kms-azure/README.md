# `jasypt-spring-boot-kms-azure`

Optional Azure Key Vault Keys envelope encryption starter for [`jasypt-spring-boot`](../README.md) (`7.3.0+`).

Wraps freshly generated 256-bit Data Encryption Keys (DEKs) via Azure Key Vault `CryptographyClient` and encrypts property values locally with pure-JDK C2SP `XAES-256-GCM` inside the unified `JSB\x03` (`0x20`) authenticated envelope — keeping core `jasypt-spring-boot` modules free of Azure SDK dependencies.

---

## When to Use This Module

- You run Spring Boot on **AKS, Azure Container Apps, App Service, or Azure VMs** and want Azure Managed Identity / Workload Identity to authorize secret decryption instead of storing a master password or raw AES key in environment variables or Kubernetes `Secret`s.
- You want Azure Monitor audit logs, HSM-backed Key Vault keys, and seamless key rotation under a versionless key URL.
- **When NOT to use:** Offline/air-gapped apps (use `JSB\x03` `xaes-256-gcm` / `ML-KEM`), or Stage 2 `jasypt.encryptor.early=true` `ConfigData` bootstrap (KMS starters create Spring `@Bean`s inside the `ApplicationContext`, which runs after `ConfigData` loading).

---

## Dependency

Keep `jasypt-spring-boot-starter` and add this optional module:

```xml
<!-- Available starting in jasypt-spring-boot 7.3.0 -->
<dependency>
    <groupId>com.github.ulisesbocchio</groupId>
    <artifactId>jasypt-spring-boot-kms-azure</artifactId>
    <version>${jasypt-spring-boot.version}</version>
</dependency>
```

---

## How Authentication Works

`AzureKmsAutoConfiguration` builds a `DefaultAzureCredential` automatically (when neither `CryptographyClient` nor `TokenCredential` is already defined), which walks Azure's standard credential chain:

1. Environment variables (`AZURE_CLIENT_ID`, `AZURE_TENANT_ID`, `AZURE_CLIENT_SECRET` or `AZURE_CLIENT_CERTIFICATE_PATH`)
2. AKS Workload Identity (`AZURE_FEDERATED_TOKEN_FILE`)
3. Azure Managed Identity (VM, App Service, Container Apps, AKS)
4. Local developer credentials (`az login` / Azure Developer CLI / IntelliJ / VS Code)

**Minimum Azure RBAC Permissions:**
- **Application runtime identity:** `Key Vault Crypto User` RBAC role (or access policy `unwrapKey`)
- **CI / developer encrypting secrets:** `Key Vault Crypto User` RBAC role (or access policy `wrapKey`)

---

## Is Any Extra Spring Wiring Needed?

**No.** Setting `jasypt.encryptor.kms.azure.key-identifier` activates `AzureKmsAutoConfiguration` automatically (via `AutoConfiguration.imports`) and registers:

| Auto-Configured Bean | Guard | Purpose |
|---|---|---|
| `TokenCredential` (`DefaultAzureCredential`) | `@ConditionalOnMissingBean({CryptographyClient.class, TokenCredential.class})` | Azure authentication credential |
| `CryptographyClient` | `@ConditionalOnMissingBean(CryptographyClient.class)` | Primary Azure Key Vault client targeting `key-identifier` |
| `KmsKeyWrapper` (`AzureKmsKeyWrapper`) | `@ConditionalOnMissingBean(KmsKeyWrapper.class)` | Calls `wrapKey`/`unwrapKey` and handles versioned key rotation with same-vault validation |
| `jasyptStringEncryptor` (`KmsEnvelopeEncryptor` or `WrappedDekStringEncryptor`) | `@ConditionalOnMissingBean(name = "jasyptStringEncryptor")` | Encrypts/decrypts `ENC(...)` values automatically for `@Value`, `@ConfigurationProperties`, and `Environment` |

- If `jasypt.encryptor.kms.azure.key-identifier` is **not** set, the entire auto-configuration backs off cleanly.
- **Versioned key rotation:** Configure a **versionless** `key-identifier` (`https://my-vault.vault.azure.net/keys/app-key`). On wrap, the exact key version URL returned by Key Vault is stored in the authenticated `JSB\x03` header; on unwrap after rotation, `AzureKmsKeyWrapper` validates the same vault origin and key name (blocking cross-vault redirects) and uses a bounded LRU cache of version-pinned `CryptographyClient`s built from your `TokenCredential`.
- **Custom wiring escape hatches:** Supply a custom `@Bean TokenCredential` (reused for both primary and rotated version clients), or a custom `@Bean CryptographyClient`. Registering a custom `CryptographyClient` suppresses the auto-configured `TokenCredential`, so if you also need versioned key rotation under a versionless `key-identifier`, register a matching `@Bean AzureVersionedClientResolver` (or `@Bean TokenCredential` if default HTTP/proxy settings suffice — custom HTTP pipelines or proxies on your `CryptographyClient` are not carried over by `TokenCredential` alone).

---

## Configuration

```yaml
jasypt:
  encryptor:
    kms:
      azure:
        key-identifier: https://my-vault.vault.azure.net/keys/app-key   # required (versionless for rotation, or pinned /<version>)
        wrap-algorithm: RSA-OAEP-256                                    # default: RSA-OAEP-256
        key-alias-id: azure-prod-2026                                   # optional kid stamped in JSB3 header for CBOM/auditing
        cache-ttl: 5m                                                   # unwrapped DEK cache TTL (0s disables)
        cache-max-entries: 64                                           # bounded LRU size (0 disables)
    # Optional two-tier mode: unwrap ONE shared DEK at startup instead of calling Key Vault per property:
    # wrapped-dek: ENC(...)
```

- Automatically composes with two-tier `jasypt.encryptor.wrapped-dek` when configured.

See the full walkthrough (encryption workflow, two-tier `wrapped-dek`, CBOM inspection, and local testing): [Cloud KMS & Vault Transit Envelopes](../docs/how-to/cloud-kms-and-vault-envelopes.md).
