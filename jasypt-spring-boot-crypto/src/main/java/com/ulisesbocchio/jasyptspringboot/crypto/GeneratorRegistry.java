package com.ulisesbocchio.jasyptspringboot.crypto;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.Provider;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Resolves {@link SaltGenerator}, {@link IvGenerator}, and JCA {@link Provider} implementations by class name,
 * including built-in aliases for legacy {@code org.jasypt.*} generator names.
 * <p>
 * Dynamic class loading uses {@link Class#forName(String, boolean, ClassLoader)} with {@code initialize=false}
 * before verifying type assignability so misconfigured non-matching classes never execute static initializers.
 * @since 6.2.0
 */
public final class GeneratorRegistry {

    private static final Logger log = LoggerFactory.getLogger(GeneratorRegistry.class);
    private static final Set<String> WARNED_LEGACY_ALIASES = ConcurrentHashMap.newKeySet();

    private static final Map<String, Supplier<SaltGenerator>> SALT_ALIASES = Map.of(
            RandomSaltGenerator.class.getName(), RandomSaltGenerator::new,
            ZeroSaltGenerator.class.getName(), ZeroSaltGenerator::new,
            "com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomSaltGenerator", RandomSaltGenerator::new,
            "org.jasypt.salt.RandomSaltGenerator", RandomSaltGenerator::new,
            "org.jasypt.salt.ZeroSaltGenerator", ZeroSaltGenerator::new
    );

    private static final Map<String, Supplier<IvGenerator>> IV_ALIASES = Map.of(
            RandomIvGenerator.class.getName(), RandomIvGenerator::new,
            NoIvGenerator.class.getName(), NoIvGenerator::new,
            "com.ulisesbocchio.jasyptspringboot.encryptor.SecureRandomIvGenerator", RandomIvGenerator::new,
            "org.jasypt.iv.RandomIvGenerator", RandomIvGenerator::new,
            "org.jasypt.iv.NoIvGenerator", NoIvGenerator::new
    );

    private static final Map<String, String> LEGACY_REPLACEMENTS = Map.of(
            "org.jasypt.salt.RandomSaltGenerator", RandomSaltGenerator.class.getName(),
            "org.jasypt.salt.ZeroSaltGenerator", ZeroSaltGenerator.class.getName(),
            "org.jasypt.iv.RandomIvGenerator", RandomIvGenerator.class.getName(),
            "org.jasypt.iv.NoIvGenerator", NoIvGenerator.class.getName()
    );

    private GeneratorRegistry() {
    }

    /**
     * Resolves a {@link SaltGenerator} from a built-in alias or class name.
     *
     * @param className configured generator class name
     * @return resolved {@link SaltGenerator}
     */
    public static SaltGenerator resolveSaltGenerator(String className) {
        if (className == null || className.isBlank()) {
            return new RandomSaltGenerator();
        }
        String trimmed = className.trim();
        Supplier<SaltGenerator> alias = SALT_ALIASES.get(trimmed);
        if (alias != null) {
            warnIfLegacyAlias(trimmed);
            return alias.get();
        }
        return instantiate(trimmed, SaltGenerator.class, "salt generator");
    }

    /**
     * Resolves an {@link IvGenerator} from a built-in alias or class name.
     *
     * @param className configured generator class name
     * @return resolved {@link IvGenerator}
     */
    public static IvGenerator resolveIvGenerator(String className) {
        if (className == null || className.isBlank()) {
            return new RandomIvGenerator();
        }
        String trimmed = className.trim();
        Supplier<IvGenerator> alias = IV_ALIASES.get(trimmed);
        if (alias != null) {
            warnIfLegacyAlias(trimmed);
            return alias.get();
        }
        return instantiate(trimmed, IvGenerator.class, "IV generator");
    }

    /**
     * Returns {@code true} if {@code className} is a built-in salt generator alias.
     *
     * @param className candidate class name
     * @return {@code true} when built-in
     */
    public static boolean isKnownSaltAlias(String className) {
        return className != null && SALT_ALIASES.containsKey(className.trim());
    }

    /**
     * Returns {@code true} if {@code className} is a built-in IV generator alias.
     *
     * @param className candidate class name
     * @return {@code true} when built-in
     */
    public static boolean isKnownIvAlias(String className) {
        return className != null && IV_ALIASES.containsKey(className.trim());
    }

    /**
     * Instantiates a JCA {@link Provider} by class name without initializing non-provider classes.
     *
     * @param className provider class name
     * @return instantiated {@link Provider}
     */
    public static Provider instantiateProvider(String className) {
        if (className == null || className.isBlank()) {
            return null;
        }
        return instantiate(className.trim(), Provider.class, "JCA provider");
    }

    /**
     * Loads a class without running its static initializer, checking the thread context class loader first.
     *
     * @param className fully qualified class name
     * @return loaded class
     * @throws ClassNotFoundException if the class cannot be found
     */
    public static Class<?> loadClassWithoutInit(String className) throws ClassNotFoundException {
        ClassLoader tccl = Thread.currentThread().getContextClassLoader();
        if (tccl != null) {
            try {
                return Class.forName(className, false, tccl);
            } catch (ClassNotFoundException ignored) {
                // Fall back to this class's loader
            }
        }
        return Class.forName(className, false, GeneratorRegistry.class.getClassLoader());
    }

    private static <T> T instantiate(String className, Class<T> expectedType, String label) {
        try {
            Class<?> clazz = loadClassWithoutInit(className);
            if (!expectedType.isAssignableFrom(clazz)) {
                throw new IllegalArgumentException("Configured " + label + " class " + className
                        + " does not implement " + expectedType.getName());
            }
            return expectedType.cast(clazz.getDeclaredConstructor().newInstance());
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (ReflectiveOperationException e) {
            throw new EncryptionException("Unable to instantiate " + label + " class " + className, e);
        }
    }

    private static void warnIfLegacyAlias(String className) {
        String replacement = LEGACY_REPLACEMENTS.get(className);
        if (replacement != null && WARNED_LEGACY_ALIASES.add(className)) {
            log.warn("Configured legacy generator '{}' is deprecated and mapped to '{}'. "
                    + "Update your configuration to '{}' before upgrading to 7.0.",
                    className, replacement, replacement);
        }
    }
}
