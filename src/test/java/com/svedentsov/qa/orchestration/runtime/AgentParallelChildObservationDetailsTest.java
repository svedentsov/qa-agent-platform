package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentParallelChildObservationDetailsTest {

    @Test
    void enrichesChildObservationWithParallelMetadata() {
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "subagent:qa",
                AgentRuntimeObservation.Status.SUCCESS,
                "Готово",
                Map.of("target", "qa")
        );

        Map<String, Object> details = AgentParallelChildObservationDetails
                .from(observation, 1, 3)
                .toMap();

        assertThat(details)
                .containsEntry("target", "qa")
                .containsEntry("parallel", true)
                .containsEntry("parallelChildIndex", 1)
                .containsEntry("parallelTargetCount", 3);
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void exportsFailureDetailsWithParallelMetadata() {
        UUID parentExecutionId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();

        Map<String, Object> details = AgentParallelChildObservationDetails.failure(
                "qa",
                parentExecutionId,
                childExecutionId,
                new IllegalStateException("boom"),
                0,
                2
        );

        assertThat(details)
                .containsEntry("target", "qa")
                .containsEntry("parentExecutionId", parentExecutionId.toString())
                .containsEntry("childExecutionId", childExecutionId.toString())
                .containsEntry("errorType", "IllegalStateException")
                .containsEntry("parallel", true)
                .containsEntry("parallelChildIndex", 0)
                .containsEntry("parallelTargetCount", 2);
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsTargetInFailureAndBaseDetailsBeforeAddingParallelMetadata() {
        String secret = "TOKEN_SECRET_PARALLEL_CHILD_OBSERVATION_20260630";

        Map<String, Object> failureDetails = AgentParallelChildObservationDetails.failure(
                "qa token=" + secret,
                UUID.randomUUID(),
                UUID.randomUUID(),
                new IllegalStateException("boom"),
                0,
                2
        );
        AgentParallelChildObservationDetails baseDetails = new AgentParallelChildObservationDetails(
                Map.of("target", "qa token=" + secret, "nested", Map.of("authorization", "Bearer " + secret)),
                1,
                2
        );

        assertThat(failureDetails.get("target").toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        Map<String, Object> exportedBaseDetails = baseDetails.toMap();
        assertThat(exportedBaseDetails.get("target").toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(exportedBaseDetails.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThatThrownBy(() -> exportedBaseDetails.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> map(exportedBaseDetails.get("nested")).put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void exportsRussianFallbackWhenParallelFailureTypeIsUnknown() {
        Map<String, Object> details = AgentParallelChildObservationDetails.failure(
                "qa",
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                0,
                2
        );

        assertThat(details).containsEntry("errorType", "Неизвестный тип ошибки");
    }

    @Test
    void detachesBaseDetailsBeforeAddingParallelMetadata() {
        Map<String, Object> baseDetails = new LinkedHashMap<>();
        baseDetails.put("target", "qa");
        AgentParallelChildObservationDetails details =
                new AgentParallelChildObservationDetails(baseDetails, 2, 4);

        baseDetails.put("target", "changed");

        Map<String, Object> exported = details.toMap();

        assertThat(exported)
                .containsEntry("target", "qa")
                .containsEntry("parallel", true)
                .containsEntry("parallelChildIndex", 2)
                .containsEntry("parallelTargetCount", 4);
        assertThatThrownBy(() -> exported.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @SuppressWarnings("unchecked")
    private Map<Object, Object> map(Object value) {
        return (Map<Object, Object>) value;
    }
}
