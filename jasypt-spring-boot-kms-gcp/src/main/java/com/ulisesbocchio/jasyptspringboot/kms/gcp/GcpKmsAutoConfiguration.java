package com.ulisesbocchio.jasyptspringboot.kms.gcp;

import com.google.cloud.kms.v1.KeyManagementServiceClient;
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

import java.io.IOException;

/**
 * Spring Boot auto-configuration wiring {@link KmsEnvelopeEncryptor} backed by Google Cloud KMS as
 * {@code jasyptStringEncryptor} when {@code jasypt.encryptor.kms.gcp.key-resource-name} is set.
 *
 * @since 7.3.0
 */
@AutoConfiguration
@ConditionalOnClass({KeyManagementServiceClient.class, KmsEnvelopeEncryptor.class})
@ConditionalOnProperty(prefix = "jasypt.encryptor.kms.gcp", name = "key-resource-name")
public class GcpKmsAutoConfiguration {

    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean(KeyManagementServiceClient.class)
    public KeyManagementServiceClient jasyptGcpKmsClient() throws IOException {
        return KeyManagementServiceClient.create();
    }

    @Bean
    @ConditionalOnMissingBean(KmsKeyWrapper.class)
    public KmsKeyWrapper jasyptGcpKmsKeyWrapper(KeyManagementServiceClient kmsClient, ConfigurableEnvironment environment) {
        GcpKmsProperties props = KmsEncryptorSupport.bindSafely(
                environment, "jasypt.encryptor.kms.gcp", new GcpKmsProperties());
        return new GcpKmsKeyWrapper(kmsClient, props.getKeyResourceName(), props.getAdditionalAuthenticatedData());
    }

    @Bean(name = "jasyptStringEncryptor", destroyMethod = "close")
    @ConditionalOnMissingBean(name = "jasyptStringEncryptor")
    public StringEncryptor jasyptGcpKmsStringEncryptor(KmsKeyWrapper keyWrapper, ConfigurableEnvironment environment) {
        GcpKmsProperties props = KmsEncryptorSupport.bindSafely(
                environment, "jasypt.encryptor.kms.gcp", new GcpKmsProperties());
        KmsEnvelopeEncryptor envelopeEncryptor = new KmsEnvelopeEncryptor(
                KmsEnvelopeEncryptor.Config.builder(keyWrapper)
                        .keyId(props.getKeyAliasId())
                        .cacheTtl(props.getCacheTtl())
                        .cacheMaxEntries(props.getCacheMaxEntries())
                        .build());
        return KmsEncryptorSupport.wrapWithOptionalDek(envelopeEncryptor, environment, props.getKeyAliasId());
    }
}
