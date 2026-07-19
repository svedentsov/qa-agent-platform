package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.AgentMetricsEvaluationRunRequest;
import com.svedentsov.qa.agentops.api.dto.request.SupportQualityRunRequest;
import com.svedentsov.qa.agentops.api.dto.response.AgentMetricsDashboardResponse;
import com.svedentsov.qa.agentops.api.dto.response.AgentMetricsEvaluationRunResponse;
import com.svedentsov.qa.agentops.api.dto.response.SupportQualityRunStartResponse;
import com.svedentsov.qa.agentops.domain.supportquality.repository.AgentOpsEvaluationRunRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;

@Service
@RequiredArgsConstructor
public class AgentMetricsEvaluationRunService {

    private static final int DEFAULT_LIMIT = 50;

    private final AgentMetricsDashboardService dashboardService;
    private final SupportQualityService supportQualityService;
    private final AgentOpsEvaluationRunRepository evaluationRunRepository;
    private final AgentOpsActorResolver actorResolver;

    public Mono<AgentMetricsEvaluationRunResponse> startFromDashboard(AgentMetricsEvaluationRunRequest request) {
        if (request == null) {
            return Mono.error(new IllegalArgumentException("agent metrics evaluation run request is required"));
        }
        if (request.packageCode() == null || request.packageCode().isBlank()) {
            return Mono.error(new IllegalArgumentException("packageCode is required"));
        }
        int limit = request.limit() <= 0 ? DEFAULT_LIMIT : request.limit();
        return actorResolver.resolve(request.createdBy())
                .flatMap(actor -> dashboardService.getDashboard(
                        request.projectId(),
                        request.modelVersionId(),
                        request.start(),
                        request.end(),
                        null,
                        null,
                        request.agentLevel(),
                        request.verdict(),
                        request.agentName(),
                        request.sortBy(),
                        request.sortDirection(),
                        0,
                        limit
                )
                .flatMap(response -> startRuns(request, response.agents(), actor)));
    }

    private Mono<AgentMetricsEvaluationRunResponse> startRuns(
            AgentMetricsEvaluationRunRequest request,
            List<AgentMetricsDashboardResponse.AgentMetricsRowDto> agents,
            String actor
    ) {
        return Flux.fromIterable(agents == null ? List.of() : agents)
                .concatMap(agent -> startRun(request, agent, actor))
                .collectList()
                .map(items -> AgentMetricsEvaluationRunResponse.builder()
                        .requestedAgents(items.size())
                        .createdRuns((int) items.stream().filter(item -> "created".equals(item.status())).count())
                        .skippedAgents((int) items.stream().filter(item -> "skipped".equals(item.status())).count())
                        .failedAgents((int) items.stream().filter(item -> "failed".equals(item.status())).count())
                        .items(items)
                        .build());
    }

    private Mono<AgentMetricsEvaluationRunResponse.RunItemDto> startRun(
            AgentMetricsEvaluationRunRequest request,
            AgentMetricsDashboardResponse.AgentMetricsRowDto agent,
            String actor
    ) {
        if (agent.agentName() == null || agent.agentName().isBlank()) {
            return Mono.just(item(agent, "skipped", "agentName is missing", null));
        }
        String modelName = firstNonBlank(request.modelName(), agent.modelName());
        if (modelName == null) {
            return Mono.just(item(agent, "skipped", "modelName is missing; provide modelName or collect runs with model metadata", null));
        }
        return evaluationRunRepository.findRunning(
                        request.projectId(),
                        request.modelVersionId(),
                        blankToNull(request.environment()),
                        agent.agentName()
                )
                .map(existing -> item(agent, "skipped", "evaluation run already running", null))
                .switchIfEmpty(Mono.defer(() -> supportQualityService.startRun(SupportQualityRunRequest.builder()
                                .projectId(request.projectId())
                                .packageCode(request.packageCode())
                                .modelVersionId(request.modelVersionId())
                                .environment(request.environment())
                                .agentName(agent.agentName())
                                .agentLevel(agent.agentLevel())
                                .language(request.language())
                                .modelName(modelName)
                                .temperature(request.temperature())
                                .periodStart(request.start())
                                .periodEnd(request.end())
                                .createdBy(actor)
                                .build())
                        .map(response -> item(agent, "created", "evaluation run created", response))
                        .onErrorResume(error -> Mono.just(item(agent, "failed", error.getMessage(), null)))));
    }

    private AgentMetricsEvaluationRunResponse.RunItemDto item(
            AgentMetricsDashboardResponse.AgentMetricsRowDto agent,
            String status,
            String reason,
            SupportQualityRunStartResponse response
    ) {
        return AgentMetricsEvaluationRunResponse.RunItemDto.builder()
                .agentName(agent.agentName())
                .agentLevel(agent.agentLevel())
                .status(status)
                .reason(reason)
                .runId(response == null || response.runId() == null ? null : response.runId().toString())
                .scorecardId(response == null || response.scorecardId() == null ? null : response.scorecardId().toString())
                .build();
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

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
