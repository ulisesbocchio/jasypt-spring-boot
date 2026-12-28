package com.ulisesbocchio.jasyptspringboot.detector;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyDetector;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import com.ulisesbocchio.jasyptspringboot.util.CustomBeanLookup;
import com.ulisesbocchio.jasyptspringboot.util.EnvironmentBound;
import com.ulisesbocchio.jasyptspringboot.util.Singleton;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.core.env.ConfigurableEnvironment;

import java.util.Optional;
import java.util.function.Supplier;

import static com.ulisesbocchio.jasyptspringboot.util.Functional.tap;

/**
 * Default Lazy property detector that delegates to a custom {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertyDetector} bean or initializes a
 * default {@link com.ulisesbocchio.jasyptspringboot.detector.DefaultPropertyDetector}.
 *
 * @author Ulises Bocchio
 * @version $Id: $Id
 */
@Slf4j
public class DefaultLazyPropertyDetector implements EncryptablePropertyDetector {

    private final Supplier<EncryptablePropertyDetector> detector;

    /**
     * <p>Constructor for DefaultLazyPropertyDetector.</p>
     *
     * @param environment a {@link org.springframework.core.env.ConfigurableEnvironment} object
     * @param customDetectorBeanName a {@link java.lang.String} object
     * @param isCustom a boolean
     * @param bf a {@link org.springframework.beans.factory.BeanFactory} object
     */
    public DefaultLazyPropertyDetector(ConfigurableEnvironment environment, String customDetectorBeanName, boolean isCustom, BeanFactory bf) {
        Singleton<Optional<EncryptablePropertyDetector>> custom = new Singleton<>(() ->
                CustomBeanLookup.find(bf, customDetectorBeanName, EncryptablePropertyDetector.class)
                        .map(tap(bean -> log.info("Found Custom Detector Bean {} with name: {}", bean, customDetectorBeanName))));
        // Default fallback rebinds when property sources change (like the 1-arg
        // constructor), so an early plain property read does not freeze the default
        // prefix/suffix before a late configuration-center source arrives (#484).
        EnvironmentBound<DefaultPropertyDetector> fallback = new EnvironmentBound<>(environment, this::createDefault);
        detector = () -> custom.get().orElseGet(() -> {
            if (isCustom) {
                throw new IllegalStateException(String.format("Property Detector custom Bean not found with name '%s'", customDetectorBeanName));
            }
            return fallback.get();
        });
    }

    /**
     * Creates a detector that takes {@code jasypt.encryptor.property.prefix} and
     * {@code jasypt.encryptor.property.suffix} from the given environment, and takes them again whenever property
     * sources are added to, removed from or replaced in it.
     *
     * @param environment a {@link org.springframework.core.env.ConfigurableEnvironment} object
     */
    public DefaultLazyPropertyDetector(ConfigurableEnvironment environment) {
        detector = new EnvironmentBound<>(environment, this::createDefault);
    }

    private DefaultPropertyDetector createDefault(ConfigurableEnvironment environment) {
        JasyptEncryptorConfigurationProperties props = JasyptEncryptorConfigurationProperties.bindConfigProps(environment);
        return new DefaultPropertyDetector(props.getProperty().getPrefix(), props.getProperty().getSuffix());
    }

    /** {@inheritDoc} */
    @Override
    public boolean isEncrypted(String property) {
        return detector.get().isEncrypted(property);
    }

    /** {@inheritDoc} */
    @Override
    public String unwrapEncryptedValue(String property) {
        return detector.get().unwrapEncryptedValue(property);
    }

    /**
     * Returns the currently resolved delegate detector.
     *
     * @return the underlying {@link EncryptablePropertyDetector}
     */
    public EncryptablePropertyDetector getDelegate() {
        return detector.get();
    }
}
