[← Documentation Index](../README.md) · [Configuration Reference](../reference/configuration-properties.md#lifecycle-wrapping--spring-cloud)

> **Applies to:** `7.2.x` ([`6.2.x` docs](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/6.x/docs/how-to/spring-cloud-and-kubernetes-refresh.md) · [`4.0.x` Boot 3](https://github.com/ulisesbocchio/jasypt-spring-boot/tree/support/4.x)) · **Since:** Bootstrap 2.0.0 · Refresh events 3.0.0 · K8s reload 6.0.0

# How to Refresh Encrypted Properties at Runtime (Spring Cloud & Kubernetes)

Rotate encrypted secrets in Spring Cloud Config, external YAML files, or Kubernetes ConfigMaps/Secrets without restarting your application.

---

## 1. Spring Cloud `/actuator/refresh` & `@RefreshScope`

Decrypted values are cached per raw ciphertext and automatically invalidated when Spring publishes:
- `RefreshScopeRefreshedEvent`
- `EnvironmentChangeEvent`
- `ServletWebServerInitializedEvent`

### Example Setup

Add `spring-boot-starter-web`, `spring-boot-starter-actuator`, and `spring-cloud-starter` alongside `jasypt-spring-boot-starter`, importing the `spring-cloud-dependencies` BOM matching your Spring Boot 4.x train (for example `2026.0.0` for Spring Boot `4.2.x`):

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>org.springframework.cloud</groupId>
            <artifactId>spring-cloud-dependencies</artifactId>
            <version>2026.0.0</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>

<dependencies>
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-web</artifactId>
    </dependency>
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-actuator</artifactId>
    </dependency>
    <dependency>
        <groupId>org.springframework.cloud</groupId>
        <artifactId>spring-cloud-starter</artifactId>
    </dependency>
</dependencies>
```

```yaml
# application.yml
spring:
  config:
    import: optional:file:./overrides.yml
management:
  endpoints:
    web:
      exposure:
        include: refresh
```

```java
@Component
@RefreshScope
public class GreetingService {
    @Value("${demo.greeting:default}")
    private String greeting;

    public String getGreeting() { return greeting; }
}
```

### Rotate a Value & Trigger Refresh

```bash
# 1. Encrypt the new value
NEW_ENC=$(jasypt encrypt-value --password-env JASYPT_ENCRYPTOR_PASSWORD --value "rotated-greeting")

# 2. Write to the external config file
echo "demo.greeting: ${NEW_ENC}" > overrides.yml

# 3. Trigger Actuator refresh
curl -X POST http://localhost:8080/actuator/refresh
```

Both `@ConfigurationProperties` and `@RefreshScope` beans immediately observe `"rotated-greeting"`.

> **Per-profile passwords work cleanly:** If a lower-priority file (like `application.yml`) has an overridden `ENC(...)` value encrypted with a different profile's password, `/actuator/refresh` still succeeds as long as the active profile overrides that key.

**Sample:** [`jasypt-spring-boot-demo-cloud-refresh`](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo-cloud-refresh)

---

## 2. Spring Cloud Kubernetes ConfigMap Reload

```yaml
spring:
  config:
    import: "kubernetes:"
  cloud:
    kubernetes:
      config:
        sources:
          - name: demo-config
      reload:
        enabled: true
        mode: polling
        strategy: refresh
```

Store `ENC(...)` values directly in your Kubernetes ConfigMap:

```yaml
apiVersion: v1
kind: ConfigMap
metadata:
  name: demo-config
data:
  demo.secret: ENC(<ciphertext>)
```

When the ConfigMap changes, Spring Cloud Kubernetes reloads the `CompositePropertySource`, `jasypt-spring-boot` clears its cache, and `@ConfigurationProperties` / `@RefreshScope` beans pick up the new decrypted value.

**Sample:** [`jasypt-spring-boot-demo-cloud-kubernetes`](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo-cloud-kubernetes)

---

## 3. Custom Cache-Invalidation Events

Register additional `ApplicationEvent` classes that should clear the decryption cache:

```yaml
jasypt:
  encryptor:
    refreshed-event-classes:
      - org.springframework.boot.context.event.ApplicationStartedEvent
```

**Samples:** [`jasypt-spring-boot-demo-cloud-config`](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo-cloud-config) · [`jasypt-spring-boot-demo-cloud-config-embedded`](https://github.com/ulisesbocchio/jasypt-spring-boot-samples/tree/master/jasypt-spring-boot-demo-cloud-config-embedded)
