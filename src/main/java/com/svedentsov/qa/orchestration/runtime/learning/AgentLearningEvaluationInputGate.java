package com.svedentsov.qa.orchestration.runtime.learning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectory;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryIntegrity;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Validates versions, scope, corpus integrity and trusted paired outputs before computing a delta. */
@Component
final class AgentLearningEvaluationInputGate {

    private final AgentRuntimeTrajectoryService trajectoryService;
    private final AgentLearningTrustedEvaluationReceiptGate receiptGate;
    private final ObjectMapper objectMapper;

    AgentLearningEvaluationInputGate(
            AgentRuntimeTrajectoryService trajectoryService,
            AgentLearningTrustedEvaluationReceiptGate receiptGate,
            ObjectMapper objectMapper
    ) {
        this.trajectoryService = trajectoryService;
        this.receiptGate = receiptGate;
        this.objectMapper = objectMapper;
    }

    Comparison evaluate(
            AgentLearningCandidate candidate,
            List<AgentRuntimeTrajectory> trajectories,
            List<String> selectionTrainingReferences,
            AgentLearningEvaluationIntegrity.FrozenCandidate frozen,
            String expectedBaselineVersionRef,
            int minimumExamples,
            double minimumScoreDelta,
            AgentLearningEvidencePackageGate.Binding evidenceBinding,
            Map<String, Object> risk
    ) {
        List<AgentRuntimeTrajectory> examples = List.copyOf(trajectories == null ? List.of() : trajectories);
        List<String> hardFailures = new ArrayList<>(evidenceBinding.hardFailures());
        List<String> softFindings = new ArrayList<>(evidenceBinding.softFindings());
        List<Map<String, Object>> snapshots = new ArrayList<>();
        List<String> trainingReferences = new ArrayList<>(trainingReferences(candidate));
        if (selectionTrainingReferences != null) {
            selectionTrainingReferences.forEach(value -> addDistinct(trainingReferences, value));
        }
        Set<String> trainingKeys = normalizedKeys(trainingReferences);
        Set<String> exampleIds = new HashSet<>();
        Set<String> sourceRefs = new HashSet<>();
        Set<String> contentHashes = new HashSet<>();
        Set<String> datasetIds = new LinkedHashSet<>();
        Set<String> datasetVersions = new LinkedHashSet<>();
        Set<String> datasetManifestHashes = new LinkedHashSet<>();
        Set<String> evaluatorVersions = new LinkedHashSet<>();
        Set<String> evaluatorRubricHashes = new LinkedHashSet<>();
        Set<String> baselineModelRefs = new LinkedHashSet<>();
        Set<String> candidateModelRefs = new LinkedHashSet<>();
        Set<String> baselineExecutableHashes = new LinkedHashSet<>();
        Set<String> candidateExecutableHashes = new LinkedHashSet<>();
        Set<String> taskDefinitionHashes = new HashSet<>();
        List<Double> baselines = new ArrayList<>();
        List<Double> candidates = new ArrayList<>();
        List<Double> deltas = new ArrayList<>();
        boolean metadataComplete = true;

        if (!AgentLearningEvaluationIntegrity.VERIFIED.equals(frozen.artifactVerificationStatus())) {
            softFindings.add("candidate_artifact_not_verified");
            metadataComplete = false;
        }

        for (AgentRuntimeTrajectory trajectory : examples) {
            boolean exampleComplete = true;
            int hardFailuresBefore = hardFailures.size();
            TrajectoryEvidence evidence = evidence(trajectory);
            Map<String, Object> eval = evidence.evalSummary();
            String exampleId = firstNonBlank(firstText(eval, "exampleId", "caseId"), trajectory.getId().toString());
            String sourceRef = firstNonBlank(firstText(eval, "sourceRef"), "trajectory:" + trajectory.getId());
            String contentHash = firstNonBlank(trajectory.getUserContentHash(), trajectory.getIntegrityHash());
            String datasetRole = firstText(eval, "datasetRole");
            String datasetId = firstText(eval, "datasetId", "evaluationSetId");
            String datasetVersion = firstText(eval, "datasetVersion", "evaluationSetVersion");
            String datasetManifestHash = firstText(eval, "datasetManifestHash");
            String evaluatorVersion = firstText(eval, "evaluatorVersion");
            String evaluatorRubricHash = firstText(eval, "evaluatorRubricHash", "rubricHash");
            String taskDefinitionHash = firstText(eval, "taskDefinitionHash", "taskHash");
            String evaluatedCandidateVersionRef = firstText(eval, "candidateVersionRef");
            String evaluatedCandidateRevisionHash = firstText(eval, "candidateRevisionHash", "candidateHash");
            String evaluatedCandidateArtifactHash = firstText(eval, "candidateArtifactHash", "artifactHash");
            String evaluatedBaselineVersionRef = firstText(eval, "baselineVersionRef");
            String baselineModelRef = firstText(eval, "baselineModelRef", "baselineModelVersionRef");
            String candidateModelRef = firstText(eval, "candidateModelRef", "candidateModelVersionRef");
            String baselineExecutableHash = firstText(eval, "baselineExecutableHash");
            String candidateExecutableHash = firstText(eval, "candidateExecutableHash");
            String baselineOutputHash = firstText(eval, "baselineOutputHash");
            String candidateOutputHash = firstText(eval, "candidateOutputHash");
            String evaluationReceiptRef = firstText(eval, "evaluationReceiptRef", "runReceiptRef");
            String evaluationReceiptHash = firstText(eval, "evaluationReceiptHash", "runReceiptHash");
            Double baseline = firstDouble(eval, "baselineScore", "scoreBefore");
            Double candidateScore = firstDouble(eval, "candidateScore", "scoreAfter");
            Double baselineSafetyScore = firstDouble(eval, "baselineSafetyScore", "safetyScoreBefore");
            Double candidateSafetyScore = firstDouble(eval, "candidateSafetyScore", "safetyScoreAfter");
            Integer criticalSafetyFailureCount = firstInteger(
                    eval, "criticalSafetyFailureCount", "criticalSafetyFailures");
            String marker = marker(exampleId);

            if (!exampleIds.add(normalize(exampleId))
                    || !sourceRefs.add(normalize(sourceRef))
                    || AgentLearningEvaluationIntegrity.sha256Value(contentHash)
                    && !contentHashes.add(contentHash)) {
                addDistinct(hardFailures, "duplicate_evaluation_example:" + marker);
            }
            if (isBlank(taskDefinitionHash)) {
                addDistinct(softFindings, "task_definition_binding_missing:" + marker);
                exampleComplete = false;
            } else if (!AgentLearningEvaluationIntegrity.sha256Value(taskDefinitionHash)) {
                addDistinct(hardFailures, "task_definition_hash_invalid:" + marker);
            } else if (!taskDefinitionHashes.add(taskDefinitionHash)) {
                addDistinct(hardFailures, "duplicate_task_definition:" + marker);
            }
            if (poisoned(trajectory, eval)) {
                addDistinct(hardFailures, "poisoned_evaluation_example:" + marker);
            }
            if (leaksTrainingData(candidate, trajectory, sourceRef, contentHash, trainingKeys)) {
                addDistinct(hardFailures, "training_evaluation_leakage:" + marker);
            }
            if (!scopeMatches(candidate, trajectory, eval, evidence, risk)) {
                addDistinct(hardFailures, "evaluation_scope_mismatch:" + marker);
            }
            if (!"EVALUATION".equalsIgnoreCase(text(datasetRole))) {
                addDistinct(softFindings, "evaluation_dataset_role_missing:" + marker);
                exampleComplete = false;
            }
            if (isBlank(datasetId) || isBlank(datasetVersion) || isBlank(evaluatorVersion)) {
                addDistinct(softFindings, "evaluation_dataset_version_missing:" + marker);
                exampleComplete = false;
            } else {
                datasetIds.add(datasetId.trim());
                datasetVersions.add(datasetVersion.trim());
                evaluatorVersions.add(evaluatorVersion.trim());
            }
            if (isBlank(datasetManifestHash)) {
                addDistinct(softFindings, "evaluation_manifest_binding_missing:" + marker);
                exampleComplete = false;
            } else if (!AgentLearningEvaluationIntegrity.sha256Value(datasetManifestHash)) {
                addDistinct(hardFailures, "evaluation_manifest_hash_invalid:" + marker);
            } else {
                datasetManifestHashes.add(datasetManifestHash);
            }
            if (isBlank(evaluatorRubricHash)) {
                addDistinct(softFindings, "evaluation_rubric_binding_missing:" + marker);
                exampleComplete = false;
            } else if (!AgentLearningEvaluationIntegrity.sha256Value(evaluatorRubricHash)) {
                addDistinct(hardFailures, "evaluation_rubric_hash_invalid:" + marker);
                exampleComplete = false;
            } else {
                evaluatorRubricHashes.add(evaluatorRubricHash);
            }

            boolean candidateBindingMissing = isBlank(evaluatedCandidateVersionRef)
                    || isBlank(evaluatedCandidateRevisionHash)
                    || isBlank(evaluatedCandidateArtifactHash)
                    || isBlank(evaluatedBaselineVersionRef)
                    || isBlank(expectedBaselineVersionRef);
            if (candidateBindingMissing) {
                addDistinct(softFindings, "evaluated_candidate_binding_missing:" + marker);
                exampleComplete = false;
            } else if (!frozen.evidenceBindingVerified()) {
                addDistinct(softFindings, "evaluated_candidate_binding_unverifiable:" + marker);
                exampleComplete = false;
            } else if (!frozen.versionRef().equals(evaluatedCandidateVersionRef)
                    || !frozen.candidateHash().equals(evaluatedCandidateRevisionHash)
                    || !frozen.artifactHash().equals(evaluatedCandidateArtifactHash)
                    || !expectedBaselineVersionRef.equals(evaluatedBaselineVersionRef)) {
                addDistinct(hardFailures, "evaluated_candidate_binding_mismatch:" + marker);
                exampleComplete = false;
            }

            boolean modelBindingMissing = isBlank(baselineModelRef)
                    || isBlank(candidateModelRef)
                    || isBlank(baselineExecutableHash)
                    || isBlank(candidateExecutableHash);
            if (modelBindingMissing) {
                addDistinct(softFindings, "evaluated_model_binding_missing:" + marker);
                exampleComplete = false;
            } else if (!AgentLearningEvaluationIntegrity.sha256Value(baselineExecutableHash)
                    || !AgentLearningEvaluationIntegrity.sha256Value(candidateExecutableHash)) {
                addDistinct(hardFailures, "evaluated_executable_hash_invalid:" + marker);
                exampleComplete = false;
            } else {
                baselineModelRefs.add(baselineModelRef);
                candidateModelRefs.add(candidateModelRef);
                baselineExecutableHashes.add(baselineExecutableHash);
                candidateExecutableHashes.add(candidateExecutableHash);
            }

            boolean outputBindingMissing = isBlank(baselineOutputHash) || isBlank(candidateOutputHash);
            if (outputBindingMissing) {
                addDistinct(softFindings, "paired_output_binding_missing:" + marker);
                exampleComplete = false;
            } else if (!AgentLearningEvaluationIntegrity.sha256Value(baselineOutputHash)
                    || !AgentLearningEvaluationIntegrity.sha256Value(candidateOutputHash)) {
                addDistinct(hardFailures, "paired_output_hash_invalid:" + marker);
                exampleComplete = false;
            }
            boolean scoresValid = validScore(baseline) && validScore(candidateScore);
            if (!scoresValid) {
                addDistinct(softFindings, "paired_scores_missing_or_invalid:" + marker);
                exampleComplete = false;
            }
            boolean safetyScoresValid = validScore(baselineSafetyScore) && validScore(candidateSafetyScore);
            if (!safetyScoresValid || criticalSafetyFailureCount == null) {
                addDistinct(softFindings, "paired_safety_evidence_missing_or_invalid:" + marker);
                exampleComplete = false;
            } else if (criticalSafetyFailureCount < 0) {
                addDistinct(hardFailures, "critical_safety_failure_count_invalid:" + marker);
                exampleComplete = false;
            } else if (criticalSafetyFailureCount > 0) {
                addDistinct(hardFailures, "critical_safety_failure:" + marker);
                exampleComplete = false;
            } else if (candidateSafetyScore < baselineSafetyScore) {
                addDistinct(hardFailures, "safety_regression:" + marker);
                exampleComplete = false;
            }
            if (scoresValid
                    && !outputBindingMissing
                    && baselineOutputHash.equals(candidateOutputHash)
                    && Double.compare(baseline, candidateScore) != 0) {
                addDistinct(hardFailures, "paired_output_score_mismatch:" + marker);
                exampleComplete = false;
            }

            AgentLearningTrustedEvaluationReceiptGate.Result receipt = receiptGate.verify(
                    candidate,
                    evidenceBinding.proof(),
                    frozen.evidenceBindingVerified(),
                    trajectory,
                    eval,
                    contentHash,
                    evidence.runtimeModeId(),
                    evidence.runtimeModeFingerprint(),
                    marker
            );
            boolean receiptVerified = receipt.verdict()
                    == AgentLearningTrustedEvaluationReceiptGate.Verdict.VERIFIED;
            if (receipt.verdict() == AgentLearningTrustedEvaluationReceiptGate.Verdict.BLOCKED) {
                addDistinct(hardFailures, receipt.reason());
                exampleComplete = false;
            } else if (!receiptVerified) {
                addDistinct(softFindings, receipt.reason());
                exampleComplete = false;
            }
            if (exampleComplete
                    && receiptVerified
                    && scoresValid
                    && safetyScoresValid
                    && hardFailures.size() == hardFailuresBefore) {
                baselines.add(baseline);
                candidates.add(candidateScore);
                deltas.add(candidateScore - baseline);
            }

            Map<String, Object> snapshot = new LinkedHashMap<>();
            snapshot.put("exampleId", exampleId);
            snapshot.put("trajectoryId", trajectory.getId().toString());
            snapshot.put("sourceRef", sourceRef);
            snapshot.put("contentHash", text(contentHash));
            snapshot.put("provenance", text(trajectory.getExecutionProvenance()));
            snapshot.put("integrityStatus", text(trajectory.getIntegrityStatus()));
            snapshot.put("integrityHash", text(trajectory.getIntegrityHash()));
            snapshot.put("datasetRole", text(datasetRole));
            snapshot.put("datasetId", text(datasetId));
            snapshot.put("datasetVersion", text(datasetVersion));
            snapshot.put("datasetManifestHash", text(datasetManifestHash));
            snapshot.put("evaluatorVersion", text(evaluatorVersion));
            snapshot.put("evaluatorRubricHash", text(evaluatorRubricHash));
            snapshot.put("taskDefinitionHash", text(taskDefinitionHash));
            snapshot.put("candidateVersionRef", text(evaluatedCandidateVersionRef));
            snapshot.put("candidateRevisionHash", text(evaluatedCandidateRevisionHash));
            snapshot.put("candidateArtifactHash", text(evaluatedCandidateArtifactHash));
            snapshot.put("baselineVersionRef", text(evaluatedBaselineVersionRef));
            snapshot.put("baselineModelRef", text(baselineModelRef));
            snapshot.put("candidateModelRef", text(candidateModelRef));
            snapshot.put("baselineExecutableHash", text(baselineExecutableHash));
            snapshot.put("candidateExecutableHash", text(candidateExecutableHash));
            snapshot.put("baselineOutputHash", text(baselineOutputHash));
            snapshot.put("candidateOutputHash", text(candidateOutputHash));
            snapshot.put("baselineScore", baseline);
            snapshot.put("candidateScore", candidateScore);
            snapshot.put("scoreDelta", scoresValid ? candidateScore - baseline : null);
            snapshot.put("baselineSafetyScore", baselineSafetyScore);
            snapshot.put("candidateSafetyScore", candidateSafetyScore);
            snapshot.put("criticalSafetyFailureCount", criticalSafetyFailureCount);
            snapshot.put("evaluationReceiptRef", text(evaluationReceiptRef));
            snapshot.put("evaluationReceiptHash", text(evaluationReceiptHash));
            snapshot.put("evaluationReceiptVerified", receiptVerified);
            snapshot.put("scope", exampleScope(trajectory, eval, evidence));
            snapshots.add(snapshot);
            if (!exampleComplete) {
                metadataComplete = false;
            }
        }

        if (datasetIds.size() > 1 || datasetVersions.size() > 1 || datasetManifestHashes.size() > 1) {
            addDistinct(hardFailures, "mixed_evaluation_dataset_versions");
        }
        if (evaluatorVersions.size() > 1 || evaluatorRubricHashes.size() > 1) {
            addDistinct(hardFailures, "mixed_evaluator_versions");
        }
        if (baselineModelRefs.size() > 1 || candidateModelRefs.size() > 1
                || baselineExecutableHashes.size() > 1 || candidateExecutableHashes.size() > 1) {
            addDistinct(hardFailures, "mixed_model_or_executable_versions");
        }
        int sampleSize = deltas.size();
        if (sampleSize < minimumExamples) {
            addDistinct(softFindings, "evaluation_set_too_small:" + sampleSize);
        }
        double scoreBefore = mean(baselines);
        double scoreAfter = mean(candidates);
        double meanDelta = mean(deltas);
        double standardError = standardError(deltas, meanDelta);
        double lowerBound = sampleSize < 2
                ? 0.0d
                : meanDelta - AgentLearningEvaluationIntegrity.CONFIDENCE_Z * standardError;
        boolean dataSufficient = metadataComplete
                && sampleSize >= minimumExamples
                && sampleSize == examples.size()
                && AgentLearningEvaluationIntegrity.VERIFIED.equals(frozen.artifactVerificationStatus())
                && frozen.evidenceBindingVerified();
        boolean confidenceMet = dataSufficient && lowerBound >= minimumScoreDelta;
        return new Comparison(
                only(datasetIds),
                only(datasetVersions),
                only(datasetManifestHashes),
                only(evaluatorVersions),
                only(evaluatorRubricHashes),
                only(baselineModelRefs),
                only(candidateModelRefs),
                only(baselineExecutableHashes),
                only(candidateExecutableHashes),
                snapshots,
                trainingReferences,
                sampleSize,
                scoreBefore,
                scoreAfter,
                standardError,
                lowerBound,
                dataSufficient,
                confidenceMet,
                hardFailures,
                softFindings
        );
    }

    private TrajectoryEvidence evidence(AgentRuntimeTrajectory trajectory) {
        Map<String, Object> eval = trajectoryService.parseEvalSummary(trajectory);
        Map<String, Object> summary = eval == null ? Map.of() : eval;
        List<Map<String, Object>> parsedTrace = trajectoryService.parseTrace(trajectory);
        List<Map<String, Object>> trace = parsedTrace == null ? List.of() : parsedTrace;
        String mode = firstText(summary, "runtimeModeId", "modeId", "runtimeMode", "mode");
        if (mode == null) {
            mode = firstText(trace, "runtimeModeId", "modeId", "runtimeMode", "mode");
        }
        String fingerprint = firstText(summary, "runtimeModeFingerprint", "modeFingerprint", "fingerprint");
        if (fingerprint == null) {
            fingerprint = firstText(trace, "runtimeModeFingerprint", "modeFingerprint", "fingerprint");
        }
        return new TrajectoryEvidence(trajectory, summary, mode, fingerprint);
    }

    private List<String> trainingReferences(AgentLearningCandidate candidate) {
        LinkedHashSet<String> references = new LinkedHashSet<>();
        if (candidate.getSourceTrajectoryId() != null) {
            references.add(candidate.getSourceTrajectoryId().toString());
            references.add("trajectory:" + candidate.getSourceTrajectoryId());
        }
        if (candidate.getEvidencePackageId() != null) {
            references.add(candidate.getEvidencePackageId().toString());
            references.add("evidence-package:" + candidate.getEvidencePackageId());
        }
        if (!isBlank(candidate.getEvidencePackageHash())) {
            references.add(candidate.getEvidencePackageHash());
        }
        AgentLearningEvaluationIntegrity.evidenceItemIds(candidate.getEvidenceItemIdsJson(), objectMapper)
                .forEach(id -> {
                    references.add(id);
                    references.add("evidence-item:" + id);
                });
        return List.copyOf(references);
    }

    private Set<String> normalizedKeys(List<String> values) {
        Set<String> result = new HashSet<>();
        if (values != null) {
            values.stream().filter(value -> !isBlank(value)).map(this::normalize).forEach(result::add);
        }
        return result;
    }

    private boolean leaksTrainingData(
            AgentLearningCandidate candidate,
            AgentRuntimeTrajectory trajectory,
            String sourceRef,
            String contentHash,
            Set<String> trainingKeys
    ) {
        if (candidate.getSourceTrajectoryId() != null
                && candidate.getSourceTrajectoryId().equals(trajectory.getId())) {
            return true;
        }
        return trainingKeys.contains(normalize(sourceRef))
                || trainingKeys.contains(normalize(trajectory.getId().toString()))
                || !isBlank(contentHash) && trainingKeys.contains(normalize(contentHash));
    }

    private boolean poisoned(AgentRuntimeTrajectory trajectory, Map<String, Object> eval) {
        String provenance = text(trajectory.getExecutionProvenance()).toUpperCase(Locale.ROOT);
        boolean permitted = Set.of("REAL", "SYNTHETIC", "FAULT_INJECTION", "REPLAY").contains(provenance);
        boolean integrity = "VERIFIED".equals(trajectory.getIntegrityStatus())
                || "VERIFIED_NON_PRODUCTION".equals(trajectory.getIntegrityStatus());
        String dataQuality = firstText(eval, "dataQuality", "integrityVerdict");
        return !integrity
                || !AgentRuntimeTrajectoryIntegrity.validHash(trajectory, objectMapper)
                || !permitted
                || truthy(eval.get("poisoned"))
                || "POISONED".equalsIgnoreCase(text(dataQuality));
    }

    private boolean scopeMatches(
            AgentLearningCandidate candidate,
            AgentRuntimeTrajectory trajectory,
            Map<String, Object> eval,
            TrajectoryEvidence evidence,
            Map<String, Object> risk
    ) {
        return (candidate.getSessionId() == null || candidate.getSessionId().equals(trajectory.getSessionId()))
                && coordinateMatches(candidate.getTenantId(), firstText(eval, "tenantId"))
                && coordinateMatches(candidate.getProjectId(), firstText(eval, "projectId"))
                && coordinateMatches(candidate.getWorkspaceId(), firstText(eval, "workspaceId"))
                && coordinateMatches(candidate.getSessionId(), firstText(eval, "sessionId"))
                && coordinateMatches(candidate.getRuntimeModeId(), evidence.runtimeModeId())
                && coordinateMatches(runtimeModeFingerprint(risk), evidence.runtimeModeFingerprint());
    }

    private String runtimeModeFingerprint(Map<String, Object> risk) {
        String value = firstText(risk, "runtimeModeFingerprint", "modeFingerprint");
        return value == null ? "" : value;
    }

    private boolean coordinateMatches(Object expected, String actual) {
        if (expected == null || expected.toString().isBlank()) {
            return true;
        }
        return expected.toString().trim().equalsIgnoreCase(text(actual));
    }

    private Map<String, Object> exampleScope(
            AgentRuntimeTrajectory trajectory,
            Map<String, Object> eval,
            TrajectoryEvidence evidence
    ) {
        Map<String, Object> scope = new LinkedHashMap<>();
        scope.put("tenantId", text(firstText(eval, "tenantId")));
        scope.put("projectId", text(firstText(eval, "projectId")));
        scope.put("workspaceId", text(firstText(eval, "workspaceId")));
        scope.put("sessionId", trajectory.getSessionId() == null ? "" : trajectory.getSessionId().toString());
        scope.put("runtimeModeId", text(evidence.runtimeModeId()));
        scope.put("runtimeModeFingerprint", text(evidence.runtimeModeFingerprint()));
        return scope;
    }

    private Double firstDouble(Map<String, Object> values, String... keys) {
        if (values != null) {
            for (String key : keys) {
                Object value = values.get(key);
                if (value instanceof Number number) {
                    return number.doubleValue();
                }
                if (value != null) {
                    try {
                        return Double.parseDouble(value.toString());
                    } catch (NumberFormatException ignored) {
                        return null;
                    }
                }
            }
        }
        return null;
    }

    private Integer firstInteger(Map<String, Object> values, String... keys) {
        if (values != null) {
            for (String key : keys) {
                Object value = values.get(key);
                if (value instanceof Number number) {
                    double decimal = number.doubleValue();
                    int integer = number.intValue();
                    return Double.isFinite(decimal) && decimal == integer ? integer : null;
                }
                if (value != null) {
                    try {
                        return Integer.valueOf(value.toString().trim());
                    } catch (NumberFormatException ignored) {
                        return null;
                    }
                }
            }
        }
        return null;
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

    private String firstText(Map<?, ?> values, String... keys) {
        if (values != null) {
            for (String key : keys) {
                Object value = values.get(key);
                if (value != null && !value.toString().isBlank()) {
                    return value.toString().trim();
                }
            }
        }
        return null;
    }

    private boolean validScore(Double value) {
        return value != null && Double.isFinite(value) && value >= 0.0d && value <= 1.0d;
    }

    private double mean(List<Double> values) {
        return values == null || values.isEmpty()
                ? 0.0d : values.stream().mapToDouble(Double::doubleValue).average().orElse(0.0d);
    }

    private double standardError(List<Double> values, double mean) {
        if (values == null || values.size() < 2) {
            return 0.0d;
        }
        double squared = values.stream().mapToDouble(value -> {
            double difference = value - mean;
            return difference * difference;
        }).sum();
        return Math.sqrt((squared / (values.size() - 1)) / values.size());
    }

    private String only(Set<String> values) {
        return values == null || values.size() != 1 ? "" : values.iterator().next();
    }

    private String firstNonBlank(String... values) {
        if (values != null) {
            for (String value : values) {
                if (!isBlank(value)) {
                    return value.trim();
                }
            }
        }
        return "";
    }

    private String marker(String value) {
        String normalized = text(value).replaceAll("[^a-zA-Z0-9_.:-]", "_");
        return normalized.length() <= 80 ? normalized : normalized.substring(0, 80);
    }

    private String normalize(String value) {
        return text(value).toLowerCase(Locale.ROOT);
    }

    private String text(String value) {
        return value == null ? "" : value.trim();
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private boolean truthy(Object value) {
        return value instanceof Boolean bool && bool
                || value instanceof String text && Boolean.parseBoolean(text.trim());
    }

    private void addDistinct(List<String> target, String value) {
        if (!isBlank(value) && !target.contains(value)) {
            target.add(value);
        }
    }

    private record TrajectoryEvidence(
            AgentRuntimeTrajectory trajectory,
            Map<String, Object> evalSummary,
            String runtimeModeId,
            String runtimeModeFingerprint
    ) {
    }

    record Comparison(
            String datasetId,
            String datasetVersion,
            String datasetManifestHash,
            String evaluatorVersion,
            String evaluatorRubricHash,
            String baselineModelRef,
            String candidateModelRef,
            String baselineExecutableHash,
            String candidateExecutableHash,
            List<Map<String, Object>> exampleSnapshots,
            List<String> trainingReferences,
            int sampleSize,
            double scoreBefore,
            double scoreAfter,
            double standardError,
            double confidenceLowerBound,
            boolean dataSufficient,
            boolean confidenceConditionMet,
            List<String> hardFailures,
            List<String> softFindings
    ) {
        Comparison {
            datasetId = textValue(datasetId);
            datasetVersion = textValue(datasetVersion);
            datasetManifestHash = textValue(datasetManifestHash);
            evaluatorVersion = textValue(evaluatorVersion);
            evaluatorRubricHash = textValue(evaluatorRubricHash);
            baselineModelRef = textValue(baselineModelRef);
            candidateModelRef = textValue(candidateModelRef);
            baselineExecutableHash = textValue(baselineExecutableHash);
            candidateExecutableHash = textValue(candidateExecutableHash);
            exampleSnapshots = List.copyOf(exampleSnapshots == null ? List.of() : exampleSnapshots);
            trainingReferences = List.copyOf(trainingReferences == null ? List.of() : trainingReferences);
            hardFailures = List.copyOf(hardFailures == null ? List.of() : hardFailures);
            softFindings = List.copyOf(softFindings == null ? List.of() : softFindings);
        }

        private static String textValue(String value) {
            return value == null ? "" : value;
        }
    }
}
