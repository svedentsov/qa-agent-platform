package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushQualityGoldenProgramV759MigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V759__Add_golden_held_out_annotation_lineage.sql"
    );

    @Test
    void separatesGoldenQueuesFromProductionPilotLineage() throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("source_type IN ('PRODUCTION_MONITORING', 'GOLDEN_HELD_OUT')")
            .contains("golden_program_id")
            .contains("golden_evaluator_plan_id")
            .contains("Golden annotation batch cannot use model-derived pilot evidence")
            .contains("READY annotation pilot snapshot is required")
            .contains("pilot_snapshot_id IS NULL")
            .contains("source_type = 'PRODUCTION_MONITORING'");
    }

    @Test
    void bindsEachGoldenUnitToOneEligibleIndependentSource() throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("golden_source_item_id")
            .contains("fk_push_quality_annotation_unit_golden_source")
            .contains("source.eligibility_status = 'ELIGIBLE'")
            .contains("source.content_sha256 = NEW.frozen_input_hash")
            .contains("NEW.inclusion_probability = 1")
            .contains("pushquality://projects/")
            .contains("/golden/")
            .contains("/source/")
            .contains("exact frozen corpus");
    }

    @Test
    void enforcesDesignatedBlindRolesAndUnifiedPublicationOwnership()
        throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("participant.participant_role = NEW.assignment_role")
            .contains("participant.revoked_at IS NULL")
            .contains("membership.revoked_at IS NULL")
            .contains("push_quality_golden_role_allowed_v758")
            .contains("Golden annotation queues cannot publish separate dataset revisions")
            .contains("batch.status = 'READY_TO_PUBLISH'")
            .doesNotContain("batch.status = 'PUBLISHED'\n+           AND batch.source_type = 'GOLDEN_HELD_OUT'");
    }

    @Test
    void requiresOneClosedQueueForEveryFrozenEvaluatorPlan()
        throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("Golden labeling requires one exact queue for every evaluator plan")
            .contains("plan.status = 'LABELING'")
            .contains("batch.golden_program_id = plan.program_id")
            .contains("batch.golden_evaluator_plan_id = plan.id")
            .contains("status <> 'PLANNED' OR annotation_batch_id IS NULL")
            .contains("PLANNED Golden evaluator cannot bind an annotation queue")
            .contains("DEFERRABLE INITIALLY DEFERRED")
            .contains("push-quality-golden-held-out-retention-v1");
    }
}
