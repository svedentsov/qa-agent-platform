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
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class WhatIfScenarioService {

    private final AgentOpsWhatIfScenarioRepository scenarioRepository;
    private final WhatIfSimulationService simulationService;
    private final AgentOpsJsonService jsonService;

    public Mono<WhatIfScenarioResponse> save(UUID modelVersionId, WhatIfScenarioRequest request) {
        if (request == null || request.simulation() == null) {
            return Mono.error(new IllegalArgumentException("what-if scenario request and simulation payload are required"));
        }
        return simulationService.simulate(modelVersionId, request.simulation())
                .flatMap(response -> scenarioRepository.save(entity(modelVersionId, request, response)))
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
            WhatIfSimulationResponse response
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
                .createdBy(firstNonBlank(request.createdBy(), request.simulation().createdBy(), "system"))
                .createdAt(OffsetDateTime.now(ZoneOffset.UTC))
                .build();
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
        payload.put("failedHardGates", response.hardGateResults() == null
                ? 0
                : response.hardGateResults().stream().filter(gate -> !gate.passed()).count());
        payload.put("recommendationCount", response.recommendations() == null ? 0 : response.recommendations().size());
        return payload;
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
