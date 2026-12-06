package com.ulisesbocchio.jasyptspringboot.configuration;

import org.springframework.boot.BootstrapRegistry;
import org.springframework.boot.BootstrapRegistryInitializer;
import org.springframework.boot.context.properties.bind.BindHandler;

public class EarlyEncryptablePropertiesBootstrapRegistryInitializer implements BootstrapRegistryInitializer {

    @Override
    public void initialize(BootstrapRegistry registry) {
        registry.registerIfAbsent(BindHandler.class,
                BootstrapRegistry.InstanceSupplier.from(EarlyEncryptablePropertiesBindHandler::new));
    }
}
