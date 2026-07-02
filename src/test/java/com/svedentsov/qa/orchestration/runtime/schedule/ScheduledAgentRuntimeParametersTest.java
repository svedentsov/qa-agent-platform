package com.svedentsov.qa.orchestration.runtime.schedule;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScheduledAgentRuntimeParametersTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void returnsEmptyImmutableMapForMissingParameters() throws Exception {
        Map<String, Object> parameters = ScheduledAgentRuntimeParameters
                .fromJob(new ScheduledJob(), objectMapper)
                .toMap();

        assertThat(parameters).isEmpty();
        assertThatThrownBy(() -> parameters.put("query", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void parsesJsonObjectParametersAndPreservesNullValues() throws Exception {
        ScheduledJob job = new ScheduledJob();
        job.setParameters("""
                {"query":"Проверить регрессию","optional":null,"limits":{"topK":3}}
                """);

        Map<String, Object> parameters = ScheduledAgentRuntimeParameters.fromJob(job, objectMapper).toMap();

        assertThat(parameters)
                .containsEntry("query", "Проверить регрессию")
                .containsKey("optional");
        assertThat(((Map<?, ?>) parameters.get("limits")).get("topK")).isEqualTo(3);
        assertThatThrownBy(() -> parameters.put("late", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> limits = (Map<String, Object>) parameters.get("limits");
        assertThatThrownBy(() -> limits.put("late", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejectsMalformedParametersJson() {
        ScheduledJob job = new ScheduledJob();
        job.setParameters("{bad-json");

        assertThatThrownBy(() -> ScheduledAgentRuntimeParameters.fromJob(job, objectMapper))
                .isInstanceOf(Exception.class);
    }

    @Test
    void rejectsNonObjectParametersJson() {
        ScheduledJob job = new ScheduledJob();
        job.setParameters("[\"query\"]");

        assertThatThrownBy(() -> ScheduledAgentRuntimeParameters.fromJob(job, objectMapper))
                .isInstanceOf(MismatchedInputException.class)
                .hasMessageContaining("Полезная нагрузка JSON должна быть объектом");
    }
}
