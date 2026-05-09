package com.svedentsov.qa.tms.api.controller;

import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.tms.api.dto.ChecklistDraftResponse;
import com.svedentsov.qa.tms.api.dto.GenerateDraftRequest;
import com.svedentsov.qa.tms.api.dto.RequirementDto;
import com.svedentsov.qa.tms.api.dto.RequirementLinkDto;
import com.svedentsov.qa.tms.api.dto.TraceabilityMatrixDto;
import com.svedentsov.qa.tms.domain.requirement.entity.Requirement;
import com.svedentsov.qa.tms.domain.requirement.service.RequirementMatchingTaskService;
import com.svedentsov.qa.tms.domain.requirement.service.RequirementService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/**
 * REST API контроллер для управления требованиями и матрицей трассировки.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms/requirements")
@RequiredArgsConstructor
@Tag(name = "Requirements", description = "Управление требованиями и матрицей трассировки")
public class RequirementController {

    private final RequirementService requirementService;
    private final RequirementMatchingTaskService taskService;

    // ==================== Requirements CRUD ====================

    @GetMapping("/project/{projectId}")
    @Operation(summary = "Получить все требования проекта")
    public Flux<RequirementDto> getProjectRequirements(
            @PathVariable UUID projectId) {
        return requirementService.getRequirementsByProject(projectId);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Получить требование по ID")
    public Mono<ResponseEntity<RequirementDto>> getRequirement(
            @PathVariable UUID id) {
        return requirementService.getRequirementById(id)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @PostMapping
    @Operation(summary = "Создать требование вручную")
    public Mono<RequirementDto> createRequirement(
            @RequestBody RequirementDto dto,
            @RequestHeader(value = "X-User-Id", defaultValue = "system") String userId) {
        return requirementService.createRequirement(dto, userId);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Обновить требование")
    public Mono<RequirementDto> updateRequirement(
            @PathVariable UUID id,
            @RequestBody RequirementDto dto,
            @RequestHeader(value = "X-User-Id", defaultValue = "system") String userId) {
        return requirementService.updateRequirement(id, dto, userId);
    }

    @PutMapping("/{id}/approve")
    @Operation(summary = "Утвердить требование")
    public Mono<RequirementDto> approveRequirement(
            @PathVariable UUID id,
            @RequestHeader(value = "X-User-Id", defaultValue = "system") String userId) {
        return requirementService.approveRequirement(id, userId);
    }

    @PutMapping("/{id}/reject")
    @Operation(summary = "Отклонить требование")
    public Mono<RequirementDto> rejectRequirement(@PathVariable UUID id) {
        return requirementService.rejectRequirement(id);
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Удалить требование")
    public Mono<ResponseEntity<Void>> deleteRequirement(@PathVariable UUID id) {
        return requirementService.deleteRequirement(id)
                .then(Mono.just(ResponseEntity.noContent().<Void>build()));
    }

    // ==================== AI Extraction ====================

    @PostMapping("/extract")
    @Operation(summary = "Извлечь требования из текста документа с помощью AI")
    public Mono<AgentResult> extractRequirements(
            @RequestBody ExtractRequest request) {
        log.info("[REQUIREMENTS_IMPORT] strategy=EXTRACT_ONLY projectId={} sourceType={} extractionMode={} priority={} maxRequirements={} types={}",
                request.projectId(),
                request.sourceType() != null ? request.sourceType() : Requirement.SourceType.MANUAL,
                request.extractionMode(),
                request.priority(),
                request.maxRequirements(),
                request.types());
        return requirementService.extractRequirements(
                request.projectId(),
                request.documentTitle(),
                request.documentContent(),
                request.sourceType() != null ? request.sourceType() : Requirement.SourceType.MANUAL,
                request.sourceId(),
                request.sourceReference(),
                request.confidenceThreshold(),
                request.extractionMode(),
                request.types(),
                request.priority(),
                request.maxRequirements()
        );
    }

    @PostMapping(value = "/extract/file", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Извлечь требования из загруженного файла с помощью AI")
    public Mono<AgentResult> extractRequirementsFromFile(
            @RequestPart("file") Mono<FilePart> filePart,
            @RequestPart("projectId") String projectId,
            @RequestPart(value = "sourceId", required = false) String sourceId) {

        return filePart.flatMap(file -> {
            String filename = file.filename();

            return file.content()
                    .map(buffer -> buffer.toString(StandardCharsets.UTF_8))
                    .collectList()
                    .map(chunks -> String.join("", chunks))
                    .flatMap(content -> requirementService.extractRequirements(
                            UUID.fromString(projectId),
                            filename,
                            content,
                            Requirement.SourceType.FILE,
                            sourceId != null ? UUID.fromString(sourceId) : null,
                            filename,
                            null,
                            "BALANCED",
                            null,
                            null,
                            null
                    ));
        });
    }

    @PostMapping("/match")
    @Operation(summary = "Сопоставить требования с тест-кейсами с помощью AI")
    public Mono<AgentResult> matchRequirements(
            @RequestBody MatchRequest request) {
        return requirementService.matchRequirementsWithTestCases(
                request.projectId(),
                request.requirementIds(),
                request.testCaseIds(),
                request.confidenceThreshold(),
                request.maxLinks()
        );
    }

    @DeleteMapping("/match/{taskId}")
    @Operation(summary = "Отменить задачу сопоставления требований")
    public Mono<ResponseEntity<CancelResponse>> cancelMatchTask(
            @PathVariable UUID taskId) {
        boolean cancelled = taskService.cancelTask(taskId);
        if (cancelled) {
            return Mono.just(ResponseEntity.ok(new CancelResponse(true, "Задача отменена")));
        }
        return Mono.just(ResponseEntity.notFound().<CancelResponse>build());
    }

    @GetMapping("/match/{taskId}/status")
    @Operation(summary = "Проверить статус задачи сопоставления требований")
    public Mono<ResponseEntity<TaskStatusResponse>> getMatchTaskStatus(
            @PathVariable UUID taskId) {
        boolean active = taskService.isActive(taskId);
        boolean cancelled = taskService.isCancelled(taskId);
        
        String status;
        if (cancelled) {
            status = "CANCELLED";
        } else if (active) {
            status = "RUNNING";
        } else {
            status = "COMPLETED";
        }
        
        return Mono.just(ResponseEntity.ok(new TaskStatusResponse(taskId.toString(), status)));
    }

    @PostMapping("/{requirementId}/match-tests")
    @Operation(summary = "Сопоставить одно требование с тест-кейсами с помощью AI")
    public Mono<AgentResult> matchSingleRequirement(
            @PathVariable UUID requirementId) {
        return requirementService.matchSingleRequirementWithTestCases(requirementId);
    }

    @PostMapping("/extract-and-match")
    @Operation(summary = "Полный цикл: извлечь требования и сопоставить с тест-кейсами")
    public Mono<AgentResult> extractAndMatch(
            @RequestBody ExtractRequest request) {
        log.info("[REQUIREMENTS_IMPORT] strategy=EXTRACT_AND_MATCH projectId={} sourceType={} extractionMode={} confidenceThreshold={} priority={} maxRequirements={} types={}",
                request.projectId(),
                request.sourceType() != null ? request.sourceType() : Requirement.SourceType.MANUAL,
                request.extractionMode(),
                request.confidenceThreshold(),
                request.priority(),
                request.maxRequirements(),
                request.types());
        return requirementService.extractAndMatch(
                request.projectId(),
                request.documentTitle(),
                request.documentContent(),
                request.sourceType() != null ? request.sourceType() : Requirement.SourceType.MANUAL,
                request.sourceId(),
                request.sourceReference(),
                request.confidenceThreshold(),
                request.extractionMode(),
                request.types(),
                request.priority(),
                request.maxRequirements()
        );
    }

    @PostMapping("/generate-drafts")
    @Operation(summary = "Сгенерировать черновики тест-кейсов из выбранных требований")
    public Mono<ResponseEntity<ChecklistDraftResponse>> generateDraftsFromRequirements(
            @RequestBody GenerateDraftsFromRequirementsRequest request,
            @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        GenerateDraftRequest generateDraftRequest = new GenerateDraftRequest(
                null,
                request.assignedTo(),
                request.testTypes(),
                request.count(),
                request.priority(),
                request.additionalContext()
        );
        return requirementService.generateDraftsFromRequirements(
                        request.projectId(),
                        request.requirementIds(),
                        generateDraftRequest,
                        userName
                )
                .map(ResponseEntity::ok);
    }

    // ==================== Links Management ====================

    @GetMapping("/{requirementId}/links")
    @Operation(summary = "Получить связи требования с тест-кейсами")
    public Flux<RequirementLinkDto> getRequirementLinks(
            @PathVariable UUID requirementId) {
        return requirementService.getLinksByRequirement(requirementId);
    }

    @GetMapping("/test-case/{testCaseId}/links")
    @Operation(summary = "Получить связи тест-кейса с требованиями")
    public Flux<RequirementLinkDto> getTestCaseLinks(
            @PathVariable UUID testCaseId) {
        return requirementService.getLinksByTestCase(testCaseId);
    }

    @PostMapping("/links")
    @Operation(summary = "Создать связь вручную")
    public Mono<RequirementLinkDto> createLink(
            @RequestBody CreateLinkRequest request,
            @RequestHeader(value = "X-User-Id", defaultValue = "system") String userId) {
        return requirementService.createLink(
                request.requirementId(),
                request.testCaseId(),
                request.linkType(),
                request.reason(),
                request.confidence(),
                userId
        );
    }

    @PostMapping("/links/evaluate")
    @Operation(summary = "Оценить уверенность связи с помощью AI")
    public Mono<RequirementService.LinkEvaluationResult> evaluateLink(
            @RequestBody EvaluateLinkRequest request) {
        return requirementService.evaluateLinkConfidence(
                request.requirementId(),
                request.testCaseId()
        );
    }

    @DeleteMapping("/links/{linkId}")
    @Operation(summary = "Удалить связь")
    public Mono<ResponseEntity<Void>> deleteLink(@PathVariable UUID linkId) {
        return requirementService.deleteLink(linkId)
                .then(Mono.just(ResponseEntity.noContent().<Void>build()));
    }

    // ==================== Traceability Matrix ====================

    @GetMapping("/project/{projectId}/matrix")
    @Operation(summary = "Получить матрицу трассировки проекта")
    public Mono<TraceabilityMatrixDto> getTraceabilityMatrix(
            @PathVariable UUID projectId) {
        return requirementService.getTraceabilityMatrix(projectId);
    }

    @GetMapping("/project/{projectId}/uncovered")
    @Operation(summary = "Получить непокрытые требования проекта")
    public Flux<RequirementDto> getUncoveredRequirements(
            @PathVariable UUID projectId) {
        return requirementService.getUncoveredRequirements(projectId);
    }

    @GetMapping("/project/{projectId}/stats")
    @Operation(summary = "Получить статистику покрытия требований")
    public Mono<RequirementService.CoverageStats> getCoverageStats(
            @PathVariable UUID projectId) {
        return requirementService.getCoverageStats(projectId);
    }

    // ==================== Request DTOs ====================

    public record ExtractRequest(
            UUID projectId,
            String documentTitle,
            String documentContent,
            Requirement.SourceType sourceType,
            UUID sourceId,
            String sourceReference,
            Float confidenceThreshold,
            String extractionMode,
            List<String> types,
            String priority,
            Integer maxRequirements
    ) {
    }

    public record MatchRequest(
            UUID projectId,
            List<UUID> requirementIds,
            List<UUID> testCaseIds,
            Float confidenceThreshold,
            Integer maxLinks
    ) {
    }

    public record GenerateDraftsFromRequirementsRequest(
            UUID projectId,
            List<UUID> requirementIds,
            String assignedTo,
            List<String> testTypes,
            Integer count,
            String priority,
            String additionalContext
    ) {
    }

    public record CreateLinkRequest(
            UUID requirementId,
            UUID testCaseId,
            String linkType,
            String reason,
            Float confidence
    ) {
    }

    public record EvaluateLinkRequest(
            UUID requirementId,
            UUID testCaseId
    ) {
    }

    public record CancelResponse(
            boolean cancelled,
            String message
    ) {
    }

    public record TaskStatusResponse(
            String taskId,
            String status
    ) {
    }
}
