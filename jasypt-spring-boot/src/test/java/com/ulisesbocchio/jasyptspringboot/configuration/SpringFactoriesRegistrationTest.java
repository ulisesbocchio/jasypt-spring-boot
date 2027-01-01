package com.ulisesbocchio.jasyptspringboot.configuration;

import org.junit.jupiter.api.Test;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.bootstrap.BootstrapRegistryInitializer;
import org.springframework.context.ApplicationListener;
import org.springframework.core.io.support.SpringFactoriesLoader;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Spring Boot 4.2 only reads environment post-processors registered under
 * <code>org.springframework.boot.EnvironmentPostProcessor</code>. A registration under any other key is
 * silently ignored and encrypted properties in the system environment and logging configuration stop
 * being decrypted.
 */
class SpringFactoriesRegistrationTest {

    // Spring Boot's own entries need constructor arguments this test does not supply.
    private static final SpringFactoriesLoader.FailureHandler IGNORE_OTHERS =
            SpringFactoriesLoader.FailureHandler.handleMessage((message, failure) -> {
            });

    private final SpringFactoriesLoader loader = SpringFactoriesLoader.forDefaultResourceLocation(getClass().getClassLoader());

    @Test
    void environmentPostProcessorsAreRegisteredUnderTheSpringBoot4Key() {
        List<EnvironmentPostProcessor> processors = loader.load(EnvironmentPostProcessor.class, IGNORE_OTHERS);

        assertThat(processors).hasAtLeastOneElementOfType(EncryptableLoggingEnvironmentListener.class);
        assertThat(processors).hasAtLeastOneElementOfType(EncryptableSystemEnvironmentPropertySourceWrapperGetSourceWrapperEnvironmentListener.class);
        assertThat(processors).hasAtLeastOneElementOfType(EarlyEncryptablePropertySourcesEnvironmentPostProcessor.class);
    }

    @Test
    void bootstrapListenerIsRegistered() {
        List<ApplicationListener> listeners = loader.load(ApplicationListener.class, IGNORE_OTHERS);

        assertThat(listeners).hasAtLeastOneElementOfType(BootstrapSpringApplicationListener.class);
    }

    @Test
    void earlyBindHandlerBootstrapRegistryInitializerIsRegistered() {
        List<BootstrapRegistryInitializer> initializers = loader.load(BootstrapRegistryInitializer.class, IGNORE_OTHERS);

        assertThat(initializers).hasAtLeastOneElementOfType(EarlyEncryptablePropertiesBootstrapRegistryInitializer.class);
    }
}
