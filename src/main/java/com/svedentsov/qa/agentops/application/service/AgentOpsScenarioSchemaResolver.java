package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.request.SupportQualityRunRequest;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceArtifact;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceArtifactRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AgentOpsScenarioSchemaResolver {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final AgentOpsEvidenceArtifactRepository evidenceArtifactRepository;
    private final AgentOpsJsonService jsonService;
    private final ObjectMapper objectMapper;

    public Mono<SchemaResolution> resolve(SupportQualityRunRequest request) {
        if (request == null || !hasText(request.expectedJsonSchemaName()) && request.expectedJsonSchemaArtifactId() == null
                && isEmpty(request.expectedJsonSchema())) {
            return Mono.just(SchemaResolution.disabled());
        }
        if (!isEmpty(request.expectedJsonSchema())) {
            return Mono.just(new SchemaResolution(
                    true,
                    true,
                    firstNonBlank(request.expectedJsonSchemaName(), "Встроенная схема"),
                    request.expectedJsonSchemaArtifactId(),
                    request.expectedJsonSchema(),
                    null
            ));
        }
        if (request.expectedJsonSchemaArtifactId() != null) {
            return evidenceArtifactRepository.findById(request.expectedJsonSchemaArtifactId())
                    .map(artifact -> fromArtifact(request, artifact))
                    .defaultIfEmpty(unresolved(request, "Артефакт JSON-схемы не найден: " + request.expectedJsonSchemaArtifactId()));
        }
        return Mono.just(unresolved(request, "Содержимое JSON-схемы недоступно; выполнена только проверка валидности JSON."));
    }

    private SchemaResolution fromArtifact(SupportQualityRunRequest request, AgentOpsEvidenceArtifact artifact) {
        Map<String, Object> metadata = jsonService.toMap(artifact.getMetadata());
        Map<String, Object> schema = firstSchema(metadata);
        if (!schema.isEmpty()) {
            return new SchemaResolution(
                    true,
                    true,
                    firstNonBlank(request.expectedJsonSchemaName(), artifact.getName(), "JSON-схема"),
                    artifact.getId(),
                    schema,
                    null
            );
        }
        return unresolved(request, "Артефакт найден, но его metadata не содержит JSON-схему.");
    }

    private SchemaResolution unresolved(SupportQualityRunRequest request, String warning) {
        return new SchemaResolution(
                true,
                false,
                firstNonBlank(request.expectedJsonSchemaName(), "JSON-схема"),
                request.expectedJsonSchemaArtifactId(),
                Map.of(),
                warning
        );
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> firstSchema(Map<String, Object> metadata) {
        for (String key : new String[]{"jsonSchema", "expectedJsonSchema", "schema", "content", "payload"}) {
            Object value = metadata.get(key);
            if (value instanceof Map<?, ?> map) {
                Map<String, Object> result = new LinkedHashMap<>();
                map.forEach((entryKey, entryValue) -> {
                    if (entryKey != null) {
                        result.put(entryKey.toString(), entryValue);
                    }
                });
                if (!result.isEmpty()) {
                    return result;
                }
            }
            if (value instanceof String text && !text.isBlank()) {
                Map<String, Object> parsed = parseSchema(text);
                if (!parsed.isEmpty()) {
                    return parsed;
                }
            }
        }
        return Map.of();
    }

    private Map<String, Object> parseSchema(String raw) {
        try {
            return objectMapper.readValue(raw, MAP_TYPE);
        } catch (Exception ignored) {
            return Map.of();
        }
    }

    private boolean isEmpty(Map<String, Object> value) {
        return value == null || value.isEmpty();
    }

    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (hasText(value)) {
                return value.trim();
            }
        }
        return null;
    }

    public record SchemaResolution(
            boolean enabled,
            boolean schemaResolved,
            String schemaName,
            UUID artifactId,
            Map<String, Object> schema,
            String warning
    ) {
        static SchemaResolution disabled() {
            return new SchemaResolution(false, false, null, null, Map.of(), null);
        }
    }
}
