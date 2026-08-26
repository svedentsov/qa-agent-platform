package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushPromptLabelCleanupV731MigrationContractTest {

    private static final String MIGRATION =
            "/db/migration/V731__Remove_duplicate_prompt_labels.sql";

    @Test
    void createsOnlyMechanicalDriftTolerantImmutableSuccessors()
            throws IOException {
        String sql = migration();

        assertThat(sql)
                .contains("version.compiled_prompt LIKE '%Reason: Reason:%'")
                .contains("version.compiled_prompt LIKE '%Evidence: Evidence:%'")
                .contains("'Reason: Reason:',\n               'Reason:'")
                .contains("'Evidence: Evidence:',\n           'Evidence:'")
                .contains("source.base_version_number + 1")
                .contains("successor-version-collision")
                .contains("definition.current_version_id = source.base_version_id")
                .contains("'{rendererConfiguration,promptTemplate}'")
                .contains("#- '{rendererConfiguration,promptTemplate}'")
                .contains("prompt-label-cleanup-v731")
                .contains("source.model_configuration_json")
                .contains("source.runtime_configuration_json")
                .contains("source.lint_issues_json")
                .contains("prompt_label_definition_snapshot_v731")
                .contains("NOT EXISTS (\n                       SELECT 1")
                .doesNotContain("UPDATE push_evaluator_template_versions")
                .doesNotContain("SET description")
                .doesNotContain("reason punctuation");
    }

    @Test
    void verifiesExactReplacementAndScoreContractByConstruction()
            throws IOException {
        String sql = migration();

        assertThat(sql)
                .contains("source.cleaned_compiled_prompt IS DISTINCT FROM replace(")
                .contains("source.cleaned_compiled_prompt LIKE '%Reason: Reason:%'")
                .contains("source.cleaned_compiled_prompt LIKE '%Evidence: Evidence:%'")
                .contains("source.successor_content_json #>>")
                .contains("source.cleaned_compiled_prompt")
                .contains("version_number = source.base_version_number + 1")
                .contains("successor.compiled_prompt <>")
                .contains("source.cleaned_compiled_prompt");
    }

    private String migration() throws IOException {
        try (var stream = getClass().getResourceAsStream(MIGRATION)) {
            assertThat(stream).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
