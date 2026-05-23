package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.CitationAuditRequest;
import com.svedentsov.qa.agentops.api.dto.request.EvidenceLinkReviewRequest;
import com.svedentsov.qa.agentops.api.dto.response.CitationAuditResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvidenceTraceResponse;
import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.agentops.application.service.CitationAuditService;
import com.svedentsov.qa.agentops.application.service.EvidenceTraceService;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceLinkRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agentops")
@RequiredArgsConstructor
@Tag(name = "AgentOps: аудит цитирований", description = "Аудит цитат и обоснованности на уровне утверждений")
public class CitationAuditController {

    private final CitationAuditService citationAuditService;
    private final EvidenceTraceService evidenceTraceService;
    private final AgentOpsEvidenceLinkRepository evidenceLinkRepository;
    private final AgentOpsPermissionService permissionService;

    @GetMapping("/citation-audit")
    @Operation(summary = "Получить данные аудита цитирований на уровне утверждений")
    public Mono<ResponseEntity<CitationAuditResponse>> getCitationAudit(
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String agentName,
            @RequestParam(required = false) UUID modelVersionId,
            @RequestParam(required = false) String environment,
            @RequestParam(required = false) String scenarioPackageCode,
            @RequestParam(defaultValue = "all") String status,
            @RequestParam(defaultValue = "all") String reviewerId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant start,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant end,
            @RequestParam(required = false) UUID selectedClaimId,
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "risk_desc") String sort
    ) {
        CitationAuditRequest request = new CitationAuditRequest(
                projectId,
                agentName,
                modelVersionId,
                environment,
                scenarioPackageCode,
                status,
                reviewerId,
                start,
                end,
                selectedClaimId,
                query,
                offset,
                limit,
                sort
        );
        return permissionService.require("AGENTOPS_VIEW")
                .then(citationAuditService.getCitationAudit(request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.badRequest().build()));
    }

    @PatchMapping("/citation-audit/claims/{linkId}/review")
    @Operation(summary = "Проверить связь утверждения с цитируемым источником")
    public Mono<ResponseEntity<EvidenceTraceResponse.RelatedObjectDto>> reviewClaim(
            @PathVariable UUID linkId,
            @RequestBody(required = false) EvidenceLinkReviewRequest request
    ) {
        return permissionService.require("AGENTOPS_MODEL_EDIT")
                .then(evidenceLinkRepository.findById(linkId))
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Evidence link not found")))
                .flatMap(link -> evidenceTraceService.reviewEvidenceLink(link.getRunId(), linkId, request))
                .map(ResponseEntity::ok)
                .onErrorResume(IllegalArgumentException.class, error -> Mono.just(ResponseEntity.notFound().build()));
    }
}
