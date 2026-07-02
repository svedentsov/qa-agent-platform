package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Типизированная ссылка финального ответа на verification evidence.
 */
record AgentVerificationEvidenceFinalAnswerReference(
        String verificationEvidenceId,
        String verificationEvidenceStatus,
        String verificationEvidenceStaleReason,
        String referenceSetHash,
        boolean rawEvidenceIncluded
) {

    AgentVerificationEvidenceFinalAnswerReference {
        verificationEvidenceId = AgentRuntimeRedactor.redactText(verificationEvidenceId);
        verificationEvidenceStatus = AgentRuntimeRedactor.redactText(verificationEvidenceStatus);
        verificationEvidenceStaleReason = AgentRuntimeRedactor.redactText(verificationEvidenceStaleReason);
        referenceSetHash = AgentRuntimeRedactor.redactText(referenceSetHash);
        rawEvidenceIncluded = false;
    }

    static AgentVerificationEvidenceFinalAnswerReference from(AgentVerificationEvidence evidence) {
        return new AgentVerificationEvidenceFinalAnswerReference(
                evidence.evidenceId(),
                evidence.status().name(),
                evidence.staleReason(),
                evidence.referenceSetHash(),
                false
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> reference = new LinkedHashMap<>();
        reference.put("verificationEvidenceId", verificationEvidenceId);
        reference.put("verificationEvidenceStatus", verificationEvidenceStatus);
        reference.put("verificationEvidenceStaleReason", verificationEvidenceStaleReason);
        reference.put("referenceSetHash", referenceSetHash);
        reference.put("rawEvidenceIncluded", rawEvidenceIncluded);
        return AgentRuntimeImmutableMaps.copyNullableValues(reference);
    }
}
