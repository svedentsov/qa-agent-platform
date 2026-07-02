package com.svedentsov.qa.orchestration.runtime.trajectory;

import com.svedentsov.qa.orchestration.runtime.AgentContextReference;
import com.svedentsov.qa.orchestration.runtime.AgentContextReferenceType;
import com.svedentsov.qa.orchestration.runtime.AgentContextReferences;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeTrajectoryVerificationEvidenceDetailsTest {

    @Test
    void keepsCompactNotRunEvidenceShape() {
        Map<String, Object> details = AgentRuntimeTrajectoryVerificationEvidenceDetails
                .notRun(contextReferences("set-hash-1"))
                .toMap();

        assertThat(new ArrayList<>(details.keySet())).containsExactly(
                "evidenceId",
                "status",
                "referenceSetHash",
                "staleReason",
                "rawEvidenceIncluded"
        );
        assertThat(details)
                .containsEntry("evidenceId", "trajectory-evidence-not-run")
                .containsEntry("status", "NOT_RUN")
                .containsEntry("referenceSetHash", "set-hash-1")
                .containsEntry("staleReason", "verification-not-run")
                .containsEntry("rawEvidenceIncluded", false);
        assertThatThrownBy(() -> details.put("extra", "value"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void keepsFullEvidenceShapeAndDropsRawEvidenceFlagFromSource() {
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("evidenceId", "evidence-1");
        evidence.put("status", "FRESH");
        evidence.put("subjectType", "answer");
        evidence.put("subjectId", "message-1");
        evidence.put("referenceSetHash", "evidence-hash");
        evidence.put("verificationHash", "verification-hash");
        evidence.put("staleReason", "");
        evidence.put("relatedReferenceIds", List.of("ctxref-1"));
        evidence.put("rawEvidenceIncluded", true);

        Map<String, Object> details = AgentRuntimeTrajectoryVerificationEvidenceDetails
                .fromEvidence(evidence, contextReferences("context-hash"))
                .toMap();

        assertThat(new ArrayList<>(details.keySet())).containsExactly(
                "evidenceId",
                "status",
                "subjectType",
                "subjectId",
                "referenceSetHash",
                "verificationHash",
                "staleReason",
                "relatedReferenceIds",
                "rawEvidenceIncluded"
        );
        assertThat(details)
                .containsEntry("evidenceId", "evidence-1")
                .containsEntry("status", "FRESH")
                .containsEntry("subjectType", "answer")
                .containsEntry("subjectId", "message-1")
                .containsEntry("referenceSetHash", "evidence-hash")
                .containsEntry("verificationHash", "verification-hash")
                .containsEntry("staleReason", "")
                .containsEntry("relatedReferenceIds", List.of("ctxref-1"))
                .containsEntry("rawEvidenceIncluded", false);
        assertThatThrownBy(() -> details.put("extra", "value"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void mapsLegacyReferenceFieldsToFullEvidenceShape() {
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("verificationEvidenceId", "legacy-evidence");
        source.put("verificationEvidenceStatus", "STALE");
        source.put("verificationEvidenceStaleReason", "reference-set-changed");

        Map<String, Object> details = AgentRuntimeTrajectoryVerificationEvidenceDetails
                .fromReferenceFields(source, contextReferences("fallback-hash"))
                .toMap();

        assertThat(details)
                .containsEntry("evidenceId", "legacy-evidence")
                .containsEntry("status", "STALE")
                .containsEntry("referenceSetHash", "fallback-hash")
                .containsEntry("staleReason", "reference-set-changed")
                .containsEntry("relatedReferenceIds", List.of())
                .containsEntry("rawEvidenceIncluded", false);
    }

    @Test
    void redactsEvidenceFieldsBeforeExportingMap() {
        String secret = "TOKEN_SECRET_TRAJECTORY_EVIDENCE_20260630";
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("evidenceId", "evidence-" + secret);
        evidence.put("status", "STALE token=" + secret);
        evidence.put("subjectType", "answer token=" + secret);
        evidence.put("subjectId", "message-" + secret);
        evidence.put("referenceSetHash", "set-hash-" + secret);
        evidence.put("verificationHash", "verification-hash-" + secret);
        evidence.put("staleReason", "reason token=" + secret);
        evidence.put("relatedReferenceIds", List.of("ctxref-" + secret));
        evidence.put("rawEvidenceIncluded", true);

        Map<String, Object> details = AgentRuntimeTrajectoryVerificationEvidenceDetails
                .fromEvidence(evidence, contextReferences("fallback-" + secret))
                .toMap();

        assertThat(details)
                .containsEntry("rawEvidenceIncluded", false);
        assertThat(details.toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(secret);
    }

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsNestedRelatedReferenceIdsAndExportsDeepImmutableEvidence() {
        Map<String, Object> nestedReference = new LinkedHashMap<>();
        nestedReference.put("status", "исходный");
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("evidenceId", "evidence-1");
        evidence.put("status", "FRESH");
        evidence.put("relatedReferenceIds", List.of(nestedReference));

        Map<String, Object> details = AgentRuntimeTrajectoryVerificationEvidenceDetails
                .fromEvidence(evidence, contextReferences("context-hash"))
                .toMap();

        nestedReference.put("status", "измененный");
        List<Map<String, Object>> relatedReferenceIds =
                (List<Map<String, Object>>) details.get("relatedReferenceIds");
        Map<String, Object> exportedReference = relatedReferenceIds.get(0);
        assertThat(exportedReference).containsEntry("status", "исходный");
        assertThatThrownBy(() -> relatedReferenceIds.add(Map.of()))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedReference.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private AgentContextReferences contextReferences(String referenceSetHash) {
        AgentContextReference reference = new AgentContextReference(
                "ctxref-1",
                AgentContextReferenceType.FILE,
                "session:test",
                "file-1",
                "file:file-1",
                "hash-1",
                "v1",
                "trajectory-test",
                "ALLOWED_REFERENCE_ONLY",
                Map.of()
        );
        return new AgentContextReferences(List.of(reference), 1, false, referenceSetHash);
    }
}
