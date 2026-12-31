package com.ulisesbocchio.jasyptspringboot.encryptor;

import com.ulisesbocchio.jasyptspringboot.crypto.ByteEncryptor;
import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;
import com.ulisesbocchio.jasyptspringboot.crypto.FixedByteArrayIvGenerator;
import com.ulisesbocchio.jasyptspringboot.crypto.IvGenerator;
import com.ulisesbocchio.jasyptspringboot.crypto.NoIvGenerator;
import com.ulisesbocchio.jasyptspringboot.crypto.SaltGenerator;
import com.ulisesbocchio.jasyptspringboot.util.Singleton;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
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
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * AES-GCM encryptor that takes its key from a base64 encoded key or derives it from a password.
 * <p>
 * With a key, an encrypted value is {@code IV (12 bytes) | ciphertext and tag}.
 * <p>
 * With a password, an encrypted value is
 * {@code "JSB" 0x02 | iterations (4 bytes, big-endian) | salt (16 bytes) | IV (12 bytes) | ciphertext and tag}. The
 * key is derived from the password with the salt and iteration count found in the value, subject to the trusted
 * {@link SimpleGCMConfig#getMaxDecryptionIterations()} limit, and everything before the IV is authenticated as
 * additional data. Versions before 6.0 wrote password mode values as
 * {@code IV | ciphertext and tag} with a salt and iteration count that had to be known from configuration; such values
 * are only read when {@link SimpleGCMConfig#isLegacyDecryption()} is set.
 *
 * @author Sergio.U.Bocchio
 * @version $Id: $Id
 * @since 3.0.4
 */
@Slf4j
public class SimpleGCMByteEncryptor implements ByteEncryptor {

    /** Constant <code>AES_KEY_SIZE=256</code> */
    public static final int AES_KEY_SIZE = 256;
    /** Constant <code>AES_KEY_PASSWORD_SALT_LENGTH=16</code> */
    public static final int AES_KEY_PASSWORD_SALT_LENGTH = 16;
    /** Constant <code>GCM_IV_LENGTH=12</code> */
    public static final int GCM_IV_LENGTH = 12;
    /** Constant <code>GCM_TAG_LENGTH=128</code> */
    public static final int GCM_TAG_LENGTH = 128;
    /** Largest iteration count accepted from configuration. */
    public static final int MAX_KEY_ITERATIONS = 100_000_000;

    private static final byte[] PASSWORD_FORMAT_MAGIC = {'J', 'S', 'B', 2};
    private static final int PASSWORD_FORMAT_HEADER_LENGTH = PASSWORD_FORMAT_MAGIC.length + Integer.BYTES + AES_KEY_PASSWORD_SALT_LENGTH;
    private static final int MIN_ENCRYPTED_LENGTH = GCM_IV_LENGTH + GCM_TAG_LENGTH / 8;
    private static final byte[] NO_HEADER = new byte[0];

    private final Singleton<KeySource> keySource;
    private final String algorithm;
    private final Singleton<IvGenerator> ivGenerator;
    private final Supplier<Cipher> cipherSupplier;
    private final Function<String, SecretKeyFactory> secretKeyFactorySupplier;

    /** {@inheritDoc} */
    @SneakyThrows
    @Override
    public byte[] encrypt(byte[] message) {
        KeySource source = keySource.get();
        if (source.password == null) {
            return encrypt(source.key, NO_HEADER, message);
        }
        PasswordDerivedKey derived = source.password.nextEncryptionKey();
        return encrypt(derived.key, derived.header, message);
    }

    /** {@inheritDoc} */
    @SneakyThrows
    @Override
    public byte[] decrypt(byte[] encryptedMessage) {
        KeySource source = keySource.get();
        if (source.password == null) {
            if (encryptedMessage == null || encryptedMessage.length < MIN_ENCRYPTED_LENGTH) {
                throw decryptionFailure("AES-GCM decryption failed: encrypted value is too short.", null);
            }
            try {
                return decrypt(source.key, encryptedMessage, 0);
            } catch (GeneralSecurityException | IllegalArgumentException e) {
                throw decryptionFailure("AES-GCM decryption failed: the key is wrong or the encrypted value was altered.", e);
            }
        }
        return decryptWithPassword(source.password, encryptedMessage);
    }

    private byte[] encrypt(SecretKey key, byte[] header, byte[] message) throws GeneralSecurityException {
        byte[] iv = nextIv();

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
        if (encryptedMessage == null) {
            throw decryptionFailure("AES-GCM decryption failed: encrypted value is null.", null);
        }
        GeneralSecurityException failure = null;
        Integer iterations = readPasswordFormatIterations(encryptedMessage);
        boolean exceedsLimit = iterations != null && iterations > keys.maxDecryptionIterations;
        if (iterations != null && !exceedsLimit) {
            byte[] salt = Arrays.copyOfRange(encryptedMessage, PASSWORD_FORMAT_HEADER_LENGTH - AES_KEY_PASSWORD_SALT_LENGTH, PASSWORD_FORMAT_HEADER_LENGTH);
            try {
                return decrypt(keys.derive(salt, iterations), encryptedMessage, PASSWORD_FORMAT_HEADER_LENGTH);
            } catch (GeneralSecurityException e) {
                failure = e;
            }
        }
        if (!keys.legacyDecryption) {
            if (exceedsLimit) {
                throw decryptionFailure("AES-GCM decryption failed: the ciphertext iteration count exceeds the configured maximum.", null);
            }
            throw decryptionFailure(iterations != null ?
                    "AES-GCM decryption failed: the password is wrong or the encrypted value was altered." :
                    "AES-GCM decryption failed: the value is not in the password mode format written since version 6.0. "
                            + "If it is a legacy PBE value from 6.x or earlier under jasypt.encryptor.password, "
                            + "set jasypt.encryptor.algorithm=PBEWITHHMACSHA512ANDAES_256 or jasypt.encryptor.password-gcm-dual-read=true (or run 'jasypt upgrade'). "
                            + "If it was encrypted with jasypt.encryptor.gcm-secret-key-password before version 6.0, "
                            + "enable legacy decryption (jasypt.encryptor.gcm-legacy-decryption=true or SimpleGCMConfig.setLegacyDecryption(true)) "
                            + "to keep reading it, or re-encrypt it.", failure);
        }
        // A value written before 6.0 can start with the same bytes as the current format, so it is tried last as well.
        try {
            Assert.isTrue(encryptedMessage.length >= MIN_ENCRYPTED_LENGTH, "Encrypted value is too short");
            return decrypt(keys.legacyKey.get(), encryptedMessage, 0);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            if (exceedsLimit) {
                throw decryptionFailure("AES-GCM decryption failed: the ciphertext iteration count exceeds the configured maximum and legacy decryption failed.", e);
            }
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
        return Arrays.equals(magic, PASSWORD_FORMAT_MAGIC) && iterations > 0 ? iterations : null;
    }

    private static EncryptionException decryptionFailure(String message, Throwable cause) {
        return cause == null ? new EncryptionException(message) : new EncryptionException(message, cause);
    }

    private KeySource loadKeySource(SimpleGCMConfig config) {
        if (config.getActualKey() != null) {
            validateRawKeyBits(config.getActualKey(), config.getMinKeyBits());
            return new KeySource(config.getActualKey(), null);
        } else if (config.getSecretKeyPassword() != null) {
            Assert.notNull(config.getSecretKeySaltGenerator(), "Secret key Salt must be provided with password");
            Assert.notNull(config.getSecretKeyAlgorithm(), "Secret key algorithm must be provided with password");
            return new KeySource(null, new PasswordKeys(config, secretKeyFactorySupplier));
        } else {
            Assert.state(config.getSecretKey() != null || config.getSecretKeyResource() != null || config.getSecretKeyLocation() != null, "No key provided");
            SecretKey loaded = loadSecretKeyFromResource(config.loadSecretKeyResource());
            validateRawKeyBits(loaded, config.getMinKeyBits());
            return new KeySource(loaded, null);
        }
    }

    /**
     * Validates that a raw AES {@link SecretKey} has a valid AES key length (128, 192, or 256 bits) and meets
     * {@code minKeyBits} (when {@code minKeyBits > 0}). Non-extractable keys whose {@link SecretKey#getEncoded()}
     * returns {@code null} (for example HSM/PKCS#11 handles) are accepted as-is.
     *
     * @param key        the raw AES key to validate
     * @param minKeyBits minimum key length in bits ({@code 0} disables minimum-size enforcement)
     * @since 7.1.0
     */
    public static void validateRawKeyBits(SecretKey key, int minKeyBits) {
        if (minKeyBits < 0) {
            throw new IllegalArgumentException("AES-GCM minimum key size must be non-negative, got " + minKeyBits);
        }
        byte[] encoded = key.getEncoded();
        if (encoded == null) {
            return;
        }
        int bits = encoded.length * Byte.SIZE;
        if (bits != 128 && bits != 192 && bits != 256) {
            throw new IllegalArgumentException("Invalid AES-GCM key length: " + bits
                    + " bits (expected 128, 192, or 256 bits)");
        }
        if (minKeyBits > 0 && bits < minKeyBits) {
            throw new IllegalArgumentException("AES-GCM key size " + bits
                    + " bits is below the configured minimum of " + minKeyBits + " bits");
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
        try {
            return new SecretKeySpec(secretKeyBytes, "AES");
        } finally {
            Arrays.fill(secretKeyBytes, (byte) 0);
        }
    }

    /**
     * <p>generateSecretKey.</p>
     *
     * @return a {@link javax.crypto.SecretKey} object
     */
    @SneakyThrows
    public static SecretKey generateSecretKey() {
        KeyGenerator keyGenerator = KeyGenerator.getInstance("AES");
        keyGenerator.init(AES_KEY_SIZE, new SecureRandom());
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
        return deriveAESKey(password, salt, iterations, SecretKeyFactory.getInstance(algorithm));
    }

    @SneakyThrows
    private static SecretKey deriveAESKey(char[] password, byte[] salt, int iterations, SecretKeyFactory factory) {
        PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, AES_KEY_SIZE);
        byte[] encoded = null;
        try {
            encoded = factory.generateSecret(spec).getEncoded();
            return new SecretKeySpec(encoded, "AES");
        } finally {
            spec.clearPassword();
            if (encoded != null) {
                Arrays.fill(encoded, (byte) 0);
            }
        }
    }

    /**
     * <p>Constructor for SimpleGCMByteEncryptor.</p>
     *
     * @param config a {@link com.ulisesbocchio.jasyptspringboot.encryptor.SimpleGCMConfig} object
     */
    public SimpleGCMByteEncryptor(SimpleGCMConfig config) {
        this.keySource = Singleton.from(this::loadKeySource, config);
        this.ivGenerator = Singleton.from(() -> validateIvGenerator(config.getActualIvGenerator()));
        this.algorithm = config.getAlgorithm();
        Optional<Provider> actualProvider = config.getActualProvider();
        Optional<String> providerName = Optional.ofNullable(config.getProviderName())
                .filter(name -> !name.trim().isEmpty());
        this.cipherSupplier = actualProvider
                .<Supplier<Cipher>>map(provider -> () -> instantiateCipher(provider))
                .orElseGet(() -> providerName
                        .<Supplier<Cipher>>map(name -> () -> instantiateCipher(name))
                        .orElseGet(() -> this::instantiateCipher));
        this.secretKeyFactorySupplier = actualProvider
                .<Function<String, SecretKeyFactory>>map(provider -> alg -> instantiateSecretKeyFactory(alg, provider))
                .orElseGet(() -> providerName
                        .<Function<String, SecretKeyFactory>>map(name -> alg -> instantiateSecretKeyFactory(alg, name))
                        .orElseGet(() -> this::instantiateSecretKeyFactory));
    }

    private byte[] nextIv() {
        byte[] iv = this.ivGenerator.get().generateIv(GCM_IV_LENGTH);
        if (iv == null || iv.length != GCM_IV_LENGTH) {
            throw new IllegalStateException("GCM IV must be " + GCM_IV_LENGTH + " bytes long, got "
                    + (iv == null ? "null" : iv.length));
        }
        return iv;
    }

    private static IvGenerator validateIvGenerator(IvGenerator generator) {
        if (generator == null) {
            throw new IllegalArgumentException("AES-GCM requires a non-null random IvGenerator.");
        }
        if (generator instanceof FixedByteArrayIvGenerator
                || generator instanceof NoIvGenerator
                || !generator.includePlainIvInEncryptionResults()) {
            throw new IllegalArgumentException(
                    "AES-GCM requires a fresh random IV per encryption; "
                            + generator.getClass().getName() + " cannot be used.");
        }
        return generator;
    }

    @SneakyThrows
    private SecretKeyFactory instantiateSecretKeyFactory(String keyAlgorithm, Provider provider) {
        return SecretKeyFactory.getInstance(keyAlgorithm, provider);
    }

    @SneakyThrows
    private SecretKeyFactory instantiateSecretKeyFactory(String keyAlgorithm, String providerName) {
        return SecretKeyFactory.getInstance(keyAlgorithm, providerName);
    }

    @SneakyThrows
    private SecretKeyFactory instantiateSecretKeyFactory(String keyAlgorithm) {
        return SecretKeyFactory.getInstance(keyAlgorithm);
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
        private final int maxDecryptionIterations;
        private final int encryptionIterations;
        private final boolean perEncryptionSalt;
        private final SaltGenerator saltGenerator;
        private final Function<String, SecretKeyFactory> secretKeyFactorySupplier;
        private final Singleton<PasswordDerivedKey> encryptionKey;
        private final Singleton<SecretKey> legacyKey;
        private final DerivedKeyCache derivedKeys;

        private PasswordKeys(SimpleGCMConfig config, Function<String, SecretKeyFactory> secretKeyFactorySupplier) {
            this.password = config.getSecretKeyPasswordChars();
            this.keyAlgorithm = config.getSecretKeyAlgorithm();
            this.legacyDecryption = config.isLegacyDecryption();
            this.maxDecryptionIterations = checkIterations(config.getMaxDecryptionIterations());
            this.secretKeyFactorySupplier = secretKeyFactorySupplier;
            int cacheSize = config.getDerivedKeyCacheSize();
            Assert.isTrue(cacheSize > 0, "Derived key cache size must be positive");
            this.derivedKeys = new DerivedKeyCache(cacheSize, (salt, iterations) ->
                    deriveAESKey(password, salt, iterations, secretKeyFactorySupplier.apply(keyAlgorithm)));
            this.encryptionIterations = checkIterations(config.getSecretKeyIterations());
            this.perEncryptionSalt = config.isPerEncryptionSalt() && !config.hasExplicitSalt();
            this.saltGenerator = config.getSecretKeySaltGenerator();
            this.encryptionKey = Singleton.from(() -> buildEncryptionKey(true));
            int legacyIterations = legacyDecryption ? checkIterations(config.getLegacySecretKeyIterations()) : 0;
            SaltGenerator legacySaltGenerator = config.getLegacySecretKeySaltGenerator();
            this.legacyKey = Singleton.from(() ->
                    derive(legacySaltGenerator.generateSalt(AES_KEY_PASSWORD_SALT_LENGTH), legacyIterations));
        }

        private PasswordDerivedKey nextEncryptionKey() {
            return perEncryptionSalt ? buildEncryptionKey(false) : encryptionKey.get();
        }

        private PasswordDerivedKey buildEncryptionKey(boolean cacheDerivedKey) {
            Assert.state(encryptionIterations <= maxDecryptionIterations,
                    "Encryption iterations exceed the configured maximum decryption iterations");
            byte[] salt = saltGenerator.generateSalt(AES_KEY_PASSWORD_SALT_LENGTH);
            Assert.state(salt != null && salt.length == AES_KEY_PASSWORD_SALT_LENGTH,
                    "The salt must be " + AES_KEY_PASSWORD_SALT_LENGTH + " bytes long");
            byte[] header = ByteBuffer.allocate(PASSWORD_FORMAT_HEADER_LENGTH)
                    .put(PASSWORD_FORMAT_MAGIC)
                    .putInt(encryptionIterations)
                    .put(salt)
                    .array();
            SecretKey key = cacheDerivedKey
                    ? derive(salt, encryptionIterations)
                    : deriveAESKey(password, salt, encryptionIterations, secretKeyFactorySupplier.apply(keyAlgorithm));
            return new PasswordDerivedKey(header, key);
        }

        private static int checkIterations(int iterations) {
            Assert.isTrue(iterations > 0 && iterations <= MAX_KEY_ITERATIONS, "Key iterations must be between 1 and " + MAX_KEY_ITERATIONS);
            return iterations;
        }

        private SecretKey derive(byte[] salt, int iterations) {
            return derivedKeys.get(salt, iterations);
        }
    }

    DerivedKeyCache derivedKeyCacheForTesting() {
        KeySource source = keySource.get();
        return source.password == null ? null : source.password.derivedKeys;
    }

    /** Serializes cache misses without holding the cache lock during key derivation. */
    static final class DerivedKeyCache {
        private final Semaphore derivationPermit = new Semaphore(1);
        private final BiFunction<byte[], Integer, SecretKey> deriveKey;
        private final int maxSize;
        private final AtomicBoolean evictionWarned = new AtomicBoolean(false);
        private final Map<String, SecretKey> derivedKeys;

        DerivedKeyCache(BiFunction<byte[], Integer, SecretKey> deriveKey) {
            this(SimpleGCMConfig.DEFAULT_DERIVED_KEY_CACHE_SIZE, deriveKey);
        }

        DerivedKeyCache(int maxSize, BiFunction<byte[], Integer, SecretKey> deriveKey) {
            Assert.isTrue(maxSize > 0, "Derived key cache size must be positive");
            this.maxSize = maxSize;
            this.deriveKey = deriveKey;
            this.derivedKeys = new LinkedHashMap<String, SecretKey>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, SecretKey> eldest) {
                    if (size() > DerivedKeyCache.this.maxSize) {
                        if (evictionWarned.compareAndSet(false, true)) {
                            log.warn("Password-mode AES-GCM derived-key cache reached capacity ({}) and evicted an entry. "
                                    + "If startup or refresh slows down due to many distinct salts, raise "
                                    + "jasypt.encryptor.gcm-derived-key-cache-size, share a salt via "
                                    + "jasypt.encryptor.gcm-secret-key-salt, or use a raw AES-GCM key.",
                                    DerivedKeyCache.this.maxSize);
                        }
                        return true;
                    }
                    return false;
                }
            };
        }

        private synchronized SecretKey cached(String id) {
            return derivedKeys.get(id);
        }

        synchronized int size() {
            return derivedKeys.size();
        }

        boolean hasEvicted() {
            return evictionWarned.get();
        }

        SecretKey get(byte[] salt, int iterations) {
            String id = iterations + ":" + Base64.getEncoder().encodeToString(salt);
            SecretKey key = cached(id);
            if (key != null) {
                return key;
            }
            derivationPermit.acquireUninterruptibly();
            try {
                key = cached(id);
                if (key == null) {
                    key = deriveKey.apply(salt, iterations);
                    synchronized (this) {
                        derivedKeys.put(id, key);
                    }
                }
                return key;
            } finally {
                derivationPermit.release();
            }
        }
    }
}
