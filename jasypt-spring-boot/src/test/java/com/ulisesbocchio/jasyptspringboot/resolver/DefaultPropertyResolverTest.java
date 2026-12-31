package com.ulisesbocchio.jasyptspringboot.resolver;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyDetector;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyFilter;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyResolver;
import com.ulisesbocchio.jasyptspringboot.caching.CachingResolver;
import com.ulisesbocchio.jasyptspringboot.detector.DefaultLazyPropertyDetector;
import com.ulisesbocchio.jasyptspringboot.detector.DefaultPropertyDetector;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMConfig;
import com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMStringEncryptor;
import com.ulisesbocchio.jasyptspringboot.exception.DecryptionException;
import com.ulisesbocchio.jasyptspringboot.wrapper.EncryptableMapPropertySourceWrapper;
import org.jasypt.encryption.StringEncryptor;
import org.jasypt.exceptions.EncryptionOperationNotPossibleException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.mock.env.MockEnvironment;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DefaultPropertyResolverTest {

    private static final StringEncryptor ENCRYPTOR = new StringEncryptor() {
        @Override
        public String encrypt(String message) {
            return "enc:" + message;
        }

        @Override
        public String decrypt(String encryptedMessage) {
            if (!encryptedMessage.startsWith("enc:")) {
                throw new EncryptionOperationNotPossibleException();
            }
            return encryptedMessage.substring("enc:".length());
        }
    };

    @Test
    void returnsNullForNullValue() {
        assertThat(resolver(new MockEnvironment()).resolvePropertyValue(null)).isNull();
    }

    @Test
    void returnsPlainValueWithoutAskingTheEnvironment() {
        Environment environment = mock(Environment.class);

        assertThat(resolver(environment).resolvePropertyValue("plain value with $ and { }")).isEqualTo("plain value with $ and { }");

        verifyNoInteractions(environment);
    }

    @Test
    void decryptsEncryptedValue() {
        assertThat(resolver(new MockEnvironment()).resolvePropertyValue("ENC(enc:secret)")).isEqualTo("secret");
    }

    @Test
    void trimsBeforeUnwrapping() {
        assertThat(resolver(new MockEnvironment()).resolvePropertyValue("  ENC(enc:secret)  ")).isEqualTo("secret");
    }

    @Test
    void leavesPlaceholderPointingToPlainValueForSpringToResolve() {
        MockEnvironment environment = new MockEnvironment().withProperty("greeting", "hello");

        assertThat(resolver(environment).resolvePropertyValue("${greeting} world")).isEqualTo("${greeting} world");
    }

    @Test
    void decryptsPlaceholderThatResolvesToAnEncryptedValue() {
        MockEnvironment environment = new MockEnvironment().withProperty("stored", "ENC(enc:secret)");

        assertThat(resolver(environment).resolvePropertyValue("${stored}")).isEqualTo("secret");
    }

    @Test
    void resolvesPlaceholdersInsideTheEncryptedBlock() {
        MockEnvironment environment = new MockEnvironment().withProperty("payload", "enc:secret");

        assertThat(resolver(environment).resolvePropertyValue("ENC(${payload})")).isEqualTo("secret");
    }

    @Test
    void wrapsDecryptionFailure() {
        assertThatThrownBy(() -> resolver(new MockEnvironment()).resolvePropertyValue("ENC(not-encrypted)"))
                .isInstanceOf(DecryptionException.class)
                .hasMessageContaining("Unable to decrypt property: ENC(not-encrypted)")
                .hasCauseInstanceOf(EncryptionOperationNotPossibleException.class);
    }

    @Test
    void nestedResolutionOnTheSameThreadReturnsTheValueUnresolved() {
        Environment environment = mock(Environment.class);
        AtomicReference<DefaultPropertyResolver> resolver = new AtomicReference<>();
        AtomicReference<String> nestedResult = new AtomicReference<>();
        // An environment that reads another placeholder value through the resolver while resolving, which is
        // what Spring Boot does when it copies the wrapped system environment during a placeholder lookup.
        when(environment.resolvePlaceholders("${outer}")).thenAnswer(invocation -> {
            nestedResult.set(resolver.get().resolvePropertyValue("${inner}"));
            return "ENC(enc:secret)";
        });
        resolver.set(resolver(environment));

        assertThat(resolver.get().resolvePropertyValue("${outer}")).isEqualTo("secret");

        assertThat(nestedResult.get()).isEqualTo("${inner}");
        verify(environment, times(1)).resolvePlaceholders("${outer}");
        verify(environment, times(0)).resolvePlaceholders("${inner}");
    }

    @Test
    void nestedResolutionStillDecrypts() {
        Environment environment = mock(Environment.class);
        AtomicReference<DefaultPropertyResolver> resolver = new AtomicReference<>();
        AtomicReference<String> nestedResult = new AtomicReference<>();
        when(environment.resolvePlaceholders("${outer}")).thenAnswer(invocation -> {
            nestedResult.set(resolver.get().resolvePropertyValue("ENC(enc:nested)"));
            return "resolved";
        });
        resolver.set(resolver(environment));

        assertThat(resolver.get().resolvePropertyValue("${outer}")).isEqualTo("${outer}");
        assertThat(nestedResult.get()).isEqualTo("nested");
    }

    @Test
    void nestedResolutionLeavesAnEncryptedBlockWithPlaceholdersForTheOuterCall() {
        Environment environment = mock(Environment.class);
        AtomicReference<DefaultPropertyResolver> resolver = new AtomicReference<>();
        AtomicReference<String> nestedResult = new AtomicReference<>();
        when(environment.resolvePlaceholders("ENC(${payload})")).thenAnswer(invocation -> {
            nestedResult.set(resolver.get().resolvePropertyValue("ENC(${payload})"));
            return "ENC(enc:secret)";
        });
        resolver.set(resolver(environment));

        assertThat(resolver.get().resolvePropertyValue("ENC(${payload})")).isEqualTo("secret");

        assertThat(nestedResult.get()).isEqualTo("ENC(${payload})");
        verify(environment, times(1)).resolvePlaceholders("ENC(${payload})");
    }

    @Test
    void returnsTheValueUntouchedWhenItsPlaceholdersAreCircular() {
        MockEnvironment environment = new MockEnvironment().withProperty("first", "${second}").withProperty("second", "${first}");

        assertThat(resolver(environment).resolvePropertyValue("${first}")).isEqualTo("${first}");
        assertThatThrownBy(() -> environment.getProperty("first"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Circular placeholder reference");
    }

    @Test
    void resolvesAgainAfterTheEnvironmentThrows() {
        Environment environment = mock(Environment.class);
        AtomicInteger calls = new AtomicInteger();
        when(environment.resolvePlaceholders("${stored}")).thenAnswer(invocation -> {
            if (calls.getAndIncrement() == 0) {
                throw new IllegalStateException("environment failure");
            }
            return "ENC(enc:secret)";
        });
        DefaultPropertyResolver resolver = resolver(environment);

        assertThatThrownBy(() -> resolver.resolvePropertyValue("${stored}")).isInstanceOf(IllegalStateException.class);
        assertThat(resolver.resolvePropertyValue("${stored}")).isEqualTo("secret");
    }

    // #397: which values the environment never returns

    @Test
    void propertyIsOverriddenWhenAnEarlierSourceHasIt() {
        StandardEnvironment environment = new StandardEnvironment();
        MapPropertySource profile = new MapPropertySource("profile", Map.of("shared", "ENC(enc:profile)"));
        MapPropertySource base = new MapPropertySource("base", Map.of("shared", "ENC(other)", "only-here", "ENC(other)"));
        environment.getPropertySources().addLast(profile);
        environment.getPropertySources().addLast(base);
        DefaultPropertyResolver resolver = resolver(environment);

        assertThat(resolver.isOverridden(base, "shared")).isTrue();
        assertThat(resolver.isOverridden(base, "only-here")).isFalse();
        assertThat(resolver.isOverridden(profile, "shared")).isFalse();
    }

    @Test
    void wrappedSourcesAreAskedWithoutDecrypting() {
        StandardEnvironment environment = new StandardEnvironment();
        MapPropertySource profile = new MapPropertySource("profile", Map.of("shared", "ENC(not decryptable either)"));
        MapPropertySource base = new MapPropertySource("base", Map.of("shared", "ENC(other)"));
        DefaultPropertyResolver resolver = resolver(environment);
        EncryptablePropertyFilter filter = (source, name) -> true;
        environment.getPropertySources().addLast(new EncryptableMapPropertySourceWrapper(profile, resolver, filter));
        environment.getPropertySources().addLast(new EncryptableMapPropertySourceWrapper(base, resolver, filter));

        assertThat(resolver.isOverridden(base, "shared")).isTrue();
        assertThat(resolver.isOverridden(environment.getPropertySources().get("base"), "shared")).isTrue();
    }

    @Test
    void propertyOfASourceOutsideTheEnvironmentIsNotOverridden() {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("profile", Map.of("shared", "value")));
        MapPropertySource detached = new MapPropertySource("detached", Map.of("shared", "ENC(other)"));

        assertThat(resolver(environment).isOverridden(detached, "shared")).isFalse();
        assertThat(resolver(mock(Environment.class)).isOverridden(detached, "shared")).isFalse();
    }

    @Test
    void theViewSpringBootAttachesOverAllSourcesDoesNotCount() {
        StandardEnvironment environment = new StandardEnvironment();
        MapPropertySource base = new MapPropertySource("base", Map.of("only-here", "ENC(other)"));
        environment.getPropertySources().addLast(base);
        ConfigurationPropertySources.attach(environment);

        assertThat(environment.getPropertySources().iterator().next().getName()).isEqualTo("configurationProperties");
        assertThat(resolver(environment).isOverridden(base, "only-here")).isFalse();
    }

    @Test
    void customResolverGetsTheAnswerOfTheEnvironment() {
        StandardEnvironment environment = new StandardEnvironment();
        MapPropertySource base = new MapPropertySource("base", Map.of("shared", "ENC(other)", "only-here", "ENC(other)"));
        environment.getPropertySources().addLast(new MapPropertySource("profile", Map.of("shared", "value")));
        environment.getPropertySources().addLast(base);
        DefaultListableBeanFactory beanFactory = new DefaultListableBeanFactory();
        beanFactory.registerSingleton("customResolver", (EncryptablePropertyResolver) value -> value);
        DefaultLazyPropertyResolver resolver = new DefaultLazyPropertyResolver(new DefaultPropertyDetector(), ENCRYPTOR, "customResolver", true, beanFactory, environment);

        assertThat(resolver.isOverridden(base, "shared")).isTrue();
        assertThat(resolver.isOverridden(base, "only-here")).isFalse();
    }

    @Test
    void rejectsNullCollaborators() {
        MockEnvironment environment = new MockEnvironment();
        DefaultPropertyDetector detector = new DefaultPropertyDetector();

        assertThatThrownBy(() -> new DefaultPropertyResolver(null, detector, environment))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("encryptor");
        assertThatThrownBy(() -> new DefaultPropertyResolver(ENCRYPTOR, null, environment))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("detector");
        assertThatThrownBy(() -> new DefaultPropertyResolver(ENCRYPTOR, detector, null))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("environment");
        assertThatThrownBy(() -> new DefaultPropertyResolver(ENCRYPTOR, detector, environment, null))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("decryptEmbedded");
    }

    // #333: embedded encrypted fragments

    @Test
    void embeddedFragmentsAreLeftUntouchedWhenFeatureIsDisabledByDefault() {
        String config = "singleServerConfig:\n  address: redis://localhost:6379\n  password: ENC(enc:secret)\n";
        assertThat(resolver(new MockEnvironment()).resolvePropertyValue(config)).isEqualTo(config);
        assertThat(resolver(new MockEnvironment()).resolvePropertyValue("Use ENC(example) or ENC(unterminated")).isEqualTo("Use ENC(example) or ENC(unterminated");
    }

    @Test
    void embeddedModePreservesWholeValueDecryptionAndTrimming() {
        DefaultPropertyResolver resolver = embeddedResolver(new MockEnvironment());
        assertThat(resolver.resolvePropertyValue("ENC(enc:secret)")).isEqualTo("secret");
        assertThat(resolver.resolvePropertyValue("  ENC(enc:secret)  ")).isEqualTo("secret");
    }

    @Test
    void embeddedModeDecryptsSingleAndMultipleFragmentsInSingleLine() {
        DefaultPropertyResolver resolver = embeddedResolver(new MockEnvironment());
        assertThat(resolver.resolvePropertyValue("jdbc:postgresql://localhost:5432/db?password=ENC(enc:pw1)"))
                .isEqualTo("jdbc:postgresql://localhost:5432/db?password=pw1");
        assertThat(resolver.resolvePropertyValue("jdbc:postgresql://localhost:5432/db?user=ENC(enc:u1)&password=ENC(enc:pw1)"))
                .isEqualTo("jdbc:postgresql://localhost:5432/db?user=u1&password=pw1");
        assertThat(resolver.resolvePropertyValue("ENC(enc:a)ENC(enc:b)")).isEqualTo("ab");
        assertThat(resolver.resolvePropertyValue("ENC(enc:a) and ENC(enc:b)")).isEqualTo("a and b");
        assertThat(resolver.resolvePropertyValue("ENC(enc:a) (trailing note)")).isEqualTo("a (trailing note)");
        assertThat(resolver.resolvePropertyValue("fn(ENC(enc:a))")).isEqualTo("fn(a)");
    }

    @Test
    void embeddedModeDecryptsMultipleFragmentsInMultilineStringsPreservingLineBreaks() {
        DefaultPropertyResolver resolver = embeddedResolver(new MockEnvironment());

        String unixYaml = "singleServerConfig:\n"
                + "  address: redis://localhost:6379\n"
                + "  username: ENC(enc:redis-user)\n"
                + "  password: ENC(enc:redis-pass)\n";
        assertThat(resolver.resolvePropertyValue(unixYaml))
                .isEqualTo("singleServerConfig:\n"
                        + "  address: redis://localhost:6379\n"
                        + "  username: redis-user\n"
                        + "  password: redis-pass\n");

        String crlfYaml = "singleServerConfig:\r\n"
                + "  address: redis://localhost:6379\r\n"
                + "  password: ENC(enc:redis-pass)\r\n";
        assertThat(resolver.resolvePropertyValue(crlfYaml))
                .isEqualTo("singleServerConfig:\r\n"
                        + "  address: redis://localhost:6379\r\n"
                        + "  password: redis-pass\r\n");

        String multiStartWithEnc = "ENC(enc:first)\nENC(enc:second)\n";
        assertThat(resolver.resolvePropertyValue(multiStartWithEnc)).isEqualTo("first\nsecond\n");
    }

    @Test
    void embeddedModeLeavesNullPlainTextAndUnencryptedPlaceholdersCompatible() {
        Environment environment = mock(Environment.class);
        DefaultPropertyResolver mockEnvResolver = embeddedResolver(environment);

        assertThat(mockEnvResolver.resolvePropertyValue(null)).isNull();
        assertThat(mockEnvResolver.resolvePropertyValue("plain\nmultiline\ntext")).isEqualTo("plain\nmultiline\ntext");
        verifyNoInteractions(environment);

        MockEnvironment placeholderEnv = new MockEnvironment().withProperty("greeting", "hello");
        assertThat(embeddedResolver(placeholderEnv).resolvePropertyValue("${greeting} world")).isEqualTo("${greeting} world");
    }

    @Test
    void embeddedModeResolvesPlaceholdersInsideFragmentsAndPreservesExternalPlaceholdersForSpring() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("redis.host", "localhost")
                .withProperty("redis.payload", "enc:secret-pass");

        DefaultPropertyResolver resolver = embeddedResolver(environment);

        String yaml = "singleServerConfig:\n"
                + "  address: redis://${redis.host}:6379\n"
                + "  password: ENC(${redis.payload})\n";
        assertThat(resolver.resolvePropertyValue(yaml))
                .isEqualTo("singleServerConfig:\n"
                        + "  address: redis://${redis.host}:6379\n"
                        + "  password: secret-pass\n");
    }

    @Test
    void embeddedModeDoesNotRescanAlreadyDecryptedPlaceholderPlaintext() {
        StringEncryptor opaqueEncryptor = new StringEncryptor() {
            @Override
            public String encrypt(String message) {
                throw new UnsupportedOperationException();
            }

            @Override
            public String decrypt(String encryptedMessage) {
                if ("opaque-literal".equals(encryptedMessage)) {
                    return "p$1\\2ENC(literal)";
                }
                if ("opaque-exact".equals(encryptedMessage)) {
                    return "ENC(literal)";
                }
                if ("opaque-second".equals(encryptedMessage)) {
                    return "second-secret";
                }
                throw new EncryptionOperationNotPossibleException();
            }
        };

        // Direct callback-environment probe (uncached nested lookup returning plaintext containing ENC(...))
        Environment callbackEnv = mock(Environment.class);
        AtomicReference<DefaultPropertyResolver> callbackResolver = new AtomicReference<>();
        when(callbackEnv.resolvePlaceholders("password: ${stored}")).thenAnswer(invocation ->
                "password: " + callbackResolver.get().resolvePropertyValue("ENC(opaque-literal)"));
        when(callbackEnv.resolvePlaceholders("${stored}")).thenAnswer(invocation ->
                callbackResolver.get().resolvePropertyValue("ENC(opaque-exact)"));
        callbackResolver.set(new DefaultPropertyResolver(opaqueEncryptor, new DefaultPropertyDetector(), callbackEnv, true));

        assertThat(callbackResolver.get().resolvePropertyValue("password: ${stored}")).isEqualTo("password: ${stored}");
        assertThat(callbackResolver.get().resolvePropertyValue("${stored}")).isEqualTo("${stored}");

        // End-to-end wrapped StandardEnvironment (both uncached and cached lookups, including bare ${storedExact})
        StandardEnvironment env = new StandardEnvironment();
        DefaultPropertyResolver envResolver = new DefaultPropertyResolver(opaqueEncryptor, new DefaultPropertyDetector(), env, true);
        MapPropertySource source = new MapPropertySource("props", Map.of(
                "stored", "ENC(opaque-literal)",
                "storedExact", "ENC(opaque-exact)",
                "bareRef", "${storedExact}",
                "refOnly", "password: ${stored}",
                "mixed", "user: ${stored}\npass: ENC(opaque-second)"
        ));
        env.getPropertySources().addFirst(new EncryptableMapPropertySourceWrapper(source, envResolver, (s, n) -> true));

        // Populate cache first, then resolve referencing properties (including bare whole-value ENC(literal))
        assertThat(env.getProperty("stored")).isEqualTo("p$1\\2ENC(literal)");
        assertThat(env.getProperty("storedExact")).isEqualTo("ENC(literal)");
        assertThat(env.getProperty("bareRef")).isEqualTo("ENC(literal)");
        assertThat(env.getProperty("refOnly")).isEqualTo("password: p$1\\2ENC(literal)");
        assertThat(env.getProperty("mixed")).isEqualTo("user: p$1\\2ENC(literal)\npass: second-secret");
    }

    @Test
    void embeddedModeDoesNotDecryptUnusedPlaceholderDefaultAndStillDecryptsSelectedDefault() {
        StandardEnvironment env = new StandardEnvironment();
        DefaultPropertyResolver resolver = embeddedResolver(env);
        MapPropertySource source = new MapPropertySource("props", Map.of(
                "override", "configured",
                "user", "ENC(enc:alice)",
                "withUnusedDefault", "${override:ENC(corrupted)}",
                "mixedWithUnusedDefault", "host: ${override:ENC(corrupted)}\npass: ENC(enc:real)",
                "withSelectedDefault", "${missing:ENC(enc:fallback)}",
                "withSelectedMixedDefault", "${missing:user=${user},pass=ENC(enc:pw)}",
                "withSelectedBadDefault", "${missing:ENC(corrupted)}",
                "circularWithDefault", "${circularWithDefault:ENC(enc:never)}"
        ));
        env.getPropertySources().addFirst(new EncryptableMapPropertySourceWrapper(source, resolver, (s, n) -> true));

        assertThat(env.getProperty("withUnusedDefault")).isEqualTo("configured");
        assertThat(env.getProperty("mixedWithUnusedDefault")).isEqualTo("host: configured\npass: real");
        assertThat(env.getProperty("withSelectedDefault")).isEqualTo("fallback");
        assertThat(env.getProperty("withSelectedMixedDefault")).isEqualTo("user=alice,pass=pw");
        assertThatThrownBy(() -> env.getProperty("withSelectedBadDefault"))
                .isInstanceOf(DecryptionException.class);
        assertThat(resolver.resolvePropertyValue("${circularWithDefault:ENC(enc:never)}"))
                .isEqualTo("${circularWithDefault:ENC(enc:never)}");

        // Whole-value alias pointing to an empty marker fails at the Jasypt boundary.
        MockEnvironment aliasEnv = new MockEnvironment().withProperty("emptyAlias", "ENC()");
        assertThatThrownBy(() -> embeddedResolver(aliasEnv).resolvePropertyValue("${emptyAlias}"))
                .isInstanceOf(DecryptionException.class)
                .hasMessageContaining("empty encrypted fragment");
    }

    @Test
    void embeddedModeRespectsPlaceholderBoundariesWhenSuffixMatchesBrace() {
        MockEnvironment environment = new MockEnvironment().withProperty("payload", "enc:secret");
        DefaultPropertyResolver braceResolver = new DefaultPropertyResolver(
                ENCRYPTOR, new DefaultPropertyDetector("ENC{", "}"), environment, true);

        assertThat(braceResolver.resolvePropertyValue("ENC{${payload}}")).isEqualTo("secret");
        assertThat(braceResolver.resolvePropertyValue("password: ENC{${payload}}")).isEqualTo("password: secret");
        assertThat(braceResolver.resolvePropertyValue("${missing:ENC{enc:fallback}}")).isEqualTo("fallback");
        assertThat(braceResolver.resolvePropertyValue("password: ${missing:ENC{enc:fallback}}")).isEqualTo("password: fallback");
    }

    @Test
    void embeddedModeHandlesJsonDefaultsEscapedPlaceholdersEscapedSeparatorsAndNestingLimit() {
        StandardEnvironment env = new StandardEnvironment();
        DefaultPropertyResolver resolver = embeddedResolver(env);
        MapPropertySource source = new MapPropertySource("props", Map.of(
                "a:b", "configured-colon-key",
                "stored", "ENC(enc:secret)",
                "jsonDefault", "${missing:{\"password\":\"ENC(enc:json-secret)\"}}",
                "escapedPrefix", "\\${missing:ENC(enc:literal-escaped)}",
                "escapedAlias", "\\${stored}",
                "colonKeyPresent", "${a\\:b:ENC(corrupted)}",
                "colonKeyAbsent", "${c\\:d:ENC(enc:colon-fallback)}"
        ));
        env.getPropertySources().addFirst(new EncryptableMapPropertySourceWrapper(source, resolver, (s, n) -> true));

        assertThat(env.getProperty("jsonDefault")).isEqualTo("{\"password\":\"json-secret\"}");
        assertThat(env.getProperty("escapedPrefix")).isEqualTo("${missing:literal-escaped}");
        assertThat(env.getProperty("escapedAlias")).isEqualTo("${stored}");
        assertThat(env.getProperty("colonKeyPresent")).isEqualTo("configured-colon-key");
        assertThat(env.getProperty("colonKeyAbsent")).isEqualTo("colon-fallback");

        StringBuilder deeplyNested = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            deeplyNested.append("${missing").append(i).append(':');
        }
        deeplyNested.append("ENC(enc:deep)");
        for (int i = 0; i < 40; i++) {
            deeplyNested.append('}');
        }
        assertThatThrownBy(() -> resolver.resolvePropertyValue(deeplyNested.toString()))
                .isInstanceOf(DecryptionException.class)
                .hasMessageContaining("nesting depth");
    }

    @Test
    void embeddedModeHonorsFilterExclusionAcrossPlaceholderReferences() {
        StandardEnvironment env = new StandardEnvironment();
        DefaultPropertyResolver resolver = embeddedResolver(env);
        EncryptablePropertyFilter filter = (source, name) -> !name.startsWith("excluded.");
        MapPropertySource source = new MapPropertySource("props", Map.of(
                "excluded.literal", "ENC(not-encrypted)",
                "excluded.secret", "ENC(enc:should-not-decrypt)",
                "refWhole", "${excluded.literal}",
                "refSecret", "${excluded.secret}",
                "refDefault", "${excluded.literal:ENC(enc:fallback)}",
                "refMixed", "literal=${excluded.literal},real=ENC(enc:ok)"
        ));
        env.getPropertySources().addFirst(new EncryptableMapPropertySourceWrapper(source, resolver, filter));

        assertThat(env.getProperty("excluded.literal")).isEqualTo("ENC(not-encrypted)");
        assertThat(env.getProperty("refWhole")).isEqualTo("ENC(not-encrypted)");
        assertThat(env.getProperty("refSecret")).isEqualTo("ENC(enc:should-not-decrypt)");
        assertThat(env.getProperty("refDefault")).isEqualTo("ENC(not-encrypted)");
        assertThat(env.getProperty("refMixed")).isEqualTo("literal=ENC(not-encrypted),real=ok");
    }

    @Test
    void embeddedModePreventsSecondOrderPlaceholderExpansionInDecryptedSecrets() {
        StringEncryptor opaqueEncryptor = new StringEncryptor() {
            @Override
            public String encrypt(String message) {
                throw new UnsupportedOperationException();
            }

            @Override
            public String decrypt(String encryptedMessage) {
                switch (encryptedMessage) {
                    case "c-other":
                        return "p@ss${other.secret}";
                    case "c-missing":
                        return "p@ss${does.not.exist}";
                    case "c-nested":
                        return "p@ss${a:${other.secret}}";
                    case "c-escaped":
                        return "p@ss\\${other.secret}";
                    case "c-unclosed":
                        return "p@ss${unclosed";
                    default:
                        throw new EncryptionOperationNotPossibleException();
                }
            }
        };
        StandardEnvironment env = new StandardEnvironment();
        DefaultPropertyResolver resolver = new DefaultPropertyResolver(opaqueEncryptor, new DefaultPropertyDetector(), env, true);
        MapPropertySource source = new MapPropertySource("props", Map.ofEntries(
                Map.entry("other.secret", "LEAKED"),
                Map.entry("host", "redis.internal"),
                Map.entry("wholeSecret", "ENC(c-other)"),
                Map.entry("unresolvableSecret", "ENC(c-missing)"),
                Map.entry("nestedSecret", "ENC(c-nested)"),
                Map.entry("escapedSecret", "ENC(c-escaped)"),
                Map.entry("unclosedSecret", "ENC(c-unclosed)"),
                Map.entry("embeddedTemplate", "host=${host},pass=ENC(c-other)"),
                Map.entry("aliasWhole", "${wholeSecret}"),
                Map.entry("chainedAlias", "${aliasWhole}"),
                Map.entry("defaultBranch", "${missing:host=${host},pass=ENC(c-other)}")
        ));
        env.getPropertySources().addFirst(new EncryptableMapPropertySourceWrapper(source, resolver, (s, n) -> true));

        assertThat(env.getProperty("wholeSecret")).isEqualTo("p@ss${other.secret}");
        assertThat(env.getProperty("unresolvableSecret")).isEqualTo("p@ss${does.not.exist}");
        assertThat(env.getProperty("nestedSecret")).isEqualTo("p@ss${a:${other.secret}}");
        assertThat(env.getProperty("escapedSecret")).isEqualTo("p@ss\\${other.secret}");
        assertThat(env.getProperty("unclosedSecret")).isEqualTo("p@ss${unclosed");
        assertThat(env.getProperty("embeddedTemplate")).isEqualTo("host=redis.internal,pass=p@ss${other.secret}");
        assertThat(env.getProperty("aliasWhole")).isEqualTo("p@ss${other.secret}");
        assertThat(env.getProperty("chainedAlias")).isEqualTo("p@ss${other.secret}");
        assertThat(env.getProperty("defaultBranch")).isEqualTo("host=redis.internal,pass=p@ss${other.secret}");

        // Whole-value mode remains backwards-compatible (does not escape decrypted placeholders).
        assertThat(new DefaultPropertyResolver(opaqueEncryptor, new DefaultPropertyDetector(), new MockEnvironment(), false)
                .resolvePropertyValue("ENC(c-other)"))
                .isEqualTo("p@ss${other.secret}");
    }

    @Test
    void embeddedModePreventsBoundaryPlaceholderCollisionsWithTrailingEscapeAndDollarCharacters() {
        StringEncryptor boundaryEncryptor = new StringEncryptor() {
            @Override
            public String encrypt(String message) {
                throw new UnsupportedOperationException();
            }

            @Override
            public String decrypt(String encryptedMessage) {
                switch (encryptedMessage) {
                    case "c-backslash":
                        return "p@ss\\";
                    case "c-double-backslash":
                        return "p@ss\\\\";
                    case "c-dollar":
                        return "ab$";
                    case "c-backslash-dollar":
                        return "ab\\$";
                    case "c-unclosed-prefix":
                        return "p@ss${host";
                    case "c-brace-host":
                        return "{host}";
                    case "c-close-brace":
                        return "}";
                    case "c-empty":
                        return "";
                    case "c-literal-placeholder":
                        return "${host}";
                    case "c-secret-with-placeholder":
                        return "foo${other.secret}";
                    case "c-literal-enc":
                        return "ENC(literal)";
                    case "c-payload-secret":
                        return "secret";
                    default:
                        throw new EncryptionOperationNotPossibleException();
                }
            }
        };

        StandardEnvironment env = new StandardEnvironment();
        DefaultPropertyResolver resolver = new DefaultPropertyResolver(boundaryEncryptor, new DefaultPropertyDetector(), env, true);
        EncryptablePropertyFilter filter = (source, name) -> !name.startsWith("excluded.");
        MapPropertySource source = new MapPropertySource("props", Map.ofEntries(
                Map.entry("host", "redis"),
                Map.entry("redis", "LEAKED_NESTED"),
                Map.entry("other.secret", "LEAKED"),
                Map.entry("emptyProp", ""),
                Map.entry("slashProp", "mid\\"),
                Map.entry("dollarProp", "mid$"),
                Map.entry("encryptedPlaceholderProp", "ENC(c-secret-with-placeholder)"),
                Map.entry("excluded.literal", "ENC(not-encrypted)"),
                Map.entry("circular", "${circular}"),
                Map.entry("payloadKey", "c-payload-secret"),
                Map.entry("wholeLiteralEnc", "ENC(c-literal-enc)"),
                Map.entry("chainedBackslashLeaf", "ENC(c-backslash)${host}"),
                Map.entry("chainedBackslashMid", "ENC(c-backslash)${chainedBackslashLeaf}"),
                Map.entry("chainedBackslashTop", "ENC(c-backslash)${chainedBackslashMid}"),
                Map.entry("chainedPayloadProp", "ENC(${payloadKey})"),
                Map.entry("chainedBackslashToPayload", "ENC(c-backslash)${chainedPayloadProp}"),
                Map.entry("chainedDefaultProp", "${missing:ENC(c-dollar)}"),
                Map.entry("chainedBackslashToDefault", "ENC(c-backslash)${chainedDefaultProp}"),
                Map.entry("chainedMixedLiteralAndBackslash", "${wholeLiteralEnc}ENC(c-backslash)${host}"),
                Map.entry("chainedBackslashToMixed", "ENC(c-backslash)${chainedMixedLiteralAndBackslash}"),
                Map.entry("aliasToTrailingBackslash", "${chainedBackslashLeaf}"),
                Map.entry("mutualCircA", "ENC(c-backslash)${mutualCircB}"),
                Map.entry("mutualCircB", "ENC(c-backslash)${mutualCircA}"),
                Map.entry("selfCircBackslash", "ENC(c-backslash)${selfCircBackslash}"),
                // 1. Trailing backslash immediately before an active placeholder
                Map.entry("trailingBackslashBeforePlaceholder", "ENC(c-backslash)${host}"),
                Map.entry("doubleBackslashBeforePlaceholder", "ENC(c-double-backslash)${host}"),
                Map.entry("trailingBackslashEmptyThenPlaceholder", "ENC(c-backslash)ENC(c-empty)${host}"),
                Map.entry("trailingBackslashEmptyPropThenPlaceholder", "ENC(c-backslash)${emptyProp}${host}"),
                Map.entry("trailingBackslashSlashPropThenPlaceholder", "ENC(c-backslash)${slashProp}${host}"),
                Map.entry("trailingBackslashDollarPropThenBrace", "ENC(c-backslash)${dollarProp}{host}"),
                Map.entry("trailingBackslashBeforeMissingPlaceholder", "ENC(c-backslash)${missing}"),
                Map.entry("trailingBackslashBeforeMissingAndHost", "ENC(c-backslash)${missing}${host}"),
                Map.entry("trailingBackslashBeforeEscapedTemplate", "ENC(c-backslash)\\${host}"),
                Map.entry("trailingBackslashBeforeEncryptedPlaceholder", "ENC(c-backslash)${encryptedPlaceholderProp}"),
                Map.entry("trailingBackslashBeforeExcludedPlaceholder", "ENC(c-backslash)${excluded.literal}"),
                Map.entry("trailingBackslashBeforePresentDefault", "ENC(c-backslash)${host:ENC(corrupted)}"),
                Map.entry("trailingBackslashBeforeAbsentDefault", "ENC(c-backslash)${missing:ENC(c-literal-placeholder)}"),
                Map.entry("trailingBackslashBeforeCircular", "ENC(c-backslash)${circular}"),
                // 2. Trailing dollar immediately before {host} or adjacent secret
                Map.entry("trailingDollarBeforeBrace", "ENC(c-dollar){host}"),
                Map.entry("trailingDollarBeforeUnclosedBrace", "ENC(c-dollar){unclosed"),
                Map.entry("trailingBackslashDollarBeforeBrace", "ENC(c-backslash-dollar){host}"),
                Map.entry("trailingDollarBeforePlaceholder", "ENC(c-dollar)${host}"),
                Map.entry("trailingDollarBeforeNestedPlaceholder", "ENC(c-dollar){${host}}"),
                Map.entry("adjacentSecretsFormingPlaceholder", "ENC(c-dollar)ENC(c-brace-host)"),
                Map.entry("emptySecretCollapsingBackslashBeforePlaceholder", "\\ENC(c-empty)${host}"),
                Map.entry("emptySecretCollapsingDollarBeforeBrace", "$ENC(c-empty){host}"),
                Map.entry("emptySecretCollapsingBackslashDollarBeforeBrace", "\\$ENC(c-empty){host}"),
                // 3. Other cross-boundary placeholder formations
                Map.entry("unclosedPrefixClosedByTemplate", "ENC(c-unclosed-prefix)}"),
                Map.entry("unclosedPrefixWithTemplatePlaceholderAndClose", "ENC(c-unclosed-prefix) ${host}}"),
                Map.entry("templateDollarBeforeSecretBrace", "$ENC(c-brace-host)"),
                Map.entry("templateBackslashDollarBeforeSecretBrace", "\\$ENC(c-brace-host)"),
                Map.entry("templatePrefixClosedBySecretBrace", "${hostENC(c-close-brace)"),
                Map.entry("templateUnclosedEscapedClosedBySecretBrace", "\\${hostENC(c-close-brace)"),
                Map.entry("templateClosedEscapedWithSecretBrace", "\\${aENC(c-close-brace)}"),
                // 4. Default branch boundaries
                Map.entry("defaultBranchTrailingBackslash", "${missing:ENC(c-backslash)}${host}"),
                Map.entry("defaultBranchTrailingDollar", "${missing:ENC(c-dollar)}{host}"),
                Map.entry("nestedDefaultTrailingBackslash", "ENC(c-backslash)${missing:${host},ENC(c-dollar)}"),
                // 5. Whole-value references via Spring placeholder parts
                Map.entry("wholeBackslash", "ENC(c-backslash)"),
                Map.entry("wholeDollar", "ENC(c-dollar)"),
                Map.entry("wholeUnclosed", "ENC(c-unclosed-prefix)"),
                Map.entry("refWholeBackslash", "${wholeBackslash}${host}"),
                Map.entry("refWholeDollar", "${wholeDollar}{host}"),
                Map.entry("refWholeUnclosed", "${wholeUnclosed}}")
        ));
        env.getPropertySources().addFirst(new EncryptableMapPropertySourceWrapper(source, resolver, filter));

        assertThat(env.getProperty("trailingBackslashBeforePlaceholder")).isEqualTo("p@ss\\redis");
        assertThat(env.getProperty("doubleBackslashBeforePlaceholder")).isEqualTo("p@ss\\\\redis");
        assertThat(env.getProperty("trailingBackslashEmptyThenPlaceholder")).isEqualTo("p@ss\\redis");
        assertThat(env.getProperty("trailingBackslashEmptyPropThenPlaceholder")).isEqualTo("p@ss\\redis");
        assertThat(env.getProperty("trailingBackslashSlashPropThenPlaceholder")).isEqualTo("p@ss\\mid\\redis");
        assertThat(env.getProperty("trailingBackslashDollarPropThenBrace")).isEqualTo("p@ss\\mid${host}");
        assertThat(env.getProperty("trailingBackslashBeforeMissingPlaceholder")).isEqualTo("p@ss\\${missing}");
        assertThat(env.getProperty("trailingBackslashBeforeMissingAndHost")).isEqualTo("p@ss\\${missing}redis");
        assertThat(env.getProperty("trailingBackslashBeforeEscapedTemplate")).isEqualTo("p@ss\\${host}");
        assertThat(env.getProperty("trailingBackslashBeforeEncryptedPlaceholder")).isEqualTo("p@ss\\foo${other.secret}");
        assertThat(env.getProperty("trailingBackslashBeforeExcludedPlaceholder")).isEqualTo("p@ss\\ENC(not-encrypted)");
        assertThat(env.getProperty("trailingBackslashBeforePresentDefault")).isEqualTo("p@ss\\redis");
        assertThat(env.getProperty("trailingBackslashBeforeAbsentDefault")).isEqualTo("p@ss\\${host}");
        assertThatThrownBy(() -> env.getProperty("trailingBackslashBeforeCircular"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Circular placeholder reference");

        assertThat(env.getProperty("trailingDollarBeforeBrace")).isEqualTo("ab${host}");
        assertThat(env.getProperty("trailingDollarBeforeUnclosedBrace")).isEqualTo("ab${unclosed");
        assertThat(env.getProperty("trailingBackslashDollarBeforeBrace")).isEqualTo("ab\\${host}");
        assertThat(env.getProperty("trailingDollarBeforePlaceholder")).isEqualTo("ab$redis");
        assertThat(env.getProperty("trailingDollarBeforeNestedPlaceholder")).isEqualTo("ab${redis}");
        assertThat(env.getProperty("adjacentSecretsFormingPlaceholder")).isEqualTo("ab${host}");
        assertThat(env.getProperty("emptySecretCollapsingBackslashBeforePlaceholder")).isEqualTo("\\redis");
        assertThat(env.getProperty("emptySecretCollapsingDollarBeforeBrace")).isEqualTo("${host}");
        assertThat(env.getProperty("emptySecretCollapsingBackslashDollarBeforeBrace")).isEqualTo("\\${host}");

        assertThat(env.getProperty("unclosedPrefixClosedByTemplate")).isEqualTo("p@ss${host}");
        assertThat(env.getProperty("unclosedPrefixWithTemplatePlaceholderAndClose")).isEqualTo("p@ss${host redis}");
        assertThat(env.getProperty("templateDollarBeforeSecretBrace")).isEqualTo("${host}");
        assertThat(env.getProperty("templateBackslashDollarBeforeSecretBrace")).isEqualTo("\\${host}");
        assertThat(env.getProperty("templatePrefixClosedBySecretBrace")).isEqualTo("${host}");
        assertThat(env.getProperty("templateUnclosedEscapedClosedBySecretBrace")).isEqualTo("\\${host}");
        assertThat(env.getProperty("templateClosedEscapedWithSecretBrace")).isEqualTo("${a}}");

        assertThat(env.getProperty("defaultBranchTrailingBackslash")).isEqualTo("p@ss\\redis");
        assertThat(env.getProperty("defaultBranchTrailingDollar")).isEqualTo("ab${host}");
        assertThat(env.getProperty("nestedDefaultTrailingBackslash")).isEqualTo("p@ss\\redis,ab$");

        assertThat(env.getProperty("refWholeBackslash")).isEqualTo("p@ss\\redis");
        assertThat(env.getProperty("refWholeDollar")).isEqualTo("ab${host}");
        assertThat(env.getProperty("refWholeUnclosed")).isEqualTo("p@ss${host}");

        // 6. Chained encrypted properties and cycles across trailing-escape lookups
        assertThat(env.getProperty("chainedBackslashMid")).isEqualTo("p@ss\\p@ss\\redis");
        assertThat(env.getProperty("chainedBackslashTop")).isEqualTo("p@ss\\p@ss\\p@ss\\redis");
        assertThat(env.getProperty("chainedBackslashToPayload")).isEqualTo("p@ss\\secret");
        assertThat(env.getProperty("chainedBackslashToDefault")).isEqualTo("p@ss\\ab$");
        assertThat(env.getProperty("chainedBackslashToMixed")).isEqualTo("p@ss\\ENC(literal)p@ss\\redis");
        assertThat(env.getProperty("aliasToTrailingBackslash")).isEqualTo("p@ss\\redis");
        assertThatThrownBy(() -> env.getProperty("mutualCircA"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Circular placeholder reference");
        assertThatThrownBy(() -> env.getProperty("selfCircBackslash"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Circular placeholder reference");
    }

    @Test
    void cachingResolverDoesNotPublishInFlightMissAfterConcurrentRefresh() {
        MapPropertySource source = new MapPropertySource("props", Map.of("config", "password: ENC(enc:secret)"));
        AtomicInteger resolveCalls = new AtomicInteger();
        AtomicReference<CachingResolver> cachingRef = new AtomicReference<>();
        EncryptablePropertyResolver racingResolver = value -> {
            if (resolveCalls.getAndIncrement() == 0) {
                // Simulate a concurrent policy refresh occurring while the first miss is in flight.
                cachingRef.get().refresh();
                return value;
            }
            return "password: secret";
        };
        CachingResolver cachingResolver = new CachingResolver(racingResolver, (s, n) -> true, source);
        cachingRef.set(cachingResolver);

        assertThat(cachingResolver.resolveProperty("config")).isEqualTo("password: ENC(enc:secret)");
        assertThat(cachingResolver.resolveProperty("config")).isEqualTo("password: secret");
        assertThat(resolveCalls.get()).isEqualTo(2);
    }

    @Test
    void embeddedModeDefersNestedPlaceholderInsideFragmentToOuterCall() {
        Environment environment = mock(Environment.class);
        AtomicReference<DefaultPropertyResolver> resolver = new AtomicReference<>();
        AtomicReference<String> nestedResult = new AtomicReference<>();
        when(environment.resolvePlaceholders("${payload}")).thenAnswer(invocation -> {
            nestedResult.set(resolver.get().resolvePropertyValue("prefix ENC(${payload})"));
            return "enc:secret";
        });
        resolver.set(embeddedResolver(environment));

        assertThat(resolver.get().resolvePropertyValue("prefix ENC(${payload})")).isEqualTo("prefix secret");
        assertThat(nestedResult.get()).isEqualTo("prefix ENC(${payload})");
        verify(environment, times(1)).resolvePlaceholders("${payload}");
    }

    @Test
    void embeddedModePreservesSpecialCharactersAndDoesNotReDecryptPlaintext() {
        StringEncryptor opaqueEncryptor = new StringEncryptor() {
            @Override
            public String encrypt(String message) {
                throw new UnsupportedOperationException();
            }

            @Override
            public String decrypt(String encryptedMessage) {
                if ("opaque-cipher".equals(encryptedMessage)) {
                    return "p$1\\2ENC(literal)";
                }
                throw new EncryptionOperationNotPossibleException();
            }
        };
        DefaultPropertyResolver resolver = new DefaultPropertyResolver(opaqueEncryptor, new DefaultPropertyDetector(), new MockEnvironment(), true);
        assertThat(resolver.resolvePropertyValue("password: ENC(opaque-cipher)"))
                .isEqualTo("password: p$1\\2ENC(literal)");
    }

    @Test
    void embeddedModeSupportsCustomDelimitersIncludingIdenticalPrefixAndSuffix() {
        DefaultPropertyResolver bracketResolver = new DefaultPropertyResolver(
                ENCRYPTOR, new DefaultPropertyDetector("ENC@[", "]"), new MockEnvironment(), true);
        assertThat(bracketResolver.resolvePropertyValue("user=ENC@[enc:alice],pass=ENC@[enc:bob]"))
                .isEqualTo("user=alice,pass=bob");

        DefaultPropertyResolver symmetricResolver = new DefaultPropertyResolver(
                ENCRYPTOR, new DefaultPropertyDetector("##", "##"), new MockEnvironment(), true);
        assertThat(symmetricResolver.resolvePropertyValue("user=##enc:alice##,pass=##enc:bob##"))
                .isEqualTo("user=alice,pass=bob");
        assertThatThrownBy(() -> symmetricResolver.resolvePropertyValue("##"))
                .isInstanceOf(DecryptionException.class)
                .hasMessageContaining("unterminated encrypted fragment");
    }

    @Test
    void embeddedModeUnwrapsLazyPropertyDetectorAndPicksUpReboundDelimiters() {
        StandardEnvironment environment = new StandardEnvironment();
        DefaultLazyPropertyDetector lazyDetector = new DefaultLazyPropertyDetector(environment);
        DefaultPropertyResolver resolver = new DefaultPropertyResolver(ENCRYPTOR, lazyDetector, environment, true);

        assertThat(resolver.resolvePropertyValue("pass: ENC(enc:one)")).isEqualTo("pass: one");

        environment.getPropertySources().addLast(new MapPropertySource("custom", Map.of(
                "jasypt.encryptor.property.prefix", "ENC@[",
                "jasypt.encryptor.property.suffix", "]")));

        assertThat(resolver.resolvePropertyValue("pass: ENC@[enc:two]")).isEqualTo("pass: two");
        assertThat(resolver.resolvePropertyValue("pass: ENC(enc:one)")).isEqualTo("pass: ENC(enc:one)");
    }

    @Test
    void embeddedModeFailsOnMalformedAndUnterminatedFragments() {
        DefaultPropertyResolver resolver = embeddedResolver(new MockEnvironment());

        assertThatThrownBy(() -> resolver.resolvePropertyValue("password: ENC(enc:secret"))
                .isInstanceOf(DecryptionException.class)
                .hasMessageContaining("unterminated encrypted fragment");

        assertThatThrownBy(() -> resolver.resolvePropertyValue("password: ENC()"))
                .isInstanceOf(DecryptionException.class)
                .hasMessageContaining("empty encrypted fragment");

        assertThatThrownBy(() -> resolver.resolvePropertyValue("password: ENC(   )"))
                .isInstanceOf(DecryptionException.class)
                .hasMessageContaining("empty encrypted fragment");

        assertThatThrownBy(() -> resolver.resolvePropertyValue("ENC()"))
                .isInstanceOf(DecryptionException.class)
                .hasMessageContaining("empty encrypted fragment");

        assertThatThrownBy(() -> resolver.resolvePropertyValue("ENC(   )"))
                .isInstanceOf(DecryptionException.class)
                .hasMessageContaining("empty encrypted fragment");

        assertThatThrownBy(() -> resolver.resolvePropertyValue("username: ENC(unterminated\npassword: ENC(enc:secret)"))
                .isInstanceOf(DecryptionException.class)
                .hasMessageContaining("nested 'ENC('");

        assertThatThrownBy(() -> resolver.resolvePropertyValue("password: ENC(ENC(enc:secret))"))
                .isInstanceOf(DecryptionException.class)
                .hasMessageContaining("nested 'ENC('");

        assertThatThrownBy(() -> resolver.resolvePropertyValue("password: ENC(enc:ENC(enc:secret))"))
                .isInstanceOf(DecryptionException.class)
                .hasMessageContaining("nested 'ENC('");

        assertThatThrownBy(() -> resolver.resolvePropertyValue("ENC(enc:ENC(enc:secret))"))
                .isInstanceOf(DecryptionException.class)
                .hasMessageContaining("nested 'ENC('");
    }

    @Test
    void embeddedModeFailsDeterministicallyOnWrongPasswordWithAuthenticatedGcmEncryptor() {
        SimpleGCMConfig encryptConfig = new SimpleGCMConfig();
        encryptConfig.setSecretKeyPassword("correct-synthetic-password");
        encryptConfig.setSecretKeyIterations(1000);
        StringEncryptor encryptor = new SimpleGCMStringEncryptor(encryptConfig);
        String ciphertext = encryptor.encrypt("synthetic-redis-secret");

        SimpleGCMConfig wrongConfig = new SimpleGCMConfig();
        wrongConfig.setSecretKeyPassword("wrong-synthetic-password");
        wrongConfig.setSecretKeyIterations(1000);
        StringEncryptor wrongEncryptor = new SimpleGCMStringEncryptor(wrongConfig);

        DefaultPropertyResolver resolver = new DefaultPropertyResolver(wrongEncryptor, new DefaultPropertyDetector(), new MockEnvironment(), true);
        String yaml = "singleServerConfig:\n  password: ENC(" + ciphertext + ")\n";

        assertThatThrownBy(() -> resolver.resolvePropertyValue(yaml))
                .isInstanceOf(DecryptionException.class)
                .hasCauseInstanceOf(EncryptionOperationNotPossibleException.class)
                .hasMessageNotContaining("synthetic-redis-secret");
    }

    @Test
    void embeddedModeDoesNotLeakSecretsInFailureMessages() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("already.resolved", "super-secret-from-placeholder")
                .withProperty("secret.payload", "referenced-secret-payload");
        DefaultPropertyResolver resolver = embeddedResolver(environment);

        assertThatThrownBy(() -> resolver.resolvePropertyValue("a=ENC(enc:first-secret)&b=ENC(corrupted)"))
                .isInstanceOf(DecryptionException.class)
                .hasCauseInstanceOf(EncryptionOperationNotPossibleException.class)
                .hasMessageNotContaining("first-secret")
                .hasMessageNotContaining("corrupted");

        assertThatThrownBy(() -> resolver.resolvePropertyValue("a=${already.resolved}&b=ENC(corrupted)"))
                .isInstanceOf(DecryptionException.class)
                .hasCauseInstanceOf(EncryptionOperationNotPossibleException.class)
                .hasMessageNotContaining("super-secret-from-placeholder");

        assertThatThrownBy(() -> resolver.resolvePropertyValue("a=ENC(${secret.payload})"))
                .isInstanceOf(DecryptionException.class)
                .hasCauseInstanceOf(EncryptionOperationNotPossibleException.class)
                .hasMessageNotContaining("referenced-secret-payload");

        assertThatThrownBy(() -> resolver.resolvePropertyValue("ENC(${secret.payload})"))
                .isInstanceOf(DecryptionException.class)
                .hasCauseInstanceOf(EncryptionOperationNotPossibleException.class)
                .hasMessageNotContaining("referenced-secret-payload");

        assertThatThrownBy(() -> resolver.resolvePropertyValue("a=ENC(enc:first-secret)&b=ENC(unterminated"))
                .isInstanceOf(DecryptionException.class)
                .hasMessageContaining("unterminated encrypted fragment")
                .hasMessageNotContaining("first-secret");
    }

    @Test
    void embeddedModeRejectsCustomDetectorAndDefaultDetectorSubclassesWhilePreservingDefaultMode() {
        EncryptablePropertyDetector customDetector = new EncryptablePropertyDetector() {
            @Override
            public boolean isEncrypted(String property) {
                return property != null && property.startsWith("CUSTOM:");
            }

            @Override
            public String unwrapEncryptedValue(String property) {
                return property.substring("CUSTOM:".length());
            }
        };

        DefaultPropertyDetector customSubclass = new DefaultPropertyDetector() {
            @Override
            public boolean isEncrypted(String property) {
                return false;
            }
        };

        DefaultPropertyResolver defaultResolver = new DefaultPropertyResolver(ENCRYPTOR, customDetector, new MockEnvironment(), false);
        assertThat(defaultResolver.resolvePropertyValue("CUSTOM:enc:secret")).isEqualTo("secret");

        DefaultPropertyResolver defaultSubclassResolver = new DefaultPropertyResolver(ENCRYPTOR, customSubclass, new MockEnvironment(), false);
        assertThat(defaultSubclassResolver.resolvePropertyValue("ENC(enc:secret)")).isEqualTo("ENC(enc:secret)");

        DefaultPropertyResolver embedded = new DefaultPropertyResolver(ENCRYPTOR, customDetector, new MockEnvironment(), true);
        assertThatThrownBy(() -> embedded.resolvePropertyValue("prefix CUSTOM:enc:secret"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DefaultPropertyDetector");

        DefaultPropertyResolver embeddedSubclass = new DefaultPropertyResolver(ENCRYPTOR, customSubclass, new MockEnvironment(), true);
        assertThatThrownBy(() -> embeddedSubclass.resolvePropertyValue("ENC(enc:secret)"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DefaultPropertyDetector");

        DefaultLazyPropertyDetector customLazySubclass = new DefaultLazyPropertyDetector(new StandardEnvironment()) {
            @Override
            public boolean isEncrypted(String property) {
                return false;
            }
        };
        DefaultPropertyResolver defaultLazySubclassResolver = new DefaultPropertyResolver(ENCRYPTOR, customLazySubclass, new MockEnvironment(), false);
        assertThat(defaultLazySubclassResolver.resolvePropertyValue("ENC(enc:secret)")).isEqualTo("ENC(enc:secret)");
        DefaultPropertyResolver embeddedLazySubclass = new DefaultPropertyResolver(ENCRYPTOR, customLazySubclass, new MockEnvironment(), true);
        assertThatThrownBy(() -> embeddedLazySubclass.resolvePropertyValue("ENC(enc:secret)"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DefaultPropertyDetector");

        DefaultListableBeanFactory beanFactory = new DefaultListableBeanFactory();
        beanFactory.registerSingleton("customDetector", customDetector);
        DefaultLazyPropertyDetector lazyCustomDetector = new DefaultLazyPropertyDetector(
                new StandardEnvironment(), "customDetector", true, beanFactory);
        DefaultPropertyResolver embeddedLazy = new DefaultPropertyResolver(ENCRYPTOR, lazyCustomDetector, new MockEnvironment(), true);
        assertThatThrownBy(() -> embeddedLazy.resolvePropertyValue("prefix CUSTOM:enc:secret"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DefaultPropertyDetector");
    }

    @Test
    void embeddedModeRejectsEmptyPrefixOrSuffixWhilePreservingDefaultMode() {
        DefaultPropertyDetector emptySuffixDetector = new DefaultPropertyDetector("ENC://", "");
        DefaultPropertyResolver defaultResolver = new DefaultPropertyResolver(ENCRYPTOR, emptySuffixDetector, new MockEnvironment(), false);
        assertThat(defaultResolver.resolvePropertyValue("ENC://enc:secret")).isEqualTo("secret");

        DefaultPropertyResolver embeddedEmptySuffix = new DefaultPropertyResolver(ENCRYPTOR, emptySuffixDetector, new MockEnvironment(), true);
        assertThatThrownBy(() -> embeddedEmptySuffix.resolvePropertyValue("password: ENC://enc:secret"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("non-empty prefix and suffix");

        DefaultPropertyResolver embeddedEmptyPrefix = new DefaultPropertyResolver(
                ENCRYPTOR, new DefaultPropertyDetector("", ")"), new MockEnvironment(), true);
        assertThatThrownBy(() -> embeddedEmptyPrefix.resolvePropertyValue("password: enc:secret)"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("non-empty prefix and suffix");
    }

    @Test
    void lazyResolverRebindsDecryptEmbeddedWhenPropertySourcesChange() {
        StandardEnvironment environment = new StandardEnvironment();
        DefaultLazyPropertyDetector detector = new DefaultLazyPropertyDetector(environment);
        DefaultLazyPropertyResolver lazyResolver = new DefaultLazyPropertyResolver(detector, ENCRYPTOR, environment, environment);

        String config = "password: ENC(enc:secret)";
        assertThat(lazyResolver.resolvePropertyValue(config)).isEqualTo(config);

        environment.getPropertySources().addLast(new MapPropertySource("app", Map.of(
                "jasypt.encryptor.property.decrypt-embedded", "true")));
        assertThat(lazyResolver.resolvePropertyValue(config)).isEqualTo("password: secret");

        environment.getPropertySources().remove("app");
        assertThat(lazyResolver.resolvePropertyValue(config)).isEqualTo(config);
    }

    private static DefaultPropertyResolver resolver(Environment environment) {
        return new DefaultPropertyResolver(ENCRYPTOR, new DefaultPropertyDetector(), environment);
    }

    private static DefaultPropertyResolver embeddedResolver(Environment environment) {
        return new DefaultPropertyResolver(ENCRYPTOR, new DefaultPropertyDetector(), environment, true);
    }
}
