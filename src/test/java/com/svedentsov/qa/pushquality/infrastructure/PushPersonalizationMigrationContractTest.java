package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushPersonalizationMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V495__Create_push_personalization_online_evaluation.sql"
    );

    @Test
    void createsImmutableContextDecisionExperimentAndOutcomeLineage()
            throws Exception {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
                .contains("CREATE TABLE push_user_context_snapshots")
                .contains("subject_key_hash CHAR(64)")
                .contains("CREATE TABLE push_personalization_actions")
                .contains("row_evaluation_id UUID NOT NULL")
                .contains("CREATE TABLE push_personalization_experiments")
                .contains("CREATE TABLE push_personalization_decisions")
                .contains("selection_propensity NUMERIC(18, 12)")
                .contains("CREATE TABLE push_personalization_send_events")
                .contains("CREATE TABLE push_personalization_outcomes")
                .contains("CREATE TABLE push_personalization_bandit_policies")
                .contains("reject_pushquality_append_only_mutation()")
                .contains("REVOKE ALL ON TABLE")
                .contains("GRANT SELECT, INSERT");
    }

    @Test
    void schemaRequiresNoSendAndContainsNoRawIdentityOrMessageContent()
            throws Exception {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
                .contains("selected_action_ref = 'NO_SEND'")
                .contains("no_send BOOLEAN NOT NULL")
                .contains("idempotency_key_hash CHAR(64)")
                .contains("provider_reference_hash CHAR(64)")
                .doesNotContain("user_id ")
                .doesNotContain("recipient_id")
                .doesNotContain("email")
                .doesNotContain("phone")
                .doesNotContain("title TEXT")
                .doesNotContain("description TEXT")
                .doesNotContain("message TEXT")
                .doesNotContain("prompt TEXT")
                .doesNotContain("response TEXT");
    }
}
