# `jasypt-spring-boot-kms-aws`

Optional AWS KMS envelope encryption starter for [`jasypt-spring-boot`](../README.md) (`7.3.0+`).

Wraps freshly generated 256-bit Data Encryption Keys (DEKs) via AWS KMS SDK v2 (`KmsClient`) and encrypts property values locally with pure-JDK C2SP `XAES-256-GCM` inside the unified `JSB\x03` (`0x20`) authenticated envelope — keeping core `jasypt-spring-boot` modules free of AWS SDK dependencies.

---

## When to Use This Module

- You run Spring Boot on **EKS, ECS, EC2, or Lambda** and want AWS IAM (IRSA / Pod Identity / task role) to authorize secret decryption instead of storing a master password or raw AES key in environment variables or Kubernetes `Secret`s.
- You want CloudTrail audit logs for every DEK unwrap, AWS KMS key policies/encryption context enforcement, and centralized key revocation (new unwraps fail immediately; cached DEKs remain usable until `cache-ttl` expiry, `cache-mode=MEMORY` property caches clear on refresh/restart, and `wrapped-dek` retains its shared DEK in the singleton encryptor until application restart or encryptor bean replacement).
- **When NOT to use:** Offline/air-gapped apps (use `JSB\x03` `xaes-256-gcm` / `ML-KEM`), or Stage 2 `jasypt.encryptor.early=true` `ConfigData` bootstrap (KMS starters create Spring `@Bean`s inside the `ApplicationContext`, which runs after `ConfigData` loading).

---

## Dependency

Keep `jasypt-spring-boot-starter` and add this optional module:

```xml
<!-- Available starting in jasypt-spring-boot 7.3.0 -->
<dependency>
    <groupId>com.github.ulisesbocchio</groupId>
    <artifactId>jasypt-spring-boot-kms-aws</artifactId>
    <version>${jasypt-spring-boot.version}</version>
</dependency>
```

---

## How Authentication Works

`AwsKmsAutoConfiguration` constructs `KmsClient.builder().build()`, which automatically uses AWS SDK v2's **`DefaultCredentialsProvider` chain**:

1. System properties (`aws.accessKeyId` / `aws.secretAccessKey`) or environment variables (`AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`, `AWS_SESSION_TOKEN`)
2. EKS IRSA (`AWS_WEB_IDENTITY_TOKEN_FILE` + `AWS_ROLE_ARN` — add optional `software.amazon.awssdk:sts` to your app, since this starter includes only `software.amazon.awssdk:kms`) or EKS Pod Identity (`AWS_CONTAINER_CREDENTIALS_FULL_URI`)
3. Shared credentials / AWS SSO profile (`~/.aws/credentials`, `AWS_PROFILE` — SSO profiles require adding `software.amazon.awssdk:sso` and `software.amazon.awssdk:ssooidc`)
4. ECS Task IAM Role or EC2 Instance Metadata Service (IMDSv2)

**Minimum IAM Permissions:**
- **Application runtime role:** `kms:Decrypt` on your key ARN
- **CI / developer encrypting secrets:** `kms:Encrypt` on your key ARN

---

## Is Any Extra Spring Wiring Needed?

**No.** Setting `jasypt.encryptor.kms.aws.key-id` activates `AwsKmsAutoConfiguration` automatically (via `AutoConfiguration.imports`) and registers:

| Auto-Configured Bean | Guard | Purpose |
|---|---|---|
| `KmsClient` (`destroyMethod = "close"`) | `@ConditionalOnMissingBean(KmsClient.class)` | AWS SDK v2 KMS client (honors `region` and `endpoint-override`) |
| `KmsKeyWrapper` (`AwsKmsKeyWrapper`) | `@ConditionalOnMissingBean(KmsKeyWrapper.class)` | Calls AWS KMS `Encrypt`/`Decrypt` with pinned `keyId` + `encryption-context` |
| `jasyptStringEncryptor` (`KmsEnvelopeEncryptor` or `WrappedDekStringEncryptor`) | `@ConditionalOnMissingBean(name = "jasyptStringEncryptor")` | Encrypts/decrypts `ENC(...)` values automatically for `@Value`, `@ConfigurationProperties`, and `Environment` |

- If `jasypt.encryptor.kms.aws.key-id` is **not** set, the entire auto-configuration backs off cleanly.
- To customize credentials, HTTP client, retries, or FIPS endpoints, register your own `@Bean KmsClient` — the wrapper and encryptor will use it automatically.

---

## Configuration

```yaml
jasypt:
  encryptor:
    kms:
      aws:
        key-id: arn:aws:kms:us-east-1:123456789012:key/your-key-id   # required (key ID, ARN, or alias/...)
        region: us-east-1                                             # optional; uses AWS default region chain if omitted
        endpoint-override: ""                                         # optional; e.g. http://localhost:4566 for LocalStack / VPC endpoint
        key-alias-id: aws-prod-2026                                   # optional kid stamped in JSB3 header for CBOM/auditing
        encryption-context:                                           # optional AAD bound to every KMS Encrypt/Decrypt call
          app: payments
          env: prod
        cache-ttl: 5m                                                 # unwrapped DEK cache TTL (0s disables)
        cache-max-entries: 64                                         # bounded LRU size (0 disables)
    # Optional two-tier mode: unwrap ONE shared DEK at startup instead of calling KMS per property:
    # wrapped-dek: ENC(...)
```

- Pins `keyId` on both `Encrypt` and `Decrypt` requests (preventing cross-key ciphertext substitution).
- Automatically composes with two-tier `jasypt.encryptor.wrapped-dek` when configured.

See the full walkthrough (encryption workflow, two-tier `wrapped-dek`, CBOM inspection, and local testing): [Cloud KMS & Vault Transit Envelopes](../docs/how-to/cloud-kms-and-vault-envelopes.md).
