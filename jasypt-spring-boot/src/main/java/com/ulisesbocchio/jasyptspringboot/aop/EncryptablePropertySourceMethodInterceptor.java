package com.ulisesbocchio.jasyptspringboot.aop;

import com.ulisesbocchio.jasyptspringboot.caching.CachePolicy;
import com.ulisesbocchio.jasyptspringboot.caching.CachingDelegateEncryptablePropertySource;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyFilter;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyResolver;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.aop.support.AopUtils;
import org.springframework.boot.origin.OriginLookup;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.lang.reflect.Method;

/**
 * <p>EncryptablePropertySourceMethodInterceptor class.</p>
 *
 * @author Ulises Bocchio
 * @version $Id: $Id
 */
public class EncryptablePropertySourceMethodInterceptor<T> extends CachingDelegateEncryptablePropertySource<T> implements MethodInterceptor {

    /**
     * <p>Constructor for EncryptablePropertySourceMethodInterceptor.</p>
     *
     * @param delegate a {@link org.springframework.core.env.PropertySource} object
     * @param resolver a {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertyResolver} object
     * @param filter a {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertyFilter} object
     */
    public EncryptablePropertySourceMethodInterceptor(PropertySource<T> delegate, EncryptablePropertyResolver resolver, EncryptablePropertyFilter filter) {
        this(delegate, resolver, filter, CachePolicy.memory());
    }

    /**
     * Creates an {@link EncryptablePropertySourceMethodInterceptor} with an explicit {@link CachePolicy}.
     *
     * @since 7.1.0
     */
    public EncryptablePropertySourceMethodInterceptor(PropertySource<T> delegate, EncryptablePropertyResolver resolver, EncryptablePropertyFilter filter, CachePolicy cachePolicy) {
        super(delegate, resolver, filter, cachePolicy);
        setWrapGetSource(isSystemEnvironmentRebuiltBySpringBoot(delegate));
    }

    /**
     * Spring Boot resolves relaxed names such as {@code my.pwd} against a snapshot of the map behind the system
     * environment source rather than through {@code getProperty}, so that map has to decrypt too. The source that
     * implements {@link OriginLookup} is the one Spring Boot has rebuilt on top of the raw map, and nothing asks it
     * for the raw map anymore. Same rule as in
     * {@link com.ulisesbocchio.jasyptspringboot.wrapper.EncryptableSystemEnvironmentPropertySourceWrapper}.
     */
    private static boolean isSystemEnvironmentRebuiltBySpringBoot(PropertySource<?> delegate) {
        return delegate instanceof SystemEnvironmentPropertySource && delegate instanceof OriginLookup;
    }

    /** {@inheritDoc} */
    @Override
    public Object invoke(MethodInvocation invocation) throws Throwable {
        Method method = invocation.getMethod();
        if (isGetPropertyCall(method)) {
            return getProperty(getNameArgument(invocation));
        }
        if (isRefreshCall(method)) {
            refresh();
            return null;
        }
        if (isGetDelegateCall(method)) {
            return getDelegate();
        }
        if (isGetSourceCall(method)) {
            return getSource();
        }
        if (isNotImplementedByDelegate(method)) {
            return AopUtils.invokeJoinpointUsingReflection(this, method, invocation.getArguments());
        }
        return invocation.proceed();
    }

    /**
     * The proxy adds {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertySource} and its parent interfaces
     * to the proxied class. Spring Boot calls those methods (i.e. {@code isImmutable}, {@code getOrigin}) on any
     * property source that exposes them, and a delegate that doesn't implement them can't answer.
     */
    private boolean isNotImplementedByDelegate(Method method) {
        return !method.getDeclaringClass().isInstance(getDelegate());
    }

    private String getNameArgument(MethodInvocation invocation) {
        return (String) invocation.getArguments()[0];
    }

    private boolean isGetDelegateCall(Method method) {
        return method.getParameterCount() == 0 && "getDelegate".equals(method.getName());
    }

    private boolean isGetSourceCall(Method method) {
        return method.getParameterCount() == 0 && "getSource".equals(method.getName());
    }

    private boolean isRefreshCall(Method method) {
        return method.getParameterCount() == 0 && "refresh".equals(method.getName());
    }

    private boolean isGetPropertyCall(Method method) {
        return method.getParameterCount() == 1
                && "getProperty".equals(method.getName())
                && method.getParameterTypes()[0] == String.class;
    }
}
