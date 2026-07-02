package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentVerificationEvidenceFreshnessServiceTest {

    private final AgentVerificationEvidenceFreshnessService service = new AgentVerificationEvidenceFreshnessService();

    @Test
    void startsTurnAsNotRunWithReferenceSetHash() {
        AgentContextReferences references = references("file-1");

        AgentVerificationEvidence evidence = service.notRun("agent-turn", "session-1", references);

        assertThat(evidence.status()).isEqualTo(AgentVerificationEvidenceStatus.NOT_RUN);
        assertThat(evidence.staleReason()).isEqualTo("verification-not-run");
        assertThat(evidence.referenceSetHash()).isEqualTo(references.referenceSetHash());
        assertThat(evidence.relatedReferenceIds()).anyMatch(value -> value.contains("file-1"));
        assertThat(evidence.toTraceDetails())
                .containsEntry("rawEvidenceIncluded", false)
                .containsEntry("status", "NOT_RUN");
    }

    @Test
    void marksFreshEvidenceStaleAfterReferencedFileEdit() {
        AgentVerificationEvidence fresh = service.recordFresh(
                "agent-turn",
                "session-1",
                "v1",
                references("file-42"),
                Map.of("checks", 3, "passed", true)
        );

        AgentVerificationEvidence stale = service.markStale(
                fresh,
                AgentVerificationEvidenceFreshnessService.MUTATION_FILE_EDIT,
                "file-42",
                fresh.referenceSetHash()
        );

        assertThat(fresh.status()).isEqualTo(AgentVerificationEvidenceStatus.FRESH);
        assertThat(stale.status()).isEqualTo(AgentVerificationEvidenceStatus.STALE);
        assertThat(stale.staleReason()).isEqualTo("referenced-file-changed");
        assertThat(stale.evidenceId()).isEqualTo(fresh.evidenceId());
    }

    @Test
    void marksFreshEvidenceStaleAfterContextReferenceSetChanges() {
        AgentVerificationEvidence fresh = service.recordFresh(
                "agent-turn",
                "session-1",
                "v1",
                references("file-1"),
                Map.of("passed", true)
        );

        AgentVerificationEvidence stale = service.markContextVersionBumped(fresh, references("file-2"));

        assertThat(stale.status()).isEqualTo(AgentVerificationEvidenceStatus.STALE);
        assertThat(stale.staleReason()).isEqualTo("context-reference-set-changed");
    }

    @Test
    void hashesNullableAndNonStringSummaryValuesThroughRuntimeHelper() {
        Map<String, Object> numericSummary = new LinkedHashMap<>();
        numericSummary.put("checks", 3);
        numericSummary.put("nullable", null);
        Map<String, Object> stringSummary = new LinkedHashMap<>();
        stringSummary.put("nullable", "");
        stringSummary.put("checks", "3");
        Map<String, Object> withoutNullableKey = new LinkedHashMap<>();
        withoutNullableKey.put("checks", 3);

        AgentVerificationEvidence numeric = service.recordFresh(
                "agent-turn",
                "session-1",
                "v1",
                references("file-1"),
                numericSummary
        );
        AgentVerificationEvidence stringified = service.recordFresh(
                "agent-turn",
                "session-1",
                "v1",
                references("file-1"),
                stringSummary
        );
        AgentVerificationEvidence withoutNullable = service.recordFresh(
                "agent-turn",
                "session-1",
                "v1",
                references("file-1"),
                withoutNullableKey
        );

        assertThat(numeric.verificationHash()).isEqualTo(stringified.verificationHash());
        assertThat(numeric.verificationHash()).isNotEqualTo(withoutNullable.verificationHash());
    }

    @Test
    void taskRetryMakesEvidenceStaleAndFinalAnswerCarriesEvidencePointer() {
        AgentVerificationEvidence fresh = service.recordFresh(
                "task",
                "task-1",
                "attempt-1",
                references("artifact-1"),
                Map.of("passed", true)
        );

        AgentVerificationEvidence stale = service.markStale(
                fresh,
                AgentVerificationEvidenceFreshnessService.MUTATION_TASK_RETRY,
                "task-1",
                fresh.referenceSetHash()
        );

        assertThat(stale.status()).isEqualTo(AgentVerificationEvidenceStatus.STALE);
        assertThat(stale.staleReason()).isEqualTo("task-retried-after-verification");
        assertThat(service.finalAnswerReference(stale))
                .containsEntry("verificationEvidenceId", stale.evidenceId())
                .containsEntry("verificationEvidenceStatus", "STALE")
                .containsEntry("rawEvidenceIncluded", false);
        assertThat(AgentVerificationEvidenceFinalAnswerReference.from(stale).toMap())
                .isEqualTo(service.finalAnswerReference(stale));
    }

    @Test
    void redactsFinalAnswerEvidenceReferenceBeforeExportingMap() {
        String secret = "TOKEN_SECRET_FINAL_ANSWER_EVIDENCE_20260630";
        AgentVerificationEvidence evidence = new AgentVerificationEvidence(
                "evidence token=" + secret,
                AgentVerificationEvidenceStatus.STALE,
                "task",
                "task-1",
                "attempt-1",
                "set password=" + secret,
                "verification hash",
                "stale authorization=Bearer " + secret,
                List.of(),
                Instant.parse("2026-06-30T10:00:00Z"),
                Instant.parse("2026-06-30T10:00:01Z")
        );

        Map<String, Object> reference = AgentVerificationEvidenceFinalAnswerReference.from(evidence).toMap();

        assertThat(reference.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(reference).containsEntry("rawEvidenceIncluded", false);
        assertThatThrownBy(() -> reference.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private AgentContextReferences references(String sourceId) {
        AgentContextReference reference = new AgentContextReference(
                "ctxref-" + sourceId,
                AgentContextReferenceType.FILE,
                "tenant:t|project:p|session:s",
                sourceId,
                "file:" + sourceId,
                "hash-" + sourceId,
                "version-" + sourceId,
                "test",
                "ALLOWED_REFERENCE_ONLY",
                Map.of()
        );
        return new AgentContextReferences(List.of(reference), 1, false, "set-" + sourceId);
    }
}
