package com.ulisesbocchio.jasyptspringboot.encryptor;

import com.ulisesbocchio.jasyptspringboot.configuration.StringEncryptorBuilder;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import com.ulisesbocchio.jasyptspringboot.exception.IncompatibleEncryptorBeanException;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import com.ulisesbocchio.jasyptspringboot.util.CustomBeanLookup;
import com.ulisesbocchio.jasyptspringboot.util.Singleton;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.core.env.ConfigurableEnvironment;

import java.util.Optional;

import static com.ulisesbocchio.jasyptspringboot.util.Functional.tap;

/**
 * Default Lazy Encryptor that delegates to a custom {@link StringEncryptor} bean or creates a default
 * encryptor (authenticated password AES-256-GCM, asymmetric RSA hybrid, raw-key AES-256-GCM, or opt-in PBE)
 * based on what properties are provided.
 *
 * @author Ulises Bocchio
 * @version $Id: $Id
 */
@Slf4j
public class DefaultLazyEncryptor implements StringEncryptor {

    private static final String LEGACY_JASYPT_STRING_ENCRYPTOR = "org.jasypt.encryption.StringEncryptor";

    private final Singleton<StringEncryptor> singleton;

    /**
     * <p>Constructor for DefaultLazyEncryptor.</p>
     *
     * @param e a {@link org.springframework.core.env.ConfigurableEnvironment} object
     * @param customEncryptorBeanName a {@link java.lang.String} object
     * @param isCustom a boolean
     * @param bf a {@link org.springframework.beans.factory.BeanFactory} object
     */
    public DefaultLazyEncryptor(final ConfigurableEnvironment e, final String customEncryptorBeanName, boolean isCustom, final BeanFactory bf) {
        singleton = new Singleton<>(() ->
                findCustomEncryptor(bf, customEncryptorBeanName)
                        .map(tap(bean -> log.info("Found Custom Encryptor Bean [{}] with name: {}", bean.getClass().getName(), customEncryptorBeanName)))
                        .orElseGet(() -> {
                            if (isCustom) {
                                throw new IllegalStateException(String.format("String Encryptor custom Bean not found with name '%s'", customEncryptorBeanName));
                            }
                            log.info("String Encryptor custom Bean not found with name '{}'. Initializing Default String Encryptor", customEncryptorBeanName);
                            return createDefault(e);
                        }));
    }

    private static Optional<StringEncryptor> findCustomEncryptor(BeanFactory bf, String name) {
        if (!bf.containsBean(name)) {
            return Optional.empty();
        }
        if (bf.isTypeMatch(name, StringEncryptor.class)) {
            return CustomBeanLookup.find(bf, name, StringEncryptor.class);
        }
        // Check if an optional compatibility bridge (such as jasypt-spring-boot-jasypt-compat) is registered.
        for (LegacyStringEncryptorBridge bridge : bf.getBeanProvider(LegacyStringEncryptorBridge.class).orderedStream().toList()) {
            Optional<StringEncryptor> adapted = bridge.tryAdapt(bf, name);
            if (adapted.isPresent()) {
                return adapted;
            }
        }
        // Bean exists under the encryptor name with an incompatible or ambiguous declared type: fail fast with
        // a clear diagnostic rather than silently falling back to the default encryptor.
        Class<?> beanType = bf.getType(name);
        if (beanType != null && implementsInterfaceNamed(beanType, LEGACY_JASYPT_STRING_ENCRYPTOR)) {
            throw new IncompatibleEncryptorBeanException(name, beanType.getName(), true);
        }
        Optional<Object> resolved = CustomBeanLookup.find(bf, name, Object.class);
        if (resolved.isPresent()) {
            Object instance = resolved.get();
            if (instance instanceof StringEncryptor nativeEncryptor) {
                return Optional.of(nativeEncryptor);
            }
            if (implementsInterfaceNamed(instance.getClass(), LEGACY_JASYPT_STRING_ENCRYPTOR)) {
                throw new IncompatibleEncryptorBeanException(name, instance.getClass().getName(), true);
            }
        }
        return CustomBeanLookup.find(bf, name, StringEncryptor.class);
    }

    private static boolean implementsInterfaceNamed(Class<?> type, String interfaceName) {
        if (type == null) {
            return false;
        }
        if (interfaceName.equals(type.getName())) {
            return true;
        }
        for (Class<?> iface : type.getInterfaces()) {
            if (implementsInterfaceNamed(iface, interfaceName)) {
                return true;
            }
        }
        return implementsInterfaceNamed(type.getSuperclass(), interfaceName);
    }

    /**
     * <p>Constructor for DefaultLazyEncryptor.</p>
     *
     * @param e a {@link org.springframework.core.env.ConfigurableEnvironment} object
     */
    public DefaultLazyEncryptor(final ConfigurableEnvironment e) {
        singleton = new Singleton<>(() -> createDefault(e));
    }

    private StringEncryptor createDefault(ConfigurableEnvironment e) {
        return new StringEncryptorBuilder(JasyptEncryptorConfigurationProperties.bindConfigProps(e), "jasypt.encryptor").build();
    }

    /**
     * Resolves and returns the underlying {@link StringEncryptor} delegate.
     *
     * @return the underlying encryptor
     * @since 7.2.0
     */
    public StringEncryptor unwrap() {
        return singleton.get();
    }

    /** {@inheritDoc} */
    @Override
    public String encrypt(final String message) {
        return singleton.get().encrypt(message);
    }

    /** {@inheritDoc} */
    @Override
    public String decrypt(final String encryptedMessage) {
        return singleton.get().decrypt(encryptedMessage);
    }

}
