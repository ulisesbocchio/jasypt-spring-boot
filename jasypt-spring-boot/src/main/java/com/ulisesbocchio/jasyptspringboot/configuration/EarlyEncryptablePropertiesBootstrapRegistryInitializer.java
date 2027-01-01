package com.ulisesbocchio.jasyptspringboot.configuration;

import org.springframework.boot.bootstrap.BootstrapRegistry;
import org.springframework.boot.bootstrap.BootstrapRegistryInitializer;
import org.springframework.boot.context.properties.bind.BindHandler;

/**
 * Registers the built-in early {@link BindHandler} in the Spring Boot {@link BootstrapRegistry}
 * so {@code ConfigDataLocationResolver} integrations (such as Nacos, Consul, or Vault) that bind
 * bootstrap properties before {@code EnvironmentPostProcessor} runs can decrypt {@code ENC(...)}
 * values when {@code jasypt.encryptor.early=true} is set.
 * <p>
 * The handler is registered with {@link BootstrapRegistry#registerIfAbsent} so user-supplied
 * {@link BindHandler} registrations always take precedence, and it remains inert unless
 * {@code jasypt.encryptor.early=true}.
 *
 * @since 7.3.0
 */
public class EarlyEncryptablePropertiesBootstrapRegistryInitializer implements BootstrapRegistryInitializer {

    @Override
    public void initialize(BootstrapRegistry registry) {
        registry.registerIfAbsent(BindHandler.class,
                BootstrapRegistry.InstanceSupplier.from(EarlyEncryptablePropertiesBindHandler::new));
    }
}
