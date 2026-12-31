[← Documentation Index](../README.md) · [CLI Command Reference](../reference/cli-and-plugin-commands.md)

> **Applies to:** `7.2.x` ([`6.2.x` docs](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/6.x/docs/how-to/install-cli.md) · [`4.0.x` Boot 3](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/4.x)) · **Since:** CLI 6.1.0 · Homebrew / install.sh / Maven Central 6.2.1

# How to Install the `jasypt` CLI

The `jasypt` CLI uses the exact same encryption engine and Spring Boot configuration binding as the runtime library. It requires **Java 17+** (no GraalVM native binary needed) and is distributed through Homebrew, GitHub Releases (with SHA-256 checksums), Maven Central, and JBang.

---

## Option 1: Homebrew (macOS & Linux — Recommended)

```bash
brew install ulisesbocchio/tap/jasypt
```

Verify the installation:

```bash
jasypt --version
# jasypt 7.2.0
```

Upgrade later with `brew upgrade jasypt`, or remove with `brew uninstall jasypt`.

---

## Option 2: Installer Script with Automatic SHA-256 Verification (macOS & Linux)

`scripts/install.sh` installs non-root into XDG directories (`~/.local/share/jasypt-cli` and `~/.local/bin/jasypt`), automatically verifies the artifact's SHA-256 checksum before installing, and checks for Java 17+.

Download, inspect, and run:

```bash
curl -fsSLO https://github.com/ulisesbocchio/jasypt-spring-boot/releases/download/jasypt-spring-boot-parent-7.2.0/install.sh
less install.sh
bash install.sh --version 7.2.0
```

Ensure `~/.local/bin` is on your `PATH`:

```bash
export PATH="$HOME/.local/bin:$PATH"
jasypt --version
```

### Installer Options

```bash
# Install latest release
bash install.sh

# Install to a custom bin directory
bash install.sh --version 7.2.0 --bin-dir /usr/local/bin

# Uninstall cleanly
bash install.sh --uninstall
```

---

## Option 3: Direct Download + Manual Checksum Verification

Every release publishes `jasypt-cli-<version>-exec.jar`, a portable `jasypt-cli-<version>.tar.gz` (containing `bin/jasypt` + `lib/`), and `.sha256` checksums on **GitHub Releases**, as well as the signed artifact (`.jar`, `.sha256`, GPG `.asc`) on **Maven Central**.

### From GitHub Releases

```bash
VERSION=7.2.0
TAG="jasypt-spring-boot-parent-${VERSION}"
BASE="https://github.com/ulisesbocchio/jasypt-spring-boot/releases/download/${TAG}"

curl -fsSLO "${BASE}/jasypt-cli-${VERSION}-exec.jar"
curl -fsSLO "${BASE}/jasypt-cli-${VERSION}-exec.jar.sha256"

# Verify checksum (Linux: sha256sum -c | macOS: shasum -a 256 -c)
sha256sum -c "jasypt-cli-${VERSION}-exec.jar.sha256"

java -jar "jasypt-cli-${VERSION}-exec.jar" --version
```

### From Maven Central

```bash
VERSION=7.2.0
BASE="https://repo1.maven.org/maven2/com/github/ulisesbocchio/jasypt-cli/${VERSION}"

curl -fsSLO "${BASE}/jasypt-cli-${VERSION}-exec.jar"
curl -fsSLO "${BASE}/jasypt-cli-${VERSION}-exec.jar.sha256"

echo "$(cat "jasypt-cli-${VERSION}-exec.jar.sha256")  jasypt-cli-${VERSION}-exec.jar" | sha256sum -c -

java -jar "jasypt-cli-${VERSION}-exec.jar" --version
```

> On macOS, replace `sha256sum -c` with `shasum -a 256 -c`.

---

## Option 4: Zero-Install via JBang

Run directly from Maven Central with no manual download:

```bash
jbang com.github.ulisesbocchio:jasypt-cli:7.2.0:exec --version
```

---

## Quick Smoke Test

Verify your installed CLI with a round-trip encryption test (if you used Option 3 or 4 without installing a `jasypt` launcher on `PATH`, substitute `java -jar jasypt-cli-7.2.0-exec.jar` or `jbang com.github.ulisesbocchio:jasypt-cli:7.2.0:exec` in place of `jasypt` here and in the how-to guides):

```bash
export TEST_PASS="smoke-test"
ENC=$(jasypt encrypt-value --password-env TEST_PASS --value "hello")
echo "$ENC"
jasypt decrypt-value --password-env TEST_PASS --value "$ENC"
# hello
```

---

## Next Steps

- [Encrypt with AES-256-GCM (256-Bit Key)](encrypt-with-aes-gcm-key.md)
- [Encrypt with Asymmetric RSA](encrypt-with-asymmetric-rsa.md)
- [Encrypt Files & Rotate Keys](encrypt-files-and-rotate-keys.md)
- [Full CLI Flags Reference](../reference/cli-and-plugin-commands.md)
