package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.RecommendationRequest;
import com.svedentsov.qa.agentops.api.dto.request.RecommendationStatusUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.response.AgentMetricsDashboardResponse;
import com.svedentsov.qa.agentops.api.dto.response.RecommendationResponse;
import com.svedentsov.qa.agentops.api.dto.response.MetricRiskDashboardResponse;
import com.svedentsov.qa.agentops.domain.recommendation.entity.AgentOpsRecommendation;
import com.svedentsov.qa.agentops.domain.recommendation.repository.AgentOpsRecommendationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AgentOpsRecommendationService {

    private final AgentOpsRecommendationRepository recommendationRepository;
    private final AgentOpsJsonService jsonService;
    private final AgentOpsAuditService auditService;

    public Flux<RecommendationResponse> getRecommendations(UUID projectId, String agentName, String status, int limit) {
        return recommendationRepository.findRecommendations(projectId, agentName, status, Math.max(limit, 1))
                .map(this::mapRecommendation);
    }

    public Flux<MetricRiskDashboardResponse.RecommendedActionDto> getMetricActions(
            UUID projectId,
            UUID metricId,
            UUID scorecardId,
            String status,
            int limit
    ) {
        return recommendationRepository.findByMetricContext(projectId, metricId, scorecardId, status, Math.max(limit, 1))
                .map(this::mapMetricAction);
    }

    public Mono<List<RecommendationResponse>> ensureAutoRecommendations(
            UUID projectId,
            List<AgentMetricsDashboardResponse.RecommendedActionDto> actions
    ) {
        return Flux.fromIterable(actions == null ? List.of() : actions)
                .filter(action -> action.code() != null && action.code().startsWith("auto_"))
                .filter(action -> action.title() != null && !action.title().isBlank())
                .filter(action -> action.description() != null && !action.description().isBlank())
                .concatMap(action -> ensureAutoRecommendation(projectId, action))
                .collectList();
    }

    private Mono<RecommendationResponse> ensureAutoRecommendation(
            UUID projectId,
            AgentMetricsDashboardResponse.RecommendedActionDto action
    ) {
        return recommendationRepository.findOpenByProjectAgentAndTitle(projectId, blankToNull(action.agentName()), action.title())
                .switchIfEmpty(Mono.defer(() -> {
                    AgentOpsRecommendation recommendation = AgentOpsRecommendation.builder()
                            .projectId(projectId)
                            .agentName(blankToNull(action.agentName()))
                            .priority(defaultValue(action.priority(), "medium"))
                            .title(action.title().trim())
                            .description(action.description().trim())
                            .expectedImpact(jsonService.toJson(Map.of(
                                    "metricCode", defaultValue(action.metricCode(), ""),
                                    "agentLevel", defaultValue(action.agentLevel(), ""),
                                    "sourceRiskTitle", defaultValue(action.sourceRiskTitle(), ""),
                                    "source", "agent_metrics_dashboard",
                                    "autoCode", defaultValue(action.code(), "")
                            )))
                            .status("open")
                            .build();
                    return recommendationRepository.save(recommendation)
                            .flatMap(saved -> auditService.record(
                                            saved.getProjectId(),
                                            "recommendation",
                                            saved.getId(),
                                            "auto_create",
                                            "system",
                                            Map.of("status", saved.getStatus(), "priority", saved.getPriority())
                                    )
                                    .thenReturn(saved));
                }))
                .map(this::mapRecommendation);
    }

    public Mono<RecommendationResponse> createRecommendation(RecommendationRequest request) {
        if (request.title() == null || request.title().isBlank()) {
            return Mono.error(new IllegalArgumentException("Recommendation title is required"));
        }
        if (request.description() == null || request.description().isBlank()) {
            return Mono.error(new IllegalArgumentException("Recommendation description is required"));
        }

        AgentOpsRecommendation recommendation = AgentOpsRecommendation.builder()
                .projectId(request.projectId())
                .agentName(request.agentName())
                .sourceId(request.sourceId())
                .metricId(request.metricId())
                .scorecardId(request.scorecardId())
                .priority(defaultValue(request.priority(), "medium"))
                .title(request.title().trim())
                .description(request.description().trim())
                .expectedImpact(jsonService.toJson(request.expectedImpact() == null ? Map.of() : request.expectedImpact()))
                .status(defaultValue(request.status(), "open"))
                .build();

        return recommendationRepository.save(recommendation)
                .flatMap(saved -> auditService.record(
                                saved.getProjectId(),
                                "recommendation",
                                saved.getId(),
                                "create",
                                "system",
                                Map.of("status", saved.getStatus(), "priority", saved.getPriority())
                        )
                        .thenReturn(saved))
                .map(this::mapRecommendation);
    }

    public Mono<RecommendationResponse> updateStatus(UUID recommendationId, RecommendationStatusUpdateRequest request) {
        if (request.status() == null || request.status().isBlank()) {
            return Mono.error(new IllegalArgumentException("status is required"));
        }
        String status = normalizeStatus(request.status());
        return recommendationRepository.findById(recommendationId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Recommendation not found: " + recommendationId)))
                .flatMap(recommendation -> {
                    recommendation.setStatus(status);
                    recommendation.setAssignedTo(blankToNull(request.assignedTo()));
                    if (isClosed(status)) {
                        recommendation.setClosedAt(OffsetDateTime.now(ZoneOffset.UTC));
                    } else {
                        recommendation.setClosedAt(null);
                    }
                    return recommendationRepository.save(recommendation)
                            .flatMap(saved -> auditService.record(
                                            saved.getProjectId(),
                                            "recommendation",
                                            saved.getId(),
                                            "status_change",
                                            request.updatedBy(),
                                            Map.of(
                                                    "status", status,
                                                    "comment", request.comment() == null ? "" : request.comment()
                                            )
                                    )
                                    .thenReturn(saved));
                })
                .map(this::mapRecommendation);
    }

    private RecommendationResponse mapRecommendation(AgentOpsRecommendation recommendation) {
        return RecommendationResponse.builder()
                .id(recommendation.getId())
                .projectId(recommendation.getProjectId())
                .agentName(recommendation.getAgentName())
                .sourceId(recommendation.getSourceId())
                .metricId(recommendation.getMetricId())
                .scorecardId(recommendation.getScorecardId())
                .priority(recommendation.getPriority())
                .title(recommendation.getTitle())
                .description(recommendation.getDescription())
                .expectedImpact(jsonService.toMap(recommendation.getExpectedImpact()))
                .status(recommendation.getStatus())
                .assignedTo(recommendation.getAssignedTo())
                .closedAt(recommendation.getClosedAt())
                .createdAt(recommendation.getCreatedAt())
                .updatedAt(recommendation.getUpdatedAt())
                .build();
    }

    private MetricRiskDashboardResponse.RecommendedActionDto mapMetricAction(AgentOpsRecommendation recommendation) {
        Map<String, Object> impact = jsonService.toMap(recommendation.getExpectedImpact());
        return MetricRiskDashboardResponse.RecommendedActionDto.builder()
                .code(recommendation.getId() == null ? null : recommendation.getId().toString())
                .title(recommendation.getTitle())
                .description(recommendation.getDescription())
                .priority(recommendation.getPriority())
                .metricCode(stringValue(impact.get("metricCode")))
                .segmentType(stringValue(impact.get("segmentType")))
                .segmentName(stringValue(impact.get("segmentName")))
                .sourceAnomalyCode(stringValue(impact.get("sourceAnomalyCode")))
                .build();
    }

    private String defaultValue(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private String normalizeStatus(String status) {
        String normalized = status.trim().toLowerCase();
        return switch (normalized) {
            case "open", "in_progress", "done", "dismissed" -> normalized;
            default -> throw new IllegalArgumentException("Unsupported recommendation status: " + status);
        };
    }

    private boolean isClosed(String status) {
        return "done".equals(status) || "dismissed".equals(status);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String stringValue(Object value) {
        return value == null || value.toString().isBlank() ? null : value.toString();
    }
}
