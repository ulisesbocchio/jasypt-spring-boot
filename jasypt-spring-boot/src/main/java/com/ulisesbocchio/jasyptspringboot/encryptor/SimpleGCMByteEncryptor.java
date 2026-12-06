package com.ulisesbocchio.jasyptspringboot.encryptor;

import com.ulisesbocchio.jasyptspringboot.util.Singleton;
import lombok.SneakyThrows;
import org.jasypt.encryption.ByteEncryptor;
import org.jasypt.exceptions.EncryptionOperationNotPossibleException;
import org.jasypt.iv.IvGenerator;
import org.jasypt.salt.SaltGenerator;
import org.springframework.core.io.Resource;
import org.springframework.util.Assert;
import org.springframework.util.FileCopyUtils;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.Provider;
import java.security.SecureRandom;
import java.security.spec.KeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * AES-GCM encryptor that takes its key from a base64 encoded key or derives it from a password.
 * <p>
 * With a key, an encrypted value is {@code IV (12 bytes) | ciphertext and tag}.
 * <p>
 * With a password, an encrypted value is
 * {@code "JSB" 0x02 | iterations (4 bytes, big-endian) | salt (16 bytes) | IV (12 bytes) | ciphertext and tag}. The
 * key is derived from the password with the salt and iteration count found in the value, and everything before the IV
 * is authenticated as additional data. Versions before 6.0 wrote password mode values as
 * {@code IV | ciphertext and tag} with a salt and iteration count that had to be known from configuration; such values
 * are only read when {@link SimpleGCMConfig#isLegacyDecryption()} is set.
 *
 * @author Sergio.U.Bocchio
 * @version $Id: $Id
 */
public class SimpleGCMByteEncryptor implements ByteEncryptor {

    /** Constant <code>AES_KEY_SIZE=256</code> */
    public static final int AES_KEY_SIZE = 256;
    /** Constant <code>AES_KEY_PASSWORD_SALT_LENGTH=16</code> */
    public static final int AES_KEY_PASSWORD_SALT_LENGTH = 16;
    /** Constant <code>GCM_IV_LENGTH=12</code> */
    public static final int GCM_IV_LENGTH = 12;
    /** Constant <code>GCM_TAG_LENGTH=128</code> */
    public static final int GCM_TAG_LENGTH = 128;
    /** Largest iteration count accepted from configuration or from an encrypted value. */
    public static final int MAX_KEY_ITERATIONS = 100_000_000;

    private static final byte[] PASSWORD_FORMAT_MAGIC = {'J', 'S', 'B', 2};
    private static final int PASSWORD_FORMAT_HEADER_LENGTH = PASSWORD_FORMAT_MAGIC.length + Integer.BYTES + AES_KEY_PASSWORD_SALT_LENGTH;
    private static final int MIN_ENCRYPTED_LENGTH = GCM_IV_LENGTH + GCM_TAG_LENGTH / 8;
    private static final int DERIVED_KEY_CACHE_SIZE = 64;
    private static final byte[] NO_HEADER = new byte[0];

    private final Singleton<KeySource> keySource;
    private final String algorithm;
    private final Singleton<IvGenerator> ivGenerator;
    private final Supplier<Cipher> cipherSupplier;

    /** {@inheritDoc} */
    @SneakyThrows
    @Override
    public byte[] encrypt(byte[] message) {
        KeySource source = keySource.get();
        if (source.password == null) {
            return encrypt(source.key, NO_HEADER, message);
        }
        PasswordDerivedKey derived = source.password.encryptionKey.get();
        return encrypt(derived.key, derived.header, message);
    }

    /** {@inheritDoc} */
    @SneakyThrows
    @Override
    public byte[] decrypt(byte[] encryptedMessage) {
        KeySource source = keySource.get();
        if (source.password == null) {
            return decrypt(source.key, encryptedMessage, 0);
        }
        return decryptWithPassword(source.password, encryptedMessage);
    }

    private byte[] encrypt(SecretKey key, byte[] header, byte[] message) throws GeneralSecurityException {
        byte[] iv = this.ivGenerator.get().generateIv(GCM_IV_LENGTH);

        Cipher cipher = cipherSupplier.get();
        cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_LENGTH, iv));
        if (header.length > 0) {
            cipher.updateAAD(header);
        }
        byte[] cipherText = cipher.doFinal(message);

        return ByteBuffer.allocate(header.length + GCM_IV_LENGTH + cipherText.length)
                .put(header)
                .put(iv)
                .put(cipherText)
                .array();
    }

    private byte[] decrypt(SecretKey key, byte[] encryptedMessage, int headerLength) throws GeneralSecurityException {
        Cipher cipher = cipherSupplier.get();
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_LENGTH, encryptedMessage, headerLength, GCM_IV_LENGTH));
        if (headerLength > 0) {
            cipher.updateAAD(encryptedMessage, 0, headerLength);
        }
        int offset = headerLength + GCM_IV_LENGTH;
        return cipher.doFinal(encryptedMessage, offset, encryptedMessage.length - offset);
    }

    private byte[] decryptWithPassword(PasswordKeys keys, byte[] encryptedMessage) {
        GeneralSecurityException failure = null;
        Integer iterations = readPasswordFormatIterations(encryptedMessage);
        if (iterations != null) {
            byte[] salt = Arrays.copyOfRange(encryptedMessage, PASSWORD_FORMAT_HEADER_LENGTH - AES_KEY_PASSWORD_SALT_LENGTH, PASSWORD_FORMAT_HEADER_LENGTH);
            try {
                return decrypt(keys.derive(salt, iterations), encryptedMessage, PASSWORD_FORMAT_HEADER_LENGTH);
            } catch (GeneralSecurityException e) {
                failure = e;
            }
        }
        if (!keys.legacyDecryption) {
            throw decryptionFailure(iterations != null ?
                    "AES-GCM decryption failed: the password is wrong or the encrypted value was altered." :
                    "AES-GCM decryption failed: the value is not in the password mode format written since version 5.0. "
                            + "If it was encrypted by an earlier version, enable legacy decryption "
                            + "(jasypt.encryptor.gcm-legacy-decryption=true or SimpleGCMConfig.setLegacyDecryption(true)) "
                            + "to keep reading it, or re-encrypt it.", failure);
        }
        // A value written before 6.0 can start with the same bytes as the current format, so it is tried last as well.
        try {
            Assert.isTrue(encryptedMessage.length >= MIN_ENCRYPTED_LENGTH, "Encrypted value is too short");
            return decrypt(keys.legacyKey.get(), encryptedMessage, 0);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw decryptionFailure("AES-GCM decryption failed, both in the current format and in the format written "
                    + "before version 6.0: the password, or the salt or iteration count used before 6.0, is wrong, or the "
                    + "encrypted value was altered.", e);
        }
    }

    /**
     * @return the iteration count stored in a password mode value, or {@code null} when the value does not have the
     * password mode header
     */
    private static Integer readPasswordFormatIterations(byte[] encryptedMessage) {
        if (encryptedMessage.length < PASSWORD_FORMAT_HEADER_LENGTH + MIN_ENCRYPTED_LENGTH) {
            return null;
        }
        ByteBuffer header = ByteBuffer.wrap(encryptedMessage, 0, PASSWORD_FORMAT_HEADER_LENGTH);
        byte[] magic = new byte[PASSWORD_FORMAT_MAGIC.length];
        header.get(magic);
        int iterations = header.getInt();
        return Arrays.equals(magic, PASSWORD_FORMAT_MAGIC) && iterations > 0 && iterations <= MAX_KEY_ITERATIONS ? iterations : null;
    }

    private static EncryptionOperationNotPossibleException decryptionFailure(String message, Throwable cause) {
        EncryptionOperationNotPossibleException exception = new EncryptionOperationNotPossibleException(message);
        if (cause != null) {
            exception.initCause(cause);
        }
        return exception;
    }

    private KeySource loadKeySource(SimpleGCMConfig config) {
        if (config.getActualKey() != null) {
            return new KeySource(config.getActualKey(), null);
        } else if (config.getSecretKeyPassword() != null) {
            Assert.notNull(config.getSecretKeySaltGenerator(), "Secret key Salt must be provided with password");
            Assert.notNull(config.getSecretKeyAlgorithm(), "Secret key algorithm must be provided with password");
            return new KeySource(null, new PasswordKeys(config));
        } else {
            Assert.state(config.getSecretKey() != null || config.getSecretKeyResource() != null || config.getSecretKeyLocation() != null, "No key provided");
            return new KeySource(loadSecretKeyFromResource(config.loadSecretKeyResource()), null);
        }
    }

    @SneakyThrows
    private byte[] getResourceBytes(Resource resource) {
        return FileCopyUtils.copyToByteArray(resource.getInputStream());
    }

    @SneakyThrows
    private SecretKey loadSecretKeyFromResource(Resource resource) {
        String encodedSecretKey = new String(getResourceBytes(resource), StandardCharsets.UTF_8).trim();
        byte[] secretKeyBytes = Base64.getDecoder().decode(encodedSecretKey);
        return new SecretKeySpec(secretKeyBytes, "AES");
    }

    /**
     * <p>generateSecretKey.</p>
     *
     * @return a {@link javax.crypto.SecretKey} object
     */
    @SneakyThrows
    public static SecretKey generateSecretKey() {
        KeyGenerator keyGenerator = KeyGenerator.getInstance("AES");
        SecureRandom random = SecureRandom.getInstanceStrong();
        keyGenerator.init(AES_KEY_SIZE, random);
        return keyGenerator.generateKey();
    }

    /**
     * <p>generateBase64EncodedSecretKey.</p>
     *
     * @return a {@link java.lang.String} object
     */
    @SneakyThrows
    public static String generateBase64EncodedSecretKey() {
        SecretKey key = generateSecretKey();
        byte[] secretKeyBytes = key.getEncoded();
        return Base64.getEncoder().encodeToString(secretKeyBytes);
    }

    /**
     * <p>getAESKeyFromPassword.</p>
     *
     * @param password an array of {@link char} objects
     * @param saltGenerator a {@link org.jasypt.salt.SaltGenerator} object
     * @param iterations a int
     * @param algorithm a {@link java.lang.String} object
     * @return a {@link javax.crypto.SecretKey} object
     */
    public static SecretKey getAESKeyFromPassword(char[] password, SaltGenerator saltGenerator, int iterations, String algorithm){
        return getAESKeyFromPassword(password, saltGenerator.generateSalt(AES_KEY_PASSWORD_SALT_LENGTH), iterations, algorithm);
    }

    /**
     * <p>getAESKeyFromPassword.</p>
     *
     * @param password an array of {@link char} objects
     * @param salt an array of {@link byte} objects
     * @param iterations a int
     * @param algorithm a {@link java.lang.String} object
     * @return a {@link javax.crypto.SecretKey} object
     */
    @SneakyThrows
    public static SecretKey getAESKeyFromPassword(char[] password, byte[] salt, int iterations, String algorithm){
        SecretKeyFactory factory = SecretKeyFactory.getInstance(algorithm);
        KeySpec spec = new PBEKeySpec(password, salt, iterations, AES_KEY_SIZE);
        return new SecretKeySpec(factory.generateSecret(spec).getEncoded(), "AES");
    }

    /**
     * <p>Constructor for SimpleGCMByteEncryptor.</p>
     *
     * @param config a {@link com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMConfig} object
     */
    public SimpleGCMByteEncryptor(SimpleGCMConfig config) {
        this.keySource = Singleton.from(this::loadKeySource, config);
        this.ivGenerator = Singleton.from(config::getActualIvGenerator);
        this.algorithm = config.getAlgorithm();
        this.cipherSupplier = config.getActualProvider()
                .<Supplier<Cipher>>map(provider -> () -> instantiateCipher(provider))
                .orElseGet(() -> Optional.ofNullable(config.getProviderName())
                        .filter(name -> !name.trim().isEmpty())
                        .<Supplier<Cipher>>map(name -> () -> instantiateCipher(name))
                        .orElseGet(() -> this::instantiateCipher));
    }

    @SneakyThrows
    private Cipher instantiateCipher(Provider provider) {
        return Cipher.getInstance(algorithm, provider);
    }

    @SneakyThrows
    private Cipher instantiateCipher(String providerName) {
        return Cipher.getInstance(algorithm, providerName);
    }

    @SneakyThrows
    private Cipher instantiateCipher() {
        return Cipher.getInstance(algorithm);
    }

    /** Either a key that was given as such, or the means to derive keys from a password. */
    private static final class KeySource {
        private final SecretKey key;
        private final PasswordKeys password;

        private KeySource(SecretKey key, PasswordKeys password) {
            this.key = key;
            this.password = password;
        }
    }

    private static final class PasswordDerivedKey {
        private final byte[] header;
        private final SecretKey key;

        private PasswordDerivedKey(byte[] header, SecretKey key) {
            this.header = header;
            this.key = key;
        }
    }

    /**
     * Keys derived from one password. Deriving a key is deliberately slow, so each key is derived once: the
     * encryption key on first encryption, and one key per distinct salt and iteration count found while decrypting.
     */
    private static final class PasswordKeys {
        private final char[] password;
        private final String keyAlgorithm;
        private final boolean legacyDecryption;
        private final Singleton<PasswordDerivedKey> encryptionKey;
        private final Singleton<SecretKey> legacyKey;
        private final Map<String, SecretKey> derivedKeys = new LinkedHashMap<String, SecretKey>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, SecretKey> eldest) {
                return size() > DERIVED_KEY_CACHE_SIZE;
            }
        };

        private PasswordKeys(SimpleGCMConfig config) {
            this.password = config.getSecretKeyPasswordChars();
            this.keyAlgorithm = config.getSecretKeyAlgorithm();
            this.legacyDecryption = config.isLegacyDecryption();
            int iterations = checkIterations(config.getSecretKeyIterations());
            SaltGenerator saltGenerator = config.getSecretKeySaltGenerator();
            this.encryptionKey = Singleton.from(() -> {
                byte[] salt = saltGenerator.generateSalt(AES_KEY_PASSWORD_SALT_LENGTH);
                Assert.state(salt != null && salt.length == AES_KEY_PASSWORD_SALT_LENGTH, "The salt must be " + AES_KEY_PASSWORD_SALT_LENGTH + " bytes long");
                byte[] header = ByteBuffer.allocate(PASSWORD_FORMAT_HEADER_LENGTH)
                        .put(PASSWORD_FORMAT_MAGIC)
                        .putInt(iterations)
                        .put(salt)
                        .array();
                return new PasswordDerivedKey(header, derive(salt, iterations));
            });
            int legacyIterations = legacyDecryption ? checkIterations(config.getLegacySecretKeyIterations()) : 0;
            SaltGenerator legacySaltGenerator = config.getLegacySecretKeySaltGenerator();
            this.legacyKey = Singleton.from(() ->
                    getAESKeyFromPassword(password, legacySaltGenerator, legacyIterations, keyAlgorithm));
        }

        private static int checkIterations(int iterations) {
            Assert.isTrue(iterations > 0 && iterations <= MAX_KEY_ITERATIONS, "Key iterations must be between 1 and " + MAX_KEY_ITERATIONS);
            return iterations;
        }

        private synchronized SecretKey derive(byte[] salt, int iterations) {
            return derivedKeys.computeIfAbsent(iterations + ":" + Base64.getEncoder().encodeToString(salt),
                    k -> getAESKeyFromPassword(password, salt, iterations, keyAlgorithm));
        }
    }
}
