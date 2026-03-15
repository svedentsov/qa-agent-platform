package com.example.ragollama.tms.api.controller;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.tms.api.dto.agent.AgentExecutionRequest;
import com.example.ragollama.tms.api.dto.agent.requests.AgentRequests;
import com.example.ragollama.tms.application.service.AgentContextBuilder;
import com.example.ragollama.tms.application.service.agents.TmsDetailAgent;
import com.example.ragollama.tms.application.service.agents.TmsDraftAgent;
import com.example.ragollama.tms.application.service.agents.TmsGenerationAgent;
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
 * API для генерации тест-кейсов.
 * Включает: генерация из требований, черновики, детализация, обогащение.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms/agents")
@RequiredArgsConstructor
@Tag(name = "Test Case Generation", description = "API для генерации тест-кейсов")
public class GenerationController {

    private final TmsGenerationAgent generationAgent;
    private final TmsDraftAgent draftAgent;
    private final TmsDetailAgent detailAgent;
    private final AgentContextBuilder contextBuilder;

    // ==================== Test Case Generator ====================

    @PostMapping("/test-generator/execute")
    @Operation(summary = "Генерация тест-кейсов из требований")
    public Mono<ResponseEntity<AgentResult>> executeTestCaseGenerator(
            @RequestBody AgentRequests.TestCaseGeneratorRequest request) {

        log.info("Executing test-generator for projectId: {}", request.projectId());

        AgentContext context = AgentContext.builder()
                .input("projectId", request.projectId())
                .input("requirementsText", request.requirements())
                .input("count", request.targetCount())
                .input("testTypes", request.testType() != null ? List.of(request.testType()) : List.of("POSITIVE"))
                .build();

        return generationAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/test-designer/execute")
    @Operation(summary = "Проектирование теста")
    public Mono<ResponseEntity<AgentResult>> executeTestDesigner(
            @RequestBody AgentRequests.TestDesignerRequest request) {

        log.info("Executing test-designer");

        AgentContext context = AgentContext.builder()
                .input("requirements", request.requirements())
                .input("feature", request.feature())
                .input("userStory", request.userStory())
                .input("count", 1)
                .build();

        return generationAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Test Draft ====================

    @PostMapping("/test-draft/execute")
    @Operation(summary = "Генерация черновика тест-кейса")
    public Mono<ResponseEntity<AgentResult>> executeTestDraft(
            @RequestBody AgentExecutionRequest request) {

        log.info("Executing test-draft for testCaseId: {}, projectId: {}",
                request.testCaseId(), request.projectId());

        AgentContext context = buildContext(request);

        return draftAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Test Case Enrichment ====================

    @PostMapping("/test-cases/enrich")
    @Operation(summary = "Обогатить тест-кейсы детальными шагами",
            description = "AI анализирует title, description и прикреплённые файлы, генерирует детальные шаги")
    public Mono<ResponseEntity<AgentResult>> enrichTestCases(
            @RequestBody EnrichTestCasesRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        log.info("Enriching {} test cases for project {}", request.testCaseIds().size(), request.projectId());

        AgentContext context = AgentContext.builder()
                .input("testCaseIds", request.testCaseIds())
                .input("projectId", request.projectId())
                .input("skillName", "test-case-enrichment")
                .build();

        return detailAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    /**
     * Request для обогащения тест-кейсов.
     */
    public record EnrichTestCasesRequest(List<String> testCaseIds, String projectId) {}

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