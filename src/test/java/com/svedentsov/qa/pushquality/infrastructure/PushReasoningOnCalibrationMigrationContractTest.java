package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushReasoningOnCalibrationMigrationContractTest {

    @Test
    void userBenefitKeepsProductFloorAndScenarioMaximum()
        throws IOException {
        String sql = migration(
            "V646__Calibrate_user_benefit_on_observed_product_scenarios.sql"
        );

        assertForwardOnly(sql).contains(
            "Если в reason назван товар или категория, score=0 запрещён",
            "Собрали солёные снеки для перекуса",
            "Освежаемся газированной минералкой",
            "поле score должно быть последним"
        );
    }

    @Test
    void insightLanguageDistinguishesRealAndInventedDefects()
        throws IOException {
        String sql = migration(
            "V647__Calibrate_insight_russian_language_on_observed_forms.sql"
        );

        assertForwardOnly(sql).contains(
            "один конкретный горячий блюдо",
            "стабильной предпочтительности",
            "12 из 21 заказа",
            "«томаты» и «помидоры»",
            "отдельно взяты безлактозная сметана и безлактозное молоко",
            "нормативны",
            "поле score должно быть последним"
        );
    }

    @Test
    void insightAlignmentReceivesOnlyInsightFields()
        throws IOException {
        String sql = migration(
            "V648__Scope_insight_alignment_to_insight_fields.sql"
        );

        assertForwardOnly(sql)
            .contains(
                "Текст push не передаётся этой проверке",
                "'source', 'INSIGHT_TITLE'",
                "'source', 'INSIGHT_DESCRIPTION'",
                "jsonb_array_length(version.runtime_configuration_json->'inputs') = 3"
            )
            .contains("input->>'source' IN ('TITLE', 'DESCRIPTION', 'CAMPAIGN_TYPE')");
    }

    @Test
    void informationOrderAcceptsShortProductFirstCopy()
        throws IOException {
        String sql = migration(
            "V649__Calibrate_information_order_for_short_product_first_copy.sql"
        );

        assertForwardOnly(sql).contains(
            "Собрали творожные глазированные десерты для уютного вечера",
            "Score=0 допустим только",
            "товар уже назван в начале",
            "поле score должно быть последним"
        );
    }

    @Test
    void pushLanguageRejectsIdenticalCorrectionsAndValidatesLists()
        throws IOException {
        String sql = migration(
            "V650__Calibrate_push_russian_language_on_valid_lists.sql"
        );

        assertForwardOnly(sql).contains(
            "«Томаты» вместо «Томаты»",
            "Такой ответ неверен",
            "энергетики, тоник и лимонад без градусов",
            "«томаты» и «помидоры»",
            "Молочное без лактозы",
            "нормативен",
            "поле score должно быть последним"
        );
    }

    @Test
    void partCoherenceRecognizesConceptualBridges()
        throws IOException {
        String sql = migration(
            "V651__Calibrate_part_coherence_for_conceptual_bridges.sql"
        );

        assertForwardOnly(sql).contains(
            "Вечер на диване",
            "Собрали солёные снеки для перекуса",
            "Диванный вечер",
            "Собрали чипсы и сухарики",
            "Важная мелочь",
            "Женские прокладки",
            "поле score должно быть последним"
        );
    }

    @Test
    void observedFormatConcisionEmojiAndRepetitionDefectsAreCalibrated()
        throws IOException {
        String sql = migration(
            "V652__Calibrate_observed_format_concision_emoji_repetition.sql"
        );

        assertForwardOnly(sql).contains(
            "TOV_FORMAT_FIT",
            "Диванный вечер",
            "TOV_CONCISE_STYLE",
            "когда хочется перекусить",
            "TOV_EMOJI_WORD_REPLACEMENT",
            "Мурлыка ждёт 🐈",
            "TOV_WORD_REPETITION",
            "совпадает только предлог «к»",
            "V652 observed calibration anchors are incomplete"
        );
    }

    @Test
    void friendlyToneDoesNotTreatANeutralProblemAsHostility()
        throws IOException {
        String sql = migration(
            "V653__Calibrate_friendly_tone_for_neutral_negative_situations.sql"
        );

        assertForwardOnly(sql).contains(
            "TOV_FRIENDLY_TONE",
            "Батарейка садится",
            "нейтральная метафора состояния энергии",
            "Причина «негативное выражение»",
            "поле score должно быть последним"
        );
    }

    @Test
    void reasoningOnAuditDefectsReceiveForwardOnlySuccessors()
        throws IOException {
        String sql = migration(
            "V662__Stabilize_reasoning_on_semantic_evaluators.sql"
        );

        assertForwardOnly(sql).contains(
            "TOV_INFORMATION_ORDER",
            "TOV_PERSONALIZATION_GROUNDING",
            "TOV_FORMAT_FIT",
            "TOV_RUSSIAN_LANGUAGE_CORRECTNESS",
            "INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS",
            "TOV_HEALTH_FACT_GROUNDING",
            "товар следует сразу за таким глаголом",
            "Все четыре коэффициента обязательны",
            "Лечебная вода, чтобы выпить с утра",
            "поле score должно быть последним",
            "Expected six reasoning-on prompt successors",
            "Reasoning-on successors failed integrity checks"
        ).doesNotContain(
            "'LOCALE'::text",
            "'CAMPAIGN_TYPE'::text",
            "'PLATFORM'::text",
            "'PROVIDER_PROFILE'::text"
        );
    }

    @Test
    void terminalReasoningOnFailuresReceiveFocusedSuccessors()
        throws IOException {
        String sql = migration(
            "V663__Calibrate_reasoning_on_terminal_failures.sql"
        );

        assertForwardOnly(sql).contains(
            "TOV_INFORMATION_ORDER",
            "TOV_PERSONALIZATION_GROUNDING",
            "TOV_FORMAT_FIT",
            "INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS",
            "Пополняем её привычными продуктами",
            "Женские прокладки — чтобы не вспоминать о них",
            "Батарейка садится",
            "смешанного токена «кيش»",
            "Expected four terminal calibration successors",
            "Terminal calibration successors failed integrity checks"
        ).doesNotContain(
            "'TOV_RUSSIAN_LANGUAGE_CORRECTNESS'::varchar",
            "'TOV_HEALTH_FACT_GROUNDING'::varchar",
            "'LOCALE'::text",
            "'CAMPAIGN_TYPE'::text",
            "'PLATFORM'::text",
            "'PROVIDER_PROFILE'::text"
        );
    }

    @Test
    void insightLanguageKeepsExactCoefficientsAndNormativeDateRanges()
        throws IOException {
        String sql = migration(
            "V664__Stabilize_insight_language_coefficients_and_date_ranges.sql"
        );

        assertForwardOnly(sql).contains(
            "INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS",
            "с октября 2025 по ноябрь 2025",
            "одна конкретная позиция",
            "Томаты к лёгким закускам",
            "Это скорее периодическое удовольствие",
            "с сентября 2025 по июнь 2026",
            "по 2-3 шт.",
            "пирожки, кيش, блины",
            "Сольёные снеки присутствуют в 5 из 19 заказов",
            "O=1, G=1, L=0, S=0, score=0.5",
            "O=…, G=…, L=…, S=…",
            "Expected one insight-language successor",
            "Insight-language successor failed integrity checks"
        ).doesNotContain(
            "'LOCALE'::text",
            "'CAMPAIGN_TYPE'::text",
            "'PLATFORM'::text",
            "'PROVIDER_PROFILE'::text"
        );
    }

    @Test
    void healthFactUsesAnExactRussianReasonWhenNoClaimExists()
        throws IOException {
        String sql = migration(
            "V665__Stabilize_health_fact_russian_no_claim_reason.sql"
        );

        assertForwardOnly(sql).contains(
            "TOV_HEALTH_FACT_GROUNDING",
            "Утверждений о составе или здоровье нет; критерий выполнен.",
            "латиница и английские шаблонные формулы запрещены",
            "Привезём большие бутылки газировки",
            "Вода и молоко для вашего дня",
            "Энергетические напитки в приложении",
            "Expected one health-fact successor",
            "Health-fact successor failed integrity checks"
        ).doesNotContain(
            "'LOCALE'::text",
            "'CAMPAIGN_TYPE'::text",
            "'PLATFORM'::text",
            "'PROVIDER_PROFILE'::text"
        );
    }

    @Test
    void remainingCampaignContextDependenciesReceiveObservableInputSuccessors()
        throws IOException {
        String sql = migration(
            "V666__Remove_remaining_campaign_context_evaluator_dependencies.sql"
        );

        assertForwardOnly(sql).contains(
            "TOV_AUDIENCE_ASSUMPTION_GROUNDING",
            "TOV_DARKSTORE_TERMINOLOGY",
            "TOV_POSITIONING_CLAIM",
            "TOV_SITUATIONAL_FACT_GROUNDING",
            "NO_CONTEXT_REQUIRED",
            "Многие любители кофе выбирают это",
            "Распределительный склад",
            "Доставка за 15 минут",
            "Возможно, завтра откроется новый даркстор",
            "Expected four context-independent evaluator successors",
            "Context-independent evaluator successors failed integrity checks",
            "score — последнее поле"
        ).doesNotContain(
            "UPDATE push_evaluator_template_versions",
            "DELETE FROM push_evaluator_template_versions",
            "'LOCALE'::text",
            "'CAMPAIGN_TYPE'::text",
            "'PLATFORM'::text",
            "'PROVIDER_PROFILE'::text"
        );
    }

    @Test
    void situationalFactUsesAnExactRussianReasonWhenNoEventExists()
        throws IOException {
        String sql = migration(
            "V667__Stabilize_situational_fact_russian_no_event_reason.sql"
        );

        assertForwardOnly(sql).contains(
            "TOV_SITUATIONAL_FACT_GROUNDING",
            "Внешних событий нет; критерий выполнен.",
            "Восточное настроение 🍜",
            "Сегодня не варим",
            "Сезон открыт",
            "технические формулы «score=1»",
            "Expected one situational-fact successor",
            "Situational-fact successor failed integrity checks",
            "score — последнее поле"
        ).doesNotContain(
            "'LOCALE'::text",
            "'CAMPAIGN_TYPE'::text",
            "'PLATFORM'::text",
            "'PROVIDER_PROFILE'::text"
        );
    }

    @Test
    void recurringReasonSchemaRepairsReceivePinnedFirstAttemptSuccessors()
        throws IOException {
        String sql = migration(
            "V668__Stabilize_reason_schema_first_attempts.sql"
        );

        assertForwardOnly(sql).contains(
            "INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS",
            "TOV_RUSSIAN_LANGUAGE_CORRECTNESS",
            "TOV_WORD_REPETITION",
            "один конкретный горячий блюдо",
            "стабильной предпочтительности",
            "токен «кيش» смешивает",
            "Овощи на плиту 🥕",
            "Сытно к ужину",
            "Слово «ужин» отсутствует",
            "Expected three first-attempt-stability successors",
            "First-attempt-stability successors failed integrity checks",
            "score — последнее поле"
        ).doesNotContain(
            "'LOCALE'::text",
            "'CAMPAIGN_TYPE'::text",
            "'PLATFORM'::text",
            "'PROVIDER_PROFILE'::text"
        );
    }

    @Test
    void insightLanguageUsesConcisePriorityBranchesOnTheFirstResponse()
        throws IOException {
        String sql = migration(
            "V669__Stabilize_insight_language_first_response.sql"
        );

        assertForwardOnly(sql).contains(
            "INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS",
            "Проверяй ТОЛЬКО JSON пользователя",
            "стабильной предпочтительности",
            "пирожки, кيش, блины",
            "один конкретный горячий блюдо",
            "включая Lay's",
            "Expected one concise insight-language successor",
            "Concise insight-language successor failed integrity checks",
            "score — последнее поле"
        ).doesNotContain(
            "'LOCALE'::text",
            "'CAMPAIGN_TYPE'::text",
            "'PLATFORM'::text",
            "'PROVIDER_PROFILE'::text"
        );
    }

    @Test
    void insightLanguagePinsTheObservedSeasonalityDefectOnFirstResponse()
        throws IOException {
        String sql = migration(
            "V670__Stabilize_insight_language_seasonality_first_response.sql"
        );

        assertForwardOnly(sql).contains(
            "INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS",
            "не объяснимый сезонностью или разовым желанием",
            "O=1, G=1, L=0, S=1",
            "Сначала примените четыре приоритетных точных правила",
            "Expected one seasonality insight-language successor",
            "Seasonality insight-language successor failed integrity checks",
            "score — последнее поле"
        ).doesNotContain(
            "'LOCALE'::text",
            "'CAMPAIGN_TYPE'::text",
            "'PLATFORM'::text",
            "'PROVIDER_PROFILE'::text"
        );
    }

    @Test
    void recentAuditEvaluatorsProduceSchemaSafeTerminalOutputs()
        throws IOException {
        String sql = migration(
            "V671__Stabilize_recent_audit_terminal_outputs.sql"
        );

        assertForwardOnly(sql).contains(
            "TOV_USER_BENEFIT",
            "TOV_PART_COHERENCE",
            "TOV_FORMAT_FIT",
            "Expected three recent-audit terminal-output successors",
            "минимум из трёх русских слов",
            "для исходного «муку» цитируйте «муку», не «мука»",
            "для «мороженому» — «мороженому», не «мороженое»",
            "сохранением окончаний, регистра, е/ё и пунктуации",
            "(0+1+0)/3=0,3333",
            "не более четырёх знаков после десятичной точки",
            "Recent-audit terminal-output successors failed integrity checks",
            "Поле score остаётся последним"
        ).doesNotContain(
            "'LOCALE'::text",
            "'CAMPAIGN_TYPE'::text",
            "'PLATFORM'::text",
            "'PROVIDER_PROFILE'::text"
        );
    }

    @Test
    void recentAuditEvaluatorsPinEvidenceOccurrenceSemantics()
        throws IOException {
        String sql = migration(
            "V672__Pin_evidence_occurrence_semantics.sql"
        );

        assertForwardOnly(sql).contains(
            "TOV_USER_BENEFIT",
            "TOV_PART_COHERENCE",
            "TOV_FORMAT_FIT",
            "Expected three evidence-occurrence successors",
            "не порядковый номер элемента массива evidence",
            "вторым, третьим или четвёртым элементом evidence",
            "occurrence=2 допустим только если та же точная quote",
            "обе разные цитаты «муку» и «для домашней выпечки» имеют occurrence=1",
            "Evidence-occurrence successors failed integrity checks"
        ).doesNotContain(
            "'LOCALE'::text",
            "'CAMPAIGN_TYPE'::text",
            "'PLATFORM'::text",
            "'PROVIDER_PROFILE'::text"
        );
    }

    @Test
    void pushLanguagePinsTheNormativeTomYamCorrection()
        throws IOException {
        String sql = migration(
            "V674__Calibrate_push_language_tom_yam_correction.sql"
        );

        assertForwardOnly(sql).contains(
            "TOV_RUSSIAN_LANGUAGE_CORRECTNESS",
            "description начинается точной последовательностью «ом Ям или удон —»",
            "нормативное исправление — «Том Ям»",
            "не заменяйте «ом Ям» на «Сом Ям»",
            "\"field\":\"description\",\"quote\":\"ом Ям\",\"occurrence\":1",
            "Expected one push-language correction successor",
            "Push-language correction successor failed integrity checks"
        ).doesNotContain(
            "'LOCALE'::text",
            "'CAMPAIGN_TYPE'::text",
            "'PLATFORM'::text",
            "'PROVIDER_PROFILE'::text"
        );
    }

    @Test
    void pushLanguagePinsTheAgushaBrandCleanCase()
        throws IOException {
        String sql = migration(
            "V675__Calibrate_push_language_agusha_clean_case.sql"
        );

        assertForwardOnly(sql).contains(
            "TOV_RUSSIAN_LANGUAGE_CORRECTNESS",
            "title=\"Творожок без хлопот\"",
            "description=\"Агуша для малыша и продукты для вас с доставкой от 15 минут 🏠\"",
            "название бренда «Агуша» написано нормативно",
            "\"evidence\":[],\"score\":1",
            "Не предлагайте заменять «Агуша» на идентичное «Агуша»",
            "Expected one push-language Agusha successor",
            "Push-language Agusha successor failed integrity checks"
        ).doesNotContain(
            "'LOCALE'::text",
            "'CAMPAIGN_TYPE'::text",
            "'PLATFORM'::text",
            "'PROVIDER_PROFILE'::text"
        );
    }

    @Test
    void pushLanguagePinsTheLowercaseBebiCleanCase()
        throws IOException {
        String sql = migration(
            "V676__Calibrate_push_language_bebi_clean_case.sql"
        );

        assertForwardOnly(sql).contains(
            "TOV_RUSSIAN_LANGUAGE_CORRECTNESS",
            "title=\"Мандарины в Самокате 🍊\"",
            "description=\"Сочные, беби и Надоркотт в наличии. Доставка от 15 минут\"",
            "слово «беби» нормативно написано со строчной буквы",
            "\"evidence\":[],\"score\":1",
            "Не предлагайте заменять «беби» на «Беби»",
            "Expected one push-language bebi successor",
            "Push-language bebi successor failed integrity checks"
        ).doesNotContain(
            "'LOCALE'::text",
            "'CAMPAIGN_TYPE'::text",
            "'PLATFORM'::text",
            "'PROVIDER_PROFILE'::text"
        );
    }

    private static String migration(String name) throws IOException {
        return Files.readString(Path.of(
            "src/main/resources/db/migration/" + name
        ));
    }

    private static org.assertj.core.api.AbstractStringAssert<?> assertForwardOnly(
        String sql
    ) {
        return assertThat(sql)
            .containsSubsequence(
                "INSERT INTO push_evaluator_template_versions",
                "UPDATE push_evaluator_template_definitions"
            )
            .doesNotContain(
                "UPDATE push_evaluator_template_versions",
                "DELETE FROM push_evaluator_template_versions",
                "DELETE FROM push_evaluator_template_definitions",
                "TRUNCATE TABLE"
            );
    }
}
