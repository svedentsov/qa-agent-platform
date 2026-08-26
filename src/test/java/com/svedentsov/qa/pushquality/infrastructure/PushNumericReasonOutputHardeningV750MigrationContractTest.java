package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushNumericReasonOutputHardeningV750MigrationContractTest {

    private static final String MIGRATION =
        "/db/migration/V750__Harden_number_noun_reason_examples.sql";

    @Test
    void createsOneImmutableSuccessorAndPreservesUnrelatedDefinitions()
        throws IOException {
        String sql = migration();

        assertThat(sql)
            .contains("TOV_NUMBER_NOUN_AGREEMENT")
            .contains("source_count = 0")
            .contains("base_created_by <> 'constructor-linked-prompt-v732'")
            .contains("reason-output-hardening-v750")
            .contains("successor.base_version_id")
            .contains("number_noun_definition_snapshot_v750")
            .contains("definition.current_version_id = source.base_version_id")
            .doesNotContain("UPDATE push_evaluator_template_versions");
    }

    @Test
    void replacesAllThreeStockReasonsWithObservableGrammarExplanations()
        throws IOException {
        String sql = migration();

        assertThat(sql)
            .contains("Доставка за 15 минут")
            .contains("после 15 существительное стоит в родительном падеже")
            .contains("после 2 требуется форма «заказа»")
            .contains("после 15 требуется форма «заказов»")
            .contains("successor_content_json #- '{examples}'")
            .contains("successor_compiled_prompt")
            .contains("octet_length(convert_to(")
            .contains("+ 9 > 16384");
    }

    private String migration() throws IOException {
        try (var stream = getClass().getResourceAsStream(MIGRATION)) {
            assertThat(stream).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
