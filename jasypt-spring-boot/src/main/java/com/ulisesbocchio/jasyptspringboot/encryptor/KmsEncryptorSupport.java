package com.ulisesbocchio.jasyptspringboot.encryptor;

import com.ulisesbocchio.jasyptspringboot.configuration.EnvCopy;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.BindHandler;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.handler.IgnoreErrorsBindHandler;
import org.springframework.core.ResolvableType;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.core.env.ConfigurableEnvironment;

import java.lang.annotation.Annotation;

/**
 * Shared Spring Boot lifecycle helper for optional Cloud KMS and Vault Transit starter modules.
 * <p>
 * Binds provider configuration properties through an unwrapped {@link EnvCopy} so creating the
 * {@code jasyptStringEncryptor} bean can never recurse into property decryption (issue #485),
 * and optionally composes {@link WrappedDekStringEncryptor} when {@code jasypt.encryptor.wrapped-dek}
 * is configured.
 *
 * @since 7.3.0
 */
public final class KmsEncryptorSupport {

    private static final String WRAPPED_DEK_PROPERTY = "jasypt.encryptor.wrapped-dek";

    private KmsEncryptorSupport() {
    }

    /**
     * Safely binds a {@code @ConfigurationProperties} bean from an unwrapped copy of {@code environment}.
     *
     * @param environment live Spring environment
     * @param prefix      configuration property prefix (e.g. {@code "jasypt.encryptor.kms.aws"})
     * @param instance    target properties instance
     * @param <T>         properties type
     * @return the bound {@code instance}
     */
    public static <T> T bindSafely(ConfigurableEnvironment environment, String prefix, T instance) {
        BindHandler handler = new IgnoreErrorsBindHandler(BindHandler.DEFAULT);
        Binder binder = Binder.get(new EnvCopy(environment).get());
        ResolvableType type = ResolvableType.forInstance(instance);
        Annotation annotation = AnnotationUtils.findAnnotation(instance.getClass(), ConfigurationProperties.class);
        Bindable<T> target = Bindable.<T>of(type).withExistingValue(instance);
        if (annotation != null) {
            target = target.withAnnotations(new Annotation[]{annotation});
        }
        binder.bind(prefix, target, handler);
        return instance;
    }

    /**
     * Wraps {@code masterEncryptor} in a two-tier {@link WrappedDekStringEncryptor} when
     * {@code jasypt.encryptor.wrapped-dek} is set in {@code environment}, otherwise returns
     * {@code masterEncryptor} unchanged.
     *
     * @param masterEncryptor KMS or Vault envelope encryptor
     * @param environment     live Spring environment
     * @param keyId           optional {@code keyId} stamped on per-property envelopes
     * @return either {@link WrappedDekStringEncryptor} or {@code masterEncryptor}
     */
    public static StringEncryptor wrapWithOptionalDek(
            StringEncryptor masterEncryptor,
            ConfigurableEnvironment environment,
            String keyId) {
        Binder binder = Binder.get(new EnvCopy(environment).get());
        String wrappedDek = binder.bind(WRAPPED_DEK_PROPERTY, Bindable.of(String.class), BindHandler.DEFAULT)
                .orElse(null);
        if (wrappedDek != null && !wrappedDek.isBlank()) {
            String effectiveKeyId = (keyId != null && !keyId.isBlank())
                    ? keyId
                    : binder.bind("jasypt.encryptor.key-id", Bindable.of(String.class), BindHandler.DEFAULT)
                            .orElse(null);
            return new WrappedDekStringEncryptor(masterEncryptor, wrappedDek, effectiveKeyId, null);
        }
        return masterEncryptor;
    }
}
