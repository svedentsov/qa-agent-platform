package com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class J6OperationalMigrationContractTest {
    private static final String MIGRATION =
            "/db/migration/V395__Operationalize_local_j6_test_data_lifecycle.sql";
    private static final Path GATEWAY = Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/runtime/workspace/testdata/local/"
                    + "PostgresLocalJ6TestDataGateway.java");

    @Test
    void schemaAndGatewayKeepRowsEncryptedAndMakeCleanupAndReplayProvable() throws Exception {
        String sql;
        try (InputStream input = getClass().getResourceAsStream(MIGRATION)) {
            assertThat(input).as(MIGRATION).isNotNull();
            sql = new String(input.readAllBytes(), StandardCharsets.UTF_8)
                    .toLowerCase(java.util.Locale.ROOT);
        }
        String gateway = Files.readString(GATEWAY, StandardCharsets.UTF_8)
                .toLowerCase(java.util.Locale.ROOT);

        assertThat(sql)
                .contains("create table if not exists agent_j6_verified_test_data_specs")
                .contains("create table if not exists agent_j6_local_operation_reservations")
                .contains("create table if not exists agent_j6_local_datasets")
                .contains("create table if not exists agent_j6_cleanup_queue")
                .contains("create table if not exists agent_j6_receipt_verifications")
                .contains("pgp_sym_decrypt")
                .contains("encrypted_payload = null")
                .contains("delete from agent_j6_local_access_grants")
                .contains("delete from agent_j6_local_dataset_bindings")
                .contains("residual_object_count")
                .contains("pg_advisory_xact_lock")
                .contains("j6 immutable evidence cannot be changed")
                .contains("j6 encrypted payload cannot be replaced or restored")
                .contains("revoke all on table agent_j6_local_encryption_keys from public")
                .doesNotContain("on conflict do update");
        assertThat(gateway)
                .contains("insert into agent_j6_local_datasets")
                .contains("pgp_sym_encrypt")
                .contains("encrypted_payload")
                .contains("pgp_sym_decrypt");
    }
}
