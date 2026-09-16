package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushProfileContentAllowancesRemovalMigrationContractTest {

    @Test
    void removesTheRetiredProfileFieldAndProtectsActiveStores() throws Exception {
        String migration = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V866__Remove_profile_content_allowances.sql"
        ));

        assertThat(migration)
            .contains("push_v866_profile_form_digest")
            .contains("push_v866_snapshot_fingerprint_map")
            .contains("push_evaluation_profile_drafts")
            .contains("push_profile_publication_snapshots")
            .contains("push_evaluation_profiles")
            .contains("push_evaluator_profile_publications")
            .contains("config_fingerprint")
            .contains("DISABLE TRIGGER USER")
            .contains("ENABLE TRIGGER USER")
            .contains("- 'allowances'")
            .contains("no_removed_content")
            .contains("active profile stores still contain removed content");
    }
}
