package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushEvaluatorPromptLegacyMappingMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V544__Map_legacy_profile_prompts_to_"
                    + "evaluator_versions.sql"
    );

    @Test
    void keepsLegacyRowsImmutableAndMapsOnlyExactStoredVersions()
            throws Exception {
        String sql = Files.readString(
                MIGRATION,
                StandardCharsets.UTF_8
        );

        assertThat(sql)
                .contains("CREATE TABLE push_evaluator_prompt_legacy_mappings")
                .contains("legacy_prompt_version_id UUID NOT NULL")
                .contains("evaluator_version_id UUID NOT NULL")
                .contains("decision_fingerprint CHAR(64) NOT NULL")
                .contains("REFERENCES push_semantic_task_profile_versions")
                .contains("REFERENCES push_evaluator_prompt_versions")
                .contains("reject_pushquality_append_only_mutation()")
                .doesNotContain("UPDATE push_semantic_task_profile_versions")
                .doesNotContain("DELETE FROM push_semantic_task_profile_versions")
                .doesNotContain("UPDATE push_profile_v3_publication_snapshots")
                .doesNotContain("DELETE FROM push_profile_v3_publication_snapshots");
    }
}
