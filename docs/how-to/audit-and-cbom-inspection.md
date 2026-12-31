[← Documentation Index](../README.md) · [CLI & Plugin Reference](../reference/cli-and-plugin-commands.md) · [Configuration Reference](../reference/configuration-properties.md)

> **Applies to:** `7.2.x` ([`6.2.x` docs](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/6.x/docs/README.md) · [`4.0.x` Boot 3](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/4.x)) · **Since:** `inspect` / CycloneDX CBOM / `quantum-safe-only` / Actuator sanitizer / `cache-mode` / stdin inputs `7.1.0`

# How to Audit Ciphertexts, Generate CycloneDX CBOMs & Harden Runtime Hygiene

Inspect encrypted configuration files without keys or plaintext exposure, enforce quantum-safe policies in CI and at startup, pass secrets safely over `stdin` or files, mask every `ENC(...)` property in Spring Boot Actuator, and bound heap-memory retention.

---

## 1. Zero-Key Cryptographic Audit & CycloneDX 1.6 CBOM (`jasypt inspect`)

`jasypt inspect` scans `.properties`, `.yml`, and `.yaml` files (or a single `ENC(...)` token) using only the unencrypted binary wire headers. It requires **no password or private key** and **never decrypts plaintext**, making it safe for CI gates and AI coding agents.

### Inspect a file or directory (human-readable summary)

```bash
# Scan a single file
jasypt inspect --file src/main/resources/application.yml

# Recursively scan a config directory (skips .git, target, build, node_modules)
jasypt inspect --dir src/main/resources
```

### Generate a CycloneDX 1.6 CBOM JSON (OMB M-26-15 / NIST IR 8547)

```bash
jasypt inspect --dir src/main/resources --format cbom > target/jasypt-cbom.json
```

### Enforce a CI Policy Gate (`--fail-on`, exits with code `3`)

Supported findings: `legacy`, `quantum-vulnerable`, `unauthenticated`, `weak-kdf`, `weak-key`, `invalid`, `any`.

```bash
# Fail CI if any legacy, unauthenticated, or classical-RSA quantum-vulnerable values exist
jasypt inspect --dir src/main/resources --format json --fail-on legacy,quantum-vulnerable
```

<details>
<summary><b>Maven Plugin (<code>mvn jasypt:inspect</code>)</b></summary>

```bash
mvn com.github.ulisesbocchio:jasypt-maven-plugin:7.2.0:inspect \
  -Djasypt.plugin.dir=src/main/resources \
  -Djasypt.plugin.format=cbom \
  -Djasypt.plugin.outputFile=target/jasypt-cbom.json \
  -Djasypt.plugin.failOn=legacy,quantum-vulnerable
```

</details>

<details>
<summary><b>Gradle Plugin (<code>./gradlew jasyptInspect</code>)</b></summary>

```groovy
jasypt {
    inspectDir = layout.projectDirectory.dir('src/main/resources')
    inspectFormat = 'cbom'
    inspectFailOn = 'legacy,quantum-vulnerable'
}
```

```bash
./gradlew jasyptInspect
```

</details>

---

## 2. Secret-Safe CLI & Plugin Inputs (No Secrets on `argv`)

Avoid passing passwords or plaintext secrets as command-line arguments (which leak into `ps`, shell history, CI logs, and AI tool transcripts):

```bash
# Pipe plaintext over stdin while reading the password from a 0600 file
printf '%s' 'my-db-secret' | jasypt encrypt-value \
  --password-file /run/secrets/jasypt_password \
  --value-stdin

# Pipe password over stdin while passing the ciphertext via an environment variable
cat /run/secrets/jasypt_password | \
  SECRET_ENC='ENC(...)' jasypt decrypt-value \
  --password-stdin \
  --value-env SECRET_ENC
```

> Only one `*-stdin` flag may be used per command invocation, and conflicting sources (e.g. `--password` + `--password-stdin`) are rejected immediately.

In Maven, prefer `-Djasypt.plugin.passwordEnv=JASYPT_ENCRYPTOR_PASSWORD` and `-Djasypt.plugin.valueEnv=MY_SECRET` over passing secrets literally via `-D`.

---

## 3. Runtime Hardening & Quantum-Safe Policy

```yaml
jasypt:
  encryptor:
    # Fail fast at startup if RSA, legacy PBE, dual-read fallback, or <256-bit AES keys are configured
    quantum-safe-only: true

    # Optional: enforce 256-bit raw AES-GCM keys (0 by default for backwards compatibility; auto-enforced when quantum-safe-only=true)
    gcm-min-key-bits: 256

    # Optional: generate a fresh 16-byte random salt on every password-mode AES-GCM encrypt() call
    gcm-per-encryption-salt: true

    # Optional (for RSA deployments without quantum-safe-only): reject legacy 128-bit unauthenticated v1 hybrid envelopes
    # asymmetric-reject-v1-hybrid: true
```

---

## 4. Actuator Sanitization & Bounded Plaintext Cache

- **Actuator `/actuator/env` & `/actuator/configprops` sanitization (`sanitize-actuator=true` by default):** Whenever Spring Boot Actuator is on the classpath, `jasypt-spring-boot` auto-registers `EncryptablePropertySanitizingFunction`, masking **every** property backed by an `ENC(...)` value (including non-standard names like `app.stripe.dsn`, relaxed kebab-to-camelCase bindings in `/actuator/configprops`, and transitive `${...}` placeholder aliases) as well as **all** `jasypt.encryptor.*` encryption settings and master secrets — even when `management.endpoint.env.show-values=ALWAYS` or `management.endpoint.configprops.show-values=ALWAYS`. Set `jasypt.encryptor.sanitize-actuator=false` only if you intentionally manage sanitization yourself.
- **Heap-retention control (`cache-mode` & `cache-ttl`):**

```yaml
jasypt:
  encryptor:
    sanitize-actuator: true   # default
    cache-mode: TTL           # MEMORY (default) | TTL | NONE (zero heap retention)
    cache-ttl: 5m             # applies when cache-mode=TTL
```
