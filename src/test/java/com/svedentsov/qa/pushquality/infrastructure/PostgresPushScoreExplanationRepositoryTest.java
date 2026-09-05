package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PostgresPushScoreExplanationRepositoryTest {

    @Test
    void aggregateProjectionSelectsStoredNumericFormulaSnapshots() {
        assertThat(PostgresPushScoreExplanationRepository.AGGREGATE_SQL)
            .contains("run.score_formula_json")
            .contains("run.score_formula_result_json")
            .contains("run.decision_policy_json")
            .contains("row_stats.*");
    }

    @Test
    void aggregateUsesBoundedTypedPolicyRollups() {
        assertThat(PostgresPushScoreExplanationRepository.AGGREGATE_SQL)
            .contains("decision_policy_validated_outcomes AS")
            .contains("structurally_valid")
            .contains("lineage_consistent")
            .contains("decision_policy_canonical_outcomes AS")
            .contains("persisted_facts_consistent")
            .contains("persisted.system_verdict")
            .contains("{scoreFormulaResult,score}")
            .contains("persisted.max_severity")
            .contains("deterministicHardGateCount")
            .contains("jsonb_path_query_array")
            .contains("persisted.outcome")
            .contains("-> 'finalVerdict'")
            .contains("persisted.outcome -> 'decisionSources'")
            .contains("count(*) = count(*) FILTER")
            .contains("decision_policy_floor_rollup AS")
            .contains("GROUP BY scope")
            .contains("persisted_policy_outcome_count")
            .contains("fired_floor_occurrence_count")
            .contains("decision_source_counts")
            .contains("fired_floor_breakdowns")
            .doesNotContain("jsonb_agg(outcome");
    }

    @Test
    void aggregateFailsPolicyConsistencyClosedForMissingOrMalformedBatch() {
        assertThat(PostgresPushScoreExplanationRepository.AGGREGATE_SQL)
            .contains("decision_policy_batch_validation AS")
            .contains("batch_decision_policy_outcome_consistent")
            .contains("run.batch_decision_policy_outcome_json IS NULL")
            .contains("-> 'partialFailureActionApplied'")
            .contains("-> 'incompleteAuditActionApplied'")
            .contains("-> 'belowMinimumActionApplied'")
            .contains("-> 'decisionSources'")
            .contains("run.decision_policy_json ->>")
            .contains("'snapshotVersion'")
            .contains("'policyDigest'")
            .contains("run.score_formula_result_json -> 'score'")
            .contains("{definition,batchPolicy,minimumScore}")
            .contains("{definition,batchPolicy,partialFailureAction}")
            .contains("{definition,batchPolicy,incompleteAuditAction}")
            .contains("{definition,batchPolicy,belowMinimumAction}")
            .contains("run.partial_failure_count > 0")
            .contains("row.system_verdict = 'BLOCK'")
            .contains("'inheritedWorstRowVerdict' = CASE")
            .contains("'policyVerdict' = run.verdict");
    }

    @Test
    void mapsBreachAndUnavailableFloorsWithExactEvaluatorLineage() {
        UUID evaluatorVersionId = UUID.randomUUID();
        Row row = mock(Row.class);
        when(row.get("decision_source_counts", Json.class)).thenReturn(Json.of(
            "{\"SCORE_BAND\":2,\"EVALUATOR_FLOOR\":1,"
                + "\"FLOOR_OBSERVATION_UNAVAILABLE\":1}"
        ));
        when(row.get("fired_floor_breakdowns", Json.class)).thenReturn(Json.of(
            "[{"
                + "\"scope\":\"EVALUATOR\","
                + "\"target\":\"CHECK_POLICY\","
                + "\"evaluatorVersionId\":\"" + evaluatorVersionId + "\","
                + "\"minimumScore\":0.75,"
                + "\"action\":\"REVIEW\","
                + "\"state\":\"BREACHED\","
                + "\"advisory\":true,"
                + "\"rowCount\":2,"
                + "\"minimumObservedScore\":0.60,"
                + "\"maximumObservedScore\":0.70"
                + "},{"
                + "\"scope\":\"GROUP\","
                + "\"target\":\"LANGUAGE\","
                + "\"evaluatorVersionId\":null,"
                + "\"minimumScore\":0.80,"
                + "\"action\":\"REVIEW\","
                + "\"state\":\"UNAVAILABLE\","
                + "\"advisory\":false,"
                + "\"rowCount\":1,"
                + "\"minimumObservedScore\":null,"
                + "\"maximumObservedScore\":null"
                + "}]"
        ));
        PostgresPushScoreExplanationRepository repository =
            new PostgresPushScoreExplanationRepository(
                mock(DatabaseClient.class),
                new ObjectMapper().findAndRegisterModules()
            );

        assertThat(repository.integerMap(row, "decision_source_counts"))
            .containsEntry("SCORE_BAND", 2)
            .containsEntry("EVALUATOR_FLOOR", 1)
            .containsEntry("FLOOR_OBSERVATION_UNAVAILABLE", 1);
        assertThat(repository.floorBreakdowns(
            row,
            "fired_floor_breakdowns"
        )).satisfiesExactly(
            floor -> {
                assertThat(floor.scope()).isEqualTo("EVALUATOR");
                assertThat(floor.target()).isEqualTo("CHECK_POLICY");
                assertThat(floor.evaluatorVersionId())
                    .isEqualTo(evaluatorVersionId);
                assertThat(floor.minimumScore())
                    .isEqualByComparingTo("0.75");
                assertThat(floor.minimumObservedScore())
                    .isEqualByComparingTo("0.60");
                assertThat(floor.maximumObservedScore())
                    .isEqualByComparingTo("0.70");
                assertThat(floor.rowCount()).isEqualTo(2);
                assertThat(floor.advisory()).isTrue();
            },
            floor -> {
                assertThat(floor.scope()).isEqualTo("GROUP");
                assertThat(floor.state()).isEqualTo("UNAVAILABLE");
                assertThat(floor.evaluatorVersionId()).isNull();
                assertThat(floor.minimumObservedScore()).isNull();
                assertThat(floor.maximumObservedScore()).isNull();
                assertThat(floor.rowCount()).isEqualTo(1);
            }
        );
    }
}
