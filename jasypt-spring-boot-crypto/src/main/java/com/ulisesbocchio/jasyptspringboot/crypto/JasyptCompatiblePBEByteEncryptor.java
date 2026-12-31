package com.ulisesbocchio.jasyptspringboot.crypto;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.PBEParameterSpec;
import java.security.GeneralSecurityException;
import java.security.Provider;
import java.security.spec.AlgorithmParameterSpec;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.Objects;

/**
 * Clean-room pure JDK JCA password-based byte encryptor that is wire-compatible with Jasypt 1.9.x ciphertexts:
 * {@code [plainSalt (cipher blockSize, or 8 for stream ciphers)] || [plainIV (cipher blockSize, if included)] || ciphertext},
 * with Unicode NFC password normalization and lock-free thread-safe per-operation {@link Cipher} execution.
 * @since 6.2.0
 */
public final class JasyptCompatiblePBEByteEncryptor implements ByteEncryptor {

    private static final int DEFAULT_STREAM_SALT_SIZE_BYTES = 8;
    private static final int DEFAULT_STREAM_IV_SIZE_BYTES = 16;
    private static final byte[] EMPTY_BYTES = new byte[0];

    private final char[] password;
    private final String algorithm;
    private final int iterations;
    private final SaltGenerator configuredSaltGenerator;
    private final String saltGeneratorClassName;
    private final IvGenerator configuredIvGenerator;
    private final String ivGeneratorClassName;
    private final Provider configuredProvider;
    private final String providerName;
    private final String providerClassName;

    private volatile InitializedState state;

    /**
     * Creates a new encryptor snapshot from the given configuration.
     *
     * @param config PBE configuration
     */
    public JasyptCompatiblePBEByteEncryptor(JasyptCompatiblePBEConfig config) {
        Objects.requireNonNull(config, "PBE config cannot be null");
        this.password = config.getPasswordCharArray();
        this.algorithm = config.getAlgorithm();
        this.iterations = config.getKeyObtentionIterations();
        this.configuredSaltGenerator = config.getSaltGenerator();
        this.saltGeneratorClassName = config.getSaltGeneratorClassName();
        this.configuredIvGenerator = config.getIvGenerator();
        this.ivGeneratorClassName = config.getIvGeneratorClassName();
        this.configuredProvider = config.getProvider();
        this.providerName = trimToNull(config.getProviderName());
        this.providerClassName = trimToNull(config.getProviderClassName());
    }

    /**
     * Eagerly validates configuration and initializes the underlying JCA key and cipher metadata.
     */
    public void initialize() {
        getState();
    }

    @Override
    public byte[] encrypt(byte[] message) {
        if (message == null) {
            return null;
        }
        InitializedState current = getState();
        try {
            byte[] salt = current.saltGenerator.generateSalt(current.saltSizeBytes);
            if (salt == null || salt.length != current.saltSizeBytes) {
                throw new EncryptionException("Salt generator produced invalid salt length");
            }
            byte[] iv = generateIvIfNeeded(current);
            AlgorithmParameterSpec paramSpec = buildParameterSpec(salt, current.iterations, iv);

            Cipher cipher = current.createCipher();
            cipher.init(Cipher.ENCRYPT_MODE, current.pbeKey, paramSpec);
            byte[] ciphertext = cipher.doFinal(message);

            boolean includeSalt = current.saltGenerator.includePlainSaltInEncryptionResults();
            boolean includeIv = iv.length > 0
                    && current.ivGenerator != null
                    && current.ivGenerator.includePlainIvInEncryptionResults();

            int totalLength = (includeSalt ? salt.length : 0)
                    + (includeIv ? iv.length : 0)
                    + ciphertext.length;
            byte[] result = new byte[totalLength];
            int offset = 0;
            if (includeSalt) {
                System.arraycopy(salt, 0, result, offset, salt.length);
                offset += salt.length;
            }
            if (includeIv) {
                System.arraycopy(iv, 0, result, offset, iv.length);
                offset += iv.length;
            }
            System.arraycopy(ciphertext, 0, result, offset, ciphertext.length);
            return result;
        } catch (EncryptionException e) {
            throw e;
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new EncryptionException("PBE encryption failed", e);
        }
    }

    @Override
    public byte[] decrypt(byte[] encryptedMessage) {
        if (encryptedMessage == null) {
            return null;
        }
        InitializedState current = getState();
        try {
            int offset = 0;
            byte[] salt;
            if (current.saltGenerator.includePlainSaltInEncryptionResults()) {
                if (encryptedMessage.length < current.saltSizeBytes) {
                    throw new EncryptionException("Invalid PBE ciphertext: shorter than salt length");
                }
                salt = Arrays.copyOfRange(encryptedMessage, 0, current.saltSizeBytes);
                offset += current.saltSizeBytes;
            } else {
                salt = current.saltGenerator.generateSalt(current.saltSizeBytes);
                if (salt == null || salt.length != current.saltSizeBytes) {
                    throw new EncryptionException("Salt generator produced invalid salt length");
                }
            }

            byte[] iv = EMPTY_BYTES;
            if (current.ivSizeBytes > 0 && current.ivGenerator != null) {
                if (current.ivGenerator.includePlainIvInEncryptionResults()) {
                    if (encryptedMessage.length - offset < current.ivSizeBytes) {
                        throw new EncryptionException("Invalid PBE ciphertext: shorter than salt and IV length");
                    }
                    iv = Arrays.copyOfRange(encryptedMessage, offset, offset + current.ivSizeBytes);
                    offset += current.ivSizeBytes;
                } else {
                    byte[] generated = current.ivGenerator.generateIv(current.ivSizeBytes);
                    if (generated != null && generated.length > 0) {
                        if (generated.length != current.ivSizeBytes) {
                            throw new EncryptionException("IV generator produced invalid IV length");
                        }
                        iv = generated;
                    }
                }
            }

            int bodyLength = encryptedMessage.length - offset;
            if (bodyLength == 0 && current.blockSizeBytes > 0) {
                throw new EncryptionException("Invalid PBE ciphertext: empty ciphertext body");
            }

            AlgorithmParameterSpec paramSpec = buildParameterSpec(salt, current.iterations, iv);
            Cipher cipher = current.createCipher();
            cipher.init(Cipher.DECRYPT_MODE, current.pbeKey, paramSpec);
            return cipher.doFinal(encryptedMessage, offset, bodyLength);
        } catch (EncryptionException e) {
            throw e;
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new EncryptionException("PBE decryption failed", e);
        }
    }

    private static byte[] generateIvIfNeeded(InitializedState current) {
        if (current.ivSizeBytes <= 0 || current.ivGenerator == null) {
            return EMPTY_BYTES;
        }
        byte[] iv = current.ivGenerator.generateIv(current.ivSizeBytes);
        if (iv == null || iv.length == 0) {
            return EMPTY_BYTES;
        }
        if (iv.length != current.ivSizeBytes) {
            throw new EncryptionException("IV generator produced invalid IV length");
        }
        return iv;
    }

    private static AlgorithmParameterSpec buildParameterSpec(byte[] salt, int iterations, byte[] iv) {
        if (iv != null && iv.length > 0) {
            return new PBEParameterSpec(salt, iterations, new IvParameterSpec(iv));
        }
        return new PBEParameterSpec(salt, iterations);
    }

    private InitializedState getState() {
        InitializedState current = this.state;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            current = this.state;
            if (current == null) {
                current = initState();
                this.state = current;
            }
            return current;
        }
    }

    private InitializedState initState() {
        if (password == null) {
            throw new IllegalStateException("PBE password must be configured");
        }
        if (algorithm == null || algorithm.isBlank()) {
            throw new IllegalStateException("PBE algorithm must be configured");
        }
        if (iterations <= 0) {
            throw new IllegalArgumentException("Key obtention iterations must be positive");
        }

        Provider resolvedProvider = configuredProvider;
        if (resolvedProvider == null && providerClassName != null) {
            resolvedProvider = GeneratorRegistry.instantiateProvider(providerClassName);
        }
        SaltGenerator saltGenerator = configuredSaltGenerator != null
                ? configuredSaltGenerator
                : GeneratorRegistry.resolveSaltGenerator(saltGeneratorClassName);
        IvGenerator ivGenerator = configuredIvGenerator != null
                ? configuredIvGenerator
                : GeneratorRegistry.resolveIvGenerator(ivGeneratorClassName);

        String trimmedAlgorithm = algorithm.trim();
        SecretKey pbeKey;
        int blockSize;
        char[] normalizedChars = null;
        try {
            SecretKeyFactory factory = createSecretKeyFactory(trimmedAlgorithm, resolvedProvider, providerName);
            normalizedChars = normalizeToNfc(password);
            PBEKeySpec keySpec = new PBEKeySpec(normalizedChars);
            try {
                pbeKey = factory.generateSecret(keySpec);
            } finally {
                keySpec.clearPassword();
            }
            Cipher probe = createCipher(trimmedAlgorithm, resolvedProvider, providerName);
            blockSize = probe.getBlockSize();
        } catch (GeneralSecurityException e) {
            throw new EncryptionException("Unable to initialize PBE encryptor for algorithm " + trimmedAlgorithm, e);
        } finally {
            if (normalizedChars != null) {
                Arrays.fill(normalizedChars, '\0');
            }
            Arrays.fill(password, '\0');
        }

        int saltSize = blockSize > 0 ? blockSize : DEFAULT_STREAM_SALT_SIZE_BYTES;
        int ivSize = blockSize > 0 ? blockSize : DEFAULT_STREAM_IV_SIZE_BYTES;
        return new InitializedState(
                trimmedAlgorithm,
                iterations,
                resolvedProvider,
                providerName,
                pbeKey,
                saltGenerator,
                ivGenerator,
                blockSize,
                saltSize,
                ivSize
        );
    }

    private static char[] normalizeToNfc(char[] chars) {
        String raw = new String(chars);
        String normalized = Normalizer.normalize(raw, Normalizer.Form.NFC);
        return normalized.toCharArray();
    }

    private static SecretKeyFactory createSecretKeyFactory(String algorithm, Provider provider, String providerName)
            throws GeneralSecurityException {
        if (provider != null) {
            return SecretKeyFactory.getInstance(algorithm, provider);
        }
        if (providerName != null) {
            return SecretKeyFactory.getInstance(algorithm, providerName);
        }
        return SecretKeyFactory.getInstance(algorithm);
    }

    private static Cipher createCipher(String algorithm, Provider provider, String providerName)
            throws GeneralSecurityException {
        if (provider != null) {
            return Cipher.getInstance(algorithm, provider);
        }
        if (providerName != null) {
            return Cipher.getInstance(algorithm, providerName);
        }
        return Cipher.getInstance(algorithm);
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static final class InitializedState {
        private final String algorithm;
        private final int iterations;
        private final Provider provider;
        private final String providerName;
        private final SecretKey pbeKey;
        private final SaltGenerator saltGenerator;
        private final IvGenerator ivGenerator;
        private final int blockSizeBytes;
        private final int saltSizeBytes;
        private final int ivSizeBytes;

        private InitializedState(
                String algorithm,
                int iterations,
                Provider provider,
                String providerName,
                SecretKey pbeKey,
                SaltGenerator saltGenerator,
                IvGenerator ivGenerator,
                int blockSizeBytes,
                int saltSizeBytes,
                int ivSizeBytes
        ) {
            this.algorithm = algorithm;
            this.iterations = iterations;
            this.provider = provider;
            this.providerName = providerName;
            this.pbeKey = pbeKey;
            this.saltGenerator = saltGenerator;
            this.ivGenerator = ivGenerator;
            this.blockSizeBytes = blockSizeBytes;
            this.saltSizeBytes = saltSizeBytes;
            this.ivSizeBytes = ivSizeBytes;
        }

        private Cipher createCipher() throws GeneralSecurityException {
            return JasyptCompatiblePBEByteEncryptor.createCipher(algorithm, provider, providerName);
        }
    }
}
