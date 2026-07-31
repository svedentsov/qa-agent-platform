package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushAgentOpsScorecardAdapter.CanonicalRunDecision;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
        .Verdict;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushAgentOpsScorecardAdapterTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID RUN_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );
    private static final UUID ROOT_RUN_ID = UUID.fromString(
            "30000000-0000-0000-0000-000000000001"
    );

    private final PushAgentOpsScorecardAdapter adapter =
            new PushAgentOpsScorecardAdapter();

    @Test
    void copiesCanonicalScoreAndVerdictWithoutRecalculation() {
        var projection = adapter.adapt(decision(
                new BigDecimal("64.250"),
                Verdict.REVIEW,
                0,
                2,
                1,
                1
        ));

        assertThat(projection.modelCode())
                .isEqualTo("push-content-v1");
        assertThat(projection.modelVersionId())
                .isEqualTo(
                        PushAgentOpsScorecardAdapter.MODEL_VERSION_ID
                );
        assertThat(projection.totalScore())
                .isEqualByComparingTo("64.250");
        assertThat(projection.verdict()).isEqualTo("REVIEW");
        assertThat(projection.groupScores().get("quality"))
                .isEqualByComparingTo("64.250");
        assertThat(projection.metricScores()).singleElement()
                .satisfies(metric -> {
                    assertThat(metric.metricCode()).isEqualTo(
                            "push_content_canonical_score"
                    );
                    assertThat(metric.rawValue())
                            .isEqualByComparingTo("64.250");
                    assertThat(metric.normalizedScore())
                            .isEqualByComparingTo("64.250");
                    assertThat(metric.contribution())
                            .isEqualByComparingTo("64.250");
                    assertThat(metric.status()).isEqualTo("WARN");
                });
        assertThat(projection.hardGateResults()).isEmpty();
        assertThat(projection.lineage().rootRunId())
                .isEqualTo(ROOT_RUN_ID);
        assertThat(projection.lineage().decisionVersion()).isEqualTo(3);
    }

    @Test
    void preservesBlockAndProjectsTriggeredHardGate() {
        var projection = adapter.adapt(decision(
                new BigDecimal("99.000"),
                Verdict.BLOCK,
                1,
                0,
                0,
                3
        ));

        assertThat(projection.totalScore())
                .isEqualByComparingTo("99.000");
        assertThat(projection.verdict()).isEqualTo("BLOCK");
        assertThat(projection.hardGateResults()).singleElement()
                .satisfies(gate -> {
                    assertThat(gate.code())
                            .isEqualTo("push_batch_block");
                    assertThat(gate.triggered()).isTrue();
                    assertThat(gate.action()).isEqualTo("block");
                    assertThat(gate.policyVersion())
                            .isEqualTo("push-hard-gates-v1");
                });
    }

    @Test
    void rejectsNonCanonicalScaleAndInconsistentCounters() {
        assertThatThrownBy(() -> adapter.adapt(decision(
                new BigDecimal("64.2501"),
                Verdict.REVIEW,
                0,
                2,
                1,
                1
        ))).isInstanceOf(ArithmeticException.class);

        assertThatThrownBy(() -> new CanonicalRunDecision(
                PROJECT_ID,
                RUN_ID,
                ROOT_RUN_ID,
                null,
                3,
                new BigDecimal("64.250"),
                Verdict.REVIEW,
                4,
                0,
                1,
                1,
                1,
                0,
                "push-thresholds-v1",
                "push-hard-gates-v1",
                Instant.parse("2026-07-29T18:00:00Z")
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("counters");
    }

    private static CanonicalRunDecision decision(
            BigDecimal score,
            Verdict verdict,
            int blocked,
            int review,
            int warning,
            int passed
    ) {
        return new CanonicalRunDecision(
                PROJECT_ID,
                RUN_ID,
                ROOT_RUN_ID,
                null,
                3,
                score,
                verdict,
                4,
                blocked,
                review,
                warning,
                passed,
                0,
                "push-thresholds-v1",
                "push-hard-gates-v1",
                Instant.parse("2026-07-29T18:00:00Z")
        );
    }
}
