package com.ulisesbocchio.jasyptspringboot.vault.transit;

import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import com.ulisesbocchio.jasyptspringboot.crypto.kms.KmsEnvelopeEncryptor;
import com.ulisesbocchio.jasyptspringboot.crypto.kms.KmsKeyWrapper;
import com.ulisesbocchio.jasyptspringboot.encryptor.KmsEncryptorSupport;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.ConfigurableEnvironment;

/**
 * Spring Boot auto-configuration wiring {@link KmsEnvelopeEncryptor} backed by HashiCorp Vault Transit
 * as {@code jasyptStringEncryptor} when {@code jasypt.encryptor.kms.vault.uri} and
 * {@code jasypt.encryptor.kms.vault.key-name} are set.
 *
 * @since 7.3.0
 */
@AutoConfiguration
@ConditionalOnClass(KmsEnvelopeEncryptor.class)
@ConditionalOnProperty(prefix = "jasypt.encryptor.kms.vault", name = {"uri", "key-name"})
public class VaultTransitAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(VaultTransitClient.class)
    public VaultTransitClient jasyptVaultTransitClient(ConfigurableEnvironment environment) {
        VaultTransitProperties props = KmsEncryptorSupport.bindSafely(
                environment, "jasypt.encryptor.kms.vault", new VaultTransitProperties());
        return new HttpVaultTransitClient(props);
    }

    @Bean
    @ConditionalOnMissingBean(KmsKeyWrapper.class)
    public KmsKeyWrapper jasyptVaultTransitKeyWrapper(VaultTransitClient client) {
        return new VaultTransitKeyWrapper(client);
    }

    @Bean(name = "jasyptStringEncryptor", destroyMethod = "close")
    @ConditionalOnMissingBean(name = "jasyptStringEncryptor")
    public StringEncryptor jasyptVaultTransitStringEncryptor(KmsKeyWrapper keyWrapper, ConfigurableEnvironment environment) {
        VaultTransitProperties props = KmsEncryptorSupport.bindSafely(
                environment, "jasypt.encryptor.kms.vault", new VaultTransitProperties());
        KmsEnvelopeEncryptor envelopeEncryptor = new KmsEnvelopeEncryptor(
                KmsEnvelopeEncryptor.Config.builder(keyWrapper)
                        .keyId(props.getKeyAliasId())
                        .cacheTtl(props.getCacheTtl())
                        .cacheMaxEntries(props.getCacheMaxEntries())
                        .build());
        return KmsEncryptorSupport.wrapWithOptionalDek(envelopeEncryptor, environment, props.getKeyAliasId());
    }
}
