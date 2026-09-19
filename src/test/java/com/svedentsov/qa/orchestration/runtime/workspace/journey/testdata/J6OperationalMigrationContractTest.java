package com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class J6OperationalMigrationContractTest {
    private static final String MIGRATION =
            "/db/migration/V826__Store_j6_test_data_without_application_encryption.sql";
    private static final Path GATEWAY = Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/runtime/workspace/testdata/local/"
                    + "PostgresLocalJ6TestDataGateway.java");

    @Test
    void plaintextCutoverAndGatewayKeepCleanupAndReplayProvableWithoutCrypto() throws Exception {
        String sql;
        try (InputStream input = getClass().getResourceAsStream(MIGRATION)) {
            assertThat(input).as(MIGRATION).isNotNull();
            sql = new String(input.readAllBytes(), StandardCharsets.UTF_8)
                    .toLowerCase(java.util.Locale.ROOT);
        }
        String gateway = Files.readString(GATEWAY, StandardCharsets.UTF_8)
                .toLowerCase(java.util.Locale.ROOT);

        assertThat(sql)
                .contains("j6_plaintext_cutover_requires_verified_legacy_migration")
                .contains("drop column encryption_key_version")
                .contains("rename column encrypted_payload to payload_utf8")
                .contains("drop table agent_j6_local_encryption_keys")
                .contains("без прикладного шифрования")
                .contains("validate_agent_j6_dataset_transition")
                .contains("j6 payload cannot be replaced or restored")
                .contains("payload_utf8 = null")
                .contains("delete from agent_j6_local_access_grants")
                .contains("delete from agent_j6_local_dataset_bindings")
                .contains("residual_object_count")
                .contains("pg_advisory_xact_lock")
                .doesNotContain("on conflict do update");
        assertThat(gateway)
                .contains("insert into agent_j6_local_datasets")
                .contains("payload_utf8")
                .contains("content_hash")
                .doesNotContain("pgp_sym_encrypt")
                .doesNotContain("pgp_sym_decrypt")
                .doesNotContain("cipher")
                .doesNotContain("encryption_key")
                .doesNotContain("encrypted_payload")
                .doesNotContain("filesystem");
    }
}
