package com.svedentsov.qa.orchestration.runtime;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Типизированная модель trace details для evidence freshness.
 */
record AgentVerificationEvidenceTraceDetails(
        String evidenceId,
        AgentVerificationEvidenceStatus status,
        String subjectType,
        String subjectId,
        String subjectVersion,
        String referenceSetHash,
        String verificationHash,
        String staleReason,
        List<String> relatedReferenceIds,
        boolean rawEvidenceIncluded
) {

    AgentVerificationEvidenceTraceDetails {
        evidenceId = safe(evidenceId, "evidence-not-run");
        status = status == null ? AgentVerificationEvidenceStatus.NOT_RUN : status;
        subjectType = safe(subjectType, "turn");
        subjectId = safe(subjectId, "unknown");
        subjectVersion = safe(subjectVersion, "request");
        referenceSetHash = safe(referenceSetHash, "");
        verificationHash = safe(verificationHash, "");
        staleReason = safe(staleReason, "");
        relatedReferenceIds = List.copyOf(relatedReferenceIds == null
                ? List.of()
                : relatedReferenceIds.stream()
                        .map(referenceId -> safe(referenceId, ""))
                        .toList());
        rawEvidenceIncluded = false;
    }

    static AgentVerificationEvidenceTraceDetails from(AgentVerificationEvidence evidence) {
        return new AgentVerificationEvidenceTraceDetails(
                evidence.evidenceId(),
                evidence.status(),
                evidence.subjectType(),
                evidence.subjectId(),
                evidence.subjectVersion(),
                evidence.referenceSetHash(),
                evidence.verificationHash(),
                evidence.staleReason(),
                evidence.relatedReferenceIds(),
                false
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("evidenceId", evidenceId);
        details.put("status", status.name());
        details.put("subjectType", subjectType);
        details.put("subjectId", subjectId);
        details.put("subjectVersion", subjectVersion);
        details.put("referenceSetHash", referenceSetHash);
        details.put("verificationHash", verificationHash);
        details.put("staleReason", staleReason);
        details.put("relatedReferenceIds", relatedReferenceIds);
        details.put("rawEvidenceIncluded", false);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private static String normalize(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static String safe(String value, String fallback) {
        return AgentRuntimeRedactor.redactText(normalize(value, fallback));
    }
}
