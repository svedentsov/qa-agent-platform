package com.svedentsov.qa.shared.security.auth;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class LoginThrottleMigrationContractTest {

    @Test
    void migrationCreatesBoundedFingerprintOnlySharedState() throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/V436__Create_distributed_login_throttle.sql"
        ));

        assertThat(sql)
                .contains("CREATE TABLE auth_login_throttle_states")
                .contains("CREATE TABLE auth_login_throttle_capacity")
                .contains("tracked_keys")
                .contains("subject_hash")
                .contains("username_hash")
                .contains("expires_at")
                .contains("AFTER INSERT ON auth_login_throttle_states")
                .contains("AFTER DELETE ON auth_login_throttle_states")
                .contains("GRANT SELECT, INSERT, UPDATE, DELETE")
                .doesNotContain("remote_address")
                .doesNotContain("email_address")
                .doesNotContain("raw_username");
    }
}
