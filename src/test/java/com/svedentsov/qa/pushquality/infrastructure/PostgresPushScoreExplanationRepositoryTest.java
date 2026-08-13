package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PostgresPushScoreExplanationRepositoryTest {

    @Test
    void aggregateProjectionSelectsStoredNumericFormulaSnapshots() {
        assertThat(PostgresPushScoreExplanationRepository.AGGREGATE_SQL)
            .containsPattern(
                "run\\.partial_failure_count,\\s+"
                    + "run\\.score_formula_json,\\s+"
                    + "run\\.score_formula_result_json,\\s+"
                    + "row_stats\\.\\*"
            );
    }
}
