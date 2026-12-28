package com.ulisesbocchio.jasyptspringboot.configuration;

import com.ulisesbocchio.jasyptspringboot.environment.EnvironmentInitializer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import static com.ulisesbocchio.jasyptspringboot.environment.EnvironmentInitializer.JASYPT_INITIALIZER_INSTANCE;
import static com.ulisesbocchio.jasyptspringboot.environment.EnvironmentInitializer.JASYPT_INITIALIZER_SOURCE_NAME;

/**
 * We inject a special property source within EnvironmentInitializer in the custom environment.
 * This allows BootstrapSpringApplicationListener to detect the custom environment on a bootstrap (cloud) environment
 * and initialize it also, so all bootstrap property sources can be encryptable.
 */
@Order(Ordered.LOWEST_PRECEDENCE)
@Slf4j
public class BootstrapSpringApplicationListener implements ApplicationListener<ApplicationEnvironmentPreparedEvent> {
    public static final String BOOTSTRAP_PROPERTY_SOURCE_NAME = "bootstrap";
    private static final int MAX_PENDING_EVENTS = 16;

    /**
     * Pending events indexed by environment identity until consumed by
     * {@link EnableEncryptablePropertiesBeanFactoryPostProcessor}. Bounded so environments that never run the
     * post-processor cannot grow memory without bound.
     */
    private static final Map<IdentityKey, ApplicationEnvironmentPreparedEvent> PENDING_EVENTS = new LinkedHashMap<>();
    private static volatile ApplicationEnvironmentPreparedEvent lastEvent;

    /**
     * Returns the most recently observed {@link ApplicationEnvironmentPreparedEvent}.
     *
     * @return the last environment-prepared event, or {@code null}
     * @deprecated Global static event access is not safe for concurrent application contexts and was replaced by
     * per-environment tracking internally; scheduled for removal in 7.0.
     */
    @Deprecated(since = "6.2.0", forRemoval = true)
    public static ApplicationEnvironmentPreparedEvent getApplicationEnvironmentPreparedEvent() {
        return lastEvent;
    }

    static ApplicationEnvironmentPreparedEvent consumeApplicationEnvironmentPreparedEvent(ConfigurableEnvironment environment) {
        if (environment == null) {
            return null;
        }
        synchronized (PENDING_EVENTS) {
            return PENDING_EVENTS.remove(new IdentityKey(environment));
        }
    }

    static void releaseApplicationEnvironmentPreparedEvent(ConfigurableEnvironment environment, ApplicationEnvironmentPreparedEvent event) {
        synchronized (PENDING_EVENTS) {
            if (environment != null && event != null) {
                IdentityKey key = new IdentityKey(environment);
                if (PENDING_EVENTS.get(key) == event) {
                    PENDING_EVENTS.remove(key);
                }
            }
            if (event != null && lastEvent == event) {
                lastEvent = null;
            }
        }
    }

    @Override
    public void onApplicationEvent(ApplicationEnvironmentPreparedEvent event) {
        ConfigurableEnvironment environment = event.getEnvironment();
        // Wrap property sources here
        log.info("Found Environment: {}", environment.getClass().getName());
        recordEvent(environment, event);

        // listen to events in a bootstrap context
        if (environment.getPropertySources().contains(BOOTSTRAP_PROPERTY_SOURCE_NAME)) {
            log.info("Bootstrap Environment detected!");
            PropertySource<?> jps = environment.getPropertySources().remove(JASYPT_INITIALIZER_SOURCE_NAME);
            if (jps instanceof MapPropertySource) {
                EnvironmentInitializer ei = (EnvironmentInitializer) jps.getProperty(JASYPT_INITIALIZER_INSTANCE);
                if (ei != null) {
                    log.info("Found Environment Initializer!");
                    ei.initializeBootstrap(environment);
                }
            }
        }
    }

    private static void recordEvent(ConfigurableEnvironment environment, ApplicationEnvironmentPreparedEvent event) {
        synchronized (PENDING_EVENTS) {
            IdentityKey key = new IdentityKey(environment);
            PENDING_EVENTS.remove(key);
            PENDING_EVENTS.put(key, event);
            while (PENDING_EVENTS.size() > MAX_PENDING_EVENTS) {
                Iterator<IdentityKey> it = PENDING_EVENTS.keySet().iterator();
                it.next();
                it.remove();
            }
            lastEvent = event;
        }
    }

    private static final class IdentityKey {
        private final ConfigurableEnvironment environment;

        private IdentityKey(ConfigurableEnvironment environment) {
            this.environment = environment;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof IdentityKey && ((IdentityKey) o).environment == this.environment;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(environment);
        }
    }
}
