package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageDimension;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageDimensionSignal;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageRelationOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RationaleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorScoreResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorScoreEvidence;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .FailureAction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticDeterministicLanguageConservatismProjectorTest {

    private static final String HASH = "a".repeat(64);
    private final PushSemanticDeterministicLanguageConservatismProjector
            projector =
            new PushSemanticDeterministicLanguageConservatismProjector();

    @Test
    void contributesVersionToConfigurableEvaluatorFingerprint() {
        assertThat(PushSemanticOutputValidator.fingerprintVersion(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        )).contains(
                PushSemanticDeterministicLanguageConservatismProjector.VERSION
        );
    }

    @Test
    void removesUnnaturalFindingGroundedOnlyToDecomposedUnicodeWord() {
        String word = "\u0435\u0308\u043b\u043a\u0438";
        SemanticContentItem item = item(
                "\u0418\u0434\u0435\u0438 \u0434\u043b\u044f \u0432\u0435\u0447\u0435\u0440\u0430",
                word
        );
        LanguageDimensionSignal signal = new LanguageDimensionSignal(
                LanguageDimension.LANGUAGE_NATURALNESS,
                1,
                LanguageRuleCode.UNNATURAL_LANGUAGE,
                new EvidenceSpan(
                        SemanticContentField.DESCRIPTION,
                        0,
                        word.codePointCount(0, word.length()),
                        word
                ),
                RationaleCode.LOCAL_LANGUAGE_DEFECT
        );

        LanguageItemResult result = project(item, signal);

        assertThat(result.status()).isEqualTo(ItemResultStatus.NO_FINDINGS);
        assertThat(result.signals()).isEmpty();
        assertThat(result.abstainReason()).isNull();
    }

    @Test
    void keepsOrdinaryUnnaturalLanguageEvidence() {
        String word = "\u043e\u0448\u044b\u0431\u043a\u0430";
        SemanticContentItem item = item("\u0422\u0435\u043a\u0441\u0442", word);
        LanguageDimensionSignal signal = new LanguageDimensionSignal(
                LanguageDimension.LANGUAGE_NATURALNESS,
                2,
                LanguageRuleCode.UNNATURAL_LANGUAGE,
                new EvidenceSpan(
                        SemanticContentField.DESCRIPTION,
                        0,
                        word.codePointCount(0, word.length()),
                        word
                ),
                RationaleCode.LOCAL_LANGUAGE_DEFECT
        );

        assertThat(project(item, signal).signals()).containsExactly(signal);
    }

    @Test
    void inspectsOriginalSourceWhenEvidenceExcerptWasNfcCanonicalized() {
        String source = "\u0435\u0308\u043b\u043a\u0438";
        SemanticContentItem item = item(
                "\u0418\u0434\u0435\u0438",
                source
        );
        LanguageDimensionSignal signal = new LanguageDimensionSignal(
                LanguageDimension.LANGUAGE_NATURALNESS,
                1,
                LanguageRuleCode.UNNATURAL_LANGUAGE,
                new EvidenceSpan(
                        SemanticContentField.DESCRIPTION,
                        0,
                        4,
                        "\u0451\u043b\u043a"
                ),
                RationaleCode.LOCAL_LANGUAGE_DEFECT
        );

        assertThat(project(item, signal).status())
                .isEqualTo(ItemResultStatus.NO_FINDINGS);
    }

    @Test
    void removesRedundancyGroundedOnlyToLeadThatBodyThenExpands() {
        String lead = "\u041f\u043e\u0434\u0431\u043e\u0440\u043a\u0430 \u0433\u043e\u0442\u043e\u0432\u0430";
        SemanticContentItem item = item(
                lead + " \u00b7 \u043f\u0440\u0438\u043c\u0435\u0440 556",
                lead + ": \u0432 \u043d\u0435\u0439 \u0441\u043e\u0431\u0440\u0430\u043d\u044b \u043d\u043e\u0432\u044b\u0435 \u043c\u0430\u0442\u0435\u0440\u0438\u0430\u043b\u044b."
        );
        LanguageDimensionSignal signal = new LanguageDimensionSignal(
                LanguageDimension.TITLE_BODY_COMPLEMENTARITY,
                1,
                LanguageRuleCode.TITLE_BODY_REDUNDANCY,
                new EvidenceSpan(
                        SemanticContentField.DESCRIPTION,
                        0,
                        lead.codePointCount(0, lead.length()),
                        lead
                ),
                RationaleCode.TITLE_BODY_RELATION
        );

        assertThat(project(item, signal).status())
                .isEqualTo(ItemResultStatus.NO_FINDINGS);
    }

    @Test
    void keepsRedundancyWhenBodyDoesNotExpandTheSharedProposition() {
        String text = "\u041f\u043e\u0434\u0431\u043e\u0440\u043a\u0430 \u0433\u043e\u0442\u043e\u0432\u0430";
        SemanticContentItem item = item(text, text);
        LanguageDimensionSignal signal = new LanguageDimensionSignal(
                LanguageDimension.TITLE_BODY_COMPLEMENTARITY,
                2,
                LanguageRuleCode.TITLE_BODY_REDUNDANCY,
                new EvidenceSpan(
                        SemanticContentField.DESCRIPTION,
                        0,
                        text.codePointCount(0, text.length()),
                        text
                ),
                RationaleCode.TITLE_BODY_RELATION
        );

        assertThat(project(item, signal).signals()).containsExactly(signal);
    }

    @Test
    void projectsAnIdenticalLanguageCorrectionToNoProvenDefect() {
        ConfigurableEvaluatorScoreResult result = projectScore(
                item(
                        "Овощи на плиту",
                        "Томаты, огурцы и зелень для ужина дома"
                ),
                new BigDecimal("0.70"),
                "Слово «Томаты» написано неверно; нормативно «Томаты».",
                "Томаты"
        );

        assertThat(result.score()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(result.evidence()).isEmpty();
        assertThat(result.reason()).contains("не подтверждён");
    }

    @Test
    void projectsAFieldInitialLowercasingWrittenWithLowHighQuotes() {
        ConfigurableEvaluatorScoreResult result = projectScore(
                item(
                        "Овощи к ужину",
                        "Томаты, огурцы и зелень для салата"
                ),
                new BigDecimal("0.65"),
                "В слове „Томаты“ допущена буквенная ошибка; "
                        + "нормативное написание — „томаты“.",
                "Томаты, огурцы и зелень для салата"
        );

        assertThat(result.score()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(result.evidence()).isEmpty();
        assertThat(result.reason()).contains("не подтверждён");
    }

    @Test
    void projectsAFalseNeuterGenderClaimForCoffee() {
        ConfigurableEvaluatorScoreResult result = projectScore(
                item(
                        "Бодрое начало дня",
                        "Растворимый кофе к завтраку"
                ),
                new BigDecimal("0.55"),
                "Прилагательное «Растворимый» якобы не согласуется с "
                        + "существительным «кофе» среднего рода; "
                        + "предлагается замена «Растворимое кофе».",
                "Растворимый кофе к завтраку"
        );

        assertThat(result.score()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(result.evidence()).isEmpty();
        assertThat(result.reason()).contains("не подтверждён");
    }

    @Test
    void projectsAFalseNominativeClaimAgainstExistingGenitive() {
        ConfigurableEvaluatorScoreResult result = projectScore(
                item(
                        "Идеальный перекус",
                        "Сыр и колбаса для сочного бутерброда"
                ),
                new BigDecimal("0.75"),
                "Слово «сочного» неверно: требуется форма "
                        + "именительного падежа «сочный».",
                "сочного"
        );

        assertThat(result.score()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(result.evidence()).isEmpty();
    }

    @Test
    void keepsASourceBoundLanguageDefectWithDistinctCorrection() {
        ConfigurableEvaluatorScoreResult result = projectScore(
                item("Набор для два завтрака", "Добавьте продукты"),
                new BigDecimal("0.58"),
                "Фраза «для два завтрака» содержит ошибку управления; "
                        + "нормативно «для двух завтраков».",
                "для два завтрака"
        );

        assertThat(result.score()).isEqualByComparingTo("0.58");
        assertThat(result.evidence()).hasSize(1);
    }

    @Test
    void keepsAGroundedGovernmentFindingThatNamesTheVerbInfinitive() {
        ConfigurableEvaluatorScoreResult result = projectScore(
                item("Оплата заказа", "Оплатите за заказ в приложении."),
                EvaluatorRuleCode.of(
                        "TOV_RUSSIAN_GOVERNMENT",
                        EvaluatorRuleGroup.valueOf("STYLE_GUIDE")
                ),
                new BigDecimal("0.60"),
                "Глагол «оплатить» требует прямого дополнения без "
                        + "предлога; нормативно «оплатите заказ».",
                SemanticContentField.DESCRIPTION,
                "Оплатите за заказ"
        );

        assertThat(result.score()).isEqualByComparingTo("0.60");
        assertThat(result.evidence()).singleElement().satisfies(evidence ->
                assertThat(evidence.quote()).isEqualTo("Оплатите за заказ")
        );
        assertThat(result.reason()).startsWith("Глагол «оплатить»");
    }

    @Test
    void keepsTheExactGroundedGovernmentFindingReturnedByTheModel() {
        ConfigurableEvaluatorScoreResult result = projectScore(
                item("Оплата заказа", "Оплатите за заказ в приложении."),
                EvaluatorRuleCode.of(
                        "TOV_RUSSIAN_GOVERNMENT",
                        EvaluatorRuleGroup.valueOf("STYLE_GUIDE")
                ),
                new BigDecimal("0.60"),
                "Глагол «оплатите» требует прямого дополнения, а не "
                        + "предлога «за»; необходимо «оплатите заказ»",
                SemanticContentField.DESCRIPTION,
                "Оплатите за заказ"
        );

        assertThat(result.score()).isEqualByComparingTo("0.60");
        assertThat(result.evidence()).singleElement().satisfies(evidence ->
                assertThat(evidence.quote()).isEqualTo("Оплатите за заказ")
        );
        assertThat(result.reason())
                .startsWith("Глагол «оплатите»")
                .contains("необходимо «оплатите заказ»");
    }

    @Test
    void stillProjectsAnUnrelatedInfinitiveLabelMissingFromTheSource() {
        ConfigurableEvaluatorScoreResult result = projectScore(
                item("Оплата заказа", "Оплатите за заказ в приложении."),
                EvaluatorRuleCode.of(
                        "TOV_RUSSIAN_GOVERNMENT",
                        EvaluatorRuleGroup.valueOf("STYLE_GUIDE")
                ),
                new BigDecimal("0.60"),
                "Глагол «получить» требует прямого дополнения без "
                        + "предлога; нормативно «оплатите заказ».",
                SemanticContentField.DESCRIPTION,
                "Оплатите за заказ"
        );

        assertThat(result.score()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(result.evidence()).isEmpty();
        assertThat(result.reason()).contains("не подтверждён");
    }

    @Test
    void projectsGroundedBareNumberWordRepetitionToNoProvenDefect() {
        ConfigurableEvaluatorScoreResult result = projectWordRepetition(
            item(
                "Доставка от 15 минут",
                "Привезём заказ за 15 минут"
            ),
            new BigDecimal("0.75"),
            List.of(
                new EvaluatorScoreEvidence(
                    SemanticContentField.TITLE,
                    "15",
                    1
                ),
                new EvaluatorScoreEvidence(
                    SemanticContentField.DESCRIPTION,
                    "15",
                    1
                )
            )
        );

        assertThat(result.score()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(result.evidence()).isEmpty();
        assertThat(result.reason())
            .contains("только числа")
            .contains("оценка равна 1");
    }

    @Test
    void projectsGroundedServicePrepositionAndRangeRepetition() {
        ConfigurableEvaluatorScoreResult result = projectWordRepetition(
            item(
                "Доставим за 10–23 минуты",
                "Заказ приедет за 10–23 минуты"
            ),
            new BigDecimal("0.83"),
            List.of(
                new EvaluatorScoreEvidence(
                    SemanticContentField.TITLE,
                    "за 10–23",
                    1
                ),
                new EvaluatorScoreEvidence(
                    SemanticContentField.DESCRIPTION,
                    "за 10–23",
                    1
                )
            )
        );

        assertThat(result.score()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(result.evidence()).isEmpty();
    }

    @Test
    void keepsWordRepetitionWhenEvidenceIncludesAContentWord() {
        ConfigurableEvaluatorScoreResult result = projectWordRepetition(
            item(
                "Доставка за 15 минут",
                "Привезём за 15 минут"
            ),
            new BigDecimal("0.75"),
            List.of(
                new EvaluatorScoreEvidence(
                    SemanticContentField.TITLE,
                    "за 15 минут",
                    1
                ),
                new EvaluatorScoreEvidence(
                    SemanticContentField.DESCRIPTION,
                    "за 15 минут",
                    1
                )
            )
        );

        assertThat(result.score()).isEqualByComparingTo("0.75");
        assertThat(result.evidence()).hasSize(2);
    }

    @Test
    void leavesUngroundedNonLexicalEvidenceForFailClosedValidation() {
        ConfigurableEvaluatorScoreResult result = projectWordRepetition(
            item("Доставка за 15 минут", "Привезём за 15 минут"),
            new BigDecimal("0.75"),
            List.of(new EvaluatorScoreEvidence(
                SemanticContentField.TITLE,
                "11",
                1
            ))
        );

        assertThat(result.score()).isEqualByComparingTo("0.75");
        assertThat(result.evidence()).singleElement().satisfies(evidence ->
            assertThat(evidence.quote()).isEqualTo("11")
        );
    }

    @Test
    void keepsAGroundedGovernmentFindingWithAFullSentenceCorrectedForm() {
        SemanticContentItem content = new SemanticContentItem(
                "item-1",
                HASH,
                "Ужин без плиты",
                "Готовые блюда на один-два приёма пищи.",
                List.of(),
                List.of(),
                null,
                "Пользователь выбирает готовый ужин",
                "Пользователь интересуется на готовые блюда."
        );
        ConfigurableEvaluatorScoreResult result = projectScore(
                content,
                EvaluatorRuleCode.of(
                        "INSIGHT_RUSSIAN_GOVERNMENT",
                        EvaluatorRuleGroup.valueOf("STYLE_GUIDE")
                ),
                new BigDecimal("0.60"),
                "В предложении «Пользователь интересуется на готовые блюда» "
                        + "глагол «интересуется» требует творительный падеж, "
                        + "а предлог «на» здесь не нужен. Правильная форма: "
                        + "«Пользователь интересуется готовыми блюдами».",
                SemanticContentField.INSIGHT_DESCRIPTION,
                "интересуется на готовые блюда"
        );

        assertThat(result.score()).isEqualByComparingTo("0.60");
        assertThat(result.reason()).contains("Правильная форма");
        assertThat(result.evidence()).hasSize(1);
    }

    @Test
    void keepsAnApprovedCorrectionBeforeRepeatedQuoteHeuristics() {
        ConfigurableEvaluatorScoreResult result = projectInsightGovernment(
                "В предложении «Пользователь интересуется на готовые блюда» "
                        + "глагол «интересуется» требует творительный падеж; "
                        + "«интересуется» управляет творительным падежом. "
                        + "Правильная форма: «Пользователь интересуется "
                        + "готовыми блюдами».",
                "интересуется на готовые блюда"
        );

        assertThat(result.score()).isEqualByComparingTo("0.60");
        assertThat(result.evidence()).hasSize(1);
    }

    @Test
    void projectsGovernmentCorrectionAlreadyPresentInExactEvidence() {
        SemanticContentItem content = new SemanticContentItem(
                "item-1",
                HASH,
                "Ужин без плиты",
                "Готовые блюда на один-два приёма пищи.",
                List.of(),
                List.of(),
                null,
                "Регулярный выбор",
                "Покупки встречаются на 5 разных датах."
        );
        ConfigurableEvaluatorScoreResult result = projectScore(
                content,
                EvaluatorRuleCode.of(
                        "INSIGHT_RUSSIAN_GOVERNMENT",
                        EvaluatorRuleGroup.valueOf("STYLE_GUIDE")
                ),
                new BigDecimal("0.60"),
                "Предлог якобы требует другой формы. Правильная форма – "
                        + "«на 5 разных датах».",
                SemanticContentField.INSIGHT_DESCRIPTION,
                "на 5 разных датах"
        );

        assertThat(result.score()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(result.reason()).contains("не подтверждён");
        assertThat(result.evidence()).isEmpty();
    }

    @Test
    void projectsFalsePluralRequirementAfterCompoundCountEndingInOne() {
        SemanticContentItem content = new SemanticContentItem(
                "item-1",
                HASH,
                "Базовые молочные продукты",
                "Молоко и творог для дома.",
                List.of(),
                List.of(),
                null,
                "Регулярная молочная корзина",
                "В каждом из 61 заказа за 12 месяцев присутствует один "
                        + "из базовых молочных товаров."
        );
        ConfigurableEvaluatorScoreResult result = projectScore(
                content,
                EvaluatorRuleCode.of(
                        "INSIGHT_RUSSIAN_GOVERNMENT",
                        EvaluatorRuleGroup.valueOf("STYLE_GUIDE")
                ),
                new BigDecimal("0.55"),
                "В предложении «В каждом из 61 заказа за 12 месяцев "
                        + "присутствует один из базовых молочных товаров» "
                        + "предлог «из» требует родительного падежа "
                        + "множественного числа. Форма «заказа» неверна, "
                        + "правильная форма – «заказов».",
                SemanticContentField.INSIGHT_DESCRIPTION,
                "В каждом из 61 заказа за 12 месяцев присутствует один "
                        + "из базовых молочных товаров"
        );

        assertThat(result.score()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(result.reason()).contains("не подтверждён");
        assertThat(result.evidence()).isEmpty();
    }

    @Test
    void projectsFalseSingularRequirementAfterCountEndingInEight() {
        SemanticContentItem content = insightItem(
                "Регулярно выбирает напитки",
                "Товар встречается в каждом из 18 заказов за полгода."
        );
        ConfigurableEvaluatorScoreResult result = projectScore(
                content,
                insightGovernmentRule(),
                new BigDecimal("0.55"),
                "Сочетание «из 18 заказов» ошибочно: после числительного "
                        + "нужен родительный падеж единственного числа "
                        + "«из 18 заказа».",
                SemanticContentField.INSIGHT_DESCRIPTION,
                "из 18 заказов"
        );

        assertThat(result.score()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(result.evidence()).isEmpty();
    }

    @Test
    void projectsTemporalAccusativeFalsePositive() {
        SemanticContentItem content = insightItem(
                "Популярно в жаркий сезон",
                "Напитки регулярно встречаются летом."
        );
        ConfigurableEvaluatorScoreResult result = projectScore(
                content,
                insightGovernmentRule(),
                new BigDecimal("0.60"),
                "Предлог «в» требует предложного падежа, поэтому фраза "
                        + "«в жаркий сезон» неверна. Правильная форма – "
                        + "«в жарком сезоне».",
                SemanticContentField.INSIGHT_TITLE,
                "в жаркий сезон"
        );

        assertThat(result.score()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(result.evidence()).isEmpty();
    }

    @Test
    void projectsFalseLocativeForGenitiveDateAttribute() {
        SemanticContentItem content = insightItem(
                "Покупает продукты регулярно",
                "Товар встречается в 7 заказах разных дат."
        );
        ConfigurableEvaluatorScoreResult result = projectScore(
                content,
                insightGovernmentRule(),
                new BigDecimal("0.55"),
                "В сочетании «в 7 заказах разных дат» предлог «в» якобы "
                        + "требует предложного падежа. Правильная форма – "
                        + "«в 7 заказах разных датах».",
                SemanticContentField.INSIGHT_DESCRIPTION,
                "в 7 заказах разных дат"
        );

        assertThat(result.score()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(result.evidence()).isEmpty();
    }

    @Test
    void projectsInventedLanguageEvidenceToNoProvenDefect() {
        SemanticContentItem content = insightItem(
                "Регулярные покупки",
                "В нескольких заказах (сентябрь-декабрь 2025) есть товар."
        );
        ConfigurableEvaluatorScoreResult result = projectScore(
                content,
                insightGovernmentRule(),
                new BigDecimal("0.80"),
                "Предлог «в» якобы требует предложного падежа. Фраза "
                        + "«сентябрь-декабрь 2025» стоит в именительном "
                        + "падеже; нормативно «в сентябре-декабре 2025».",
                SemanticContentField.INSIGHT_DESCRIPTION,
                "в сентябрь-декабрь 2025"
        );

        assertThat(result.score()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(result.evidence()).isEmpty();
    }

    @Test
    void projectsCorrectionThatRepeatsTheEvidencePhrase() {
        ConfigurableEvaluatorScoreResult result = projectScore(
                item(
                        "На плиту",
                        "Овощи для домашних блюд, которые вы готовите"
                ),
                EvaluatorRuleCode.of(
                        "TOV_RUSSIAN_GOVERNMENT",
                        EvaluatorRuleGroup.valueOf("STYLE_GUIDE")
                ),
                new BigDecimal("0.60"),
                "Предлог «для» требует родительного падежа, но форма "
                        + "неверна. Правильно: «для домашних блюд».",
                SemanticContentField.DESCRIPTION,
                "для домашних блюд"
        );

        assertThat(result.score()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(result.evidence()).isEmpty();
    }

    @Test
    void projectsCorrectNumeralAgreementRange() {
        SemanticContentItem content = insightItem(
                "Часто заказывает кофе",
                "Каждый раз берёт 2–3 порционных пакетика."
        );
        ConfigurableEvaluatorScoreResult result = projectScore(
                content,
                EvaluatorRuleCode.of(
                        "INSIGHT_RUSSIAN_AGREEMENT",
                        EvaluatorRuleGroup.valueOf("STYLE_GUIDE")
                ),
                new BigDecimal("0.58"),
                "Формы «порционных пакетика» не согласованы по числу; "
                        + "нормативно «порционных пакетиков».",
                SemanticContentField.INSIGHT_DESCRIPTION,
                "порционных пакетика"
        );

        assertThat(result.score()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(result.evidence()).isEmpty();
    }

    @Test
    void projectsFalseAgreementBetweenHomogeneousSubstantives() {
        SemanticContentItem content = insightItem(
                "Часто выбирает жевательную резинку",
                "Она встречается в связке с чипсами и сладким."
        );
        ConfigurableEvaluatorScoreResult result = projectScore(
                content,
                EvaluatorRuleCode.of(
                        "INSIGHT_RUSSIAN_AGREEMENT",
                        EvaluatorRuleGroup.valueOf("STYLE_GUIDE")
                ),
                new BigDecimal("0.58"),
                "Однородные существительные «чипсами» и «сладким» не "
                        + "согласованы по числу; нормативно «сладкими».",
                SemanticContentField.INSIGHT_DESCRIPTION,
                "с чипсами и сладким"
        );

        assertThat(result.score()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(result.evidence()).isEmpty();
    }

    @Test
    void projectsYoOnlyOrthographyReplacement() {
        SemanticContentItem content = insightItem(
                "Выбирает сыры",
                "Полутвёрдый сыр встречается регулярно."
        );
        ConfigurableEvaluatorScoreResult result = projectScore(
                content,
                EvaluatorRuleCode.of(
                        "INSIGHT_RUSSIAN_ORTHOGRAPHY",
                        EvaluatorRuleGroup.valueOf("STYLE_GUIDE")
                ),
                new BigDecimal("0.62"),
                "В слове «полутвёрдый» ошибка; нормативно "
                        + "«полутвердый».",
                SemanticContentField.INSIGHT_DESCRIPTION,
                "Полутвёрдый"
        );

        assertThat(result.score()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(result.evidence()).isEmpty();
    }

    @Test
    void projectsFalsePluralCorrectionForTwoToFourWeekInterval() {
        SemanticContentItem content = new SemanticContentItem(
                "item-1",
                HASH,
                "Часто выбирает снеки",
                "Чипсы и закуски для вечера.",
                List.of(),
                List.of(),
                null,
                "Устойчивая покупка снеков",
                "Покупки повторяются с интервалом 2-4 недели."
        );
        ConfigurableEvaluatorScoreResult result = projectScore(
                content,
                EvaluatorRuleCode.of(
                        "INSIGHT_RUSSIAN_GOVERNMENT",
                        EvaluatorRuleGroup.valueOf("STYLE_GUIDE")
                ),
                new BigDecimal("0.55"),
                "В фразе «с интервалом 2-4 недели» предлог «с» требует "
                        + "творительного падежа, но слово «недели» стоит "
                        + "в родительном падеже. Правильная форма – "
                        + "«с интервалом 2‑4 недель».",
                SemanticContentField.INSIGHT_DESCRIPTION,
                "с интервалом 2-4 недели"
        );

        assertThat(result.score()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(result.reason()).contains("не подтверждён");
        assertThat(result.evidence()).isEmpty();
    }

    @Test
    void projectsFalseLocativeCorrectionForRecurringTwoMonthRange() {
        SemanticContentItem content = new SemanticContentItem(
                "item-1",
                HASH,
                "Сырный уголок",
                "Собрали сыры и выпечку для перекуса.",
                List.of(),
                List.of(),
                null,
                "Периодически выбирает сыры",
                "Покупки раз в 1-2 месяца подтверждают устойчивый интерес."
        );
        ConfigurableEvaluatorScoreResult result = projectScore(
                content,
                EvaluatorRuleCode.of(
                        "INSIGHT_RUSSIAN_GOVERNMENT",
                        EvaluatorRuleGroup.valueOf("STYLE_GUIDE")
                ),
                new BigDecimal("0.60"),
                "В предложении «покупки раз в 1-2 месяца» предлог «в» "
                        + "требует предложного падежа, но слово «месяца» "
                        + "стоит в родительном падеже. Правильная форма – "
                        + "«раз в 1‑2 месяцах».",
                SemanticContentField.INSIGHT_DESCRIPTION,
                "раз в 1-2 месяца"
        );

        assertThat(result.score()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(result.reason()).contains("не подтверждён");
        assertThat(result.evidence()).isEmpty();
    }

    @Test
    void keepsCorrectionForRecurringRangeEndingInFive() {
        SemanticContentItem content = new SemanticContentItem(
                "item-1",
                HASH,
                "Сырный уголок",
                "Собрали сыры и выпечку для перекуса.",
                List.of(),
                List.of(),
                null,
                "Периодически выбирает сыры",
                "Покупки раз в 1-5 месяца подтверждают устойчивый интерес."
        );
        assertThatThrownBy(() -> projectScore(
                content,
                EvaluatorRuleCode.of(
                        "INSIGHT_RUSSIAN_GOVERNMENT",
                        EvaluatorRuleGroup.valueOf("STYLE_GUIDE")
                ),
                new BigDecimal("0.60"),
                "В сочетании «раз в 1-5 месяца» неверна форма «месяца». "
                        + "Правильная форма – «раз в 1-5 месяцев».",
                SemanticContentField.INSIGHT_DESCRIPTION,
                "раз в 1-5 месяца"
        )).isInstanceOf(
            PushSemanticDeterministicLanguageConservatismProjector
                .InvalidCorrectionRewriteException.class
        );
    }

    @Test
    void doesNotProjectAnUnsupportedIntervalNounForm() {
        SemanticContentItem content = new SemanticContentItem(
                "item-1",
                HASH,
                "Часто выбирает снеки",
                "Чипсы и закуски для вечера.",
                List.of(),
                List.of(),
                null,
                "Устойчивая покупка снеков",
                "Покупки повторяются с интервалом 2-4 неделя."
        );

        assertThatThrownBy(() -> projectScore(
                content,
                EvaluatorRuleCode.of(
                        "INSIGHT_RUSSIAN_GOVERNMENT",
                        EvaluatorRuleGroup.valueOf("STYLE_GUIDE")
                ),
                new BigDecimal("0.55"),
                "Фраза неверна. Правильная форма – «с интервалом "
                        + "2-4 недели».",
                SemanticContentField.INSIGHT_DESCRIPTION,
                "с интервалом 2-4 неделя"
        )).isInstanceOf(
            PushSemanticDeterministicLanguageConservatismProjector
                .InvalidCorrectionRewriteException.class
        );
    }

    @Test
    void rejectsAnUnreviewedGovernmentCorrectionWithoutValidatorOrdering() {
        assertThatThrownBy(() -> projectInsightGovernment(
            "В предложении «Пользователь интересуется на готовые блюда» "
                    + "есть ошибка. Правильная форма: «Пользователь "
                    + "интересуется готового блюдом».",
            "интересуется на готовые блюда"
        )).isInstanceOf(
            PushSemanticDeterministicLanguageConservatismProjector
                .InvalidCorrectionRewriteException.class
        );
    }

    @Test
    void stillProjectsAMissingFormClaimPresentedAsSourceText() {
        ConfigurableEvaluatorScoreResult result = projectScore(
                item(
                        "Пользователь выбирает ужин",
                        "Пользователь интересуется готовыми блюдами."
                ),
                new BigDecimal("0.60"),
                "В исходном тексте форма «интересуется по готовым блюдам» "
                        + "указана неверно и требует исправления.",
                "интересуется готовыми блюдами"
        );

        assertThat(result.score()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(result.reason()).contains("не подтверждён");
        assertThat(result.evidence()).isEmpty();
    }

    @Test
    void doesNotApplyGovernmentCorrectionExemptionToAnotherOwner() {
        ConfigurableEvaluatorScoreResult result = projectScore(
                item(
                        "Пользователь выбирает ужин",
                        "Пользователь интересуется на готовые блюда."
                ),
                new BigDecimal("0.60"),
                "В предложении «Пользователь интересуется на готовые блюда» "
                        + "есть ошибка. Правильная форма: «Пользователь "
                        + "интересуется готовыми блюдами».",
                "интересуется на готовые блюда"
        );

        assertThat(result.score()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(result.reason()).contains("не подтверждён");
        assertThat(result.evidence()).isEmpty();
    }

    @Test
    void doesNotTreatANegatedCorrectedFormCueAsAnExemption() {
        assertThatThrownBy(() -> projectInsightGovernment(
                "В предложении «Пользователь интересуется на готовые блюда» "
                        + "есть ошибка. не правильная форма: «Пользователь "
                        + "интересуется готовыми блюдами».",
                "интересуется на готовые блюда"
        )).isInstanceOf(
            PushSemanticDeterministicLanguageConservatismProjector
                .InvalidCorrectionRewriteException.class
        );
    }

    @Test
    void doesNotTreatAModifierSeparatedNegatedCueAsAnExemption() {
        assertThatThrownBy(() -> projectInsightGovernment(
                "В предложении «Пользователь интересуется на готовые блюда» "
                        + "есть ошибка. Это не совсем правильная форма: "
                        + "«Пользователь интересуется готовыми блюдами».",
                "интересуется на готовые блюда"
        )).isInstanceOf(
            PushSemanticDeterministicLanguageConservatismProjector
                .InvalidCorrectionRewriteException.class
        );
    }

    @Test
    void doesNotTreatAFormatLabelAsACorrectedFormExemption() {
        ConfigurableEvaluatorScoreResult result = projectInsightGovernment(
                "В предложении «Пользователь интересуется на готовые блюда» "
                        + "есть ошибка. Правильная формат: «Пользователь "
                        + "интересуется готовыми блюдами».",
                "интересуется на готовые блюда"
        );

        assertThat(result.score()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(result.reason()).contains("не подтверждён");
        assertThat(result.evidence()).isEmpty();
    }

    private LanguageItemResult project(
            SemanticContentItem item,
            LanguageDimensionSignal signal
    ) {
        var output = (LanguageRelationOutput) projector.project(
                new ContentTaskInput(
                        SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                        List.of(item)
                ),
                new LanguageRelationOutput(
                        "language-relation-v1",
                        List.of(new LanguageItemResult(
                                item.itemRef(),
                                item.contentHash(),
                                ItemResultStatus.COMPLETED,
                                List.of(signal),
                                null
                        ))
                )
        );
        return output.results().getFirst();
    }

    private static SemanticContentItem item(
            String title,
            String description
    ) {
        return new SemanticContentItem(
                "item-1",
                HASH,
                title,
                description,
                List.of()
        );
    }

    private static SemanticContentItem insightItem(
            String insightTitle,
            String insightDescription
    ) {
        return new SemanticContentItem(
                "item-1",
                HASH,
                "Заголовок пуша",
                "Описание пуша",
                List.of(),
                List.of(),
                null,
                insightTitle,
                insightDescription
        );
    }

    private static EvaluatorRuleCode insightGovernmentRule() {
        return EvaluatorRuleCode.of(
                "INSIGHT_RUSSIAN_GOVERNMENT",
                EvaluatorRuleGroup.valueOf("STYLE_GUIDE")
        );
    }

    private ConfigurableEvaluatorScoreResult projectScore(
            SemanticContentItem item,
            BigDecimal score,
            String reason,
            String evidence
    ) {
        EvaluatorRuleGroup group = EvaluatorRuleGroup.valueOf("STYLE_GUIDE");
        EvaluatorRuleCode rule = EvaluatorRuleCode.of(
                "TOV_RUSSIAN_LANGUAGE_CORRECTNESS",
                group
        );
        return projectScore(
                item,
                rule,
                score,
                reason,
                SemanticContentField.DESCRIPTION,
                evidence
        );
    }

    private ConfigurableEvaluatorScoreResult projectScore(
            SemanticContentItem item,
            EvaluatorRuleCode rule,
            BigDecimal score,
            String reason,
            SemanticContentField evidenceField,
            String evidence
    ) {
        EvaluatorRuleGroup group = EvaluatorRuleGroup.valueOf("STYLE_GUIDE");
        RuntimeConfiguration runtime = new RuntimeConfiguration(
                RuntimeConfiguration.NUMERIC_VERSION,
                ExecutionMechanism.LLM,
                RuntimeConfiguration.DEFAULT_LLM.inputs(),
                RuntimeConfiguration.DEFAULT_DETERMINISTIC.output(),
                FailureAction.MARK_FAILED,
                null,
                null
        );
        ConfigurableEvaluatorTaskInput input =
                new ConfigurableEvaluatorTaskInput(
                        group,
                        "evaluator-version:test:language-conservatism",
                        List.of(new ConfigurableEvaluatorItem(
                                item.itemRef(),
                                item.contentHash(),
                                rule,
                                item,
                                PushSemanticEvidenceIndex
                                        .configurableEvaluatorWindows(item)
                        )),
                        null,
                        runtime
                );
        ConfigurableEvaluatorScoreOutput output =
                new ConfigurableEvaluatorScoreOutput(
                        "configurable-evaluator-score-v2",
                        group,
                        "evaluator-version:test:language-conservatism",
                        List.of(new ConfigurableEvaluatorScoreResult(
                                item.itemRef(),
                                item.contentHash(),
                                rule,
                                 score,
                                 reason,
                                 List.of(new EvaluatorScoreEvidence(
                                         evidenceField,
                                         evidence,
                                         1
                                ))
                        ))
                );
        return ((ConfigurableEvaluatorScoreOutput) projector.project(
                input,
                output
        )).results().getFirst();
    }

    private ConfigurableEvaluatorScoreResult projectWordRepetition(
        SemanticContentItem item,
        BigDecimal score,
        List<EvaluatorScoreEvidence> evidence
    ) {
        EvaluatorRuleGroup group = EvaluatorRuleGroup.valueOf("STYLE_GUIDE");
        EvaluatorRuleCode rule = EvaluatorRuleCode.of(
            "TOV_WORD_REPETITION",
            group
        );
        RuntimeConfiguration runtime = new RuntimeConfiguration(
            RuntimeConfiguration.NUMERIC_VERSION,
            ExecutionMechanism.LLM,
            RuntimeConfiguration.DEFAULT_LLM.inputs(),
            RuntimeConfiguration.DEFAULT_DETERMINISTIC.output(),
            FailureAction.MARK_FAILED,
            null,
            null
        );
        ConfigurableEvaluatorTaskInput input =
            new ConfigurableEvaluatorTaskInput(
                group,
                "evaluator-version:test:word-repetition-conservatism",
                List.of(new ConfigurableEvaluatorItem(
                    item.itemRef(),
                    item.contentHash(),
                    rule,
                    item,
                    PushSemanticEvidenceIndex.configurableEvaluatorWindows(
                        item
                    )
                )),
                null,
                runtime
            );
        ConfigurableEvaluatorScoreOutput output =
            new ConfigurableEvaluatorScoreOutput(
                "configurable-evaluator-score-v2",
                group,
                "evaluator-version:test:word-repetition-conservatism",
                List.of(new ConfigurableEvaluatorScoreResult(
                    item.itemRef(),
                    item.contentHash(),
                    rule,
                    score,
                    "Модель указала повтор только по приведённым цитатам.",
                    evidence
                ))
            );
        return ((ConfigurableEvaluatorScoreOutput) projector.project(
            input,
            output
        )).results().getFirst();
    }

    private ConfigurableEvaluatorScoreResult projectInsightGovernment(
            String reason,
            String evidence
    ) {
        SemanticContentItem content = new SemanticContentItem(
                "item-1",
                HASH,
                "Ужин без плиты",
                "Готовые блюда на один-два приёма пищи.",
                List.of(),
                List.of(),
                null,
                "Пользователь выбирает готовый ужин",
                "Пользователь интересуется на готовые блюда."
        );
        return projectScore(
                content,
                EvaluatorRuleCode.of(
                        "INSIGHT_RUSSIAN_GOVERNMENT",
                        EvaluatorRuleGroup.valueOf("STYLE_GUIDE")
                ),
                new BigDecimal("0.60"),
                reason,
                SemanticContentField.INSIGHT_DESCRIPTION,
                evidence
        );
    }
}
