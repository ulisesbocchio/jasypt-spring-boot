[← Documentation Index](../README.md)

> **Applies to:** `7.2.x` ([`6.2.x` docs](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/6.x/docs/tutorials/first-encrypted-app.md) · [`4.0.x` Boot 3](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/4.x)) · **Since:** 3.0.4 (AES-256-GCM) · CLI Homebrew since 6.2.1

# Tutorial: Your First Encrypted Spring Boot App

In 5 minutes, you will generate a 256-bit AES-GCM key, encrypt a database password, configure a Spring Boot 4 app to decrypt it transparently, and verify everything with a test.

**Prerequisites:** Java 17+, Maven 3.9+, and `openssl`.

---

## Step 1: Install the `jasypt` CLI

On macOS or Linux with Homebrew:

```bash
brew install ulisesbocchio/tap/jasypt
jasypt --version
```

> No Homebrew? See [Install the `jasypt` CLI](../how-to/install-cli.md) for `install.sh` (with SHA-256 verification) or direct download.

---

## Step 2: Add `jasypt-spring-boot-starter`

Add the starter to your Spring Boot 4 project's `pom.xml`:

```xml
<dependency>
    <groupId>com.github.ulisesbocchio</groupId>
    <artifactId>jasypt-spring-boot-starter</artifactId>
    <version>7.2.1</version>
</dependency>
```

---

## Step 3: Generate a 256-Bit Secret Key

Create a private directory (`0700`) **outside** your Git repository and generate the key with `0600` permissions from creation (never commit keys):

```bash
mkdir -p -m 700 "$HOME/.jasypt-demo"
(umask 077 && openssl rand -base64 32 > "$HOME/.jasypt-demo/my-app-key.b64")
```

---

## Step 4: Encrypt Your Secret

Encrypt your secret value using the key you just created:

```bash
jasypt encrypt-value \
  --gcm-secret-key-location "file:$HOME/.jasypt-demo/my-app-key.b64" \
  --value "super-secret-db-password"
```

The CLI prints an `ENC(...)` token, for example:

```text
ENC(8F3kL2...base64-ciphertext...)
```

---

## Step 5: Put `ENC(...)` in `src/main/resources/application.yml`

Paste the `ENC(...)` output into your application config:

```yaml
app:
  db-password: ENC(8F3kL2...base64-ciphertext...)
```

Notice there is **no key** in `application.yml`. You pass the key location at runtime.

---

## Step 6: Read the Decrypted Property in Java

Read `app.db-password` just like any normal Spring property:

```java
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class DatabaseService {

    private final String dbPassword;

    public DatabaseService(@Value("${app.db-password}") String dbPassword) {
        this.dbPassword = dbPassword;
    }

    public String getDbPassword() {
        return dbPassword;
    }
}
```

---

## Step 7: Run and Verify

Run your application with the key location supplied via environment variable:

```bash
JASYPT_ENCRYPTOR_GCM_SECRET_KEY_LOCATION="file:$HOME/.jasypt-demo/my-app-key.b64" mvn spring-boot:run
```

Or verify it with a JUnit 5 test:

```java
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@TestPropertySource(properties = "jasypt.encryptor.gcm-secret-key-location=file:${user.home}/.jasypt-demo/my-app-key.b64")
class DatabaseServiceTest {

    @Autowired
    DatabaseService databaseService;

    @Test
    void decryptsDatabasePassword() {
        assertThat(databaseService.getDbPassword()).isEqualTo("super-secret-db-password");
    }
}
```

---

## What Next?

- Prefer a passphrase instead of a key file? → [Encrypt with AES-256-GCM (Password)](../how-to/encrypt-with-aes-gcm-password.md)
- Want developers to encrypt with a public key without access to the decryption key? → [Encrypt with Asymmetric RSA](../how-to/encrypt-with-asymmetric-rsa.md)
- Want to encrypt an entire file in place or rotate keys? → [Encrypt Files & Rotate Keys](../how-to/encrypt-files-and-rotate-keys.md)
