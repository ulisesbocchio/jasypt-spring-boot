package com.ulisesbocchio.jasyptspringboot.encryptor;

import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import org.springframework.beans.factory.BeanFactory;

import java.util.Optional;

/**
 * Optional SPI implemented by compatibility modules (such as {@code jasypt-spring-boot-jasypt-compat})
 * to adapt legacy custom encryptor beans into {@link StringEncryptor} without requiring {@code org.jasypt}
 * on the core classpath.
 * @since 7.0.0
 */
@FunctionalInterface
public interface LegacyStringEncryptorBridge {

    /**
     * Attempts to resolve and adapt the named bean from {@code beanFactory} into a {@link StringEncryptor}.
     *
     * @param beanFactory the Spring bean factory
     * @param beanName    the configured custom encryptor bean name
     * @return the adapted encryptor, or {@link Optional#empty()} if the bean is not handled by this bridge
     */
    Optional<StringEncryptor> tryAdapt(BeanFactory beanFactory, String beanName);
}
