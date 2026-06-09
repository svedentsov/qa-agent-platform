package com.svedentsov.qa.knowledge.decomposition.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionAuditLog;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionAuditLogDto;
import com.svedentsov.qa.knowledge.decomposition.repository.KnowledgeDecompositionAuditLogRepository;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class KnowledgeDecompositionAuditService {

    private final KnowledgeDecompositionAuditLogRepository auditLogRepository;
    private final SecurityContextAccessor securityContextAccessor;
    private final ObjectMapper objectMapper;

    public Mono<Void> recordRunAction(
            UUID runId,
            String actionType,
            String targetType,
            UUID targetId,
            String summary,
            Map<String, ?> payload) {

        return securityContextAccessor.getCurrentUsername()
                .defaultIfEmpty("system")
                .flatMap(actor -> auditLogRepository.save(KnowledgeDecompositionAuditLog.builder()
                        .runId(runId)
                        .actionType(actionType)
                        .actor(actor)
                        .targetType(targetType)
                        .targetId(targetId)
                        .summary(summary)
                        .payloadJson(Json.of(toJson(payload == null ? Collections.emptyMap() : payload)))
                        .build()))
                .then();
    }

    public Flux<KnowledgeDecompositionAuditLogDto> listRunAudit(UUID runId) {
        return auditLogRepository.findByRunIdOrderByCreatedAtAsc(runId)
                .map(log -> KnowledgeDecompositionAuditLogDto.from(log, mapFromJson(log.getPayloadJson())));
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Не удалось сериализовать запись аудита декомпозиции", e);
        }
    }

    private Map<String, Object> mapFromJson(Json json) {
        if (json == null || json.asString() == null || json.asString().isBlank()) {
            return Collections.emptyMap();
        }
        try {
            return objectMapper.readValue(json.asString(), new TypeReference<>() {
            });
        } catch (IOException e) {
            return Collections.emptyMap();
        }
    }
}
