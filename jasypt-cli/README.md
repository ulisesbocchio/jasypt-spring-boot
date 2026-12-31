# `jasypt-cli`

Standalone command-line tool for encrypting, decrypting, rotating, and upgrading `jasypt-spring-boot` secrets in CI/CD pipelines, ops scripts, and local development — backed by the exact same encryption engine as the Spring Boot runtime.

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

# AES-256-GCM with a 256-bit key file
jasypt encrypt-value --gcm-secret-key-location file:secret_key.b64 --value "my-secret"

# AES-256-GCM with a password (default in 7.0+)
JASYPT_ENCRYPTOR_PASSWORD="my-password" jasypt encrypt-value \
  --password-env JASYPT_ENCRYPTOR_PASSWORD --value "my-secret"

# Asymmetric RSA (PEM public key — OAEP-SHA256 + authenticated hybrid v2 by default in 7.0+)
jasypt encrypt-value \
  --public-key-location file:public_key.pem --public-key-format PEM \
  --value "my-secret"

# Encrypt DEC(...) placeholders in a YAML file in place
JASYPT_ENCRYPTOR_PASSWORD="my-password" jasypt encrypt \
  --file src/main/resources/application.yml \
  --password-env JASYPT_ENCRYPTOR_PASSWORD
```

## Documentation

- [Install the `jasypt` CLI](../docs/how-to/install-cli.md)
- [Encrypt Files & Rotate Keys (`reencrypt`)](../docs/how-to/encrypt-files-and-rotate-keys.md)
- [Full CLI & Plugin Command Reference](../docs/reference/cli-and-plugin-commands.md)
