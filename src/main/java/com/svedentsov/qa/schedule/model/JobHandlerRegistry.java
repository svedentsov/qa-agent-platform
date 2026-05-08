package com.svedentsov.qa.schedule.model;

import com.svedentsov.qa.schedule.dto.ScheduledJobHandlerDescriptor;
import org.springframework.aop.support.AopUtils;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

@Component
public class JobHandlerRegistry {

    private final List<JobHandler> handlers;

    public JobHandlerRegistry(List<JobHandler> handlers) {
        this.handlers = handlers == null ? List.of() : List.copyOf(handlers);
    }

    public List<ScheduledJobHandlerDescriptor> getHandlers() {
        return handlers.stream()
                .map(this::toDescriptor)
                .sorted(Comparator.comparing(ScheduledJobHandlerDescriptor::displayName))
                .toList();
    }

    public Optional<ScheduledJobHandlerDescriptor> findByClassName(String className) {
        if (className == null || className.isBlank()) {
            return Optional.empty();
        }
        return handlers.stream()
                .map(this::toDescriptor)
                .filter(descriptor -> descriptor.className().equals(className.trim()))
                .findFirst();
    }

    public Optional<JobHandler> findHandler(String className) {
        if (className == null || className.isBlank()) {
            return Optional.empty();
        }
        return handlers.stream()
                .filter(handler -> targetClass(handler).getName().equals(className.trim()))
                .findFirst();
    }

    private ScheduledJobHandlerDescriptor toDescriptor(JobHandler handler) {
        Class<?> targetClass = targetClass(handler);
        JobHandlerMetadata metadata = handler instanceof JobHandlerMetadata handlerMetadata
                ? handlerMetadata
                : null;

        return new ScheduledJobHandlerDescriptor(
                targetClass.getSimpleName(),
                targetClass.getName(),
                metadata == null ? targetClass.getSimpleName() : metadata.displayName(),
                metadata == null ? "Обработчик запланированной задачи" : metadata.description(),
                metadata == null ? "job-handler" : metadata.category(),
                metadata == null || metadata.enabled(),
                metadata == null || metadata.allowAdditionalParameters(),
                metadata == null ? List.of() : metadata.parameterSchema()
        );
    }

    private Class<?> targetClass(JobHandler handler) {
        Class<?> targetClass = AopUtils.getTargetClass(handler);
        return targetClass == null ? handler.getClass() : targetClass;
    }
}
