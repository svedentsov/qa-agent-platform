package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushQualityGoldenWorkingRevisionV817MigrationContractTest {

    private static final String MIGRATION =
        "V817__Allow_working_revisions_for_published_golden_datasets.sql";

    @Test
    void permitsCrudOnMaterializedWorkingHeadBeforeAndAfterPublication()
        throws Exception {
        String sql = migration();

        assertThat(sql).contains(
            "working_head := protected_column = 'dataset_id'",
            "TG_TABLE_NAME = 'push_quality_dataset_items'",
            "TG_OP = 'INSERT'",
            "TG_OP = 'UPDATE'",
            "NEW.lifecycle IN ('ACTIVE', 'ARCHIVED')",
            "TG_TABLE_NAME = 'push_quality_dataset_revisions'"
        ).doesNotContain(
            "golden.status = 'PUBLISHED'"
        );
    }

    @Test
    void preservesCertifiedAndLegacyEvidence() throws Exception {
        String sql = migration();

        assertThat(sql).contains(
            "Legacy Golden release dataset is immutable",
            "candidate.revision_id = NEW.id",
            "protected_column := 'revision_id'"
        ).doesNotContain(
            "TG_OP = 'DELETE' THEN\n            RETURN OLD",
            "UPDATE push_quality_dataset_revision_items",
            "DELETE FROM push_quality_dataset_revision_items"
        );
    }

    @Test
    void acceptsOnlyTheTransactionalDatasetHeadBump() throws Exception {
        String sql = migration();

        assertThat(sql).contains(
            "NEW.name = OLD.name",
            "NEW.description = OLD.description",
            "NEW.purpose = OLD.purpose",
            "NEW.status = OLD.status",
            "NEW.status = 'ACTIVE'",
            "NEW.revision = OLD.revision + 1",
            "Certified Golden revision is immutable; mutate only its working head"
        );
    }

    private String migration() throws Exception {
        try (var input = getClass().getResourceAsStream(
            "/db/migration/" + MIGRATION
        )) {
            assertThat(input).isNotNull();
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
