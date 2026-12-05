# Debug logging regression fixture

Follow `../../../../AGENTS.md` and `../../../../.github/copilot-jasypt-maven-plugin.md`.

- Keep the real Maven invocation with `invoker.debug=true`. A direct mocked logger call does not replace this integration coverage.
- Keep assertions on the encrypted output file as well as the absence of every synthetic plaintext sentinel in `build.log`.
- Do not remove the multiple-placeholder case or weaken value-absence assertions to make verbose logging pass.
- Use only synthetic file values and credentials. Maven's own diagnostics can expose arguments or inherited environment values independently of the plugin's messages; run locally with a minimal environment.
- Preserve first-suffix placeholder behavior and the root compatibility sweep. This fixture tests logging, not a new delimiter grammar.
