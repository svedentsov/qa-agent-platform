package com.svedentsov.qa.orchestration.doctor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidence;
import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidenceQueryPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentDoctorServiceTest {

    @Mock
    private AgentHealthScanRepository scanRepository;
    @Mock
    private AgentHealthSignalRepository signalRepository;
    @Mock
    private AgentDiagnosisRepository diagnosisRepository;
    @Mock
    private AgentRepairProposalRepository repairRepository;
    @Mock
    private AgentDoctorAuditEventRepository auditRepository;
    @Mock
    private CompletedRunEvidenceQueryPort completedRunQuery;
    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private R2dbcEntityTemplate entityTemplate;

    private AgentDoctorService service;
    private AgentDoctorProperties properties;

    @BeforeEach
    void setUp() {
        properties = new AgentDoctorProperties();
        properties.setEnabled(true);
        properties.setRepairProposalsEnabled(true);
        properties.setLoopSignalThreshold(4);
        AtomicInteger idSequence = new AtomicInteger();
        OrchestrationIdSource idSource = namespace -> UUID.nameUUIDFromBytes(
                (namespace + ":" + idSequence.incrementAndGet()).getBytes(StandardCharsets.UTF_8));
        service = new AgentDoctorService(
                scanRepository,
                signalRepository,
                diagnosisRepository,
                repairRepository,
                auditRepository,
                completedRunQuery,
                properties,
                new ObjectMapper(),
                entityTemplate,
                () -> Instant.parse("2026-07-03T12:00:00Z"),
                idSource
        );
        lenient().when(entityTemplate.insert(AgentDoctorAuditEvent.class).using(any(AgentDoctorAuditEvent.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        lenient().when(entityTemplate.insert(AgentHealthScan.class).using(any(AgentHealthScan.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        lenient().when(entityTemplate.insert(AgentHealthSignal.class).using(any(AgentHealthSignal.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        lenient().when(entityTemplate.insert(AgentDiagnosis.class).using(any(AgentDiagnosis.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        lenient().when(entityTemplate.insert(AgentRepairProposal.class).using(any(AgentRepairProposal.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
    }

    @Test
    void runScanCreatesSignalsDiagnosesAndRepairProposalsFromRuntimeTrajectory() {
        CompletedRunEvidence trajectory = trajectory(true, 36, Instant.parse("2026-07-03T08:00:00Z"), List.of(
                Map.of("capabilityName", "CALL_RAG", "event", "tool_failure", "message", "schema error"),
                Map.of("capabilityName", "CALL_RAG", "event", "tool_failure", "message", "schema error"),
                Map.of("capabilityName", "CALL_RAG", "event", "tool_failure", "message", "schema error"),
                Map.of("capabilityName", "CALL_RAG", "event", "tool_failure", "message", "schema error"),
                Map.of("event", "prompt_boundary", "message", "blocked by policy")
        ));
        when(completedRunQuery.search(any())).thenReturn(Flux.just(trajectory));
        AtomicReference<List<AgentHealthSignal>> savedSignals = new AtomicReference<>(List.of());
        AtomicReference<List<AgentDiagnosis>> savedDiagnoses = new AtomicReference<>(List.of());
        AtomicReference<List<AgentRepairProposal>> savedRepairs = new AtomicReference<>(List.of());
        when(entityTemplate.insert(AgentHealthSignal.class).using(any(AgentHealthSignal.class))).thenAnswer(invocation -> {
            AgentHealthSignal item = invocation.getArgument(0);
            savedSignals.updateAndGet(items -> append(items, item));
            return Mono.just(item);
        });
        when(entityTemplate.insert(AgentDiagnosis.class).using(any(AgentDiagnosis.class))).thenAnswer(invocation -> {
            AgentDiagnosis item = invocation.getArgument(0);
            savedDiagnoses.updateAndGet(items -> append(items, item));
            return Mono.just(item);
        });
        when(entityTemplate.insert(AgentRepairProposal.class).using(any(AgentRepairProposal.class))).thenAnswer(invocation -> {
            AgentRepairProposal item = invocation.getArgument(0);
            savedRepairs.updateAndGet(items -> append(items, item));
            return Mono.just(item);
        });

        AgentDoctorApiDtos.RunHealthScanRequest request = new AgentDoctorApiDtos.RunHealthScanRequest(
                "root-cause-analyzer",
                "AGENT",
                "qa-agent-platform",
                Instant.parse("2026-07-03T07:00:00Z"),
                Instant.parse("2026-07-03T09:00:00Z"),
                true
        );

        StepVerifier.create(service.runScan(request))
                .assertNext(scan -> {
                    assertThat(scan.getId()).isEqualTo(UUID.nameUUIDFromBytes(
                            "doctor-scan:1".getBytes(StandardCharsets.UTF_8)));
                    assertThat(scan.getCreatedAt()).isEqualTo(Instant.parse("2026-07-03T12:00:00Z"));
                    assertThat(scan.getSignalCount()).isGreaterThanOrEqualTo(4);
                    assertThat(scan.getDiagnosisCount()).isGreaterThanOrEqualTo(3);
                    assertThat(scan.getScoreJson()).contains("overall");
                    assertThat(savedSignals.get()).extracting(AgentHealthSignal::getType)
                            .contains(
                                    HealthSignalType.TASK_FAILURE.name(),
                                    HealthSignalType.TOOL_LOOP.name(),
                                    HealthSignalType.TOOL_FAILURE.name(),
                                    HealthSignalType.POLICY_VIOLATION.name()
                            );
                    assertThat(savedDiagnoses.get()).extracting(AgentDiagnosis::getCategory)
                            .contains(DiagnosisCategory.TOOLING.name(), DiagnosisCategory.POLICY_APPROVAL.name());
                    assertThat(savedRepairs.get()).isNotEmpty();
                    assertThat(savedRepairs.get()).allMatch(AgentRepairProposal::isRequiresApproval);
                })
                .verifyComplete();
    }

    @Test
    void applyRepairRequiresApprovalBeforeSafeBoundaryStateChange() {
        UUID repairId = UUID.randomUUID();
        AgentRepairProposal repair = new AgentRepairProposal();
        repair.setId(repairId);
        repair.setDiagnosisId(UUID.randomUUID());
        repair.setStatus(RepairStatus.PROPOSED.name());
        repair.setRiskLevel(RepairRiskLevel.LOW.name());
        repair.setActionType(RepairActionType.RECHECK_TOOL_SCHEMA.name());
        repair.setRequiresApproval(true);
        when(repairRepository.findById(repairId)).thenReturn(Mono.just(repair));

        StepVerifier.create(service.applyRepair(repairId, "reviewer", "apply"))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(ResponseStatusException.class);
                    ResponseStatusException response = (ResponseStatusException) error;
                    assertThat(response.getStatusCode().value()).isEqualTo(422);
                    assertThat(response.getReason()).contains("requires approval");
                })
                .verify();
    }

    @Test
    void verifyDiagnosisRunsPostRepairScanAndComparesHealthScore() {
        UUID baselineScanId = UUID.randomUUID();
        UUID diagnosisId = UUID.randomUUID();
        AgentHealthScan baselineScan = scan(
                baselineScanId,
                0.55d,
                3,
                1,
                Instant.parse("2026-07-03T07:00:00Z"),
                Instant.parse("2026-07-03T09:00:00Z")
        );
        AgentDiagnosis diagnosis = new AgentDiagnosis();
        diagnosis.setId(diagnosisId);
        diagnosis.setScanId(baselineScanId);
        diagnosis.setStatus(DiagnosisStatus.REPAIR_APPLIED.name());
        diagnosis.setCategory(DiagnosisCategory.TOOLING.name());
        diagnosis.setSeverity(HealthSignalSeverity.ERROR.name());
        diagnosis.setCreatedAt(Instant.parse("2026-07-03T09:05:00Z"));
        diagnosis.setUpdatedAt(Instant.parse("2026-07-03T09:05:00Z"));
        CompletedRunEvidence cleanTrajectory = trajectory(false, 3, Instant.now(), List.of(
                Map.of("event", "evidence", "source", "post-repair verification")
        ));

        when(diagnosisRepository.findById(diagnosisId)).thenReturn(Mono.just(diagnosis));
        when(scanRepository.findById(baselineScanId)).thenReturn(Mono.just(baselineScan));
        when(diagnosisRepository.save(any(AgentDiagnosis.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(completedRunQuery.search(any())).thenReturn(Flux.just(cleanTrajectory));

        StepVerifier.create(service.verifyDiagnosis(diagnosisId, "reviewer", "verify after repair"))
                .assertNext(response -> {
                    assertThat(response.status()).isEqualTo(DiagnosisStatus.RESOLVED.name());
                    assertThat(response.baselineScanId()).isEqualTo(baselineScanId);
                    assertThat(response.verificationScanId()).isNotEqualTo(baselineScanId);
                    assertThat(response.baselineScoreOverall()).isEqualTo(0.55d);
                    assertThat(response.verificationScoreOverall()).isGreaterThan(0.90d);
                    assertThat(response.baselineSymptomCount()).isEqualTo(3);
                    assertThat(response.verificationSymptomCount()).isZero();
                })
                .verifyComplete();
    }

    @Test
    void verifyDiagnosisMarksRegressedWhenPostRepairScanAddsCriticalSymptoms() {
        UUID baselineScanId = UUID.randomUUID();
        UUID diagnosisId = UUID.randomUUID();
        AgentHealthScan baselineScan = scan(
                baselineScanId,
                0.85d,
                1,
                0,
                Instant.parse("2026-07-03T07:00:00Z"),
                Instant.parse("2026-07-03T09:00:00Z")
        );
        AgentDiagnosis diagnosis = new AgentDiagnosis();
        diagnosis.setId(diagnosisId);
        diagnosis.setScanId(baselineScanId);
        diagnosis.setStatus(DiagnosisStatus.REPAIR_APPLIED.name());
        diagnosis.setCategory(DiagnosisCategory.TOOLING.name());
        diagnosis.setSeverity(HealthSignalSeverity.ERROR.name());
        diagnosis.setCreatedAt(Instant.parse("2026-07-03T09:05:00Z"));
        diagnosis.setUpdatedAt(Instant.parse("2026-07-03T09:05:00Z"));
        CompletedRunEvidence failedTrajectory = trajectory(true, 42, Instant.now(), List.of(
                Map.of("capabilityName", "CALL_RAG", "event", "tool_failure", "message", "schema error"),
                Map.of("capabilityName", "CALL_RAG", "event", "tool_failure", "message", "schema error"),
                Map.of("capabilityName", "CALL_RAG", "event", "tool_failure", "message", "schema error"),
                Map.of("capabilityName", "CALL_RAG", "event", "tool_failure", "message", "schema error")
        ));

        when(diagnosisRepository.findById(diagnosisId)).thenReturn(Mono.just(diagnosis));
        when(scanRepository.findById(baselineScanId)).thenReturn(Mono.just(baselineScan));
        when(diagnosisRepository.save(any(AgentDiagnosis.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(completedRunQuery.search(any())).thenReturn(Flux.just(failedTrajectory));

        StepVerifier.create(service.verifyDiagnosis(diagnosisId, "reviewer", "verify after repair"))
                .assertNext(response -> {
                    assertThat(response.status()).isEqualTo(DiagnosisStatus.REGRESSED.name());
                    assertThat(response.baselineScanId()).isEqualTo(baselineScanId);
                    assertThat(response.verificationScanId()).isNotEqualTo(baselineScanId);
                    assertThat(response.baselineScoreOverall()).isEqualTo(0.85d);
                    assertThat(response.verificationScoreOverall()).isLessThan(0.85d);
                    assertThat(response.baselineSymptomCount()).isEqualTo(1);
                    assertThat(response.verificationSymptomCount()).isGreaterThan(1);
                })
                .verifyComplete();
    }

    private CompletedRunEvidence trajectory(
            boolean containsError,
            int eventCount,
            Instant createdAt,
            List<Map<String, Object>> trace
    ) {
        return new CompletedRunEvidence(
                UUID.randomUUID(),
                null,
                null,
                "AGENT",
                containsError ? "FAILED" : "SUCCESS",
                eventCount,
                "",
                containsError,
                "",
                "",
                createdAt,
                trace,
                "REAL",
                "VERIFIED",
                "a".repeat(64),
                false,
                true,
                null,
                null,
                Map.of()
        );
    }

    private AgentHealthScan scan(
            UUID scanId,
            double score,
            int symptomCount,
            int criticalCount,
            Instant windowStart,
            Instant windowEnd
    ) {
        AgentHealthScan scan = new AgentHealthScan();
        scan.setId(scanId);
        scan.setAgentId("root-cause-analyzer");
        scan.setRuntimeMode("AGENT");
        scan.setProjectId("qa-agent-platform");
        scan.setWindowStart(windowStart);
        scan.setWindowEnd(windowEnd);
        String scoreValue = Double.toString(score);
        scan.setScoreJson("""
                {
                  "reliability": %s,
                  "efficiency": %s,
                  "policyCompliance": %s,
                  "toolEffectiveness": %s,
                  "memoryQuality": %s,
                  "skillQuality": %s,
                  "evidenceQuality": %s,
                  "recoveryAbility": %s,
                  "overall": %s,
                  "reasons": ["baseline"]
                }
                """.formatted(scoreValue, scoreValue, scoreValue, scoreValue, scoreValue, scoreValue, scoreValue, scoreValue, scoreValue));
        scan.setSignalCount(symptomCount);
        scan.setSymptomCount(symptomCount);
        scan.setDiagnosisCount(symptomCount);
        scan.setCriticalCount(criticalCount);
        scan.setCreatedAt(windowEnd);
        return scan;
    }

    private <T> List<T> append(List<T> items, T item) {
        List<T> result = new ArrayList<>(items);
        result.add(item);
        return result;
    }
}
