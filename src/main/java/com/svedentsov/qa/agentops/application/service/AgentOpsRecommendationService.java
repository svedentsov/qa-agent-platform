package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.RecommendationRequest;
import com.svedentsov.qa.agentops.api.dto.request.RecommendationStatusUpdateRequest;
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
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AgentOpsRecommendationService {

    private final AgentOpsRecommendationRepository recommendationRepository;
    private final AgentOpsJsonService jsonService;
    private final AgentOpsAuditService auditService;
    private final AgentOpsActorResolver actorResolver;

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

    public Mono<RecommendationResponse> createRecommendation(RecommendationRequest request) {
        if (request.title() == null || request.title().isBlank()) {
            return Mono.error(new IllegalArgumentException("Recommendation title is required"));
        }
        if (request.description() == null || request.description().isBlank()) {
            return Mono.error(new IllegalArgumentException("Recommendation description is required"));
        }

        return actorResolver.resolve(null)
                .flatMap(actor -> {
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
                            .actualImpact(jsonService.toJson(request.actualImpact() == null ? Map.of() : request.actualImpact()))
                            .status(normalizeStatus(defaultValue(request.status(), "open")))
                            .assignedTo(blankToNull(request.assignedTo()))
                            .dueAt(request.dueAt())
                            .lastComment(blankToNull(request.lastComment()))
                            .lastStatusChangedAt(OffsetDateTime.now(ZoneOffset.UTC))
                            .build();

                    return recommendationRepository.save(recommendation)
                            .flatMap(saved -> auditService.record(
                                            saved.getProjectId(),
                                            "recommendation",
                                            saved.getId(),
                                            "create",
                                            actor,
                                            Map.of("status", saved.getStatus(), "priority", saved.getPriority())
                                    )
                                    .thenReturn(saved));
                })
                .map(this::mapRecommendation);
    }

    public Mono<RecommendationResponse> updateStatus(UUID recommendationId, RecommendationStatusUpdateRequest request) {
        if (request.status() == null || request.status().isBlank()) {
            return Mono.error(new IllegalArgumentException("status is required"));
        }
        String status = normalizeStatus(request.status());
        return actorResolver.resolve(request.updatedBy())
                .flatMap(actor -> recommendationRepository.findById(recommendationId)
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Recommendation not found: " + recommendationId)))
                        .flatMap(recommendation -> {
                            OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
                            recommendation.setStatus(status);
                            if (request.assignedTo() != null) {
                                recommendation.setAssignedTo(blankToNull(request.assignedTo()));
                            }
                            if (request.dueAt() != null) {
                                recommendation.setDueAt(request.dueAt());
                            }
                            if (request.comment() != null) {
                                recommendation.setLastComment(blankToNull(request.comment()));
                            }
                            if (request.actualImpact() != null) {
                                recommendation.setActualImpact(jsonService.toJson(request.actualImpact()));
                            }
                            recommendation.setLastStatusChangedAt(now);
                            if (isClosed(status)) {
                                recommendation.setClosedAt(now);
                                recommendation.setCompletedAt(now);
                            } else {
                                recommendation.setClosedAt(null);
                                recommendation.setCompletedAt(null);
                            }
                            return recommendationRepository.save(recommendation)
                                    .flatMap(saved -> auditService.record(
                                                    saved.getProjectId(),
                                                    "recommendation",
                                                    saved.getId(),
                                                    "status_change",
                                                    actor,
                                                    Map.of(
                                                            "status", status,
                                                            "comment", request.comment() == null ? "" : request.comment()
                                                    )
                                            )
                                            .thenReturn(saved));
                        }))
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
                .dueAt(recommendation.getDueAt())
                .lastComment(recommendation.getLastComment())
                .lastStatusChangedAt(recommendation.getLastStatusChangedAt())
                .completedAt(recommendation.getCompletedAt())
                .actualImpact(jsonService.toMap(recommendation.getActualImpact()))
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
                .expectedImpact(impact)
                .status(recommendation.getStatus())
                .assignedTo(recommendation.getAssignedTo())
                .dueAt(recommendation.getDueAt())
                .lastComment(recommendation.getLastComment())
                .lastStatusChangedAt(recommendation.getLastStatusChangedAt())
                .completedAt(recommendation.getCompletedAt())
                .closedAt(recommendation.getClosedAt())
                .actualImpact(jsonService.toMap(recommendation.getActualImpact()))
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
