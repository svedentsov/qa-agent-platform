package com.svedentsov.qa.orchestration.runtime.trajectory;

import com.svedentsov.qa.orchestration.runtime.AgentContextReferences;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Evidence details для replay/eval trajectory artifacts без включения сырого контента.
 */
record AgentRuntimeTrajectoryVerificationEvidenceDetails(
        Object evidenceId,
        Object status,
        Object subjectType,
        Object subjectId,
        Object referenceSetHash,
        Object verificationHash,
        Object staleReason,
        Object relatedReferenceIds,
        boolean rawEvidenceIncluded,
        boolean compact
) {

    public AgentRuntimeTrajectoryVerificationEvidenceDetails {
        evidenceId = safeValue("evidenceId", evidenceId);
        status = safeValue("status", status);
        subjectType = safeValue("subjectType", subjectType);
        subjectId = safeValue("subjectId", subjectId);
        referenceSetHash = safeValue("referenceSetHash", referenceSetHash);
        verificationHash = safeValue("verificationHash", verificationHash);
        staleReason = safeValue("staleReason", staleReason);
        relatedReferenceIds = safeValue("relatedReferenceIds", relatedReferenceIds);
        rawEvidenceIncluded = false;
    }

    static AgentRuntimeTrajectoryVerificationEvidenceDetails notRun(AgentContextReferences contextReferences) {
        return new AgentRuntimeTrajectoryVerificationEvidenceDetails(
                "trajectory-evidence-not-run",
                "NOT_RUN",
                null,
                null,
                contextReferences.referenceSetHash(),
                null,
                "verification-not-run",
                null,
                false,
                true
        );
    }

    static AgentRuntimeTrajectoryVerificationEvidenceDetails fromReferenceFields(
            Map<String, Object> details,
            AgentContextReferences contextReferences
    ) {
        return new AgentRuntimeTrajectoryVerificationEvidenceDetails(
                details.get("verificationEvidenceId"),
                details.get("verificationEvidenceStatus"),
                null,
                null,
                firstNonNull(details.get("referenceSetHash"), contextReferences.referenceSetHash()),
                null,
                details.get("verificationEvidenceStaleReason"),
                List.of(),
                false,
                false
        );
    }

    static AgentRuntimeTrajectoryVerificationEvidenceDetails fromEvidence(
            Map<String, Object> evidence,
            AgentContextReferences contextReferences
    ) {
        return new AgentRuntimeTrajectoryVerificationEvidenceDetails(
                firstNonNull(evidence.get("evidenceId"), "trajectory-evidence"),
                firstNonNull(evidence.get("status"), "NOT_RUN"),
                evidence.get("subjectType"),
                evidence.get("subjectId"),
                firstNonNull(evidence.get("referenceSetHash"), contextReferences.referenceSetHash()),
                evidence.get("verificationHash"),
                firstNonNull(evidence.get("staleReason"), ""),
                evidence.getOrDefault("relatedReferenceIds", List.of()),
                false,
                false
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("evidenceId", evidenceId);
        result.put("status", status);
        if (!compact) {
            result.put("subjectType", subjectType);
            result.put("subjectId", subjectId);
        }
        result.put("referenceSetHash", referenceSetHash);
        if (!compact) {
            result.put("verificationHash", verificationHash);
        }
        result.put("staleReason", staleReason);
        if (!compact) {
            result.put("relatedReferenceIds", relatedReferenceIds);
        }
        result.put("rawEvidenceIncluded", false);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(result);
    }

    private static Object firstNonNull(Object first, Object second) {
        return first != null ? first : second;
    }

    private static Object safeValue(String key, Object value) {
        return value == null ? null : AgentRuntimeRedactor.redactValue(key, value);
    }
}
