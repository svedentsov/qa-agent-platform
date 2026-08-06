package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushEvaluatorDefinitionLifecycleMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V546__Create_push_evaluator_definition_lifecycle.sql"
    );

    @Test
    void createsProjectScopedDefinitionsAndAppendOnlyAudit() throws Exception {
        String sql = Files.readString(MIGRATION);

        assertThat(sql)
                .contains("CREATE TABLE push_evaluator_definitions")
                .contains("CREATE TABLE push_evaluator_definition_events")
                .contains("REFERENCES test_case_projects(id)")
                .contains("ownership_kind = 'PACKAGED'")
                .contains("ownership_kind = 'PROJECT'")
                .contains("lifecycle_state IN ('DRAFT', 'ACTIVE', 'ARCHIVED')")
                .contains("implementation_key")
                .contains("request_fingerprint CHAR(64) NOT NULL")
                .contains("UNIQUE (project_id, idempotency_key_hash)")
                .contains("reject_pushquality_append_only_mutation()")
                .contains("REVOKE ALL ON TABLE")
                .contains("FROM PUBLIC");
    }

    @Test
    void guardsDeletionAndPreservesHistoricalUsageFacts() throws Exception {
        String sql = Files.readString(MIGRATION);

        assertThat(sql)
                .contains("OLD.ownership_kind <> 'PROJECT'")
                .contains("OLD.lifecycle_state <> 'DRAFT'")
                .contains("OLD.ever_bound")
                .contains("OLD.ever_executed")
                .contains("OLD.ever_calibrated")
                .contains("push_evaluator_prompt_definitions")
                .contains("definition_revision <> OLD.definition_revision + 1")
                .contains("(OLD.ever_bound AND NOT NEW.ever_bound)")
                .contains("(OLD.ever_executed AND NOT NEW.ever_executed)")
                .contains("(OLD.ever_calibrated AND NOT NEW.ever_calibrated)");
    }

    @Test
    void seedsIndependentLifecyclePermissions() throws Exception {
        String sql = Files.readString(MIGRATION);

        assertThat(sql)
                .contains("PUSH_QUALITY_EVALUATOR_CREATE")
                .contains("PUSH_QUALITY_EVALUATOR_EDIT")
                .contains("PUSH_QUALITY_EVALUATOR_ARCHIVE")
                .contains("PUSH_QUALITY_EVALUATOR_RESTORE")
                .contains("PUSH_QUALITY_EVALUATOR_DELETE")
                .contains("PUSH_QUALITY_PROFILE_READ")
                .contains("iam_permission_dependencies");
    }
}
