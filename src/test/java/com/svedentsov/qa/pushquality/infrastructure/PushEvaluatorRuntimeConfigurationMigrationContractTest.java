package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushEvaluatorRuntimeConfigurationMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V578__Store_configurable_evaluator_runtime_configuration.sql"
    );

    @Test
    void storesTheCompleteDeclarativeContractWithEveryEvaluatorVersion()
            throws IOException {
        String migration = Files.readString(MIGRATION);

        assertThat(migration).contains(
                "runtime_configuration_json JSONB NOT NULL",
                "push-configurable-evaluator-runtime-v1",
                "\"mechanism\": \"LLM\"",
                "\"inputs\"",
                "\"output\"",
                "\"failureAction\": \"MARK_FAILED\"",
                "ALTER COLUMN runtime_configuration_json DROP DEFAULT"
        );
    }

    @Test
    void rejectsIncompleteOrUnknownRuntimeConfigurations()
            throws IOException {
        String migration = Files.readString(MIGRATION);

        assertThat(migration).contains(
                "chk_push_evaluator_prompt_version_runtime_configuration",
                "jsonb_typeof(runtime_configuration_json -> 'inputs') = 'array'",
                "jsonb_array_length(runtime_configuration_json -> 'inputs') > 0",
                "IN ('LLM', 'DETERMINISTIC')",
                "IN ('MARK_FAILED', 'REVIEW', 'ABSTAIN')",
                "= 'configurable-evaluator-v1'"
        );
    }
}
