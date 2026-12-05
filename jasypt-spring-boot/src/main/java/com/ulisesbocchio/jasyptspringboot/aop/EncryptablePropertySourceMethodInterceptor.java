package com.ulisesbocchio.jasyptspringboot.aop;

import com.ulisesbocchio.jasyptspringboot.caching.CachingDelegateEncryptablePropertySource;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyFilter;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertyResolver;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.aop.support.AopUtils;
import org.springframework.boot.origin.OriginLookup;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.SystemEnvironmentPropertySource;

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
        super(delegate, resolver, filter);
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
        if (isRefreshCall(invocation)) {
            refresh();
            return null;
        }
        if (isGetDelegateCall(invocation)) {
            return getDelegate();
        }
        if (isGetPropertyCall(invocation)) {
            return getProperty(getNameArgument(invocation));
        }
        if (isGetSourceCall(invocation)) {
            return getSource();
        }
        if (isNotImplementedByDelegate(invocation)) {
            return AopUtils.invokeJoinpointUsingReflection(this, invocation.getMethod(), invocation.getArguments());
        }
        return invocation.proceed();
    }

    /**
     * The proxy adds {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertySource} and its parent interfaces
     * to the proxied class. Spring Boot calls those methods (i.e. {@code isImmutable}, {@code getOrigin}) on any
     * property source that exposes them, and a delegate that doesn't implement them can't answer.
     */
    private boolean isNotImplementedByDelegate(MethodInvocation invocation) {
        return !invocation.getMethod().getDeclaringClass().isInstance(getDelegate());
    }

    private String getNameArgument(MethodInvocation invocation) {
        return (String) invocation.getArguments()[0];
    }

    private boolean isGetDelegateCall(MethodInvocation invocation) {
        return invocation.getMethod().getName().equals("getDelegate");
    }

    private boolean isGetSourceCall(MethodInvocation invocation) {
        return invocation.getMethod().getName().equals("getSource")
                && invocation.getMethod().getParameterCount() == 0;
    }

    private boolean isRefreshCall(MethodInvocation invocation) {
        return invocation.getMethod().getName().equals("refresh");
    }

    private boolean isGetPropertyCall(MethodInvocation invocation) {
        return invocation.getMethod().getName().equals("getProperty")
                && invocation.getMethod().getParameters().length == 1
                && invocation.getMethod().getParameters()[0].getType() == String.class;
    }
}
