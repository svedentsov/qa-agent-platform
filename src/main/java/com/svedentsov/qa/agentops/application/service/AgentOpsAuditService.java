package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.AgentOpsAuditEventResponse;
import com.svedentsov.qa.agentops.domain.audit.entity.AgentOpsAuditEvent;
import com.svedentsov.qa.agentops.domain.audit.repository.AgentOpsAuditEventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AgentOpsAuditService {

    private final AgentOpsAuditEventRepository auditEventRepository;
    private final AgentOpsJsonService jsonService;
    private final AgentOpsActorResolver actorResolver;
    private AgentOpsCanonicalAuditProducer canonicalAuditProducer = AgentOpsCanonicalAuditProducer.noop();

    @Autowired(required = false)
    void configureCanonicalAuditProducer(AgentOpsCanonicalAuditProducer canonicalAuditProducer) {
        this.canonicalAuditProducer = canonicalAuditProducer == null
                ? AgentOpsCanonicalAuditProducer.noop()
                : canonicalAuditProducer;
    }

    @Transactional
    public Mono<Void> record(
            UUID projectId,
            String entityType,
            UUID entityId,
            String action,
            String actor,
            Map<String, Object> details
    ) {
        return actorResolver.resolve(actor)
                .flatMap(resolvedActor -> {
                    AgentOpsAuditEvent event = AgentOpsAuditEvent.builder()
                            .projectId(projectId)
                            .entityType(entityType)
                            .entityId(entityId)
                            .action(action)
                            .actor(resolvedActor)
                            .details(jsonService.toJson(details == null ? Map.of() : details))
                            .build();
                    return auditEventRepository.save(event)
                            .flatMap(saved -> canonicalAuditProducer.emit(saved).thenReturn(saved))
                            .then();
                });
    }

    public Flux<AgentOpsAuditEventResponse> getAuditEvents(String entityType, UUID entityId, int limit) {
        return auditEventRepository.findAuditEvents(entityType, entityId, Math.max(limit, 1))
                .map(this::mapEvent);
    }

    public Flux<AgentOpsAuditEventResponse> getEvidenceLinkReviewEvents(UUID runId, int limit) {
        return auditEventRepository.findEvidenceLinkReviewEvents(runId, Math.max(limit, 1))
                .map(this::mapEvent);
    }

    public Flux<AgentOpsAuditEventResponse> getRecentProjectEvents(
            UUID projectId,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            int limit
    ) {
        return auditEventRepository.findRecentProjectEvents(projectId, periodStart, periodEnd, Math.max(limit, 1))
                .map(this::mapEvent);
    }

    private AgentOpsAuditEventResponse mapEvent(AgentOpsAuditEvent event) {
        return AgentOpsAuditEventResponse.builder()
                .id(event.getId())
                .projectId(event.getProjectId())
                .entityType(event.getEntityType())
                .entityId(event.getEntityId())
                .action(event.getAction())
                .actor(event.getActor())
                .details(jsonService.toMap(event.getDetails()))
                .createdAt(event.getCreatedAt())
                .build();
    }

}
