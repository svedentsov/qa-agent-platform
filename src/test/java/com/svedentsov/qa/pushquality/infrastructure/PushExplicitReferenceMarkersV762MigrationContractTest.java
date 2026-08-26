package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushExplicitReferenceMarkersV762MigrationContractTest {

    private static final String MIGRATION =
        "/db/migration/"
            + "V762__Publish_explicit_evaluator_reference_markers.sql";

    @Test
    void discoversEveryDeclaredReferenceFromImmutableContent() throws Exception {
        String targets = section(
            readMigration(),
            "CREATE TEMP TABLE explicit_reference_base_v762",
            "DO $base_guard_v762$"
        );

        assertThat(targets)
            .contains(
                "version.content_json -> 'requiredReferenceTypes'",
                "jsonb_array_elements_text",
                "definition.current_version_id",
                "definition.production_version_id",
                "definition.lifecycle_state = 'ACTIVE'",
                "'{{reference:' || reference_type || '}}'"
            )
            .doesNotContain("PROJECT_REFERENCE");
    }

    @Test
    void publishesImmutableSimpleRendererSuccessorsWithinDomainBudget()
        throws Exception {
        String sql = readMigration();

        assertThat(sql)
            .contains(
                "INSERT INTO push_evaluator_template_versions",
                "source.base_version_number + 1",
                "source.base_version_id",
                "'{{additionalInstructions}}'::text",
                "## Справочные данные",
            "source.successor_compiled_prompt",
            "> 16375",
            "push_v762_json_string",
            "codepoint > 65535",
            "high_surrogate",
            "low_surrogate",
            "explicit-reference-markers-v762"
            )
            .doesNotContain(
                "UPDATE push_evaluator_template_versions",
                "DELETE FROM push_evaluator_template_versions",
                "> 16384",
                "TRUNCATE TABLE"
            );
    }

    @Test
    void preservesNonRendererContentAndRuntimeModelWhileRecomputingLint()
        throws Exception {
        String sql = readMigration();

        assertThat(sql).contains(
            "source.successor_content_json #- '{rendererConfiguration}'",
            "source.base_content_json #- '{rendererConfiguration}'",
            "source.model_configuration_json",
            "source.runtime_configuration_json",
            "source.lint_issues_json",
            "source.successor_lint_issues_json",
            "PROMPT_REFERENCE_DECLARED_BUT_UNUSED",
            "PROMPT_NEAR_LIMIT",
            "> 13100",
            "definition.definition_revision + 1"
        );
    }

    @Test
    void createsAnExactSuccessorOfEveryAffectedCurrentDefaultProfile()
        throws Exception {
        String sql = readMigration();

        assertThat(sql).contains(
            "CREATE TEMP TABLE explicit_reference_profile_base_v762",
            "V762 default profile coverage drift",
            "uncovered_targets",
            "INSERT INTO push_evaluation_profiles",
            "jsonb_build_object('policy', base.successor_policy)",
            "INSERT INTO push_evaluation_profile_version_bindings",
            "INSERT INTO push_profile_publication_snapshots",
            "INSERT INTO push_evaluator_profile_publications",
            "INSERT INTO push_evaluator_profile_default_events",
            "INSERT INTO push_evaluation_profile_defaults",
            "base.profile_version + 1",
            "jsonb_array_length(publication.evaluator_bindings_json)",
            "EXPLICIT_REFERENCE_MARKERS_V762"
        );
    }

    @Test
    void verifiesAllMarkersAndRejectsSilentHeadOrProfileDrift()
        throws Exception {
        String sql = readMigration();

        assertThat(sql).contains(
            "V762 explicit reference base drift",
            "V762 ref-bound ACTIVE label drift",
            "definition.current_version_id IS DISTINCT FROM",
            "definition.production_version_id",
            "current-production-drift",
            "version-collision",
            "V762 default profile base drift",
            "V762 successor profile construction failed",
            "V762 verification failed",
            "definition_json",
            "successor_runtime_configuration_json",
            "successor_snapshot_fingerprint"
        );
    }

    private String readMigration() throws IOException {
        try (var stream = getClass().getResourceAsStream(MIGRATION)) {
            assertThat(stream).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String section(String value, String start, String end) {
        int startIndex = value.indexOf(start);
        int endIndex = value.indexOf(end, startIndex);
        assertThat(startIndex).isGreaterThanOrEqualTo(0);
        assertThat(endIndex).isGreaterThan(startIndex);
        return value.substring(startIndex, endIndex);
    }
}
