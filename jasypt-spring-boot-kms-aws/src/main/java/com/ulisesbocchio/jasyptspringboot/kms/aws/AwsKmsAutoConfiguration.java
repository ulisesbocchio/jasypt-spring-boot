package com.ulisesbocchio.jasyptspringboot.kms.aws;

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
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.kms.KmsClient;
import software.amazon.awssdk.services.kms.KmsClientBuilder;

import java.net.URI;

/**
 * Spring Boot auto-configuration wiring {@link KmsEnvelopeEncryptor} backed by AWS KMS as
 * {@code jasyptStringEncryptor} when {@code jasypt.encryptor.kms.aws.key-id} is set.
 *
 * @since 7.3.0
 */
@AutoConfiguration
@ConditionalOnClass({KmsClient.class, KmsEnvelopeEncryptor.class})
@ConditionalOnProperty(prefix = "jasypt.encryptor.kms.aws", name = "key-id")
public class AwsKmsAutoConfiguration {

    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean(KmsClient.class)
    public KmsClient jasyptAwsKmsClient(ConfigurableEnvironment environment) {
        AwsKmsProperties props = KmsEncryptorSupport.bindSafely(
                environment, "jasypt.encryptor.kms.aws", new AwsKmsProperties());
        KmsClientBuilder builder = KmsClient.builder();
        if (props.getRegion() != null && !props.getRegion().isBlank()) {
            builder.region(Region.of(props.getRegion().trim()));
        }
        if (props.getEndpointOverride() != null && !props.getEndpointOverride().isBlank()) {
            builder.endpointOverride(URI.create(props.getEndpointOverride().trim()));
        }
        return builder.build();
    }

    @Bean
    @ConditionalOnMissingBean(KmsKeyWrapper.class)
    public KmsKeyWrapper jasyptAwsKmsKeyWrapper(KmsClient kmsClient, ConfigurableEnvironment environment) {
        AwsKmsProperties props = KmsEncryptorSupport.bindSafely(
                environment, "jasypt.encryptor.kms.aws", new AwsKmsProperties());
        return new AwsKmsKeyWrapper(kmsClient, props.getKeyId(), props.getEncryptionContext());
    }

    @Bean(name = "jasyptStringEncryptor", destroyMethod = "close")
    @ConditionalOnMissingBean(name = "jasyptStringEncryptor")
    public StringEncryptor jasyptAwsKmsStringEncryptor(KmsKeyWrapper keyWrapper, ConfigurableEnvironment environment) {
        AwsKmsProperties props = KmsEncryptorSupport.bindSafely(
                environment, "jasypt.encryptor.kms.aws", new AwsKmsProperties());
        KmsEnvelopeEncryptor envelopeEncryptor = new KmsEnvelopeEncryptor(
                KmsEnvelopeEncryptor.Config.builder(keyWrapper)
                        .keyId(props.getKeyAliasId())
                        .cacheTtl(props.getCacheTtl())
                        .cacheMaxEntries(props.getCacheMaxEntries())
                        .build());
        return KmsEncryptorSupport.wrapWithOptionalDek(envelopeEncryptor, environment, props.getKeyAliasId());
    }
}
