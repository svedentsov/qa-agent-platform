package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushConstructorLinkedPromptsV732MigrationContractTest {

    private static final String MIGRATION =
        "/db/migration/"
            + "V732__Link_constructor_fields_to_llm_prompts.sql";

    @Test
    void publishesOneImmutableLinkedSuccessorForEveryActiveLlmEvaluator()
        throws IOException {
        String sql = migration();

        assertThat(sql)
            .contains("requires the complete active LLM catalog")
            .contains("56..63 heads")
            .contains("push-evaluator-template-renderer-configuration-v3")
            .contains("chk_push_evaluator_template_renderer_configuration")
            .contains("'push-evaluator-template-content-v4'")
            .contains("constructor-linked-prompt-v732")
            .contains("source.base_version_number + 1")
            .contains("successor-version-collision")
            .contains("definition.current_version_id = source.base_version_id")
            .contains("constructor_definition_snapshot_v732")
            .contains("source.model_configuration_json")
            .contains("source.runtime_configuration_json")
            .doesNotContain("UPDATE push_evaluator_template_versions")
            .doesNotContain("mechanism = 'DETERMINISTIC'");
    }

    @Test
    void linksEveryVisibleConstructorFieldAndKeepsScoreLast()
        throws IOException {
        String sql = migration();

        for (String placeholder : List.of(
            "additionalInstructions", "objective", "judgeRole",
            "metricDefinition", "allowedInputs", "applicability",
            "procedure", "highScoreCriteria", "lowScoreCriteria",
            "reasonPolicy", "evidencePolicy", "exclusions", "exceptions",
            "requiredContext", "anchors", "examples"
        )) {
            assertThat(sql).contains("{{" + placeholder + "}}");
        }
        assertThat(sql)
            .contains("поля должны идти в порядке reason, evidence, score")
            .contains("score — последнее поле")
            .doesNotContain("{{evaluatorCode}}");
    }

    @Test
    void preservesCalibratedInstructionsWithoutInternalRoutingCodes()
        throws IOException {
        String sql = migration();

        assertThat(sql)
            .contains("v732_without_internal_codes")
            .contains("проверка «")
            .contains("АЛГОРИТМ ДЛЯ ТЕКУЩЕГО СООБЩЕНИЯ:")
            .contains("КАЛИБРОВАННАЯ ШКАЛА И ПОРЯДОК РЕШЕНИЯ.")
            .contains("Граница области:")
            .contains("Определите, использует ли push существенный смысл")
            .contains("'(TOV|INSIGHT)_[A-Z0-9_]+'");
    }

    private String migration() throws IOException {
        try (var stream = getClass().getResourceAsStream(MIGRATION)) {
            assertThat(stream).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
