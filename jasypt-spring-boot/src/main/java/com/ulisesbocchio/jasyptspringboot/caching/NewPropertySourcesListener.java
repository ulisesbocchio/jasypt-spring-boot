package com.ulisesbocchio.jasyptspringboot.caching;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySourceConverter;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.core.Ordered;
import org.springframework.core.PriorityOrdered;
import org.springframework.core.env.ConfigurableEnvironment;

/**
 * Wraps the property sources that were added to the environment, or that replaced a wrapped one, after startup:
 * a Spring Cloud refresh replaces the configuration files, a configuration client such as Nacos replaces its
 * property source every time the configuration changes.
 * <p>
 * A standard environment does not tell when its property sources change, so this listener checks on every
 * application event, before any other listener of the event reads the environment. Whoever changes property sources
 * usually publishes an event for others to pick up the change, which is what makes this work. Between the change
 * and the event the new property source is not wrapped, and nothing wraps it if no event follows. Applications
 * that cannot have that run with a {@link com.ulisesbocchio.jasyptspringboot.environment.StandardEncryptableEnvironment},
 * which wraps property sources at the moment they are added.
 *
 * @author Ulises Bocchio
 * @version $Id: $Id
 */
public class NewPropertySourcesListener implements ApplicationListener<ApplicationEvent>, PriorityOrdered {

    private final ConfigurableEnvironment environment;
    private final EncryptablePropertySourceConverter converter;

    /**
     * <p>Constructor for NewPropertySourcesListener.</p>
     *
     * @param environment a {@link org.springframework.core.env.ConfigurableEnvironment} object
     * @param converter a {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertySourceConverter} object
     */
    public NewPropertySourcesListener(ConfigurableEnvironment environment, EncryptablePropertySourceConverter converter) {
        this.environment = environment;
        this.converter = converter;
    }

    /** {@inheritDoc} */
    @Override
    public void onApplicationEvent(ApplicationEvent event) {
        converter.convertNewPropertySources(environment.getPropertySources());
    }

    /** {@inheritDoc} */
    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
