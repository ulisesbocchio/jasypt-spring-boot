package com.ulisesbocchio.jasyptspringboot.util;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.BeanCurrentlyInCreationException;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.beans.factory.support.AbstractBeanFactory;
import org.springframework.boot.context.properties.ConfigurationPropertiesBindingPostProcessor;
import org.springframework.context.annotation.AnnotationConfigUtils;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Looks up the beans an application defines to replace this library's defaults: the encryptor, the property
 * detector, the property resolver and the property filter.
 * <p>
 * These beans are looked up the first time a property is read, and that is often while bean factory post-processors
 * are still running: the logging system is re-initialized at that point, and Spring Boot reads every environment
 * variable the first time it binds a property. Spring registers its bean post-processors only after that phase, so a
 * bean created that early gets no constructor, field or method injection, no <code>@PostConstruct</code> callback
 * and no <code>@ConfigurationProperties</code> binding. A component whose only constructor takes arguments cannot
 * even be instantiated. To have the bean, and the beans it depends on, created the way they are declared, the
 * post-processors behind those annotations are made available for the duration of the lookup when Spring has not
 * registered them yet.
 *
 * @author Ulises Bocchio
 */
@Slf4j
public final class CustomBeanLookup {

    // In the order Spring applies them
    private static final String[] ANNOTATION_POST_PROCESSORS = {
            ConfigurationPropertiesBindingPostProcessor.BEAN_NAME,
            AnnotationConfigUtils.COMMON_ANNOTATION_PROCESSOR_BEAN_NAME,
            AnnotationConfigUtils.AUTOWIRED_ANNOTATION_PROCESSOR_BEAN_NAME
    };

    private static final Runnable NOTHING = () -> {
    };

    private static final Map<AbstractBeanFactory, ActiveRegistrations> ACTIVE_REGISTRATIONS = new IdentityHashMap<>();

    private CustomBeanLookup() {
    }

    /**
     * Returns the bean with the given name, or nothing when the bean factory has no bean with that name.
     *
     * @param bf   the bean factory to look the bean up in
     * @param name the name of the bean
     * @param type the type the bean is expected to have
     * @param <T>  the type the bean is expected to have
     * @return the bean, if there is one with that name
     * @throws IllegalStateException when the bean is needed while it is still being created
     */
    public static <T> Optional<T> find(BeanFactory bf, String name, Class<T> type) {
        if (!bf.containsBean(name)) {
            return Optional.empty();
        }
        Runnable withdrawPostProcessors = provideAnnotationPostProcessors(bf, name);
        try {
            return Optional.of(bf.getBean(name, type));
        } catch (BeanCurrentlyInCreationException e) {
            if (!name.equals(e.getBeanName())) {
                throw e;
            }
            throw new IllegalStateException(String.format(
                    "The custom %s bean '%s' is needed to read a property while that same bean is still being created. " +
                            "Either the bean, or a bean it depends on, reads an encrypted property, or one of them is bound to " +
                            "configuration properties while an environment variable holds an encrypted value: binding reads every " +
                            "environment variable. Make sure that nothing this bean needs in order to be created depends on " +
                            "encrypted properties, and read its settings with @Value or from the Environment.",
                    type.getSimpleName(), name), e);
        } finally {
            withdrawPostProcessors.run();
        }
    }

    private static Runnable provideAnnotationPostProcessors(BeanFactory bf, String name) {
        if (!(bf instanceof AbstractBeanFactory beanFactory) || beanFactory.containsSingleton(name)) {
            return NOTHING;
        }
        List<BeanPostProcessor> registered = beanFactory.getBeanPostProcessors();
        List<BeanPostProcessor> candidates = new ArrayList<>();
        for (String postProcessorName : ANNOTATION_POST_PROCESSORS) {
            try {
                if (beanFactory.containsLocalBean(postProcessorName) && beanFactory.isTypeMatch(postProcessorName, BeanPostProcessor.class)) {
                    candidates.add(beanFactory.getBean(postProcessorName, BeanPostProcessor.class));
                }
            } catch (BeansException e) {
                log.debug("Bean post-processor '{}' cannot be used yet to create the custom bean '{}'", postProcessorName, name, e);
            }
        }
        // The bean factory guards its post-processors with this same lock
        synchronized (registered) {
            ActiveRegistrations active;
            synchronized (ACTIVE_REGISTRATIONS) {
                active = ACTIVE_REGISTRATIONS.get(beanFactory);
                if (active != null) {
                    active.activeLookups++;
                }
            }
            List<BeanPostProcessor> missing = new ArrayList<>();
            for (BeanPostProcessor postProcessor : candidates) {
                if (!registered.contains(postProcessor)) {
                    missing.add(postProcessor);
                }
            }
            if (active != null) {
                if (!missing.isEmpty()) {
                    beanFactory.addBeanPostProcessors(missing);
                    active.added.addAll(missing);
                    active.expectedSize = registered.size();
                }
                return () -> withdraw(beanFactory, registered, active);
            }
            if (missing.isEmpty()) {
                return NOTHING;
            }
            beanFactory.addBeanPostProcessors(missing);
            ActiveRegistrations created = new ActiveRegistrations(missing, registered.size());
            synchronized (ACTIVE_REGISTRATIONS) {
                ACTIVE_REGISTRATIONS.put(beanFactory, created);
            }
            return () -> withdraw(beanFactory, registered, created);
        }
    }

    private static void withdraw(AbstractBeanFactory beanFactory, List<BeanPostProcessor> registered, ActiveRegistrations active) {
        synchronized (registered) {
            boolean shouldRemove;
            synchronized (ACTIVE_REGISTRATIONS) {
                active.activeLookups--;
                shouldRemove = active.activeLookups == 0;
                if (shouldRemove) {
                    ACTIVE_REGISTRATIONS.remove(beanFactory, active);
                }
            }
            // Spring registers these post-processors itself once the bean factory post-processors have run.
            // If another thread got there in the meantime the list has grown, and they have to stay.
            if (shouldRemove && registered.size() == active.expectedSize) {
                registered.removeAll(active.added);
            }
        }
    }

    private static final class ActiveRegistrations {
        private final List<BeanPostProcessor> added;
        private int expectedSize;
        private int activeLookups = 1;

        private ActiveRegistrations(List<BeanPostProcessor> added, int expectedSize) {
            this.added = added;
            this.expectedSize = expectedSize;
        }
    }
}
