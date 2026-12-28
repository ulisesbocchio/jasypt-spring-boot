package com.ulisesbocchio.jasyptspringboot.aop;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySource;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySourceConverter;
import com.ulisesbocchio.jasyptspringboot.configuration.EnvCopy;
import com.ulisesbocchio.jasyptspringboot.wrapper.EncryptableMutablePropertySourcesWrapper;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.PropertySources;

/**
 * <p>EncryptableMutablePropertySourcesInterceptor class.</p>
 *
 * @author Ulises Bocchio
 * @version $Id: $Id
 */
public class EncryptableMutablePropertySourcesInterceptor implements MethodInterceptor {

    private final EncryptablePropertySourceConverter propertyConverter;
    private final EnvCopy envCopy;

    /**
     * <p>Constructor for EncryptableMutablePropertySourcesInterceptor.</p>
     *
     * @param propertyConverter a {@link com.ulisesbocchio.jasyptspringboot.EncryptablePropertySourceConverter} object
     * @param envCopy a {@link com.ulisesbocchio.jasyptspringboot.configuration.EnvCopy} object
     */
    public EncryptableMutablePropertySourcesInterceptor(EncryptablePropertySourceConverter propertyConverter, EnvCopy envCopy) {
        this.propertyConverter = propertyConverter;
        this.envCopy = envCopy;
    }

    private Object attach(Object propertySource) {
        PropertySource<?> source = (PropertySource<?>) propertySource;
        if (source instanceof EncryptablePropertySource) {
            EncryptableMutablePropertySourcesWrapper.refreshPropertySource(source);
        }
        return propertyConverter.makeEncryptable(source);
    }

    /** {@inheritDoc} */
    @Override
    public Object invoke(MethodInvocation invocation) throws Throwable {
        String method = invocation.getMethod().getName();
        Object[] arguments = invocation.getArguments();
        Object lock = envCopy != null ? envCopy : this;
        switch (method) {
            case "addFirst":
                synchronized (lock) {
                    boolean before = EncryptableMutablePropertySourcesWrapper.isDecryptEmbedded(envCopy);
                    envCopy.addFirst((PropertySource<?>) arguments[0]);
                    Object result = invocation.getMethod().invoke(invocation.getThis(), attach(arguments[0]));
                    refreshIfPolicyChanged(invocation.getThis(), before);
                    return result;
                }
            case "addLast":
                synchronized (lock) {
                    boolean before = EncryptableMutablePropertySourcesWrapper.isDecryptEmbedded(envCopy);
                    envCopy.addLast((PropertySource<?>) arguments[0]);
                    Object result = invocation.getMethod().invoke(invocation.getThis(), attach(arguments[0]));
                    refreshIfPolicyChanged(invocation.getThis(), before);
                    return result;
                }
            case "addBefore":
                synchronized (lock) {
                    boolean before = EncryptableMutablePropertySourcesWrapper.isDecryptEmbedded(envCopy);
                    envCopy.addBefore((String) arguments[0], (PropertySource<?>) arguments[1]);
                    Object result = invocation.getMethod().invoke(invocation.getThis(), arguments[0], attach(arguments[1]));
                    refreshIfPolicyChanged(invocation.getThis(), before);
                    return result;
                }
            case "addAfter":
                synchronized (lock) {
                    boolean before = EncryptableMutablePropertySourcesWrapper.isDecryptEmbedded(envCopy);
                    envCopy.addAfter((String) arguments[0], (PropertySource<?>) arguments[1]);
                    Object result = invocation.getMethod().invoke(invocation.getThis(), arguments[0], attach(arguments[1]));
                    refreshIfPolicyChanged(invocation.getThis(), before);
                    return result;
                }
            case "replace":
                synchronized (lock) {
                    boolean before = EncryptableMutablePropertySourcesWrapper.isDecryptEmbedded(envCopy);
                    envCopy.replace((String) arguments[0], (PropertySource<?>) arguments[1]);
                    Object result = invocation.getMethod().invoke(invocation.getThis(), arguments[0], attach(arguments[1]));
                    refreshIfPolicyChanged(invocation.getThis(), before);
                    return result;
                }
            case "remove":
                synchronized (lock) {
                    boolean before = EncryptableMutablePropertySourcesWrapper.isDecryptEmbedded(envCopy);
                    envCopy.remove((String) arguments[0]);
                    Object result = invocation.proceed();
                    refreshIfPolicyChanged(invocation.getThis(), before);
                    return result;
                }
            default:
                return invocation.proceed();
        }
    }

    private void refreshIfPolicyChanged(Object target, boolean decryptEmbeddedBefore) {
        if (target instanceof PropertySources) {
            EncryptableMutablePropertySourcesWrapper.refreshCachesIfPolicyChanged((PropertySources) target, envCopy, decryptEmbeddedBefore);
        }
    }
}
