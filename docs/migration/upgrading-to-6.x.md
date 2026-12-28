[← Documentation Index](../README.md) · [Preparing for 7.0.0](preparing-for-7.0.md)

# Upgrading to `6.x` (From `5.x` or `4.x`)

---

## Upgrading from `5.0.x` to `6.x`

> [!WARNING]
> Version `6.0.0` strengthened password-based key derivation defaults to address [CVE-2026-9370](https://nvd.nist.gov/vuln/detail/CVE-2026-9370). This is a breaking change for values encrypted with pre-6.0 password defaults (`1000` iterations, or pre-6.0 `gcm-secret-key-password` format). Raw AES-GCM keys and asymmetric values are unaffected.

1. Upgrade `jasypt-spring-boot-starter`, `jasypt-spring-boot`, and `jasypt-maven-plugin` (or Gradle/CLI) to `6.2.1`.
2. Re-encrypt existing files with `old-major-version=5`:

```bash
# CLI (PBE)
export JASYPT_ENCRYPTOR_PASSWORD="the password"
jasypt upgrade --old-major-version 5 --file src/main/resources/application.yml --password-env JASYPT_ENCRYPTOR_PASSWORD

# CLI (password-mode AES-GCM — unset JASYPT_ENCRYPTOR_PASSWORD if exported)
unset JASYPT_ENCRYPTOR_PASSWORD
export JASYPT_GCM_PASSWORD="the password"
jasypt upgrade --old-major-version 5 --file src/main/resources/application.yml --gcm-secret-key-password-env JASYPT_GCM_PASSWORD

# Maven (specify -Djasypt.plugin.path for YAML; defaults to application.properties)
mvn jasypt:upgrade \
  -Djasypt.plugin.path=file:src/main/resources/application.yml \
  -Djasypt.plugin.old.major-version=5 \
  -Djasypt.encryptor.password="the password"
```

### Keep Reading Existing Values Temporarily

If you cannot re-encrypt all values at once:
- **`jasypt.encryptor.password`:** Set `jasypt.encryptor.key-obtention-iterations=1000` (logs a warning; new values are also written with `1000` iterations until removed).
- **`jasypt.encryptor.gcm-secret-key-password`:** Leave your settings as-is and add `jasypt.encryptor.gcm-legacy-decryption=true` (or `SimpleGCMConfig.setLegacyDecryption(true)`). Old and new values can coexist while you rotate one source at a time.

### Important `upgrade` Details & Single-Value Migration

- **Remove `key-obtention-iterations=1000` before running `upgrade`**, otherwise values are re-encrypted with `1000` iterations again. If you used another custom iteration count and want the new default, use `reencrypt` with both the old credentials and old iteration count.
- With `gcm-secret-key-password`, `upgrade` is idempotent. With `password` (PBE), a second run fails once values use the new iteration count.
- `upgrade` expects every `ENC(...)` in the file to be a raw ciphertext (not `ENC(${PLACEHOLDER})`). For single values in environment variables or config servers, migrate with `decrypt-value` + `encrypt-value`:

```bash
export JASYPT_ENCRYPTOR_PASSWORD="the password"

# PBE single-value migration
# Default algorithm (PBEWITHHMACSHA512ANDAES_256): 210000 iterations.
# For PBEWITHHMACSHA256ANDAES_256 or another non-SHA-512 algorithm, use 600000 iterations
# and pass --algorithm <ALG> to both commands.
# Chaining with && ensures migration stops if decryption fails; encoding via base64: (stripping
# only the single CLI trailing newline) preserves trailing newlines and literal DEC(...) values:
RAW=$(jasypt decrypt-value --password-env JASYPT_ENCRYPTOR_PASSWORD --key-obtention-iterations 1000 --value "ENC(...)" && printf x) \
  && PLAIN_B64=$(printf '%s' "${RAW%$'\n'x}" | base64 | tr -d '\r\n') \
  && jasypt encrypt-value --password-env JASYPT_ENCRYPTOR_PASSWORD --key-obtention-iterations 210000 --value "DEC(base64:${PLAIN_B64})"

# Password-mode AES-GCM single-value migration (unset JASYPT_ENCRYPTOR_PASSWORD, which takes precedence)
unset JASYPT_ENCRYPTOR_PASSWORD
export JASYPT_GCM_PASSWORD="the password"
RAW=$(jasypt decrypt-value --gcm-secret-key-password-env JASYPT_GCM_PASSWORD --gcm-legacy-decryption true --value "ENC(...)" && printf x) \
  && PLAIN_B64=$(printf '%s' "${RAW%$'\n'x}" | base64 | tr -d '\r\n') \
  && jasypt encrypt-value --gcm-secret-key-password-env JASYPT_GCM_PASSWORD --key-obtention-iterations 600000 --value "DEC(base64:${PLAIN_B64})"
```

Once everything is rotated, remove `key-obtention-iterations=1000` or `gcm-legacy-decryption=true`.

---

## Upgrading from `4.x` to `5.0.0` (and `6.x`)

Artifact coordinates, annotations, property names, and encryption formats stayed the same between `4.x` and `5.0.0`. Key changes:

1. **Spring Boot 4.0+ required:** Move your application to Spring Boot 4 first ([Spring Boot 4.0 Migration Guide](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.0-Migration-Guide)). Spring Boot 3.5 applications must stay on `4.0.x`. Java 17 remains the minimum.
2. **`@DynamicPropertySource` and `DynamicPropertyRegistrar` values are not decrypted:** `DynamicValuesPropertySource` is skipped by default to preserve Spring's dynamic supplier behavior.
3. **Self-referential placeholders fail with Spring's standard error:** Circular property references propagate Spring's `PlaceholderResolutionException` cleanly instead of recursing.
4. **Maven plugin behavior:** `EncryptionService.decryptValue` throws `IllegalStateException` (wrapping the cause) on decryption failure; `jasypt.plugin.encoding` defaults to `project.build.sourceEncoding` / UTF-8 instead of `file.encoding`.
5. **Internal API tightening:** `DefaultPropertyResolver` and `DefaultLazyPropertyResolver` require non-null `Environment`; `Singleton` rejects null suppliers.
6. **New in `5.0.0` (no action needed):** `jasypt.encryptor.reset-logging-system`, Java 25 support, and automatic `SLF4JBridgeHandler` preservation.

> [!TIP]
> Jumping directly from **`4.x` to `6.2.1`**? Complete the Spring Boot 4 upgrade first, then run the `old-major-version=5` upgrade above (or opt directly into `algorithm=AES-256-GCM` using [Preparing for 7.0.0](preparing-for-7.0.md#3-opt-in-to-authenticated-password-aes-256-gcm)).
