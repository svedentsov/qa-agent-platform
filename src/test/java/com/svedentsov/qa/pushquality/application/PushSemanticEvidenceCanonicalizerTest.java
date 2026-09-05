package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimExtractOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimType;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RationaleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorOutcome;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRationaleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorReasonCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorScoreResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorScoreEvidence;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorTaskInput;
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

class PushSemanticEvidenceCanonicalizerTest {

    private static final String HASH = "a".repeat(64);
    private static final EvaluatorRuleGroup STYLE_GROUP =
            EvaluatorRuleGroup.valueOf("STYLE");
    private static final EvaluatorRuleGroup INDEPENDENCE_GROUP =
            EvaluatorRuleGroup.valueOf("INDEPENDENCE");
    private static final EvaluatorRuleGroup NUMBERS_GROUP =
            EvaluatorRuleGroup.valueOf("NUMBERS");
    private static final EvaluatorRuleCode SIMPLE_LANGUAGE_RULE =
            EvaluatorRuleCode.of("TOV_SIMPLE_LANGUAGE", STYLE_GROUP);
    private static final EvaluatorRuleCode USER_BENEFIT_RULE =
            EvaluatorRuleCode.of("TOV_USER_BENEFIT", STYLE_GROUP);
    private static final EvaluatorRuleCode FIRST_PERSON_VOICE_RULE =
            EvaluatorRuleCode.of("TOV_FIRST_PERSON_VOICE", STYLE_GROUP);
    private static final EvaluatorRuleCode FRIENDLY_TONE_RULE =
            EvaluatorRuleCode.of("TOV_FRIENDLY_TONE", STYLE_GROUP);
    private static final EvaluatorRuleCode PART_INDEPENDENCE_RULE =
            EvaluatorRuleCode.of(
                    "TOV_PART_INDEPENDENCE",
                    INDEPENDENCE_GROUP
            );
    private static final EvaluatorRuleCode WORD_REPETITION_RULE =
            EvaluatorRuleCode.of("TOV_WORD_REPETITION", STYLE_GROUP);
    private static final EvaluatorRuleCode CRM_NUMBER_EXCEPTION_RULE =
            EvaluatorRuleCode.of(
                    "TOV_CRM_NUMBER_EXCEPTION",
                    NUMBERS_GROUP
            );

    private final PushSemanticEvidenceCanonicalizer canonicalizer =
            new PushSemanticEvidenceCanonicalizer();

    @Test
    void contributesVersionToConfigurableEvaluatorFingerprint() {
        assertThat(PushSemanticOutputValidator.fingerprintVersion(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        )).contains(PushSemanticEvidenceCanonicalizer.VERSION);
    }

    @Test
    void preservesForbiddenEvidenceForStrictPerfectScoreValidation() {
        SemanticContentItem content = item(
                "content-perfect-score",
                "Сыр ломтиками 🧀",
                "Подобрали твёрдые и полутвёрдые сорта"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                SIMPLE_LANGUAGE_RULE,
                content,
                List.of(fullTitleWindow(content))
        );
        ConfigurableEvaluatorScoreOutput output = new ConfigurableEvaluatorScoreOutput(
                "configurable-evaluator-score-v2",
                STYLE_GROUP,
                "evaluator-version:test:score-v2",
                List.of(new ConfigurableEvaluatorScoreResult(
                        item.itemRef(),
                        item.contentHash(),
                        item.ruleCode(),
                        BigDecimal.ONE,
                        "Смысловая связь полностью соблюдена.",
                        List.of(new EvaluatorScoreEvidence(
                                SemanticContentField.DESCRIPTION,
                                "твердые",
                                1
                        ))
                ))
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

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item),
                                "b".repeat(64),
                                runtime
                        ),
                        output
                );

        assertThat(canonical).isSameAs(output);
        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(new EvaluatorScoreEvidence(
                        SemanticContentField.DESCRIPTION,
                        "твердые",
                        1
                ));
    }

    @Test
    void canonicalizesUniqueCaseButPreservesOuterWhitespaceDrift() {
        SemanticContentItem content = item(
                "content-score",
                "Молоко кончилось? 🍮",
                "Привезём свежее молоко"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                SIMPLE_LANGUAGE_RULE,
                content,
                List.of(fullTitleWindow(content))
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
                item,
                List.of(
                        new EvaluatorScoreEvidence(
                                SemanticContentField.TITLE,
                                "молоко",
                                1
                        ),
                        new EvaluatorScoreEvidence(
                                SemanticContentField.DESCRIPTION,
                                " привезём свежее ",
                                1
                        )
                )
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        output
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(
                        new EvaluatorScoreEvidence(
                                SemanticContentField.TITLE,
                                "Молоко",
                                1
                        ),
                        new EvaluatorScoreEvidence(
                                SemanticContentField.DESCRIPTION,
                                " привезём свежее ",
                                1
                        )
                );
    }

    @Test
    void repairsImpossibleOccurrenceForUniqueExactQuotesInEachField() {
        SemanticContentItem content = item(
                "content-unique-occurrences",
                "Ваша вода из стекла",
                "Лечебно-столовая минеральная вода уже в пути"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                WORD_REPETITION_RULE,
                content,
                List.of(fullTitleWindow(content))
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        scoreOutput(item, List.of(
                                new EvaluatorScoreEvidence(
                                        SemanticContentField.TITLE,
                                        "вода",
                                        2
                                ),
                                new EvaluatorScoreEvidence(
                                        SemanticContentField.DESCRIPTION,
                                        "вода",
                                        2
                                )
                        ))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(
                        new EvaluatorScoreEvidence(
                                SemanticContentField.TITLE,
                                "вода",
                                1
                        ),
                        new EvaluatorScoreEvidence(
                                SemanticContentField.DESCRIPTION,
                                "вода",
                                1
                        )
                );
    }

    @Test
    void preservesOutOfRangeOccurrenceWhenExactQuoteIsAmbiguous() {
        SemanticContentItem content = item(
                "content-ambiguous-occurrences",
                "вода и снова вода",
                "Закажите напитки"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                WORD_REPETITION_RULE,
                content,
                List.of(fullTitleWindow(content))
        );
        EvaluatorScoreEvidence ambiguous = new EvaluatorScoreEvidence(
                SemanticContentField.TITLE,
                "вода",
                3
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        scoreOutput(item, List.of(ambiguous))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(ambiguous);
    }

    @Test
    void repairsExactNumericQuoteAssignedToTheWrongPushField() {
        SemanticContentItem content = item(
                "content-cross-field",
                "Вспомнили про молоко",
                "Оно ждёт в вашем заказе, просто добавьте в корзину"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                USER_BENEFIT_RULE,
                content,
                List.of(fullTitleWindow(content))
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
                item,
                List.of(new EvaluatorScoreEvidence(
                        SemanticContentField.DESCRIPTION,
                        "молоко",
                        1
                ))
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

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item),
                                "b".repeat(64),
                                runtime
                        ),
                        output
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(new EvaluatorScoreEvidence(
                        SemanticContentField.TITLE,
                        "молоко",
                        1
                ));
    }

    @Test
    void leavesReorderedNumericQuoteForFailClosedGrounding() {
        SemanticContentItem content = item(
                "content-score",
                "Ужин без плиты",
                "Блюда из раздела привезём"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                SIMPLE_LANGUAGE_RULE,
                content,
                List.of(fullTitleWindow(content))
        );
        EvaluatorScoreEvidence reordered = new EvaluatorScoreEvidence(
                SemanticContentField.DESCRIPTION,
                "привезём блюда из раздела",
                1
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        scoreOutput(item, List.of(reordered))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(reordered);
    }

    @Test
    void canonicalizesUniqueNumericQuoteAfterTypographicDashDrift() {
        SemanticContentItem content = item(
                "content-dash",
                "Miau-signal accepted",
                "Cat food is ready"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                SIMPLE_LANGUAGE_RULE,
                content,
                List.of(fullTitleWindow(content))
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        scoreOutput(item, List.of(
                                new EvaluatorScoreEvidence(
                                        SemanticContentField.TITLE,
                                        "Miau\u2011signal accepted",
                                        1
                                )
                        ))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(new EvaluatorScoreEvidence(
                        SemanticContentField.TITLE,
                        "Miau-signal accepted",
                        1
                ));
    }

    @Test
    void canonicalizesUniqueNumericQuoteAfterCaseAndDashDrift() {
        SemanticContentItem content = item(
                "content-case-dash",
                "Ваша кофейная рутина",
                "Дрип-пакеты и молотый кофе уже в приложении"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                SIMPLE_LANGUAGE_RULE,
                content,
                List.of(fullTitleWindow(content))
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        scoreOutput(item, List.of(
                                new EvaluatorScoreEvidence(
                                        SemanticContentField.DESCRIPTION,
                                        "дрип\u2011пакеты",
                                        1
                                )
                        ))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(new EvaluatorScoreEvidence(
                        SemanticContentField.DESCRIPTION,
                        "Дрип-пакеты",
                        1
                ));
    }

    @Test
    void repairsExactFirstPersonVoiceQuoteAssignedToTheWrongPushField() {
        SemanticContentItem content = item(
                "content-first-person-cross-field",
                "Завтрак от Самоката",
                "Пока Вы просыпаетесь, заказ уже в пути. "
                        + "Доставка от 15 минут ➡️"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                FIRST_PERSON_VOICE_RULE,
                content,
                List.of(fullTitleWindow(content))
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        scoreOutput(item, List.of(
                                new EvaluatorScoreEvidence(
                                        SemanticContentField.DESCRIPTION,
                                        "от Самоката",
                                        1
                                )
                        ))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(new EvaluatorScoreEvidence(
                        SemanticContentField.TITLE,
                        "от Самоката",
                        1
                ));
    }

    @Test
    void leavesAmbiguousCrossFieldQuoteForFailClosedGrounding() {
        SemanticContentItem content = item(
                "content-ambiguous-cross-field",
                "от Самоката и ещё раз от Самоката",
                "Описание"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                FIRST_PERSON_VOICE_RULE,
                content,
                List.of(fullTitleWindow(content))
        );
        EvaluatorScoreEvidence ambiguous = new EvaluatorScoreEvidence(
                SemanticContentField.DESCRIPTION,
                "от Самоката",
                1
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        scoreOutput(item, List.of(ambiguous))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(ambiguous);
    }

    @Test
    void removesOneProviderAddedTerminalMarkFromAUniqueFriendlyToneQuote() {
        SemanticContentItem content = item(
                "content-friendly-tone-terminal-mark",
                "Тяжёлый груз — не для вас",
                "Закажите газированную воду Святой Источник — "
                        + "привезём к дому 🚚"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                FRIENDLY_TONE_RULE,
                content,
                List.of(fullTitleWindow(content))
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        scoreOutput(item, List.of(
                                new EvaluatorScoreEvidence(
                                        SemanticContentField.TITLE,
                                        "Тяжёлый груз — не для вас.",
                                        1
                                )
                        ))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(new EvaluatorScoreEvidence(
                        SemanticContentField.TITLE,
                        "Тяжёлый груз — не для вас",
                        1
                ));
    }

    @Test
    void leavesAmbiguousTerminalPunctuationDriftForFailClosedGrounding() {
        SemanticContentItem content = item(
                "content-ambiguous-terminal-mark",
                "точно не для вас, снова не для вас",
                "Описание"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                FRIENDLY_TONE_RULE,
                content,
                List.of(fullTitleWindow(content))
        );
        EvaluatorScoreEvidence ambiguous = new EvaluatorScoreEvidence(
                SemanticContentField.TITLE,
                "не для вас.",
                1
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        scoreOutput(item, List.of(ambiguous))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(ambiguous);
    }

    @Test
    void canonicalizesUniqueYoVariantFromARealBenefitResponse() {
        SemanticContentItem content = item(
                "content-benefit-yo",
                "Для бутербродов",
                "Собрали разные твёрдые сыры"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                USER_BENEFIT_RULE,
                content,
                List.of(fullTitleWindow(content))
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        scoreOutput(item, List.of(
                                new EvaluatorScoreEvidence(
                                        SemanticContentField.DESCRIPTION,
                                        "твердые сыры",
                                        1
                                )
                        ))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(new EvaluatorScoreEvidence(
                        SemanticContentField.DESCRIPTION,
                        "твёрдые сыры",
                        1
                ));
    }

    @Test
    void restoresOneBoundedInflectionInAUniqueBenefitPhrase() {
        SemanticContentItem content = item(
                "content-benefit-inflection",
                "Красота рядом",
                "Средства для ухода и красоты"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                USER_BENEFIT_RULE,
                content,
                List.of(fullTitleWindow(content))
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        scoreOutput(item, List.of(
                                new EvaluatorScoreEvidence(
                                        SemanticContentField.DESCRIPTION,
                                        "уход и красоты",
                                        1
                                )
                        ))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(new EvaluatorScoreEvidence(
                        SemanticContentField.DESCRIPTION,
                        "ухода и красоты",
                        1
                ));
    }

    @Test
    void leavesAmbiguousBenefitInflectionForFailClosedGrounding() {
        SemanticContentItem content = item(
                "content-benefit-ambiguous-inflection",
                "Красота рядом",
                "Средства для ухода и красоты, ухода и красоты"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                USER_BENEFIT_RULE,
                content,
                List.of(fullTitleWindow(content))
        );
        EvaluatorScoreEvidence ambiguous = new EvaluatorScoreEvidence(
                SemanticContentField.DESCRIPTION,
                "уход и красоты",
                1
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        scoreOutput(item, List.of(ambiguous))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(ambiguous);
    }

    @Test
    void leavesAmbiguousCaseAndDashVariantForFailClosedGrounding() {
        SemanticContentItem content = item(
                "content-ambiguous-case-dash",
                "Дрип-пакеты и Дрип-пакеты",
                "Описание"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                SIMPLE_LANGUAGE_RULE,
                content,
                List.of(fullTitleWindow(content))
        );
        EvaluatorScoreEvidence ambiguous = new EvaluatorScoreEvidence(
                SemanticContentField.TITLE,
                "дрип\u2011пакеты",
                1
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        scoreOutput(item, List.of(ambiguous))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(ambiguous);
    }

    @Test
    void expandsUniqueCrmNumberRangeEndpointToExactSourceQuote() {
        SemanticContentItem content = item(
                "content-crm-number-range",
                "Где-то там шипит 🥤",
                "Собираем каталог газировки 1,5–2 л и без сахара"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                CRM_NUMBER_EXCEPTION_RULE,
                content,
                List.of(fullTitleWindow(content))
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                NUMBERS_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        scoreOutput(item, List.of(
                                new EvaluatorScoreEvidence(
                                        SemanticContentField.DESCRIPTION,
                                        "1,5 л",
                                        1
                                ),
                                new EvaluatorScoreEvidence(
                                        SemanticContentField.DESCRIPTION,
                                        "2 л",
                                        1
                                )
                        ))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(
                        new EvaluatorScoreEvidence(
                                SemanticContentField.DESCRIPTION,
                                "1,5–2 л",
                                1
                        ),
                        new EvaluatorScoreEvidence(
                                SemanticContentField.DESCRIPTION,
                                "2 л",
                                1
                        )
                );
    }

    @Test
    void restoresUniqueCrmPercentageAndNounToExactSourceOrder() {
        SemanticContentItem content = item(
                "content-crm-percentage-order",
                "Творожные снова в деле",
                "Дарим скидку 20% на пельмени с творогом. Действует до 22:00"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                CRM_NUMBER_EXCEPTION_RULE,
                content,
                List.of(fullTitleWindow(content))
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                NUMBERS_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        scoreOutput(item, List.of(
                                new EvaluatorScoreEvidence(
                                        SemanticContentField.DESCRIPTION,
                                        "20% скидку",
                                        1
                                ),
                                new EvaluatorScoreEvidence(
                                        SemanticContentField.DESCRIPTION,
                                        "22:00",
                                        1
                                )
                        ))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(
                        new EvaluatorScoreEvidence(
                                SemanticContentField.DESCRIPTION,
                                "скидку 20%",
                                1
                        ),
                        new EvaluatorScoreEvidence(
                                SemanticContentField.DESCRIPTION,
                                "22:00",
                                1
                        )
                );
    }

    @Test
    void leavesAmbiguousCrmPercentageAndNounOrderForFailClosedGrounding() {
        SemanticContentItem content = item(
                "content-ambiguous-crm-percentage-order",
                "Две скидки",
                "Дарим скидку 20%, затем снова скидку 20%"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                CRM_NUMBER_EXCEPTION_RULE,
                content,
                List.of(fullTitleWindow(content))
        );
        EvaluatorScoreEvidence ambiguous = new EvaluatorScoreEvidence(
                SemanticContentField.DESCRIPTION,
                "20% скидку",
                1
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                NUMBERS_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        scoreOutput(item, List.of(ambiguous))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(ambiguous);
    }

    @Test
    void leavesAmbiguousCrmNumberRangeEndpointForFailClosedGrounding() {
        SemanticContentItem content = item(
                "content-ambiguous-crm-number-range",
                "Два формата",
                "Форматы 1,5–2 л и 1,5–3 л"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                CRM_NUMBER_EXCEPTION_RULE,
                content,
                List.of(fullTitleWindow(content))
        );
        EvaluatorScoreEvidence ambiguous = new EvaluatorScoreEvidence(
                SemanticContentField.DESCRIPTION,
                "1,5 л",
                1
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                NUMBERS_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        scoreOutput(item, List.of(ambiguous))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(ambiguous);
    }

    @Test
    void doesNotExpandRangeEndpointForAnotherEvaluator() {
        SemanticContentItem content = item(
                "content-other-number-range",
                "Где-то там шипит 🥤",
                "Собираем каталог газировки 1,5–2 л и без сахара"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                SIMPLE_LANGUAGE_RULE,
                content,
                List.of(fullTitleWindow(content))
        );
        EvaluatorScoreEvidence shortened = new EvaluatorScoreEvidence(
                SemanticContentField.DESCRIPTION,
                "1,5 л",
                1
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        scoreOutput(item, List.of(shortened))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(shortened);
    }

    @Test
    void repairsImpossibleNumericQuoteOccurrenceWhenQuoteIsUnique() {
        SemanticContentItem content = item(
                "content-occurrence",
                "Кофе недели",
                "Скидка действует. Доставка от 20 минут."
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                SIMPLE_LANGUAGE_RULE,
                content,
                List.of(fullTitleWindow(content))
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        scoreOutput(item, List.of(
                                new EvaluatorScoreEvidence(
                                        SemanticContentField.DESCRIPTION,
                                        "Доставка от 20 минут.",
                                        2
                                )
                        ))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(new EvaluatorScoreEvidence(
                        SemanticContentField.DESCRIPTION,
                        "Доставка от 20 минут.",
                        1
                ));
    }

    @Test
    void leavesAmbiguousNumericDashVariantForFailClosedGrounding() {
        SemanticContentItem content = item(
                "content-ambiguous-dash",
                "Miau-signal and Miau-signal",
                "Cat food is ready"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                SIMPLE_LANGUAGE_RULE,
                content,
                List.of(fullTitleWindow(content))
        );
        EvaluatorScoreEvidence ambiguous = new EvaluatorScoreEvidence(
                SemanticContentField.TITLE,
                "Miau\u2011signal",
                1
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        scoreOutput(item, List.of(ambiguous))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(ambiguous);
    }

    @Test
    void preservesNumericQuoteAfterWhitespaceAdjacentToCommaDrift() {
        SemanticContentItem content = item(
                "content-punctuation-space",
                "Protein selection",
                "fat-free,protein drinks"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                SIMPLE_LANGUAGE_RULE,
                content,
                List.of(fullTitleWindow(content))
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        scoreOutput(item, List.of(
                                new EvaluatorScoreEvidence(
                                        SemanticContentField.DESCRIPTION,
                                        "fat-free, protein drinks",
                                        1
                                )
                        ))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(new EvaluatorScoreEvidence(
                        SemanticContentField.DESCRIPTION,
                        "fat-free, protein drinks",
                        1
                ));
    }

    @Test
    void leavesInflectedNumericQuoteForFailClosedGrounding() {
        SemanticContentItem content = item(
                "content-inflection",
                "\u041f\u0440\u043e\u0442\u0435\u0438\u043d \u043d\u0430 \u043d\u0443\u043b\u0435",
                "Description"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                SIMPLE_LANGUAGE_RULE,
                content,
                List.of(fullTitleWindow(content))
        );
        EvaluatorScoreEvidence inflected = new EvaluatorScoreEvidence(
                SemanticContentField.TITLE,
                "\u043d\u043e\u043b\u044c",
                1
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        scoreOutput(item, List.of(inflected))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(inflected);
    }

    @Test
    void restoresLongCompleteFieldAfterOneWordFinalInflectionDrift() {
        SemanticContentItem content = item(
                "content-full-field-inflection",
                "Всё для этих дней",
                "Привезём прокладки и косметику для вас"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                SIMPLE_LANGUAGE_RULE,
                content,
                List.of(fullTitleWindow(content))
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        scoreOutput(item, List.of(
                                new EvaluatorScoreEvidence(
                                        SemanticContentField.DESCRIPTION,
                                        "привезём прокладки и косметика для вас",
                                        1
                                )
                        ))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(new EvaluatorScoreEvidence(
                        SemanticContentField.DESCRIPTION,
                        "Привезём прокладки и косметику для вас",
                        1
                ));
    }

    @Test
    void leavesLongFieldWithNonFinalLetterDriftForFailClosedGrounding() {
        SemanticContentItem content = item(
                "content-non-final-drift",
                "Всё для этих дней",
                "Привезём прокладки и косметику для вас"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                SIMPLE_LANGUAGE_RULE,
                content,
                List.of(fullTitleWindow(content))
        );
        EvaluatorScoreEvidence drift = new EvaluatorScoreEvidence(
                SemanticContentField.DESCRIPTION,
                "приведём прокладки и косметику для вас",
                1
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        scoreOutput(item, List.of(drift))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(drift);
    }

    @Test
    void restoresUniqueWordFinalInflectionForWordRepetitionOnly() {
        SemanticContentItem content = item(
                "content-word-repetition",
                "Большая вода 🚰",
                "Доставим пять литров негазированной воды"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                WORD_REPETITION_RULE,
                content,
                List.of(fullTitleWindow(content))
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        scoreOutput(item, List.of(
                                new EvaluatorScoreEvidence(
                                        SemanticContentField.DESCRIPTION,
                                        "вода",
                                        1
                                )
                        ))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(new EvaluatorScoreEvidence(
                        SemanticContentField.DESCRIPTION,
                        "воды",
                        1
                ));
    }

    @Test
    void leavesShortInflectionUntouchedForAnotherEvaluator() {
        SemanticContentItem content = item(
                "content-other-evaluator",
                "Большая вода 🚰",
                "Доставим пять литров негазированной воды"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                SIMPLE_LANGUAGE_RULE,
                content,
                List.of(fullTitleWindow(content))
        );
        EvaluatorScoreEvidence evidence = new EvaluatorScoreEvidence(
                SemanticContentField.DESCRIPTION,
                "вода",
                1
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        scoreOutput(item, List.of(evidence))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(evidence);
    }

    @Test
    void derivesUnicodeCodePointCoordinatesFromUniqueNfcExcerpt() {
        SemanticContentItem item = item(
                "item-1",
                "😀 Cafe\u0301!",
                "Описание"
        );
        ClaimExtractOutput output = output(
                item,
                new EvidenceSpan(
                        SemanticContentField.TITLE,
                        0,
                        1,
                        "Cafe\u0301"
                )
        );

        ClaimExtractOutput canonical = (ClaimExtractOutput)
                canonicalizer.canonicalize(
                        new ContentTaskInput(
                                SemanticTaskType.CLAIM_EXTRACT,
                                List.of(item)
                        ),
                        output
                );

        assertThat(canonical.results().getFirst().claimCandidates())
                .singleElement()
                .extracting(ClaimCandidate::evidence)
                .satisfies(span -> {
                    assertThat(span.startCodePoint()).isEqualTo(2);
                    assertThat(span.endCodePoint()).isEqualTo(6);
                    assertThat(span.excerpt()).isEqualTo("Café");
                });
    }

    @Test
    void leavesMissingAndRepeatedExcerptsForFailClosedGrounding() {
        SemanticContentItem repeated = item(
                "item-repeated",
                "скидка и скидка",
                "Описание"
        );
        EvidenceSpan ambiguous = new EvidenceSpan(
                SemanticContentField.TITLE,
                1,
                2,
                "скидка"
        );
        ClaimExtractOutput repeatedResult = canonicalize(
                repeated,
                output(repeated, ambiguous)
        );

        assertThat(repeatedResult.results().getFirst()
                .claimCandidates().getFirst().evidence())
                .isSameAs(ambiguous);

        SemanticContentItem missing = item(
                "item-missing",
                "другая строка",
                "Описание"
        );
        EvidenceSpan absent = new EvidenceSpan(
                SemanticContentField.TITLE,
                1,
                2,
                "скидка"
        );
        ClaimExtractOutput missingResult = canonicalize(
                missing,
                output(missing, absent)
        );

        assertThat(missingResult.results().getFirst()
                .claimCandidates().getFirst().evidence())
                .isSameAs(absent);
    }

    @Test
    void restoresToneOfVoiceExcerptFromExactServerWindowCoordinates() {
        SemanticContentItem content = item(
                "content-1",
                "Заказ готов",
                "Заберите его в ближайшем магазине"
        );
        EvidenceSpan serverWindow = new EvidenceSpan(
                SemanticContentField.TITLE,
                0,
                11,
                "Заказ готов"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "tov-item-1",
                HASH,
                SIMPLE_LANGUAGE_RULE,
                content,
                List.of(serverWindow)
        );
        EvidenceSpan providerEvidence = new EvidenceSpan(
                SemanticContentField.TITLE,
                0,
                11,
                "Заказ готов\nЗаберите его в ближайшем магазине"
        );
        ConfigurableEvaluatorOutput output = new ConfigurableEvaluatorOutput(
                "configurable-evaluator-v1",
                STYLE_GROUP,
                "tov-policy-ru-RU-rollout-v1",
                List.of(new ConfigurableEvaluatorResult(
                        item.itemRef(),
                        HASH,
                        item.ruleCode(),
                        EvaluatorOutcome.VIOLATION,
                        EvaluatorReasonCode.RULE_VIOLATION_OBSERVED,
                        providerEvidence,
                        EvaluatorRationaleCode.DIRECT_RULE_EVIDENCE,
                        null
                ))
        );

        ConfigurableEvaluatorOutput canonical = (ConfigurableEvaluatorOutput)
                canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "tov-policy-ru-RU-rollout-v1",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        output
                );

        assertThat(canonical.results().getFirst().evidence())
                .isEqualTo(serverWindow);
    }

    @Test
    void doesNotChangeToneOfVoiceEvidenceWithUnknownCoordinates() {
        SemanticContentItem content = item(
                "content-1",
                "Заказ готов",
                "Заберите его в ближайшем магазине"
        );
        EvidenceSpan serverWindow = new EvidenceSpan(
                SemanticContentField.TITLE,
                0,
                11,
                "Заказ готов"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "tov-item-1",
                HASH,
                SIMPLE_LANGUAGE_RULE,
                content,
                List.of(serverWindow)
        );
        EvidenceSpan providerEvidence = new EvidenceSpan(
                SemanticContentField.TITLE,
                1,
                11,
                "Неизвестный фрагмент"
        );
        ConfigurableEvaluatorOutput output = new ConfigurableEvaluatorOutput(
                "configurable-evaluator-v1",
                STYLE_GROUP,
                "tov-policy-ru-RU-rollout-v1",
                List.of(new ConfigurableEvaluatorResult(
                        item.itemRef(),
                        HASH,
                        item.ruleCode(),
                        EvaluatorOutcome.VIOLATION,
                        EvaluatorReasonCode.RULE_VIOLATION_OBSERVED,
                        providerEvidence,
                        EvaluatorRationaleCode.DIRECT_RULE_EVIDENCE,
                        null
                ))
        );

        ConfigurableEvaluatorOutput canonical = (ConfigurableEvaluatorOutput)
                canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "tov-policy-ru-RU-rollout-v1",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        output
                );

        assertThat(canonical.results().getFirst().evidence())
                .isSameAs(providerEvidence);
    }

    @Test
    void restoresToneOfVoiceCoordinatesFromExactServerWindowText() {
        SemanticContentItem content = item(
                "content-1",
                "Сверхдлинный заголовок для пуша",
                "Описание"
        );
        EvidenceSpan serverWindow = new EvidenceSpan(
                SemanticContentField.TITLE,
                0,
                31,
                "Сверхдлинный заголовок для пуша"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "tov-item-1",
                HASH,
                PART_INDEPENDENCE_RULE,
                content,
                List.of(serverWindow)
        );
        EvidenceSpan providerEvidence = new EvidenceSpan(
                SemanticContentField.TITLE,
                0,
                30,
                "Сверхдлинный заголовок для пуша"
        );
        ConfigurableEvaluatorOutput output = new ConfigurableEvaluatorOutput(
                "configurable-evaluator-v1",
                INDEPENDENCE_GROUP,
                "tov-policy-ru-RU-rollout-v1",
                List.of(new ConfigurableEvaluatorResult(
                        item.itemRef(),
                        HASH,
                        item.ruleCode(),
                        EvaluatorOutcome.VIOLATION,
                        EvaluatorReasonCode.RULE_VIOLATION_OBSERVED,
                        providerEvidence,
                        EvaluatorRationaleCode.DIRECT_RULE_EVIDENCE,
                        null
                ))
        );

        ConfigurableEvaluatorOutput canonical = (ConfigurableEvaluatorOutput)
                canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                INDEPENDENCE_GROUP,
                                "tov-policy-ru-RU-rollout-v1",
                                List.of(item),
                                null,
                                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                        ),
                        output
                );

        assertThat(canonical.results().getFirst().evidence())
                .isEqualTo(serverWindow);
    }

    private ClaimExtractOutput canonicalize(
            SemanticContentItem item,
            ClaimExtractOutput output
    ) {
        return (ClaimExtractOutput) canonicalizer.canonicalize(
                new ContentTaskInput(
                        SemanticTaskType.CLAIM_EXTRACT,
                        List.of(item)
                ),
                output
        );
    }

    private static ConfigurableEvaluatorScoreOutput scoreOutput(
            ConfigurableEvaluatorItem item,
            List<EvaluatorScoreEvidence> evidence
    ) {
        return new ConfigurableEvaluatorScoreOutput(
                "configurable-evaluator-score-v2",
                item.ruleCode().family(),
                "evaluator-version:test:score-v2",
                List.of(new ConfigurableEvaluatorScoreResult(
                        item.itemRef(),
                        item.contentHash(),
                        item.ruleCode(),
                        new BigDecimal("0.5"),
                        "Краткое объяснение оценки.",
                        evidence
                ))
        );
    }

    private static EvidenceSpan fullTitleWindow(SemanticContentItem item) {
        return new EvidenceSpan(
                SemanticContentField.TITLE,
                0,
                item.title().codePointCount(0, item.title().length()),
                item.title()
        );
    }

    private static ClaimExtractOutput output(
            SemanticContentItem item,
            EvidenceSpan evidence
    ) {
        return new ClaimExtractOutput(
                "claim-extract-v1",
                List.of(new ClaimItemResult(
                        item.itemRef(),
                        item.contentHash(),
                        ItemResultStatus.COMPLETED,
                        List.of(new ClaimCandidate(
                                ClaimType.ABSOLUTE_CLAIM,
                                evidence,
                                null,
                                RationaleCode.EXPLICIT_LITERAL
                        )),
                        null
                ))
        );
    }

    private static SemanticContentItem item(
            String itemRef,
            String title,
            String description
    ) {
        return new SemanticContentItem(
                itemRef,
                HASH,
                title,
                description,
                List.of()
        );
    }
}
