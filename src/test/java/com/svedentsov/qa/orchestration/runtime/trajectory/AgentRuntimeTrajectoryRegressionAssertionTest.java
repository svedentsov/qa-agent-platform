package com.svedentsov.qa.orchestration.runtime.trajectory;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeTrajectoryRegressionAssertionTest {

    @Test
    void keepsRegressionAssertionJsonShapeAndAllowsNullExpectedValue() {
        Map<String, Object> assertion = new AgentRuntimeTrajectoryRegressionAssertion("finalEvent", null).toMap();

        assertThat(new ArrayList<>(assertion.keySet())).containsExactly("type", "expected");
        assertThat(assertion)
                .containsEntry("type", "finalEvent")
                .containsEntry("expected", null);
        assertThatThrownBy(() -> assertion.put("extra", "value"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsRegressionAssertionTypeAndExpectedValueBeforeExportingMap() {
        String secret = "TOKEN_SECRET_TRAJECTORY_ASSERTION_20260630";

        Map<String, Object> assertion = new AgentRuntimeTrajectoryRegressionAssertion(
                "finalEvent token=" + secret,
                Map.of("expectedEvent", "agent_runtime_failed token=" + secret, "authorization", "Bearer raw-token")
        ).toMap();

        assertThat(assertion.toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(secret)
                .doesNotContain("raw-token");
    }

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsNestedExpectedValueAndExportsDeepImmutableAssertion() {
        Map<String, Object> nestedExpected = new LinkedHashMap<>();
        nestedExpected.put("status", "исходный");

        Map<String, Object> assertion = new AgentRuntimeTrajectoryRegressionAssertion(
                "status",
                nestedExpected
        ).toMap();

        nestedExpected.put("status", "измененный");
        Map<String, Object> expected = (Map<String, Object>) assertion.get("expected");
        assertThat(expected).containsEntry("status", "исходный");
        assertThatThrownBy(() -> expected.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
