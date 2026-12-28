# Documentation

Welcome to the `jasypt-spring-boot` documentation. Choose the guide that best fits what you are trying to do:

## 🚀 Getting Started
New to `jasypt-spring-boot`? Start here to integrate property encryption into your Spring Boot 4 application.
- [**Getting Started**](getting-started.md) — All four integration modes (Starter, `@EnableEncryptableProperties`, `@EncryptablePropertySource`, and custom `StandardEncryptableEnvironment`), passing master passwords safely, and running the sample apps.

## 🔐 Feature Guides
Detailed instructions for every encryption mode, Spring integration hook, and build tool.
- [**Encryption Modes**](encryption-modes.md) — Compare and configure **Password-Based Encryption (PBE)**, **Authenticated AES-256-GCM** (raw key, password mode, and `6.2.0` opt-in `password` + `AES-256-GCM` dual-read), and **Asymmetric RSA / Hybrid v2** encryption.
- [**Customization & Advanced Spring Integration**](customization.md) — Custom `StringEncryptor` beans (both the zero-Spring `6.2.0` SPI and legacy Jasypt interface), custom detectors/resolvers/delimiters, embedded fragment decryption (`decrypt-embedded`), property/source filtering, proxy vs wrapper mode, early wrapping, Spring Cloud runtime refresh, logging reset, and GraalVM AOT hints.
- [**Build Plugins & Standalone CLI**](tooling.md) — Encrypt, decrypt, rotate (`reencrypt`), and migrate (`upgrade`) properties with the **Maven Plugin**, **Standalone CLI**, and **Gradle Plugin**, plus Maven-only `jasypt:load` for downstream build plugins.
  - [Maven Plugin & CLI Reference](../jasypt-maven-plugin/README.md)
  - [Gradle Plugin Reference](../jasypt-gradle-plugin/README.md)
  - [Crypto SPI Module (`jasypt-spring-boot-crypto`)](../jasypt-spring-boot-crypto/README.md)

## 🔄 Upgrading & Migration
Step-by-step checklists for moving across major versions and preparing for `7.0.0`.
- [**Upgrading & Migration Guide**](migration.md) — Preparing for `7.0.0` on `6.2.0`, upgrading from `5.0.x` to `6.x` (CVE-2026-9370), and upgrading from `4.x` to `5.0.0` (Spring Boot 4).

## 📖 Reference
- [**Configuration Properties Reference**](configuration-reference.md) — Every `jasypt.encryptor.*` property, default value, and precedence rule.
- [**Sample Applications**](https://github.com/ulisesbocchio/jasypt-spring-boot-samples) — 28 working Spring Boot integration-test apps covering Spring Cloud Config, Kubernetes, Redisson, H2, Tomcat SSL, custom beans, asymmetric keys, and AES-GCM.

---

[← Back to Project README](../README.md)
