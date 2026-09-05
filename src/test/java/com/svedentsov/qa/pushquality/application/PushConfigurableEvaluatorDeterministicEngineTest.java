package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.DeterministicConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.DeterministicEvaluatorAlgorithm;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.FailureAction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputVariable;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.OutputConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreAnchor;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreDirection;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreScale;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreScaleMode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceContentState;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceMaterial;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceSource;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.DictionaryEntry;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class PushConfigurableEvaluatorDeterministicEngineTest {

    private static final String HASH = "a".repeat(64);
    private static final EvaluatorRuleGroup GROUP =
        EvaluatorRuleGroup.valueOf("GENERAL");
    private final PushConfigurableEvaluatorDeterministicEngine engine =
        new PushConfigurableEvaluatorDeterministicEngine();

    @Test
    void ageRatingUsesOnlyExactAgeMarkers() {
        assertScore(
            DeterministicEvaluatorAlgorithm.AGE_MARKER_ABSENT,
            Map.of(),
            "Меню взрослого перекуса",
            "Новинки уже в приложении",
            "1"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.AGE_MARKER_ABSENT,
            Map.of(),
            "Вино к ужину 18+",
            "Новинки уже в приложении",
            "0"
        );
    }

    @Test
    void emojiCountCountsClustersButNotPlainDigits() {
        assertScore(
            DeterministicEvaluatorAlgorithm.MAX_EMOJI_COUNT,
            Map.of("maximum", 1),
            "3 новых десерта ☕",
            "Уже в приложении",
            "1"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.MAX_EMOJI_COUNT,
            Map.of("maximum", 1),
            "Кофе ☕",
            "Десерт 🥐",
            "0"
        );
    }

    @Test
    void emojiSpacingDoesNotPenalizeMessagesWithoutEmoji() {
        assertScore(
            DeterministicEvaluatorAlgorithm.EMOJI_SPACING,
            Map.of(),
            "Свежий кофе",
            "Уже в приложении",
            "1"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.EMOJI_SPACING,
            Map.of(),
            "Свежий кофе☕",
            "Уже в приложении",
            "0"
        );
    }

    @Test
    void emojiPlacementOwnsOnlyPositionAndAdjacentPunctuation() {
        assertScore(
            DeterministicEvaluatorAlgorithm.EMOJI_PLACEMENT,
            Map.of(),
            "Свежий кофе",
            "Уже в приложении",
            "1"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.EMOJI_PLACEMENT,
            Map.of(),
            "Свежий кофе ☕",
            "Уже в приложении",
            "1"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.EMOJI_PLACEMENT,
            Map.of(),
            "Свежий кофе☕",
            "Уже в приложении",
            "1"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.EMOJI_PLACEMENT,
            Map.of(),
            "☕ Свежий кофе",
            "Уже в приложении",
            "0"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.EMOJI_PLACEMENT,
            Map.of(),
            "Кофе ☕ сегодня",
            "Уже в приложении",
            "0"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.EMOJI_PLACEMENT,
            Map.of(),
            "Свежий кофе? ☕",
            "Уже в приложении",
            "0"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.EMOJI_PLACEMENT,
            Map.of(),
            "Свежий кофе ☕ 🥐",
            "Уже в приложении",
            "1"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.EMOJI_PLACEMENT,
            Map.of(),
            "☕",
            "Уже в приложении",
            "1"
        );
    }

    @Test
    void emojiPoliciesDoNotTreatAnUnknownEmojiAsAConfirmedViolation() {
        assertScore(
            DeterministicEvaluatorAlgorithm
                .EMOJI_REFERENCE_COMPATIBILITY_FRACTION,
            Map.of(),
            "Ваш набор для чая 🍪",
            "Печенье уже в приложении",
            "1"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm
                .EMOJI_REFERENCE_PROHIBITION_FRACTION,
            Map.of(),
            "Ваш набор для чая 🍪",
            "Печенье уже в приложении",
            "1"
        );
    }

    @Test
    void emojiPoliciesUseAnExactPublishedNegativeDecision() {
        DictionaryEntry incompatible = new DictionaryEntry(
            UUID.fromString("e1300000-0000-4000-8000-000000000501"),
            "🫨",
            "compatible=false",
            "unverified"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm
                .EMOJI_REFERENCE_COMPATIBILITY_FRACTION,
            Map.of(),
            "Новинка 🫨",
            "Уже в приложении",
            List.of(incompatible),
            "0"
        );
        DictionaryEntry prohibited = new DictionaryEntry(
            UUID.fromString("e1300000-0000-4000-8000-000000000502"),
            "🍺",
            "prohibited=true",
            "запрещённый класс"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm
                .EMOJI_REFERENCE_PROHIBITION_FRACTION,
            Map.of(),
            "Напитки к ужину 🍺",
            "Уже в приложении",
            List.of(prohibited),
            "0"
        );
    }

    @Test
    void flagDetectionDoesNotTreatOtherEmojiAsFlags() {
        assertScore(
            DeterministicEvaluatorAlgorithm.FLAG_EMOJI_ABSENT,
            Map.of(),
            "Свежая клубника 🍓",
            "Уже в приложении",
            "1"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.FLAG_EMOJI_ABSENT,
            Map.of(),
            "Кофе недели 🇮🇹",
            "Уже в приложении",
            "0"
        );
    }

    @Test
    void detectsKeycapsQuestionsAndRawLinksExactly() {
        assertScore(
            DeterministicEvaluatorAlgorithm.KEYCAP_DIGIT_ABSENT,
            Map.of(),
            "3 новых десерта",
            "Попробуйте сегодня",
            "1"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.KEYCAP_DIGIT_ABSENT,
            Map.of(),
            "3️⃣ новых десерта",
            "Попробуйте сегодня",
            "0"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.QUESTION_MARK_ABSENT,
            Map.of(),
            "Уже выбрали ужин?",
            "Готовые блюда в приложении",
            "0"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.RAW_EXTERNAL_LINK_ABSENT,
            Map.of(),
            "Подробности",
            "Читайте на https://example.com/promo",
            "0"
        );
    }

    @Test
    void comparesLengthsWithUnicodeCodePoints() {
        assertScore(
            DeterministicEvaluatorAlgorithm.DESCRIPTION_NOT_SHORTER_THAN_TITLE,
            Map.of(),
            "Длинный заголовок",
            "Коротко",
            "0"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.TITLE_CODE_POINT_LIMIT,
            Map.of("plainLimit", 21, "emojiLimit", 23),
            "123456789012345678901",
            "Описание",
            "1"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.TITLE_CODE_POINT_LIMIT,
            Map.of("plainLimit", 21, "emojiLimit", 23),
            "123456789012345678901234",
            "Описание",
            "0"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.DESCRIPTION_CODE_POINT_LINEAR_LIMIT,
            Map.of("fullScoreMax", 50, "zeroScoreMin", 66),
            "Заголовок",
            "Паста с креветками — всё в одном пакете. Без оценок качества.",
            "0.3125"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.DESCRIPTION_CODE_POINT_LINEAR_LIMIT,
            Map.of("fullScoreMax", 75, "zeroScoreMin", 106),
            "Заголовок",
            "а".repeat(76),
            "0.9677"
        );
    }

    @Test
    void descriptionLengthExplainsTheResultInPlainRussian() {
        assertDescriptionLengthReason(
            "а".repeat(36),
            "Описание содержит 36 символов и укладывается "
                + "в рекомендуемый предел — до 50 символов."
        );
        assertDescriptionLengthReason(
            "а".repeat(52),
            "Описание содержит 52 символа — на 2 символа больше "
                + "рекомендуемого предела 50 символов. Оценка плавно "
                + "снижается до 0 при длине 66 символов; результат — "
                + "87,5 из 100."
        );
        assertDescriptionLengthReason(
            "а".repeat(66),
            "Описание содержит 66 символов — на 16 символов больше "
                + "рекомендуемого предела 50 символов. При длине "
                + "66 символов и более оценка равна 0."
        );
    }

    @Test
    void computesContinuousFractionsForFormalEditorialRules() {
        assertScore(
            DeterministicEvaluatorAlgorithm.DISCOUNT_DIGIT_FRACTION,
            Map.of(),
            "Скидка 20% на кофе",
            "И десять процентов на чай",
            "0.5"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.SMALL_NUMBER_WORD_FRACTION,
            Map.of(),
            "Три десерта и 4 напитка",
            "Попробуйте сегодня",
            "0.5"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.WORD_REPETITION_FRACTION,
            Map.of(),
            "Скидка на кофе",
            "Скидка на десерт",
            "0.5"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.TYPOGRAPHIC_QUOTES_FRACTION,
            Map.of(),
            "Новинки «Самоката»",
            "И \"кофе\" недели",
            "0.5"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.PUNCTUATION_SPACING_FRACTION,
            Map.of(),
            "Творог без жира, напитки",
            "Йогурт;десерты",
            "0.5"
        );
    }

    @Test
    void punctuationSpacingIgnoresDecimalTimeUrlEllipsisAndAbbreviation() {
        assertScore(
            DeterministicEvaluatorAlgorithm.PUNCTUATION_SPACING_FRACTION,
            Map.of(),
            "Молоко 2,5%; доставка с 8:00",
            "Подробности: https://example.com. И т. д...",
            "1"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.PUNCTUATION_SPACING_FRACTION,
            Map.of(),
            "Творог без жира,напитки",
            "Уже в приложении",
            "0"
        );
    }

    @Test
    void punctuationSpacingCountsEveryEligibleBoundaryAsOneUnit() {
        ConfigurableEvaluatorScoreOutput output = engine.evaluate(input(
            DeterministicEvaluatorAlgorithm.PUNCTUATION_SPACING_FRACTION,
            Map.of(),
            "Начало,слово; слово:текст. конец! финал?фраза",
            "Описание"
        ));

        assertThat(output.results()).singleElement().satisfies(result -> {
            assertThat(result.score()).isEqualByComparingTo("0.5");
            assertThat(result.evidence()).extracting(
                com.svedentsov.qa.pushquality.domain
                    .PushSemanticOutputContracts.EvaluatorScoreEvidence::quote
            ).anyMatch(value -> value.startsWith(","));
        });
    }

    @Test
    void punctuationSpacingPropertyRequiresAnOrdinarySpaceForEachSupportedMark() {
        for (String punctuation : List.of(",", ";", ":", ".", "!", "?")) {
            assertScore(
                DeterministicEvaluatorAlgorithm.PUNCTUATION_SPACING_FRACTION,
                Map.of(),
                "Начало" + punctuation + " следующее",
                "Описание",
                "1"
            );
            assertScore(
                DeterministicEvaluatorAlgorithm.PUNCTUATION_SPACING_FRACTION,
                Map.of(),
                "Начало" + punctuation + "следующее",
                "Описание",
                "0"
            );
        }
    }

    @Test
    void punctuationSpacingDoesNotTreatProtectedSyntaxAsAUnit() {
        assertScore(
            DeterministicEvaluatorAlgorithm.PUNCTUATION_SPACING_FRACTION,
            Map.of(),
            "Цена 2.5 и время 08:30",
            "Ссылка https://example.com/a?b=1. И т. д... 🥐",
            "1"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.PUNCTUATION_SPACING_FRACTION,
            Map.of(),
            "Слово,🥐",
            "Онлайн-магазин",
            "1"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.PUNCTUATION_SPACING_FRACTION,
            Map.of(),
            "Слово, — следующее",
            "Онлайн-магазин",
            "1"
        );
    }

    @Test
    void punctuationSpacingRequiresTheOrdinarySpaceCharacter() {
        assertScore(
            DeterministicEvaluatorAlgorithm.PUNCTUATION_SPACING_FRACTION,
            Map.of(),
            "Слово, следующее",
            "Описание",
            "1"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.PUNCTUATION_SPACING_FRACTION,
            Map.of(),
            "Слово,\u00A0следующее",
            "Описание",
            "0"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.PUNCTUATION_SPACING_FRACTION,
            Map.of(),
            "Слово,\tследующее",
            "Описание",
            "0"
        );
    }

    @Test
    void productPercentagesAreNotDiscountsOrStandaloneSmallNumbers() {
        assertScore(
            DeterministicEvaluatorAlgorithm.DISCOUNT_TITLE_FRACTION,
            Map.of(),
            "Молочный старт",
            "Молоко 1% и 2,5%, кефир и йогурт",
            "1"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.SMALL_NUMBER_WORD_FRACTION,
            Map.of(),
            "Молочный старт",
            "Молоко 1% и 2,5%, кефир и йогурт",
            "1"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.DISCOUNT_TITLE_FRACTION,
            Map.of(),
            "Лук и картошка",
            "Дарим скидку 20% на овощи",
            "0"
        );
    }

    @Test
    void timeNotationIsNotAStandaloneSmallNumber() {
        assertScore(
            DeterministicEvaluatorAlgorithm.SMALL_NUMBER_WORD_FRACTION,
            Map.of(),
            "С 8:00 уже открыты",
            "Привезём хлеб и другие продукты",
            "1"
        );
    }

    @Test
    void decimalMeasureRangeIsNotAStandaloneSmallNumber() {
        assertScore(
            DeterministicEvaluatorAlgorithm.SMALL_NUMBER_WORD_FRACTION,
            Map.of(),
            "Где-то там шипит 🥤",
            "Собираем каталог газировки 1,5–2 л и без сахара",
            "1"
        );
    }

    @Test
    void apostrophesInsideBrandNamesAreNotQuotationMarks() {
        assertScore(
            DeterministicEvaluatorAlgorithm.TYPOGRAPHIC_QUOTES_FRACTION,
            Map.of(),
            "Чипсы Lay's и сухарики Хрусteam",
            "Батончики Picnic, M&M's и Milka Tuc",
            "1"
        );
    }

    @Test
    void positioningUsesExactStorefrontCapabilityAndDeliveryMinimum() {
        assertScoreWithContext(
            DeterministicEvaluatorAlgorithm.POSITIONING_DELIVERY_FRACTION,
            "Самокат — онлайн-магазин продуктов и товаров для дома",
            "Доставка от 15 минут.",
            "{\"schemaVersion\":\"push-campaign-context-v2\","
                + "\"delivery\":{\"minimumMinutes\":15,"
                + "\"sourceRef\":\"delivery:v2\"},"
                + "\"positioning\":{\"storefrontCount\":2,"
                + "\"sourceRef\":\"positioning:v2\"}}",
            "1"
        );
        assertScoreWithContext(
            DeterministicEvaluatorAlgorithm.POSITIONING_DELIVERY_FRACTION,
            "Самокат — онлайн-магазин продуктов и товаров для дома",
            "Доставка за 15 минут.",
            "{\"schemaVersion\":\"push-campaign-context-v2\","
                + "\"delivery\":{\"minimumMinutes\":15,"
                + "\"sourceRef\":\"delivery:v2\"},"
                + "\"positioning\":{\"storefrontCount\":1,"
                + "\"sourceRef\":\"positioning:v2\"}}",
            "0"
        );
        assertScoreWithContext(
            DeterministicEvaluatorAlgorithm.POSITIONING_DELIVERY_FRACTION,
            "Самокат — сервис доставки продуктов",
            "Доставка от 20 минут.",
            "{\"schemaVersion\":\"push-campaign-context-v2\","
                + "\"delivery\":{\"minimumMinutes\":20,"
                + "\"sourceRef\":\"delivery:v2\"},"
                + "\"positioning\":{\"storefrontCount\":1,"
                + "\"sourceRef\":\"positioning:v2\"}}",
            "1"
        );
        assertScoreWithContext(
            DeterministicEvaluatorAlgorithm.POSITIONING_DELIVERY_FRACTION,
            "Ещё Самокат — 20%",
            "Курьер-партнёр доставит от 20 минут.",
            "{\"schemaVersion\":\"push-campaign-context-v2\"," +
                "\"delivery\":{\"minimumMinutes\":15," +
                "\"sourceRef\":\"delivery:v2\"}," +
                "\"positioning\":{\"storefrontCount\":2," +
                "\"sourceRef\":\"positioning:v2\"}}",
            "0"
        );
        assertScoreWithContext(
            DeterministicEvaluatorAlgorithm.POSITIONING_DELIVERY_FRACTION,
            "Для любителей кофе — Самокат",
            "Подборка уже в приложении.",
            "{\"schemaVersion\":\"push-campaign-context-v2\"," +
                "\"delivery\":{\"minimumMinutes\":15," +
                "\"sourceRef\":\"delivery:v2\"}," +
                "\"positioning\":{\"storefrontCount\":2," +
                "\"sourceRef\":\"positioning:v2\"}}",
            "1"
        );
        assertScoreWithContext(
            DeterministicEvaluatorAlgorithm.POSITIONING_DELIVERY_FRACTION,
            "Ещё Самокат — 20%",
            "Скидка уже в приложении.",
            "{\"schemaVersion\":\"push-campaign-context-v2\"," +
                "\"delivery\":{\"minimumMinutes\":15," +
                "\"sourceRef\":\"delivery:v2\"}," +
                "\"positioning\":{\"storefrontCount\":2," +
                "\"sourceRef\":\"positioning:v2\"}}",
            "1"
        );
        assertScoreWithContext(
            DeterministicEvaluatorAlgorithm.POSITIONING_DELIVERY_FRACTION,
            "САМОКАТ - ЛУЧШИЙ СКЛАД 18+?",
            "Подробности в приложении.",
            "{\"schemaVersion\":\"push-campaign-context-v2\"," +
                "\"delivery\":{\"minimumMinutes\":15," +
                "\"sourceRef\":\"delivery:v2\"}," +
                "\"positioning\":{\"storefrontCount\":2," +
                "\"sourceRef\":\"positioning:v2\"}}",
            "0"
        );
    }

    @Test
    void positioningFallsBackToObservablePublishedWordingWithoutLaunchContext() {
        assertScore(
            DeterministicEvaluatorAlgorithm.POSITIONING_DELIVERY_FRACTION,
            Map.of(),
            "Самокат — онлайн-магазин продуктов и товаров для дома",
            "Доставка от 15 минут.",
            "1"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.POSITIONING_DELIVERY_FRACTION,
            Map.of(),
            "Самокат — сервис доставки продуктов",
            "Доставка от 20 минут.",
            "1"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.POSITIONING_DELIVERY_FRACTION,
            Map.of(),
            "Самокат — сервис доставки продуктов",
            "Доставка за 20 минут.",
            "0.5"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.POSITIONING_DELIVERY_FRACTION,
            Map.of(),
            "Самокат — склад продуктов",
            "Подробности в приложении.",
            "0"
        );
    }

    @Test
    void darkstoreTerminologyUsesOnlyExplicitObservableObjectWithoutLaunchContext() {
        assertScore(
            DeterministicEvaluatorAlgorithm.DARKSTORE_TERMINOLOGY_FRACTION,
            Map.of(),
            "Даркстор — склад",
            "Новое помещение открылось.",
            "0"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.DARKSTORE_TERMINOLOGY_FRACTION,
            Map.of(),
            "Работа даркстора",
            "Новое помещение открылось.",
            "1"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.DARKSTORE_TERMINOLOGY_FRACTION,
            Map.of(),
            "Распределительный склад",
            "Новое помещение открылось.",
            "1"
        );
    }

    @Test
    void courierNamingCoversTheExpandedLegalStopList() {
        assertScore(
            DeterministicEvaluatorAlgorithm.COURIER_NAMING_FRACTION,
            Map.of(),
            "Курьеры службы Самоката уже рядом",
            "Заказ скоро будет у вас",
            "0"
        );
        assertScore(
            DeterministicEvaluatorAlgorithm.COURIER_NAMING_FRACTION,
            Map.of(),
            "Курьеры-партнёры Самоката уже рядом",
            "Заказ скоро будет у вас",
            "1"
        );
    }

    @Test
    void usesExactReferenceEntriesWithoutEvaluatorCodeBranches() {
        ConfigurableEvaluatorTaskInput input = input(
            DeterministicEvaluatorAlgorithm.REFERENCE_CANONICAL_VALUE_FRACTION,
            Map.of(),
            "Скидка на САМОКАТ",
            "И на Ютуб",
            List.of(new DictionaryEntry(
                UUID.fromString("e1300000-0000-4000-8000-000000000301"),
                "самокат",
                "Самокат",
                "canonical"
            ))
        );
        ConfigurableEvaluatorScoreOutput output = engine.evaluate(input);
        assertThat(output.results()).singleElement().satisfies(result -> {
            assertThat(result.score()).isEqualByComparingTo("0");
            assertThat(result.reason()).contains("0 из 1");
        });
    }

    @Test
    void understandsArrowReplacementEntriesUsedByEditorialLexicon() {
        ConfigurableEvaluatorTaskInput input = input(
            DeterministicEvaluatorAlgorithm.REFERENCE_CANONICAL_VALUE_FRACTION,
            Map.of(),
            "Ещё новинки и ее выбор",
            "Уже в приложении",
            List.of(
                new DictionaryEntry(
                    UUID.fromString("e1300000-0000-4000-8000-000000000103"),
                    "еще → ещё",
                    null,
                    "canonical"
                ),
                new DictionaryEntry(
                    UUID.fromString("e1300000-0000-4000-8000-000000000104"),
                    "ее → её",
                    null,
                    "canonical"
                )
            )
        );

        ConfigurableEvaluatorScoreOutput output = engine.evaluate(input);

        assertThat(output.results()).singleElement().satisfies(result -> {
            assertThat(result.score()).isEqualByComparingTo("0.5");
            assertThat(result.reason()).contains("1 из 2");
        });
    }

    @Test
    void explainsTheExactDictionaryOperationInAReplacementResult() {
        ConfigurableEvaluatorTaskInput input = input(
            DeterministicEvaluatorAlgorithm.REFERENCE_REPLACEMENT_FRACTION,
            Map.of(),
            "А если просто посмотреть?",
            "Загляните в каталог — вдруг найдётся подходящее",
            List.of(new DictionaryEntry(
                UUID.fromString("e1300000-0000-4000-8000-000000000106"),
                "каталог",
                "приложение",
                "Контекстная редакционная замена."
            ))
        );

        ConfigurableEvaluatorScoreOutput output = engine.evaluate(input);

        assertThat(output.results()).singleElement().satisfies(result -> {
            assertThat(result.score()).isEqualByComparingTo("0");
            assertThat(result.reason()).isEqualTo(
                "В описании пуша найдено «каталог». "
                    + "Правило справочника: требуется замена на "
                    + "«приложение». Словарные формы: соответствует 0 из 1; "
                    + "оценка 0."
            );
            assertThat(result.evidence()).singleElement().satisfies(evidence -> {
                assertThat(evidence.field()).isEqualTo(
                    com.svedentsov.qa.pushquality.domain
                        .PushSemanticOutputContracts.SemanticContentField
                        .DESCRIPTION
                );
                assertThat(evidence.quote()).isEqualTo("каталог");
            });
        });
    }

    @Test
    void calculatesOnlyFromEntriesSelectedByTheEvaluatorBinding() {
        UUID yoEntryId = UUID.fromString(
            "e1300000-0000-4000-8000-000000000103"
        );
        UUID unrelatedEntryId = UUID.fromString(
            "e1300000-0000-4000-8000-000000000106"
        );
        List<DictionaryEntry> completeDictionary = List.of(
            new DictionaryEntry(
                yoEntryId,
                "еще",
                "ещё",
                "Нормативная форма с буквой ё."
            ),
            new DictionaryEntry(
                unrelatedEntryId,
                "каталог",
                "приложение",
                "Контекстная редакционная замена."
            )
        );

        ConfigurableEvaluatorScoreOutput unrelatedOnly = engine.evaluate(input(
            DeterministicEvaluatorAlgorithm
                .REFERENCE_CANONICAL_VALUE_FRACTION,
            Map.of(),
            "Откройте каталог",
            "Посмотрите новинки",
            completeDictionary,
            null,
            List.of(yoEntryId)
        ));
        assertThat(unrelatedOnly.results()).singleElement().satisfies(result -> {
            assertThat(result.score()).isEqualByComparingTo("1");
            assertThat(result.reason()).contains("релевантные единицы не найдены");
        });

        ConfigurableEvaluatorScoreOutput selectedViolation = engine.evaluate(input(
            DeterministicEvaluatorAlgorithm
                .REFERENCE_CANONICAL_VALUE_FRACTION,
            Map.of(),
            "Еще один повод",
            "Посмотрите новинки",
            completeDictionary,
            null,
            List.of(yoEntryId)
        ));
        assertThat(selectedViolation.results()).singleElement().satisfies(result -> {
            assertThat(result.score()).isEqualByComparingTo("0");
            assertThat(result.evidence()).extracting(
                com.svedentsov.qa.pushquality.domain
                    .PushSemanticOutputContracts.EvaluatorScoreEvidence::quote
            ).containsExactly("Еще");
        });
    }

    private void assertScore(
        DeterministicEvaluatorAlgorithm algorithm,
        Map<String, Integer> parameters,
        String title,
        String description,
        String expected
    ) {
        ConfigurableEvaluatorTaskInput input = input(
            algorithm,
            parameters,
            title,
            description
        );
        ConfigurableEvaluatorScoreOutput output = engine.evaluate(input);

        assertThat(output.results()).singleElement().satisfies(result -> {
            assertThat(result.score()).as(result.reason())
                .isEqualByComparingTo(expected);
            assertThat(result.reason()).containsPattern("[А-Яа-яЁё]");
            assertThat(result.evidence()).isNotEmpty();
            result.evidence().forEach(evidence -> assertThat(
                evidence.field() == com.svedentsov.qa.pushquality.domain
                    .PushSemanticOutputContracts.SemanticContentField.TITLE
                    ? title : description
            ).contains(evidence.quote()));
        });
    }

    private void assertScore(
        DeterministicEvaluatorAlgorithm algorithm,
        Map<String, Integer> parameters,
        String title,
        String description,
        List<DictionaryEntry> referenceEntries,
        String expected
    ) {
        ConfigurableEvaluatorScoreOutput output = engine.evaluate(input(
            algorithm,
            parameters,
            title,
            description,
            referenceEntries
        ));
        assertThat(output.results()).singleElement().satisfies(result -> {
            assertThat(result.score()).as(result.reason())
                .isEqualByComparingTo(expected);
            assertThat(result.evidence()).isNotEmpty();
        });
    }

    private void assertDescriptionLengthReason(
        String description,
        String expectedReason
    ) {
        ConfigurableEvaluatorScoreOutput output = engine.evaluate(input(
            DeterministicEvaluatorAlgorithm.DESCRIPTION_CODE_POINT_LINEAR_LIMIT,
            Map.of("fullScoreMax", 50, "zeroScoreMin", 66),
            "Заголовок",
            description
        ));

        assertThat(output.results()).singleElement().satisfies(result ->
            assertThat(result.reason()).isEqualTo(expectedReason)
        );
    }

    private void assertScoreWithContext(
        DeterministicEvaluatorAlgorithm algorithm,
        String title,
        String description,
        String campaignContext,
        String expected
    ) {
        ConfigurableEvaluatorScoreOutput output = engine.evaluate(input(
            algorithm,
            Map.of(),
            title,
            description,
            List.of(),
            campaignContext
        ));
        assertThat(output.results()).singleElement().satisfies(result ->
            assertThat(result.score()).as(result.reason())
                .isEqualByComparingTo(expected)
        );
    }

    private static ConfigurableEvaluatorTaskInput input(
        DeterministicEvaluatorAlgorithm algorithm,
        Map<String, Integer> parameters,
        String title,
        String description
    ) {
        return input(algorithm, parameters, title, description, List.of());
    }

    private static ConfigurableEvaluatorTaskInput input(
        DeterministicEvaluatorAlgorithm algorithm,
        Map<String, Integer> parameters,
        String title,
        String description,
        List<DictionaryEntry> referenceEntries
    ) {
        return input(
            algorithm,
            parameters,
            title,
            description,
            referenceEntries,
            null,
            List.of()
        );
    }

    private static ConfigurableEvaluatorTaskInput input(
        DeterministicEvaluatorAlgorithm algorithm,
        Map<String, Integer> parameters,
        String title,
        String description,
        List<DictionaryEntry> referenceEntries,
        String campaignContext
    ) {
        return input(
            algorithm,
            parameters,
            title,
            description,
            referenceEntries,
            campaignContext,
            List.of()
        );
    }

    private static ConfigurableEvaluatorTaskInput input(
        DeterministicEvaluatorAlgorithm algorithm,
        Map<String, Integer> parameters,
        String title,
        String description,
        List<DictionaryEntry> referenceEntries,
        String campaignContext,
        List<UUID> selectedReferenceEntryIds
    ) {
        SemanticContentItem content = new SemanticContentItem(
            "row-1",
            HASH,
            title,
            description,
            List.of(),
            List.of(),
            campaignContext
        );
        EvaluatorRuleCode code = EvaluatorRuleCode.of(
            "CHECK_DETERMINISTIC",
            GROUP
        );
        return new ConfigurableEvaluatorTaskInput(
            GROUP,
            "evaluator-version:test:1",
            List.of(new ConfigurableEvaluatorItem(
                "evaluator:item-1",
                HASH,
                code,
                content,
                PushSemanticEvidenceIndex.configurableEvaluatorWindows(
                    content
                ),
                referenceEntries.isEmpty() ? List.of() : List.of(
                    new EvaluatorReferenceMaterial(
                        ReferenceType.BRAND_DICTIONARY,
                        null,
                        null,
                        EvaluatorReferenceSource.PROJECT,
                        "e1300000-0000-4000-8000-000000009999",
                        "b".repeat(64),
                        EvaluatorReferenceContentState.AVAILABLE,
                        referenceEntries.size(),
                        referenceEntries.size(),
                        false,
                        referenceEntries
                    )
                )
            )),
            null,
            runtime(algorithm, parameters, selectedReferenceEntryIds)
        );
    }

    private static RuntimeConfiguration runtime(
        DeterministicEvaluatorAlgorithm algorithm,
        Map<String, Integer> parameters
    ) {
        return runtime(algorithm, parameters, List.of());
    }

    private static RuntimeConfiguration runtime(
        DeterministicEvaluatorAlgorithm algorithm,
        Map<String, Integer> parameters,
        List<UUID> selectedReferenceEntryIds
    ) {
        boolean continuous = !Set.of(
            DeterministicEvaluatorAlgorithm.AGE_MARKER_ABSENT,
            DeterministicEvaluatorAlgorithm.MAX_EMOJI_COUNT,
            DeterministicEvaluatorAlgorithm.EMOJI_SPACING,
            DeterministicEvaluatorAlgorithm.EMOJI_PLACEMENT,
            DeterministicEvaluatorAlgorithm.FLAG_EMOJI_ABSENT,
            DeterministicEvaluatorAlgorithm.KEYCAP_DIGIT_ABSENT,
            DeterministicEvaluatorAlgorithm.QUESTION_MARK_ABSENT,
            DeterministicEvaluatorAlgorithm.RAW_EXTERNAL_LINK_ABSENT,
            DeterministicEvaluatorAlgorithm.DESCRIPTION_NOT_SHORTER_THAN_TITLE,
            DeterministicEvaluatorAlgorithm.TITLE_CODE_POINT_LIMIT
        ).contains(algorithm);
        ScoreScale scale = new ScoreScale(
            ScoreScale.CURRENT_VERSION,
            ScoreDirection.HIGHER_IS_BETTER,
            continuous ? ScoreScaleMode.CONTINUOUS : ScoreScaleMode.BINARY,
            continuous ? List.of() : List.of(BigDecimal.ZERO, BigDecimal.ONE),
            List.of(
                new ScoreAnchor(
                    BigDecimal.ZERO,
                    "Не соответствует",
                    "Наблюдаемый текст нарушает бинарное правило."
                ),
                new ScoreAnchor(
                    new BigDecimal("0.5"),
                    "Частично соответствует",
                    "Длина находится в середине линейного интервала."
                ),
                new ScoreAnchor(
                    BigDecimal.ONE,
                    "Соответствует",
                    "Наблюдаемый текст соответствует бинарному правилу."
                )
            ).stream().filter(anchor -> continuous
                || anchor.value().compareTo(new BigDecimal("0.5")) != 0)
                .toList()
        );
        return new RuntimeConfiguration(
            RuntimeConfiguration.NUMERIC_VERSION,
            ExecutionMechanism.DETERMINISTIC,
            java.util.stream.Stream.concat(Stream.of(
                new InputVariable("title", InputSource.TITLE, true),
                new InputVariable(
                    "description",
                    InputSource.DESCRIPTION,
                    true
                )
            ), selectedReferenceEntryIds.isEmpty()
                ? Stream.empty()
                : Stream.of(InputVariable.selectedProjectReference(
                    "reference_brand_dictionary",
                    true,
                    ReferenceType.BRAND_DICTIONARY,
                    UUID.fromString(
                        "e1300000-0000-4000-8000-000000009999"
                    ),
                    selectedReferenceEntryIds
                ))).toList(),
            new OutputConfiguration(
                OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                Set.of(),
                true,
                scale
            ),
            FailureAction.MARK_FAILED,
            null,
            new DeterministicConfiguration(
                DeterministicConfiguration.VERSION,
                algorithm,
                parameters
            )
        );
    }
}
