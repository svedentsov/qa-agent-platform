package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushEvaluatorQualityPilotV752MigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V752__Add_evaluator_quality_annotation_pilots.sql"
    );
    private static final Path OPEN_API = Path.of(
        "src/main/resources/openapi/push-evaluator-quality-v1.json"
    );

    @Test
    void migrationMakesReplayAndReadySnapshotServerAuthoritative()
        throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("CREATE TABLE push_evaluator_quality_annotation_pilots")
            .contains("CREATE TABLE push_evaluator_quality_annotation_pilot_slots")
            .contains("NEW.status <> 'REQUESTED'")
            .contains("revision.purpose = 'CALIBRATION'")
            .contains("dataset.purpose = 'CALIBRATION'")
            .contains("item_lineage_digest")
            .contains("mode = 'PAIR'")
            .contains("mode = 'INITIAL_BASELINE'")
            .contains("baseline_version_id <> candidate_version_id")
            .contains("Annotation pilot has invalid exact slot shape")
            .contains("run_profile_publication_id")
            .contains("run.run_plan #>> '{request,profilePublicationId}'")
            .contains("run.run_plan ->> 'publicationId'")
            .contains("run.profile_publication_id = NEW.run_profile_publication_id")
            .contains("run_publication.id = NEW.run_profile_publication_id")
            .contains("run_publication.profile_id = base_publication.profile_id")
            .contains("evaluator_version.content_digest = NEW.artifact_digest")
            .contains("binding ->> 'definitionDigest'")
            .contains("= run_binding.artifact_digest")
            .contains("jsonb_array_length(")
            .contains("run_publication.evaluator_bindings_json")
            .doesNotContain(
                "NEW.run_profile_publication_id = NEW.profile_publication_id"
            )
            .doesNotContain(
                "run_binding.artifact_digest = NEW.artifact_digest"
            )
            .contains("Terminal annotation pilot is immutable")
            .contains("snapshot_hash")
            .contains("sample_size_method")
            .contains("ready_at");
    }

    @Test
    void annotationBatchCanOnlyBindAnExactReadyPilot() throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("ADD COLUMN pilot_snapshot_id UUID")
            .contains("fk_push_quality_annotation_batch_pilot_scope")
            .contains("Annotation batch pilot binding is immutable")
            .contains("READY annotation pilot snapshot is required")
            .contains("pilot.status <> 'READY'")
            .contains("NEW.pilot_snapshot IS DISTINCT FROM pilot.ready_snapshot")
            .contains("NEW.pilot_hash IS DISTINCT FROM pilot.snapshot_hash")
            .contains("NEW.target_size IS DISTINCT FROM pilot.target_size");
    }

    @Test
    void publicContractAcceptsOnlyPilotSnapshotIdAndNeverCallerCells()
        throws IOException {
        JsonNode specification = new ObjectMapper().readTree(
            Files.readString(OPEN_API)
        );
        JsonNode createBatch = specification.at(
            "/components/schemas/CreatePushQualityAnnotationBatchRequestV1"
        );
        JsonNode createPilot = specification.at(
            "/components/schemas/CreatePushEvaluatorQualityAnnotationPilotRequestV1"
        );
        String contract = specification.toString();

        assertThat(createBatch.path("required").toString())
            .contains("pilotSnapshotId");
        assertThat(createBatch.path("properties").has("pilot")).isFalse();
        assertThat(createBatch.at("/properties/pilotSnapshotId/format").asText())
            .isEqualTo("uuid");
        assertThat(createPilot.at("/properties/mode/$ref").asText())
            .endsWith("PushEvaluatorQualityComparisonTypeV1");
        assertThat(contract)
            .contains("annotation-pilots")
            .doesNotContain("jointCells", "PilotJointCell");
    }
}
