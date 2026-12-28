package com.ulisesbocchio.jasyptspringboot.configuration;

import com.ulisesbocchio.jasyptspringboot.annotation.EncryptablePropertySource;
import com.ulisesbocchio.jasyptspringboot.caching.CachingDelegateEncryptablePropertySource;
import com.ulisesbocchio.jasyptspringboot.caching.EncryptableMapWrapper;
import com.ulisesbocchio.jasyptspringboot.caching.RefreshScopeRefreshedEventListener;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import com.ulisesbocchio.jasyptspringboot.util.CustomBeanLookup;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.AutowiredAnnotationBeanPostProcessor;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.boot.bootstrap.DefaultBootstrapContext;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.AnnotationConfigUtils;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class CoreConcurrencyAndLifecycleTest {

    @Test
    void bootstrapListenerIsolatesEventsPerEnvironmentAndConsumesThem() {
        BootstrapSpringApplicationListener listener = new BootstrapSpringApplicationListener();
        StandardEnvironment env1 = new StandardEnvironment();
        StandardEnvironment env2 = new StandardEnvironment();
        ApplicationEnvironmentPreparedEvent event1 = new ApplicationEnvironmentPreparedEvent(
                new DefaultBootstrapContext(), new SpringApplication(), new String[0], env1);
        ApplicationEnvironmentPreparedEvent event2 = new ApplicationEnvironmentPreparedEvent(
                new DefaultBootstrapContext(), new SpringApplication(), new String[0], env2);

        listener.onApplicationEvent(event1);
        listener.onApplicationEvent(event2);

        assertThat(BootstrapSpringApplicationListener.consumeApplicationEnvironmentPreparedEvent(env1)).isSameAs(event1);
        assertThat(BootstrapSpringApplicationListener.consumeApplicationEnvironmentPreparedEvent(env1)).isNull();
        assertThat(BootstrapSpringApplicationListener.consumeApplicationEnvironmentPreparedEvent(env2)).isSameAs(event2);
        assertThat(BootstrapSpringApplicationListener.consumeApplicationEnvironmentPreparedEvent(env2)).isNull();
        BootstrapSpringApplicationListener.releaseApplicationEnvironmentPreparedEvent(env2, event2);
        assertThat(BootstrapSpringApplicationListener.getApplicationEnvironmentPreparedEvent()).isNull();

        // Releasing an older run's event for a reused environment must not evict a newer run's event.
        StandardEnvironment sharedEnv = new StandardEnvironment();
        ApplicationEnvironmentPreparedEvent olderEvent = new ApplicationEnvironmentPreparedEvent(
                new DefaultBootstrapContext(), new SpringApplication(), new String[0], sharedEnv);
        ApplicationEnvironmentPreparedEvent newerEvent = new ApplicationEnvironmentPreparedEvent(
                new DefaultBootstrapContext(), new SpringApplication(), new String[0], sharedEnv);
        listener.onApplicationEvent(olderEvent);
        assertThat(BootstrapSpringApplicationListener.consumeApplicationEnvironmentPreparedEvent(sharedEnv)).isSameAs(olderEvent);
        listener.onApplicationEvent(newerEvent);
        BootstrapSpringApplicationListener.releaseApplicationEnvironmentPreparedEvent(sharedEnv, olderEvent);
        assertThat(BootstrapSpringApplicationListener.getApplicationEnvironmentPreparedEvent()).isSameAs(newerEvent);
        assertThat(BootstrapSpringApplicationListener.consumeApplicationEnvironmentPreparedEvent(sharedEnv)).isSameAs(newerEvent);
        BootstrapSpringApplicationListener.releaseApplicationEnvironmentPreparedEvent(sharedEnv, newerEvent);
        assertThat(BootstrapSpringApplicationListener.getApplicationEnvironmentPreparedEvent()).isNull();
    }

    @Test
    void cachingDelegateWrapsMapSourceWhenWrapGetSourceEnabledAfterConstruction() {
        MapPropertySource raw = new MapPropertySource("map", Map.of("secret", "ENC(val)"));
        CachingDelegateEncryptablePropertySource<Map<String, Object>> wrapper =
                new CachingDelegateEncryptablePropertySource<>(
                        raw,
                        value -> "ENC(val)".equals(value) ? "decrypted" : value,
                        (source, name) -> true);

        assertThat(wrapper.getSource()).isNotInstanceOf(EncryptableMapWrapper.class);
        wrapper.setWrapGetSource(true);
        assertThat(wrapper.getSource()).isInstanceOf(EncryptableMapWrapper.class);
        assertThat(wrapper.getSource().get("secret")).isEqualTo("decrypted");
    }

    @Test
    void customBeanLookupKeepsTemporaryPostProcessorsUntilAllConcurrentLookupsComplete() throws Exception {
        DefaultListableBeanFactory bf = new DefaultListableBeanFactory();
        AutowiredAnnotationBeanPostProcessor autowired = new AutowiredAnnotationBeanPostProcessor();
        autowired.setBeanFactory(bf);
        bf.registerSingleton(AnnotationConfigUtils.AUTOWIRED_ANNOTATION_PROCESSOR_BEAN_NAME, autowired);

        CountDownLatch threadAInside = new CountDownLatch(1);
        CountDownLatch threadBInside = new CountDownLatch(1);
        CountDownLatch letThreadAFinish = new CountDownLatch(1);
        CountDownLatch letThreadBFinish = new CountDownLatch(1);
        AtomicBoolean bSawProcessorStillRegistered = new AtomicBoolean(false);

        RootBeanDefinition defA = new RootBeanDefinition(Object.class, () -> {
            threadAInside.countDown();
            await(letThreadAFinish);
            return "A";
        });
        defA.setScope(org.springframework.beans.factory.config.ConfigurableBeanFactory.SCOPE_PROTOTYPE);
        RootBeanDefinition defB = new RootBeanDefinition(Object.class, () -> {
            threadBInside.countDown();
            await(letThreadBFinish);
            bSawProcessorStillRegistered.set(bf.getBeanPostProcessors().contains(autowired));
            return "B";
        });
        defB.setScope(org.springframework.beans.factory.config.ConfigurableBeanFactory.SCOPE_PROTOTYPE);
        bf.registerBeanDefinition("beanA", defA);
        bf.registerBeanDefinition("beanB", defB);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> fA = pool.submit(() -> CustomBeanLookup.find(bf, "beanA", Object.class));
            assertThat(threadAInside.await(5, TimeUnit.SECONDS)).isTrue();

            Future<?> fB = pool.submit(() -> CustomBeanLookup.find(bf, "beanB", Object.class));
            assertThat(threadBInside.await(5, TimeUnit.SECONDS)).isTrue();

            // Let A finish while B is still creating its bean.
            letThreadAFinish.countDown();
            fA.get(5, TimeUnit.SECONDS);

            // Temporary post-processor must still be registered for B.
            assertThat(bf.getBeanPostProcessors()).contains(autowired);

            letThreadBFinish.countDown();
            fB.get(5, TimeUnit.SECONDS);

            assertThat(bSawProcessorStillRegistered).isTrue();
            assertThat(bf.getBeanPostProcessors()).doesNotContain(autowired);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void refreshListenerHandlesEventsBeforeAfterPropertiesSetAndIncludesReactiveWebServerEvent() {
        StandardEnvironment env = new StandardEnvironment();
        AtomicInteger refreshCount = new AtomicInteger();
        env.getPropertySources().addFirst(new TrackingEncryptablePropertySource(
                new MapPropertySource("tracked", Map.of("k", "v")), refreshCount));
        JasyptEncryptorConfigurationProperties props = new JasyptEncryptorConfigurationProperties();
        props.setRefreshedEventClasses(List.of(CustomRefreshEvent.class.getName()));

        RefreshScopeRefreshedEventListener listener = new RefreshScopeRefreshedEventListener(env, props);
        // Fire before afterPropertiesSet() has ever been called.
        listener.onApplicationEvent(new CustomRefreshEvent(this));

        assertThat(refreshCount).hasValue(1);
        assertThat(RefreshScopeRefreshedEventListener.EVENT_CLASS_NAMES)
                .contains("org.springframework.boot.web.server.reactive.context.ReactiveWebServerInitializedEvent");
    }

    @Test
    void unnamedEncryptablePropertySourcesDoNotCollideInSameMillisecond() {
        try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext()) {
            ctx.getBeanFactory().registerSingleton(
                    EncryptablePropertyResolverConfiguration.RESOLVER_BEAN_NAME,
                    (com.ulisesbocchio.jasyptspringboot.EncryptablePropertyResolver) v -> v);
            ctx.getBeanFactory().registerSingleton(
                    EncryptablePropertyResolverConfiguration.FILTER_BEAN_NAME,
                    (com.ulisesbocchio.jasyptspringboot.EncryptablePropertyFilter) (s, n) -> true);
            ctx.register(MultipleUnnamedSourcesConfig.class);
            ctx.refresh();

            List<String> generatedNames = ctx.getEnvironment().getPropertySources().stream()
                    .map(org.springframework.core.env.PropertySource::getName)
                    .filter(name -> name.startsWith("EncryptedPropertySource#"))
                    .toList();
            assertThat(generatedNames).hasSize(2)
                    .allSatisfy(name -> assertThat(name).matches("EncryptedPropertySource#[0-9]+"));
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) {
                throw new AssertionError("Timed out waiting on latch");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    static final class CustomRefreshEvent extends ApplicationEvent {
        CustomRefreshEvent(Object source) {
            super(source);
        }
    }

    static final class TrackingEncryptablePropertySource extends MapPropertySource
            implements com.ulisesbocchio.jasyptspringboot.EncryptablePropertySource<Map<String, Object>> {
        private final MapPropertySource delegate;
        private final AtomicInteger refreshCount;

        TrackingEncryptablePropertySource(MapPropertySource delegate, AtomicInteger refreshCount) {
            super(delegate.getName(), delegate.getSource());
            this.delegate = delegate;
            this.refreshCount = refreshCount;
        }

        @Override
        public org.springframework.core.env.PropertySource<Map<String, Object>> getDelegate() {
            return delegate;
        }

        @Override
        public void refresh() {
            refreshCount.incrementAndGet();
        }
    }

    @Configuration
    @EncryptablePropertySource(value = "classpath:nonexistent-a.properties", ignoreResourceNotFound = true)
    @EncryptablePropertySource(value = "classpath:nonexistent-b.properties", ignoreResourceNotFound = true)
    static class MultipleUnnamedSourcesConfig {
    }
}
