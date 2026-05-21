package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.EvidenceLinkBulkReviewRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvidenceLinkReviewRequest;
import com.svedentsov.qa.agentops.api.dto.response.EvidenceTraceResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.EvidenceTraceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops/runs")
@RequiredArgsConstructor
@Tag(name = "Трассировка доказательств AgentOps", description = "Доказательства, связи и трассировка оценки AgentOps")
public class EvidenceTraceController {

    private final EvidenceTraceService evidenceTraceService;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/{runId}/evidence-trace")
    @Operation(summary = "Получить экран доказательств и трассировки AgentOps")
    public Mono<EvidenceTraceResponse> getEvidenceTrace(
            @PathVariable UUID runId,
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String selectedMetricCode,
            @RequestParam(required = false) String selectedEvidenceId,
            @RequestParam(defaultValue = "all") String relationStatus,
            @RequestParam(defaultValue = "all") String objectType,
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "25") int limit
    ) {
        return permissionService.require("AGENTOPS_VIEW")
                .then(evidenceTraceService.getEvidenceTrace(
                        runId,
                        modelVersionId,
                        projectId,
                        selectedMetricCode,
                        selectedEvidenceId,
                        relationStatus,
                        objectType,
                        query,
                        offset,
                        limit
                ));
    }

    @PatchMapping("/{runId}/evidence-links/{linkId}")
    @Operation(summary = "Обновить статус ревьюера для связи доказательства")
    public Mono<EvidenceTraceResponse.RelatedObjectDto> reviewEvidenceLink(
            @PathVariable UUID runId,
            @PathVariable UUID linkId,
            @RequestBody(required = false) EvidenceLinkReviewRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(evidenceTraceService.reviewEvidenceLink(runId, linkId, request));
    }

    @PatchMapping("/{runId}/evidence-links")
    @Operation(summary = "Массово обновить статусы ревьюера для связей доказательств")
    public Mono<List<EvidenceTraceResponse.RelatedObjectDto>> bulkReviewEvidenceLinks(
            @PathVariable UUID runId,
            @RequestBody EvidenceLinkBulkReviewRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(evidenceTraceService.bulkReviewEvidenceLinks(runId, request));
    }
}
