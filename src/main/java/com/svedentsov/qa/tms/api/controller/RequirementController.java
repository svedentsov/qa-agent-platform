package com.svedentsov.qa.tms.api.controller;

import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.tms.application.util.RequestValidationUtil;
import com.svedentsov.qa.tms.api.dto.ChecklistDraftResponse;
import com.svedentsov.qa.tms.api.dto.GenerateDraftRequest;
import com.svedentsov.qa.tms.api.dto.RequirementDto;
import com.svedentsov.qa.tms.api.dto.RequirementLinkDto;
import com.svedentsov.qa.tms.api.dto.TraceabilityMatrixDto;
import com.svedentsov.qa.tms.domain.requirement.entity.Requirement;
import com.svedentsov.qa.tms.domain.requirement.service.RequirementMatchingTaskService;
import com.svedentsov.qa.tms.domain.requirement.service.RequirementService;
import com.svedentsov.qa.web.infrastructure.config.FileManagerProperties;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * REST API for requirements and requirements-to-test-case links.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms/requirements")
@RequiredArgsConstructor
@Tag(name = "Requirements", description = "API for requirements and draft suggestions")
public class RequirementController {

    private static final long BYTES_PER_MB = 1024L * 1024L;

    private final RequirementService requirementService;
    private final RequirementMatchingTaskService taskService;
    private final FileManagerProperties fileManagerProperties;

    // ==================== Requirements CRUD ====================

    @GetMapping("/project/{projectId}")
    @Operation(summary = "Get all requirements for project")
    public Flux<RequirementDto> getProjectRequirements(
            @PathVariable UUID projectId) {
        return requirementService.getRequirementsByProject(projectId);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get requirement by id")
    public Mono<ResponseEntity<RequirementDto>> getRequirement(
            @PathVariable UUID id) {
        return requirementService.getRequirementById(id)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @PostMapping
    @Operation(summary = "Create a new requirement")
    public Mono<RequirementDto> createRequirement(
            @RequestBody RequirementDto dto,
            @RequestHeader(value = "X-User-Id", defaultValue = "system") String userId) {
        return requirementService.createRequirement(dto, userId);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update requirement")
    public Mono<RequirementDto> updateRequirement(
            @PathVariable UUID id,
            @RequestBody RequirementDto dto,
            @RequestHeader(value = "X-User-Id", defaultValue = "system") String userId) {
        return requirementService.updateRequirement(id, dto, userId);
    }

    @PutMapping("/{id}/approve")
    @Operation(summary = "Approve requirement")
    public Mono<RequirementDto> approveRequirement(
            @PathVariable UUID id,
            @RequestHeader(value = "X-User-Id", defaultValue = "system") String userId) {
        return requirementService.approveRequirement(id, userId);
    }

    @PutMapping("/{id}/reject")
    @Operation(summary = "Reject requirement")
    public Mono<RequirementDto> rejectRequirement(@PathVariable UUID id) {
        return requirementService.rejectRequirement(id);
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete requirement")
    public Mono<ResponseEntity<Void>> deleteRequirement(@PathVariable UUID id) {
        return requirementService.deleteRequirement(id)
                .then(Mono.just(ResponseEntity.noContent().<Void>build()));
    }

    // ==================== AI Extraction ====================

    @PostMapping("/extract")
    @Operation(summary = "Extract requirements from text using AI")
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
    @Operation(summary = "Extract requirements from uploaded file using AI")
    public Mono<AgentResult> extractRequirementsFromFile(
            @RequestPart("file") Mono<FilePart> filePart,
            @RequestPart("projectId") String projectId,
            @RequestPart(value = "sourceId", required = false) String sourceId) {

        UUID resolvedProjectId = RequestValidationUtil.parseRequiredUuid(projectId, "projectId");
        UUID resolvedSourceId = RequestValidationUtil.parseOptionalUuid(sourceId, "sourceId");

        return filePart.flatMap(file -> readAndValidateUploadedFile(file)
                .flatMap(content -> requirementService.extractRequirements(
                        resolvedProjectId,
                        file.filename(),
                        content,
                        Requirement.SourceType.FILE,
                        resolvedSourceId,
                        file.filename(),
                        null,
                        "BALANCED",
                        null,
                        null,
                        null
                )));
    }

    @PostMapping("/match")
    @Operation(summary = "Match requirements with test cases using AI")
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
    @Operation(summary = "Cancel matching task")
    public Mono<ResponseEntity<CancelResponse>> cancelMatchTask(
            @PathVariable UUID taskId) {
        boolean cancelled = taskService.cancelTask(taskId);
        if (cancelled) {
            return Mono.just(ResponseEntity.ok(new CancelResponse(true, "Task cancelled")));
        }
        return Mono.just(ResponseEntity.notFound().<CancelResponse>build());
    }

    @GetMapping("/match/{taskId}/status")
    @Operation(summary = "Get matching task status")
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
    @Operation(summary = "Match single requirement with tests using AI")
    public Mono<AgentResult> matchSingleRequirement(
            @PathVariable UUID requirementId) {
        return requirementService.matchSingleRequirementWithTestCases(requirementId);
    }

    @PostMapping("/extract-and-match")
    @Operation(summary = "Extract requirements and match them with tests")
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
    @Operation(summary = "Generate draft test cases from selected requirements")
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
    @Operation(summary = "Get links for requirement")
    public Flux<RequirementLinkDto> getRequirementLinks(
            @PathVariable UUID requirementId) {
        return requirementService.getLinksByRequirement(requirementId);
    }

    @GetMapping("/test-case/{testCaseId}/links")
    @Operation(summary = "Get links for test case")
    public Flux<RequirementLinkDto> getTestCaseLinks(
            @PathVariable UUID testCaseId) {
        return requirementService.getLinksByTestCase(testCaseId);
    }

    @PostMapping("/links")
    @Operation(summary = "Create link between test case and requirement")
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
    @Operation(summary = "Evaluate link confidence with AI")
    public Mono<RequirementService.LinkEvaluationResult> evaluateLink(
            @RequestBody EvaluateLinkRequest request) {
        return requirementService.evaluateLinkConfidence(
                request.requirementId(),
                request.testCaseId()
        );
    }

    @DeleteMapping("/links/{linkId}")
    @Operation(summary = "Delete link")
    public Mono<ResponseEntity<Void>> deleteLink(@PathVariable UUID linkId) {
        return requirementService.deleteLink(linkId)
                .then(Mono.just(ResponseEntity.noContent().<Void>build()));
    }

    // ==================== Traceability Matrix ====================

    @GetMapping("/project/{projectId}/matrix")
    @Operation(summary = "Get traceability matrix for project")
    public Mono<TraceabilityMatrixDto> getTraceabilityMatrix(
            @PathVariable UUID projectId) {
        return requirementService.getTraceabilityMatrix(projectId);
    }

    @GetMapping("/project/{projectId}/uncovered")
    @Operation(summary = "Get uncovered requirements")
    public Flux<RequirementDto> getUncoveredRequirements(
            @PathVariable UUID projectId) {
        return requirementService.getUncoveredRequirements(projectId);
    }

    @GetMapping("/project/{projectId}/stats")
    @Operation(summary = "Get traceability statistics")
    public Mono<RequirementService.CoverageStats> getCoverageStats(
            @PathVariable UUID projectId) {
        return requirementService.getCoverageStats(projectId);
    }

    private Mono<String> readAndValidateUploadedFile(FilePart file) {
        String filename = file.filename();
        if (filename == null || filename.isBlank()) {
            return Mono.error(new IllegalArgumentException("Uploaded file has no filename"));
        }
        MediaType contentType = file.headers().getContentType();
        if (contentType == null || !isAllowedContentType(contentType)) {
            return Mono.error(new IllegalArgumentException("Unsupported media type: " + contentType));
        }

        return DataBufferUtils.join(file.content())
                .flatMap(buffer -> {
                    try {
                        int size = buffer.readableByteCount();
                        if (size == 0) {
                            return Mono.error(new IllegalArgumentException("Uploaded file is empty"));
                        }
                        long maxSizeBytes = (long) fileManagerProperties.getMaxFileSizeMb() * BYTES_PER_MB;
                        if (size > maxSizeBytes) {
                            return Mono.error(new IllegalArgumentException("Uploaded file is too large"));
                        }
                        byte[] bytes = new byte[size];
                        buffer.read(bytes);
                        String content = new String(bytes, StandardCharsets.UTF_8);
                        if (content.isBlank()) {
                            return Mono.error(new IllegalArgumentException("Uploaded file is empty"));
                        }
                        return Mono.just(content);
                    } finally {
                        DataBufferUtils.release(buffer);
                    }
                });
    }

    private boolean isAllowedContentType(MediaType contentType) {
        return fileManagerProperties.getAllowedMimeTypes() != null
                && fileManagerProperties.getAllowedMimeTypes().stream()
                .filter(Objects::nonNull)
                .anyMatch(allowed -> allowed.equalsIgnoreCase(contentType.toString()));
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
