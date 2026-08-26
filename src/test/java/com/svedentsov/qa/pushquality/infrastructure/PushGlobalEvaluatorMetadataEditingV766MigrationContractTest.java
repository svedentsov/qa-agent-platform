package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushGlobalEvaluatorMetadataEditingV766MigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V766__Allow_global_evaluator_metadata_editing.sql"
    );

    @Test
    void permitsOnlyRevisionedMetadataOrExistingRoutingMutations() throws IOException {
        String sql = Files.readString(MIGRATION, StandardCharsets.UTF_8);

        assertThat(sql).contains(
                "metadata_changed := NEW.label IS DISTINCT FROM OLD.label",
                "NEW.description IS DISTINCT FROM OLD.description",
                "routing_changed := NEW.current_version_id",
                "OR metadata_changed = routing_changed",
                "NEW.definition_revision <> OLD.definition_revision + 1",
                "OLD.lifecycle_state = 'DRAFT'",
                "NEW.lifecycle_state = 'ACTIVE'",
                "only an empty global evaluator draft can be deleted"
        ).doesNotContain(
                "ALTER TABLE push_evaluator_template_versions",
                "DISABLE TRIGGER",
                "GRANT UPDATE"
        );
    }
}
