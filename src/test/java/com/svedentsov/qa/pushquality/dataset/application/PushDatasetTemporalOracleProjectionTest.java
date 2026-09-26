package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.Decision;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.EvaluatorExpectation;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.Oracle;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushDatasetTemporalOracleProjectionTest {

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final PushDatasetTemporalOracleProjection projection =
        new PushDatasetTemporalOracleProjection(mapper);

    @Test
    void mapsTemporalExpectationArrayToExactRuntimeMapAndLeavesSourceUntouched() {
        var raw = mapper.createObjectNode()
            .put("overallVerdict", "REVIEW");
        var expectation = mapper.createObjectNode()
            .put("evaluatorCode", "EXACT_V3")
            .put("expectedDecision", "WARN")
            .put("rationale", "synthetic reason");
        expectation.set("expectedScore", mapper.createObjectNode()
            .put("min", 0.25)
            .put("max", 0.75));
        expectation.set("expectedFindingCodes", mapper.createArrayNode()
            .add("SYNTHETIC_FINDING"));
        raw.set("evaluatorExpectations", mapper.createArrayNode()
            .add(expectation));

        Oracle actual = projection.project(raw);
        Oracle expected = new Oracle(Decision.REVIEW, Map.of(
            "EXACT_V3", new EvaluatorExpectation(
                Decision.WARN, 0.25, 0.75, List.of("SYNTHETIC_FINDING")
            )
        ));

        assertThat(actual).isEqualTo(expected);
        assertThat(raw.path("evaluatorExpectations").get(0)
            .path("rationale").asText()).isEqualTo("synthetic reason");
        assertThat(projection.projectJson(raw).path("evaluatorExpectations")
            .path("EXACT_V3").has("rationale")).isFalse();
    }

    @Test
    void rejectsUnknownTemporalOracleFieldsInsteadOfSilentlyDroppingThem() {
        var raw = mapper.createObjectNode()
            .put("overallVerdict", "PASS")
            .put("unrecognized", true);
        raw.set("evaluatorExpectations", mapper.createArrayNode());

        assertThatThrownBy(() -> projection.project(raw))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("PUSH_DATASET_TEMPORAL_ORACLE_PROJECTION_INVALID");
    }
}
