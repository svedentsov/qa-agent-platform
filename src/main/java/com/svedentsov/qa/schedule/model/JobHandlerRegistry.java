package com.svedentsov.qa.schedule.model;

import com.svedentsov.qa.schedule.dto.ParameterSchemaField;
import com.svedentsov.qa.schedule.dto.ScheduledJobHandlerDescriptor;
import org.springframework.aop.support.AopUtils;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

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
        List<ParameterSchemaField> parameterSchema = metadata == null ? List.of() : metadata.parameterSchema();
        List<String> requiredInputs = metadata == null
                ? parameterSchema.stream().filter(ParameterSchemaField::required).map(ParameterSchemaField::name).toList()
                : metadata.requiredInputs();

        return new ScheduledJobHandlerDescriptor(
                targetClass.getSimpleName(),
                targetClass.getName(),
                metadata == null ? targetClass.getSimpleName() : metadata.displayName(),
                metadata == null ? "Обработчик запланированной задачи" : metadata.description(),
                metadata == null ? "job-handler" : metadata.category(),
                metadata == null || metadata.enabled(),
                metadata == null || metadata.allowAdditionalParameters(),
                parameterSchema,
                metadata == null ? null : metadata.targetType(),
                metadata == null ? null : metadata.targetName(),
                metadata == null ? ScheduleMappingLevel.INFO : metadata.level(),
                metadata == null ? null : metadata.owner(),
                metadata == null ? null : metadata.schemaId(),
                metadata == null ? "v1" : metadata.schemaVersion(),
                metadata == null || metadata.jsonSchema() == null ? jsonSchema(parameterSchema) : metadata.jsonSchema(),
                metadata == null ? null : metadata.samplePayload(),
                requiredInputs
        );
    }

    private String jsonSchema(List<ParameterSchemaField> fields) {
        if (fields == null || fields.isEmpty()) {
            return null;
        }
        String properties = fields.stream()
                .map(field -> "\"" + escape(field.name()) + "\":{" +
                        "\"type\":\"" + escape(jsonType(field.type())) + "\"" +
                        (field.description() == null ? "" : ",\"description\":\"" + escape(field.description()) + "\"") +
                        "}")
                .collect(Collectors.joining(","));
        String required = fields.stream()
                .filter(ParameterSchemaField::required)
                .map(field -> "\"" + escape(field.name()) + "\"")
                .collect(Collectors.joining(","));
        return "{\"type\":\"object\",\"properties\":{" + properties + "},\"required\":[" + required + "]}";
    }

    private String jsonType(String type) {
        if (type == null || type.isBlank()) {
            return "string";
        }
        String normalized = type.trim().toLowerCase();
        return switch (normalized) {
            case "integer", "number", "boolean", "object", "array" -> normalized;
            default -> "string";
        };
    }

    private String escape(String value) {
        return value == null ? "" : value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private Class<?> targetClass(JobHandler handler) {
        Class<?> targetClass = AopUtils.getTargetClass(handler);
        return targetClass == null ? handler.getClass() : targetClass;
    }
}
