package com.ulisesbocchio.jasyptspringboot.aop;

import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySource;
import com.ulisesbocchio.jasyptspringboot.EncryptablePropertySourceConverter;
import com.ulisesbocchio.jasyptspringboot.configuration.EnvCopy;
import com.ulisesbocchio.jasyptspringboot.wrapper.EncryptableMutablePropertySourcesWrapper;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.PropertySources;

import java.lang.reflect.InvocationTargetException;

/**
 * <p>EncryptableMutablePropertySourcesInterceptor class.</p>
 *
 * @author Ulises Bocchio
 * @version $Id: $Id
 */
public class EncryptableMutablePropertySourcesInterceptor implements MethodInterceptor {

    private final EncryptablePropertySourceConverter propertyConverter;
    private final EnvCopy envCopy;
    private Boolean lastDecryptEmbedded;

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
                    boolean before = currentDecryptEmbeddedBeforeMutation();
                    Object result = invokeTarget(invocation, attach(arguments[0]));
                    if (envCopy != null) {
                        envCopy.addFirst((PropertySource<?>) arguments[0]);
                    }
                    refreshIfPolicyChanged(invocation.getThis(), before);
                    return result;
                }
            case "addLast":
                synchronized (lock) {
                    boolean before = currentDecryptEmbeddedBeforeMutation();
                    Object result = invokeTarget(invocation, attach(arguments[0]));
                    if (envCopy != null) {
                        envCopy.addLast((PropertySource<?>) arguments[0]);
                    }
                    refreshIfPolicyChanged(invocation.getThis(), before);
                    return result;
                }
            case "addBefore":
                synchronized (lock) {
                    assertAnchorPresent(invocation.getThis(), (String) arguments[0]);
                    boolean before = currentDecryptEmbeddedBeforeMutation();
                    Object result = invokeTarget(invocation, arguments[0], attach(arguments[1]));
                    if (envCopy != null) {
                        if (invocation.getThis() instanceof PropertySources) {
                            envCopy.addRelative((PropertySources) invocation.getThis(), (String) arguments[0], (PropertySource<?>) arguments[1], true);
                        } else {
                            envCopy.addBefore((String) arguments[0], (PropertySource<?>) arguments[1]);
                        }
                    }
                    refreshIfPolicyChanged(invocation.getThis(), before);
                    return result;
                }
            case "addAfter":
                synchronized (lock) {
                    assertAnchorPresent(invocation.getThis(), (String) arguments[0]);
                    boolean before = currentDecryptEmbeddedBeforeMutation();
                    Object result = invokeTarget(invocation, arguments[0], attach(arguments[1]));
                    if (envCopy != null) {
                        if (invocation.getThis() instanceof PropertySources) {
                            envCopy.addRelative((PropertySources) invocation.getThis(), (String) arguments[0], (PropertySource<?>) arguments[1], false);
                        } else {
                            envCopy.addAfter((String) arguments[0], (PropertySource<?>) arguments[1]);
                        }
                    }
                    refreshIfPolicyChanged(invocation.getThis(), before);
                    return result;
                }
            case "replace":
                synchronized (lock) {
                    boolean before = currentDecryptEmbeddedBeforeMutation();
                    Object result = invokeTarget(invocation, arguments[0], attach(arguments[1]));
                    if (envCopy != null) {
                        envCopy.replace((String) arguments[0], (PropertySource<?>) arguments[1]);
                    }
                    refreshIfPolicyChanged(invocation.getThis(), before);
                    return result;
                }
            case "remove":
                synchronized (lock) {
                    boolean before = currentDecryptEmbeddedBeforeMutation();
                    Object result = invocation.proceed();
                    if (envCopy != null) {
                        envCopy.remove((String) arguments[0]);
                    }
                    refreshIfPolicyChanged(invocation.getThis(), before);
                    while (result instanceof EncryptablePropertySource) {
                        result = ((EncryptablePropertySource<?>) result).getDelegate();
                    }
                    return result;
                }
            default:
                return invocation.proceed();
        }
    }

    private void assertAnchorPresent(Object target, String relativePropertySourceName) {
        if (target instanceof PropertySources && !((PropertySources) target).contains(relativePropertySourceName)) {
            throw new IllegalArgumentException("PropertySource named '" + relativePropertySourceName + "' does not exist");
        }
    }

    private Object invokeTarget(MethodInvocation invocation, Object... args) throws Throwable {
        try {
            return invocation.getMethod().invoke(invocation.getThis(), args);
        } catch (InvocationTargetException e) {
            throw e.getTargetException();
        }
    }

    private boolean currentDecryptEmbeddedBeforeMutation() {
        if (lastDecryptEmbedded == null) {
            lastDecryptEmbedded = EncryptableMutablePropertySourcesWrapper.isDecryptEmbedded(envCopy);
        }
        return lastDecryptEmbedded;
    }

    private void refreshIfPolicyChanged(Object target, boolean decryptEmbeddedBefore) {
        boolean after = EncryptableMutablePropertySourcesWrapper.isDecryptEmbedded(envCopy);
        lastDecryptEmbedded = after;
        if (decryptEmbeddedBefore != after && target instanceof PropertySources) {
            EncryptableMutablePropertySourcesWrapper.refreshAllPropertySources((PropertySources) target);
        }
    }
}
