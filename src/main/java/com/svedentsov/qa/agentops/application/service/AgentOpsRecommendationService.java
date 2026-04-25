package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.RecommendationRequest;
import com.svedentsov.qa.agentops.api.dto.request.RecommendationStatusUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.response.RecommendationResponse;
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

    public Flux<RecommendationResponse> getRecommendations(UUID projectId, String agentName, String status, int limit) {
        return recommendationRepository.findRecommendations(projectId, agentName, status, Math.max(limit, 1))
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
}
