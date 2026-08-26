package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushEvaluatorReasonBoundaryMigrationContractTest {

    @Test
    void publishesThreeWordPromptContractsWithoutMutatingHistory()
        throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V719__Align_evaluator_reason_boundary_with_complete_sentences.sql"
        ));

        assertThat(sql)
            .contains("runtime_configuration_json ->> 'mechanism' = 'LLM'")
            .contains("actual_count NOT IN (0, 7, 55, 62)")
            .contains("не менее шести русских слов")
            .contains("не менее трёх русских слов")
            .contains("reason≥3 русских слов")
            .contains("Числительные в сообщении не обнаружены")
            .contains("Признаки обмана в сообщении отсутствуют")
            .contains("SAMOKAT-20260829-E2E-V26-REASON-BOUNDARY-V1")
            .contains("version_number + 1")
            .contains("production_version_id = source.successor_version_id")
            .doesNotContain("UPDATE push_evaluator_template_versions");
    }
}
