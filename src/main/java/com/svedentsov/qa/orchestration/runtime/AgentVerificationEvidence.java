package com.svedentsov.qa.orchestration.runtime;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Состояние проверки свежести доказательств для контекста, на который опиралась агентская среда.
 *
 * <p>Record связывает предмет, хеш набора ссылок и хеш проверки, чтобы после мутаций
 * пометить ответ как свежий, устаревший или еще не проверенный без повторной передачи сырого контента.</p>
 */
public record AgentVerificationEvidence(
        String evidenceId,
        AgentVerificationEvidenceStatus status,
        String subjectType,
        String subjectId,
        String subjectVersion,
        String referenceSetHash,
        String verificationHash,
        String staleReason,
        List<String> relatedReferenceIds,
        Instant createdAt,
        Instant updatedAt
) {

    public AgentVerificationEvidence {
        evidenceId = normalize(evidenceId, "evidence-not-run");
        status = status == null ? AgentVerificationEvidenceStatus.NOT_RUN : status;
        subjectType = normalize(subjectType, "turn");
        subjectId = normalize(subjectId, "unknown");
        subjectVersion = normalize(subjectVersion, "request");
        referenceSetHash = normalize(referenceSetHash, "");
        verificationHash = normalize(verificationHash, "");
        staleReason = staleReason == null ? "" : staleReason.trim();
        relatedReferenceIds = List.copyOf(relatedReferenceIds == null ? List.of() : relatedReferenceIds);
        createdAt = createdAt == null ? Instant.now() : createdAt;
        updatedAt = updatedAt == null ? createdAt : updatedAt;
    }

    public Map<String, Object> toTraceDetails() {
        return AgentVerificationEvidenceTraceDetails.from(this).toMap();
    }

    private static String normalize(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}
