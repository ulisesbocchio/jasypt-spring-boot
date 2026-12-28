package com.ulisesbocchio.jasyptspringboot.encryptor;

import org.jasypt.exceptions.EncryptionOperationNotPossibleException;
import org.junit.jupiter.api.Test;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.NoSuchProviderException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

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
    void enforcesConfiguredLimitBeforeDerivingEvenOnCacheHit() {
        SimpleGCMByteEncryptor writer = new SimpleGCMByteEncryptor(config(4, 4));
        byte[] ciphertext = writer.encrypt(MESSAGE);
        SimpleGCMByteEncryptor limited = new SimpleGCMByteEncryptor(config(1, 3));
        EncryptionOperationNotPossibleException failure = assertThrows(EncryptionOperationNotPossibleException.class,
                () -> limited.decrypt(ciphertext));
        assertTrue(failure.getMessage().contains("exceeds the configured maximum"));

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
            Future<SecretKey> otherMiss = executor.submit(() -> {
                otherStarted.countDown();
                return cache.get(new byte[]{3}, 1);
            });
            assertTrue(otherStarted.await(5, TimeUnit.SECONDS));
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
        SimpleGCMByteEncryptor.DerivedKeyCache cache = new SimpleGCMByteEncryptor.DerivedKeyCache((salt, iterations) -> {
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
    void passwordDerivationHonorsConfiguredProviderName() {
        SimpleGCMConfig config = config(1, 10);
        config.setProviderName("nonexistent-provider-for-pbkdf2");
        SimpleGCMByteEncryptor encryptor = new SimpleGCMByteEncryptor(config);
        assertThrows(NoSuchProviderException.class, () -> encryptor.encrypt(MESSAGE));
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
