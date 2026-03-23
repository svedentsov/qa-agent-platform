package com.example.ragollama.tms.api.controller;

import com.example.ragollama.tms.agent.skills.TestCaseMergeSkill;
import com.example.ragollama.tms.api.dto.MergeDtos.MergeExecuteRequest;
import com.example.ragollama.tms.api.dto.MergeDtos.MergeHistoryRecord;
import com.example.ragollama.tms.api.dto.MergeDtos.MergePreviewRequest;
import com.example.ragollama.tms.api.dto.MergeDtos.MergeResultResponse;
import com.example.ragollama.tms.application.service.TestCaseMergePersistenceService;
import com.example.ragollama.tms.application.service.merge.MergeValidator;
import com.example.ragollama.tms.application.service.merge.MergeValidator.ValidationResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * REST API для интеллектуального объединения тест-кейсов.
 */
@RestController
@RequestMapping("/api/v1/tms/merge")
@Tag(name = "Merge", description = "API для объединения тест-кейсов")
@RequiredArgsConstructor
@Slf4j
public class MergeController {

    private final TestCaseMergeSkill mergeSkill;
    private final TestCaseMergePersistenceService persistenceService;
    private final MergeValidator validator;

    @PostMapping("/preview")
    @Operation(summary = "Предпросмотр объединения")
    public Mono<ResponseEntity<Object>> previewMerge(
            @Valid @RequestBody MergePreviewRequest request,
            @Parameter(hidden = true)
            @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        log.info("Preview merge request: {} test cases", request.testCaseIds().size());

        ValidationResult validation = validator.validateIds(request.testCaseIds());
        if (!validation.valid()) {
            return Mono.just(ResponseEntity.badRequest()
                    .body(java.util.Map.of("success", false, "error", validation.errorMessage())));
        }

        TestCaseMergeSkill.Context context = TestCaseMergeSkill.Context.forPreview(
                request.testCaseIds(), request.projectId());

        return mergeSkill.execute(context, java.util.Map.of())
                .map(result -> {
                    if (!result.isSuccess()) {
                        return ResponseEntity.badRequest()
                                .<Object>body(java.util.Map.of("success", false, "error", result.getErrorMessage()));
                    }
                    // preview - это MergePreviewResponse, возвращаем напрямую
                    Object preview = result.get("preview");
                    return ResponseEntity.ok().<Object>body(preview);
                })
                .onErrorResume(e -> {
                    log.error("Preview merge failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.<Object>internalServerError()
                            .body(Map.of("success", false, "error", e.getMessage())));
                });
    }

    @PostMapping("/execute")
    @Operation(summary = "Выполнить объединение")
    public Mono<ResponseEntity<MergeResultResponse>> executeMerge(
            @Valid @RequestBody MergeExecuteRequest request,
            @Parameter(hidden = true)
            @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        log.info("Execute merge request: {} test cases", request.testCaseIds().size());

        ValidationResult idValidation = validator.validateIds(request.testCaseIds());
        if (!idValidation.valid()) {
            return Mono.just(ResponseEntity.badRequest()
                    .body(MergeResultResponse.error(idValidation.errorMessage())));
        }

        TestCaseMergeSkill.Context context = TestCaseMergeSkill.Context.forExecute(
                request.testCaseIds(),
                request.projectId(),
                request.options(),
                request.approvedPreview(),
                userName);

        return mergeSkill.execute(context, java.util.Map.of())
                .map(result -> {
                    if (!result.isSuccess()) {
                        return ResponseEntity.badRequest()
                                .body(MergeResultResponse.error(result.getErrorMessage()));
                    }
                    java.util.Map<String, Object> data = result.getData();
                    return ResponseEntity.ok(new MergeResultResponse(
                            true, null,
                            result.getAs("mergedTestCaseId", UUID.class),
                            result.getAs("mergedTitle", String.class),
                            result.getListAs("archivedTestCaseIds", UUID.class),
                            result.getAs("transferredLinksCount", Integer.class),
                            result.getAs("transferredCommentsCount", Integer.class),
                            result.getAs("mergeRecordId", UUID.class),
                            result.getAs("durationMs", Long.class)));
                })
                .onErrorResume(e -> {
                    log.error("Execute merge failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(MergeResultResponse.error(e.getMessage())));
                });
    }

    @GetMapping("/history/{projectId}")
    @Operation(summary = "История объединений")
    public Flux<MergeHistoryRecord> getMergeHistory(
            @PathVariable UUID projectId,
            @RequestParam(defaultValue = "50") int limit) {
        return persistenceService.getMergeHistory(projectId)
                .take(limit)
                .map(record -> new MergeHistoryRecord(
                        record.getId(),
                        record.getProjectId(),
                        record.getMergedTestCaseId(),
                        null,
                        record.getSourceTestCaseIds(),
                        record.getSourceTestCaseTitles(),
                        record.getMergeReason(),
                        record.getMergedBy(),
                        record.getMergedAt(),
                        record.isRollbackAvailable()));
    }

    @GetMapping("/record/{mergeId}")
    @Operation(summary = "Детали объединения")
    public Mono<ResponseEntity<MergeHistoryRecord>> getMergeRecord(@PathVariable UUID mergeId) {
        return persistenceService.getMergeRecord(mergeId)
                .map(record -> ResponseEntity.ok(new MergeHistoryRecord(
                        record.getId(),
                        record.getProjectId(),
                        record.getMergedTestCaseId(),
                        null,
                        record.getSourceTestCaseIds(),
                        record.getSourceTestCaseTitles(),
                        record.getMergeReason(),
                        record.getMergedBy(),
                        record.getMergedAt(),
                        record.isRollbackAvailable())))
                .switchIfEmpty(Mono.just(ResponseEntity.notFound().build()));
    }

    @PostMapping("/rollback/{mergeId}")
    @Operation(summary = "Откатить объединение")
    public Mono<ResponseEntity<RollbackResponse>> rollbackMerge(
            @PathVariable UUID mergeId,
            @Parameter(hidden = true)
            @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        log.info("Rollback merge request: {}", mergeId);

        return persistenceService.getMergeRecord(mergeId)
                .flatMap(record -> persistenceService.rollbackMerge(mergeId, userName)
                        .map(restoredIds -> ResponseEntity.ok(new RollbackResponse(
                                true, "Откат успешно выполнен", restoredIds)))
                        .onErrorResume(e -> {
                            log.error("Rollback failed: {}", e.getMessage());
                            return Mono.just(ResponseEntity.internalServerError()
                                    .body(new RollbackResponse(false, "Ошибка: " + e.getMessage(), null)));
                        }))
                .switchIfEmpty(Mono.just(ResponseEntity.notFound().build()));
    }

    @Schema(description = "Результат отката")
    public record RollbackResponse(
            @Schema(description = "Успешность") boolean success,
            @Schema(description = "Сообщение") String message,
            @Schema(description = "Восстановленные ID") List<UUID> restoredTestCaseIds) {
    }
}
