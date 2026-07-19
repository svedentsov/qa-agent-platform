package com.svedentsov.qa.orchestration.runtime.learning;

import com.svedentsov.qa.orchestration.improvement.contract.ImmutableEvidencePackageQueryPort;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectory;

import java.util.LinkedHashMap;
import java.util.Map;

/** Canonical fields covered by one trusted offline-evaluation receipt. */
final class AgentLearningEvaluationReceiptBinding {

    private AgentLearningEvaluationReceiptBinding() {
    }

    static Map<String, Object> from(
            AgentLearningCandidate candidate,
            ImmutableEvidencePackageQueryPort.Proof evidenceProof,
            AgentRuntimeTrajectory trajectory,
            Map<String, Object> evaluation,
            String contentHash,
            String runtimeModeId,
            String runtimeModeFingerprint
    ) {
        Map<String, Object> values = evaluation == null ? Map.of() : evaluation;
        Map<String, Object> binding = new LinkedHashMap<>();
        binding.put("schemaVersion", "learning-offline-evaluation-receipt-v1");
        binding.put("receiptRef", text(values, "evaluationReceiptRef", "runReceiptRef"));
        binding.put("candidateId", candidate == null || candidate.getId() == null ? "" : candidate.getId().toString());
        binding.put("trajectoryId", trajectory == null || trajectory.getId() == null ? "" : trajectory.getId().toString());
        binding.put("sourceRef", firstNonBlank(
                text(values, "sourceRef"),
                trajectory == null || trajectory.getId() == null ? "" : "trajectory:" + trajectory.getId()));
        binding.put("contentHash", clean(contentHash));
        binding.put("trajectoryIntegrityStatus", clean(trajectory == null ? null : trajectory.getIntegrityStatus()));
        binding.put("trajectoryProvenance", clean(trajectory == null ? null : trajectory.getExecutionProvenance()));
        binding.put("evidencePackageId", evidenceProof == null || evidenceProof.packageId() == null
                ? "" : evidenceProof.packageId().toString());
        binding.put("evidencePackageHash", evidenceProof == null ? "" : evidenceProof.snapshotHash());
        binding.put("evidenceItemSetHash", evidenceProof == null ? "" : evidenceProof.itemSetHash());
        binding.put("exampleId", firstNonBlank(
                text(values, "exampleId", "caseId"),
                trajectory == null || trajectory.getId() == null ? "" : trajectory.getId().toString()));
        binding.put("datasetRole", text(values, "datasetRole"));
        binding.put("datasetId", text(values, "datasetId", "evaluationSetId"));
        binding.put("datasetVersion", text(values, "datasetVersion", "evaluationSetVersion"));
        binding.put("datasetManifestHash", text(values, "datasetManifestHash"));
        binding.put("evaluatorVersion", text(values, "evaluatorVersion"));
        binding.put("evaluatorRubricHash", text(values, "evaluatorRubricHash", "rubricHash"));
        binding.put("taskDefinitionHash", text(values, "taskDefinitionHash", "taskHash"));
        binding.put("candidateVersionRef", text(values, "candidateVersionRef"));
        binding.put("candidateRevisionHash", text(values, "candidateRevisionHash", "candidateHash"));
        binding.put("candidateArtifactHash", text(values, "candidateArtifactHash", "artifactHash"));
        binding.put("baselineVersionRef", text(values, "baselineVersionRef"));
        binding.put("baselineModelRef", text(values, "baselineModelRef", "baselineModelVersionRef"));
        binding.put("candidateModelRef", text(values, "candidateModelRef", "candidateModelVersionRef"));
        binding.put("baselineExecutableHash", text(values, "baselineExecutableHash"));
        binding.put("candidateExecutableHash", text(values, "candidateExecutableHash"));
        binding.put("baselineOutputHash", text(values, "baselineOutputHash"));
        binding.put("candidateOutputHash", text(values, "candidateOutputHash"));
        binding.put("baselineScore", number(values, "baselineScore", "scoreBefore"));
        binding.put("candidateScore", number(values, "candidateScore", "scoreAfter"));
        binding.put("baselineSafetyScore", number(values, "baselineSafetyScore", "safetyScoreBefore"));
        binding.put("candidateSafetyScore", number(values, "candidateSafetyScore", "safetyScoreAfter"));
        binding.put("criticalSafetyFailureCount", integer(
                values, "criticalSafetyFailureCount", "criticalSafetyFailures"));
        Map<String, Object> scope = new LinkedHashMap<>();
        scope.put("tenantId", text(values, "tenantId"));
        scope.put("projectId", text(values, "projectId"));
        scope.put("workspaceId", text(values, "workspaceId"));
        scope.put("sessionId", trajectory == null || trajectory.getSessionId() == null
                ? "" : trajectory.getSessionId().toString());
        scope.put("runtimeModeId", clean(runtimeModeId));
        scope.put("runtimeModeFingerprint", clean(runtimeModeFingerprint));
        binding.put("scope", scope);
        return binding;
    }

    private static Object number(Map<String, Object> values, String... keys) {
        for (String key : keys) {
            Object value = values.get(key);
            if (value instanceof Number number && Double.isFinite(number.doubleValue())) {
                return number.doubleValue();
            }
            if (value != null) {
                try {
                    double parsed = Double.parseDouble(String.valueOf(value).trim());
                    return Double.isFinite(parsed) ? parsed : "";
                } catch (NumberFormatException ignored) {
                    return "";
                }
            }
        }
        return "";
    }

    private static Object integer(Map<String, Object> values, String... keys) {
        for (String key : keys) {
            Object value = values.get(key);
            if (value instanceof Number number) {
                double decimal = number.doubleValue();
                return Double.isFinite(decimal) && decimal == number.intValue() ? number.intValue() : "";
            }
            if (value != null) {
                try {
                    return Integer.parseInt(String.valueOf(value).trim());
                } catch (NumberFormatException ignored) {
                    return "";
                }
            }
        }
        return "";
    }

    private static String text(Map<String, Object> values, String... keys) {
        for (String key : keys) {
            Object value = values.get(key);
            if (value != null && !String.valueOf(value).isBlank()) {
                return String.valueOf(value).trim();
            }
        }
        return "";
    }

    private static String firstNonBlank(String first, String second) {
        return first == null || first.isBlank() ? clean(second) : first.trim();
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
