package com.svedentsov.qa.schedule.model;

import com.svedentsov.qa.schedule.dto.ScheduledJobHandlerDescriptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;

@Component
public class JobHandlerValidator {

    private final JobHandlerRegistry jobHandlerRegistry;

    public JobHandlerValidator() {
        this(null);
    }

    @Autowired
    public JobHandlerValidator(JobHandlerRegistry jobHandlerRegistry) {
        this.jobHandlerRegistry = jobHandlerRegistry;
    }

    public ValidationResult validate(String handlerClassName) {
        if (handlerClassName == null || handlerClassName.isBlank()) {
            return ValidationResult.invalid("Handler class must not be empty");
        }

        if (jobHandlerRegistry != null) {
            var descriptor = jobHandlerRegistry.findByClassName(handlerClassName);
            if (descriptor.isPresent()) {
                return descriptor.filter(ScheduledJobHandlerDescriptor::enabled)
                        .map(ignored -> ValidationResult.valid())
                        .orElseGet(() -> ValidationResult.invalid("Handler is registered but disabled: " + handlerClassName));
            }
        }

        try {
            Class<?> handlerClass = Class.forName(handlerClassName);
            Constructor<?> noArgConstructor = handlerClass.getDeclaredConstructor();

            if (!Modifier.isPublic(noArgConstructor.getModifiers())) {
                return ValidationResult.invalid("Handler class must have public no-arg constructor");
            }

            if (!Runnable.class.isAssignableFrom(handlerClass) && !JobHandler.class.isAssignableFrom(handlerClass)) {
                return ValidationResult.invalid("Handler class must implement Runnable or JobHandler");
            }

            return ValidationResult.valid();
        } catch (ClassNotFoundException e) {
            return ValidationResult.invalid("Handler class not found: " + handlerClassName);
        } catch (NoSuchMethodException e) {
            return ValidationResult.invalid("Handler class must have no-arg constructor");
        }
    }
}
