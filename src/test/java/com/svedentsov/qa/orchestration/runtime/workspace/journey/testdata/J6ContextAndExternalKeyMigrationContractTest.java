package com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

class J6ContextAndExternalKeyMigrationContractTest {

    @Test
    void v399CreatesThreeExactContextEvidenceChainsAtomically() throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/V399__Create_j6_test_data_context_capture.sql"))
                .toLowerCase(Locale.ROOT);

        assertThat(sql)
                .contains("create table if not exists agent_j6_test_data_context_captures")
                .contains("create_agent_j6_test_data_context_capture")
                .contains("qa.context.data-schema")
                .contains("qa.context.privacy-policy")
                .contains("qa.context.allowed-environment")
                .contains("agent_task_workspace_step_receipts")
                .contains("agent_task_workspace_evidence_receipts")
                .contains("source_receipt_digest")
                .contains("pg_advisory_xact_lock")
                .contains("j6 context idempotency key is bound to different input")
                .contains("before update or delete")
                .doesNotContain("credentials")
                .doesNotContain("connection_url")
                .doesNotContain("raw_rows");
    }

    @Test
    void v403RemovesDatabaseKeyMaterialAndTheLegacyDecryptor() throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/V403__Externalize_j6_encryption_key.sql"))
                .toLowerCase(Locale.ROOT);

        assertThat(sql)
                .contains("requires_verified_dataset_cleanup")
                .contains("drop function if exists read_agent_j6_quarantine_payload")
                .contains("add column if not exists key_id")
                .contains("drop column if exists key_material")
                .contains("содержит только открытый идентификатор")
                .doesNotContain("gen_random_bytes")
                .doesNotContain("pgp_sym_decrypt");
    }

    @Test
    void v891CanonicalizesTheActiveJ6FunctionToPlaintextDatabaseStorage() throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/V891__Canonicalize_j6_test_data_storage_class.sql"))
                .toLowerCase(Locale.ROOT);

        assertThat(sql)
                .contains("pg_get_functiondef")
                .contains("create_agent_j6_test_data_context_capture")
                .contains("encrypted_test")
                .contains("database_test")
                .contains("agent_task_workspace_execution_artifacts")
                .contains("agent_task_workspace_step_receipts")
                .contains("agent_task_workspace_step_events")
                .contains("agent_j6_verified_test_data_specs")
                .contains("agent_j6_local_operation_reservations")
                .contains("agent_j6_local_datasets")
                .contains("agent_test_data_lifecycle_documents")
                .doesNotContain("decrypt(")
                .doesNotContain("pgp_sym_")
                .doesNotContain("cipher");
    }
}
