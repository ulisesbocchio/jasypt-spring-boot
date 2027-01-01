# `jasypt-spring-boot-kms-gcp`

Optional Google Cloud KMS envelope encryption starter for [`jasypt-spring-boot`](../README.md) (`7.3.0+`).

Wraps freshly generated 256-bit Data Encryption Keys (DEKs) via Google Cloud KMS (`KeyManagementServiceClient`) and encrypts property values locally with pure-JDK C2SP `XAES-256-GCM` inside the unified `JSB\x03` (`0x20`) authenticated envelope — keeping core `jasypt-spring-boot` modules free of Google Cloud SDK dependencies.

---

## When to Use This Module

- You run Spring Boot on **GKE, Cloud Run, App Engine, or Compute Engine** and want Google Cloud IAM / Workload Identity Federation to authorize secret decryption instead of storing a master password or raw AES key in environment variables or Kubernetes `Secret`s.
- You want Cloud Audit Logs for every DEK unwrap, optional GCP AAD binding, and centralized key rotation/revocation in Cloud KMS.
- **When NOT to use:** Offline/air-gapped apps (use `JSB\x03` `xaes-256-gcm` / `ML-KEM`), or Stage 2 `jasypt.encryptor.early=true` `ConfigData` bootstrap (KMS starters create Spring `@Bean`s inside the `ApplicationContext`, which runs after `ConfigData` loading).

---

## Dependency

Keep `jasypt-spring-boot-starter` and add this optional module:

```xml
<!-- Available starting in jasypt-spring-boot 7.3.0 -->
<dependency>
    <groupId>com.github.ulisesbocchio</groupId>
    <artifactId>jasypt-spring-boot-kms-gcp</artifactId>
    <version>${jasypt-spring-boot.version}</version>
</dependency>
```

---

## How Authentication Works

`GcpKmsAutoConfiguration` calls `KeyManagementServiceClient.create()`, which automatically uses Google **Application Default Credentials (ADC)**:

1. `GOOGLE_APPLICATION_CREDENTIALS` environment variable pointing to a service-account or workload-identity-federation JSON file
2. Local developer credentials created with `gcloud auth application-default login` (`~/.config/gcloud/application_default_credentials.json`)
3. GKE Workload Identity Federation, Cloud Run, App Engine, or GCE attached service account (via the GCP metadata server)

**Minimum IAM Roles:**
- **Application runtime service account:** `roles/cloudkms.cryptoKeyDecrypter` on the CryptoKey
- **CI / developer encrypting secrets:** `roles/cloudkms.cryptoKeyEncrypter` on the CryptoKey

---

## Is Any Extra Spring Wiring Needed?

**No.** Setting `jasypt.encryptor.kms.gcp.key-resource-name` activates `GcpKmsAutoConfiguration` automatically (via `AutoConfiguration.imports`) and registers:

| Auto-Configured Bean | Guard | Purpose |
|---|---|---|
| `KeyManagementServiceClient` (`destroyMethod = "close"`) | `@ConditionalOnMissingBean(KeyManagementServiceClient.class)` | Google Cloud KMS gRPC client using ADC |
| `KmsKeyWrapper` (`GcpKmsKeyWrapper`) | `@ConditionalOnMissingBean(KmsKeyWrapper.class)` | Calls Cloud KMS `encrypt`/`decrypt` with `key-resource-name` + optional AAD |
| `jasyptStringEncryptor` (`KmsEnvelopeEncryptor` or `WrappedDekStringEncryptor`) | `@ConditionalOnMissingBean(name = "jasyptStringEncryptor")` | Encrypts/decrypts `ENC(...)` values automatically for `@Value`, `@ConfigurationProperties`, and `Environment` |

- If `jasypt.encryptor.kms.gcp.key-resource-name` is **not** set, the entire auto-configuration backs off cleanly.
- To supply explicit credentials, custom endpoints, or mocks in tests, register your own `@Bean KeyManagementServiceClient` — the wrapper and encryptor will use it automatically. Note that overriding only `KmsKeyWrapper` does not suppress `KeyManagementServiceClient.create()`, so supply a custom/mock `KeyManagementServiceClient` bean as well when bypassing ADC.

---

## Configuration

```yaml
jasypt:
  encryptor:
    kms:
      gcp:
        key-resource-name: projects/my-project/locations/global/keyRings/app-ring/cryptoKeys/app-key   # required
        additional-authenticated-data: payments-prod   # optional UTF-8 AAD verified by GCP KMS on decrypt
        key-alias-id: gcp-prod-2026                    # optional kid stamped in JSB3 header for CBOM/auditing
        cache-ttl: 5m                                  # unwrapped DEK cache TTL (0s disables)
        cache-max-entries: 64                          # bounded LRU size (0 disables)
    # Optional two-tier mode: unwrap ONE shared DEK at startup instead of calling KMS per property:
    # wrapped-dek: ENC(...)
```

- Automatically composes with two-tier `jasypt.encryptor.wrapped-dek` when configured.

See the full walkthrough (encryption workflow, two-tier `wrapped-dek`, CBOM inspection, and local testing): [Cloud KMS & Vault Transit Envelopes](../docs/how-to/cloud-kms-and-vault-envelopes.md).
