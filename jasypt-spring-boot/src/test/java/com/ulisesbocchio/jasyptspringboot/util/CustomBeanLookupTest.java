package com.ulisesbocchio.jasyptspringboot.util;

import jakarta.annotation.PostConstruct;
import com.ulisesbocchio.jasyptspringboot.crypto.StringEncryptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.BeanCurrentlyInCreationException;
import org.springframework.beans.factory.BeanNotOfRequiredTypeException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.AutowiredAnnotationBeanPostProcessor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.CommonAnnotationBeanPostProcessor;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The custom encryptor, detector, resolver and filter beans are looked up the first time a property is read, which
 * can be before Spring has registered its bean post-processors. A bean created that early must still be created the
 * way it is declared (issue #434).
 */
class CustomBeanLookupTest {

    private static final String CUSTOM_BEAN = "jasyptStringEncryptor";

    private AnnotationConfigApplicationContext context;

    @AfterEach
    void closeContext() {
        if (context != null) {
            context.close();
        }
    }

    @Test
    void findsNothingWhenThereIsNoBeanWithThatName() {
        refresh(beanFactory -> null);

        assertThat(CustomBeanLookup.find(context.getBeanFactory(), CUSTOM_BEAN, StringEncryptor.class)).isEmpty();
    }

    @Test
    void beanWithAConstructorThatTakesArgumentsIsCreatedWhileBeanFactoryPostProcessorsRun() {
        context = new AnnotationConfigApplicationContext();
        context.registerBean(CUSTOM_BEAN, ConstructorInjectedEncryptor.class);

        Optional<StringEncryptor> found = refresh(beanFactory -> CustomBeanLookup.find(beanFactory, CUSTOM_BEAN, StringEncryptor.class));

        assertThat(found).containsInstanceOf(ConstructorInjectedEncryptor.class);
        ConstructorInjectedEncryptor encryptor = (ConstructorInjectedEncryptor) found.get();
        assertThat(encryptor.password).isEqualTo("from-the-environment");
        assertThat(encryptor.environment).isSameAs(context.getEnvironment());
        assertThat(context.getBean(CUSTOM_BEAN)).isSameAs(encryptor);
    }

    @Test
    void fieldsAreInjectedAndInitCallbacksRunWhileBeanFactoryPostProcessorsRun() {
        context = new AnnotationConfigApplicationContext();
        context.registerBean(CUSTOM_BEAN, FieldInjectedEncryptor.class);
        context.registerBean(Collaborator.class);

        Optional<StringEncryptor> found = refresh(beanFactory -> CustomBeanLookup.find(beanFactory, CUSTOM_BEAN, StringEncryptor.class));

        FieldInjectedEncryptor encryptor = (FieldInjectedEncryptor) found.orElseThrow();
        assertThat(encryptor.password).isEqualTo("from-the-environment");
        assertThat(encryptor.collaborator).isNotNull();
        assertThat(encryptor.collaborator.environment)
                .as("beans the custom bean depends on are injected too")
                .isSameAs(context.getEnvironment());
        assertThat(encryptor.initialized).isTrue();
    }

    @Test
    void postProcessorsAreOnlyBorrowedForTheLookup() {
        context = new AnnotationConfigApplicationContext();
        context.registerBean(CUSTOM_BEAN, ConstructorInjectedEncryptor.class);
        List<List<BeanPostProcessor>> postProcessors = new ArrayList<>();

        refresh(beanFactory -> {
            postProcessors.add(List.copyOf(((DefaultListableBeanFactory) beanFactory).getBeanPostProcessors()));
            CustomBeanLookup.find(beanFactory, CUSTOM_BEAN, StringEncryptor.class);
            postProcessors.add(List.copyOf(((DefaultListableBeanFactory) beanFactory).getBeanPostProcessors()));
            return null;
        });

        assertThat(postProcessors.get(0)).noneMatch(AutowiredAnnotationBeanPostProcessor.class::isInstance);
        assertThat(postProcessors.get(1))
                .as("the bean factory is left the way Spring expects to find it when it registers the post-processors")
                .isEqualTo(postProcessors.get(0));
        assertThat(context.getDefaultListableBeanFactory().getBeanPostProcessors())
                .filteredOn(AutowiredAnnotationBeanPostProcessor.class::isInstance).hasSize(1);
        assertThat(context.getDefaultListableBeanFactory().getBeanPostProcessors())
                .filteredOn(CommonAnnotationBeanPostProcessor.class::isInstance).hasSize(1);
    }

    @Test
    void postProcessorsStayWhenSpringRegisteredItsOwnDuringTheLookup() {
        context = new AnnotationConfigApplicationContext();
        context.registerBean(CUSTOM_BEAN, RegistersAPostProcessorEncryptor.class);
        List<List<BeanPostProcessor>> postProcessors = new ArrayList<>();

        refresh(beanFactory -> {
            CustomBeanLookup.find(beanFactory, CUSTOM_BEAN, StringEncryptor.class);
            postProcessors.add(List.copyOf(((DefaultListableBeanFactory) beanFactory).getBeanPostProcessors()));
            return null;
        });

        assertThat(postProcessors.get(0))
                .as("post-processors that were registered while the bean was being created are not taken away")
                .anyMatch(AutowiredAnnotationBeanPostProcessor.class::isInstance)
                .anyMatch(RegistersAPostProcessorEncryptor.MARKER::equals);
    }

    @Test
    void lookupAfterTheContextIsRefreshedLeavesThePostProcessorsAlone() {
        context = new AnnotationConfigApplicationContext();
        context.registerBean(CUSTOM_BEAN, ConstructorInjectedEncryptor.class);
        refresh(beanFactory -> null);
        List<BeanPostProcessor> before = List.copyOf(context.getDefaultListableBeanFactory().getBeanPostProcessors());

        Optional<StringEncryptor> found = CustomBeanLookup.find(context.getBeanFactory(), CUSTOM_BEAN, StringEncryptor.class);

        assertThat(found).containsSame(context.getBean(CUSTOM_BEAN, StringEncryptor.class));
        assertThat(context.getDefaultListableBeanFactory().getBeanPostProcessors()).isEqualTo(before);
    }

    @Test
    void beanOfAnotherTypeIsReported() {
        context = new AnnotationConfigApplicationContext();
        context.registerBean(CUSTOM_BEAN, Collaborator.class);
        refresh(beanFactory -> null);

        assertThatThrownBy(() -> CustomBeanLookup.find(context.getBeanFactory(), CUSTOM_BEAN, StringEncryptor.class))
                .isInstanceOf(BeanNotOfRequiredTypeException.class);
    }

    @Test
    void lookupOfABeanThatIsStillBeingCreatedExplainsWhatHappened() {
        context = new AnnotationConfigApplicationContext();
        context.registerBean(CUSTOM_BEAN, LooksItselfUpEncryptor.class);

        assertThatThrownBy(() -> refresh(beanFactory -> CustomBeanLookup.find(beanFactory, CUSTOM_BEAN, StringEncryptor.class)))
                .hasRootCauseInstanceOf(BeanCurrentlyInCreationException.class)
                .hasStackTraceContaining("The custom StringEncryptor bean 'jasyptStringEncryptor' is needed to read a property "
                        + "while that same bean is still being created");
    }

    private <T> T refresh(Function<ConfigurableListableBeanFactory, T> whileBeanFactoryPostProcessorsRun) {
        if (context == null) {
            context = new AnnotationConfigApplicationContext();
        }
        context.getEnvironment().getPropertySources()
                .addFirst(new MapPropertySource("test", Map.of("encryptor.password", "from-the-environment")));
        List<T> result = new ArrayList<>();
        context.addBeanFactoryPostProcessor(beanFactory -> {
            // What PropertySourcesPlaceholderConfigurer does in an application, before any other post-processor
            beanFactory.addEmbeddedValueResolver(context.getEnvironment()::resolvePlaceholders);
        });
        context.registerBean("lookup", BeanFactoryPostProcessor.class,
                () -> beanFactory -> result.add(whileBeanFactoryPostProcessorsRun.apply(beanFactory)));
        context.refresh();
        return result.get(0);
    }

    static abstract class TestEncryptor implements StringEncryptor {

        @Override
        public String encrypt(String message) {
            return message;
        }

        @Override
        public String decrypt(String encryptedMessage) {
            return encryptedMessage;
        }
    }

    static class ConstructorInjectedEncryptor extends TestEncryptor {

        final String password;
        final Environment environment;

        ConstructorInjectedEncryptor(@Value("${encryptor.password}") String password, Environment environment) {
            this.password = password;
            this.environment = environment;
        }
    }

    static class FieldInjectedEncryptor extends TestEncryptor {

        @Value("${encryptor.password}")
        String password;

        @Autowired
        Collaborator collaborator;

        boolean initialized;

        @PostConstruct
        void initialize() {
            initialized = true;
        }
    }

    static class Collaborator {

        @Autowired
        Environment environment;
    }

    static class RegistersAPostProcessorEncryptor extends TestEncryptor {

        static final BeanPostProcessor MARKER = new BeanPostProcessor() {
        };

        RegistersAPostProcessorEncryptor(DefaultListableBeanFactory beanFactory) {
            // Stands in for Spring registering its bean post-processors on the thread that refreshes the context
            beanFactory.addBeanPostProcessor(MARKER);
        }
    }

    static class LooksItselfUpEncryptor extends TestEncryptor {

        LooksItselfUpEncryptor(DefaultListableBeanFactory beanFactory) {
            CustomBeanLookup.find(beanFactory, CUSTOM_BEAN, StringEncryptor.class);
        }
    }
}
