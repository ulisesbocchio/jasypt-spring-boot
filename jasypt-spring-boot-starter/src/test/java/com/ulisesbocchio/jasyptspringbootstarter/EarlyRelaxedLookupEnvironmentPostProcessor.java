package com.ulisesbocchio.jasyptspringbootstarter;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.support.SystemEnvironmentPropertySourceEnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;

/**
 * Looks a property up by its relaxed name right after Spring Boot has rebuilt the system environment property source,
 * which makes Spring Boot take its snapshot of the system environment map at that point.
 * <p>
 * Spring Boot's own {@code CloudFoundryVcapEnvironmentPostProcessor} does the same at the same order. Whether it runs
 * before or after the library's post-processors of that order depends on the order of the class path, so the tests
 * register this one from the test classes, which always come first.
 */
public class EarlyRelaxedLookupEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        environment.getProperty("spring.main.cloud-platform");
    }

    @Override
    public int getOrder() {
        return SystemEnvironmentPropertySourceEnvironmentPostProcessor.DEFAULT_ORDER + 1;
    }
}
