[← Documentation Index](../README.md) · [Configuration Reference](../reference/configuration-properties.md#custom-beans-detection--filtering)

> **Applies to:** `7.0.x` ([`6.2.x` docs](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/6.x/docs/how-to/custom-encryptor.md) · [`4.0.x` Boot 3](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/4.x)) · **Since:** Custom bean 1.12 · Native crypto SPI 6.2.0 · jasypt-compat bridge 7.0.0

# How to Register a Custom `StringEncryptor`

Define a Spring bean named `jasyptStringEncryptor` (or point `jasypt.encryptor.bean` at your custom bean name) and `jasypt-spring-boot` will delegate all property decryption to your encryptor.

---

## 1. Using the Native Zero-Spring Crypto SPI *(Default in `7.0+`)*

Implement `com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor` — zero `org.jasypt.*` imports or runtime dependencies required:

```java
import com.ulisesbocchio.jasyptspringboot.crypto.JasyptCompatiblePBEConfig;
import com.ulisesbocchio.jasyptspringboot.crypto.JasyptCompatiblePBEStringEncryptor;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class EncryptorConfig {

    @Bean("jasyptStringEncryptor")
    public StringEncryptor stringEncryptor() {
        JasyptCompatiblePBEConfig config = new JasyptCompatiblePBEConfig();
        config.setPassword(System.getenv("MY_MASTER_PASSWORD"));
        config.setAlgorithm("PBEWITHHMACSHA512ANDAES_256");
        config.setKeyObtentionIterations(210_000);
        return new JasyptCompatiblePBEStringEncryptor(config);
    }
}
```

---

## 2. Using a `@Component` with Constructor Injection

`@Component` beans with constructor `@Value` injection work even during early startup (for example, when an environment variable holds `ENC(...)`):

```java
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component("jasyptStringEncryptor")
public class MyEncryptor implements StringEncryptor {

    public MyEncryptor(@Value("${jasypt.encryptor.password}") String password) {
        // Initialize your encryptor (AWS KMS, Vault, HSM, AES-GCM, etc.)
    }

    @Override
    public String encrypt(String message) { /* ... */ }

    @Override
    public String decrypt(String encryptedMessage) { /* ... */ }
}
```

> **Still have a legacy `org.jasypt.encryption.StringEncryptor` bean?** Add the optional [`jasypt-spring-boot-jasypt-compat`](../../jasypt-spring-boot-jasypt-compat/README.md) module and Spring Boot will bridge it automatically. Because encryptor lookup is lazy, omitting the compat module throws `IncompatibleEncryptorBeanException` (with an actionable migration message) on the first encrypted-property read — failing startup if an encrypted property is accessed during startup, or on the first runtime lookup otherwise.

To use a different bean name, set `jasypt.encryptor.bean`:

```yaml
jasypt:
  encryptor:
    bean: myCustomEncryptor
```

---

## 3. Retrieve & Inject Your Encryptor in Application Code

The library's built-in `lazyJasyptStringEncryptor` bean is marked `@Fallback`, so injecting `StringEncryptor` by type selects **your** custom bean automatically:

```java
@Service
public class SecretService {
    private final StringEncryptor encryptor;

    public SecretService(StringEncryptor encryptor) {
        this.encryptor = encryptor; // Receives your custom bean
    }
}
```

If you specifically need the library's lazy wrapper, inject `@Qualifier("lazyJasyptStringEncryptor")`.

---

## 4. Key Early-Lifecycle Rules

- **No recursion:** Nothing your encryptor bean depends on may itself depend on an encrypted property.
- **Encrypted env vars:** If environment variables contain `ENC(...)`, inject settings into your encryptor via `@Value` or `Environment` rather than `@ConfigurationProperties` (which scans all environment variables).
- **Reading `jasypt.encryptor.*` inside a custom bean:** Call `JasyptEncryptorConfigurationProperties.bindConfigProps(environment)` (never `Binder.get(environment)` directly) so binding reads from an unwrapped copy of the property sources without recursing.

---

## Runnable Samples

- [`jasypt-spring-boot-demo-custom-encryptor-component`](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo-custom-encryptor-component)
- [`jasypt-spring-boot-demo-custom-encryptor`](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo-custom-encryptor)
- [`jasypt-spring-boot-demo-custom-encryptor-no-starter`](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo-custom-encryptor-no-starter)
