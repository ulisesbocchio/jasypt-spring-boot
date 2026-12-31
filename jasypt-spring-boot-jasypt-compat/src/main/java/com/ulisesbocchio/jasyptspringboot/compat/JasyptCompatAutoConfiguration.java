package com.ulisesbocchio.jasyptspringboot.compat;

import com.ulisesbocchio.jasyptspringboot.encryptor.LegacyStringEncryptorBridge;
import com.ulisesbocchio.jasyptspringboot.util.CustomBeanLookup;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

import java.util.Optional;

/**
 * Spring Boot auto-configuration that bridges legacy {@link org.jasypt.encryption.StringEncryptor}
 * custom beans to {@link com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor} in 7.x.
 * @since 7.0.0
 */
@AutoConfiguration
@ConditionalOnClass(org.jasypt.encryption.StringEncryptor.class)
public class JasyptCompatAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(JasyptCompatAutoConfiguration.class);

    @Bean
    @ConditionalOnMissingBean(LegacyStringEncryptorBridge.class)
    public LegacyStringEncryptorBridge legacyJasyptStringEncryptorBridge() {
        return (beanFactory, beanName) -> {
            if (beanFactory.isTypeMatch(beanName, org.jasypt.encryption.StringEncryptor.class)) {
                return CustomBeanLookup.find(beanFactory, beanName, org.jasypt.encryption.StringEncryptor.class)
                        .map(legacy -> {
                            log.info("Bridging legacy org.jasypt.encryption.StringEncryptor bean '{}' via jasypt-spring-boot-jasypt-compat", beanName);
                            return JasyptCompatAdapters.fromJasypt(legacy);
                        });
            }
            return CustomBeanLookup.find(beanFactory, beanName, Object.class)
                    .filter(org.jasypt.encryption.StringEncryptor.class::isInstance)
                    .map(org.jasypt.encryption.StringEncryptor.class::cast)
                    .map(legacy -> {
                        log.info("Bridging legacy org.jasypt.encryption.StringEncryptor bean '{}' via jasypt-spring-boot-jasypt-compat", beanName);
                        return JasyptCompatAdapters.fromJasypt(legacy);
                    });
        };
    }
}
