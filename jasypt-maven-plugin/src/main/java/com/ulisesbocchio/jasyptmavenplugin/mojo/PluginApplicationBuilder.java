package com.ulisesbocchio.jasyptmavenplugin.mojo;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.logging.LoggingApplicationListener;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.io.ResourceLoader;

import java.util.stream.Collectors;

/**
 * Builds the Spring Boot application the goals run in.
 * <p>
 * That application loads the configuration of the project the plugin is run on, because that is where the
 * <code>jasypt.encryptor.*</code> settings usually are. The same files also configure the project's own application,
 * and those settings must not reshape this one: it runs inside Maven, with the plugin's class path, not the project's.
 * So two groups of properties are not applied:
 * <ul>
 *     <li><code>spring.main.*</code>: for example <code>spring.main.web-application-type=servlet</code> asks for
 *     classes the plugin does not have.</li>
 *     <li><code>logging.*</code>: Maven does the logging. Applying for example <code>logging.config</code> or
 *     <code>logging.file.name</code> fails or creates log files, and leaves a shutdown hook behind that runs after
 *     Maven has discarded the plugin's class loader.</li>
 * </ul>
 */
public class PluginApplicationBuilder extends SpringApplicationBuilder {

    @Override
    protected SpringApplication createSpringApplication(ResourceLoader resourceLoader, Class<?>... sources) {
        return new PluginApplication(resourceLoader, sources);
    }

    private static class PluginApplication extends SpringApplication {

        PluginApplication(ResourceLoader resourceLoader, Class<?>... sources) {
            super(resourceLoader, sources);
            setListeners(getListeners().stream()
                    .filter(listener -> !(listener instanceof LoggingApplicationListener))
                    .collect(Collectors.toList()));
        }

        @Override
        protected void bindToSpringApplication(ConfigurableEnvironment environment) {
            // spring.main.* of the project is not for this application
        }
    }
}
