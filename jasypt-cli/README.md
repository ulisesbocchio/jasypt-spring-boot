# `jasypt-cli`

Standalone command-line tool for encrypting, decrypting, rotating, inspecting, generating keys, and upgrading `jasypt-spring-boot` secrets in CI/CD pipelines, ops scripts, and local development — backed by the exact same encryption engine as the Spring Boot runtime.

> **Choosing a mode or wondering what `--suite` does?** See the **[Encryption Primer & Mode Reference](../jasypt-spring-boot-crypto/ENCRYPTION-PRIMER.md)** for **symmetric vs. asymmetric** modes, the **`7.x` default** (symmetric `AES-256-GCM` password mode), and all 6 `JSB\x03` `--suite` profiles (`xaes-256-gcm`, `argon2id-xaes-256-gcm`, `pbkdf2-xaes-256-gcm`, `ml-kem-1024`, `x25519-ml-kem-768`, `p384-ml-kem-1024`).

## Quick Install

```bash
# Homebrew (macOS & Linux)
brew install ulisesbocchio/tap/jasypt

# Or auditable installer script with SHA-256 verification
curl -fsSLO https://github.com/ulisesbocchio/jasypt-spring-boot/releases/download/jasypt-spring-boot-parent-7.2.1/install.sh
bash install.sh --version 7.2.1
```

See [Install the `jasypt` CLI](../docs/how-to/install-cli.md) for direct GitHub Releases / Maven Central checksum verification and JBang usage.

## Quick Examples

```bash
# Check version & help
jasypt --version
jasypt --help

# Symmetric — AES-256-GCM with a password (default in 7.0+, no extra flags needed)
JASYPT_ENCRYPTOR_PASSWORD="my-password" jasypt encrypt-value \
  --password-env JASYPT_ENCRYPTOR_PASSWORD --value "my-secret"

# Symmetric — JSB3 XAES-256-GCM (192-bit nonce, 256-bit key, key-id rotation ready)
jasypt keygen --suite xaes-256-gcm --out xaes.key
jasypt encrypt-value --suite xaes-256-gcm --key-id prod-2026 \
  --gcm-secret-key-location file:xaes.key --value "my-secret"

# Symmetric — JSB3 Argon2id + XAES-256-GCM (memory-hard password KDF, pure JDK 17)
JASYPT_ENCRYPTOR_PASSWORD="my-password" jasypt encrypt-value \
  --suite argon2id-xaes-256-gcm \
  --password-env JASYPT_ENCRYPTOR_PASSWORD --value "my-secret"

# Symmetric — Classical AES-256-GCM with a 256-bit key file
jasypt encrypt-value --gcm-secret-key-location file:secret_key.b64 --value "my-secret"

# Asymmetric — Classical RSA (PEM public key — OAEP-SHA256 + authenticated hybrid v2 by default in 7.0+)
jasypt encrypt-value \
  --public-key-location file:public_key.pem --public-key-format PEM \
  --value "my-secret"

# Asymmetric — Post-Quantum / PQ-T Hybrid KEM (native on Java 24/25+; Java 17/21 requires an ML-KEM provider
# such as Bouncy Castle >= 1.79 loaded via PropertiesLauncher — see docs/how-to/jsb3-keyring-argon2-and-pqc.md)
jasypt keygen --suite x25519-ml-kem-768 --public-out pq-pub.pem --private-out pq-priv.pem
jasypt encrypt-value --suite x25519-ml-kem-768 \
  --pq-public-key-location file:pq-pub.pem --value "my-secret"

# Two-tier envelope DEK (compact secrets wrapped by an asymmetric PQ KEM or symmetric KEK;
# Java 24/25+ native or Java 17/21 with an ML-KEM provider; note: wrapped-dek writers need decryption access)
jasypt wrap-dek --suite x25519-ml-kem-768 --pq-public-key-location file:pq-pub.pem

# Encrypt DEC(...) placeholders in a YAML file in place
JASYPT_ENCRYPTOR_PASSWORD="my-password" jasypt encrypt \
  --file src/main/resources/application.yml \
  --password-env JASYPT_ENCRYPTOR_PASSWORD

# Zero-key audit & CycloneDX 1.6 CBOM generation
jasypt inspect --dir src/main/resources --format cbom
```

## Documentation

- [Encryption Primer & Mode Reference](../jasypt-spring-boot-crypto/ENCRYPTION-PRIMER.md)
- [Use JSB3 Suites, Key Rings & Post-Quantum KEM](../docs/how-to/jsb3-keyring-argon2-and-pqc.md)
- [Install the `jasypt` CLI](../docs/how-to/install-cli.md)
- [Encrypt Files & Rotate Keys (`reencrypt`)](../docs/how-to/encrypt-files-and-rotate-keys.md)
- [Full CLI & Plugin Command Reference](../docs/reference/cli-and-plugin-commands.md)
