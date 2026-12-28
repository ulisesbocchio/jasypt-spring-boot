package com.ulisesbocchio.jasyptspringboot.encryptor;

import com.ulisesbocchio.jasyptspringboot.util.AsymmetricCryptography;
import com.ulisesbocchio.jasyptspringboot.util.Singleton;
import org.jasypt.encryption.ByteEncryptor;
import org.jasypt.exceptions.EncryptionOperationNotPossibleException;

import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.interfaces.RSAKey;

/**
 * Vanilla implementation of an asymmetric encryptor that relies on {@link com.ulisesbocchio.jasyptspringboot.util.AsymmetricCryptography}
 * Keys are lazily loaded from {@link com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricConfig}
 *
 * @author Ulises Bocchio
 * @version $Id: $Id
 */
public class SimpleAsymmetricByteEncryptor implements ByteEncryptor {

    private final AsymmetricCryptography crypto;
    private final Singleton<PublicKey> publicKey;
    private final Singleton<PrivateKey> privateKey;
    private final boolean hybrid;
    private final boolean strictHybrid;
    private final boolean hybridAuthenticatedEnvelope;
    private final int minKeyBits;

    /**
     * <p>Constructor for SimpleAsymmetricByteEncryptor.</p>
     *
     * @param config a {@link com.ulisesbocchio.jasyptspringboot.encryptor.SimpleAsymmetricConfig} object
     */
    public SimpleAsymmetricByteEncryptor(SimpleAsymmetricConfig config) {
        crypto = new AsymmetricCryptography(
                config.getResourceLoader(),
                config.getAlgorithm(),
                config.getActualProvider().orElse(null),
                config.getProviderName());
        hybrid = config.isHybrid();
        strictHybrid = config.isStrictHybrid();
        hybridAuthenticatedEnvelope = config.isHybridAuthenticatedEnvelope();
        minKeyBits = config.getMinKeyBits();
        privateKey = Singleton.fromLazy((resource, format) -> {
            PrivateKey key = crypto.getPrivateKey(resource, format);
            if (key instanceof RSAKey rsaKey) {
                AsymmetricCryptography.validateMinKeyBits(rsaKey, minKeyBits);
            }
            return key;
        }, config::loadPrivateKeyResource, config::getPrivateKeyFormat);
        publicKey = Singleton.fromLazy((resource, format) -> {
            PublicKey key = crypto.getPublicKey(resource, format);
            if (key instanceof RSAKey rsaKey) {
                AsymmetricCryptography.validateMinKeyBits(rsaKey, minKeyBits);
            }
            return key;
        }, config::loadPublicKeyResource, config::getPublicKeyFormat);
    }

    /** {@inheritDoc} */
    @Override
    public byte[] encrypt(byte[] message) {
        return hybrid
                ? this.crypto.encryptHybrid(message, publicKey.get(), hybridAuthenticatedEnvelope)
                : this.crypto.encrypt(message, publicKey.get());
    }

    /** {@inheritDoc} */
    @Override
    public byte[] decrypt(byte[] encryptedMessage) {
        if (encryptedMessage == null) {
            throw new EncryptionOperationNotPossibleException("Asymmetric decryption failed: ciphertext is null");
        }
        PrivateKey key = privateKey.get();
        try {
            return this.crypto.decrypt(encryptedMessage, key, hybrid, strictHybrid);
        } catch (EncryptionOperationNotPossibleException e) {
            throw e;
        } catch (Exception e) {
            EncryptionOperationNotPossibleException failure =
                    new EncryptionOperationNotPossibleException("Asymmetric decryption failed");
            failure.initCause(e);
            throw failure;
        }
    }
}
