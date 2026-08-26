package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushSemanticRemediationV730MigrationContractTest {

    private static final String MIGRATION =
            "/db/migration/"
                    + "V730__Remediate_confirmed_semantic_false_positives.sql";

    @Test
    void publishesFiveDriftTolerantImmutableSuccessors()
            throws IOException {
        String sql = migration();

        assertThat(sql)
                .contains("'TOV_PART_INDEPENDENCE',\n    13,\n    56,")
                .contains("'TOV_CONCISE_STYLE',\n    14,\n    42,")
                .contains("'TOV_SEMANTIC_REDUNDANCY',\n    4,\n    4,")
                .contains("'TOV_RUSSIAN_COLLOCATION',\n    10,\n    10,")
                .contains("'TOV_FORMAT_FIT',\n    19,\n    52,")
                .contains("source.version_number < source.minimum_base_version")
                .contains("source.audited_base_version")
                .contains("jsonb_array_length(source.examples) < 3")
                .contains("example ->> 'kind' = 'GOOD'")
                .contains("example ->> 'kind' = 'BAD'")
                .contains("example ->> 'kind' = 'BOUNDARY'")
                .contains("'{sourceTrace}'")
                .contains("push-evaluator-source-trace-v1")
                .contains("push-evaluator-template-content-v4")
                .contains("ea7f47ff308f9a9d973c828a0e7714841e45c95418cccdec0027b5e02270ff12")
                .contains("NOT coalesce((")
                .contains("semantic_remediation_unaffected_v730")
                .contains("source.version_number + 1")
                .doesNotContain("source.version_number <> source.audited_base_version")
                .contains("version.model_configuration_json IS DISTINCT FROM")
                .contains("version.runtime_configuration_json IS DISTINCT FROM")
                .contains("version.content_json #> '{applicability}' IS DISTINCT FROM")
                .contains("definition.description IS DISTINCT FROM")
                .contains("definition_revision = definition.definition_revision + 1")
                .doesNotContain("UPDATE push_evaluator_template_versions")
                .doesNotContain("SET description")
                .doesNotContain("push_evaluation_profile_publications");
    }

    @Test
    void treatsDemonstrativeDeterminersAsLocallyResolved()
            throws IOException {
        String prompt = prompt("part_independence_v730");

        assertThat(prompt)
                .contains("«эта овощная смесь»")
                .contains("«в этом йогурте»")
                .contains("Не считайте скрытой ссылкой согласованный определитель")
                .contains("Не требуйте для такого определителя существительное раньше него")
                .contains("Эта овощная смесь подходит для жарки")
                .contains("В этом йогурте нет добавленного сахара")
                .contains("Пополняем её привычными средствами")
                .doesNotContain("найдите явно названную опору раньше");
        assertCommonContract(prompt);
    }

    @Test
    void limitsConcisionToActuallyDeletableWording()
            throws IOException {
        String prompt = prompt("concise_style_v730");

        assertThat(prompt)
                .contains("можно удалить из его поля без потери")
                .contains("Йогурт от простуды")
                .contains("Краковская колбаса уже в приложении")
                .contains("Краковская колбаса подходит для гриля")
                .contains("повтор сценария между полями находится вне области")
                .contains("Лишних словесных конструкций не обнаружено.")
                .contains("если захотите");
        assertCommonContract(prompt);
    }

    @Test
    void preservesTheDifferenceBetweenSugarAndAddedSugar()
            throws IOException {
        String prompt = prompt("semantic_redundancy_v730");

        assertThat(prompt)
                .contains("«Без сахара» означает отсутствие сахара вообще")
                .contains("«нет добавленного сахара» отрицает только добавление сахара")
                .contains("утверждения имеют разный объём")
                .contains("Запрещено называть их эквивалентными")
                .contains("полностью взаимозаменяемы");
        assertCommonContract(prompt);
    }

    @Test
    void keepsHealthAndPropertyGroundingOutsideCollocation()
            throws IOException {
        String prompt = prompt("russian_collocation_v730");

        assertThat(prompt)
                .contains("медицинское, оздоровительное или физиологическое обещание")
                .contains("истинность свойства товара")
                .contains("совместимость буквального свойства с конкретным продуктом")
                .contains("Йогурт от простуды")
                .contains("оздоровительное обещание, а не дефект лексической сочетаемости")
                .contains("reason обязан назвать точное ненормативное сочетание")
                .contains("минимальную отличающуюся замену")
                .contains("играет большое значение")
                .contains("имеет большое значение")
                .doesNotContain("Сочный тост из хлеба")
                .doesNotContain("проверьте, поддержано ли физическое свойство");
        assertCommonContract(prompt);
    }

    @Test
    void formatReasonUsesRussianNamesInsteadOfMandatoryLatinLabels()
            throws IOException {
        String prompt = prompt("format_fit_v730");

        assertThat(prompt)
                .contains("«связность», «условия», «понятность», «пригодность»")
                .contains("Не используйте латинские однобуквенные метки")
                .contains("итоговая оценка")
                .contains("Оценка формата:")
                .doesNotContain("T=")
                .doesNotContain("C=")
                .doesNotContain("S=")
                .doesNotContain("P=")
                .doesNotContain("Product-first")
                .doesNotContain("пригодность для push");
        assertCommonContract(prompt);
    }

    private void assertCommonContract(String prompt) {
        assertThat(prompt)
                .startsWith("ОТВЕЧАЙТЕ ТОЛЬКО ПО-РУССКИ.")
                .contains("reason — одно полное предложение")
                .contains("полями reason, evidence, score именно в этом порядке")
                .contains("затем последним вычислите score");
        assertThat(prompt.getBytes(StandardCharsets.UTF_8).length + 9)
                .isLessThanOrEqualTo(16_384);
    }

    private String migration() throws IOException {
        try (var stream = getClass().getResourceAsStream(MIGRATION)) {
            assertThat(stream).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private String prompt(String tag) throws IOException {
        String sql = migration();
        String delimiter = "$" + tag + "$";
        int start = sql.indexOf(delimiter);
        int end = sql.indexOf(delimiter, start + delimiter.length());
        assertThat(start).isGreaterThanOrEqualTo(0);
        assertThat(end).isGreaterThan(start);
        return sql.substring(start + delimiter.length(), end);
    }
}
