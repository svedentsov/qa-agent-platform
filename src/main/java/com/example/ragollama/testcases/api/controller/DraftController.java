package com.example.ragollama.testcases.api.controller;

import com.example.ragollama.testcases.api.dto.*;
import com.example.ragollama.testcases.application.service.DraftService;
import com.example.ragollama.testcases.application.service.TestCaseWorkflowService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

/**
 * REST контроллер для управления черновиками чек-листов.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms/drafts")
@RequiredArgsConstructor
@Tag(name = "Draft Management", description = "API для управления черновиками чек-листов")
public class DraftController {

    private final DraftService draftService;
    private final TestCaseWorkflowService workflowService;

    @PostMapping("/{id}/generate")
    @Operation(summary = "Запустить генерацию черновика чек-листа из источника")
    public Mono<ResponseEntity<ChecklistDraftResponse>> generateDraft(
            @PathVariable UUID id,
            @Valid @RequestBody GenerateDraftRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return workflowService.startDraftGeneration(id, request, userName)
                .map(ResponseEntity::ok);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Получить черновик чек-листа")
    public Mono<ResponseEntity<ChecklistDraftResponse>> getDraft(@PathVariable UUID id) {
        return draftService.getDraft(id)
                .map(ResponseEntity::ok);
    }

    @GetMapping("/project/{projectId}")
    @Operation(summary = "Получить черновики проекта")
    public Flux<ChecklistDraftResponse> getDraftsByProject(@PathVariable UUID projectId) {
        return draftService.getDraftsByProject(projectId);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Обновить черновик чек-листа (редактирование)")
    public Mono<ResponseEntity<ChecklistDraftResponse>> updateDraft(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateDraftRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return draftService.updateDraft(id, request, userName)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/{id}/submit")
    @Operation(summary = "Отправить черновик на детализацию (после ревью)")
    public Mono<ResponseEntity<List<TestCaseResponse>>> submitDraftForDetailing(
            @PathVariable UUID id,
            @Valid @RequestBody GenerateTestCasesRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return workflowService.startTestCaseGeneration(id, request, userName)
                .map(testCases -> ResponseEntity.accepted().body(testCases));
    }

    @PostMapping("/{id}/review")
    @Operation(summary = "Ревью черновика (одобрить/отклонить)")
    public Mono<ResponseEntity<ChecklistDraftResponse>> reviewDraft(
            @PathVariable UUID id,
            @Valid @RequestBody ReviewDraftRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return draftService.reviewDraft(id, request, userName)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/{id}/generate-test-cases")
    @Operation(summary = "Сгенерировать детальные тест-кейсы из черновика")
    public Mono<ResponseEntity<List<TestCaseResponse>>> generateTestCasesFromDraft(
            @PathVariable UUID id,
            @Valid @RequestBody GenerateTestCasesRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        log.info("Запуск генерации тест-кейсов из черновика {} пользователем {}", id, userName);

        return workflowService.startTestCaseGeneration(id, request, userName)
                .map(testCases -> ResponseEntity.accepted().body(testCases));
    }
}