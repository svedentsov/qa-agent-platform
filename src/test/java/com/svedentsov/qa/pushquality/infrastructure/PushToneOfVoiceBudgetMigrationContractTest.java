package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushToneOfVoiceBudgetMigrationContractTest {

    private static final Path LEGACY = Path.of(
            "src/main/resources/db/migration/"
                    + "V510__Create_push_semantic_budget_ledger.sql"
    );
    private static final Path SCHEMA_AWARE = Path.of(
            "src/main/resources/db/migration/"
                    + "V527__Create_schema_aware_tone_of_voice_budget.sql"
    );
    private static final Path CONFIGURABLE_EXPANSION = Path.of(
            "src/main/resources/db/migration/"
                    + "V570__Expand_configurable_evaluator_semantic_budget.sql"
    );
    private static final Path ISOLATED_CALLS = Path.of(
            "src/main/resources/db/migration/"
                    + "V571__Isolate_configurable_evaluator_semantic_calls.sql"
    );

    @Test
    void keepsLegacyLimitsFrozenAndAddsForwardOnlyV3Admission()
            throws IOException {
        String legacy = Files.readString(LEGACY);
        String schemaAware = Files.readString(SCHEMA_AWARE);
        String configurableExpansion = Files.readString(
                CONFIGURABLE_EXPANSION
        );
        String isolatedCalls = Files.readString(ISOLATED_CALLS);

        assertThat(legacy)
                .contains(
                        "WHEN row_reserved_calls >= 19",
                        "row_reserved_tokens + requested_tokens > 32000"
                )
                .doesNotContain(
                        "TONE_OF_VOICE_EVALUATE",
                        "push-evaluation-profile-v3",
                        "row_tone_of_voice_calls"
                );
        assertThat(schemaAware).contains(
                "reserve_push_semantic_budget_attempt_schema_aware",
                "active_profile_schema = 'push-evaluation-profile-v3'",
                "row_call_limit := 27",
                "row_token_limit := 97536",
                "row_tone_of_voice_calls >= 8",
                "TONE_OF_VOICE_TASK_NOT_ADMITTED",
                "TONE_OF_VOICE_CALL_BUDGET_EXHAUSTED",
                "pg_advisory_xact_lock",
                "existing_matches IS TRUE",
                "reconcile_application_security_definer_privileges_v520"
        );
        assertThat(configurableExpansion).contains(
                "pg_get_functiondef",
                "row_call_limit := 34",
                "row_token_limit := 327680",
                "row_tone_of_voice_calls >= 15",
                "Earlier applied migrations remain immutable"
        );
        assertThat(isolatedCalls).contains(
                "pg_get_functiondef",
                "row_call_limit := 44",
                "row_token_limit := 770048",
                "row_tone_of_voice_calls >= 25",
                "Every semantic Tone of Voice rule gets its own provider request",
                "Earlier applied migrations remain immutable"
        );
    }
}
