# Maven DEBUG conversion logging

This fixture runs the real Maven plugin with Maven DEBUG output enabled. `verify.groovy` checks:

- `encrypt` replaces every marked file value with ciphertext, including multiple placeholders on one line.
- Conversion messages identify simple keys and line numbers, or only the line for subsequent placeholders.
- The synthetic plaintext sentinels read from the file do not appear anywhere in the build log.
- `load` exposes the expected property names without echoing their plaintext values.

This is not a guarantee that Maven hides command-line properties: its own DEBUG diagnostics can print them. The fixture
uses public synthetic credentials. Do not run it with real secret values or a personal credential environment.

From the library repository root, with the desired JDK selected, run the fixture in a minimal environment:

```sh
env -i HOME="$HOME" PATH="$PATH" JAVA_HOME="$JAVA_HOME" \
  mvn -pl jasypt-maven-plugin -am verify -Dinvoker.test=debug-log -Dinvoker.offline=true
```

The outer build prepares dependencies normally; nested Maven uses the isolated repository and cached file fallback.
