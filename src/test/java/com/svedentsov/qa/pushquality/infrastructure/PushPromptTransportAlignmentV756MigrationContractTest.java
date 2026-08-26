package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushPromptTransportAlignmentV756MigrationContractTest {

    private static final String MIGRATION =
        "/db/migration/"
            + "V756__Align_evaluator_prompts_with_markdown_reference_transport.sql";

    @Test
    void publishesFourImmutableSuccessorsWithoutRewritingHistory() throws IOException {
        String sql = readMigration();

        assertThat(sql)
            .contains(
                "'TOV_CRM_NUMBER_EXCEPTION'",
                "'TOV_PRODUCT_SCENARIO_FIT'",
                "'TOV_QUESTION_MARK'",
                "'TOV_RUSSIAN_LANGUAGE_CORRECTNESS'",
                "source.base_version_number + 1",
                "INSERT INTO push_evaluator_template_versions",
                "prompt-transport-alignment-v756",
                "prompt_transport_definition_snapshot_v756"
            )
            .doesNotContain(
                "UPDATE push_evaluator_template_versions",
                "DELETE FROM push_evaluator_template_versions",
                "DELETE FROM push_evaluator_template_definitions",
                "TRUNCATE TABLE"
            );
    }

    @Test
    void describesMarkdownReferencesWithoutLeakingTransportVocabulary() throws IOException {
        String instruction = productInstruction(readMigration());

        assertThat(instruction)
            .contains(
                "Markdown-таблицу «Справочные данные — Каталог продуктов»",
                "«Подходящих записей нет»",
                "с полями reason, evidence, score именно в этом порядке",
                "затем последним вычислите score"
            )
            .doesNotContain(
                "reference_product_catalog",
                "contentState",
                "versionRef",
                "PROJECT_REFERENCE",
                "entries"
            );
    }

    @Test
    void replacesTheInternalRussianEvaluatorCodeWithHumanReadableScope() throws IOException {
        String sql = readMigration();

        assertThat(sql)
            .contains(
                "Проверьте нормативность русского языка только в полях title и description.",
                "Выполните только TOV_RUSSIAN_LANGUAGE_CORRECTNESS",
                "source.base_version_number + 1"
            )
            .doesNotContain(
                "DELETE FROM push_evaluator_template_versions"
            );
    }

    @Test
    void replacesInternalCodesInTheRemainingProductionPrompts() throws IOException {
        String sql = readMigration();

        assertThat(sql)
            .contains(
                "Область проверки · Числовое отклонение подтверждено происхождением из CRM.",
                "Область проверки · Отсутствие вопросительного знака в заголовке и описании."
            );
    }

    private String readMigration() throws IOException {
        try (var stream = getClass().getResourceAsStream(MIGRATION)) {
            assertThat(stream).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private String productInstruction(String sql) {
        String delimiter = "$product_instruction_v756$";
        int start = sql.indexOf(delimiter);
        int end = sql.indexOf(delimiter, start + delimiter.length());
        assertThat(start).isGreaterThanOrEqualTo(0);
        assertThat(end).isGreaterThan(start);
        return sql.substring(start + delimiter.length(), end);
    }
}
