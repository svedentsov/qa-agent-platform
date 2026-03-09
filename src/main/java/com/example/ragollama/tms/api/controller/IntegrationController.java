package com.example.ragollama.tms.api.controller;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.tms.api.dto.agent.AgentExecutionRequest;
import com.example.ragollama.tms.application.service.agents.TmsBulkOperationsAgent;
import com.example.ragollama.tms.application.service.agents.TmsIntegrationAgent;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

/**
 * API для интеграций и массовых операций.
 */
@Slf4j
@RestController("tmsIntegrationController")
@RequestMapping("/api/v1/tms/agents")
@RequiredArgsConstructor
@Tag(name = "Integration & Bulk Operations", description = "API для интеграций и массовых операций")
public class IntegrationController {

    private final TmsIntegrationAgent integrationAgent;
    private final TmsBulkOperationsAgent bulkOperationsAgent;

    // ==================== Integration ====================

    @PostMapping("/integration/execute")
    @Operation(summary = "Интеграция с Jira/Confluence")
    public Mono<ResponseEntity<AgentResult>> executeIntegration(
            @RequestBody AgentExecutionRequest request) {

        log.info("Executing integration for testCaseId: {}, projectId: {}",
                request.testCaseId(), request.projectId());

        AgentContext context = buildContext(request);

        return integrationAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/integration/sync-jira")
    @Operation(summary = "Синхронизация с Jira")
    public Mono<ResponseEntity<AgentResult>> syncJira(
            @Parameter(description = "ID проекта") @RequestParam UUID projectId) {

        log.info("Syncing with Jira for project: {}", projectId);

        AgentContext context = AgentContext.builder()
                .input("projectId", projectId)
                .input("integrationType", "JIRA")
                .build();

        return integrationAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Bulk Operations ====================

    @PostMapping("/bulk-operations/execute")
    @Operation(summary = "Массовые операции над тест-кейсами")
    public Mono<ResponseEntity<AgentResult>> executeBulkOperations(
            @RequestBody AgentExecutionRequest request) {

        log.info("Executing bulk operations for projectId: {}", request.projectId());

        AgentContext context = buildContext(request);

        return bulkOperationsAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/bulk-operations/validate-transitions")
    @Operation(summary = "Валидация переходов статусов")
    public Mono<ResponseEntity<AgentResult>> validateTransitions(
            @RequestBody List<UUID> testCaseIds) {

        log.info("Validating transitions for {} test cases", testCaseIds.size());

        AgentContext context = AgentContext.builder()
                .input("testCaseIds", testCaseIds)
                .input("operationType", "VALIDATE_TRANSITIONS")
                .build();

        return bulkOperationsAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Helper Methods ====================

    private AgentContext buildContext(AgentExecutionRequest request) {
        AgentContext.Builder builder = AgentContext.builder()
                .input("testCaseId", request.testCaseId())
                .input("projectId", request.projectId());

        if (request.input() != null) {
            request.input().forEach(builder::input);
        }

        return builder.build();
    }
}