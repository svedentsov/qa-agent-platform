package com.svedentsov.rag.tms.api.controller;

import com.svedentsov.rag.agent.AgentContext;
import com.svedentsov.rag.agent.AgentResult;
import com.svedentsov.rag.tms.agent.api.controller.AbstractAgentController;
import com.svedentsov.rag.tms.agent.api.dto.AgentExecutionRequest;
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

import java.util.List;
import java.util.UUID;

/**
 * API для интеграций и массовых операций.
 */
@Slf4j
@RestController("tmsIntegrationController")
@RequestMapping("/api/v1/tms/agents")
@Tag(name = "Integration & Bulk Operations", description = "API для интеграций и массовых операций")
public class IntegrationController extends AbstractAgentController {

    private static final String INTEGRATION_AGENT = "integration";
    private static final String BULK_OPERATIONS_AGENT = "bulk-operations";

    public IntegrationController(AgentExecutionService agentExecutionService, AgentContextBuilder contextBuilder) {
        super(agentExecutionService, contextBuilder);
    }

    // ==================== Integration ====================

    @PostMapping("/integration/execute")
    @Operation(summary = "Интеграция с внешними системами")
    public Mono<ResponseEntity<AgentResult>> executeIntegration(
            @RequestBody AgentExecutionRequest request) {

        log.info("Executing integration for testCaseId: {}, projectId: {}",
                request.testCaseId(), request.projectId());

        AgentContext context = contextBuilder.create(
                AgentContextBuilder.Params.create()
                        .testCaseId(request.testCaseId())
                        .projectId(request.projectId())
                        .inputAll(request.input())
        );

        return executeWithContext(INTEGRATION_AGENT, context);
    }

    // ==================== Bulk Operations ====================

    @PostMapping("/bulk-operations/execute")
    @Operation(summary = "Массовые операции над тест-кейсами")
    public Mono<ResponseEntity<AgentResult>> executeBulkOperations(
            @RequestBody AgentExecutionRequest request) {

        log.info("Executing bulk operations for projectId: {}", request.projectId());

        AgentContext context = contextBuilder.create(
                AgentContextBuilder.Params.create()
                        .testCaseId(request.testCaseId())
                        .projectId(request.projectId())
                        .inputAll(request.input())
        );

        return executeWithContext(BULK_OPERATIONS_AGENT, context);
    }

    @PostMapping("/bulk-operations/validate-transitions")
    @Operation(summary = "Валидация переходов статусов")
    public Mono<ResponseEntity<AgentResult>> validateTransitions(
            @RequestBody List<UUID> testCaseIds) {

        log.info("Validating transitions for {} test cases", testCaseIds.size());

        AgentContext context = contextBuilder.forBulkOperation(testCaseIds, "VALIDATE_TRANSITIONS");

        return executeWithContext(BULK_OPERATIONS_AGENT, context);
    }
}