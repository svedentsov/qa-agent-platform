package com.example.ragollama.tms.api.controller;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.integrations.domain.ConfluenceFetcherAgent;
import com.example.ragollama.tms.api.dto.*;
import com.example.ragollama.tms.application.service.SourceService;
import com.example.ragollama.tms.application.service.TestCaseCrudService;
import com.example.ragollama.tms.application.service.TestCaseWorkflowService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;

/**
 * REST контроллер для управления источниками требований.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms")
@RequiredArgsConstructor
@Tag(name = "Source Management", description = "API для импорта и управления источниками требований")
public class SourceController {

    private final SourceService sourceService;
    private final TestCaseWorkflowService workflowService;
    private final TestCaseCrudService crudService;
    private final ConfluenceFetcherAgent confluenceFetcherAgent;

    @PostMapping("/import/confluence")
    @Operation(summary = "Импортировать требования из Confluence")
    public Mono<ResponseEntity<?>> importFromConfluence(
            @Valid @RequestBody ImportFromConfluenceRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        if (request.confluencePageId() == null || request.confluencePageId().isBlank()) {
            return Mono.just(ResponseEntity.badRequest().body("confluencePageId обязателен для импорта"));
        }

        AgentContext context = new AgentContext(Map.of("pageId", request.confluencePageId()));

        return confluenceFetcherAgent.execute(context)
                .flatMap(result -> {
                    if (result.status() == AgentResult.Status.FAILURE) {
                        return Mono.just(ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                                .body("Ошибка получения данных из Confluence: " + result.summary()));
                    }

                    String content = (String) result.details().get("requirementsText");
                    String title = (String) result.details().getOrDefault("sourceTitle", request.title());
                    String contentHash = java.util.Base64.getEncoder()
                            .encodeToString(content.getBytes())
                            .substring(0, 64);

                    ImportFromConfluenceRequest updatedRequest = new ImportFromConfluenceRequest(
                            request.projectId(),
                            request.confluenceUrl(),
                            request.confluencePageId(),
                            title
                    );

                    return sourceService.importFromConfluence(updatedRequest, content, contentHash, userName)
                            .map(source -> ResponseEntity.status(HttpStatus.CREATED).body(source));
                })
                .onErrorResume(e -> {
                    log.error("Ошибка импорта из Confluence: {}", e.getMessage(), e);
                    return Mono.just(ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                            .body("Не удалось получить данные из Confluence: " + e.getMessage()));
                });
    }

    @PostMapping("/import/knowledge")
    @Operation(summary = "Импортировать страницу базы знаний для генерации тест-кейсов")
    public Mono<ResponseEntity<SourceResponse>> importFromKnowledge(
            @Valid @RequestBody ImportFromKnowledgeRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        return sourceService.importFromKnowledge(request, userName)
                .map(source -> ResponseEntity.status(HttpStatus.CREATED).body(source))
                .onErrorResume(e -> {
                    log.error("Ошибка импорта из Knowledge: {}", e.getMessage(), e);
                    return Mono.just(ResponseEntity.<SourceResponse>status(HttpStatus.BAD_GATEWAY).build());
                });
    }

    @GetMapping("/projects/{projectId}/sources")
    @Operation(summary = "Получить источники требований проекта")
    public Flux<SourceResponse> getSourcesByProject(@PathVariable UUID projectId) {
        return sourceService.getSourcesByProject(projectId);
    }

    @DeleteMapping("/sources/{id}")
    @Operation(summary = "Удалить источник")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> deleteSource(@PathVariable UUID id) {
        return sourceService.deleteSource(id);
    }

    @PostMapping("/sources/{id}/generate-draft")
    @Operation(summary = "Запустить генерацию черновика чек-листа из источника")
    public Mono<ResponseEntity<ChecklistDraftResponse>> generateDraftFromSource(
            @PathVariable UUID id,
            @Valid @RequestBody GenerateDraftRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return workflowService.startDraftGeneration(id, request, userName)
                .map(ResponseEntity::ok);
    }

    @GetMapping("/sources/{id}/test-cases")
    @Operation(summary = "Получить тест-кейсы, созданные из источника")
    public Flux<TestCaseResponse> getTestCasesBySource(@PathVariable UUID id) {
        return crudService.getTestCasesBySource(id);
    }
}