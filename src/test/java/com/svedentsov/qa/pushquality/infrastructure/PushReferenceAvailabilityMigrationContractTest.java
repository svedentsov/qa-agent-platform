package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushReferenceAvailabilityMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V603__Quarantine_reference_incomplete_project_evaluators.sql"
    );
    private static final Pattern MAPPING = Pattern.compile(
        "\\('([A-Z0-9_]+)', ARRAY\\[([^]]+)\\]\\)"
    );

    @Test
    void quarantinesOnlyIncompleteExactReferenceBindingsWithoutLatestFallback()
        throws Exception {
        String migration = Files.readString(MIGRATION);
        Matcher matcher = MAPPING.matcher(migration);
        Map<String, Integer> slotsByCode = new LinkedHashMap<>();
        while (matcher.find()) {
            int slots = (int) Arrays.stream(matcher.group(2).split(","))
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .count();
            slotsByCode.put(matcher.group(1), slots);
        }

        assertThat(slotsByCode).hasSize(28);
        assertThat(slotsByCode.values().stream().mapToInt(Integer::intValue)
            .sum()).isEqualTo(50);
        assertThat(slotsByCode).containsEntry(
            "TOV_CRM_NUMBER_EXCEPTION",
            1
        ).containsEntry(
            "TOV_EDITORIAL_LEXICON",
            3
        );

        assertThat(migration).contains(
            "DROP CONSTRAINT IF EXISTS chk_push_evaluator_definition_lifecycle",
            "ADD CONSTRAINT chk_push_evaluator_definition_lifecycle",
            "lifecycle_state IN ('DRAFT', 'ACTIVE', 'ARCHIVED')",
            "definition.ownership_kind = 'PACKAGED'",
            "definition.lifecycle_state = 'ACTIVE'",
            "prompt_definition.current_version_id =",
            "prompt_definition.production_version_id",
            "input.value ->> 'source' = 'PROJECT_REFERENCE'",
            "input.value ->> 'required' = 'true'",
            "dictionary.id = CASE",
            "dictionary.status = 'PUBLISHED'",
            "SET lifecycle_state = 'DRAFT'",
            "'MADE_DRAFT'",
            "mapped_count <> 28",
            "mapped_slots <> 50"
        ).doesNotContain(
            "ownership_kind <> 'PACKAGED'",
            "ORDER BY dictionary.version DESC",
            "MAX(dictionary.version)",
            "findLatestPublished",
            "UPDATE push_evaluator_prompt_versions",
            "DELETE FROM push_evaluator_prompt_versions"
        );
    }
}
