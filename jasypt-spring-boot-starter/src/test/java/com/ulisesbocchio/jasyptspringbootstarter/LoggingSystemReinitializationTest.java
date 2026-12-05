package com.ulisesbocchio.jasyptspringbootstarter;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.ulisesbocchio.jasyptspringboot.configuration.BootstrapSpringApplicationListener;
import com.ulisesbocchio.jasyptspringboot.configuration.EnableEncryptablePropertiesBeanFactoryPostProcessor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.bridge.SLF4JBridgeHandler;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Libraries that log through java.util.logging (Liquibase, for one) reach the application's log only through the
 * bridge handler that Spring Boot installs before it initializes the logging system. Re-initializing the logging
 * system must leave that bridge in place, and must be possible to switch off for applications that customize
 * logging before the context is refreshed.
 */
public class LoggingSystemReinitializationTest {

    private static final String JUL_LOGGER_NAME = "com.ulisesbocchio.jasyptspringbootstarter.jul";
    private static final String EARLY_APPENDER_NAME = "EARLY";

    private ConfigurableApplicationContext context;

    @AfterEach
    public void after() {
        rootLogger().detachAppender(EARLY_APPENDER_NAME);
        if (this.context != null) {
            this.context.close();
        }
    }

    @Test
    public void javaUtilLoggingStillReachesTheLoggingSystemAfterItIsReinitialized() {
        startWith();

        List<String> messages = captureFromJavaUtilLogging("logged through java.util.logging");
        assertEquals(List.of("logged through java.util.logging"), messages,
                "a java.util.logging record should reach the logging system exactly once");
        assertTrue(SLF4JBridgeHandler.isInstalled(),
                "the java.util.logging bridge handler is not installed after the logging system was re-initialized");
    }

    @Test
    public void loggingSystemIsResetByDefault() {
        startWith();

        assertNull(rootLogger().getAppender(EARLY_APPENDER_NAME),
                "resetting the logging system discards what was added to it before the context was refreshed");
    }

    @Test
    public void loggingSystemIsLeftAloneWhenResetIsDisabled() {
        startWith("--jasypt.encryptor.reset-logging-system=false");

        assertNotNull(rootLogger().getAppender(EARLY_APPENDER_NAME),
                "an appender added before the context was refreshed should survive when the reset is disabled");
        assertEquals(List.of("logged through java.util.logging"),
                captureFromJavaUtilLogging("logged through java.util.logging"));
    }

    @Test
    public void resetCanBeDisabledWithAnyNameFormTheBinderAccepts() {
        startWith("--jasypt.encryptor.resetLoggingSystem=false");

        assertNotNull(rootLogger().getAppender(EARLY_APPENDER_NAME));
    }

    private void startWith(String... args) {
        this.context = new SpringApplicationBuilder(TestConfig.class)
                .web(WebApplicationType.NONE)
                .initializers(applicationContext -> {
                    ListAppender<ILoggingEvent> early = new ListAppender<>();
                    early.setName(EARLY_APPENDER_NAME);
                    early.setContext(rootLogger().getLoggerContext());
                    early.start();
                    rootLogger().addAppender(early);
                })
                .run(args);

        assertNotNull(this.context.getBean(EnableEncryptablePropertiesBeanFactoryPostProcessor.class));
        assertNotNull(BootstrapSpringApplicationListener.getApplicationEnvironmentPreparedEvent(),
                "the logging system is only re-initialized when the environment prepared event was recorded");
        assertSame(this.context.getEnvironment(),
                BootstrapSpringApplicationListener.getApplicationEnvironmentPreparedEvent().getEnvironment(),
                "the recorded event belongs to another application, so this one did not re-initialize logging");
    }

    private static Logger rootLogger() {
        return (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
    }

    private List<String> captureFromJavaUtilLogging(String message) {
        Logger root = rootLogger();
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.setContext(root.getLoggerContext());
        appender.start();
        root.addAppender(appender);
        try {
            java.util.logging.Logger.getLogger(JUL_LOGGER_NAME).info(message);
        } finally {
            root.detachAppender(appender);
            appender.stop();
        }
        return appender.list.stream()
                .filter(event -> JUL_LOGGER_NAME.equals(event.getLoggerName()))
                .map(ILoggingEvent::getFormattedMessage)
                .collect(Collectors.toList());
    }

    @Configuration
    @EnableAutoConfiguration
    static class TestConfig {

    }
}
