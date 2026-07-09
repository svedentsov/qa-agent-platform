package com.svedentsov.qa.orchestration.runtime.postrun;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Описывает вложенный компонент Post Run Review Audit Service, используемый в контуре post-run анализа agent runtime.
 */
@Service
public class PostRunReviewAuditService {

    private static final String EMPTY_JSON = "{}";
    private static final PostRunReviewAuditService NOOP = new PostRunReviewAuditService(null, null, Clock.systemUTC());

    private final R2dbcEntityTemplate entityTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public static PostRunReviewAuditService noop() {
        return NOOP;
    }

    @Autowired
    public PostRunReviewAuditService(R2dbcEntityTemplate entityTemplate, ObjectMapper objectMapper) {
        this(entityTemplate, objectMapper, Clock.systemUTC());
    }

    PostRunReviewAuditService(R2dbcEntityTemplate entityTemplate, ObjectMapper objectMapper, Clock clock) {
        this.entityTemplate = entityTemplate;
        this.objectMapper = objectMapper == null ? new ObjectMapper().findAndRegisterModules() : objectMapper;
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    public Mono<Void> record(
            PostRunReviewRecord review,
            String eventType,
            String actor,
            String reason,
            Map<String, Object> details
    ) {
        if (entityTemplate == null || review == null || review.getId() == null || eventType == null || eventType.isBlank()) {
            return Mono.empty();
        }
        PostRunReviewAuditEvent event = new PostRunReviewAuditEvent();
        event.setId(UUID.randomUUID());
        event.setReviewId(review.getId());
        event.setEventType(eventType.trim());
        event.setActor(trimToNull(actor));
        event.setReason(trimToNull(reason));
        event.setDetailsJson(detailsJson(details));
        event.setCreatedAt(Instant.now(clock));
        return entityTemplate.insert(PostRunReviewAuditEvent.class).using(event).then();
    }

    private String detailsJson(Map<String, Object> details) {
        if (details == null || details.isEmpty()) {
            return EMPTY_JSON;
        }
        try {
            return objectMapper.writeValueAsString(AgentRuntimeRedactor.redactMap(new LinkedHashMap<>(details)));
        } catch (JsonProcessingException ignored) {
            return EMPTY_JSON;
        }
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
