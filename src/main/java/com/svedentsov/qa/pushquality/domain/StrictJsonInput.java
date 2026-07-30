package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.annotation.JsonAnySetter;

/**
 * Opt-in strict JSON boundary for push-profile management commands.
 *
 * <p>The application ObjectMapper intentionally ignores unknown properties for
 * legacy APIs. Profile-builder commands implement this interface so a typo or
 * an unsupported safety field cannot be accepted silently.</p>
 */
public interface StrictJsonInput {

    @JsonAnySetter
    default void rejectUnknownJsonProperty(
            String propertyName,
            Object ignoredValue
    ) {
        throw new IllegalArgumentException(
                "Unknown JSON property is not allowed: " + propertyName
        );
    }
}
