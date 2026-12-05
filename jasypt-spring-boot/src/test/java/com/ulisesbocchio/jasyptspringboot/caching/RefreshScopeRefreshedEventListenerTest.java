package com.ulisesbocchio.jasyptspringboot.caching;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyFilter;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyResolver;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySource;
import com.ulisesbocchio.jasyptspringboot.properties.JasyptEncryptorConfigurationProperties;
import com.ulisesbocchio.jasyptspringboot.wrapper.EncryptableCompositePropertySourceWrapper;
import com.ulisesbocchio.jasyptspringboot.wrapper.EncryptableMapPropertySourceWrapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.web.server.servlet.context.ServletWebServerInitializedEvent;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.PayloadApplicationEvent;
import org.springframework.core.env.CompositePropertySource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class RefreshScopeRefreshedEventListenerTest {

    private static final EncryptablePropertyFilter FILTER = (source, name) -> true;

    private final AtomicInteger decryptions = new AtomicInteger();
    private final EncryptablePropertyResolver resolver = value -> "decrypted " + decryptions.incrementAndGet();
    private final StandardEnvironment environment = new StandardEnvironment();
    private final JasyptEncryptorConfigurationProperties config = new JasyptEncryptorConfigurationProperties();

    @Test
    void decryptsAgainAfterARefreshEvent() throws Exception {
        environment.getPropertySources().addFirst(
                new EncryptableMapPropertySourceWrapper(new MapPropertySource("map", Map.of("key", "ENC(x)")), resolver, FILTER));
        RefreshScopeRefreshedEventListener listener = listener();
        assertThat(environment.getProperty("key")).isEqualTo("decrypted 1");
        assertThat(environment.getProperty("key")).isEqualTo("decrypted 1");

        listener.onApplicationEvent(new RefreshEvent());

        assertThat(environment.getProperty("key")).isEqualTo("decrypted 2");
    }

    @Test
    void decryptsAgainWhatAWrappedCompositeHasCached() throws Exception {
        CompositePropertySource composite = new CompositePropertySource("composite");
        composite.addPropertySource(new MapPropertySource("nested", Map.of("key", "ENC(x)")));
        environment.getPropertySources().addFirst(new EncryptableCompositePropertySourceWrapper(composite, resolver, FILTER));
        RefreshScopeRefreshedEventListener listener = listener();
        assertThat(environment.getProperty("key")).isEqualTo("decrypted 1");

        listener.onApplicationEvent(new RefreshEvent());

        assertThat(environment.getProperty("key")).isEqualTo("decrypted 2");
    }

    @Test
    void decryptsAgainWhatSourcesInsideAPlainCompositeHaveCached() throws Exception {
        CompositePropertySource composite = new CompositePropertySource("composite");
        composite.addPropertySource(
                new EncryptableMapPropertySourceWrapper(new MapPropertySource("nested", Map.of("key", "ENC(x)")), resolver, FILTER));
        environment.getPropertySources().addFirst(composite);
        RefreshScopeRefreshedEventListener listener = listener();
        assertThat(environment.getProperty("key")).isEqualTo("decrypted 1");

        listener.onApplicationEvent(new RefreshEvent());

        assertThat(environment.getProperty("key")).isEqualTo("decrypted 2");
    }

    @Test
    void leavesTheCachesAloneOnOtherEvents() throws Exception {
        environment.getPropertySources().addFirst(
                new EncryptableMapPropertySourceWrapper(new MapPropertySource("map", Map.of("key", "ENC(x)")), resolver, FILTER));
        RefreshScopeRefreshedEventListener listener = listener();
        assertThat(environment.getProperty("key")).isEqualTo("decrypted 1");

        listener.onApplicationEvent(new PayloadApplicationEvent<>(this, "something else"));

        assertThat(environment.getProperty("key")).isEqualTo("decrypted 1");
    }

    @Test
    void doesNotWrapPropertySources() throws Exception {
        environment.getPropertySources().addFirst(new MapPropertySource("plain", Map.of("key", "ENC(x)")));
        RefreshScopeRefreshedEventListener listener = listener();

        listener.onApplicationEvent(new RefreshEvent());

        assertThat(environment.getPropertySources().get("plain")).isNotInstanceOf(EncryptablePropertySource.class);
    }

    @Test
    void theServletWebServerEventOfSpringBoot4IsARefreshEvent() throws Exception {
        environment.getPropertySources().addFirst(
                new EncryptableMapPropertySourceWrapper(new MapPropertySource("map", Map.of("key", "ENC(x)")), resolver, FILTER));
        RefreshScopeRefreshedEventListener listener = listener();
        assertThat(environment.getProperty("key")).isEqualTo("decrypted 1");

        listener.onApplicationEvent(mock(ServletWebServerInitializedEvent.class));

        assertThat(environment.getProperty("key")).isEqualTo("decrypted 2");
    }

    // #322: the event classes used to be looked up by name on every single event

    @Test
    void decidesOncePerEventClassWhetherItIsARefreshEvent() throws Exception {
        AtomicInteger checks = new AtomicInteger();
        RefreshScopeRefreshedEventListener listener = new RefreshScopeRefreshedEventListener(environment, config) {
            @Override
            boolean isAssignable(Class<?> clazz, Object value) {
                checks.incrementAndGet();
                return super.isAssignable(clazz, value);
            }
        };
        config.setRefreshedEventClasses(List.of(RefreshEvent.class.getName(), "not.on.the.Classpath"));
        listener.afterPropertiesSet();

        listener.onApplicationEvent(new PayloadApplicationEvent<>(this, "one"));
        int checksForTheFirstEvent = checks.get();
        for (int i = 0; i < 100; i++) {
            listener.onApplicationEvent(new PayloadApplicationEvent<>(this, "more"));
            listener.onApplicationEvent(new RefreshEvent());
        }

        assertThat(checksForTheFirstEvent).isPositive();
        // one more round for the first RefreshEvent, which stops at the class that matches
        assertThat(checks.get()).isLessThanOrEqualTo(checksForTheFirstEvent * 2);
    }

    private RefreshScopeRefreshedEventListener listener() throws Exception {
        config.setRefreshedEventClasses(List.of(RefreshEvent.class.getName()));
        RefreshScopeRefreshedEventListener listener = new RefreshScopeRefreshedEventListener(environment, config);
        listener.afterPropertiesSet();
        return listener;
    }

    static class RefreshEvent extends ApplicationEvent {
        RefreshEvent() {
            super("test");
        }
    }
}
