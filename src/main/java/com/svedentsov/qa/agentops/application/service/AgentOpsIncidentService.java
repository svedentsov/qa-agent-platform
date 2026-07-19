package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.AgentOpsAlertActionRequest;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsEvaluationAlertsDashboardResponse;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentAlert;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentOpsAlertEventAction;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentOpsIncident;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentAlertRepository;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsAlertEventActionRepository;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsIncidentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AgentOpsIncidentService {

    private static final DateTimeFormatter INCIDENT_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final String ACTION_TYPE = "create_incident";

    private final AgentAlertRepository alertRepository;
    private final AgentOpsIncidentRepository incidentRepository;
    private final AgentOpsAlertEventActionRepository actionRepository;
    private final AgentOpsJsonService jsonService;
    private final AgentOpsActorResolver actorResolver;

    public Mono<AgentOpsEvaluationAlertsDashboardResponse.IncidentDto> createFromAlert(
            UUID alertId,
            AgentOpsAlertActionRequest request
    ) {
        AgentOpsAlertActionRequest safeRequest = request == null ? AgentOpsAlertActionRequest.builder().build() : request;
        return actorResolver.resolve(safeRequest.actor())
                .flatMap(actor -> alertRepository.findById(alertId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Alert не найден: " + alertId)))
                .flatMap(alert -> incidentRepository.findByAlertId(alertId)
                        .flatMap(existing -> recordAction(alert, existing, withActor(safeRequest, actor)).thenReturn(existing))
                        .switchIfEmpty(Mono.defer(() -> createIncident(alert, withActor(safeRequest, actor))))))
                .map(this::toDto);
    }

    private AgentOpsAlertActionRequest withActor(AgentOpsAlertActionRequest request, String actor) {
        return AgentOpsAlertActionRequest.builder()
                .projectId(request.projectId())
                .actor(actor)
                .comment(request.comment())
                .assignee(request.assignee())
                .snoozeUntil(request.snoozeUntil())
                .build();
    }

    private Mono<AgentOpsIncident> createIncident(AgentAlert alert, AgentOpsAlertActionRequest request) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        OffsetDateTime openedAt = alert.getTriggeredAt() == null ? now : alert.getTriggeredAt();
        String prefix = "INC-" + openedAt.format(INCIDENT_DATE) + "-";
        return incidentRepository.maxSequenceForPrefix(prefix)
                .defaultIfEmpty(0)
                .map(sequence -> incident(alert, request, now, openedAt, prefix + String.format(Locale.ROOT, "%04d", sequence + 1)))
                .flatMap(incident -> incidentRepository.save(incident)
                        .flatMap(saved -> recordAction(alert, saved, request).thenReturn(saved)));
    }

    private AgentOpsIncident incident(
            AgentAlert alert,
            AgentOpsAlertActionRequest request,
            OffsetDateTime now,
            OffsetDateTime openedAt,
            String incidentKey
    ) {
        return AgentOpsIncident.builder()
                .id(UUID.randomUUID())
                .incidentKey(incidentKey)
                .alertId(alert.getId())
                .projectId(alert.getProjectId())
                .modelVersionId(alert.getModelVersionId())
                .severity(normalize(firstNonBlank(alert.getSeverity(), "critical")))
                .status(alert.getResolvedAt() == null ? "open" : "resolved")
                .title(firstNonBlank(alert.getTitle(), alert.getMetricName(), alert.getSourceCode(), "Инцидент AgentOps"))
                .summary(firstNonBlank(request.comment(), alert.getMessage(), alert.getTitle()))
                .ownerTeam(alert.getOwnerTeam())
                .assignedTo(firstNonBlank(request.assignee(), alert.getAssignedTo(), alert.getRoutingTarget()))
                .details(jsonService.toJson(details(alert, request)))
                .openedAt(openedAt)
                .acknowledgedAt(alert.getAcknowledgedAt())
                .resolvedAt(alert.getResolvedAt())
                .createdAt(now)
                .updatedAt(now)
                .build();
    }

    private Mono<AgentOpsAlertEventAction> recordAction(
            AgentAlert alert,
            AgentOpsIncident incident,
            AgentOpsAlertActionRequest request
    ) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("incidentId", incident.getId());
        details.put("incidentKey", incident.getIncidentKey());
        details.put("alertId", alert.getId());
        details.put("comment", request.comment());
        return actionRepository.save(AgentOpsAlertEventAction.builder()
                .alertId(alert.getId())
                .actionType(ACTION_TYPE)
                .actionStatus("completed")
                .actor(firstNonBlank(request.actor(), "agentops"))
                .comment(firstNonBlank(request.comment(), "Создан инцидент " + incident.getIncidentKey()))
                .details(jsonService.toJson(details))
                .createdAt(OffsetDateTime.now(ZoneOffset.UTC))
                .build());
    }

    private Map<String, Object> details(AgentAlert alert, AgentOpsAlertActionRequest request) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("source", "agent_alert");
        details.put("alertId", alert.getId());
        details.put("alertType", alert.getAlertType());
        details.put("sourceType", alert.getSourceType());
        details.put("sourceCode", alert.getSourceCode());
        details.put("scorecardId", alert.getScorecardId());
        details.put("runId", alert.getRunId());
        details.put("createdBy", request.actor());
        return details;
    }

    private AgentOpsEvaluationAlertsDashboardResponse.IncidentDto toDto(AgentOpsIncident incident) {
        return AgentOpsEvaluationAlertsDashboardResponse.IncidentDto.builder()
                .code(incident.getIncidentKey())
                .alertId(incident.getAlertId())
                .severity(incident.getSeverity())
                .status(incident.getStatus())
                .title(incident.getTitle())
                .summary(incident.getSummary())
                .agentName(incident.getAssignedTo())
                .ageSeconds(ageSeconds(incident.getOpenedAt()))
                .openedAt(incident.getOpenedAt())
                .build();
    }

    private long ageSeconds(OffsetDateTime point) {
        if (point == null) {
            return 0;
        }
        return Math.max(0, Duration.between(point, OffsetDateTime.now(ZoneOffset.UTC)).toSeconds());
    }

    private String normalize(String value) {
        return value == null ? null : value.trim().toLowerCase(Locale.ROOT);
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }
}
