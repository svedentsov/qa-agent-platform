package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushSpecificityBenefitFalsePositiveMigrationContractTest {

    private static final String MIGRATION =
        "/db/migration/V729__Close_specificity_and_user_benefit_false_positives.sql";

    @Test
    void publishesOnlyTheTwoImmutableSuccessorsAndPreservesContracts()
        throws IOException {
        String sql = readMigration();

        assertThat(sql)
            .contains("'TOV_MESSAGE_SPECIFICITY',\n    3,\n    3,")
            .contains("'TOV_USER_BENEFIT',\n    17,\n    61,")
            .contains("version.version_number AS base_version_number")
            .contains("source.base_version_number + 1")
            .contains("source.base_version_number < source.minimum_base_version")
            .contains("IF actual_count <> 2 OR invalid_rows IS NOT NULL")
            .contains("version.model_configuration_json IS DISTINCT FROM")
            .contains("version.runtime_configuration_json IS DISTINCT FROM")
            .contains("version.content_json #> '{applicability}' IS DISTINCT FROM")
            .contains("definition.label <> source.base_label")
            .contains("definition.description <> source.base_description")
            .contains("editorial_false_positive_unaffected_v729")
            .doesNotContain("DELETE FROM push_evaluator_template_versions")
            .doesNotContain("push_evaluation_profile_publications")
            .doesNotContain("SET label =")
            .doesNotContain("description = source")
            .doesNotContain("family_code = source")
            .doesNotContain("lifecycle_state = source");
    }

    @Test
    void specificityUsesClosedChecklistAndLocksAllObservedPositiveSignals()
        throws IOException {
        String prompt = extractPrompt(readMigration(), "$specificity_v729$");

        assertThat(prompt)
            .contains("ОБЯЗАТЕЛЬНЫЙ ЧЕК-ЛИСТ ПЕРЕД ОЦЕНКОЙ")
            .contains("ЗАКРЫТАЯ ТАБЛИЦА РЕШЕНИЙ")
            .contains("Призыв к действию не обязателен")
            .contains("Нельзя применять В или Г, если хотя бы один класс получил ДА")
            .contains("Доставка от 15 минут")
            .contains("Продукты уже в приложении")
            .contains("Витамин Д поддерживает нормальную работу иммунной системы")
            .contains("Йогурт снижает риск простуды")
            .contains("Йогурт укрепляет иммунитет и снижает риск простуды")
            .contains("В этом йогурте нет добавленного сахара")
            .contains("Эта овощная смесь подходит для жарки")
            .contains("Краковская колбаса уже в приложении")
            .contains("Краковская колбаса подходит для гриля")
            .contains("Йогурт без сахара подходит для завтрака")
            .contains("запрещено писать об отсутствии действия, условия, состояния или детали")
            .contains("Запрещено утверждать, что этот класс отсутствует")
            .contains("При score=1 evidence=[]")
            .contains("JSON с полями reason, evidence, score именно в этом порядке")
            .contains("score вычислите и запишите последним");
        assertThat(prompt.getBytes(StandardCharsets.UTF_8).length + 9)
            .isLessThanOrEqualTo(16_384);
    }

    @Test
    void userBenefitClosesTheThreeObservedCalibrationBranches()
        throws IOException {
        String prompt = extractPrompt(readMigration(), "$benefit_v729$");

        assertThat(prompt)
            .contains("ОБЯЗАТЕЛЬНЫЙ ЧЕК-ЛИСТ ПЕРЕД ОЦЕНКОЙ")
            .contains("ЗАКРЫТАЯ ТАБЛИЦА РЕШЕНИЙ")
            .contains("не проверяя истинность фактов, медицинских утверждений")
            .contains("Нельзя применять В или Г при найденном результате, выборе или сценарии")
            .contains("Йогурт укрепляет иммунитет и снижает риск простуды")
            .contains("score=0.95. Допустимый диапазон только 0.90–1")
            .contains("В этом йогурте нет добавленного сахара")
            .contains("score=0.75. Допустимый диапазон только 0.65–0.89")
            .contains("Эта овощная смесь подходит для жарки")
            .contains("score=0.78. Допустимый диапазон только 0.65–0.89")
            .contains("Копируйте quote посимвольно")
            .contains("При score<1 evidence обязательно непуст")
            .contains("JSON с полями reason, evidence, score именно в этом порядке")
            .contains("score вычислите и запишите последним");
        assertThat(prompt.getBytes(StandardCharsets.UTF_8).length + 9)
            .isLessThanOrEqualTo(16_384);
    }

    private String readMigration() throws IOException {
        try (var stream = getClass().getResourceAsStream(MIGRATION)) {
            assertThat(stream).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private String extractPrompt(String sql, String delimiter) {
        int start = sql.indexOf(delimiter);
        int end = sql.indexOf(delimiter, start + delimiter.length());
        assertThat(start).isGreaterThanOrEqualTo(0);
        assertThat(end).isGreaterThan(start);
        return sql.substring(start + delimiter.length(), end);
    }
}
