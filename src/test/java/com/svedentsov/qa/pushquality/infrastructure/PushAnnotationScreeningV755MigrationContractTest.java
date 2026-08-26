package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushAnnotationScreeningV755MigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V755__Fix_annotation_screening_exact_lineage_guard.sql"
    );

    @Test
    void validatesContentAndDefinitionDigestsAgainstTheirOwnArtifacts()
        throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("evaluator_version.content_digest = NEW.artifact_digest")
            .contains("actual_binding ->> 'definitionDigest'")
            .contains("= binding.artifact_digest")
            .contains("run.run_plan #>> '{request,profilePublicationId}'")
            .contains("jsonb_array_length(")
            .contains("run.purpose = 'SCREENING'")
            .doesNotContain("binding.artifact_digest = NEW.artifact_digest");
    }
}
