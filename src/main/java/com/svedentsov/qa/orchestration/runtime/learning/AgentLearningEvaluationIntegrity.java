package com.svedentsov.qa.orchestration.runtime.learning;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.orchestration.improvement.contract.ImmutableEvidencePackageQueryPort;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementScope;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.springframework.http.HttpStatus.CONFLICT;

/** Content-addressing and exact promotion-proof checks for learning evaluation. */
final class AgentLearningEvaluationIntegrity {

    static final String CANDIDATE_SCHEMA_VERSION = "learning-candidate-evaluation-v2";
    static final String ARTIFACT_SCHEMA_VERSION = "learning-candidate-artifact-v2";
    static final String EVALUATION_SET_SCHEMA_VERSION = "learning-evaluation-set-v2";
    static final String VERIFIED = "VERIFIED";
    static final double CONFIDENCE_LEVEL = 0.95d;
    static final double CONFIDENCE_Z = 1.96d;

    private AgentLearningEvaluationIntegrity() {
    }

    static FrozenCandidate freezeCandidate(
            AgentLearningCandidate candidate,
            Map<String, Object> patch,
            Map<String, Object> risk,
            ImmutableEvidencePackageQueryPort.Proof evidenceProof,
            ObjectMapper objectMapper
    ) {
        List<String> evidenceItems = evidenceItemIds(
                candidate == null ? null : candidate.getEvidenceItemIdsJson(), objectMapper);
        Map<String, Object> scope = new LinkedHashMap<>();
        scope.put("tenantId", text(candidate == null ? null : candidate.getTenantId()));
        scope.put("projectId", uuid(candidate == null ? null : candidate.getProjectId()));
        scope.put("workspaceId", text(candidate == null ? null : candidate.getWorkspaceId()));
        scope.put("sessionId", uuid(candidate == null ? null : candidate.getSessionId()));
        scope.put("runtimeModeId", text(candidate == null ? null : candidate.getRuntimeModeId()));

        Map<String, Object> artifact = new LinkedHashMap<>();
        artifact.put("schemaVersion", ARTIFACT_SCHEMA_VERSION);
        artifact.put("candidateId", uuid(candidate == null ? null : candidate.getId()));
        artifact.put("candidateType", text(candidate == null ? null : candidate.getCandidateType()));
        artifact.put("targetRef", text(candidate == null ? null : candidate.getTargetRef()));
        artifact.put("scope", scope);
        artifact.put("patch", patch == null ? Map.of() : patch);
        artifact.put("risk", risk == null ? Map.of() : risk);
        String artifactJson = canonicalJson(artifact, objectMapper);
        String artifactHash = sha256(artifactJson);

        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("schemaVersion", CANDIDATE_SCHEMA_VERSION);
        snapshot.put("candidateId", uuid(candidate == null ? null : candidate.getId()));
        snapshot.put("candidateType", text(candidate == null ? null : candidate.getCandidateType()));
        snapshot.put("candidateSchemaVersion", text(candidate == null ? null : candidate.getCandidateSchemaVersion()));
        snapshot.put("scope", scope);
        snapshot.put("sourceProposalId", uuid(candidate == null ? null : candidate.getSourceProposalId()));
        snapshot.put("sourceTrajectoryId", uuid(candidate == null ? null : candidate.getSourceTrajectoryId()));
        snapshot.put("sourceExecutionId", uuid(candidate == null ? null : candidate.getSourceExecutionId()));
        snapshot.put("sourceAgent", text(candidate == null ? null : candidate.getSourceAgent()));
        snapshot.put("targetRef", text(candidate == null ? null : candidate.getTargetRef()));
        snapshot.put("summary", text(candidate == null ? null : candidate.getSummary()));
        snapshot.put("rationale", text(candidate == null ? null : candidate.getRationale()));
        snapshot.put("patch", patch == null ? Map.of() : patch);
        snapshot.put("risk", risk == null ? Map.of() : risk);
        snapshot.put("evidencePackageId", uuid(candidate == null ? null : candidate.getEvidencePackageId()));
        snapshot.put("evidencePackageHash", text(candidate == null ? null : candidate.getEvidencePackageHash()));
        snapshot.put("evidenceItemIds", evidenceItems);
        snapshot.put("integrityStatus", text(candidate == null ? null : candidate.getIntegrityStatus()));
        snapshot.put("excludedFromLearning", candidate == null || Boolean.TRUE.equals(candidate.getExcludedFromLearning()));
        snapshot.put("artifactHash", artifactHash);
        String candidateJson = canonicalJson(snapshot, objectMapper);
        String candidateHash = sha256(candidateJson);
        String versionRef = "candidate:" + uuid(candidate == null ? null : candidate.getId())
                + ":v2:" + candidateHash.substring(0, 16);
        boolean artifactVerified = candidate != null
                && candidate.getId() != null
                && !text(candidate.getCandidateType()).isBlank()
                && !text(candidate.getTargetRef()).isBlank();
        boolean evidenceVerified = candidate != null
                && candidate.getId() != null
                && "VERIFIED_IMMUTABLE_EVIDENCE".equals(candidate.getIntegrityStatus())
                && !Boolean.TRUE.equals(candidate.getExcludedFromLearning())
                && evidenceBindingVerified(candidate, risk, evidenceItems, evidenceProof);
        return new FrozenCandidate(
                versionRef,
                candidateJson,
                candidateHash,
                artifactJson,
                artifactHash,
                artifactVerified ? VERIFIED : "NOT_VERIFIED",
                evidenceVerified
        );
    }

    static boolean isPositivePromotionProof(AgentLearningCandidate candidate, AgentLearningEvaluationRun run) {
        return candidate != null
                && run != null
                && AgentLearningEvaluationStatus.PASSED.name().equals(run.getStatus())
                && AgentLearningGateVerdict.PASSED.name().equals(run.getGateVerdict())
                && candidate.getFrozenCandidateRevisionId() != null
                && candidate.getFrozenCandidateRevisionId().equals(run.getCandidateRevisionId())
                && sameSha256(candidate.getFrozenCandidateHash(), run.getCandidateRevisionHash())
                && sameSha256(candidate.getFrozenArtifactHash(), run.getCandidateArtifactHash())
                && VERIFIED.equals(run.getCandidateArtifactVerificationStatus())
                && run.getEvaluationSetId() != null
                && sha256Value(run.getEvaluationSetHash())
                && run.getEvaluatorVersion() != null
                && !run.getEvaluatorVersion().isBlank()
                && run.getSampleSize() >= 2
                && Boolean.TRUE.equals(run.getConfidenceConditionMet())
                && Double.isFinite(run.getScoreDelta())
                && run.getScoreDelta() > 0.0d
                && run.getMinimumScoreDelta() >= 0.0d
                && run.getScoreDelta() >= run.getMinimumScoreDelta()
                && Double.isFinite(run.getConfidenceLowerBound())
                && run.getConfidenceLowerBound() > 0.0d
                && run.getConfidenceLowerBound() >= run.getMinimumScoreDelta();
    }

    static String canonicalJson(Object value, ObjectMapper objectMapper) {
        try {
            return objectMapper.copy()
                    .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true)
                    .writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new ResponseStatusException(CONFLICT, "Evaluation snapshot cannot be serialized", error);
        }
    }

    static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((value == null ? "" : value).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    static boolean sha256Value(String value) {
        return value != null && value.matches("[0-9a-f]{64}");
    }

    private static boolean sameSha256(String left, String right) {
        return sha256Value(left) && left.equals(right);
    }

    @SuppressWarnings("unchecked")
    static List<String> evidenceItemIds(String json, ObjectMapper objectMapper) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<Object> values = objectMapper.readValue(json, List.class);
            List<String> result = new ArrayList<>();
            for (Object value : values) {
                if (value != null && !value.toString().isBlank()) {
                    result.add(value.toString().trim());
                }
            }
            return List.copyOf(result);
        } catch (JsonProcessingException error) {
            return List.of();
        }
    }

    private static boolean evidenceBindingVerified(
            AgentLearningCandidate candidate,
            Map<String, Object> risk,
            List<String> evidenceItems,
            ImmutableEvidencePackageQueryPort.Proof proof
    ) {
        if (proof == null || !proof.verified() || !proof.productionEligible() || !proof.usableNow()) {
            return false;
        }
        List<String> proofItems = proof.itemIds().stream().map(UUID::toString).toList();
        ImprovementScope proofScope = proof.scope();
        return candidate.getEvidencePackageId() != null
                && candidate.getEvidencePackageId().equals(proof.packageId())
                && sameSha256(candidate.getEvidencePackageHash(), proof.snapshotHash())
                && evidenceItems.equals(proofItems)
                && candidate.getSourceTrajectoryId() != null
                && candidate.getSourceTrajectoryId().equals(proof.trajectoryId())
                && coordinate(candidate.getTenantId(), proofScope.tenantId())
                && coordinate(uuid(candidate.getProjectId()), proofScope.projectId())
                && coordinate(candidate.getWorkspaceId(), proofScope.workspaceId())
                && coordinate(uuid(candidate.getSessionId()), proofScope.sessionId())
                && coordinate(candidate.getRuntimeModeId(), proof.runtimeModeId())
                && coordinate(runtimeModeFingerprint(risk), proof.runtimeModeFingerprint())
                && "REAL".equals(proof.provenance());
    }

    private static String runtimeModeFingerprint(Map<String, Object> risk) {
        if (risk == null) {
            return "";
        }
        Object value = risk.get("runtimeModeFingerprint");
        if (value == null) {
            value = risk.get("modeFingerprint");
        }
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static boolean coordinate(String expected, String actual) {
        String left = text(expected);
        String right = text(actual);
        return left.equals(right);
    }

    private static String text(String value) {
        return value == null ? "" : value.trim();
    }

    private static String uuid(UUID value) {
        return value == null ? "" : value.toString();
    }

    record FrozenCandidate(
            String versionRef,
            String candidateSnapshotJson,
            String candidateHash,
            String artifactSnapshotJson,
            String artifactHash,
            String artifactVerificationStatus,
            boolean evidenceBindingVerified
    ) {
    }
}
