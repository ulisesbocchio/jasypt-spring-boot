package com.ulisesbocchio.jasyptspringboot;

import com.ulisesbocchio.jasyptspringboot.detector.DefaultLazyPropertyDetector;
import com.ulisesbocchio.jasyptspringboot.detector.DefaultPropertyDetector;
import com.ulisesbocchio.jasyptspringboot.encryptor.DefaultLazyEncryptor;
import com.ulisesbocchio.jasyptspringboot.filter.DefaultLazyPropertyFilter;
import com.ulisesbocchio.jasyptspringboot.resolver.DefaultLazyPropertyResolver;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Reproduces the startup deadlock of issue #404 for each lazy component that looks its delegate up in the bean
 * factory on first use.
 * <p>
 * One thread is creating a singleton bean, so it owns Spring's singleton lock, and reads a property from inside that
 * creation. Another thread reads a property at the same time and is the first to get to the lazy component, whose
 * lookup of the custom bean needs the singleton lock. The first thread must not wait for the second one.
 */
class LazyBeanLookupDeadlockTest {

    private static final String CUSTOM_BEAN = "customBean";
    private static final long TIMEOUT_SECONDS = 10;

    private final ExecutorService executor = Executors.newFixedThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "lazy-bean-lookup-test");
        // Threads left deadlocked by a failing run must not keep the JVM alive.
        thread.setDaemon(true);
        return thread;
    });

    @AfterEach
    void stopThreads() {
        executor.shutdownNow();
    }

    @ParameterizedTest
    @EnumSource(LazyComponent.class)
    void doesNotDeadlockWhenTwoThreadsFirstUseItWhileOneIsCreatingABean(LazyComponent component) throws Exception {
        CountDownLatch singletonLockOwned = new CountDownLatch(1);
        CountDownLatch lookupStarted = new CountDownLatch(1);
        AtomicInteger customBeansCreated = new AtomicInteger();
        AtomicInteger customBeanCalls = new AtomicInteger();

        DefaultListableBeanFactory beanFactory = new DefaultListableBeanFactory() {
            @Override
            public boolean containsBean(String name) {
                if (CUSTOM_BEAN.equals(name)) {
                    lookupStarted.countDown();
                }
                return super.containsBean(name);
            }
        };
        beanFactory.registerBeanDefinition(CUSTOM_BEAN, new RootBeanDefinition(Object.class, () -> {
            customBeansCreated.incrementAndGet();
            return component.customBean(customBeanCalls);
        }));
        Runnable firstUse = component.firstUse(new StandardEnvironment(), beanFactory);
        beanFactory.registerBeanDefinition("beanReadingAProperty", new RootBeanDefinition(Object.class, () -> {
            singletonLockOwned.countDown();
            await(lookupStarted);
            firstUse.run();
            return new Object();
        }));

        Future<?> creatingABean = executor.submit(() -> beanFactory.getBean("beanReadingAProperty"));
        Future<?> readingAProperty = executor.submit(() -> {
            await(singletonLockOwned);
            firstUse.run();
        });

        finish(creatingABean, "The thread creating a bean");
        finish(readingAProperty, "The thread reading a property");
        assertEquals(1, customBeansCreated.get());
        assertEquals(2, customBeanCalls.get());
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                throw new IllegalStateException("The other thread did not get to the expected point");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static void finish(Future<?> future, String thread) throws Exception {
        try {
            future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            fail(thread + " is still blocked after " + TIMEOUT_SECONDS + " seconds");
        }
    }

    /**
     * The lazy components, each with a custom bean that counts its calls and one call that makes the component look
     * that bean up.
     */
    enum LazyComponent {
        DETECTOR {
            @Override
            Object customBean(AtomicInteger calls) {
                return new EncryptablePropertyDetector() {
                    @Override
                    public boolean isEncrypted(String property) {
                        calls.incrementAndGet();
                        return false;
                    }

                    @Override
                    public String unwrapEncryptedValue(String property) {
                        return property;
                    }
                };
            }

            @Override
            Runnable firstUse(ConfigurableEnvironment environment, BeanFactory beanFactory) {
                EncryptablePropertyDetector detector = new DefaultLazyPropertyDetector(environment, CUSTOM_BEAN, true, beanFactory);
                return () -> detector.isEncrypted("value");
            }
        },
        RESOLVER {
            @Override
            Object customBean(AtomicInteger calls) {
                return (EncryptablePropertyResolver) value -> {
                    calls.incrementAndGet();
                    return value;
                };
            }

            @Override
            Runnable firstUse(ConfigurableEnvironment environment, BeanFactory beanFactory) {
                EncryptablePropertyResolver resolver = new DefaultLazyPropertyResolver(new DefaultPropertyDetector(),
                        new DefaultLazyEncryptor(environment), CUSTOM_BEAN, true, beanFactory, environment);
                return () -> resolver.resolvePropertyValue("value");
            }
        },
        ENCRYPTOR {
            @Override
            Object customBean(AtomicInteger calls) {
                return new StringEncryptor() {
                    @Override
                    public String encrypt(String message) {
                        return message;
                    }

                    @Override
                    public String decrypt(String encryptedMessage) {
                        calls.incrementAndGet();
                        return encryptedMessage;
                    }
                };
            }

            @Override
            Runnable firstUse(ConfigurableEnvironment environment, BeanFactory beanFactory) {
                StringEncryptor encryptor = new DefaultLazyEncryptor(environment, CUSTOM_BEAN, true, beanFactory);
                return () -> encryptor.decrypt("value");
            }
        },
        FILTER {
            @Override
            Object customBean(AtomicInteger calls) {
                return (EncryptablePropertyFilter) (source, name) -> {
                    calls.incrementAndGet();
                    return true;
                };
            }

            @Override
            Runnable firstUse(ConfigurableEnvironment environment, BeanFactory beanFactory) {
                EncryptablePropertyFilter filter = new DefaultLazyPropertyFilter(environment, CUSTOM_BEAN, true, beanFactory);
                MapPropertySource source = new MapPropertySource("source", Collections.emptyMap());
                return () -> filter.shouldInclude(source, "name");
            }
        };

        abstract Object customBean(AtomicInteger calls);

        abstract Runnable firstUse(ConfigurableEnvironment environment, BeanFactory beanFactory);
    }
}
