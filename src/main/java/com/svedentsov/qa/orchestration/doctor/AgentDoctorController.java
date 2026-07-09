package com.svedentsov.qa.orchestration.doctor;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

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

    @GetMapping("/diagnostics")
    @Operation(summary = "Get Agent Doctor diagnostics")
    public Mono<AgentDoctorApiDtos.AgentDoctorDiagnostics> diagnostics() {
        return doctorService.diagnostics();
    }

    @PostMapping("/scans/run")
    @Operation(summary = "Run Agent Doctor health scan")
    public Mono<AgentDoctorApiDtos.ScanResponse> runScan(@RequestBody(required = false) AgentDoctorApiDtos.RunHealthScanRequest request) {
        return doctorService.runScan(request).map(AgentDoctorApiDtos.ScanResponse::from);
    }

    @GetMapping("/scans")
    @Operation(summary = "List Agent Doctor health scans")
    public Flux<AgentDoctorApiDtos.ScanResponse> scans(
            @RequestParam(required = false) String agentId,
            @RequestParam(required = false) String projectId,
            @RequestParam(defaultValue = "100") int limit
    ) {
        return doctorService.listScans(agentId, projectId, limit).map(AgentDoctorApiDtos.ScanResponse::from);
    }

    @GetMapping("/scans/{scanId}")
    @Operation(summary = "Get Agent Doctor scan detail")
    public Mono<AgentDoctorApiDtos.ScanDetailResponse> scanDetail(@PathVariable UUID scanId) {
        return doctorService.scanDetail(scanId);
    }

    @GetMapping("/diagnoses")
    @Operation(summary = "List Agent Doctor diagnoses")
    public Flux<AgentDoctorApiDtos.DiagnosisResponse> diagnoses(
            @RequestParam(required = false) DiagnosisStatus status,
            @RequestParam(defaultValue = "100") int limit
    ) {
        return doctorService.diagnoses(status, limit);
    }

    @GetMapping("/diagnoses/{diagnosisId}")
    @Operation(summary = "Get Agent Doctor diagnosis detail")
    public Mono<AgentDoctorApiDtos.DiagnosisResponse> diagnosisDetail(@PathVariable UUID diagnosisId) {
        return doctorService.diagnosisDetail(diagnosisId);
    }

    @PostMapping("/diagnoses/{diagnosisId}/dismiss")
    @Operation(summary = "Dismiss Agent Doctor diagnosis")
    public Mono<AgentDoctorApiDtos.DiagnosisResponse> dismissDiagnosis(
            @PathVariable UUID diagnosisId,
            @RequestBody(required = false) AgentDoctorApiDtos.DismissDiagnosisRequest request
    ) {
        return doctorService.dismissDiagnosis(diagnosisId, request);
    }

    @PostMapping("/repairs/{repairId}/review")
    @Operation(summary = "Review Agent Doctor repair proposal")
    public Mono<AgentDoctorApiDtos.RepairProposalResponse> reviewRepair(
            @PathVariable UUID repairId,
            @RequestBody AgentDoctorApiDtos.ReviewRepairRequest request
    ) {
        return doctorService.reviewRepair(repairId, request);
    }

    @PostMapping("/repairs/{repairId}/apply")
    @Operation(summary = "Apply approved Agent Doctor repair state through safe boundary")
    public Mono<AgentDoctorApiDtos.RepairProposalResponse> applyRepair(
            @PathVariable UUID repairId,
            @RequestBody(required = false) AgentDoctorApiDtos.DismissDiagnosisRequest request
    ) {
        AgentDoctorApiDtos.DismissDiagnosisRequest safe = request == null
                ? new AgentDoctorApiDtos.DismissDiagnosisRequest("ui-reviewer", "")
                : request;
        return doctorService.applyRepair(repairId, safe.reviewer(), safe.reason());
    }

    @PostMapping("/diagnoses/{diagnosisId}/verify")
    @Operation(summary = "Verify Agent Doctor diagnosis after repair")
    public Mono<AgentDoctorApiDtos.VerificationResponse> verifyDiagnosis(
            @PathVariable UUID diagnosisId,
            @RequestBody(required = false) AgentDoctorApiDtos.DismissDiagnosisRequest request
    ) {
        AgentDoctorApiDtos.DismissDiagnosisRequest safe = request == null
                ? new AgentDoctorApiDtos.DismissDiagnosisRequest("ui-reviewer", "")
                : request;
        return doctorService.verifyDiagnosis(diagnosisId, safe.reviewer(), safe.reason());
    }
}
