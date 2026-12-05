package com.ulisesbocchio.jasyptspringboot.resolver;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyFilter;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyResolver;
import com.ulisesbocchio.jasyptspringboot.detector.DefaultPropertyDetector;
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
    }

    private static DefaultPropertyResolver resolver(Environment environment) {
        return new DefaultPropertyResolver(ENCRYPTOR, new DefaultPropertyDetector(), environment);
    }
}
