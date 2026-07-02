package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentVerificationEvidenceTraceDetailsTest {

    @Test
    void exportsTypedEvidenceDetailsToLegacyTraceMap() {
        AgentVerificationEvidence evidence = new AgentVerificationEvidence(
                " evidence-1 ",
                AgentVerificationEvidenceStatus.STALE,
                " task ",
                " task-1 ",
                " attempt-1 ",
                " set-hash ",
                " verification-hash ",
                " task-retried-after-verification ",
                List.of("ctxref-1"),
                Instant.parse("2026-06-29T10:00:00Z"),
                Instant.parse("2026-06-29T10:01:00Z")
        );

        AgentVerificationEvidenceTraceDetails details = AgentVerificationEvidenceTraceDetails.from(evidence);
        Map<String, Object> exported = details.toMap();

        assertThat(exported)
                .containsEntry("evidenceId", "evidence-1")
                .containsEntry("status", "STALE")
                .containsEntry("subjectType", "task")
                .containsEntry("subjectId", "task-1")
                .containsEntry("subjectVersion", "attempt-1")
                .containsEntry("referenceSetHash", "set-hash")
                .containsEntry("verificationHash", "verification-hash")
                .containsEntry("staleReason", "task-retried-after-verification")
                .containsEntry("relatedReferenceIds", List.of("ctxref-1"))
                .containsEntry("rawEvidenceIncluded", false);
        assertThatThrownBy(() -> exported.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        @SuppressWarnings("unchecked")
        List<String> relatedReferenceIds = (List<String>) exported.get("relatedReferenceIds");
        assertThatThrownBy(() -> relatedReferenceIds.add("later"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsEvidenceIdentifiersHashesReasonsAndReferencesBeforeExportingMap() {
        AgentVerificationEvidence evidence = new AgentVerificationEvidence(
                " evidence token=TOKEN_EVIDENCE_ID ",
                AgentVerificationEvidenceStatus.STALE,
                " task token=TOKEN_SUBJECT_TYPE ",
                " task token=TOKEN_SUBJECT_ID ",
                " attempt token=TOKEN_SUBJECT_VERSION ",
                " hash token=TOKEN_REFERENCE_SET ",
                " Bearer TOKEN_VERIFICATION_HASH ",
                " stale password=PASSWORD_STALE_REASON ",
                List.of("ctxref token=TOKEN_RELATED_REFERENCE"),
                Instant.parse("2026-06-29T10:00:00Z"),
                Instant.parse("2026-06-29T10:01:00Z")
        );

        String rendered = AgentVerificationEvidenceTraceDetails.from(evidence).toMap().toString();

        assertThat(rendered)
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(
                        "TOKEN_EVIDENCE_ID",
                        "TOKEN_SUBJECT_TYPE",
                        "TOKEN_SUBJECT_ID",
                        "TOKEN_SUBJECT_VERSION",
                        "TOKEN_REFERENCE_SET",
                        "TOKEN_VERIFICATION_HASH",
                        "PASSWORD_STALE_REASON",
                        "TOKEN_RELATED_REFERENCE"
                );
    }
}
