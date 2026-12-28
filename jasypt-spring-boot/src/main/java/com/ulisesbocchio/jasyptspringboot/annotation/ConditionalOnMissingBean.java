package com.ulisesbocchio.jasyptspringboot.annotation;

import com.ulisesbocchio.jasyptspringboot.condition.OnMissingBeanCondition;
import org.springframework.context.annotation.Conditional;

import java.lang.annotation.*;

/**
 * Similar to Spring's condition but supports placeholders.
 * It only works with explicit {@link org.springframework.context.annotation.Bean} name attribute specified.
 *
 * @author Ulises Bocchio
 * @version $Id: $Id
 * @deprecated Unused internally since lazy bean lookup and {@code @Fallback} replaced conditional bean registration;
 * scheduled for removal in 7.0.
 */
@Deprecated(since = "6.2.0", forRemoval = true)
@SuppressWarnings("removal")
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Conditional(OnMissingBeanCondition.class)
public @interface ConditionalOnMissingBean {
}
