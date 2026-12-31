package com.ulisesbocchio.jasyptspringboot.encryptor;

import com.ulisesbocchio.jasyptspringboot.util.AsymmetricCryptography.KeyFormat;
import com.ulisesbocchio.jasyptspringboot.util.KeyResourceLocations;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.SneakyThrows;
import lombok.ToString;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;

import java.nio.charset.StandardCharsets;
import java.security.Provider;
import java.util.Base64;
import java.util.Optional;

/**
 * High level configuration class that provides a fallback mechanism to load private/public keys from three different
 * sources in the following order:
 * <p>
 * A Spring Resource
 * <p>
 * A String containing the public/private key
 * <p>
 * A String containing the resource location that contains the public/private key
 *
 * @author Ulises Bocchio
 * @version $Id: $Id
 * @since 2.1.1
 */

@Data
@NoArgsConstructor
public class SimpleAsymmetricConfig {

    @ToString.Exclude
    private String privateKey = null;
    private String publicKey = null;
    private String privateKeyLocation = null;
    private String publicKeyLocation = null;
    private Resource privateKeyResource = null;
    private Resource publicKeyResource = null;
    private ResourceLoader resourceLoader = new DefaultResourceLoader();
    private KeyFormat privateKeyFormat = KeyFormat.DER;
    private KeyFormat publicKeyFormat = KeyFormat.DER;
    private String algorithm = "RSA/ECB/OAEPWithSHA-256AndMGF1Padding";
    private boolean hybrid = true;
    /**
     * When {@code true}, decryption rejects ciphertexts whose format does not match {@link #hybrid}
     * (preventing hybrid-to-raw-RSA downgrade attacks). Defaults to {@code true} in 7.0+.
     */
    private boolean strictHybrid = true;
    /**
     * When {@code true} and {@link #hybrid} is enabled, writes the v2 hybrid envelope with a 256-bit AES DEK and
     * GCM AAD authenticating the envelope header and wrapped key. Defaults to {@code true} in 7.0+;
     * decryption accepts both v1 and v2 hybrid envelopes.
     */
    private boolean hybridAuthenticatedEnvelope = true;
    /**
     * When {@code true}, decryption rejects legacy v1 hybrid envelopes ({@code JASYPT-HYBRID-GCM\0}, which use a
     * 128-bit AES DEK without GCM AAD) and accepts only authenticated v2 hybrid envelopes ({@code JASYPT-HYBRID-GCM2\0}).
     * Defaults to {@code false} in 7.1.x for backwards compatibility.
     *
     * @since 7.1.0
     */
    private boolean rejectV1Hybrid = false;
    /**
     * Minimum RSA key size in bits. Defaults to {@code 2048} in 7.0+ ({@code 0} disables enforcement).
     */
    private int minKeyBits = 2048;
    private String providerName;
    private String providerClassName;

    @SneakyThrows
    private Provider instantiateProvider(String className) {
        Class<?> clazz = loadClassWithoutInit(className);
        if (!Provider.class.isAssignableFrom(clazz)) {
            throw new IllegalArgumentException("Configured provider class " + className + " does not extend " + Provider.class.getName());
        }
        return (Provider) clazz.getDeclaredConstructor().newInstance();
    }

    public Optional<Provider> getActualProvider() {
        return Optional.ofNullable(providerClassName)
                .filter(name -> !name.trim().isEmpty())
                .map(this::instantiateProvider);
    }

    private static Class<?> loadClassWithoutInit(String className) throws ClassNotFoundException {
        try {
            return Class.forName(className, false, org.springframework.util.ClassUtils.getDefaultClassLoader());
        } catch (ClassNotFoundException e) {
            return Class.forName(className, false, SimpleAsymmetricConfig.class.getClassLoader());
        }
    }

    private Resource loadResource(Resource asResource, String asString, String asLocation, KeyFormat format, String type) {
        return Optional.ofNullable(asResource)
                .orElseGet(() ->
                        Optional.ofNullable(asString)
                                .map(pk -> (Resource) new ByteArrayResource(format == KeyFormat.DER ? Base64.getDecoder().decode(pk) : pk.getBytes(StandardCharsets.UTF_8)))
                                .orElseGet(() ->
                                        Optional.ofNullable(asLocation)
                                                .map(location -> KeyResourceLocations.load(resourceLoader, location))
                                                .orElseThrow(() -> new IllegalArgumentException("Unable to load " + type + " key. Either resource, key as string, or resource location must be provided"))));
    }

    /**
     * <p>loadPrivateKeyResource.</p>
     *
     * @return a {@link org.springframework.core.io.Resource} object
     */
    public Resource loadPrivateKeyResource() {
        return loadResource(privateKeyResource, privateKey, privateKeyLocation, privateKeyFormat, "Private");
    }

    /**
     * <p>loadPublicKeyResource.</p>
     *
     * @return a {@link org.springframework.core.io.Resource} object
     */
    public Resource loadPublicKeyResource() {
        return loadResource(publicKeyResource, publicKey, publicKeyLocation, publicKeyFormat, "Public");
    }

    /**
     * <p>setKeyFormat.</p>
     *
     * @param keyFormat a {@link com.ulisesbocchio.jasyptspringboot.util.AsymmetricCryptography.KeyFormat} object
     */
    public void setKeyFormat(KeyFormat keyFormat) {
        setPublicKeyFormat(keyFormat);
        setPrivateKeyFormat(keyFormat);
    }

}
