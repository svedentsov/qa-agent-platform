package com.svedentsov.qa.schedule.model;

import org.springframework.stereotype.Component;

import java.lang.reflect.Constructor;

@Component
public class JobHandlerValidator {

    public ValidationResult validate(String handlerClassName) {
        if (handlerClassName == null || handlerClassName.isBlank()) {
            return ValidationResult.invalid("Handler class must not be empty");
        }

        try {
            Class<?> handlerClass = Class.forName(handlerClassName);
            Constructor<?> noArgConstructor = handlerClass.getDeclaredConstructor();

            if (!noArgConstructor.canAccess(null)) {
                return ValidationResult.invalid("Handler class must have public no-arg constructor");
            }

            return ValidationResult.valid();
        } catch (ClassNotFoundException e) {
            return ValidationResult.invalid("Handler class not found: " + handlerClassName);
        } catch (NoSuchMethodException e) {
            return ValidationResult.invalid("Handler class must have no-arg constructor");
        }
    }
}
