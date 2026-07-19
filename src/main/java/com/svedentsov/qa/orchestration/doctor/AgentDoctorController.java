package com.svedentsov.qa.orchestration.doctor;

import com.svedentsov.qa.orchestration.security.OrchestrationResourceScopeAuthorizer;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.context.ContextView;

import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Doctor Controller, используемый в контуре диагностики Agent Doctor.
 */
@RestController
@RequestMapping("/api/v1/agent-doctor")
@RequiredArgsConstructor
@Tag(name = "Agent Doctor", description = "Agent health scans, diagnoses and safe repair proposals")
public class AgentDoctorController {

    private final AgentDoctorService doctorService;
    private final OrchestrationResourceScopeAuthorizer scopeAuthorizer;

    @GetMapping("/diagnostics")
    @Operation(summary = "Get Agent Doctor diagnostics")
    public Mono<AgentDoctorApiDtos.AgentDoctorDiagnostics> diagnostics() {
        return doctorService.diagnostics();
    }

    @PostMapping("/scans/run")
    @Operation(summary = "Run Agent Doctor health scan")
    public Mono<AgentDoctorApiDtos.ScanResponse> runScan(@RequestBody(required = false) AgentDoctorApiDtos.RunHealthScanRequest request) {
        String projectId = request == null ? null : request.projectId();
        return scopeAuthorizer.verifyStringScopes(null, projectId, null)
                .then(Mono.defer(() -> doctorService.runScan(request)))
                .map(AgentDoctorApiDtos.ScanResponse::from);
    }

    @GetMapping("/scans")
    @Operation(summary = "List Agent Doctor health scans")
    public Flux<AgentDoctorApiDtos.ScanResponse> scans(
        @RequestParam(required = false) String agentId,
        @RequestParam(required = false) String projectId,
        @RequestParam(defaultValue = "100") int limit
    ) {
        return doctorService.listScans(agentId, projectId, limit)
                .concatMap(scan -> requireProject(scan.getProjectId())
                        .thenReturn(scan)
                        .onErrorResume(AccessDeniedException.class, ignored -> Mono.empty()))
                .map(AgentDoctorApiDtos.ScanResponse::from);
    }

    @GetMapping("/scans/{scanId}")
    @Operation(summary = "Get Agent Doctor scan detail")
    public Mono<AgentDoctorApiDtos.ScanDetailResponse> scanDetail(@PathVariable UUID scanId) {
        return doctorService.scanDetail(scanId)
                .flatMap(detail -> requireProject(detail.scan().projectId()).thenReturn(detail));
    }

    @GetMapping("/diagnoses")
    @Operation(summary = "List Agent Doctor diagnoses")
    public Flux<AgentDoctorApiDtos.DiagnosisResponse> diagnoses(
        @RequestParam(required = false) DiagnosisStatus status,
        @RequestParam(defaultValue = "100") int limit
    ) {
        return doctorService.diagnoses(status, limit)
                .concatMap(diagnosis -> requireDiagnosis(diagnosis)
                        .thenReturn(diagnosis)
                        .onErrorResume(AccessDeniedException.class, ignored -> Mono.empty()));
    }

    @GetMapping("/diagnoses/{diagnosisId}")
    @Operation(summary = "Get Agent Doctor diagnosis detail")
    public Mono<AgentDoctorApiDtos.DiagnosisResponse> diagnosisDetail(@PathVariable UUID diagnosisId) {
        return doctorService.diagnosisDetail(diagnosisId)
                .flatMap(diagnosis -> requireDiagnosis(diagnosis).thenReturn(diagnosis));
    }

    @PostMapping("/diagnoses/{diagnosisId}/dismiss")
    @Operation(summary = "Dismiss Agent Doctor diagnosis")
    public Mono<AgentDoctorApiDtos.DiagnosisResponse> dismissDiagnosis(
        @PathVariable UUID diagnosisId,
        @RequestBody(required = false) AgentDoctorApiDtos.DismissDiagnosisRequest request
    ) {
        return Mono.deferContextual(contextView -> doctorService.diagnosisDetail(diagnosisId)
                .flatMap(diagnosis -> requireDiagnosis(diagnosis)
                        .then(Mono.defer(() -> doctorService.dismissDiagnosis(
                                diagnosisId,
                                new AgentDoctorApiDtos.DismissDiagnosisRequest(
                                        authenticatedActor(contextView),
                                        request == null ? "" : request.reason()
                                )
                        )))));
    }

    @PostMapping("/repairs/{repairId}/review")
    @Operation(summary = "Review Agent Doctor repair proposal")
    public Mono<AgentDoctorApiDtos.RepairProposalResponse> reviewRepair(
        @PathVariable UUID repairId,
        @RequestBody AgentDoctorApiDtos.ReviewRepairRequest request
    ) {
        return Mono.deferContextual(contextView -> requireRepair(repairId)
                .then(Mono.defer(() -> doctorService.reviewRepair(
                        repairId,
                        new AgentDoctorApiDtos.ReviewRepairRequest(
                                authenticatedActor(contextView),
                                request.decision(),
                                request.reason()
                        )
                ))));
    }

    @PostMapping("/repairs/{repairId}/apply")
    @Operation(summary = "Apply approved Agent Doctor repair state through safe boundary")
    public Mono<AgentDoctorApiDtos.RepairProposalResponse> applyRepair(
        @PathVariable UUID repairId,
        @RequestBody(required = false) AgentDoctorApiDtos.DismissDiagnosisRequest request
    ) {
        return Mono.deferContextual(contextView -> requireRepair(repairId)
                .then(Mono.defer(() -> doctorService.applyRepair(
                        repairId,
                        authenticatedActor(contextView),
                        request == null ? "" : request.reason()
                ))));
    }

    @PostMapping("/diagnoses/{diagnosisId}/verify")
    @Operation(summary = "Verify Agent Doctor diagnosis after repair")
    public Mono<AgentDoctorApiDtos.VerificationResponse> verifyDiagnosis(
        @PathVariable UUID diagnosisId,
        @RequestBody(required = false) AgentDoctorApiDtos.DismissDiagnosisRequest request
    ) {
        return Mono.deferContextual(contextView -> doctorService.diagnosisDetail(diagnosisId)
                .flatMap(diagnosis -> requireDiagnosis(diagnosis)
                        .then(Mono.defer(() -> doctorService.verifyDiagnosis(
                                diagnosisId,
                                authenticatedActor(contextView),
                                request == null ? "" : request.reason()
                        )))));
    }

    private Mono<Void> requireDiagnosis(AgentDoctorApiDtos.DiagnosisResponse diagnosis) {
        return doctorService.scanDetail(diagnosis.scanId())
                .flatMap(detail -> requireProject(detail.scan().projectId()));
    }

    private Mono<Void> requireRepair(UUID repairId) {
        return doctorService.getRepairForAuthorization(repairId)
                .flatMap(repair -> doctorService.diagnosisDetail(repair.getDiagnosisId()))
                .flatMap(this::requireDiagnosis);
    }

    private Mono<Void> requireProject(String projectId) {
        return scopeAuthorizer.verifyStringScopes(null, projectId, null);
    }

    private String authenticatedActor(ContextView contextView) {
        if (contextView == null || !contextView.hasKey(RequestIdentity.CONTEXT_KEY)) {
            throw new AccessDeniedException("Trusted Agent Doctor actor is required");
        }
        RequestIdentity identity = contextView.get(RequestIdentity.CONTEXT_KEY);
        if (!identity.trustedForWorkflow()) {
            throw new AccessDeniedException("Trusted Agent Doctor actor is required");
        }
        String actor = identity.userId() == null || identity.userId().isBlank()
                ? identity.username()
                : identity.userId();
        if (actor == null || actor.isBlank()) {
            throw new AccessDeniedException("Trusted Agent Doctor actor is required");
        }
        return actor;
    }
}
