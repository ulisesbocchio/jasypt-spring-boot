package com.ulisesbocchio.jasyptspringboot.configuration;

import com.ulisesbocchio.jasyptspringboot.exception.IncompatibleEncryptorBeanException;
import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/**
 * Spring Boot {@link org.springframework.boot.diagnostics.FailureAnalyzer} producing an actionable
 * migration diagnostic when a legacy {@code org.jasypt.encryption.StringEncryptor} bean is detected
 * in jasypt-spring-boot 7.0 without {@code jasypt-spring-boot-jasypt-compat}.
 * @since 7.0.0
 */
public class IncompatibleEncryptorBeanFailureAnalyzer extends AbstractFailureAnalyzer<IncompatibleEncryptorBeanException> {

    @Override
    protected FailureAnalysis analyze(Throwable rootFailure, IncompatibleEncryptorBeanException cause) {
        String description = cause.getMessage();
        String action;
        if (cause.isLegacyJasyptBean()) {
            action = "Choose one of the following options:\n"
                    + "  1. (Recommended) Update bean '" + cause.getBeanName()
                    + "' to implement com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor.\n"
                    + "  2. (Temporary bridge) Add 'com.github.ulisesbocchio:jasypt-spring-boot-jasypt-compat' "
                    + "to your dependencies so legacy org.jasypt.encryption.StringEncryptor beans are adapted automatically.";
        } else {
            action = "Ensure bean '" + cause.getBeanName()
                    + "' implements com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor, "
                    + "or point 'jasypt.encryptor.bean' to the correct bean name.";
        }
        return new FailureAnalysis(description, action, cause);
    }
}
