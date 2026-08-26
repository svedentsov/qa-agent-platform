package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushActiveInsightExamplesMigrationContractTest {

    @Test
    void completesVisibleInsightExamplesThroughImmutableSuccessors()
        throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V706__Complete_insight_owner_examples.sql"
        ));

        assertThat(sql)
            .contains(
                "INSIGHT_RUSSIAN_AGREEMENT",
                "INSIGHT_RUSSIAN_COLLOCATION",
                "INSIGHT_RUSSIAN_GOVERNMENT",
                "INSIGHT_RUSSIAN_ORTHOGRAPHY",
                "INSIGHT_RUSSIAN_SYNTAX",
                "'kind', 'BOUNDARY'",
                "'{context,insight_title}'",
                "'{context,insight_description}'",
                "SAMOKAT-20260827-INSIGHT-BOUNDARY-V706",
                "version_number + 1",
                "remaining_invalid_count <> 0",
                "Active insight example repair failed V706 checks"
            )
            .containsSubsequence(
                "INSERT INTO push_evaluator_template_versions",
                "UPDATE push_evaluator_template_definitions"
            )
            .doesNotContain(
                "UPDATE push_evaluator_template_versions",
                "DELETE FROM",
                "TRUNCATE TABLE"
            );
    }
}
