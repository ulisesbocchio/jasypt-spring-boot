package com.ulisesbocchio.jasyptspringboot.actuator;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyDetector;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.actuate.endpoint.SanitizingFunction;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.ConfigurableEnvironment;

/**
 * Registers {@link EncryptablePropertySanitizingFunction} when Spring Boot Actuator is present on the classpath
 * and {@code jasypt.encryptor.sanitize-actuator} is enabled (default {@code true}).
 *
 * @since 7.1.0
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnClass(name = "org.springframework.boot.actuate.endpoint.SanitizingFunction")
@ConditionalOnProperty(prefix = "jasypt.encryptor", name = "sanitize-actuator", havingValue = "true", matchIfMissing = true)
public class JasyptActuatorSanitizerConfiguration {

    /**
     * Creates the default {@link SanitizingFunction} masking encrypted properties in Actuator endpoints.
     *
     * @param environment active Spring {@link ConfigurableEnvironment}
     * @param detector    active {@link EncryptablePropertyDetector}
     * @return a {@link SanitizingFunction} bean
     */
    @Bean(name = "jasyptEncryptablePropertySanitizingFunction")
    @ConditionalOnMissingBean(name = "jasyptEncryptablePropertySanitizingFunction")
    public SanitizingFunction jasyptEncryptablePropertySanitizingFunction(
            ConfigurableEnvironment environment,
            @Qualifier("lazyEncryptablePropertyDetector") EncryptablePropertyDetector detector) {
        return new EncryptablePropertySanitizingFunction(environment, detector);
    }
}
