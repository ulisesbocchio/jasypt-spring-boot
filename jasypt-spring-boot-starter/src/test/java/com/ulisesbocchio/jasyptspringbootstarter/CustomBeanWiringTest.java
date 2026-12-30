package com.ulisesbocchio.jasyptspringbootstarter;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyDetector;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyFilter;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyResolver;
import com.ulisesbocchio.jasyptspringboot.encryptor.DefaultLazyEncryptor;
import jakarta.annotation.PostConstruct;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import uk.org.webcompere.systemstubs.environment.EnvironmentVariables;
import uk.org.webcompere.systemstubs.jupiter.SystemStub;
import uk.org.webcompere.systemstubs.jupiter.SystemStubsExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Ways of defining the custom encryptor, detector, resolver and filter beans that did not wire:
 * <ul>
 * <li>#352: injecting <code>StringEncryptor</code> by type found two beans, the custom one and the one this library
 * defines.</li>
 * <li>#434: a component with constructor injection could not be instantiated when the encryptor was first needed
 * while bean factory post-processors were running, which is what an environment variable with an encrypted value
 * causes.</li>
 * <li>#350: an encryptor that needs an encrypted property in order to be created failed with an error that did not
 * say so.</li>
 * </ul>
 * The encryptor used here reverses its input, so <code>ENC(terces)</code> stands for <code>secret</code>.
 */
@ExtendWith(SystemStubsExtension.class)
class CustomBeanWiringTest {

    @SystemStub
    private EnvironmentVariables environmentVariables;

    private ConfigurableApplicationContext context;

    @AfterEach
    void closeContext() {
        if (context != null) {
            context.close();
        }
    }

    // #352

    @Test
    void encryptorInjectedByTypeIsTheCustomBean() {
        start(FactoryMethodEncryptorConfig.class);

        EncryptorConsumer consumer = context.getBean(EncryptorConsumer.class);
        assertThat(consumer.byType).isSameAs(context.getBean("jasyptStringEncryptor"));
        assertThat(consumer.byQualifier).isInstanceOf(DefaultLazyEncryptor.class);
        assertThat(consumer.byQualifier.decrypt("terces")).isEqualTo("secret");
        assertThat(context.getBean(StringEncryptor.class)).isSameAs(consumer.byType);
        assertThat(context.getEnvironment().getProperty("custom.secret")).isEqualTo("secret");
    }

    @Test
    void encryptorInjectedByTypeIsTheCustomBeanWithAnotherName() {
        start(NamedEncryptorConfig.class, "--jasypt.encryptor.bean=myEncryptor");

        assertThat(context.getBean(EncryptorConsumer.class).byType).isSameAs(context.getBean("myEncryptor"));
        assertThat(context.getEnvironment().getProperty("custom.secret")).isEqualTo("secret");
    }

    @Test
    void encryptorInjectedByTypeIsTheDefaultOneWhenThereIsNoCustomBean() {
        start(NoCustomBeansConfig.class);

        EncryptorConsumer consumer = context.getBean(EncryptorConsumer.class);
        assertThat(consumer.byType).isSameAs(consumer.byQualifier).isInstanceOf(DefaultLazyEncryptor.class);
        assertThat(consumer.byType.decrypt(consumer.byType.encrypt("round trip"))).isEqualTo("round trip");
    }

    @Test
    void detectorResolverAndFilterInjectedByTypeAreTheCustomBeans() {
        start(CustomDetectorResolverAndFilterConfig.class);

        ExtensionConsumer consumer = context.getBean(ExtensionConsumer.class);
        assertThat(consumer.detector).isSameAs(context.getBean("encryptablePropertyDetector"));
        assertThat(consumer.resolver).isSameAs(context.getBean("encryptablePropertyResolver"));
        assertThat(consumer.filter).isSameAs(context.getBean("encryptablePropertyFilter"));
        assertThat(context.getEnvironment().getProperty("custom.resolved")).isEqualTo("resolved by the custom resolver");
    }

    // #434

    @Test
    void componentWithConstructorInjectionIsCreatedWhenAnEnvironmentVariableIsEncrypted() {
        environmentVariables.set("CUSTOM_ENV_SECRET", "ENC(terces)");

        start(ConstructorInjectedEncryptor.class);

        ConstructorInjectedEncryptor encryptor = context.getBean(ConstructorInjectedEncryptor.class);
        assertThat(encryptor.password).isEqualTo("passphrase");
        assertThat(context.getEnvironment().getProperty("CUSTOM_ENV_SECRET")).isEqualTo("secret");
        assertThat(context.getEnvironment().getProperty("custom.env.secret")).isEqualTo("secret");
        assertThat(context.getEnvironment().getProperty("custom.secret")).isEqualTo("secret");
    }

    @Test
    void componentWithConstructorInjectionIsCreatedWhenALoggingPropertyIsEncrypted() {
        start(ConstructorInjectedEncryptor.class, "--logging.group.custom=ENC(ecivres.moc)");

        assertThat(context.getBean(ConstructorInjectedEncryptor.class).password).isEqualTo("passphrase");
        assertThat(context.getEnvironment().getProperty("logging.group.custom")).isEqualTo("com.service");
    }

    @Test
    void componentWithFieldInjectionIsInjectedWhenAnEnvironmentVariableIsEncrypted() {
        environmentVariables.set("CUSTOM_ENV_SECRET", "ENC(terces)");

        start(FieldInjectedEncryptor.class);

        FieldInjectedEncryptor encryptor = context.getBean(FieldInjectedEncryptor.class);
        assertThat(encryptor.password).isEqualTo("passphrase");
        assertThat(encryptor.environment).isSameAs(context.getEnvironment());
        assertThat(encryptor.initialized).isTrue();
        assertThat(context.getEnvironment().getProperty("CUSTOM_ENV_SECRET")).isEqualTo("secret");
    }

    @Test
    void encryptorCanDependOnConfigurationPropertiesWhenALoggingPropertyIsEncrypted() {
        start(ConfigurationPropertiesEncryptorConfig.class, "--custom.encryptor.key=from the command line",
                "--logging.group.custom=ENC(ecivres.moc)");

        assertThat(context.getBean(KeyedEncryptor.class).key).isEqualTo("from the command line");
        assertThat(context.getEnvironment().getProperty("custom.secret")).isEqualTo("secret");
    }

    // #350

    @Test
    void encryptorThatNeedsAnEncryptedPropertyToBeCreatedIsExplained() {
        assertThatThrownBy(() -> start(NeedsAnEncryptedPropertyConfig.class))
                .hasStackTraceContaining("The custom StringEncryptor bean 'jasyptStringEncryptor' is needed to read a property "
                        + "while that same bean is still being created");
    }

    @Test
    void encryptorBoundToConfigurationPropertiesWhileAnEnvironmentVariableIsEncryptedIsExplained() {
        environmentVariables.set("CUSTOM_ENV_SECRET", "ENC(terces)");

        // The key is in a property source below the environment variables, so binding it reads them
        assertThatThrownBy(() -> start(new SpringApplicationBuilder(ConfigurationPropertiesEncryptorConfig.class)
                .properties("custom.encryptor.key=from the default properties")))
                .hasStackTraceContaining("binding reads every environment variable");
    }

    private void start(Class<?> configuration, String... args) {
        start(new SpringApplicationBuilder(BaseConfig.class, configuration), args);
    }

    private void start(SpringApplicationBuilder application, String... args) {
        context = application
                .properties("custom.secret=ENC(terces)", "custom.resolved=CUSTOM")
                .web(WebApplicationType.NONE)
                .run(args);
    }

    @Configuration
    @EnableAutoConfiguration
    static class BaseConfig {
    }

    static class ReversingEncryptor implements StringEncryptor {

        @Override
        public String encrypt(String message) {
            return new StringBuilder(message).reverse().toString();
        }

        @Override
        public String decrypt(String encryptedMessage) {
            return new StringBuilder(encryptedMessage).reverse().toString();
        }
    }

    static class EncryptorConsumer {

        @Autowired
        StringEncryptor byType;

        @Autowired
        @Qualifier("lazyJasyptStringEncryptor")
        StringEncryptor byQualifier;
    }

    @Configuration
    @Import(EncryptorConsumer.class)
    static class FactoryMethodEncryptorConfig {

        @Bean("jasyptStringEncryptor")
        static StringEncryptor stringEncryptor() {
            return new ReversingEncryptor();
        }
    }

    @Configuration
    @Import(EncryptorConsumer.class)
    static class NamedEncryptorConfig {

        @Bean
        StringEncryptor myEncryptor() {
            return new ReversingEncryptor();
        }
    }

    @Configuration
    @Import(EncryptorConsumer.class)
    static class NoCustomBeansConfig {
    }

    static class ExtensionConsumer {

        @Autowired
        EncryptablePropertyDetector detector;

        @Autowired
        EncryptablePropertyResolver resolver;

        @Autowired
        EncryptablePropertyFilter filter;
    }

    @Configuration
    @Import(ExtensionConsumer.class)
    static class CustomDetectorResolverAndFilterConfig {

        @Bean
        EncryptablePropertyDetector encryptablePropertyDetector() {
            return new EncryptablePropertyDetector() {
                @Override
                public boolean isEncrypted(String property) {
                    return false;
                }

                @Override
                public String unwrapEncryptedValue(String property) {
                    return property;
                }
            };
        }

        @Bean
        EncryptablePropertyResolver encryptablePropertyResolver() {
            return value -> "CUSTOM".equals(value) ? "resolved by the custom resolver" : value;
        }

        @Bean
        EncryptablePropertyFilter encryptablePropertyFilter() {
            return (source, name) -> true;
        }
    }

    @Component("jasyptStringEncryptor")
    static class ConstructorInjectedEncryptor extends ReversingEncryptor {

        final String password;

        ConstructorInjectedEncryptor(@Value("${jasypt.encryptor.password}") String password) {
            this.password = password;
        }
    }

    @Component("jasyptStringEncryptor")
    static class FieldInjectedEncryptor extends ReversingEncryptor {

        @Value("${jasypt.encryptor.password}")
        String password;

        @Autowired
        Environment environment;

        boolean initialized;

        @PostConstruct
        void initialize() {
            initialized = true;
        }
    }

    @ConfigurationProperties("custom.encryptor")
    static class CustomEncryptorProperties {

        private String key;

        public String getKey() {
            return key;
        }

        public void setKey(String key) {
            this.key = key;
        }
    }

    static class KeyedEncryptor extends ReversingEncryptor {

        final String key;

        KeyedEncryptor(String key) {
            this.key = key;
        }
    }

    @Configuration
    @EnableAutoConfiguration
    @EnableConfigurationProperties(CustomEncryptorProperties.class)
    static class ConfigurationPropertiesEncryptorConfig {

        @Bean
        StringEncryptor jasyptStringEncryptor(CustomEncryptorProperties properties) {
            return new KeyedEncryptor(properties.getKey());
        }
    }

    @Configuration
    static class NeedsAnEncryptedPropertyConfig {

        @Bean
        StringEncryptor jasyptStringEncryptor(@Value("${custom.secret}") String password) {
            return new ReversingEncryptor();
        }
    }
}
