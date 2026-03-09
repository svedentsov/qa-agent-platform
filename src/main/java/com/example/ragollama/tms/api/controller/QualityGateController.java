package com.example.ragollama.tms.api.controller;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.tms.api.dto.agent.requests.AgentRequests;
import com.example.ragollama.tms.application.service.AgentContextBuilder;
import com.example.ragollama.tms.application.service.agents.TmsQualityGateAgent;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

/**
 * API для оценки качества (Quality Gate).
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms/agents")
@RequiredArgsConstructor
@Tag(name = "Quality Gate", description = "API для оценки готовности к релизу")
public class QualityGateController {

    private final TmsQualityGateAgent qualityGateAgent;
    private final AgentContextBuilder contextBuilder;

    @PostMapping("/quality-gate/execute")
    @Operation(summary = "Оценка готовности к релизу")
    public Mono<ResponseEntity<AgentResult>> executeQualityGate(
            @RequestBody AgentRequests.QualityGateRequest request) {

        log.info("Executing quality-gate for projectId: {}", request.projectId());

        AgentContext context = contextBuilder.forQualityGate(
                request.projectId(),
                request.releaseVersion(),
                request.qualityCriteria()
        );

        return qualityGateAgent.execute(context)
                .map(ResponseEntity::ok);
    }
}