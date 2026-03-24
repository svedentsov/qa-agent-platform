package com.svedentsov.rag.tms.agent.api.controller;

import com.svedentsov.rag.agent.AgentResult;
import com.svedentsov.rag.tms.agent.api.dto.requests.AgentRequests;
import com.svedentsov.rag.tms.agent.application.service.AgentContextBuilder;
import com.svedentsov.rag.tms.agent.application.service.AgentExecutionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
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
@Tag(name = "Quality Gate", description = "API для оценки готовности к релизу")
public class QualityGateController extends AbstractAgentController {

    private static final String AGENT_NAME = "quality-gate";

    public QualityGateController(AgentExecutionService agentExecutionService, AgentContextBuilder contextBuilder) {
        super(agentExecutionService, contextBuilder);
    }

    @PostMapping("/quality-gate/execute")
    @Operation(summary = "Оценка готовности к релизу")
    public Mono<ResponseEntity<AgentResult>> executeQualityGate(
            @RequestBody AgentRequests.QualityGateRequest request) {

        log.info("Executing quality-gate for projectId: {}", request.projectId());

        return executeWithContext(AGENT_NAME,
                contextBuilder.forQualityGate(
                        request.projectId(),
                        request.releaseVersion(),
                        request.qualityCriteria()
                ));
    }
}