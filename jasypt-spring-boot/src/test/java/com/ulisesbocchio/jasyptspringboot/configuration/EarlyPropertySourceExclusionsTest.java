package com.ulisesbocchio.jasyptspringboot.configuration;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySource;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySourceConverter;
import com.ulisesbocchio.jasyptspringboot.InterceptionMode;
import com.ulisesbocchio.jasyptspringboot.environment.StandardEncryptableEnvironment;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.core.env.CompositePropertySource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EarlyPropertySourceExclusionsTest {

    @Test
    void respectsIndexedExclusionsAndSourcePrecedenceBeforeAndAfterConversion() {
        StandardEnvironment environment = new StandardEnvironment();
        ExcludedSource excluded = new ExcludedSource("excluded", Map.of("value", "ENC(not-ciphertext)"));
        IncludedSource included = new IncludedSource("included", Map.of("value", "lower"));
        environment.getPropertySources().addFirst(included);
        environment.getPropertySources().addFirst(excluded);
        environment.getPropertySources().addFirst(new MapPropertySource("settings", Map.of(
                "jasypt.encryptor.early", true,
                "jasypt.encryptor.skip-property-sources[0]", ExcludedSource.class.getName())));
        ConfigurationPropertySources.attach(environment);
        PropertySource<?> configuration = environment.getPropertySources().get("configurationProperties");

        new EarlyEncryptablePropertySourcesEnvironmentPostProcessor().postProcessEnvironment(environment, null);

        assertThat(environment.getPropertySources().get("excluded")).isSameAs(excluded);
        assertThat(environment.getPropertySources().get("included")).isInstanceOf(EncryptablePropertySource.class);
        assertThat(environment.getPropertySources().get("configurationProperties")).isSameAs(configuration);
        assertThat(environment.getProperty("value")).isEqualTo("ENC(not-ciphertext)");

        converter(List.of(EncryptablePropertySourceConverter.getPropertiesClass(ExcludedSource.class.getName())))
                .convertPropertySources(environment.getPropertySources());
        assertThat(environment.getPropertySources().get("excluded")).isSameAs(excluded);
        assertThat(environment.getProperty("value")).isEqualTo("ENC(not-ciphertext)");
    }

    @Test
    void keepsBuilderExclusionsInAnAlreadyEncryptableEnvironment() {
        StandardEncryptableEnvironment environment = StandardEncryptableEnvironment.builder()
                .skipPropertySourceClasses(List.of(
                        EncryptablePropertySourceConverter.getPropertiesClass(ExcludedSource.class.getName())))
                .build();
        ExcludedSource excluded = new ExcludedSource("excluded", Map.of("value", "ENC(not-ciphertext)"));
        environment.getPropertySources().addFirst(excluded);
        environment.getPropertySources().addFirst(new MapPropertySource("settings",
                Map.of("jasypt.encryptor.early", true)));

        new EarlyEncryptablePropertySourcesEnvironmentPostProcessor().postProcessEnvironment(environment, null);

        assertThat(environment.getPropertySources().get("excluded")).isSameAs(excluded);
        assertThat(environment.getProperty("value")).isEqualTo("ENC(not-ciphertext)");
    }

    @Test
    void higherPrecedenceCommaSeparatedExclusionsWin() {
        StandardEnvironment environment = new StandardEnvironment();
        ExcludedSource excluded = new ExcludedSource("excluded", Map.of());
        IncludedSource included = new IncludedSource("included", Map.of());
        environment.getPropertySources().addFirst(included);
        environment.getPropertySources().addFirst(excluded);
        environment.getPropertySources().addFirst(new MapPropertySource("lower-settings", Map.of(
                "jasypt.encryptor.skip-property-sources", IncludedSource.class.getName())));
        environment.getPropertySources().addFirst(new MapPropertySource("higher-settings", Map.of(
                "jasypt.encryptor.early", true,
                "jasypt.encryptor.skip-property-sources",
                ExcludedSource.class.getName() + ",org.springframework.core.env.PropertySource$StubPropertySource")));

        new EarlyEncryptablePropertySourcesEnvironmentPostProcessor().postProcessEnvironment(environment, null);

        assertThat(environment.getPropertySources().get("excluded")).isSameAs(excluded);
        assertThat(environment.getPropertySources().get("included")).isInstanceOf(EncryptablePropertySource.class);
    }

    @Test
    void respectsProxyPropertySourcesModeDuringEarlyWrapping() {
        StandardEnvironment environment = new StandardEnvironment();
        ExcludedSource excluded = new ExcludedSource("excluded", Map.of("value", "ENC(not-ciphertext)"));
        IncludedSource included = new IncludedSource("included", Map.of("value", "plain"));
        environment.getPropertySources().addFirst(included);
        environment.getPropertySources().addFirst(excluded);
        environment.getPropertySources().addFirst(new MapPropertySource("settings", Map.of(
                "jasypt.encryptor.early", true,
                "jasypt.encryptor.proxy-property-sources", true,
                "jasypt.encryptor.skip-property-sources", ExcludedSource.class.getName())));

        new EarlyEncryptablePropertySourcesEnvironmentPostProcessor().postProcessEnvironment(environment, null);

        assertThat(environment.getPropertySources().get("excluded")).isSameAs(excluded);
        PropertySource<?> converted = environment.getPropertySources().get("included");
        assertThat(converted).isInstanceOf(EncryptablePropertySource.class);
        assertThat(AopUtils.isAopProxy(converted)).isTrue();
    }

    @Test
    void doesNotUnwrapPreexistingEncryptableSourcesForLateExclusions() {
        StandardEnvironment environment = new StandardEnvironment();
        PropertySource<?> wrapped = converter(List.of()).makeEncryptable(
                new ExcludedSource("already-wrapped", Map.of("value", "plain")));
        environment.getPropertySources().addFirst(wrapped);
        environment.getPropertySources().addFirst(new MapPropertySource("settings", Map.of(
                "jasypt.encryptor.early", true,
                "jasypt.encryptor.skip-property-sources", ExcludedSource.class.getName())));

        new EarlyEncryptablePropertySourcesEnvironmentPostProcessor().postProcessEnvironment(environment, null);

        assertThat(environment.getPropertySources().get("already-wrapped")).isSameAs(wrapped);
    }

    @Test
    void bindsFromOriginalSourcesWithoutInvokingExistingResolvers() {
        StandardEnvironment environment = new StandardEnvironment();
        ExcludedSource excluded = new ExcludedSource("excluded", Map.of("value", "ENC(not-ciphertext)"));
        PropertySource<?> settings = new EncryptablePropertySourceConverter(InterceptionMode.WRAPPER, List.of(),
                value -> { throw new AssertionError("resolver must not be initialized"); }, (source, name) -> true)
                .makeEncryptable(new MapPropertySource("wrapped-settings", Map.of(
                        "jasypt.encryptor.skip-property-sources", ExcludedSource.class.getName())));
        environment.getPropertySources().addFirst(excluded);
        environment.getPropertySources().addFirst(settings);
        environment.getPropertySources().addFirst(new MapPropertySource("early", Map.of("jasypt.encryptor.early", true)));

        new EarlyEncryptablePropertySourcesEnvironmentPostProcessor().postProcessEnvironment(environment, null);

        assertThat(environment.getPropertySources().get("excluded")).isSameAs(excluded);
        assertThat(environment.getPropertySources().get("wrapped-settings")).isSameAs(settings);
    }

    @Test
    void unwrapsNestedEncryptableChildrenInsideCompositePropertySourceWithoutInvokingResolvers() {
        StandardEnvironment environment = new StandardEnvironment();
        ExcludedSource excluded = new ExcludedSource("excluded", Map.of("value", "ENC(not-ciphertext)"));
        IncludedSource included = new IncludedSource("included", Map.of("value", "plain"));
        PropertySource<?> wrappedChild = new EncryptablePropertySourceConverter(InterceptionMode.WRAPPER, List.of(),
                value -> { throw new AssertionError("nested child resolver must not be invoked"); }, (source, name) -> true)
                .makeEncryptable(new MapPropertySource("wrapped-child", Map.of(
                        "jasypt.encryptor.skip-property-sources", ExcludedSource.class.getName())));
        CompositePropertySource composite = new CompositePropertySource("composite-settings");
        composite.addPropertySource(wrappedChild);

        environment.getPropertySources().addFirst(included);
        environment.getPropertySources().addFirst(excluded);
        environment.getPropertySources().addFirst(composite);
        environment.getPropertySources().addFirst(new MapPropertySource("early", Map.of("jasypt.encryptor.early", true)));

        new EarlyEncryptablePropertySourcesEnvironmentPostProcessor().postProcessEnvironment(environment, null);

        assertThat(environment.getPropertySources().get("excluded")).isSameAs(excluded);
        assertThat(environment.getPropertySources().get("included")).isInstanceOf(EncryptablePropertySource.class);
        assertThat(composite.getPropertySources()).containsExactly(wrappedChild);
    }

    @Test
    void preservesEncryptedOrResolverExposedEarlyFlagInPreWrappedSources() {
        StandardEnvironment encryptedFlagEnv = new StandardEnvironment();
        IncludedSource included = new IncludedSource("included", Map.of("value", "plain"));
        PropertySource<?> prewrappedEncrypted = new EncryptablePropertySourceConverter(InterceptionMode.WRAPPER, List.of(),
                value -> "ENC(true-cipher)".equals(value) ? "true" : value, (source, name) -> true)
                .makeEncryptable(new MapPropertySource("prewrapped-early", Map.of(
                        "jasypt.encryptor.early", "ENC(true-cipher)")));
        encryptedFlagEnv.getPropertySources().addFirst(included);
        encryptedFlagEnv.getPropertySources().addFirst(prewrappedEncrypted);

        new EarlyEncryptablePropertySourcesEnvironmentPostProcessor().postProcessEnvironment(encryptedFlagEnv, null);

        assertThat(encryptedFlagEnv.getPropertySources().get("included")).isInstanceOf(EncryptablePropertySource.class);

        StandardEnvironment overrideFlagEnv = new StandardEnvironment();
        IncludedSource included2 = new IncludedSource("included", Map.of("value", "plain"));
        PropertySource<?> prewrappedOverride = new EncryptablePropertySourceConverter(InterceptionMode.WRAPPER, List.of(),
                value -> "false".equals(value) ? "true" : value, (source, name) -> true)
                .makeEncryptable(new MapPropertySource("prewrapped-override", Map.of(
                        "jasypt.encryptor.early", "false")));
        overrideFlagEnv.getPropertySources().addFirst(included2);
        overrideFlagEnv.getPropertySources().addFirst(prewrappedOverride);

        new EarlyEncryptablePropertySourcesEnvironmentPostProcessor().postProcessEnvironment(overrideFlagEnv, null);

        assertThat(overrideFlagEnv.getPropertySources().get("included")).isInstanceOf(EncryptablePropertySource.class);
    }

    @Test
    void resolvesEarlyFlagPlaceholderTargetingPreWrappedSource() {
        // Plain false in pre-wrapped source -> skips early wrapping without conversion failure
        StandardEnvironment falseEnv = new StandardEnvironment();
        IncludedSource includedFalse = new IncludedSource("included", Map.of("value", "plain"));
        PropertySource<?> prewrappedFalse = converter(List.of())
                .makeEncryptable(new MapPropertySource("prewrapped-switch", Map.of("switch", "false")));
        falseEnv.getPropertySources().addFirst(includedFalse);
        falseEnv.getPropertySources().addFirst(prewrappedFalse);
        falseEnv.getPropertySources().addFirst(new MapPropertySource("ordinary", Map.of(
                "jasypt.encryptor.early", "${switch}")));

        new EarlyEncryptablePropertySourcesEnvironmentPostProcessor().postProcessEnvironment(falseEnv, null);

        assertThat(falseEnv.getPropertySources().get("included")).isSameAs(includedFalse);

        // Plain true in pre-wrapped source -> enables early wrapping
        StandardEnvironment trueEnv = new StandardEnvironment();
        IncludedSource includedTrue = new IncludedSource("included", Map.of("value", "plain"));
        PropertySource<?> prewrappedTrue = converter(List.of())
                .makeEncryptable(new MapPropertySource("prewrapped-switch", Map.of("switch", "true")));
        trueEnv.getPropertySources().addFirst(includedTrue);
        trueEnv.getPropertySources().addFirst(prewrappedTrue);
        trueEnv.getPropertySources().addFirst(new MapPropertySource("ordinary", Map.of(
                "jasypt.encryptor.early", "${switch}")));

        new EarlyEncryptablePropertySourcesEnvironmentPostProcessor().postProcessEnvironment(trueEnv, null);

        assertThat(trueEnv.getPropertySources().get("included")).isInstanceOf(EncryptablePropertySource.class);

        // Encrypted true in pre-wrapped source -> decrypts through wrapper and enables early wrapping
        StandardEnvironment encryptedEnv = new StandardEnvironment();
        IncludedSource includedEncrypted = new IncludedSource("included", Map.of("value", "plain"));
        PropertySource<?> prewrappedEncrypted = new EncryptablePropertySourceConverter(InterceptionMode.WRAPPER, List.of(),
                value -> "ENC(true-cipher)".equals(value) ? "true" : value, (source, name) -> true)
                .makeEncryptable(new MapPropertySource("prewrapped-switch", Map.of("switch", "ENC(true-cipher)")));
        encryptedEnv.getPropertySources().addFirst(includedEncrypted);
        encryptedEnv.getPropertySources().addFirst(prewrappedEncrypted);
        encryptedEnv.getPropertySources().addFirst(new MapPropertySource("ordinary", Map.of(
                "jasypt.encryptor.early", "${switch}")));

        new EarlyEncryptablePropertySourcesEnvironmentPostProcessor().postProcessEnvironment(encryptedEnv, null);

        assertThat(encryptedEnv.getPropertySources().get("included")).isInstanceOf(EncryptablePropertySource.class);

        // Custom placeholder prefix (e.g. %{switch}) honors live environment placeholder configuration
        StandardEnvironment customPrefixEnv = new StandardEnvironment();
        customPrefixEnv.setPlaceholderPrefix("%{");
        IncludedSource includedCustom = new IncludedSource("included", Map.of("value", "plain"));
        PropertySource<?> prewrappedCustom = converter(List.of())
                .makeEncryptable(new MapPropertySource("prewrapped-switch", Map.of("switch", "true")));
        customPrefixEnv.getPropertySources().addFirst(includedCustom);
        customPrefixEnv.getPropertySources().addFirst(prewrappedCustom);
        customPrefixEnv.getPropertySources().addFirst(new MapPropertySource("ordinary", Map.of(
                "jasypt.encryptor.early", "%{switch}")));

        new EarlyEncryptablePropertySourcesEnvironmentPostProcessor().postProcessEnvironment(customPrefixEnv, null);

        assertThat(customPrefixEnv.getPropertySources().get("included")).isInstanceOf(EncryptablePropertySource.class);
    }

    @Test
    void doesNotRemoveAnEarlyWrapperWhenAnExclusionArrivesLater() {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new ExcludedSource("remote", Map.of("value", "plain")));
        environment.getPropertySources().addFirst(new MapPropertySource("early", Map.of("jasypt.encryptor.early", true)));
        new EarlyEncryptablePropertySourcesEnvironmentPostProcessor().postProcessEnvironment(environment, null);
        PropertySource<?> earlyWrapper = environment.getPropertySources().get("remote");

        converter(List.of(EncryptablePropertySourceConverter.getPropertiesClass(ExcludedSource.class.getName())))
                .convertPropertySources(environment.getPropertySources());

        assertThat(earlyWrapper).isInstanceOf(EncryptablePropertySource.class);
        assertThat(environment.getPropertySources().get("remote")).isSameAs(earlyWrapper);
    }

    @Test
    void rejectsInvalidExclusionClasses() {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("settings", Map.of(
                "jasypt.encryptor.early", true,
                "jasypt.encryptor.skip-property-sources", "java.lang.String")));

        assertThatThrownBy(() -> new EarlyEncryptablePropertySourcesEnvironmentPostProcessor()
                .postProcessEnvironment(environment, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("java.lang.String");
    }

    private static EncryptablePropertySourceConverter converter(List<Class<PropertySource<?>>> exclusions) {
        return new EncryptablePropertySourceConverter(InterceptionMode.WRAPPER, exclusions,
                value -> value, (source, name) -> true);
    }

    private static class ExcludedSource extends MapPropertySource {
        ExcludedSource(String name, Map<String, Object> source) {
            super(name, source);
        }
    }

    private static class IncludedSource extends MapPropertySource {
        IncludedSource(String name, Map<String, Object> source) {
            super(name, source);
        }
    }
}
