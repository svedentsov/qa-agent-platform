package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.WhatIfScenarioRequest;
import com.svedentsov.qa.agentops.api.dto.response.WhatIfScenarioResponse;
import com.svedentsov.qa.agentops.api.dto.response.WhatIfSimulationResponse;
import com.svedentsov.qa.agentops.domain.whatif.entity.AgentOpsWhatIfScenario;
import com.svedentsov.qa.agentops.domain.whatif.repository.AgentOpsWhatIfScenarioRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class WhatIfScenarioService {

    private final AgentOpsWhatIfScenarioRepository scenarioRepository;
    private final WhatIfSimulationService simulationService;
    private final AgentOpsJsonService jsonService;
    private final AgentOpsAuditService auditService;
    private final AgentOpsActorResolver actorResolver;

    public Mono<WhatIfScenarioResponse> save(UUID modelVersionId, WhatIfScenarioRequest request) {
        if (request == null || request.simulation() == null) {
            return Mono.error(new IllegalArgumentException("what-if scenario request and simulation payload are required"));
        }
        return simulationService.simulate(modelVersionId, request.simulation())
                .flatMap(response -> actorResolver.resolve(firstNonBlank(request.createdBy(), request.simulation().createdBy(), null))
                        .flatMap(actor -> saveScenario(entity(modelVersionId, request, response, actor), response)))
                .map(this::map);
    }

    public Flux<WhatIfScenarioResponse> list(
            UUID modelVersionId,
            UUID projectId,
            String agentName,
            String createdBy,
            int limit
    ) {
        int safeLimit = Math.min(Math.max(limit, 1), 100);
        return scenarioRepository.search(modelVersionId, projectId, blankToNull(agentName), blankToNull(createdBy), safeLimit)
                .map(this::map);
    }

    public Mono<WhatIfScenarioResponse> get(UUID scenarioId) {
        return scenarioRepository.findById(scenarioId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("What-if scenario not found: " + scenarioId)))
                .map(this::map);
    }

    private AgentOpsWhatIfScenario entity(
            UUID modelVersionId,
            WhatIfScenarioRequest request,
            WhatIfSimulationResponse response,
            String actor
    ) {
        String name = firstNonBlank(request.name(), response.scenarioName(), "What-if scenario");
        return AgentOpsWhatIfScenario.builder()
                .modelVersionId(modelVersionId)
                .projectId(request.simulation().projectId())
                .agentName(request.simulation().agentName())
                .agentLevel(request.simulation().agentLevel())
                .sourceRunId(request.simulation().runId())
                .name(name)
                .requestPayload(jsonService.toJson(request.simulation()))
                .responseSummary(jsonService.toJson(summary(response)))
                .totalScore(response.totalScore())
                .verdict(response.verdict())
                .createdBy(actor)
                .createdAt(OffsetDateTime.now(ZoneOffset.UTC))
                .build();
    }

    private Mono<AgentOpsWhatIfScenario> saveScenario(AgentOpsWhatIfScenario scenario, WhatIfSimulationResponse response) {
        return scenarioRepository.findReusableScenario(
                        scenario.getModelVersionId(),
                        scenario.getProjectId(),
                        scenario.getAgentName(),
                        scenario.getName(),
                        scenario.getCreatedBy()
                )
                .map(existing -> mergeScenario(existing, scenario))
                .defaultIfEmpty(scenario)
                .flatMap(candidate -> {
                    boolean update = candidate.getId() != null;
                    return scenarioRepository.save(candidate)
                            .flatMap(saved -> auditService.record(
                                            saved.getProjectId(),
                                            "what_if_scenario",
                                            saved.getId(),
                                            update ? "update" : "create",
                                            saved.getCreatedBy(),
                                            auditDetails(saved, response)
                                    )
                                    .thenReturn(saved));
                });
    }

    private AgentOpsWhatIfScenario mergeScenario(AgentOpsWhatIfScenario existing, AgentOpsWhatIfScenario source) {
        existing.setAgentLevel(source.getAgentLevel());
        existing.setSourceRunId(source.getSourceRunId());
        existing.setRequestPayload(source.getRequestPayload());
        existing.setResponseSummary(source.getResponseSummary());
        existing.setTotalScore(source.getTotalScore());
        existing.setVerdict(source.getVerdict());
        return existing;
    }

    private Map<String, Object> auditDetails(AgentOpsWhatIfScenario scenario, WhatIfSimulationResponse response) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("name", scenario.getName());
        details.put("modelVersionId", scenario.getModelVersionId());
        details.put("sourceRunId", scenario.getSourceRunId());
        details.put("totalScore", scenario.getTotalScore());
        details.put("baselineTotalScore", response.baselineTotalScore());
        details.put("scoreDelta", response.scoreDelta());
        details.put("verdict", scenario.getVerdict());
        details.put("baselineStatus", response.baselineStatus());
        details.put("failedGateCodes", gateCodes(response, "blocking"));
        details.put("conditionalGateCodes", gateCodes(response, "conditional"));
        return details;
    }

    private Map<String, Object> summary(WhatIfSimulationResponse response) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("totalScore", response.totalScore());
        payload.put("baselineTotalScore", response.baselineTotalScore());
        payload.put("scoreDelta", response.scoreDelta());
        payload.put("verdict", response.verdict());
        payload.put("baselineVerdict", response.baselineVerdict());
        payload.put("baselineStatus", response.baselineStatus());
        payload.put("decisionSummary", response.decisionSummary());
        payload.put("failedGateCodes", gateCodes(response, "blocking"));
        payload.put("conditionalGateCodes", gateCodes(response, "conditional"));
        payload.put("failedHardGates", gateCodes(response, "blocking").size());
        payload.put("conditionalHardGates", gateCodes(response, "conditional").size());
        payload.put("topRecommendations", response.recommendations() == null
                ? java.util.List.of()
                : response.recommendations().stream().limit(3).toList());
        payload.put("recommendationCount", response.recommendations() == null ? 0 : response.recommendations().size());
        return payload;
    }

    private java.util.List<String> gateCodes(WhatIfSimulationResponse response, String mode) {
        return response.hardGateResults() == null
                ? java.util.List.of()
                : response.hardGateResults().stream()
                .filter(gate -> !gate.passed())
                .filter(gate -> mode.equalsIgnoreCase(gate.gateMode() == null ? "blocking" : gate.gateMode()))
                .filter(gate -> !"blocking".equalsIgnoreCase(mode) || !"fail".equalsIgnoreCase(gateAction(gate.hardGateAction(), gate.gateMode())))
                .map(gate -> firstNonBlank(gate.metricCode(), gate.groupCode()))
                .filter(code -> code != null && !code.isBlank())
                .toList();
    }

    private String gateAction(String action, String gateMode) {
        if (action != null && !action.isBlank()) {
            String normalized = action.trim().toLowerCase(Locale.ROOT);
            if ("review".equals(normalized) || "escalate".equals(normalized) || "fail".equals(normalized) || "block".equals(normalized)) {
                return normalized;
            }
        }
        String mode = gateMode == null ? "blocking" : gateMode.trim().toLowerCase(Locale.ROOT);
        if ("conditional".equals(mode)) {
            return "review";
        }
        if ("warning".equals(mode)) {
            return "escalate";
        }
        return "block";
    }

    private WhatIfScenarioResponse map(AgentOpsWhatIfScenario scenario) {
        return WhatIfScenarioResponse.builder()
                .id(scenario.getId())
                .modelVersionId(scenario.getModelVersionId())
                .projectId(scenario.getProjectId())
                .agentName(scenario.getAgentName())
                .agentLevel(scenario.getAgentLevel())
                .sourceRunId(scenario.getSourceRunId())
                .name(scenario.getName())
                .totalScore(scenario.getTotalScore())
                .verdict(scenario.getVerdict())
                .createdBy(scenario.getCreatedBy())
                .createdAt(scenario.getCreatedAt())
                .request(jsonService.toMap(scenario.getRequestPayload()))
                .responseSummary(jsonService.toMap(scenario.getResponseSummary()))
                .build();
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }
}
