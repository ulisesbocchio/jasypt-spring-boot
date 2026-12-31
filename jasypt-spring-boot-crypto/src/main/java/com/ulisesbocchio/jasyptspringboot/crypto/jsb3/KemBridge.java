package com.ulisesbocchio.jasyptspringboot.crypto.jsb3;

import com.ulisesbocchio.jasyptspringboot.crypto.EncryptionException;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.Provider;
import java.security.PublicKey;
import java.security.Security;
import java.security.spec.AlgorithmParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;

/**
 * Runtime-adaptive bridge for NIST FIPS 203 {@code ML-KEM} ({@code ML-KEM-768} and {@code ML-KEM-1024}):
 * <ul>
 *   <li>On Java 24/25+: uses native OpenJDK JEP 496 ({@code javax.crypto.KEM} + {@code ML-KEM}) with zero external dependencies.</li>
 *   <li>On Java 21 with Bouncy Castle ({@code bcprov-jdk18on >= 1.79}): uses {@code javax.crypto.KEM} backed by BC.</li>
 *   <li>On Java 17 with Bouncy Castle ({@code bcprov-jdk18on >= 1.79}): falls back to BC's {@code KeyGenerator("ML-KEM")}
 *       with {@code KEMGenerateSpec} / {@code KEMExtractSpec}.</li>
 * </ul>
 * Compiles cleanly with {@code --release 17} and adds zero compile-time or runtime third-party dependencies.
 *
 * @since 7.2.0
 */
public final class KemBridge {

    private static volatile Provider cachedBcProvider;
    private static volatile boolean bcLookupAttempted;

    // NIST FIPS 203 ASN.1 DER OIDs inside SubjectPublicKeyInfo / PrivateKeyInfo AlgorithmIdentifier
    // 2.16.840.1.101.3.4.4.1 (ML-KEM-512), .2 (ML-KEM-768), .3 (ML-KEM-1024)
    private static final byte[] OID_ML_KEM_768 = new byte[]{
            0x06, 0x09, 0x60, (byte) 0x86, 0x48, 0x01, 0x65, 0x03, 0x04, 0x04, 0x02
    };
    private static final byte[] OID_ML_KEM_1024 = new byte[]{
            0x06, 0x09, 0x60, (byte) 0x86, 0x48, 0x01, 0x65, 0x03, 0x04, 0x04, 0x03
    };

    private KemBridge() {
    }

    /** Encapsulation output containing the ML-KEM ciphertext and 32-byte shared secret. */
    public record EncapsulationResult(byte[] ciphertext, byte[] sharedSecret) {
    }

    /** Returns {@code true} if {@code ML-KEM-1024} is available in the current JVM (native JDK 24+ or Bouncy Castle). */
    public static boolean isMlKemAvailable(Provider explicitProvider) {
        try {
            resolveMlKemProvider("ML-KEM-1024", explicitProvider);
            return true;
        } catch (EncryptionException e) {
            return false;
        }
    }

    /** Generates an {@code ML-KEM-768} or {@code ML-KEM-1024} key pair. */
    public static KeyPair generateMlKemKeyPair(String variant, Provider explicitProvider) {
        Provider provider = resolveMlKemProvider(variant, explicitProvider);
        try {
            KeyPairGenerator kpg = provider == null
                    ? KeyPairGenerator.getInstance(variant)
                    : KeyPairGenerator.getInstance(variant, provider);
            return kpg.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new EncryptionException("Unable to generate " + variant + " key pair", e);
        }
    }

    /** Decodes an X.509 {@code SubjectPublicKeyInfo} {@code ML-KEM} public key, validating its parameter set. */
    public static PublicKey decodeMlKemPublicKey(byte[] x509Bytes, String variant, Provider explicitProvider) {
        validateMlKemOid(x509Bytes, variant);
        Provider provider = resolveMlKemProvider(variant, explicitProvider);
        try {
            KeyFactory kf = getMlKemKeyFactory(variant, provider);
            PublicKey key = kf.generatePublic(new X509EncodedKeySpec(x509Bytes));
            validateMlKemOid(key.getEncoded(), variant);
            return key;
        } catch (GeneralSecurityException e) {
            throw new EncryptionException("Unable to decode " + variant + " public key", e);
        }
    }

    /** Decodes a PKCS#8 {@code PrivateKeyInfo} {@code ML-KEM} private key, validating its parameter set. */
    public static PrivateKey decodeMlKemPrivateKey(byte[] pkcs8Bytes, String variant, Provider explicitProvider) {
        validateMlKemOid(pkcs8Bytes, variant);
        Provider provider = resolveMlKemProvider(variant, explicitProvider);
        try {
            KeyFactory kf = getMlKemKeyFactory(variant, provider);
            PrivateKey key = kf.generatePrivate(new PKCS8EncodedKeySpec(pkcs8Bytes));
            validateMlKemOid(key.getEncoded(), variant);
            return key;
        } catch (GeneralSecurityException e) {
            throw new EncryptionException("Unable to decode " + variant + " private key", e);
        }
    }

    static void validateMlKemOid(byte[] encoded, String expectedVariant) {
        byte[] expectedOid = switch (expectedVariant) {
            case "ML-KEM-768" -> OID_ML_KEM_768;
            case "ML-KEM-1024" -> OID_ML_KEM_1024;
            default -> throw new IllegalArgumentException("Unsupported ML-KEM variant: " + expectedVariant);
        };
        if (encoded == null || !containsInPrefix(encoded, expectedOid, 48)) {
            throw new IllegalArgumentException("ML-KEM key does not match expected parameter set " + expectedVariant);
        }
    }

    private static boolean containsInPrefix(byte[] haystack, byte[] needle, int maxPrefix) {
        int limit = Math.min(haystack.length, maxPrefix) - needle.length;
        for (int i = 0; i <= limit; i++) {
            boolean match = true;
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    match = false;
                    break;
                }
            }
            if (match) {
                return true;
            }
        }
        return false;
    }

    /** Encapsulates a fresh 32-byte shared secret to {@code publicKey}. */
    public static EncapsulationResult encapsulate(PublicKey publicKey, String variant, Provider explicitProvider) {
        Provider provider = resolveMlKemProvider(variant, explicitProvider);
        if (hasJava21KemApi()) {
            return encapsulateJava21(publicKey, provider);
        }
        return encapsulateBouncyCastleJdk17(publicKey, provider);
    }

    /** Decapsulates a 32-byte shared secret from {@code ciphertext} using {@code privateKey}. */
    public static byte[] decapsulate(PrivateKey privateKey, byte[] ciphertext, String variant, Provider explicitProvider) {
        Provider provider = resolveMlKemProvider(variant, explicitProvider);
        if (hasJava21KemApi()) {
            return decapsulateJava21(privateKey, ciphertext, provider);
        }
        return decapsulateBouncyCastleJdk17(privateKey, ciphertext, provider);
    }

    private static KeyFactory getMlKemKeyFactory(String variant, Provider provider) throws NoSuchAlgorithmException {
        try {
            return provider == null ? KeyFactory.getInstance(variant) : KeyFactory.getInstance(variant, provider);
        } catch (NoSuchAlgorithmException e) {
            return provider == null ? KeyFactory.getInstance("ML-KEM") : KeyFactory.getInstance("ML-KEM", provider);
        }
    }

    private static Provider resolveMlKemProvider(String variant, Provider explicitProvider) {
        if (explicitProvider != null) {
            if (supportsAlgorithm(variant, explicitProvider)) {
                return explicitProvider;
            }
            throw new EncryptionException("Configured JCA provider '" + explicitProvider.getName()
                    + "' does not support " + variant);
        }
        // 1. Native JCA (Java 24/25+ JEP 496, or any pre-registered provider)
        if (supportsAlgorithm(variant, null)) {
            return null;
        }
        // 2. Registered Bouncy Castle provider
        Provider registeredBc = Security.getProvider("BC");
        if (registeredBc != null && supportsAlgorithm(variant, registeredBc)) {
            return registeredBc;
        }
        // 3. Optional Bouncy Castle on classpath (JDK 17/21 fallback, zero compile dependency)
        Provider bc = loadOptionalBouncyCastle();
        if (bc != null && supportsAlgorithm(variant, bc)) {
            return bc;
        }
        throw new EncryptionException(variant + " requires Java 24+ (native JEP 496) or Bouncy Castle "
                + "(org.bouncycastle:bcprov-jdk18on >= 1.79) on the classpath.");
    }

    private static boolean supportsAlgorithm(String variant, Provider provider) {
        try {
            if (provider == null) {
                KeyPairGenerator.getInstance(variant);
            } else {
                KeyPairGenerator.getInstance(variant, provider);
            }
            return true;
        } catch (NoSuchAlgorithmException e) {
            return false;
        }
    }

    private static Provider loadOptionalBouncyCastle() {
        if (bcLookupAttempted) {
            return cachedBcProvider;
        }
        synchronized (KemBridge.class) {
            if (bcLookupAttempted) {
                return cachedBcProvider;
            }
            try {
                Class<?> bcClass = Class.forName("org.bouncycastle.jce.provider.BouncyCastleProvider");
                cachedBcProvider = (Provider) bcClass.getDeclaredConstructor().newInstance();
            } catch (Throwable ignored) {
                cachedBcProvider = null;
            } finally {
                bcLookupAttempted = true;
            }
            return cachedBcProvider;
        }
    }

    private static boolean hasJava21KemApi() {
        try {
            Class.forName("javax.crypto.KEM");
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    private static EncapsulationResult encapsulateJava21(PublicKey publicKey, Provider provider) {
        try {
            Class<?> kemClass = Class.forName("javax.crypto.KEM");
            Object kem = provider == null
                    ? kemClass.getMethod("getInstance", String.class).invoke(null, "ML-KEM")
                    : kemClass.getMethod("getInstance", String.class, Provider.class).invoke(null, "ML-KEM", provider);
            Object encapsulator = kemClass.getMethod("newEncapsulator", PublicKey.class).invoke(kem, publicKey);
            Object encapsulated = encapsulator.getClass().getMethod("encapsulate").invoke(encapsulator);
            byte[] ct = (byte[]) encapsulated.getClass().getMethod("encapsulation").invoke(encapsulated);
            SecretKey key = (SecretKey) encapsulated.getClass().getMethod("key").invoke(encapsulated);
            return new EncapsulationResult(ct, key.getEncoded());
        } catch (InvocationTargetException e) {
            throw new EncryptionException("ML-KEM encapsulation failed", e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new EncryptionException("Unable to invoke javax.crypto.KEM encapsulation", e);
        }
    }

    private static byte[] decapsulateJava21(PrivateKey privateKey, byte[] ciphertext, Provider provider) {
        try {
            Class<?> kemClass = Class.forName("javax.crypto.KEM");
            Object kem = provider == null
                    ? kemClass.getMethod("getInstance", String.class).invoke(null, "ML-KEM")
                    : kemClass.getMethod("getInstance", String.class, Provider.class).invoke(null, "ML-KEM", provider);
            Object decapsulator = kemClass.getMethod("newDecapsulator", PrivateKey.class).invoke(kem, privateKey);
            SecretKey key = (SecretKey) decapsulator.getClass().getMethod("decapsulate", byte[].class)
                    .invoke(decapsulator, (Object) ciphertext);
            return key.getEncoded();
        } catch (InvocationTargetException e) {
            throw new EncryptionException("ML-KEM decapsulation failed", e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new EncryptionException("Unable to invoke javax.crypto.KEM decapsulation", e);
        }
    }

    static EncapsulationResult encapsulateBouncyCastleJdk17(PublicKey publicKey, Provider provider) {
        try {
            KeyGenerator kg = provider == null
                    ? KeyGenerator.getInstance("ML-KEM")
                    : KeyGenerator.getInstance("ML-KEM", provider);
            // Must use Builder.withNoKdf() so Bouncy Castle returns the raw 32-byte FIPS 203 shared secret
            // matching OpenJDK javax.crypto.KEM (default KEMGenerateSpec constructor applies KDF3/SHA-256).
            Class<?> builderClass = Class.forName("org.bouncycastle.jcajce.spec.KEMGenerateSpec$Builder");
            Constructor<?> ctor = builderClass.getConstructor(PublicKey.class, String.class, int.class);
            Object builder = ctor.newInstance(publicKey, "AES", 256);
            builderClass.getMethod("withNoKdf").invoke(builder);
            AlgorithmParameterSpec spec = (AlgorithmParameterSpec) builderClass.getMethod("build").invoke(builder);
            kg.init(spec);
            Object secretWithEnc = kg.generateKey();
            Method getEnc = secretWithEnc.getClass().getMethod("getEncapsulation");
            Method getEncoded = secretWithEnc.getClass().getMethod("getEncoded");
            return new EncapsulationResult((byte[]) getEnc.invoke(secretWithEnc), (byte[]) getEncoded.invoke(secretWithEnc));
        } catch (Exception e) {
            throw new EncryptionException("Bouncy Castle ML-KEM encapsulation failed", e);
        }
    }

    static byte[] decapsulateBouncyCastleJdk17(PrivateKey privateKey, byte[] ciphertext, Provider provider) {
        try {
            KeyGenerator kg = provider == null
                    ? KeyGenerator.getInstance("ML-KEM")
                    : KeyGenerator.getInstance("ML-KEM", provider);
            // Must use Builder.withNoKdf() to match OpenJDK javax.crypto.KEM raw shared secret.
            Class<?> builderClass = Class.forName("org.bouncycastle.jcajce.spec.KEMExtractSpec$Builder");
            Constructor<?> ctor = builderClass.getConstructor(PrivateKey.class, byte[].class, String.class, int.class);
            Object builder = ctor.newInstance(privateKey, ciphertext, "AES", 256);
            builderClass.getMethod("withNoKdf").invoke(builder);
            AlgorithmParameterSpec spec = (AlgorithmParameterSpec) builderClass.getMethod("build").invoke(builder);
            kg.init(spec);
            SecretKey key = kg.generateKey();
            return key.getEncoded();
        } catch (Exception e) {
            throw new EncryptionException("Bouncy Castle ML-KEM decapsulation failed", e);
        }
    }
}
