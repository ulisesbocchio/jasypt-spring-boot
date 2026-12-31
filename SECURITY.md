# Security Policy

## Supported Versions

| Version | Spring Boot | Supported |
|---|---|---|
| **`7.2.x`** *(current)* | Spring Boot `4.0+` | :white_check_mark: Active (new features & security fixes) |
| **`6.2.x`** | Spring Boot `4.0+` | :white_check_mark: Security & critical bug backports (`support/6.x`) |
| **`4.0.x`** | Spring Boot `3.5.x` | :white_check_mark: Security & critical bug backports (`support/4.x`) |
| `5.0.x` | Spring Boot `4.0+` | :x: Superseded — upgrade to the current `7.x` line or `6.2.x` |
| `<= 3.0.x` | Spring Boot `<= 2.x` | :x: End of life |

## Reporting a Vulnerability

Please **do not** open public GitHub issues, discussions, or pull requests for suspected security vulnerabilities.

To report a vulnerability, please use [GitHub Private Vulnerability Reporting](https://github.com/ulisesbocchio/jasypt-spring-boot/security/advisories/new) (accessible via the repository's **Security** tab → **Advisories** → **Report a vulnerability**).

### What to Include in a Report

To help us triage and resolve the issue efficiently, please include:

- **Affected Version(s) and Module(s):** The exact release version(s) (e.g., `7.2.0`, `6.2.1`) and affected module(s) (e.g., `jasypt-spring-boot-starter`, `jasypt-spring-boot-crypto`, `jasypt-cli`).
- **Reproduction Steps or PoC:** A minimal reproducible example, configuration snippet, or step-by-step instructions demonstrating the vulnerability.
- **Impact & Threat Model Assumptions:** What an attacker could achieve (e.g., ciphertext recovery, integrity bypass, denial of service) and prerequisites required to exploit it.
- **Suggested Fix:** Any proposed patch, mitigation, or design suggestion if available.

### Response & Disclosure Expectations

- **Triage Acknowledgement:** Best-effort triage acknowledgement within a few business days.
- **Coordinated Disclosure:** We work collaboratively with reporters to verify, patch, and release fixes before public disclosure.
- **CVE Assignment:** When applicable, CVE identifiers and coordinated security advisories will be published via GitHub Security Advisories.

## Security Architecture & Hardening Guides

For comprehensive security architecture details and cryptographic hardening guidance, consult:

- [Audit Ciphertexts, CycloneDX CBOM & Runtime Hygiene](docs/how-to/audit-and-cbom-inspection.md) — Cryptographic Bill of Materials (CBOM) generation and zero-key audit inspection.
- [JSB3 Agile Suites, Argon2id, Live Key Rings & Post-Quantum ML-KEM](docs/how-to/jsb3-keyring-argon2-and-pqc.md) — Hardening with `JSB\x03` keyrings, Argon2id KDF, and Post-Quantum Cryptography (ML-KEM / PQ-T hybrid).
- [Architecture & Security Tradeoffs](docs/explanation/architecture-and-security.md) — End-to-end encryption lifecycle, thread safety, secret hygiene, and threat models.
