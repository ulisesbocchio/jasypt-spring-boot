package com.ulisesbocchio.jasyptspringboot.configuration;

import com.ulisesbocchio.jasyptspringboot.encryptor.DefaultLazyEncryptor;
import com.ulisesbocchio.jasyptspringboot.wrapper.EncryptableMapPropertySourceWrapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.bootstrap.DefaultBootstrapContext;
import org.springframework.boot.context.properties.bind.BindHandler;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver;
import org.springframework.boot.context.properties.source.ConfigurationPropertyName;
import org.springframework.boot.context.properties.source.ConfigurationPropertySource;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class EarlyEncryptablePropertiesBindHandlerTest {

    @Test
    void bootstrapRegistryInitializerRegistersHandlerIfAbsent() {
        DefaultBootstrapContext context = new DefaultBootstrapContext();
        new EarlyEncryptablePropertiesBootstrapRegistryInitializer().initialize(context);

        assertThat(context.get(BindHandler.class)).isInstanceOf(EarlyEncryptablePropertiesBindHandler.class);

        BindHandler custom = new BindHandler() {};
        DefaultBootstrapContext customContext = new DefaultBootstrapContext();
        customContext.register(BindHandler.class, ctx -> custom);
        new EarlyEncryptablePropertiesBootstrapRegistryInitializer().initialize(customContext);

        assertThat(customContext.get(BindHandler.class)).isSameAs(custom);
    }

    @Test
    void remainsInertWhenEarlyIsNotEnabled() {
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().addFirst(new MapPropertySource("settings", Map.of(
                "jasypt.encryptor.password", "password")));
        String encrypted = new DefaultLazyEncryptor(env).encrypt("nacos-secret");
        env.getPropertySources().addFirst(new MapPropertySource("app", Map.of(
                "vendor.config.password", "ENC(" + encrypted + ")")));

        Binder binder = new Binder(ConfigurationPropertySources.from(env.getPropertySources()));
        String bound = binder.bind("vendor.config.password", Bindable.of(String.class),
                new EarlyEncryptablePropertiesBindHandler()).get();

        assertThat(bound).isEqualTo("ENC(" + encrypted + ")");
    }

    @Test
    void decryptsConfigDataBootstrapPropertiesWhenEarlyIsEnabled() {
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().addFirst(new MapPropertySource("settings", Map.of(
                "jasypt.encryptor.password", "password",
                "jasypt.encryptor.early", "true")));
        String encrypted = new DefaultLazyEncryptor(env).encrypt("nacos-secret");
        env.getPropertySources().addFirst(new MapPropertySource("app", Map.of(
                "vendor.config.username", "alice",
                "vendor.config.password", "ENC(" + encrypted + ")")));

        Binder binder = new Binder(ConfigurationPropertySources.from(env.getPropertySources()));
        VendorProps props = binder.bind("vendor.config", Bindable.of(VendorProps.class),
                new EarlyEncryptablePropertiesBindHandler()).get();

        assertThat(props.getUsername()).isEqualTo("alice");
        assertThat(props.getPassword()).isEqualTo("nacos-secret");
    }

    @Test
    void preservesPropertySourcePrecedenceWhenHigherSourceOverridesPasswordAndEarly() {
        StandardEnvironment lowEnv = new StandardEnvironment();
        lowEnv.getPropertySources().addFirst(new MapPropertySource("low", Map.of(
                "jasypt.encryptor.password", "low-password")));
        StandardEnvironment highEnv = new StandardEnvironment();
        highEnv.getPropertySources().addFirst(new MapPropertySource("high", Map.of(
                "jasypt.encryptor.password", "high-password")));
        String encryptedWithHigh = new DefaultLazyEncryptor(highEnv).encrypt("from-high");

        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().addLast(new MapPropertySource("high", Map.of(
                "jasypt.encryptor.password", "high-password",
                "jasypt.encryptor.early", "true",
                "vendor.config.password", "ENC(" + encryptedWithHigh + ")")));
        env.getPropertySources().addLast(new MapPropertySource("low", Map.of(
                "jasypt.encryptor.password", "low-password",
                "jasypt.encryptor.early", "false")));

        Binder binder = new Binder(ConfigurationPropertySources.from(env.getPropertySources()));
        String bound = binder.bind("vendor.config.password", Bindable.of(String.class),
                new EarlyEncryptablePropertiesBindHandler()).get();

        assertThat(bound).isEqualTo("from-high");

        // Higher-precedence early=false overrides lower-precedence early=true.
        StandardEnvironment disabledEnv = new StandardEnvironment();
        disabledEnv.getPropertySources().addLast(new MapPropertySource("high", Map.of(
                "jasypt.encryptor.early", "false",
                "vendor.config.password", "ENC(" + encryptedWithHigh + ")")));
        disabledEnv.getPropertySources().addLast(new MapPropertySource("low", Map.of(
                "jasypt.encryptor.password", "high-password",
                "jasypt.encryptor.early", "true")));

        Binder disabledBinder = new Binder(ConfigurationPropertySources.from(disabledEnv.getPropertySources()));
        String disabledBound = disabledBinder.bind("vendor.config.password", Bindable.of(String.class),
                new EarlyEncryptablePropertiesBindHandler()).get();

        assertThat(disabledBound).isEqualTo("ENC(" + encryptedWithHigh + ")");
    }

    @Test
    void handlesSystemEnvironmentAndCustomConfigurationPropertySourceNamesWithoutError() {
        StandardEnvironment keyEnv = new StandardEnvironment();
        keyEnv.getPropertySources().addFirst(new MapPropertySource("k", Map.of(
                "jasypt.encryptor.password", "env-pass")));
        String encrypted = new DefaultLazyEncryptor(keyEnv).encrypt("from-env-key");

        // Custom ConfigurationPropertySource (underlying source is NOT a Spring PropertySource)
        Map<String, Object> backing = Map.of(
                "jasypt.encryptor.password", "env-pass",
                "jasypt.encryptor.early", "true",
                "vendor.config.password", "ENC(" + encrypted + ")");
        ConfigurationPropertySource customSource = new MapConfigurationPropertySource(backing);

        Binder customBinder = new Binder(List.of(customSource));
        String boundCustom = customBinder.bind("vendor.config.password", Bindable.of(String.class),
                new EarlyEncryptablePropertiesBindHandler()).get();
        assertThat(boundCustom).isEqualTo("from-env-key");

        // SystemEnvironmentPropertySource with uppercase env var name
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().addFirst(new SystemEnvironmentPropertySource("sysEnv", Map.of(
                "JASYPT_ENCRYPTOR_PASSWORD", "env-pass",
                "JASYPT_ENCRYPTOR_EARLY", "true")));
        env.getPropertySources().addFirst(new MapPropertySource("app", Map.of(
                "vendor.config.password", "ENC(" + encrypted + ")")));

        Binder envBinder = new Binder(ConfigurationPropertySources.from(env.getPropertySources()));
        String boundEnv = envBinder.bind("vendor.config.password", Bindable.of(String.class),
                new EarlyEncryptablePropertiesBindHandler()).get();
        assertThat(boundEnv).isEqualTo("from-env-key");
    }

    @Test
    void excludesJasyptEncryptorPropertiesAndHonorsConfiguredPropertyFilter() {
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().addFirst(new MapPropertySource("settings", Map.of(
                "jasypt.encryptor.password", "password",
                "jasypt.encryptor.early", "true",
                "jasypt.encryptor.property.filter.exclude-names[0]", "^excluded\\..*")));
        String encrypted = new DefaultLazyEncryptor(env).encrypt("real-secret");
        env.getPropertySources().addFirst(new MapPropertySource("app", Map.of(
                "jasypt.encryptor.custom-tag", "ENC(not-encrypted)",
                "excluded.secret", "ENC(" + encrypted + ")",
                "included.secret", "ENC(" + encrypted + ")")));

        Binder binder = new Binder(ConfigurationPropertySources.from(env.getPropertySources()));
        EarlyEncryptablePropertiesBindHandler handler = new EarlyEncryptablePropertiesBindHandler();

        assertThat(binder.bind("jasypt.encryptor.custom-tag", Bindable.of(String.class), handler).get())
                .isEqualTo("ENC(not-encrypted)");
        assertThat(binder.bind("excluded.secret", Bindable.of(String.class), handler).get())
                .isEqualTo("ENC(" + encrypted + ")");
        assertThat(binder.bind("included.secret", Bindable.of(String.class), handler).get())
                .isEqualTo("real-secret");
    }

    @Test
    void honorsDecryptEmbeddedAndRefreshesWhenNewSourcesArriveMidBootstrap() {
        StandardEnvironment keyEnv = new StandardEnvironment();
        keyEnv.getPropertySources().addFirst(new MapPropertySource("k", Map.of(
                "jasypt.encryptor.password", "late-password")));
        String encrypted = new DefaultLazyEncryptor(keyEnv).encrypt("embedded-pw");

        EarlyEncryptablePropertiesBindHandler handler = new EarlyEncryptablePropertiesBindHandler();
        List<ConfigurationPropertySource> dynamicSources = new ArrayList<>();
        ConfigurationPropertySources.from(new MapPropertySource("initial", Map.of(
                "jasypt.encryptor.early", "true",
                "jasypt.encryptor.property.decrypt-embedded", "true",
                "vendor.config.dsn", "redis://user:ENC(" + encrypted + ")@localhost:6379"))).forEach(dynamicSources::add);

        // Later ConfigData source arrives carrying the password
        ConfigurationPropertySources.from(new MapPropertySource("late-secret", Map.of(
                "jasypt.encryptor.password", "late-password"))).forEach(dynamicSources::add);

        Binder binder = new Binder(dynamicSources);
        String dsn = binder.bind("vendor.config.dsn", Bindable.of(String.class), handler).get();
        assertThat(dsn).isEqualTo("redis://user:embedded-pw@localhost:6379");

        // Adding another higher-precedence source mid-bootstrap invalidates the cached snapshot cleanly.
        StandardEnvironment secondKeyEnv = new StandardEnvironment();
        secondKeyEnv.getPropertySources().addFirst(new MapPropertySource("k2", Map.of(
                "jasypt.encryptor.password", "newer-password")));
        String newerEncrypted = new DefaultLazyEncryptor(secondKeyEnv).encrypt("rotated-pw");

        List<ConfigurationPropertySource> updatedSources = new ArrayList<>();
        ConfigurationPropertySources.from(new MapPropertySource("override", Map.of(
                "jasypt.encryptor.password", "newer-password",
                "vendor.config.dsn", "redis://user:ENC(" + newerEncrypted + ")@localhost:6379"))).forEach(updatedSources::add);
        updatedSources.addAll(dynamicSources);

        String updatedDsn = new Binder(updatedSources).bind("vendor.config.dsn", Bindable.of(String.class), handler).get();
        assertThat(updatedDsn).isEqualTo("redis://user:rotated-pw@localhost:6379");
    }

    @Test
    void doesNotDoubleDecryptAlreadyWrappedEncryptablePropertySource() {
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().addFirst(new MapPropertySource("settings", Map.of(
                "jasypt.encryptor.password", "password",
                "jasypt.encryptor.early", "true")));
        // Already-wrapped source returns plaintext that literally looks like ENC(...)
        MapPropertySource raw = new MapPropertySource("wrapped", Map.of("vendor.config.password", "already-plain"));
        EncryptableMapPropertySourceWrapper wrapped = new EncryptableMapPropertySourceWrapper(
                raw, v -> "ENC(literal-plaintext-not-ciphertext)", (s, n) -> true);
        env.getPropertySources().addFirst(wrapped);

        Binder binder = new Binder(ConfigurationPropertySources.from(env.getPropertySources()));
        String bound = binder.bind("vendor.config.password", Bindable.of(String.class),
                new EarlyEncryptablePropertiesBindHandler()).get();

        assertThat(bound).isEqualTo("ENC(literal-plaintext-not-ciphertext)");
    }

    @Test
    void unescapesDecryptedPlaceholderLiteralsInEmbeddedModeWithoutExpandingThem() {
        StandardEnvironment keyEnv = new StandardEnvironment();
        keyEnv.getPropertySources().addFirst(new MapPropertySource("k", Map.of(
                "jasypt.encryptor.password", "password")));
        String encLiteral = new DefaultLazyEncryptor(keyEnv).encrypt("${literal}");

        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().addFirst(new MapPropertySource("app", Map.of(
                "jasypt.encryptor.password", "password",
                "jasypt.encryptor.early", "true",
                "jasypt.encryptor.property.decrypt-embedded", "true",
                "literal", "SHOULD_NOT_EXPAND",
                "vendor.config.whole", "ENC(" + encLiteral + ")",
                "vendor.config.embedded", "prefix-ENC(" + encLiteral + ")-suffix")));

        Binder binder = new Binder(
                ConfigurationPropertySources.from(env.getPropertySources()),
                new PropertySourcesPlaceholdersResolver(env));
        EarlyEncryptablePropertiesBindHandler handler = new EarlyEncryptablePropertiesBindHandler();

        assertThat(binder.bind("vendor.config.whole", Bindable.of(String.class), handler).get())
                .isEqualTo("${literal}");
        assertThat(binder.bind("vendor.config.embedded", Bindable.of(String.class), handler).get())
                .isEqualTo("prefix-${literal}-suffix");
    }

    @Test
    void resolvesPlaceholdersBeforeEvaluatingEarlyFlag() {
        StandardEnvironment keyEnv = new StandardEnvironment();
        keyEnv.getPropertySources().addFirst(new MapPropertySource("k", Map.of(
                "jasypt.encryptor.password", "password")));
        String encrypted = new DefaultLazyEncryptor(keyEnv).encrypt("from-placeholder-early");

        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().addFirst(new MapPropertySource("app", Map.of(
                "jasypt.encryptor.password", "password",
                "jasypt.encryptor.early", "${ENABLE_EARLY:true}",
                "vendor.config.password", "ENC(" + encrypted + ")")));

        Binder binder = new Binder(ConfigurationPropertySources.from(env.getPropertySources()));
        String bound = binder.bind("vendor.config.password", Bindable.of(String.class),
                new EarlyEncryptablePropertiesBindHandler()).get();
        assertThat(bound).isEqualTo("from-placeholder-early");

        // Explicit ENABLE_EARLY=false overrides the default and keeps early binding inert
        env.getPropertySources().addFirst(new MapPropertySource("override", Map.of("ENABLE_EARLY", "false")));
        Binder disabledBinder = new Binder(ConfigurationPropertySources.from(env.getPropertySources()));
        String boundDisabled = disabledBinder.bind("vendor.config.password", Bindable.of(String.class),
                new EarlyEncryptablePropertiesBindHandler()).get();
        assertThat(boundDisabled).isEqualTo("ENC(" + encrypted + ")");
    }

    @Test
    void preservesFilterExclusionDuringReferencedPropertyLookups() {
        StandardEnvironment keyEnv = new StandardEnvironment();
        keyEnv.getPropertySources().addFirst(new MapPropertySource("k", Map.of(
                "jasypt.encryptor.password", "password")));
        String encrypted = new DefaultLazyEncryptor(keyEnv).encrypt("must-stay-encrypted");

        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().addFirst(new MapPropertySource("app", Map.of(
                "jasypt.encryptor.password", "password",
                "jasypt.encryptor.early", "true",
                "jasypt.encryptor.property.decrypt-embedded", "true",
                "jasypt.encryptor.property.filter.exclude-names[0]", "^excluded\\..*",
                "excluded.secret", "ENC(" + encrypted + ")",
                "included.alias", "${excluded.secret}")));

        EarlyEncryptablePropertiesBindHandler handler = new EarlyEncryptablePropertiesBindHandler();

        // Plain Binder (unresolved template reaches handler)
        Binder plainBinder = new Binder(ConfigurationPropertySources.from(env.getPropertySources()));
        assertThat(plainBinder.bind("included.alias", Bindable.of(String.class), handler).get())
                .isEqualTo("${excluded.secret}");

        // Placeholder-resolving Binder (Spring Boot ConfigData path: resolves ${excluded.secret} before onSuccess)
        Binder resolvingBinder = new Binder(
                ConfigurationPropertySources.from(env.getPropertySources()),
                new PropertySourcesPlaceholdersResolver(env));
        assertThat(resolvingBinder.bind("included.alias", Bindable.of(String.class), handler).get())
                .isEqualTo("ENC(" + encrypted + ")");
    }

    @Test
    void enumeratesMapBackedConfigurationPropertySourceForKeyRingBinding() {
        StandardEnvironment keyEnv = new StandardEnvironment();
        keyEnv.getPropertySources().addFirst(new MapPropertySource("k", Map.of(
                "jasypt.encryptor.active-key-id", "current",
                "jasypt.encryptor.keys.current.password", "ring-pass",
                "jasypt.encryptor.argon2.memory-kib", "1024",
                "jasypt.encryptor.argon2.iterations", "1")));
        String encrypted = new DefaultLazyEncryptor(keyEnv).encrypt("from-keyring-map-source");

        Map<String, Object> backing = Map.of(
                "jasypt.encryptor.early", "true",
                "jasypt.encryptor.active-key-id", "current",
                "jasypt.encryptor.keys.current.password", "ring-pass",
                "jasypt.encryptor.argon2.memory-kib", "1024",
                "jasypt.encryptor.argon2.iterations", "1",
                "vendor.config.password", "ENC(" + encrypted + ")");
        ConfigurationPropertySource mapSource = new MapConfigurationPropertySource(backing);

        Binder binder = new Binder(List.of(mapSource));
        String bound = binder.bind("vendor.config.password", Bindable.of(String.class),
                new EarlyEncryptablePropertiesBindHandler()).get();
        assertThat(bound).isEqualTo("from-keyring-map-source");
    }

    public static class VendorProps {
        private String username;
        private String password;

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }
    }
}
