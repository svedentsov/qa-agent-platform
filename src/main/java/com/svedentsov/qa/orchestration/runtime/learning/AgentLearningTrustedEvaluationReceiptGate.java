package com.svedentsov.qa.orchestration.runtime.learning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.improvement.contract.ImmutableEvidencePackageQueryPort;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectory;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/** Checks that one offline result was issued by the configured trusted runner. */
@Component
final class AgentLearningTrustedEvaluationReceiptGate {

    private final List<AgentLearningEvaluationReceiptVerifier> verifiers;
    private final ObjectMapper objectMapper;

    AgentLearningTrustedEvaluationReceiptGate(
            List<AgentLearningEvaluationReceiptVerifier> verifiers,
            ObjectMapper objectMapper
    ) {
        this.verifiers = List.copyOf(verifiers == null ? List.of() : verifiers);
        this.objectMapper = objectMapper;
    }

    Result verify(
            AgentLearningCandidate candidate,
            ImmutableEvidencePackageQueryPort.Proof evidenceProof,
            boolean evidenceBindingVerified,
            AgentRuntimeTrajectory trajectory,
            Map<String, Object> evaluation,
            String contentHash,
            String runtimeModeId,
            String runtimeModeFingerprint,
            String marker
    ) {
        if (!evidenceBindingVerified) {
            return Result.notEvaluated("trusted_evaluation_receipt_prerequisite_missing:" + marker);
        }
        String receiptRef = text(evaluation, "evaluationReceiptRef", "runReceiptRef");
        String claimedHash = text(evaluation, "evaluationReceiptHash", "runReceiptHash");
        Map<String, Object> binding = AgentLearningEvaluationReceiptBinding.from(
                candidate,
                evidenceProof,
                trajectory,
                evaluation,
                contentHash,
                runtimeModeId,
                runtimeModeFingerprint
        );
        String canonicalHash = AgentLearningEvaluationIntegrity.sha256(
                AgentLearningEvaluationIntegrity.canonicalJson(binding, objectMapper));
        if (receiptRef.isBlank() || claimedHash.isBlank()) {
            return Result.notEvaluated("trusted_evaluation_receipt_missing:" + marker);
        }
        if (!AgentLearningEvaluationIntegrity.sha256Value(claimedHash)
                || !canonicalHash.equals(claimedHash)) {
            return Result.blocked("evaluation_receipt_hash_mismatch:" + marker);
        }
        AgentLearningEvaluationReceiptVerifier.Verification verification = verifyTrusted(
                new AgentLearningEvaluationReceiptVerifier.ReceiptEvidence(
                        candidate.getId(), trajectory.getId(), receiptRef, canonicalHash, binding));
        if (verification == AgentLearningEvaluationReceiptVerifier.Verification.VERIFIED) {
            return Result.verified(canonicalHash);
        }
        if (verification == AgentLearningEvaluationReceiptVerifier.Verification.REJECTED) {
            return Result.blocked("trusted_evaluation_receipt_rejected:" + marker);
        }
        return Result.notEvaluated("trusted_evaluation_receipt_unavailable:" + marker);
    }

    private AgentLearningEvaluationReceiptVerifier.Verification verifyTrusted(
            AgentLearningEvaluationReceiptVerifier.ReceiptEvidence evidence
    ) {
        if (verifiers.isEmpty()) {
            return AgentLearningEvaluationReceiptVerifier.Verification.UNAVAILABLE;
        }
        if (verifiers.size() != 1 || verifiers.getFirst() == null) {
            return AgentLearningEvaluationReceiptVerifier.Verification.REJECTED;
        }
        try {
            AgentLearningEvaluationReceiptVerifier.Verification result = verifiers.getFirst().verify(evidence);
            return result == null ? AgentLearningEvaluationReceiptVerifier.Verification.UNAVAILABLE : result;
        } catch (RuntimeException ignored) {
            return AgentLearningEvaluationReceiptVerifier.Verification.UNAVAILABLE;
        }
    }

    private String text(Map<String, Object> values, String... keys) {
        if (values != null) {
            for (String key : keys) {
                Object value = values.get(key);
                if (value != null && !String.valueOf(value).isBlank()) {
                    return String.valueOf(value).trim();
                }
            }
        }
        return "";
    }

    enum Verdict {
        VERIFIED,
        NOT_EVALUATED,
        BLOCKED
    }

    record Result(Verdict verdict, String reason, String canonicalReceiptHash) {
        static Result verified(String hash) {
            return new Result(Verdict.VERIFIED, "", hash);
        }

        static Result notEvaluated(String reason) {
            return new Result(Verdict.NOT_EVALUATED, reason, "");
        }

        static Result blocked(String reason) {
            return new Result(Verdict.BLOCKED, reason, "");
        }
    }
}
