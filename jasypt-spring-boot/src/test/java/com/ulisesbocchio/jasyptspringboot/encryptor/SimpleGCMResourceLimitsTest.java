package com.ulisesbocchio.jasyptspringboot.encryptor;

import org.jasypt.exceptions.EncryptionOperationNotPossibleException;
import org.junit.jupiter.api.Test;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactorySpi;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.Provider;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.KeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class SimpleGCMResourceLimitsTest {
    private static final byte[] MESSAGE = "synthetic resource limit test message".getBytes(StandardCharsets.UTF_8);
    private static final AtomicBoolean PROVIDER_CANARY_INIT = new AtomicBoolean(false);
    private static final AtomicBoolean IV_CANARY_INIT = new AtomicBoolean(false);

    private SimpleGCMConfig config(int encryptionIterations, int maxDecryptionIterations) {
        SimpleGCMConfig config = new SimpleGCMConfig();
        config.setSecretKeyPassword("synthetic password");
        config.setSecretKeyIterations(encryptionIterations);
        config.setMaxDecryptionIterations(maxDecryptionIterations);
        return config;
    }

    @Test
    void enforcesConfiguredLimitBeforeDerivingEvenOnCacheHit() throws Exception {
        SimpleGCMByteEncryptor writer = new SimpleGCMByteEncryptor(config(4, 4));
        byte[] ciphertext = writer.encrypt(MESSAGE);

        // Uncached rejection
        SimpleGCMByteEncryptor limited = new SimpleGCMByteEncryptor(config(1, 3));
        EncryptionOperationNotPossibleException failure = assertThrows(EncryptionOperationNotPossibleException.class,
                () -> limited.decrypt(ciphertext));
        assertTrue(failure.getMessage().contains("exceeds the configured maximum"));

        // Seed the derived-key cache with the exact same (salt, 4) entry via the legacy path,
        // then verify header-bearing ciphertext still enforces the configured iteration ceiling.
        byte[] headerSalt = Arrays.copyOfRange(ciphertext, 8, 24);
        SimpleGCMConfig seededConfig = config(1, 3);
        seededConfig.setLegacyDecryption(true);
        seededConfig.setLegacySecretKeyIterations(4);
        seededConfig.setSecretKeySalt(Base64.getEncoder().encodeToString(headerSalt));
        byte[] legacyIv = new byte[12];
        legacyIv[0] = 7;
        SecretKey key = SimpleGCMByteEncryptor.getAESKeyFromPassword(
                seededConfig.getSecretKeyPasswordChars(), headerSalt, 4, seededConfig.getSecretKeyAlgorithm());
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, legacyIv));
        byte[] legacyBody = cipher.doFinal(MESSAGE);
        byte[] legacyCiphertext = ByteBuffer.allocate(legacyIv.length + legacyBody.length).put(legacyIv).put(legacyBody).array();

        SimpleGCMByteEncryptor cachedLimited = new SimpleGCMByteEncryptor(seededConfig);
        assertArrayEquals(MESSAGE, cachedLimited.decrypt(legacyCiphertext));
        EncryptionOperationNotPossibleException cachedFailure = assertThrows(EncryptionOperationNotPossibleException.class,
                () -> cachedLimited.decrypt(ciphertext));
        assertTrue(cachedFailure.getMessage().contains("exceeds the configured maximum"));

        assertArrayEquals(MESSAGE, new SimpleGCMByteEncryptor(config(1, 4)).decrypt(ciphertext));
        assertArrayEquals(MESSAGE, new SimpleGCMByteEncryptor(config(3, 3)).decrypt(
                new SimpleGCMByteEncryptor(config(3, 3)).encrypt(MESSAGE)));
    }

    @Test
    void refusesToEncryptWithIterationsAboveTheConfiguredLimit() {
        SimpleGCMByteEncryptor encryptor = new SimpleGCMByteEncryptor(config(4, 3));
        assertThrows(IllegalStateException.class, () -> encryptor.encrypt(MESSAGE));
    }

    @Test
    void rejectsInvalidLimitsAndInvalidHeaderCounts() {
        for (int limit : new int[]{0, -1, SimpleGCMByteEncryptor.MAX_KEY_ITERATIONS + 1}) {
            SimpleGCMByteEncryptor encryptor = new SimpleGCMByteEncryptor(config(1, limit));
            assertThrows(IllegalArgumentException.class, () -> encryptor.decrypt(new byte[0]));
        }
        SimpleGCMByteEncryptor encryptor = new SimpleGCMByteEncryptor(config(1, 2));
        byte[] ciphertext = encryptor.encrypt(MESSAGE);
        for (int count : new int[]{0, -1, 3}) {
            byte[] altered = ciphertext.clone();
            ByteBuffer.wrap(altered, 4, 4).putInt(count);
            assertThrows(EncryptionOperationNotPossibleException.class, () -> encryptor.decrypt(altered));
        }
    }

    @Test
    void legacyCiphertextWithHeaderCollisionAboveLimitStillDecrypts() throws Exception {
        SimpleGCMConfig config = config(1, 2);
        config.setLegacyDecryption(true);
        config.setLegacySecretKeyIterations(1);
        byte[] iv = ByteBuffer.allocate(12).put(new byte[]{'J', 'S', 'B', 2}).putInt(3).putInt(42).array();
        SecretKey key = SimpleGCMByteEncryptor.getAESKeyFromPassword(
                config.getSecretKeyPasswordChars(), new byte[16], 1, config.getSecretKeyAlgorithm());
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
        byte[] encrypted = cipher.doFinal(MESSAGE);
        byte[] legacy = ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted).array();
        assertArrayEquals(MESSAGE, new SimpleGCMByteEncryptor(config).decrypt(legacy));
    }

    @Test
    void trustedLegacyIterationsAreIndependentOfCiphertextCeiling() {
        SimpleGCMConfig config = config(1, 2);
        config.setSecretKeyPassword(LegacyValues.PASSWORD);
        config.setLegacyDecryption(true);
        assertEquals(LegacyValues.PLAIN_TEXT,
                new SimpleGCMStringEncryptor(config).decrypt(LegacyValues.GCM_PASSWORD_DEFAULTS));
    }

    @Test
    void cacheHitsDoNotWaitForMissAndMissesAreSerialized() throws Exception {
        CountDownLatch deriving = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch otherStarted = new CountDownLatch(1);
        CountDownLatch otherDeriving = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        SecretKey key = new SecretKeySpec(new byte[16], "AES");
        SimpleGCMByteEncryptor.DerivedKeyCache cache = new SimpleGCMByteEncryptor.DerivedKeyCache((salt, iterations) -> {
            calls.incrementAndGet();
            if (salt[0] == 3) {
                otherDeriving.countDown();
            }
            if (salt[0] == 2) {
                deriving.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) {
                        throw new AssertionError("timed out waiting for release");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
            }
            return key;
        });
        cache.get(new byte[]{1}, 1);
        ExecutorService executor = Executors.newFixedThreadPool(4);
        try {
            Future<SecretKey> firstMiss = executor.submit(() -> cache.get(new byte[]{2}, 1));
            assertTrue(deriving.await(5, TimeUnit.SECONDS));
            Future<SecretKey> hit = executor.submit(() -> cache.get(new byte[]{1}, 1));
            assertSame(key, hit.get(2, TimeUnit.SECONDS));
            Future<SecretKey> sameMiss = executor.submit(() -> cache.get(new byte[]{2}, 1));
            AtomicReference<Thread> otherThread = new AtomicReference<>();
            Future<SecretKey> otherMiss = executor.submit(() -> {
                otherThread.set(Thread.currentThread());
                otherStarted.countDown();
                return cache.get(new byte[]{3}, 1);
            });
            assertTrue(otherStarted.await(5, TimeUnit.SECONDS));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (true) {
                Thread.State state = otherThread.get().getState();
                if (state == Thread.State.WAITING || state == Thread.State.TIMED_WAITING) {
                    break;
                }
                if (System.nanoTime() > deadline) {
                    fail("Timed out waiting for distinct-key worker to block on semaphore (state=" + state + ")");
                }
                Thread.onSpinWait();
            }
            assertFalse(otherDeriving.await(100, TimeUnit.MILLISECONDS));
            release.countDown();
            assertSame(key, firstMiss.get(5, TimeUnit.SECONDS));
            assertSame(key, sameMiss.get(5, TimeUnit.SECONDS));
            assertSame(key, otherMiss.get(5, TimeUnit.SECONDS));
            assertEquals(3, calls.get());
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void cacheIsBoundedAndRetriesFailedDerivations() {
        AtomicInteger calls = new AtomicInteger();
        SecretKey key = new SecretKeySpec(new byte[16], "AES");
        SimpleGCMByteEncryptor.DerivedKeyCache cache = new SimpleGCMByteEncryptor.DerivedKeyCache(64, (salt, iterations) -> {
            if (calls.incrementAndGet() == 1) {
                throw new IllegalStateException("synthetic failure");
            }
            return key;
        });
        assertThrows(IllegalStateException.class, () -> cache.get(new byte[]{0}, 1));
        for (int i = 0; i < 65; i++) {
            assertSame(key, cache.get(new byte[]{(byte) i}, 1));
        }
        assertSame(key, cache.get(new byte[]{0}, 1));
        assertEquals(67, calls.get());
    }

    @Test
    void derivedKeyCacheSizeDefaultsTo512AndRejectsNonPositiveValues() {
        SimpleGCMConfig defaults = new SimpleGCMConfig();
        assertEquals(512, defaults.getDerivedKeyCacheSize());

        SimpleGCMConfig zero = config(1, 10);
        zero.setDerivedKeyCacheSize(0);
        SimpleGCMByteEncryptor zeroEncryptor = new SimpleGCMByteEncryptor(zero);
        assertThrows(IllegalArgumentException.class, () -> zeroEncryptor.encrypt(MESSAGE));

        SimpleGCMConfig custom = config(1, 10);
        custom.setDerivedKeyCacheSize(2);
        SimpleGCMByteEncryptor customEncryptor = new SimpleGCMByteEncryptor(custom);
        byte[] ct1 = new SimpleGCMByteEncryptor(config(1, 10)).encrypt(MESSAGE);
        byte[] ct2 = new SimpleGCMByteEncryptor(config(1, 10)).encrypt(MESSAGE);
        byte[] ct3 = new SimpleGCMByteEncryptor(config(1, 10)).encrypt(MESSAGE);
        assertArrayEquals(MESSAGE, customEncryptor.decrypt(ct1));
        assertArrayEquals(MESSAGE, customEncryptor.decrypt(ct2));
        assertEquals(2, customEncryptor.derivedKeyCacheForTesting().size());
        assertFalse(customEncryptor.derivedKeyCacheForTesting().hasEvicted());
        assertArrayEquals(MESSAGE, customEncryptor.decrypt(ct3));
        assertEquals(2, customEncryptor.derivedKeyCacheForTesting().size());
        assertTrue(customEncryptor.derivedKeyCacheForTesting().hasEvicted());
    }

    @Test
    void rawKeyDecryptionNormalizesShortTamperedAndWrongKeyFailures() {
        SimpleGCMConfig firstConfig = new SimpleGCMConfig();
        firstConfig.setSecretKey(SimpleGCMByteEncryptor.generateBase64EncodedSecretKey());
        SimpleGCMByteEncryptor first = new SimpleGCMByteEncryptor(firstConfig);

        SimpleGCMConfig otherConfig = new SimpleGCMConfig();
        otherConfig.setSecretKey(SimpleGCMByteEncryptor.generateBase64EncodedSecretKey());
        SimpleGCMByteEncryptor other = new SimpleGCMByteEncryptor(otherConfig);

        byte[] ciphertext = first.encrypt(MESSAGE);
        assertThrows(EncryptionOperationNotPossibleException.class, () -> other.decrypt(ciphertext));
        assertThrows(EncryptionOperationNotPossibleException.class, () -> first.decrypt(new byte[5]));
        assertThrows(EncryptionOperationNotPossibleException.class, () -> first.decrypt(null));

        SimpleGCMStringEncryptor stringEncryptor = new SimpleGCMStringEncryptor(first);
        String encrypted = stringEncryptor.encrypt("hello-gcm");
        assertEquals("hello-gcm", stringEncryptor.decrypt(encrypted));
    }

    @Test
    void passwordDerivationHonorsConfiguredProvider() {
        RecordingKeyFactoryProvider.INVOKED.set(false);
        SimpleGCMConfig config = config(1, 10);
        config.setProviderClassName(RecordingKeyFactoryProvider.class.getName());
        SimpleGCMByteEncryptor encryptor = new SimpleGCMByteEncryptor(config);

        InvalidKeySpecException failure = assertThrows(InvalidKeySpecException.class, () -> encryptor.encrypt(MESSAGE));
        assertTrue(RecordingKeyFactoryProvider.INVOKED.get());
        assertEquals("recording-kdf-provider-invoked", failure.getMessage());
    }

    public static final class RecordingKeyFactoryProvider extends Provider {
        static final AtomicBoolean INVOKED = new AtomicBoolean(false);

        public RecordingKeyFactoryProvider() {
            super("RecordingKdfProvider", "1.0", "Verifies SecretKeyFactory provider routing");
            putService(new Service(this, "SecretKeyFactory", "PBKDF2WithHmacSHA256",
                    RecordingSecretKeyFactorySpi.class.getName(), null, null) {
                @Override
                public Object newInstance(Object constructorParameter) {
                    return new RecordingSecretKeyFactorySpi();
                }
            });
        }
    }

    public static final class RecordingSecretKeyFactorySpi extends SecretKeyFactorySpi {
        @Override
        protected SecretKey engineGenerateSecret(KeySpec keySpec) throws InvalidKeySpecException {
            RecordingKeyFactoryProvider.INVOKED.set(true);
            throw new InvalidKeySpecException("recording-kdf-provider-invoked");
        }

        @Override
        protected KeySpec engineGetKeySpec(SecretKey key, Class<?> keySpec) {
            throw new UnsupportedOperationException();
        }

        @Override
        protected SecretKey engineTranslateKey(SecretKey key) throws InvalidKeyException {
            throw new InvalidKeyException();
        }
    }

    @Test
    void configRejectsWrongReflectiveClassesWithoutInitializingThem() {
        SimpleGCMConfig badProvider = new SimpleGCMConfig();
        badProvider.setProviderClassName(SimpleGCMResourceLimitsTest.class.getName() + "$ProviderCanary");
        assertThrows(IllegalArgumentException.class, badProvider::getActualProvider);
        assertFalse(PROVIDER_CANARY_INIT.get());

        SimpleGCMConfig badIv = new SimpleGCMConfig();
        badIv.setIvGeneratorClassName(SimpleGCMResourceLimitsTest.class.getName() + "$IvCanary");
        assertThrows(IllegalArgumentException.class, badIv::getActualIvGenerator);
        assertFalse(IV_CANARY_INIT.get());
    }

    static final class ProviderCanary {
        static {
            PROVIDER_CANARY_INIT.set(true);
        }
    }

    static final class IvCanary {
        static {
            IV_CANARY_INIT.set(true);
        }
    }
}
