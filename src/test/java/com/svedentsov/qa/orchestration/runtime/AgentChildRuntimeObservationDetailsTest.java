package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentChildRuntimeObservationDetailsTest {

    @Test
    void redactsTargetBeforeExportingChildObservationDetails() {
        String secret = "TOKEN_SECRET_CHILD_OBSERVATION_TARGET_20260630";
        String target = "read-only-checklist token=" + secret;

        Map<String, Object> missingChild = AgentChildRuntimeObservationDetails.missingChildResult(
                target,
                UUID.randomUUID(),
                UUID.randomUUID()
        );
        Map<String, Object> runtimeDetails = AgentChildRuntimeObservationDetails.missingChildRuntimeResult(
                target,
                UUID.randomUUID(),
                UUID.randomUUID()
        );
        Map<String, Object> observationDetails = new AgentChildRuntimeObservationDetails(
                target,
                "parent",
                "child",
                false,
                "SUCCESS",
                "ok",
                Map.of(),
                false,
                0,
                0,
                0,
                null,
                null,
                Map.of()
        ).toMap();

        assertRedactedTarget(missingChild, secret);
        assertRedactedTarget(runtimeDetails, secret);
        assertRedactedTarget(observationDetails, secret);
    }

    @Test
    void redactsSummaryResultDetailsAndLastCapabilityBeforeExportingChildObservationDetails() {
        String secret = "TOKEN_SECRET_CHILD_OBSERVATION_DETAILS_20260630";

        Map<String, Object> childDetails = new AgentChildRuntimeObservationDetails(
                "read-only-checklist",
                "parent",
                "child",
                false,
                "SUCCESS",
                "Child summary token=" + secret,
                Map.of(
                        "answer", "answer token=" + secret,
                        "safeMetricCount", 2
                ),
                false,
                0,
                0,
                0,
                null,
                null,
                Map.of()
        ).toMap();
        Map<String, Object> runtimeDetails = new AgentChildRuntimeObservationDetails(
                "read-only-checklist",
                "parent",
                "child",
                true,
                null,
                null,
                null,
                false,
                0,
                0,
                0,
                "CALL_RAG token=" + secret,
                "SUCCESS",
                Map.of("url", "https://example.local/result?token=" + secret)
        ).toMap();

        String exportedText = childDetails + " " + runtimeDetails;
        assertThat(exportedText)
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        Map<?, ?> resultDetails = (Map<?, ?>) childDetails.get("resultDetails");
        assertThat(resultDetails.get("safeMetricCount")).isEqualTo(2);
    }

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsNestedResultDetailsAndVerifiableHandlesBeforeExportingImmutableMap() {
        Map<String, Object> resultMetadata = new LinkedHashMap<>();
        resultMetadata.put("score", 7);
        Map<String, Object> resultDetails = new LinkedHashMap<>();
        resultDetails.put("metadata", resultMetadata);
        Map<String, Object> handleMetadata = new LinkedHashMap<>();
        handleMetadata.put("kind", "before");
        Map<String, Object> handles = new LinkedHashMap<>();
        handles.put("artifactId", "artifact-1");
        handles.put("metadata", handleMetadata);

        AgentChildRuntimeObservationDetails details = new AgentChildRuntimeObservationDetails(
                "read-only-checklist",
                "parent",
                "child",
                false,
                "SUCCESS",
                "Готово",
                resultDetails,
                false,
                0,
                0,
                0,
                null,
                null,
                handles
        );
        resultMetadata.put("score", 9);
        handleMetadata.put("kind", "after");

        Map<String, Object> exported = details.toMap();
        Map<String, Object> exportedResultDetails = (Map<String, Object>) exported.get("resultDetails");
        Map<String, Object> exportedResultMetadata = (Map<String, Object>) exportedResultDetails.get("metadata");
        Map<String, Object> exportedHandleMetadata = (Map<String, Object>) exported.get("metadata");

        assertThat(exportedResultMetadata).containsEntry("score", 7);
        assertThat(exportedHandleMetadata).containsEntry("kind", "before");
        assertThatThrownBy(() -> exported.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedResultMetadata.put("score", 10))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedHandleMetadata.put("kind", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void missingChildDetailsExportImmutableMaps() {
        Map<String, Object> missingChild = AgentChildRuntimeObservationDetails.missingChildResult(
                "read-only-checklist",
                UUID.randomUUID(),
                UUID.randomUUID()
        );
        Map<String, Object> runtimeDetails = AgentChildRuntimeObservationDetails.missingChildRuntimeResult(
                "read-only-checklist",
                UUID.randomUUID(),
                UUID.randomUUID()
        );

        assertThatThrownBy(() -> missingChild.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> runtimeDetails.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void exportsTypedStatusForNonSuccessfulChildRuntimeResult() {
        AgentRuntimeResult result = new AgentRuntimeResult(
                "Частичный дочерний ответ",
                true,
                List.of(),
                List.of(),
                AgentRuntimeStatus.TIMEOUT,
                java.util.List.of()
        );

        Map<String, Object> details = AgentChildRuntimeObservationDetails.fromChildRuntimeResult(
                "read-only-checklist",
                result,
                null,
                UUID.randomUUID(),
                UUID.randomUUID()
        ).toMap();

        assertThat(details)
                .containsEntry("completed", false)
                .containsEntry("runtimeStatus", "TIMEOUT")
                .containsEntry("finalAnswerLength", "Частичный дочерний ответ".length());
    }

    private void assertRedactedTarget(Map<String, Object> details, String secret) {
        assertThat(details.get("target").toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
    }
}
