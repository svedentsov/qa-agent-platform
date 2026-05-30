package com.svedentsov.qa.tms.infrastructure.security;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Annotation for resolving current user identity from HTTP context.
 */
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
public @interface CurrentUser {

    /**
     * Header to read user identity from.
     */
    String header() default "X-User-Name";

    /**
     * If true and no identity could be resolved, request fails with 401.
     */
    boolean required() default false;

    /**
     * Default value when identity is not mandatory and no header/principal is present.
     */
    String defaultValue() default "system";
}
