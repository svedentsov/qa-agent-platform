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
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
            assertThat(result.score()).isEqualByComparingTo(expected);
            assertThat(result.reason()).containsPattern("[А-Яа-яЁё]");
            assertThat(result.evidence()).isNotEmpty();
            result.evidence().forEach(evidence -> assertThat(
                evidence.field() == com.svedentsov.qa.pushquality.domain
                    .PushSemanticOutputContracts.SemanticContentField.TITLE
                    ? title : description
            ).contains(evidence.quote()));
        });
    }

    private static ConfigurableEvaluatorTaskInput input(
        DeterministicEvaluatorAlgorithm algorithm,
        Map<String, Integer> parameters,
        String title,
        String description
    ) {
        SemanticContentItem content = new SemanticContentItem(
            "row-1",
            HASH,
            "ru-RU",
            "PROMO",
            "platform-v1",
            title,
            description,
            List.of()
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
                )
            )),
            null,
            runtime(algorithm, parameters)
        );
    }

    private static RuntimeConfiguration runtime(
        DeterministicEvaluatorAlgorithm algorithm,
        Map<String, Integer> parameters
    ) {
        boolean continuous = algorithm
            == DeterministicEvaluatorAlgorithm
                .DESCRIPTION_CODE_POINT_LINEAR_LIMIT;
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
            List.of(
                new InputVariable("title", InputSource.TITLE, true),
                new InputVariable(
                    "description",
                    InputSource.DESCRIPTION,
                    true
                )
            ),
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
