package com.svedentsov.qa.orchestration.doctor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectory;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryRepository;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Описывает вложенный компонент Agent Doctor Service, используемый в контуре диагностики Agent Doctor.
 */
@Service
@RequiredArgsConstructor
public class AgentDoctorService {

    private final AgentHealthScanRepository scanRepository;
    private final AgentHealthSignalRepository signalRepository;
    private final AgentDiagnosisRepository diagnosisRepository;
    private final AgentRepairProposalRepository repairRepository;
    private final AgentDoctorAuditEventRepository auditRepository;
    private final AgentRuntimeTrajectoryRepository trajectoryRepository;
    private final AgentRuntimeTrajectoryService trajectoryService;
    private final AgentDoctorProperties properties;
    private final ObjectMapper objectMapper;
    private final R2dbcEntityTemplate entityTemplate;

    public Mono<AgentDoctorApiDtos.AgentDoctorDiagnostics> diagnostics() {
        Mono<Map<String, Long>> byStatus = Flux.fromArray(DiagnosisStatus.values())
                .flatMap(status -> diagnosisRepository.countByStatus(status.name()).defaultIfEmpty(0L)
                        .map(count -> Map.entry(status.name(), count)))
                .collectMap(Map.Entry::getKey, Map.Entry::getValue);
        Mono<Map<String, Long>> bySeverity = Flux.fromArray(HealthSignalSeverity.values())
                .flatMap(severity -> diagnosisRepository.countBySeverity(severity.name()).defaultIfEmpty(0L)
                        .map(count -> Map.entry(severity.name(), count)))
                .collectMap(Map.Entry::getKey, Map.Entry::getValue);
        Mono<Map<String, Long>> repairsByStatus = Flux.fromArray(RepairStatus.values())
                .flatMap(status -> repairRepository.countByStatus(status.name()).defaultIfEmpty(0L)
                        .map(count -> Map.entry(status.name(), count)))
                .collectMap(Map.Entry::getKey, Map.Entry::getValue);
        Mono<Optional<AgentDoctorApiDtos.ScanResponse>> lastScan = scanRepository.findAllByOrderByCreatedAtDesc()
                .next()
                .map(AgentDoctorApiDtos.ScanResponse::from)
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
        return Mono.zip(
                        scanRepository.count().defaultIfEmpty(0L),
                        diagnosisRepository.count().defaultIfEmpty(0L),
                        byStatus,
                        bySeverity,
                        repairsByStatus,
                        lastScan
                )
                .map(tuple -> new AgentDoctorApiDtos.AgentDoctorDiagnostics(
                        properties.isEnabled(),
                        properties.isScheduledScansEnabled(),
                        properties.isRepairProposalsEnabled(),
                        properties.isAutoVerifyEnabled(),
                        tuple.getT1(),
                        tuple.getT2(),
                        tuple.getT3(),
                        tuple.getT4(),
                        tuple.getT5(),
                        tuple.getT6().orElse(null),
                        Instant.now()
                ));
    }

    public Flux<AgentHealthScan> listScans(String agentId, String projectId, int limit) {
        ensureEnabled();
        int safeLimit = Math.max(1, Math.min(limit, 200));
        Flux<AgentHealthScan> source;
        if (hasText(agentId)) {
            source = scanRepository.findByAgentIdOrderByCreatedAtDesc(agentId.trim());
        } else if (hasText(projectId)) {
            source = scanRepository.findByProjectIdOrderByCreatedAtDesc(projectId.trim());
        } else {
            source = scanRepository.findAllByOrderByCreatedAtDesc();
        }
        return source.take(safeLimit);
    }

    public Mono<AgentDoctorApiDtos.ScanDetailResponse> scanDetail(UUID scanId) {
        ensureEnabled();
        return getScan(scanId).flatMap(scan -> Mono.zip(
                        signalRepository.findByScanIdOrderByObservedAtDesc(scanId)
                                .map(AgentDoctorApiDtos.SignalResponse::from)
                                .collectList(),
                        diagnosisRepository.findByScanIdOrderByCreatedAtDesc(scanId)
                                .flatMap(this::diagnosisResponse)
                                .collectList()
                )
                .map(tuple -> new AgentDoctorApiDtos.ScanDetailResponse(
                        AgentDoctorApiDtos.ScanResponse.from(scan),
                        tuple.getT1(),
                        tuple.getT2()
                )));
    }

    public Flux<AgentDoctorApiDtos.DiagnosisResponse> diagnoses(DiagnosisStatus status, int limit) {
        ensureEnabled();
        int safeLimit = Math.max(1, Math.min(limit, 200));
        Flux<AgentDiagnosis> source = status == null
                ? diagnosisRepository.findAllByOrderByUpdatedAtDesc()
                : diagnosisRepository.findByStatusOrderByUpdatedAtDesc(status.name());
        return source.take(safeLimit).flatMap(this::diagnosisResponse);
    }

    public Mono<AgentDoctorApiDtos.DiagnosisResponse> diagnosisDetail(UUID diagnosisId) {
        ensureEnabled();
        return getDiagnosis(diagnosisId).flatMap(this::diagnosisResponse);
    }

    public Mono<AgentHealthScan> runScan(AgentDoctorApiDtos.RunHealthScanRequest request) {
        ensureEnabled();
        AgentDoctorApiDtos.RunHealthScanRequest safe = normalize(request);
        return trajectoryRepository.findAll()
                .filter(trajectory -> matchesWindow(trajectory, safe.windowStart(), safe.windowEnd()))
                .filter(trajectory -> !hasText(safe.runtimeMode())
                        || safe.runtimeMode().equalsIgnoreCase(nullToValue(trajectory.getInteractionMode(), "")))
                .sort(Comparator.comparing(AgentRuntimeTrajectory::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .take(Math.max(1, properties.getMaxTrajectoriesPerScan()))
                .collectList()
                .flatMap(trajectories -> persistScan(safe, trajectories));
    }

    public Mono<AgentDoctorApiDtos.DiagnosisResponse> dismissDiagnosis(
            UUID diagnosisId,
            AgentDoctorApiDtos.DismissDiagnosisRequest request
    ) {
        ensureEnabled();
        AgentDoctorApiDtos.DismissDiagnosisRequest safe = request == null
                ? new AgentDoctorApiDtos.DismissDiagnosisRequest("ui-reviewer", "")
                : request;
        requireReason(safe.reason(), "dismiss reason is required");
        return getDiagnosis(diagnosisId).flatMap(diagnosis -> {
            diagnosis.setStatus(DiagnosisStatus.DISMISSED.name());
            diagnosis.setUpdatedAt(Instant.now());
            return diagnosisRepository.save(diagnosis)
                    .flatMap(saved -> audit(null, saved.getId(), null, "diagnosis_dismissed", safe.reviewer(), safe.reason(), Map.of())
                            .thenReturn(saved))
                    .flatMap(this::diagnosisResponse);
        });
    }

    public Mono<AgentDoctorApiDtos.RepairProposalResponse> reviewRepair(
            UUID repairId,
            AgentDoctorApiDtos.ReviewRepairRequest request
    ) {
        ensureEnabled();
        if (request == null || request.decision() == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "review decision is required"));
        }
        requireReason(request.reason(), "review reason is required");
        return getRepair(repairId).flatMap(repair -> {
            if (RepairStatus.APPLIED.name().equals(repair.getStatus())) {
                return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "repair is already applied"));
            }
            RepairStatus status = request.decision() == RepairReviewDecision.APPROVE
                    ? RepairStatus.APPROVED
                    : RepairStatus.REJECTED;
            repair.setStatus(status.name());
            repair.setReviewedBy(redact(request.reviewer()));
            repair.setReviewReason(redact(request.reason()));
            repair.setReviewedAt(Instant.now());
            return repairRepository.save(repair)
                    .flatMap(saved -> updateDiagnosisAfterRepairReview(saved)
                            .then(audit(null, saved.getDiagnosisId(), saved.getId(), "repair_" + status.name().toLowerCase(Locale.ROOT), request.reviewer(), request.reason(), Map.of(
                                    "decision", request.decision().name()
                            )))
                            .thenReturn(saved))
                    .map(AgentDoctorApiDtos.RepairProposalResponse::from);
        });
    }

    public Mono<AgentDoctorApiDtos.RepairProposalResponse> applyRepair(UUID repairId, String actor, String reason) {
        ensureEnabled();
        requireReason(reason, "apply reason is required");
        return getRepair(repairId).flatMap(repair -> {
            if (RepairRiskLevel.BLOCKED.name().equals(repair.getRiskLevel())) {
                return Mono.error(new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "repair is blocked by risk policy"));
            }
            if (repair.isRequiresApproval() && !RepairStatus.APPROVED.name().equals(repair.getStatus())) {
                return Mono.error(new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "repair requires approval before apply"));
            }
            if (RepairStatus.APPLIED.name().equals(repair.getStatus())) {
                return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "repair is already applied"));
            }
            repair.setStatus(RepairStatus.APPLIED.name());
            repair.setAppliedAt(Instant.now());
            return repairRepository.save(repair)
                    .flatMap(saved -> getDiagnosis(saved.getDiagnosisId())
                            .flatMap(diagnosis -> {
                                diagnosis.setStatus(DiagnosisStatus.REPAIR_APPLIED.name());
                                diagnosis.setUpdatedAt(Instant.now());
                                return diagnosisRepository.save(diagnosis);
                            })
                            .then(audit(null, saved.getDiagnosisId(), saved.getId(), "repair_applied", actor, reason, Map.of(
                                    "actionType", saved.getActionType(),
                                    "safeBoundary", true
                            )))
                            .thenReturn(saved))
                    .map(AgentDoctorApiDtos.RepairProposalResponse::from);
        });
    }

    public Mono<AgentDoctorApiDtos.VerificationResponse> verifyDiagnosis(UUID diagnosisId, String actor, String reason) {
        ensureEnabled();
        requireReason(reason, "verify reason is required");
        return getDiagnosis(diagnosisId)
                .zipWhen(diagnosis -> getScan(diagnosis.getScanId()))
                .flatMap(tuple -> {
                    AgentDiagnosis diagnosis = tuple.getT1();
                    AgentHealthScan baselineScan = tuple.getT2();
                    diagnosis.setStatus(DiagnosisStatus.VERIFYING.name());
                    diagnosis.setUpdatedAt(Instant.now());
                    return diagnosisRepository.save(diagnosis)
                            .then(runVerificationScan(baselineScan))
                            .flatMap(verificationScan -> {
                                double baselineScore = scoreOverall(baselineScan);
                                double verificationScore = scoreOverall(verificationScan);
                                DiagnosisStatus status = verificationStatus(baselineScan, verificationScan, baselineScore, verificationScore);
                                diagnosis.setStatus(status.name());
                                diagnosis.setUpdatedAt(Instant.now());
                                return diagnosisRepository.save(diagnosis)
                                        .flatMap(saved -> audit(verificationScan.getId(), saved.getId(), null, "diagnosis_verified", actor, reason, Map.of(
                                                "baselineScanId", baselineScan.getId().toString(),
                                                "verificationScanId", verificationScan.getId().toString(),
                                                "baselineScoreOverall", baselineScore,
                                                "verificationScoreOverall", verificationScore,
                                                "baselineSymptomCount", baselineScan.getSymptomCount(),
                                                "verificationSymptomCount", verificationScan.getSymptomCount(),
                                                "status", status.name()
                                        )).thenReturn(new AgentDoctorApiDtos.VerificationResponse(
                                                saved.getId(),
                                                saved.getStatus(),
                                                verificationScore,
                                                baselineScan.getId(),
                                                verificationScan.getId(),
                                                baselineScore,
                                                verificationScore,
                                                baselineScan.getSymptomCount(),
                                                verificationScan.getSymptomCount(),
                                                saved.getUpdatedAt()
                                        )));
                            });
                });
    }

    private Mono<AgentHealthScan> runVerificationScan(AgentHealthScan baselineScan) {
        Instant baselineStart = baselineScan.getWindowStart();
        Instant baselineEnd = baselineScan.getWindowEnd();
        long lookbackSeconds = baselineStart == null || baselineEnd == null || !baselineStart.isBefore(baselineEnd)
                ? properties.getDefaultLookbackHours() * 3_600L
                : Math.max(3_600L, baselineEnd.getEpochSecond() - baselineStart.getEpochSecond());
        Instant end = Instant.now();
        Instant start = end.minusSeconds(lookbackSeconds);
        return runScan(new AgentDoctorApiDtos.RunHealthScanRequest(
                baselineScan.getAgentId(),
                baselineScan.getRuntimeMode(),
                baselineScan.getProjectId(),
                start,
                end,
                false
        ));
    }

    private DiagnosisStatus verificationStatus(
            AgentHealthScan baselineScan,
            AgentHealthScan verificationScan,
            double baselineScore,
            double verificationScore
    ) {
        double scoreDelta = verificationScore - baselineScore;
        int symptomDelta = baselineScan.getSymptomCount() - verificationScan.getSymptomCount();
        if (verificationScore >= 0.80d && verificationScan.getCriticalCount() == 0 && symptomDelta >= 0) {
            return DiagnosisStatus.RESOLVED;
        }
        if (scoreDelta >= 0.05d || symptomDelta > 0 && scoreDelta >= -0.02d) {
            return DiagnosisStatus.PARTIALLY_RESOLVED;
        }
        return DiagnosisStatus.REGRESSED;
    }

    private double scoreOverall(AgentHealthScan scan) {
        return AgentDoctorApiDtos.HealthScoreResponse.from(
                AgentDoctorJson.parseObject(scan.getScoreJson(), objectMapper)
        ).overall();
    }

    private Mono<Void> updateDiagnosisAfterRepairReview(AgentRepairProposal repair) {
        if (!RepairStatus.APPROVED.name().equals(repair.getStatus())) {
            return Mono.empty();
        }
        return getDiagnosis(repair.getDiagnosisId())
                .flatMap(diagnosis -> {
                    diagnosis.setStatus(DiagnosisStatus.REPAIR_APPROVED.name());
                    diagnosis.setUpdatedAt(Instant.now());
                    return diagnosisRepository.save(diagnosis).then();
                });
    }

    private Mono<AgentDoctorApiDtos.DiagnosisResponse> diagnosisResponse(AgentDiagnosis diagnosis) {
        Mono<List<AgentRepairProposal>> repairs = repairRepository.findByDiagnosisIdOrderByCreatedAtDesc(diagnosis.getId())
                .collectList();
        Mono<Optional<AgentDoctorApiDtos.VerificationResponse>> latestVerification = auditRepository
                .findByDiagnosisIdOrderByCreatedAtDesc(diagnosis.getId())
                .filter(event -> "diagnosis_verified".equals(event.getEventType()))
                .next()
                .map(event -> AgentDoctorApiDtos.verificationFrom(diagnosis, event))
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
        return Mono.zip(repairs, latestVerification)
                .map(tuple -> AgentDoctorApiDtos.DiagnosisResponse.from(
                        diagnosis,
                        tuple.getT1(),
                        tuple.getT2().orElse(null)
                ));
    }

    private Mono<AgentHealthScan> persistScan(
            AgentDoctorApiDtos.RunHealthScanRequest request,
            List<AgentRuntimeTrajectory> trajectories
    ) {
        UUID scanId = UUID.randomUUID();
        List<AgentHealthSignal> signals = trajectories.stream()
                .flatMap(trajectory -> signalsFromTrajectory(scanId, request, trajectory).stream())
                .toList();
        List<SymptomDraft> symptoms = symptoms(signals);
        HealthScore score = score(signals, symptoms, trajectories.size());
        List<AgentDiagnosis> diagnoses = diagnoses(scanId, symptoms, signals, Boolean.TRUE.equals(request.includeRepairProposals()));
        List<AgentRepairProposal> repairs = diagnoses.stream()
                .flatMap(diagnosis -> repairProposals(diagnosis, Boolean.TRUE.equals(request.includeRepairProposals())).stream())
                .toList();

        AgentHealthScan scan = new AgentHealthScan();
        scan.setId(scanId);
        scan.setAgentId(request.agentId());
        scan.setRuntimeMode(request.runtimeMode());
        scan.setProjectId(request.projectId());
        scan.setWindowStart(request.windowStart());
        scan.setWindowEnd(request.windowEnd());
        scan.setScoreJson(AgentDoctorJson.toJson(score.toMap(), objectMapper));
        scan.setSignalCount(signals.size());
        scan.setSymptomCount(symptoms.size());
        scan.setDiagnosisCount(diagnoses.size());
        scan.setCriticalCount((int) diagnoses.stream().filter(d -> HealthSignalSeverity.CRITICAL.name().equals(d.getSeverity())).count());
        scan.setCreatedAt(Instant.now());

        return entityTemplate.insert(AgentHealthScan.class).using(scan)
                .thenMany(Flux.fromIterable(signals)
                        .concatMap(signal -> entityTemplate.insert(AgentHealthSignal.class).using(signal)))
                .thenMany(Flux.fromIterable(diagnoses)
                        .concatMap(diagnosis -> entityTemplate.insert(AgentDiagnosis.class).using(diagnosis)))
                .thenMany(Flux.fromIterable(repairs)
                        .concatMap(repair -> entityTemplate.insert(AgentRepairProposal.class).using(repair)))
                .then(audit(scan.getId(), null, null, "scan_completed", "agent-doctor", "", Map.of(
                        "signals", signals.size(),
                        "diagnoses", diagnoses.size(),
                        "repairs", repairs.size()
                )))
                .thenReturn(scan);
    }

    private List<AgentHealthSignal> signalsFromTrajectory(
            UUID scanId,
            AgentDoctorApiDtos.RunHealthScanRequest request,
            AgentRuntimeTrajectory trajectory
    ) {
        List<AgentHealthSignal> signals = new ArrayList<>();
        List<Map<String, Object>> trace = trajectoryService.parseTrace(trajectory);
        String traceText = normalize(trace.toString());
        Map<String, Object> measurements = Map.of(
                "trajectoryId", trajectory.getId() == null ? "" : trajectory.getId().toString(),
                "eventCount", trajectory.getEventCount(),
                "containsError", trajectory.isContainsError(),
                "status", nullToValue(trajectory.getStatus(), "")
        );
        List<Map<String, Object>> evidence = List.of(evidence(
                "RUNTIME_TRAJECTORY",
                "trajectory:" + trajectory.getId(),
                "Runtime trajectory " + shortId(trajectory.getId()) + " status=" + nullToValue(trajectory.getStatus(), "unknown")
        ));
        if (trajectory.isContainsError() || containsAny(traceText, "error", "failed", "exception", "rollback")) {
            signals.add(signal(scanId, request, HealthSignalType.TASK_FAILURE, HealthSignalSeverity.ERROR,
                    "Runtime trajectory ended with failure evidence",
                    "The trajectory contains error/failure markers and should be triaged before reuse.",
                    measurements, evidence, trajectory.getCreatedAt()));
        }
        if (containsAny(traceText, "tool_failure", "unsupported", "timeout", "schema", "malformed", "repaircode")) {
            signals.add(signal(scanId, request, HealthSignalType.TOOL_FAILURE, HealthSignalSeverity.WARNING,
                    "Tool or planner repair signal detected",
                    "Trace contains tool failure, schema mismatch or planner repair markers.",
                    measurements, evidence, trajectory.getCreatedAt()));
        }
        if (trajectory.getEventCount() >= properties.getTokenBloatEventThreshold()) {
            signals.add(signal(scanId, request, HealthSignalType.TOKEN_BLOAT, HealthSignalSeverity.WARNING,
                    "Runtime trace is above event-count baseline",
                    "High event count can indicate bloated context, repeated retries or expensive planning.",
                    measurements, evidence, trajectory.getCreatedAt()));
        }
        if (maxRepeatedEvent(trace) >= properties.getLoopSignalThreshold()) {
            signals.add(signal(scanId, request, HealthSignalType.TOOL_LOOP, HealthSignalSeverity.ERROR,
                    "Repeated runtime event pattern detected",
                    "The same runtime event/capability repeats above the configured loop threshold.",
                    measurements, evidence, trajectory.getCreatedAt()));
        }
        if (!containsAny(traceText, "evidence", "reference", "citation", "source")) {
            signals.add(signal(scanId, request, HealthSignalType.LOW_EVIDENCE, HealthSignalSeverity.WARNING,
                    "Trace has weak evidence markers",
                    "Doctor did not find evidence/reference/citation markers in the trace summary.",
                    measurements, evidence, trajectory.getCreatedAt()));
        }
        if (containsAny(traceText, "policy_violation", "prompt_boundary", "approval denied", "blocked by policy")) {
            signals.add(signal(scanId, request, HealthSignalType.POLICY_VIOLATION, HealthSignalSeverity.ERROR,
                    "Policy or prompt-boundary issue detected",
                    "Trace contains policy, approval or prompt-boundary violation markers.",
                    measurements, evidence, trajectory.getCreatedAt()));
        }
        if (containsAny(traceText, "stale memory", "memory_stale", "retrieval_error", "contradicted memory")) {
            signals.add(signal(scanId, request, HealthSignalType.MEMORY_STALE, HealthSignalSeverity.WARNING,
                    "Experience memory quality issue detected",
                    "Trace contains stale, contradicted or failed memory retrieval markers.",
                    measurements, evidence, trajectory.getCreatedAt()));
        }
        if (containsAny(traceText, "model_provider_error", "provider unavailable", "content_policy_block")) {
            signals.add(signal(scanId, request, HealthSignalType.MODEL_PROVIDER_ERROR, HealthSignalSeverity.ERROR,
                    "Model provider degradation detected",
                    "Trace contains provider error or deterministic content-policy block markers.",
                    measurements, evidence, trajectory.getCreatedAt()));
        }
        return signals;
    }

    private List<SymptomDraft> symptoms(List<AgentHealthSignal> signals) {
        Map<String, List<AgentHealthSignal>> byType = signals.stream()
                .collect(Collectors.groupingBy(AgentHealthSignal::getType, LinkedHashMap::new, Collectors.toList()));
        List<SymptomDraft> result = new ArrayList<>();
        byType.forEach((type, grouped) -> {
            HealthSignalType signalType = safeSignalType(type);
            SymptomType symptomType = symptomType(signalType);
            HealthSignalSeverity severity = highestSeverity(grouped.stream().map(signal -> safeSeverity(signal.getSeverity())).toList());
            double confidence = Math.min(0.95d, 0.58d + grouped.size() * 0.08d);
            result.add(new SymptomDraft(
                    UUID.randomUUID(),
                    symptomType,
                    severity,
                    description(signalType, grouped.size()),
                    grouped.stream().map(AgentHealthSignal::getId).toList(),
                    confidence,
                    List.of("signals:" + grouped.size(), "type:" + signalType.name())
            ));
        });
        return result;
    }

    private HealthScore score(List<AgentHealthSignal> signals, List<SymptomDraft> symptoms, int trajectoryCount) {
        long failures = signals.stream().filter(signal -> HealthSignalType.TASK_FAILURE.name().equals(signal.getType())).count();
        long tooling = signals.stream().filter(signal -> signal.getType().startsWith("TOOL")).count();
        long policy = signals.stream().filter(signal -> HealthSignalType.POLICY_VIOLATION.name().equals(signal.getType())).count();
        long memory = signals.stream().filter(signal -> HealthSignalType.MEMORY_STALE.name().equals(signal.getType())).count();
        long evidence = signals.stream().filter(signal -> HealthSignalType.LOW_EVIDENCE.name().equals(signal.getType())).count();
        long bloat = signals.stream().filter(signal -> HealthSignalType.TOKEN_BLOAT.name().equals(signal.getType())).count();
        double denominator = Math.max(1, trajectoryCount);
        double reliability = clamp(1.0d - failures / denominator);
        double toolEffectiveness = clamp(1.0d - tooling / denominator);
        double policyCompliance = clamp(1.0d - policy / denominator);
        double memoryQuality = clamp(1.0d - memory / denominator);
        double evidenceQuality = clamp(1.0d - evidence / denominator);
        double efficiency = clamp(1.0d - bloat / denominator);
        double skillQuality = 1.0d;
        double recoveryAbility = signals.isEmpty() ? 1.0d : clamp(0.85d - Math.max(0, symptoms.size() - 1) * 0.06d);
        double overall = (reliability + efficiency + policyCompliance + toolEffectiveness + memoryQuality
                + skillQuality + evidenceQuality + recoveryAbility) / 8.0d;
        List<String> reasons = new ArrayList<>();
        if (signals.isEmpty()) {
            reasons.add("no_health_signals_detected");
        } else {
            reasons.add("signals:" + signals.size());
            symptoms.stream().map(symptom -> symptom.type().name().toLowerCase(Locale.ROOT)).forEach(reasons::add);
        }
        return new HealthScore(reliability, efficiency, policyCompliance, toolEffectiveness, memoryQuality,
                skillQuality, evidenceQuality, recoveryAbility, overall, reasons);
    }

    private List<AgentDiagnosis> diagnoses(
            UUID scanId,
            List<SymptomDraft> symptoms,
            List<AgentHealthSignal> signals,
            boolean includeRepairProposals
    ) {
        Map<DiagnosisCategory, List<SymptomDraft>> byCategory = symptoms.stream()
                .collect(Collectors.groupingBy(symptom -> category(symptom.type()), LinkedHashMap::new, Collectors.toList()));
        List<Map<String, Object>> allEvidence = signals.stream()
                .flatMap(signal -> AgentDoctorJson.parseMapList(signal.getEvidenceJson(), objectMapper).stream())
                .distinct()
                .toList();
        Instant now = Instant.now();
        List<AgentDiagnosis> result = new ArrayList<>();
        byCategory.forEach((category, grouped) -> {
            HealthSignalSeverity severity = highestSeverity(grouped.stream().map(SymptomDraft::severity).toList());
            AgentDiagnosis diagnosis = new AgentDiagnosis();
            diagnosis.setId(UUID.randomUUID());
            diagnosis.setScanId(scanId);
            diagnosis.setStatus(severity == HealthSignalSeverity.CRITICAL ? DiagnosisStatus.REVIEW_REQUIRED.name() : DiagnosisStatus.OPEN.name());
            diagnosis.setCategory(category.name());
            diagnosis.setSeverity(severity.name());
            diagnosis.setTitle(title(category));
            diagnosis.setExplanation(explanation(category, grouped));
            diagnosis.setSymptomsJson(AgentDoctorJson.toJson(grouped.stream().map(SymptomDraft::toMap).toList(), objectMapper));
            diagnosis.setProbableCausesJson(AgentDoctorJson.toJson(probableCauses(category), objectMapper));
            diagnosis.setEvidenceJson(AgentDoctorJson.toJson(allEvidence, objectMapper));
            diagnosis.setConfidence(Math.min(0.95d, grouped.stream().mapToDouble(SymptomDraft::confidence).average().orElse(0.6d)
                    + (includeRepairProposals ? 0.02d : 0.0d)));
            diagnosis.setCreatedAt(now);
            diagnosis.setUpdatedAt(now);
            result.add(diagnosis);
        });
        return result;
    }

    private List<AgentRepairProposal> repairProposals(AgentDiagnosis diagnosis, boolean includeRepairProposals) {
        if (!includeRepairProposals || !properties.isRepairProposalsEnabled()) {
            return List.of();
        }
        DiagnosisCategory category = safeCategory(diagnosis.getCategory());
        RepairActionType actionType = switch (category) {
            case MEMORY -> RepairActionType.REVIEW_MEMORY_SCOPE;
            case TOOLING -> RepairActionType.RECHECK_TOOL_SCHEMA;
            case POLICY_APPROVAL, RUNTIME_MODE, PROMPT_BOUNDARY -> RepairActionType.TUNE_RUNTIME_MODE;
            case EVIDENCE_GATHERING -> RepairActionType.ADD_EVIDENCE_CHECK;
            case SKILL -> RepairActionType.OPEN_SKILL_CURATOR_PROPOSAL;
            default -> RepairActionType.OPEN_INVESTIGATION_TASK;
        };
        RepairRiskLevel risk = switch (category) {
            case POLICY_APPROVAL, RUNTIME_MODE, PROMPT_BOUNDARY, SKILL -> RepairRiskLevel.MEDIUM;
            case MODEL_PROVIDER -> RepairRiskLevel.HIGH;
            default -> RepairRiskLevel.LOW;
        };
        AgentRepairProposal repair = new AgentRepairProposal();
        repair.setId(UUID.randomUUID());
        repair.setDiagnosisId(diagnosis.getId());
        repair.setStatus(RepairStatus.PROPOSED.name());
        repair.setActionType(actionType.name());
        repair.setRiskLevel(risk.name());
        repair.setTitle(repairTitle(actionType));
        repair.setDescription("Route remediation through the existing safe workflow; Doctor records audit state only.");
        repair.setParametersJson(AgentDoctorJson.toJson(Map.of(
                "category", category.name(),
                "diagnosisId", diagnosis.getId().toString()
        ), objectMapper));
        repair.setExpectedEffectsJson(AgentDoctorJson.toJson(List.of(
                "Reduce repeated health signals",
                "Improve evidence-backed runtime behavior"
        ), objectMapper));
        repair.setVerificationStepsJson(AgentDoctorJson.toJson(List.of(
                "Run Doctor scan again",
                "Compare health score and symptom count"
        ), objectMapper));
        repair.setRequiresApproval(true);
        repair.setCreatedAt(Instant.now());
        return List.of(repair);
    }

    private AgentHealthSignal signal(
            UUID scanId,
            AgentDoctorApiDtos.RunHealthScanRequest request,
            HealthSignalType type,
            HealthSignalSeverity severity,
            String title,
            String summary,
            Map<String, Object> measurements,
            List<Map<String, Object>> evidence,
            Instant observedAt
    ) {
        AgentHealthSignal signal = new AgentHealthSignal();
        signal.setId(UUID.randomUUID());
        signal.setScanId(scanId);
        signal.setAgentId(request.agentId());
        signal.setRuntimeMode(request.runtimeMode());
        signal.setType(type.name());
        signal.setSeverity(severity.name());
        signal.setTitle(redact(title));
        signal.setSummary(redact(summary));
        signal.setMeasurementsJson(AgentDoctorJson.toJson(measurements, objectMapper));
        signal.setEvidenceJson(AgentDoctorJson.toJson(evidence, objectMapper));
        signal.setObservedAt(observedAt == null ? Instant.now() : observedAt);
        return signal;
    }

    private AgentDoctorApiDtos.RunHealthScanRequest normalize(AgentDoctorApiDtos.RunHealthScanRequest request) {
        Instant end = request == null || request.windowEnd() == null ? Instant.now() : request.windowEnd();
        Instant start = request == null || request.windowStart() == null
                ? end.minus(properties.getDefaultLookbackHours(), ChronoUnit.HOURS)
                : request.windowStart();
        if (!start.isBefore(end)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "windowStart must be before windowEnd");
        }
        return new AgentDoctorApiDtos.RunHealthScanRequest(
                firstNonBlank(request == null ? null : request.agentId(), "all-agents"),
                trimToNull(request == null ? null : request.runtimeMode()),
                firstNonBlank(request == null ? null : request.projectId(), "qa-agent-platform"),
                start,
                end,
                request == null || request.includeRepairProposals() == null || request.includeRepairProposals()
        );
    }

    private Mono<AgentHealthScan> getScan(UUID scanId) {
        if (scanId == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "scanId is required"));
        }
        return scanRepository.findById(scanId)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Health scan not found: " + scanId)));
    }

    private Mono<AgentDiagnosis> getDiagnosis(UUID diagnosisId) {
        if (diagnosisId == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "diagnosisId is required"));
        }
        return diagnosisRepository.findById(diagnosisId)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Diagnosis not found: " + diagnosisId)));
    }

    private Mono<AgentRepairProposal> getRepair(UUID repairId) {
        if (repairId == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "repairId is required"));
        }
        return repairRepository.findById(repairId)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Repair proposal not found: " + repairId)));
    }

    private Mono<AgentDoctorAuditEvent> audit(
            UUID scanId,
            UUID diagnosisId,
            UUID repairId,
            String eventType,
            String actor,
            String reason,
            Map<String, Object> details
    ) {
        AgentDoctorAuditEvent event = new AgentDoctorAuditEvent();
        event.setId(UUID.randomUUID());
        event.setScanId(scanId);
        event.setDiagnosisId(diagnosisId);
        event.setRepairId(repairId);
        event.setEventType(eventType);
        event.setActor(redact(actor));
        event.setReason(redact(reason));
        event.setDetailsJson(AgentDoctorJson.toJson(details, objectMapper));
        event.setCreatedAt(Instant.now());
        return entityTemplate.insert(AgentDoctorAuditEvent.class).using(event);
    }

    private boolean matchesWindow(AgentRuntimeTrajectory trajectory, Instant start, Instant end) {
        Instant createdAt = trajectory.getCreatedAt();
        return createdAt != null && !createdAt.isBefore(start) && !createdAt.isAfter(end);
    }

    private int maxRepeatedEvent(List<Map<String, Object>> trace) {
        if (trace == null || trace.isEmpty()) {
            return 0;
        }
        return trace.stream()
                .map(this::eventKey)
                .filter(this::hasText)
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()))
                .values()
                .stream()
                .mapToInt(Long::intValue)
                .max()
                .orElse(0);
    }

    private String eventKey(Map<String, Object> item) {
        return firstNonBlank(
                stringValue(item.get("capabilityName")),
                stringValue(item.get("event")),
                stringValue(item.get("name")),
                stringValue(item.get("type"))
        );
    }

    private Map<String, Object> evidence(String kind, String ref, String summary) {
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("kind", kind);
        evidence.put("ref", ref);
        evidence.put("summary", redact(summary));
        return evidence;
    }

    private SymptomType symptomType(HealthSignalType type) {
        return switch (type) {
            case TOOL_LOOP -> SymptomType.TOOL_LOOP;
            case TOOL_FAILURE, CAPABILITY_MISMATCH -> SymptomType.TOOL_ERROR;
            case LOW_EVIDENCE -> SymptomType.LOW_EVIDENCE;
            case MEMORY_STALE -> SymptomType.STALE_MEMORY;
            case POLICY_VIOLATION, APPROVAL_FRICTION -> SymptomType.POLICY_FRICTION;
            case LATENCY_SPIKE, TOKEN_BLOAT -> SymptomType.TOKEN_OR_LATENCY_BLOAT;
            case MODEL_PROVIDER_ERROR -> SymptomType.MODEL_PROVIDER_DEGRADATION;
            default -> SymptomType.REPEATED_FAILURE;
        };
    }

    private DiagnosisCategory category(SymptomType type) {
        return switch (type) {
            case TOOL_LOOP, TOOL_ERROR -> DiagnosisCategory.TOOLING;
            case STALE_MEMORY -> DiagnosisCategory.MEMORY;
            case POLICY_FRICTION -> DiagnosisCategory.POLICY_APPROVAL;
            case LOW_EVIDENCE -> DiagnosisCategory.EVIDENCE_GATHERING;
            case MODEL_PROVIDER_DEGRADATION -> DiagnosisCategory.MODEL_PROVIDER;
            case TOKEN_OR_LATENCY_BLOAT -> DiagnosisCategory.WORKFLOW_DESIGN;
            default -> DiagnosisCategory.WORKFLOW_DESIGN;
        };
    }

    private String description(HealthSignalType type, int count) {
        return switch (type) {
            case TOOL_LOOP -> "Repeated tool/runtime event pattern appears in " + count + " signal(s).";
            case TOOL_FAILURE -> "Tool failure or planner repair markers appear in " + count + " signal(s).";
            case LOW_EVIDENCE -> "Low evidence markers appear in " + count + " trajectory signal(s).";
            case MEMORY_STALE -> "Memory quality issue appears in " + count + " signal(s).";
            case POLICY_VIOLATION -> "Policy or approval violation appears in " + count + " signal(s).";
            default -> "Runtime health signal " + type.name() + " appears " + count + " time(s).";
        };
    }

    private String title(DiagnosisCategory category) {
        return switch (category) {
            case TOOLING -> "Runtime tooling is producing repair or loop symptoms";
            case MEMORY -> "Experience memory quality needs review";
            case POLICY_APPROVAL -> "Policy or approval boundary is creating unhealthy runtime behavior";
            case EVIDENCE_GATHERING -> "Agent decisions have weak evidence support";
            case MODEL_PROVIDER -> "Model provider health is affecting runtime";
            default -> "Agent workflow health needs review";
        };
    }

    private String explanation(DiagnosisCategory category, List<SymptomDraft> symptoms) {
        return title(category) + ". Symptoms: " + symptoms.stream()
                .map(SymptomDraft::description)
                .collect(Collectors.joining(" "));
    }

    private List<String> probableCauses(DiagnosisCategory category) {
        return switch (category) {
            case TOOLING -> List.of("tool schema mismatch", "capability unavailable", "planner retries without progress");
            case MEMORY -> List.of("stale experience record", "memory scope too broad", "contradicted context");
            case POLICY_APPROVAL -> List.of("runtime mode policy mismatch", "approval friction", "prompt boundary violation");
            case EVIDENCE_GATHERING -> List.of("missing citations", "context references not used", "workflow does not force verification");
            case MODEL_PROVIDER -> List.of("provider unavailable", "model refusal", "provider transcript repair");
            default -> List.of("workflow design issue", "task decomposition too broad", "insufficient recovery path");
        };
    }

    private String repairTitle(RepairActionType actionType) {
        return switch (actionType) {
            case REVIEW_MEMORY_SCOPE -> "Review memory scope and stale records";
            case RECHECK_TOOL_SCHEMA -> "Recheck tool schema and capability health";
            case TUNE_RUNTIME_MODE -> "Review runtime mode and approval policy";
            case ADD_EVIDENCE_CHECK -> "Add explicit evidence check";
            case OPEN_SKILL_CURATOR_PROPOSAL -> "Open skill curator proposal";
            case MARK_MEMORY_STALE -> "Mark memory stale";
            default -> "Open investigation task";
        };
    }

    private HealthSignalSeverity highestSeverity(List<HealthSignalSeverity> severities) {
        return severities.stream()
                .max(Comparator.comparingInt(this::severityRank))
                .orElse(HealthSignalSeverity.INFO);
    }

    private int severityRank(HealthSignalSeverity severity) {
        return switch (severity) {
            case CRITICAL -> 4;
            case ERROR -> 3;
            case WARNING -> 2;
            default -> 1;
        };
    }

    private HealthSignalType safeSignalType(String type) {
        try {
            return HealthSignalType.valueOf(type);
        } catch (IllegalArgumentException | NullPointerException ignored) {
            return HealthSignalType.TASK_FAILURE;
        }
    }

    private HealthSignalSeverity safeSeverity(String severity) {
        try {
            return HealthSignalSeverity.valueOf(severity);
        } catch (IllegalArgumentException | NullPointerException ignored) {
            return HealthSignalSeverity.INFO;
        }
    }

    private DiagnosisCategory safeCategory(String category) {
        try {
            return DiagnosisCategory.valueOf(category);
        } catch (IllegalArgumentException | NullPointerException ignored) {
            return DiagnosisCategory.WORKFLOW_DESIGN;
        }
    }

    private double clamp(double value) {
        return Math.max(0.0d, Math.min(1.0d, value));
    }

    private boolean containsAny(String text, String... needles) {
        if (!hasText(text)) {
            return false;
        }
        for (String needle : needles) {
            if (text.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }

    private String redact(String value) {
        return value == null ? "" : AgentRuntimeRedactor.redactText(value);
    }

    private String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private String shortId(UUID id) {
        return id == null ? "unknown" : id.toString().substring(0, 8);
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return "";
        }
        for (String value : values) {
            if (hasText(value)) {
                return value.trim();
            }
        }
        return "";
    }

    private String nullToValue(String value, String fallback) {
        return hasText(value) ? value : fallback;
    }

    private String trimToNull(String value) {
        return hasText(value) ? value.trim() : null;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private void ensureEnabled() {
        if (!properties.isEnabled()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Agent Doctor is disabled");
        }
    }

    private void requireReason(String reason, String message) {
        if (!hasText(reason)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
        }
    }

    /**
     * Хранит компактный набор данных Symptom Draft, передаваемый внутри контура диагностики Agent Doctor.
     */
    private record SymptomDraft(
            UUID id,
            SymptomType type,
            HealthSignalSeverity severity,
            String description,
            List<UUID> signalIds,
            double confidence,
            List<String> reasons
    ) {
        Map<String, Object> toMap() {
            return Map.of(
                    "id", id.toString(),
                    "type", type.name(),
                    "severity", severity.name(),
                    "description", description,
                    "signalIds", signalIds.stream().map(UUID::toString).toList(),
                    "confidence", confidence,
                    "reasons", reasons
            );
        }
    }

    /**
     * Хранит компактный набор данных Health Score, передаваемый внутри контура диагностики Agent Doctor.
     */
    private record HealthScore(
            double reliability,
            double efficiency,
            double policyCompliance,
            double toolEffectiveness,
            double memoryQuality,
            double skillQuality,
            double evidenceQuality,
            double recoveryAbility,
            double overall,
            List<String> reasons
    ) {
        Map<String, Object> toMap() {
            return Map.of(
                    "reliability", reliability,
                    "efficiency", efficiency,
                    "policyCompliance", policyCompliance,
                    "toolEffectiveness", toolEffectiveness,
                    "memoryQuality", memoryQuality,
                    "skillQuality", skillQuality,
                    "evidenceQuality", evidenceQuality,
                    "recoveryAbility", recoveryAbility,
                    "overall", overall,
                    "reasons", reasons
            );
        }
    }
}
