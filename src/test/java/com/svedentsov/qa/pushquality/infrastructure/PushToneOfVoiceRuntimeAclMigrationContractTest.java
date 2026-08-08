package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushToneOfVoiceRuntimeAclMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V534__Normalize_tone_of_voice_runtime_acl.sql"
    );

    @Test
    void clearsFreshDatabaseDefaultsBeforeGrantingExactRuntimeAccess()
            throws Exception {
        String sql = Files.readString(MIGRATION, StandardCharsets.UTF_8);

        assertThat(sql).contains(
                "REVOKE ALL PRIVILEGES ON TABLE",
                "push_profile_v3_publication_snapshots",
                "push_tone_of_voice_run_contexts",
                "push_tone_of_voice_row_contexts",
                "push_tov_calibration_corpora",
                "push_tov_calibration_reports",
                "push_tov_calibration_jobs",
                "FROM qa_runtime",
                "GRANT SELECT, INSERT ON TABLE",
                "GRANT SELECT ON TABLE",
                "GRANT SELECT, INSERT, UPDATE ON TABLE"
        ).doesNotContain(
                "GRANT ALL",
                "GRANT SELECT, INSERT, UPDATE, DELETE"
        );
        assertThat(sql.indexOf("REVOKE ALL PRIVILEGES ON TABLE"))
                .isLessThan(sql.indexOf("GRANT SELECT, INSERT ON TABLE"));
    }
}
