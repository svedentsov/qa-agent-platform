package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.AgentOpsAuditEventResponse;
import com.svedentsov.qa.agentops.domain.audit.entity.AgentOpsAuditEvent;
import com.svedentsov.qa.agentops.domain.audit.repository.AgentOpsAuditEventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AgentOpsAuditService {

    private final AgentOpsAuditEventRepository auditEventRepository;
    private final AgentOpsJsonService jsonService;

    public Mono<Void> record(
            UUID projectId,
            String entityType,
            UUID entityId,
            String action,
            String actor,
            Map<String, Object> details
    ) {
        AgentOpsAuditEvent event = AgentOpsAuditEvent.builder()
                .projectId(projectId)
                .entityType(entityType)
                .entityId(entityId)
                .action(action)
                .actor(defaultUser(actor))
                .details(jsonService.toJson(details == null ? Map.of() : details))
                .build();
        return auditEventRepository.save(event).then();
    }

    public Flux<AgentOpsAuditEventResponse> getAuditEvents(String entityType, UUID entityId, int limit) {
        return auditEventRepository.findAuditEvents(entityType, entityId, Math.max(limit, 1))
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

    private String defaultUser(String user) {
        return user == null || user.isBlank() ? "system" : user.trim();
    }
}
