package com.ulisesbocchio.jasyptspringboot.kms.azure;

import com.azure.core.credential.TokenCredential;
import com.azure.identity.DefaultAzureCredentialBuilder;
import com.azure.security.keyvault.keys.cryptography.CryptographyClient;
import com.azure.security.keyvault.keys.cryptography.CryptographyClientBuilder;
import com.azure.security.keyvault.keys.cryptography.models.KeyWrapAlgorithm;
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

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Spring Boot auto-configuration wiring {@link KmsEnvelopeEncryptor} backed by Azure Key Vault as
 * {@code jasyptStringEncryptor} when {@code jasypt.encryptor.kms.azure.key-identifier} is set.
 *
 * @since 7.3.0
 */
@AutoConfiguration
@ConditionalOnClass({CryptographyClient.class, KmsEnvelopeEncryptor.class})
@ConditionalOnProperty(prefix = "jasypt.encryptor.kms.azure", name = "key-identifier")
public class AzureKmsAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(TokenCredential.class)
    public TokenCredential jasyptAzureTokenCredential() {
        return new DefaultAzureCredentialBuilder().build();
    }

    @Bean
    @ConditionalOnMissingBean(CryptographyClient.class)
    public CryptographyClient jasyptAzureCryptographyClient(
            TokenCredential credential,
            ConfigurableEnvironment environment) {
        AzureKmsProperties props = KmsEncryptorSupport.bindSafely(
                environment, "jasypt.encryptor.kms.azure", new AzureKmsProperties());
        if (props.getKeyIdentifier() == null || props.getKeyIdentifier().isBlank()) {
            throw new IllegalArgumentException("jasypt.encryptor.kms.azure.key-identifier must not be blank");
        }
        return new CryptographyClientBuilder()
                .keyIdentifier(props.getKeyIdentifier().trim())
                .credential(credential)
                .buildClient();
    }

    @Bean
    @ConditionalOnMissingBean(KmsKeyWrapper.class)
    public KmsKeyWrapper jasyptAzureKmsKeyWrapper(
            CryptographyClient cryptographyClient,
            TokenCredential credential,
            ConfigurableEnvironment environment) {
        AzureKmsProperties props = KmsEncryptorSupport.bindSafely(
                environment, "jasypt.encryptor.kms.azure", new AzureKmsProperties());
        String alg = props.getWrapAlgorithm() == null || props.getWrapAlgorithm().isBlank()
                ? "RSA-OAEP-256"
                : props.getWrapAlgorithm().trim();
        Map<String, CryptographyClient> versionCache = new ConcurrentHashMap<>();
        Function<String, CryptographyClient> versionedResolver = versionedKeyId ->
                versionCache.computeIfAbsent(versionedKeyId, id -> new CryptographyClientBuilder()
                        .keyIdentifier(id)
                        .credential(credential)
                        .buildClient());
        return new AzureKmsKeyWrapper(
                cryptographyClient,
                KeyWrapAlgorithm.fromString(alg),
                props.getKeyIdentifier(),
                versionedResolver);
    }

    @Bean(name = "jasyptStringEncryptor", destroyMethod = "close")
    @ConditionalOnMissingBean(name = "jasyptStringEncryptor")
    public StringEncryptor jasyptAzureKmsStringEncryptor(KmsKeyWrapper keyWrapper, ConfigurableEnvironment environment) {
        AzureKmsProperties props = KmsEncryptorSupport.bindSafely(
                environment, "jasypt.encryptor.kms.azure", new AzureKmsProperties());
        KmsEnvelopeEncryptor envelopeEncryptor = new KmsEnvelopeEncryptor(
                KmsEnvelopeEncryptor.Config.builder(keyWrapper)
                        .keyId(props.getKeyAliasId())
                        .cacheTtl(props.getCacheTtl())
                        .cacheMaxEntries(props.getCacheMaxEntries())
                        .build());
        return KmsEncryptorSupport.wrapWithOptionalDek(envelopeEncryptor, environment, props.getKeyAliasId());
    }
}
