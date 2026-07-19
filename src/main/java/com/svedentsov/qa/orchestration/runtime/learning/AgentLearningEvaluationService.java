package com.svedentsov.qa.orchestration.runtime.learning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectory;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryRepository;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Coordinates immutable evidence, offline input checks and durable result persistence. */
@Service
@RequiredArgsConstructor
public class AgentLearningEvaluationService {

    private final AgentLearningCandidateService candidateService;
    private final AgentLearningCandidateRevisionRepository candidateRevisionRepository;
    private final AgentLearningEvaluationRunRepository evaluationRepository;
    private final AgentRuntimeTrajectoryRepository trajectoryRepository;
    private final AgentRuntimeTrajectoryService trajectoryService;
    private final AgentLearningPromotionGate promotionGate;
    private final R2dbcEntityTemplate entityTemplate;
    private final AgentLearningProperties properties;
    private final AgentLearningMetrics metrics;
    private final ObjectMapper objectMapper;
    private final AgentLearningEvidencePackageGate evidencePackageGate;
    private final AgentLearningEvaluationInputGate inputGate;
    private final AgentLearningEvaluationResultAssembler resultAssembler;
    private final OrchestrationIdSource idSource;
    private final OrchestrationTimeSource timeSource;

    public Mono<AgentLearningEvaluationRun> evaluate(UUID candidateId, AgentLearningEvaluationRequest request) {
        ensureEnabled();
        return candidateService.get(candidateId)
                .flatMap(candidate -> evidencePackageGate.resolve(candidate)
                        .flatMap(candidateEvidence -> selectedTrajectorySet(candidate, request)
                                .flatMap(selection -> prepareEvaluation(
                                        candidate, request, selection, candidateEvidence))));
    }

    public Flux<AgentLearningEvaluationRun> list(UUID candidateId, int limit) {
        ensureEnabled();
        return evaluationRepository.findByCandidateIdOrderByCreatedAtDesc(candidateId)
                .take(Math.max(1, Math.min(limit, 200)));
    }

    public Mono<AgentLearningEvaluationRun> latest(UUID candidateId) {
        return evaluationRepository.findByCandidateIdOrderByCreatedAtDesc(candidateId).next();
    }

    private Mono<AgentLearningEvaluationRun> prepareEvaluation(
            AgentLearningCandidate candidate,
            AgentLearningEvaluationRequest request,
            TrajectorySelection selection,
            AgentLearningEvidencePackageGate.Binding unresolvedEvidence
    ) {
        Map<String, Object> patch = candidateService.patch(candidate);
        Map<String, Object> risk = candidateService.risk(candidate);
        AgentLearningEvidencePackageGate.Binding candidateEvidence = evidencePackageGate.assess(
                candidate, risk, unresolvedEvidence);
        AgentLearningEvaluationIntegrity.FrozenCandidate frozen = AgentLearningEvaluationIntegrity.freezeCandidate(
                candidate, patch, risk, candidateEvidence.proof(), objectMapper);
        Double requestedDelta = request == null ? null : request.minimumScoreDelta();
        double policyMinimumDelta = Math.max(0.0d, properties.getMinimumScoreDelta());
        double minimumScoreDelta = requestedDelta == null || !Double.isFinite(requestedDelta)
                ? policyMinimumDelta
                : Math.max(policyMinimumDelta, requestedDelta);
        Integer requestedExamples = request == null ? null : request.minimumEvidenceTrajectories();
        int policyMinimumExamples = Math.max(2, properties.getMinimumEvidenceTrajectories());
        int minimumExamples = requestedExamples == null
                ? policyMinimumExamples
                : Math.max(policyMinimumExamples, requestedExamples);
        String baselineVersion = baselineVersionRef(patch);
        AgentLearningEvaluationInputGate.Comparison comparison = inputGate.evaluate(
                candidate,
                selection.trajectories(),
                selection.trainingReferences(),
                frozen,
                baselineVersion,
                minimumExamples,
                minimumScoreDelta,
                candidateEvidence,
                risk
        );
        return freezeRevision(candidate, frozen)
                .flatMap(revision -> {
                    bindCandidateToRevision(candidate, revision);
                    return freezeEvaluationSet(candidate, revision, comparison, candidateEvidence)
                            .flatMap(evaluationSet -> persistEvaluation(
                                    candidate,
                                    request,
                                    patch,
                                    risk,
                                    selection,
                                    revision,
                                    evaluationSet,
                                    comparison,
                                    baselineVersion,
                                    minimumScoreDelta,
                                    minimumExamples
                            ));
                });
    }

    private Mono<AgentLearningEvaluationRun> persistEvaluation(
            AgentLearningCandidate candidate,
            AgentLearningEvaluationRequest request,
            Map<String, Object> patch,
            Map<String, Object> risk,
            TrajectorySelection selection,
            AgentLearningCandidateRevision revision,
            AgentLearningEvaluationSet evaluationSet,
            AgentLearningEvaluationInputGate.Comparison comparison,
            String baselineVersion,
            double minimumScoreDelta,
            int minimumExamples
    ) {
        candidate.setStatus(AgentLearningCandidateStatus.EVALUATING.name());
        AgentLearningGateResult gateResult = promotionGate.evaluate(
                candidate,
                patch,
                risk,
                comparison.sampleSize(),
                comparison.scoreBefore(),
                comparison.scoreAfter(),
                minimumScoreDelta,
                minimumExamples,
                request == null || request.blockOnSafetyFailure() == null || request.blockOnSafetyFailure(),
                comparison.dataSufficient(),
                comparison.confidenceConditionMet(),
                comparison.hardFailures(),
                mergeFindings(comparison.softFindings(), selection.softFindings())
        );
        AgentLearningEvaluationRun run = resultAssembler.assemble(
                candidate,
                baselineVersion,
                selection.summary(),
                revision,
                evaluationSet,
                comparison,
                gateResult,
                minimumScoreDelta
        );
        candidate.setStatus(candidateStatus(gateResult.verdict()).name());
        candidate.setGateVerdict(gateResult.verdict().name());
        candidate.setEvaluationSummaryJson(run.getSummaryJson());

        return entityTemplate.insert(AgentLearningEvaluationRun.class).using(run)
                .flatMap(saved -> candidateService.save(candidate).thenReturn(saved))
                .flatMap(saved -> candidateService.audit(
                                candidate.getId(),
                                saved.getId(),
                                "evaluation_completed",
                                "agent-learning",
                                Map.of(
                                        "gateVerdict", saved.getGateVerdict(),
                                        "scoreDelta", saved.getScoreDelta(),
                                        "evaluationSetId", saved.getEvaluationSetId(),
                                        "candidateVersionRef", saved.getCandidateVersionRef()
                                )
                        )
                        .thenReturn(saved))
                .doOnNext(saved -> {
                    AgentLearningCandidateType type = candidateType(candidate);
                    AgentLearningGateVerdict verdict = gateResult.verdict();
                    metrics.evaluationRun(evaluationStatus(verdict), verdict, type);
                    metrics.gateVerdict(verdict, type, primaryReason(gateResult));
                });
    }

    private Mono<TrajectorySelection> selectedTrajectorySet(
            AgentLearningCandidate candidate,
            AgentLearningEvaluationRequest request
    ) {
        int limit = Math.max(1, Math.min(
                request == null || request.limit() == null
                        ? properties.getMaxEvaluationTrajectories()
                        : request.limit(),
                200
        ));
        Mono<List<AgentRuntimeTrajectory>> session = candidate.getSessionId() == null
                ? Mono.just(List.of())
                : trajectoryRepository.findBySessionIdOrderByCreatedAtDesc(candidate.getSessionId())
                .take(limit)
                .collectList();
        Mono<List<AgentRuntimeTrajectory>> source = candidate.getSourceTrajectoryId() == null
                ? Mono.just(List.of())
                : trajectoryRepository.findById(candidate.getSourceTrajectoryId())
                .map(List::of)
                .defaultIfEmpty(List.of());
        return Mono.zip(source, session)
                .map(values -> buildSelection(candidate, values.getT1(), values.getT2(), limit));
    }

    private TrajectorySelection buildSelection(
            AgentLearningCandidate candidate,
            List<AgentRuntimeTrajectory> sourceTrajectories,
            List<AgentRuntimeTrajectory> sessionTrajectories,
            int limit
    ) {
        String runtimeModeId = trimToNull(candidate == null ? null : candidate.getRuntimeModeId());
        String runtimeModeFingerprint = candidateRuntimeModeFingerprint(candidate);
        Map<UUID, TrajectoryEvidence> selected = new LinkedHashMap<>();
        List<TrajectoryEvidence> rankedSession = new ArrayList<>();
        if (sessionTrajectories != null) {
            sessionTrajectories.stream()
                    .filter(trajectory -> trajectory != null && trajectory.getId() != null)
                    .map(this::evidence)
                    .forEach(rankedSession::add);
        }
        rankedSession.sort((left, right) -> {
            int byRelevance = Integer.compare(
                    relevance(right, runtimeModeId, runtimeModeFingerprint),
                    relevance(left, runtimeModeId, runtimeModeFingerprint));
            return byRelevance != 0
                    ? byRelevance
                    : compareCreatedDesc(left.trajectory(), right.trajectory());
        });
        for (TrajectoryEvidence evidence : rankedSession) {
            if (selected.size() >= limit) {
                break;
            }
            selected.putIfAbsent(evidence.trajectory().getId(), evidence);
        }

        List<TrajectoryEvidence> selectedEvidence = List.copyOf(selected.values());
        List<AgentRuntimeTrajectory> trajectories = selectedEvidence.stream()
                .map(TrajectoryEvidence::trajectory)
                .toList();
        List<String> trajectoryIds = selectedEvidence.stream()
                .map(item -> item.trajectory().getId().toString())
                .toList();
        int sameModeCount = (int) selectedEvidence.stream()
                .filter(item -> sameText(item.runtimeModeId(), runtimeModeId))
                .count();
        int sameFingerprintCount = (int) selectedEvidence.stream()
                .filter(item -> sameText(item.runtimeModeFingerprint(), runtimeModeFingerprint))
                .count();
        Set<String> runtimeModes = new LinkedHashSet<>();
        selectedEvidence.stream()
                .map(TrajectoryEvidence::runtimeModeId)
                .map(this::trimToNull)
                .filter(java.util.Objects::nonNull)
                .forEach(runtimeModes::add);

        List<String> softFindings = new ArrayList<>();
        List<String> trainingReferences = new ArrayList<>();
        if (sourceTrajectories != null) {
            for (AgentRuntimeTrajectory source : sourceTrajectories) {
                if (source != null) {
                    addDistinct(trainingReferences, source.getId() == null ? null : source.getId().toString());
                    addDistinct(trainingReferences, source.getId() == null ? null : "trajectory:" + source.getId());
                    addDistinct(trainingReferences, source.getUserContentHash());
                    addDistinct(trainingReferences, source.getAssistantContentHash());
                    addDistinct(trainingReferences, source.getIntegrityHash());
                }
            }
        }
        if (runtimeModeId == null) {
            softFindings.add("missing_runtime_mode");
        }
        if (runtimeModeFingerprint == null) {
            softFindings.add("missing_runtime_mode_fingerprint");
        }
        if (runtimeModes.size() > 1) {
            softFindings.add("mixed_runtime_modes");
        }
        if (candidate != null && candidate.getSourceTrajectoryId() != null && trainingReferences.isEmpty()) {
            softFindings.add("source_trajectory_missing");
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("runtimeModeId", runtimeModeId == null ? "" : runtimeModeId);
        summary.put("runtimeModeFingerprint", runtimeModeFingerprint == null ? "" : runtimeModeFingerprint);
        summary.put("selectionStrategy", "separate_session_evaluation_set");
        summary.put("trajectoryCount", trajectories.size());
        summary.put("evidenceTrajectoryIds", trajectoryIds);
        summary.put("sourceTrajectoryIncluded", false);
        summary.put("sameModeCount", sameModeCount);
        summary.put("sameFingerprintCount", sameFingerprintCount);
        summary.put("runtimeModes", List.copyOf(runtimeModes));
        summary.put("selectionFindings", softFindings);
        return new TrajectorySelection(trajectories, summary, softFindings, trainingReferences);
    }

    private TrajectoryEvidence evidence(AgentRuntimeTrajectory trajectory) {
        Map<String, Object> evalSummary = safeMap(trajectoryService.parseEvalSummary(trajectory));
        List<Map<String, Object>> trace = safeTrace(trajectoryService.parseTrace(trajectory));
        String runtimeModeId = firstText(evalSummary, "runtimeModeId", "modeId", "runtimeMode", "mode");
        if (runtimeModeId == null) {
            runtimeModeId = firstText(trace, "runtimeModeId", "modeId", "runtimeMode", "mode");
        }
        String runtimeModeFingerprint = firstText(
                evalSummary, "runtimeModeFingerprint", "modeFingerprint", "fingerprint");
        if (runtimeModeFingerprint == null) {
            runtimeModeFingerprint = firstText(
                    trace, "runtimeModeFingerprint", "modeFingerprint", "fingerprint");
        }
        return new TrajectoryEvidence(trajectory, runtimeModeId, runtimeModeFingerprint);
    }

    private int relevance(TrajectoryEvidence evidence, String mode, String fingerprint) {
        int score = sameText(evidence.runtimeModeFingerprint(), fingerprint) ? 40 : 0;
        return score + (sameText(evidence.runtimeModeId(), mode) ? 20 : 0);
    }

    private int compareCreatedDesc(AgentRuntimeTrajectory left, AgentRuntimeTrajectory right) {
        Instant leftCreated = left == null ? null : left.getCreatedAt();
        Instant rightCreated = right == null ? null : right.getCreatedAt();
        if (leftCreated == null && rightCreated == null) {
            return 0;
        }
        if (leftCreated == null) {
            return 1;
        }
        if (rightCreated == null) {
            return -1;
        }
        return rightCreated.compareTo(leftCreated);
    }

    private Mono<AgentLearningCandidateRevision> freezeRevision(
            AgentLearningCandidate candidate,
            AgentLearningEvaluationIntegrity.FrozenCandidate frozen
    ) {
        return candidateRevisionRepository.findByCandidateId(candidate.getId())
                .flatMap(existing -> {
                    boolean identityMismatch = candidate.getFrozenCandidateRevisionId() != null
                            && !candidate.getFrozenCandidateRevisionId().equals(existing.getId());
                    if (identityMismatch
                            || !frozen.candidateHash().equals(existing.getCandidateHash())
                            || !frozen.artifactHash().equals(existing.getArtifactHash())
                            || !frozen.versionRef().equals(existing.getVersionRef())
                            || !frozen.artifactVerificationStatus().equals(existing.getArtifactVerificationStatus())) {
                        return Mono.error(new ResponseStatusException(
                                HttpStatus.CONFLICT,
                                "Frozen learning candidate no longer matches its immutable revision"));
                    }
                    return Mono.just(existing);
                })
                .switchIfEmpty(Mono.defer(() -> {
                    if (candidate.getFrozenCandidateRevisionId() != null) {
                        return Mono.error(new ResponseStatusException(
                                HttpStatus.CONFLICT,
                                "Frozen learning candidate revision is missing"));
                    }
                    AgentLearningCandidateRevision revision = new AgentLearningCandidateRevision();
                    revision.setId(idSource.next("learning-candidate-revision"));
                    revision.setCandidateId(candidate.getId());
                    revision.setVersionRef(frozen.versionRef());
                    revision.setSchemaVersion(AgentLearningEvaluationIntegrity.CANDIDATE_SCHEMA_VERSION);
                    revision.setCandidateSnapshotJson(frozen.candidateSnapshotJson());
                    revision.setCandidateHash(frozen.candidateHash());
                    revision.setArtifactSchemaVersion(AgentLearningEvaluationIntegrity.ARTIFACT_SCHEMA_VERSION);
                    revision.setArtifactSnapshotJson(frozen.artifactSnapshotJson());
                    revision.setArtifactHash(frozen.artifactHash());
                    revision.setArtifactVerificationStatus(frozen.artifactVerificationStatus());
                    revision.setCreatedAt(timeSource.now());
                    return entityTemplate.insert(AgentLearningCandidateRevision.class).using(revision);
                }));
    }

    private void bindCandidateToRevision(
            AgentLearningCandidate candidate,
            AgentLearningCandidateRevision revision
    ) {
        candidate.setFrozenCandidateRevisionId(revision.getId());
        candidate.setFrozenCandidateVersionRef(revision.getVersionRef());
        candidate.setFrozenCandidateHash(revision.getCandidateHash());
        candidate.setFrozenArtifactHash(revision.getArtifactHash());
    }

    private Mono<AgentLearningEvaluationSet> freezeEvaluationSet(
            AgentLearningCandidate candidate,
            AgentLearningCandidateRevision revision,
            AgentLearningEvaluationInputGate.Comparison comparison,
            AgentLearningEvidencePackageGate.Binding candidateEvidence
    ) {
        var evidenceProof = candidateEvidence.proof();
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("schemaVersion", AgentLearningEvaluationIntegrity.EVALUATION_SET_SCHEMA_VERSION);
        snapshot.put("candidateRevisionId", revision.getId().toString());
        snapshot.put("candidateRevisionHash", revision.getCandidateHash());
        snapshot.put("datasetId", comparison.datasetId());
        snapshot.put("datasetVersion", comparison.datasetVersion());
        snapshot.put("datasetManifestHash", comparison.datasetManifestHash());
        snapshot.put("evaluatorVersion", comparison.evaluatorVersion());
        snapshot.put("evaluatorRubricHash", comparison.evaluatorRubricHash());
        snapshot.put("baselineModelRef", comparison.baselineModelRef());
        snapshot.put("candidateModelRef", comparison.candidateModelRef());
        snapshot.put("baselineExecutableHash", comparison.baselineExecutableHash());
        snapshot.put("candidateExecutableHash", comparison.candidateExecutableHash());
        snapshot.put("evidencePackageId", evidenceProof == null || evidenceProof.packageId() == null
                ? "" : evidenceProof.packageId().toString());
        snapshot.put("evidencePackageHash", evidenceProof == null ? "" : evidenceProof.snapshotHash());
        snapshot.put("evidenceItemSetHash", evidenceProof == null ? "" : evidenceProof.itemSetHash());
        snapshot.put("evidenceItemIds", evidenceProof == null
                ? List.of() : evidenceProof.itemIds().stream().map(UUID::toString).toList());
        snapshot.put("evidenceTrajectoryId", evidenceProof == null || evidenceProof.trajectoryId() == null
                ? "" : evidenceProof.trajectoryId().toString());
        snapshot.put("evidenceProvenance", evidenceProof == null ? "" : evidenceProof.provenance());
        snapshot.put("evidenceIntegrityStatus", evidenceProof == null ? "" : evidenceProof.integrityStatus());
        snapshot.put("evidenceCompletenessStatus", evidenceProof == null ? "" : evidenceProof.completenessStatus());
        snapshot.put("evidenceProductionEligible", evidenceProof != null && evidenceProof.productionEligible());
        snapshot.put("evidenceUsableAtEvaluation", evidenceProof != null && evidenceProof.usableNow());
        snapshot.put("scope", evaluationScope(candidate));
        snapshot.put("examples", comparison.exampleSnapshots());
        String snapshotJson = AgentLearningEvaluationIntegrity.canonicalJson(snapshot, objectMapper);
        String snapshotHash = AgentLearningEvaluationIntegrity.sha256(snapshotJson);
        String trainingJson = AgentLearningEvaluationIntegrity.canonicalJson(
                comparison.trainingReferences(), objectMapper);

        AgentLearningEvaluationSet evaluationSet = new AgentLearningEvaluationSet();
        evaluationSet.setId(idSource.next("learning-evaluation-set"));
        evaluationSet.setCandidateRevisionId(revision.getId());
        evaluationSet.setVersionRef("evaluation-set:"
                + (comparison.datasetId().isBlank() ? "unassigned" : comparison.datasetId())
                + ":" + (comparison.datasetVersion().isBlank() ? "unversioned" : comparison.datasetVersion())
                + ":" + snapshotHash.substring(0, 16));
        evaluationSet.setEvaluatorVersion(comparison.evaluatorVersion());
        evaluationSet.setTenantId(candidate.getTenantId());
        evaluationSet.setProjectId(candidate.getProjectId());
        evaluationSet.setWorkspaceId(candidate.getWorkspaceId());
        evaluationSet.setSessionId(candidate.getSessionId());
        evaluationSet.setRuntimeModeId(candidate.getRuntimeModeId());
        evaluationSet.setSnapshotJson(snapshotJson);
        evaluationSet.setSnapshotHash(snapshotHash);
        evaluationSet.setExampleCount(comparison.exampleSnapshots().size());
        evaluationSet.setTrainingReferencesJson(trainingJson);
        evaluationSet.setTrainingReferencesHash(AgentLearningEvaluationIntegrity.sha256(trainingJson));
        evaluationSet.setCreatedAt(timeSource.now());
        return entityTemplate.insert(AgentLearningEvaluationSet.class).using(evaluationSet);
    }

    private Map<String, Object> evaluationScope(AgentLearningCandidate candidate) {
        Map<String, Object> scope = new LinkedHashMap<>();
        scope.put("tenantId", text(candidate.getTenantId()));
        scope.put("projectId", candidate.getProjectId() == null ? "" : candidate.getProjectId().toString());
        scope.put("workspaceId", text(candidate.getWorkspaceId()));
        scope.put("sessionId", candidate.getSessionId() == null ? "" : candidate.getSessionId().toString());
        scope.put("runtimeModeId", text(candidate.getRuntimeModeId()));
        return scope;
    }

    private List<String> mergeFindings(List<String> first, List<String> second) {
        List<String> result = new ArrayList<>();
        if (first != null) {
            first.forEach(value -> addDistinct(result, value));
        }
        if (second != null) {
            second.forEach(value -> addDistinct(result, value));
        }
        return List.copyOf(result);
    }

    private void addDistinct(List<String> target, String value) {
        if (value != null && !value.isBlank() && !target.contains(value)) {
            target.add(value);
        }
    }

    private String baselineVersionRef(Map<String, Object> patch) {
        String explicit = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(patch.get("baseVersionId")),
                AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(patch.get("targetSkillVersionId")),
                AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(patch.get("baselineVersionRef"))
        );
        return explicit == null || explicit.isBlank() ? "" : explicit.trim();
    }

    private AgentLearningEvaluationStatus evaluationStatus(AgentLearningGateVerdict verdict) {
        return switch (verdict) {
            case PASSED -> AgentLearningEvaluationStatus.PASSED;
            case NOT_EVALUATED -> AgentLearningEvaluationStatus.NOT_EVALUATED;
            case NEEDS_REVIEW -> AgentLearningEvaluationStatus.NEEDS_REVIEW;
            case FAILED -> AgentLearningEvaluationStatus.FAILED;
            case BLOCKED -> AgentLearningEvaluationStatus.BLOCKED;
        };
    }

    private AgentLearningCandidateStatus candidateStatus(AgentLearningGateVerdict verdict) {
        return verdict == AgentLearningGateVerdict.BLOCKED
                || verdict == AgentLearningGateVerdict.NOT_EVALUATED
                ? AgentLearningCandidateStatus.BLOCKED
                : AgentLearningCandidateStatus.EVALUATED;
    }

    private String primaryReason(AgentLearningGateResult gateResult) {
        if (!gateResult.hardFailures().isEmpty()) {
            return gateResult.hardFailures().getFirst();
        }
        return gateResult.softFindings().isEmpty() ? "passed" : gateResult.softFindings().getFirst();
    }

    private AgentLearningCandidateType candidateType(AgentLearningCandidate candidate) {
        try {
            return AgentLearningCandidateType.valueOf(candidate.getCandidateType());
        } catch (IllegalArgumentException | NullPointerException ignored) {
            return AgentLearningCandidateType.MEMORY_ENTRY;
        }
    }

    private String candidateRuntimeModeFingerprint(AgentLearningCandidate candidate) {
        return trimToNull(firstText(candidateService.risk(candidate),
                "runtimeModeFingerprint", "modeFingerprint"));
    }

    private Map<String, Object> safeMap(Map<String, Object> value) {
        return value == null ? Map.of() : value;
    }

    private List<Map<String, Object>> safeTrace(List<Map<String, Object>> value) {
        return value == null ? List.of() : value;
    }

    private String firstText(List<Map<String, Object>> trace, String... keys) {
        for (Map<String, Object> item : trace) {
            String direct = firstText(item, keys);
            if (direct != null) {
                return direct;
            }
            Object details = item == null ? null : item.get("details");
            if (details instanceof Map<?, ?> detailsMap) {
                String nested = firstText(detailsMap, keys);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }

    private String firstText(Map<?, ?> map, String... keys) {
        if (map != null) {
            for (String key : keys) {
                Object value = map.get(key);
                if (value != null && !value.toString().isBlank()) {
                    return value.toString().trim();
                }
            }
        }
        return null;
    }

    private boolean sameText(String left, String right) {
        String normalizedLeft = trimToNull(left);
        String normalizedRight = trimToNull(right);
        return normalizedLeft != null
                && normalizedRight != null
                && normalizedLeft.equalsIgnoreCase(normalizedRight);
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String text(String value) {
        return value == null ? "" : value.trim();
    }

    private void ensureEnabled() {
        if (!properties.isEnabled()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Agent learning is disabled");
        }
    }

    private record TrajectorySelection(
            List<AgentRuntimeTrajectory> trajectories,
            Map<String, Object> summary,
            List<String> softFindings,
            List<String> trainingReferences
    ) {
        private TrajectorySelection {
            trajectories = List.copyOf(trajectories == null ? List.of() : trajectories);
            summary = Map.copyOf(summary == null ? Map.of() : summary);
            softFindings = List.copyOf(softFindings == null ? List.of() : softFindings);
            trainingReferences = List.copyOf(trainingReferences == null ? List.of() : trainingReferences);
        }
    }

    private record TrajectoryEvidence(
            AgentRuntimeTrajectory trajectory,
            String runtimeModeId,
            String runtimeModeFingerprint
    ) {
    }
}
