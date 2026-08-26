package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushEvaluatorCompleteReasonMigrationContractTest {

    @Test
    void publishesSixWordPromptContractsForEveryContradictoryLlmEvaluator()
        throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V718__Enforce_complete_russian_evaluator_reasons.sql"
        ));

        assertThat(sql)
            .contains("runtime_configuration_json ->> 'mechanism' = 'LLM'")
            .contains("actual_count NOT IN (0, 23)")
            .contains("не менее двух русских слов")
            .contains("не менее шести русских слов")
            .contains("reason≥6 русских слов")
            .contains("SAMOKAT-20260829-E2E-V25-REASON-CONTRACT-V1")
            .contains("version_number + 1")
            .contains("production_version_id = source.successor_version_id")
            .doesNotContain("UPDATE push_evaluator_template_versions");
    }
}
