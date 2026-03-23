package com.example.ragollama.tms.api.controller;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.tms.agent.api.controller.AbstractAgentController;
import com.example.ragollama.tms.agent.api.dto.AgentExecutionRequest;
import com.example.ragollama.tms.agent.api.dto.requests.AgentRequests;
import com.example.ragollama.tms.agent.application.service.AgentContextBuilder;
import com.example.ragollama.tms.agent.application.service.AgentExecutionService;
import com.example.ragollama.tms.agent.domain.model.AgentType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.util.List;

/**
 * API для генерации тест-кейсов.
 * Включает: генерация из требований, черновики, детализация, обогащение.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms/agents")
@Tag(name = "Test Case Generation", description = "API для генерации тест-кейсов")
public class GenerationController extends AbstractAgentController {

    public GenerationController(AgentExecutionService agentExecutionService, AgentContextBuilder contextBuilder) {
        super(agentExecutionService, contextBuilder);
    }

    // ==================== Test Case Generator ====================

    @PostMapping("/test-generator/execute")
    @Operation(summary = "Генерация тест-кейсов из требований")
    public Mono<ResponseEntity<AgentResult>> executeTestCaseGenerator(
            @RequestBody AgentRequests.TestCaseGeneratorRequest request) {

        log.info("Executing test-generator for projectId: {}", request.projectId());

        AgentContext context = contextBuilder.forTestGeneration(
                AgentContextBuilder.GenerationParams.builder()
                        .projectId(request.projectId())
                        .requirementsText(request.requirements())
                        .count(request.targetCount())
                        .testTypes(request.testType() != null ? List.of(request.testType()) : List.of("POSITIVE"))
                        .build()
        );

        return executeWithContext(AgentType.TEST_GENERATOR.getName(), context);
    }

    @PostMapping("/test-designer/execute")
    @Operation(summary = "Проектирование теста")
    public Mono<ResponseEntity<AgentResult>> executeTestDesigner(
            @RequestBody AgentRequests.TestDesignerRequest request) {

        log.info("Executing test-designer");

        AgentContext context = contextBuilder.forTestGeneration(
                AgentContextBuilder.GenerationParams.builder()
                        .requirements(request.requirements())
                        .feature(request.feature())
                        .userStory(request.userStory())
                        .count(1)
                        .build()
        );

        return executeWithContext(AgentType.TEST_GENERATOR.getName(), context);
    }

    // ==================== Test Draft ====================

    @PostMapping("/test-draft/execute")
    @Operation(summary = "Генерация черновика тест-кейса")
    public Mono<ResponseEntity<AgentResult>> executeTestDraft(
            @RequestBody AgentExecutionRequest request) {

        log.info("Executing test-draft for testCaseId: {}, projectId: {}",
                request.testCaseId(), request.projectId());

        AgentContext context = contextBuilder.create(
                AgentContextBuilder.Params.create()
                        .testCaseId(request.testCaseId())
                        .projectId(request.projectId())
                        .inputAll(request.input())
        );

        return executeWithContext(AgentType.TEST_DRAFT.getName(), context);
    }

    // ==================== Test Case Enrichment ====================

    @PostMapping("/test-cases/enrich")
    @Operation(summary = "Обогатить тест-кейсы детальными шагами",
            description = "AI анализирует title, description и прикреплённые файлы, генерирует детальные шаги")
    public Mono<ResponseEntity<AgentResult>> enrichTestCases(
            @RequestBody EnrichTestCasesRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        log.info("Enriching {} test cases for project {}", request.testCaseIds().size(), request.projectId());

        AgentContext context = contextBuilder.forEnrichment(
                request.testCaseIds(),
                request.projectId() != null ? java.util.UUID.fromString(request.projectId()) : null
        );

        return executeWithContext(AgentType.TEST_DETAIL.getName(), context);
    }

    /**
     * Request для обогащения тест-кейсов.
     */
    public record EnrichTestCasesRequest(List<String> testCaseIds, String projectId) {
    }
}