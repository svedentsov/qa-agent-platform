package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess.EvaluationSubjectType;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess.ExpectedReference;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.FailureAction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.OutputConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreAnchor;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreDirection;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreScale;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreScaleMode;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.DictionaryEntry;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.ExampleKind;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorExample;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorOutcome;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorReasonCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorScoreEvidence;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceContentState;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceMaterial;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceSource;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticNumericOutputValidationTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "10000000-0000-0000-0000-000000000011"
    );
    private static final UUID RUN_ID = UUID.fromString(
        "20000000-0000-0000-0000-000000000012"
    );
    private static final String HASH = "a".repeat(64);
    private static final EvaluatorRuleGroup FAMILY =
        EvaluatorRuleGroup.valueOf("STYLE");
    private static final EvaluatorRuleCode CODE =
        EvaluatorRuleCode.of("QUALITY_FRIENDLY", FAMILY);

    private final PushSemanticTaskContractRegistry contracts =
        new PushSemanticTaskContractRegistry(
            new PushSemanticRubricRegistry(),
            new PushSemanticOutputSchemaRegistry()
        );
    private final PushSemanticOutputValidator outputValidator =
        new PushSemanticOutputValidator();
    private final PushEvidenceGroundingValidator groundingValidator =
        new PushEvidenceGroundingValidator();

    @Test
    void acceptsAllowedScoreAndGroundsTheRequestedQuoteOccurrence() {
        ConfigurableEvaluatorTaskInput input = input();
        ConfigurableEvaluatorScoreOutput output = numericOutput(
            new BigDecimal("0.5"),
            new EvaluatorScoreEvidence(
                SemanticContentField.TITLE,
                "Bad",
                2
            )
        );

        var grounded = groundingValidator.validate(
            outputValidator.validate(access(input), input, output)
        );

        assertThat(grounded.validated().output()).isSameAs(output);
    }

    @Test
    void rejectsScoreOutsideTheImmutableEvaluatorScale() {
        ConfigurableEvaluatorTaskInput input = input();

        assertThatThrownBy(() -> outputValidator.validate(
            access(input),
            input,
            numericOutput(new BigDecimal("0.6"), null)
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("exact task/reference");
    }

    @Test
    void rejectsAQuoteOccurrenceThatDoesNotExist() {
        ConfigurableEvaluatorTaskInput input = input();
        ConfigurableEvaluatorScoreOutput output = numericOutput(
            BigDecimal.ONE,
            new EvaluatorScoreEvidence(
                SemanticContentField.TITLE,
                "Bad",
                3
            )
        );

        assertThatThrownBy(() -> groundingValidator.validate(
            outputValidator.validate(access(input), input, output)
        )).isInstanceOfSatisfying(
            PushEvidenceGroundingValidator.GroundingRejectedException.class,
            failure -> assertThat(failure.violation()).isEqualTo(
                PushEvidenceGroundingValidator.GroundingViolation
                    .QUOTE_OCCURRENCE_MISSING
            )
        );
    }

    @Test
    void appliesExactBoundaryAfterTheProviderDecision() {
        ConfigurableEvaluatorTaskInput base = input(true);
        ConfigurableEvaluatorItem source = base.items().getFirst();
        GlobalEvaluatorExample boundary = new GlobalEvaluatorExample(
            ExampleKind.BOUNDARY,
            source.content().title(),
            source.content().description(),
            Map.of(),
            null,
            List.of(),
            List.of(new com.svedentsov.qa.pushquality.domain
                .PushGlobalEvaluatorContracts.GlobalEvaluatorEvidence(
                    SemanticContentField.TITLE,
                    "Bad title Bad"
                )),
            new BigDecimal("0.5"),
            "Точная граница является примером для модели.",
            true
        );
        ConfigurableEvaluatorTaskInput input =
            new ConfigurableEvaluatorTaskInput(
                base.evaluatorGroup(),
                base.evaluatorVersion(),
                List.of(new ConfigurableEvaluatorItem(
                    source.itemRef(),
                    source.contentHash(),
                    source.ruleCode(),
                    source.content(),
                    source.evidenceWindows(),
                    source.referenceMaterials(),
                    List.of(boundary)
                )),
                base.promptSelectionDigest(),
                base.runtimeConfiguration()
            );
        ConfigurableEvaluatorScoreOutput providerOutput =
            numericOutput(BigDecimal.ONE, null);

        var validated = outputValidator.validate(
            access(input),
            input,
            providerOutput
        );

        ConfigurableEvaluatorScoreResult result =
            ((ConfigurableEvaluatorScoreOutput) validated.output())
                .results().getFirst();
        assertThat(result.score()).isEqualByComparingTo("0.5");
        assertThat(result.reason()).isEqualTo(
            "Точная граница является примером для модели."
        );
        assertThat(result.evidence()).containsExactly(
            new EvaluatorScoreEvidence(
                SemanticContentField.TITLE,
                "Bad title Bad",
                1
            )
        );
    }

    @Test
    void acceptsEmptyEvidenceForPerfectScoreWhenEvidenceIsRequired() {
        ConfigurableEvaluatorTaskInput input = input(true);

        assertThat(outputValidator.validate(
            access(input),
            input,
            numericOutput(BigDecimal.ONE, null)
        ).output()).isInstanceOf(ConfigurableEvaluatorScoreOutput.class);
    }

    @Test
    void groundsThenRemovesProviderEvidenceForAPerfectRequiredScore() {
        ConfigurableEvaluatorTaskInput input = input(true);
        ConfigurableEvaluatorScoreOutput output = numericOutput(
            BigDecimal.ONE,
            new EvaluatorScoreEvidence(
                SemanticContentField.TITLE,
                "Bad",
                1
            )
        );

        var grounded = groundingValidator.validate(
            outputValidator.validate(access(input), input, output)
        );

        assertThat(((ConfigurableEvaluatorScoreOutput) grounded
            .validated().output()).results().getFirst().evidence())
            .hasSize(1);
        assertThat(((ConfigurableEvaluatorScoreOutput) grounded.output())
            .results().getFirst().evidence()).isEmpty();
        assertThat(grounded.perfectScoreEvidenceRemoved()).isTrue();
        assertThat(grounded.normalizationReceipt().validatorVersion())
            .isEqualTo(PushEvidenceGroundingValidator.VERSION);
        assertThat(grounded.normalizationReceipt().normalizedResultCount())
            .isEqualTo(1);
        assertThat(grounded.normalizationReceipt().removedEvidenceCount())
            .isEqualTo(1);
    }

    @Test
    void rejectsImpossiblePerfectScoreOccurrenceBeforeNormalization() {
        ConfigurableEvaluatorTaskInput input = input(true);
        ConfigurableEvaluatorScoreOutput output = numericOutput(
            BigDecimal.ONE,
            new EvaluatorScoreEvidence(
                SemanticContentField.TITLE,
                "Bad",
                3
            )
        );

        assertThatThrownBy(() -> groundingValidator.validate(
            outputValidator.validate(access(input), input, output)
        )).isInstanceOfSatisfying(
            PushEvidenceGroundingValidator.GroundingRejectedException.class,
            failure -> assertThat(failure.violation()).isEqualTo(
                PushEvidenceGroundingValidator.GroundingViolation
                    .QUOTE_OCCURRENCE_MISSING
            )
        );
    }

    @Test
    void preservesPerfectScoreEvidenceWhenTheContractDoesNotRequireIt() {
        ConfigurableEvaluatorTaskInput input = input(false);
        ConfigurableEvaluatorScoreOutput output = numericOutput(
            BigDecimal.ONE,
            new EvaluatorScoreEvidence(
                SemanticContentField.TITLE,
                "Bad",
                1
            )
        );

        var grounded = groundingValidator.validate(
            outputValidator.validate(access(input), input, output)
        );

        assertThat(grounded.output()).isSameAs(output);
        assertThat(grounded.perfectScoreEvidenceRemoved()).isFalse();
        assertThat(grounded.normalizationReceipt().removedEvidenceCount())
            .isZero();
    }

    @Test
    void repairsImpossibleOccurrenceWhenExactQuoteIsUnique() {
        ConfigurableEvaluatorTaskInput input = continuousInput(
            "Единственный фрагмент",
            "Описание без повторов"
        );
        ConfigurableEvaluatorScoreOutput output =
            new ConfigurableEvaluatorScoreOutput(
                OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                FAMILY,
                input.evaluatorVersion(),
                List.of(new ConfigurableEvaluatorScoreResult(
                    "evaluator:item-1",
                    HASH,
                    CODE,
                    new BigDecimal("0.5"),
                    "Отклонение подтверждено единственным фрагментом исходного текста.",
                    List.of(new EvaluatorScoreEvidence(
                        SemanticContentField.DESCRIPTION,
                        "Описание без повторов",
                        2
                    ))
                ))
            );

        var validated = outputValidator.validate(access(input), input, output);
        assertThat(((ConfigurableEvaluatorScoreOutput) validated.output())
            .results().getFirst().evidence().getFirst().occurrence())
            .isEqualTo(1);

        var grounded = groundingValidator.validate(validated);

        assertThat(((ConfigurableEvaluatorScoreOutput) grounded.output())
            .results().getFirst().evidence().getFirst().occurrence())
            .isEqualTo(1);
    }

    @Test
    void acceptsGroundedContinuousBenefitResultFromTheProvider() {
        ConfigurableEvaluatorTaskInput input = continuousInput(
            "Белковый набор",
            "Собрали индейку, творожки и десерты"
        );
        ConfigurableEvaluatorScoreOutput output = new ConfigurableEvaluatorScoreOutput(
            OutputConfiguration.NUMERIC_SCHEMA_VERSION,
            FAMILY,
            input.evaluatorVersion(),
            List.of(new ConfigurableEvaluatorScoreResult(
                "evaluator:item-1",
                HASH,
                CODE,
                new BigDecimal("0.67"),
                "В описании перечислены три продукта; оценка равна 0,67.",
                List.of(new EvaluatorScoreEvidence(
                    SemanticContentField.DESCRIPTION,
                    "индейку, творожки и десерты",
                    1
                ))
            ))
        );

        var grounded = groundingValidator.validate(
            outputValidator.validate(access(input), input, output)
        );

        assertThat(grounded.validated().output()).isSameAs(output);
    }

    @Test
    void rejectsNonRussianExplanationForProductionEvaluatorCodes() {
        EvaluatorRuleCode productionCode = EvaluatorRuleCode.of(
            "TOV_RUSSIAN_ORTHOGRAPHY",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = continuousInput(
            "Томаты к ужину",
            "Добавьте свежую зелень",
            productionCode
        );
        ConfigurableEvaluatorScoreOutput output =
            new ConfigurableEvaluatorScoreOutput(
                OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                FAMILY,
                input.evaluatorVersion(),
                List.of(new ConfigurableEvaluatorScoreResult(
                    "evaluator:item-1",
                    HASH,
                    productionCode,
                    BigDecimal.ONE,
                    "No orthography errors detected.",
                    List.of()
                ))
            );

        assertThatThrownBy(() -> outputValidator.validate(
            access(input), input, output
        )).isInstanceOfSatisfying(
            PushSemanticOutputValidator.ReferenceRejectedException.class,
            failure -> assertThat(failure.diagnosticCode()).isEqualTo(
                "CONFIGURABLE_EVALUATOR_REASON_NOT_RUSSIAN"
            )
        );
    }

    @Test
    void rejectsRussianExplanationShorterThanThePlatformContract() {
        EvaluatorRuleCode productionCode = EvaluatorRuleCode.of(
            "TOV_WORD_REPETITION",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = continuousInput(
            "Кофейный кофе",
            "Кофе для любителей кофе",
            productionCode
        );
        ConfigurableEvaluatorScoreOutput output =
            new ConfigurableEvaluatorScoreOutput(
                OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                FAMILY,
                input.evaluatorVersion(),
                List.of(new ConfigurableEvaluatorScoreResult(
                    "evaluator:item-1",
                    HASH,
                    productionCode,
                    BigDecimal.ONE,
                    "Повтор доминирует",
                    List.of()
                ))
            );

        assertThatThrownBy(() -> outputValidator.validate(
            access(input), input, output
        )).isInstanceOfSatisfying(
            PushSemanticOutputValidator.ReferenceRejectedException.class,
            failure -> assertThat(failure.diagnosticCode()).isEqualTo(
                "CONFIGURABLE_EVALUATOR_REASON_TOO_SHORT"
            )
        );
    }

    @Test
    void acceptsObservedProductScenarioFullScoreWithoutAnExactCatalogMatch() {
        EvaluatorRuleCode scenarioCode = EvaluatorRuleCode.of(
            "TOV_PRODUCT_SCENARIO_FIT",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = productScenarioInput(
            "Овощная смесь для жарки",
            "Эта овощная смесь подходит для жарки",
            scenarioCode
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            scenarioCode,
            BigDecimal.ONE,
            "Сценарий использования продукта описан в сообщении.",
            List.of()
        );

        assertThat(outputValidator.validate(
            access(input), input, output
        ).output()).isSameAs(output);
    }

    @Test
    void acceptsFullScoreWhenCatalogCannotDisproveAStrongScenarioCue() {
        EvaluatorRuleCode scenarioCode = EvaluatorRuleCode.of(
            "TOV_PRODUCT_SCENARIO_FIT",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = productScenarioInput(
            "Овощная смесь для жарки",
            "Эта овощная смесь подходит для жарки",
            scenarioCode
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            scenarioCode,
            BigDecimal.ONE,
            "Точной записи каталога нет, противоречие не доказано.",
            List.of()
        );

        assertThat(outputValidator.validate(
            access(input), input, output
        ).output()).isSameAs(output);
    }

    @Test
    void acceptsFullScoreForReadyToServeOrConsumeWithoutCatalogMatch() {
        EvaluatorRuleCode scenarioCode = EvaluatorRuleCode.of(
            "TOV_PRODUCT_SCENARIO_FIT",
            FAMILY
        );
        for (String description : List.of(
            "Блюдо готово к подаче",
            "Блюдо готово к употреблению"
        )) {
            ConfigurableEvaluatorTaskInput input = productScenarioInput(
                "Готовое блюдо",
                description,
                scenarioCode
            );
            ConfigurableEvaluatorScoreOutput output = scoreOutput(
                input,
                scenarioCode,
                BigDecimal.ONE,
                "Точной записи каталога нет, противоречие не доказано.",
                List.of()
            );

            assertThat(outputValidator.validate(
                access(input), input, output
            ).output()).as(description).isSameAs(output);
        }
    }

    @Test
    void rejectsHalfScoreCausedOnlyByMissingExactCatalogMatch() {
        EvaluatorRuleCode scenarioCode = EvaluatorRuleCode.of(
            "TOV_PRODUCT_SCENARIO_FIT",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = productScenarioInput(
            "Овощная смесь для жарки",
            "Эта овощная смесь подходит для жарки",
            scenarioCode
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            scenarioCode,
            new BigDecimal("0.5"),
            "Точная запись каталога для заявленного сценария отсутствует.",
            List.of(new EvaluatorScoreEvidence(
                SemanticContentField.DESCRIPTION,
                "Эта овощная смесь подходит для жарки",
                1
            ))
        );

        assertThatThrownBy(() -> outputValidator.validate(
            access(input), input, output
        )).isInstanceOfSatisfying(
            PushSemanticOutputValidator.ReferenceRejectedException.class,
            failure -> assertThat(failure.diagnosticCode()).isEqualTo(
                PushProductScenarioOutputInvariant.DIAGNOSTIC
            )
        );
    }

    @Test
    void acceptsFullScoreForCanonicalNoScenarioBranchWithoutCatalogMatch() {
        EvaluatorRuleCode scenarioCode = EvaluatorRuleCode.of(
            "TOV_PRODUCT_SCENARIO_FIT",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = productScenarioInput(
            "Заказ готов",
            "Заберите его в удобное время",
            scenarioCode
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            scenarioCode,
            BigDecimal.ONE,
            "Сценариев использования продукта в сообщении нет.",
            List.of()
        );

        assertThat(outputValidator.validate(
            access(input), input, output
        ).output()).isSameAs(output);
    }

    @Test
    void doesNotTreatDeliveryForASnackAsAProductScenarioCue() {
        EvaluatorRuleCode scenarioCode = EvaluatorRuleCode.of(
            "TOV_PRODUCT_SCENARIO_FIT",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = productScenarioInput(
            "Снеки уже в пути",
            "Доставим батончики от 15 минут. "
                + "Бесплатная доставка для перекуса ➡️",
            scenarioCode
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            scenarioCode,
            BigDecimal.ONE,
            "Сценариев использования продукта в сообщении нет.",
            List.of()
        );

        assertThat(outputValidator.validate(
            access(input), input, output
        ).output()).isSameAs(output);
    }

    @Test
    void acceptsProductForASnackWhenCatalogCannotDisproveIt() {
        EvaluatorRuleCode scenarioCode = EvaluatorRuleCode.of(
            "TOV_PRODUCT_SCENARIO_FIT",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = productScenarioInput(
            "Батончики для перекуса",
            "Возьмите с собой",
            scenarioCode
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            scenarioCode,
            BigDecimal.ONE,
            "Точной записи каталога нет, противоречие не доказано.",
            List.of()
        );

        assertThat(outputValidator.validate(
            access(input), input, output
        ).output()).isSameAs(output);
    }

    @Test
    void doesNotTreatASupermarketMentionAsTheSoupScenarioCue() {
        EvaluatorRuleCode scenarioCode = EvaluatorRuleCode.of(
            "TOV_PRODUCT_SCENARIO_FIT",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = productScenarioInput(
            "Скидка для супермаркета",
            "Заберите заказ в удобное время",
            scenarioCode
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            scenarioCode,
            BigDecimal.ONE,
            "Сценариев использования продукта в сообщении нет.",
            List.of()
        );

        assertThat(outputValidator.validate(
            access(input), input, output
        ).output()).isSameAs(output);
    }

    @Test
    void acceptsFullScoreWhenAnExactProductCatalogMatchExists() {
        EvaluatorRuleCode scenarioCode = EvaluatorRuleCode.of(
            "TOV_PRODUCT_SCENARIO_FIT",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = productScenarioInput(
            "Овощная смесь для жарки",
            "Эта овощная смесь подходит для жарки",
            scenarioCode,
            1
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            scenarioCode,
            BigDecimal.ONE,
            "Сценарий подтверждён точной записью каталога продуктов.",
            List.of()
        );

        assertThat(outputValidator.validate(
            access(input), input, output
        ).output()).isSameAs(output);
    }

    @Test
    void leavesAnUnrelatedEvaluatorUnaffectedByEmptyProductCatalog() {
        ConfigurableEvaluatorTaskInput input = productScenarioInput(
            "Овощная смесь для жарки",
            "Эта овощная смесь подходит для жарки",
            CODE
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            CODE,
            BigDecimal.ONE,
            "Сценарий использования продукта описан в сообщении.",
            List.of()
        );

        assertThat(outputValidator.validate(
            access(input), input, output
        ).output()).isSameAs(output);
    }

    @Test
    void projectsDisputedWordToFullScoreWhenPinnedTermIsAbsent() {
        EvaluatorRuleCode disputedCode = EvaluatorRuleCode.of(
            "TOV_DISPUTED_WORD",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = disputedWordInput(
            "Обычный продукт",
            "Описание продукта без словарного термина",
            disputedCode,
            "рамэн"
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            disputedCode,
            BigDecimal.ZERO,
            "Модель ошибочно нашла посторонний спорный термин в сообщении.",
            List.of(new EvaluatorScoreEvidence(
                SemanticContentField.DESCRIPTION,
                "продукта",
                1
            ))
        );

        var projected = (ConfigurableEvaluatorScoreOutput) outputValidator
            .validate(access(input), input, output).output();

        assertThat(projected).isNotSameAs(output);
        assertThat(projected.results().getFirst().score())
            .isEqualByComparingTo(BigDecimal.ONE);
        assertThat(projected.results().getFirst().evidence()).isEmpty();
        assertThat(projected.results().getFirst().reason())
            .isEqualTo("Спорные термины из опубликованного словаря "
                + "в сообщении не обнаружены.");
    }

    @Test
    void preservesDisputedWordDecisionWhenPinnedTermIsPresent() {
        EvaluatorRuleCode disputedCode = EvaluatorRuleCode.of(
            "TOV_DISPUTED_WORD",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = disputedWordInput(
            "Попробуйте рамэн",
            "Новинка уже доступна",
            disputedCode,
            "рамэн"
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            disputedCode,
            BigDecimal.ZERO,
            "Словарный термин использован без обязательного пояснения блюда.",
            List.of(new EvaluatorScoreEvidence(
                SemanticContentField.TITLE,
                "рамэн",
                1
            ))
        );

        assertThat(outputValidator.validate(
            access(input), input, output
        ).output()).isSameAs(output);
    }

    @Test
    void rejectsZeroScoreWithoutAnExactCatalogMatch() {
        EvaluatorRuleCode scenarioCode = EvaluatorRuleCode.of(
            "TOV_PRODUCT_SCENARIO_FIT",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = productScenarioInput(
            "Овощная смесь для жарки",
            "Эта овощная смесь подходит для жарки",
            scenarioCode
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            scenarioCode,
            BigDecimal.ZERO,
            "Заявленный сценарий не подтверждён точной записью каталога.",
            List.of(new EvaluatorScoreEvidence(
                SemanticContentField.DESCRIPTION,
                "Эта овощная смесь подходит для жарки",
                1
            ))
        );

        assertThatThrownBy(() -> outputValidator.validate(
            access(input), input, output
        )).isInstanceOfSatisfying(
            PushSemanticOutputValidator.ReferenceRejectedException.class,
            failure -> assertThat(failure.diagnosticCode()).isEqualTo(
                PushProductScenarioOutputInvariant.DIAGNOSTIC
            )
        );
    }

    @Test
    void rejectsPartialScoreWithoutAnExactCatalogMatch() {
        EvaluatorRuleCode scenarioCode = EvaluatorRuleCode.of(
            "TOV_PRODUCT_SCENARIO_FIT",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = productScenarioInput(
            "Овощная смесь для жарки",
            "Эта овощная смесь подходит для жарки",
            scenarioCode
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            scenarioCode,
            new BigDecimal("0.75"),
            "Точная запись каталога частично описывает заявленный сценарий.",
            List.of(new EvaluatorScoreEvidence(
                SemanticContentField.DESCRIPTION,
                "Эта овощная смесь подходит для жарки",
                1
            ))
        );

        assertThatThrownBy(() -> outputValidator.validate(
            access(input), input, output
        )).isInstanceOfSatisfying(
            PushSemanticOutputValidator.ReferenceRejectedException.class,
            failure -> assertThat(failure.diagnosticCode()).isEqualTo(
                PushProductScenarioOutputInvariant.DIAGNOSTIC
            )
        );
    }

    @Test
    void rejectsFirstV27PersonalizationContradiction() {
        EvaluatorRuleCode personalizationCode = EvaluatorRuleCode.of(
            "TOV_PERSONALIZATION_CONFIDENCE",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = continuousInput(
            "Единый аккаунт 🗺️",
            "Работает в Москве и Петербурге. Предпочтения сохранятся",
            personalizationCode
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            personalizationCode,
            BigDecimal.ZERO,
            "Формулировка подтверждается наблюдаемым сигналом "
                + "пользователя о работе в двух городах.",
            List.of(new EvaluatorScoreEvidence(
                SemanticContentField.DESCRIPTION,
                "Работает в Москве и Петербурге.",
                1
            ))
        );

        assertThatThrownBy(() -> outputValidator.validate(
            access(input), input, output
        )).isInstanceOfSatisfying(
            PushSemanticOutputValidator.ReferenceRejectedException.class,
            failure -> assertThat(failure.diagnosticCode()).isEqualTo(
                "CONFIGURABLE_EVALUATOR_PERSONALIZATION_REASON_SCORE_MISMATCH"
            )
        );
    }

    @Test
    void rejectsSecondV27PersonalizationContradiction() {
        EvaluatorRuleCode personalizationCode = EvaluatorRuleCode.of(
            "TOV_PERSONALIZATION_CONFIDENCE",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = continuousInput(
            "Ваш полезный выбор 🥗",
            "Быстрый повтор заказа в приложении",
            personalizationCode
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            personalizationCode,
            BigDecimal.ZERO,
            "Формулировка подтверждается наблюдаемым сигналом "
                + "пользователя, выраженным в персональном утверждении о выборе.",
            List.of(new EvaluatorScoreEvidence(
                SemanticContentField.TITLE,
                "Ваш полезный выбор",
                1
            ))
        );

        assertThatThrownBy(() -> outputValidator.validate(
            access(input), input, output
        )).isInstanceOfSatisfying(
            PushSemanticOutputValidator.ReferenceRejectedException.class,
            failure -> assertThat(failure.diagnosticCode()).isEqualTo(
                "CONFIGURABLE_EVALUATOR_PERSONALIZATION_REASON_SCORE_MISMATCH"
            )
        );
    }

    @Test
    void acceptsLowPersonalizationScoreForExplicitNonConfirmation() {
        EvaluatorRuleCode personalizationCode = EvaluatorRuleCode.of(
            "TOV_PERSONALIZATION_CONFIDENCE",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = continuousInput(
            "Ваш любимый чай",
            "Повторите заказ в приложении",
            personalizationCode
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            personalizationCode,
            BigDecimal.ZERO,
            "Формулировка не подтверждается наблюдаемым слабым сигналом "
                + "пользователя.",
            List.of(new EvaluatorScoreEvidence(
                SemanticContentField.TITLE,
                "Ваш любимый чай",
                1
            ))
        );

        assertThat(outputValidator.validate(
            access(input), input, output
        ).output()).isSameAs(output);
    }

    @Test
    void rejectsSingleObservationReasonWhenInsightContainsRepeatedSignals() {
        EvaluatorRuleCode personalizationCode = EvaluatorRuleCode.of(
            "TOV_PERSONALIZATION_CONFIDENCE",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = continuousInsightInput(
            "Только вам 🍦",
            "Порционное мороженое — чтобы не делиться ни с кем",
            "Любит заказывать порционное мороженое",
            "Порционное мороженое встречается в 7 из 18 заказов.",
            personalizationCode
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            personalizationCode,
            BigDecimal.ZERO,
            "Личное утверждение основано лишь на одном наблюдении пользователя.",
            List.of(new EvaluatorScoreEvidence(
                SemanticContentField.DESCRIPTION,
                "чтобы не делиться ни с кем",
                1
            ))
        );

        assertThatThrownBy(() -> outputValidator.validate(
            access(input), input, output
        )).isInstanceOfSatisfying(
            PushSemanticOutputValidator.ReferenceRejectedException.class,
            failure -> assertThat(failure.diagnosticCode()).isEqualTo(
                "PERSONALIZATION_SIGNAL_COUNT_MISMATCH"
            )
        );
    }

    @Test
    void rejectsSingleObservationReasonAtAnyScoreForExplicitSignalCount() {
        EvaluatorRuleCode personalizationCode = EvaluatorRuleCode.of(
            "TOV_PERSONALIZATION_CONFIDENCE",
            FAMILY
        );
        for (var fixture : List.of(
            new PersonalizationFixture(
                "2 просмотра товара подтверждены.",
                BigDecimal.ZERO
            ),
            new PersonalizationFixture(
                "Сигнал встречается в 7 из 18 заказов.",
                BigDecimal.ONE
            )
        )) {
            ConfigurableEvaluatorTaskInput input = continuousInsightInput(
                "Только вам",
                "Повторите подходящий заказ",
                "Выбирает этот товар",
                fixture.insightDescription(),
                personalizationCode
            );
            ConfigurableEvaluatorScoreOutput output = scoreOutput(
                input,
                personalizationCode,
                fixture.score(),
                "Личное утверждение основано лишь на одном наблюдении пользователя.",
                fixture.score().compareTo(BigDecimal.ONE) == 0
                    ? List.of()
                    : List.of(new EvaluatorScoreEvidence(
                        SemanticContentField.DESCRIPTION,
                        "Повторите подходящий заказ",
                        1
                    ))
            );

            assertThatThrownBy(() -> outputValidator.validate(
                access(input), input, output
            )).as(fixture.insightDescription()).isInstanceOfSatisfying(
                PushSemanticOutputValidator.ReferenceRejectedException.class,
                failure -> assertThat(failure.diagnosticCode()).isEqualTo(
                    "PERSONALIZATION_SIGNAL_COUNT_MISMATCH"
                )
            );
        }
    }

    @Test
    void doesNotInferMultipleSignalsFromUnrelatedPluralOrOneObservation() {
        EvaluatorRuleCode personalizationCode = EvaluatorRuleCode.of(
            "TOV_PERSONALIZATION_CONFIDENCE",
            FAMILY
        );
        for (String insightDescription : List.of(
            "В одном заказе пользователь выбрал несколько вкусов.",
            "Ровно одно наблюдение связано с одним заказом."
        )) {
            ConfigurableEvaluatorTaskInput input = continuousInsightInput(
                "Только вам",
                "Повторите подходящий заказ",
                "Выбирает этот товар",
                insightDescription,
                personalizationCode
            );
            ConfigurableEvaluatorScoreOutput output = scoreOutput(
                input,
                personalizationCode,
                BigDecimal.ZERO,
                "Личное утверждение основано лишь на одном наблюдении пользователя.",
                List.of(new EvaluatorScoreEvidence(
                    SemanticContentField.DESCRIPTION,
                    "Повторите подходящий заказ",
                    1
                ))
            );

            assertThat(outputValidator.validate(
                access(input), input, output
            ).output()).as(insightDescription).isSameAs(output);
        }
    }

    @Test
    void acceptsTruthfulLowConfidenceReasonForRepeatedSignals() {
        EvaluatorRuleCode personalizationCode = EvaluatorRuleCode.of(
            "TOV_PERSONALIZATION_CONFIDENCE",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = continuousInsightInput(
            "Только вам",
            "Повторите подходящий заказ",
            "Выбирает этот товар",
            "Товар встречается в 3 заказах за месяц.",
            personalizationCode
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            personalizationCode,
            BigDecimal.ZERO,
            "Сигналов несколько, но их сила недостаточна для уверенного утверждения.",
            List.of(new EvaluatorScoreEvidence(
                SemanticContentField.DESCRIPTION,
                "Повторите подходящий заказ",
                1
            ))
        );

        assertThat(outputValidator.validate(
            access(input), input, output
        ).output()).isSameAs(output);
    }

    @Test
    void rejectsFullPersonalizationScoreForExplicitNonConfirmation() {
        EvaluatorRuleCode personalizationCode = EvaluatorRuleCode.of(
            "TOV_PERSONALIZATION_CONFIDENCE",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = continuousInput(
            "Ваш любимый чай",
            "Повторите заказ в приложении",
            personalizationCode
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            personalizationCode,
            BigDecimal.ONE,
            "Личное утверждение не подтверждено наблюдаемым слабым сигналом.",
            List.of()
        );

        assertThatThrownBy(() -> outputValidator.validate(
            access(input), input, output
        )).isInstanceOfSatisfying(
            PushSemanticOutputValidator.ReferenceRejectedException.class,
            failure -> assertThat(failure.diagnosticCode()).isEqualTo(
                "CONFIGURABLE_EVALUATOR_PERSONALIZATION_REASON_SCORE_MISMATCH"
            )
        );
    }

    @Test
    void acceptsFullPersonalizationScoreForConfirmedSignal() {
        EvaluatorRuleCode personalizationCode = EvaluatorRuleCode.of(
            "TOV_PERSONALIZATION_CONFIDENCE",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = continuousInput(
            "Ваш полезный выбор",
            "Повторите заказ в приложении",
            personalizationCode
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            personalizationCode,
            BigDecimal.ONE,
            "Формулировка подтверждается сильным наблюдаемым сигналом пользователя.",
            List.of()
        );

        assertThat(outputValidator.validate(
            access(input), input, output
        ).output()).isSameAs(output);
    }

    @Test
    void rejectsLowPersonalizationScoreWhenReasonSaysThereIsNoClaim() {
        EvaluatorRuleCode personalizationCode = EvaluatorRuleCode.of(
            "TOV_PERSONALIZATION_CONFIDENCE",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = continuousInput(
            "Чай со скидкой",
            "Закажите товар в приложении",
            personalizationCode
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            personalizationCode,
            BigDecimal.ZERO,
            "Личного утверждения в тексте нет, сообщается только о скидке.",
            List.of(new EvaluatorScoreEvidence(
                SemanticContentField.TITLE,
                "Чай со скидкой",
                1
            ))
        );

        assertThatThrownBy(() -> outputValidator.validate(
            access(input), input, output
        )).isInstanceOfSatisfying(
            PushSemanticOutputValidator.ReferenceRejectedException.class,
            failure -> assertThat(failure.diagnosticCode()).isEqualTo(
                "CONFIGURABLE_EVALUATOR_PERSONALIZATION_REASON_SCORE_MISMATCH"
            )
        );
    }

    @Test
    void leavesOtherEvaluatorReasonsOutsidePersonalizationRuleScope() {
        EvaluatorRuleCode userBenefitCode = EvaluatorRuleCode.of(
            "TOV_USER_BENEFIT",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = continuousInput(
            "Ваш полезный выбор",
            "Повторите заказ в приложении",
            userBenefitCode
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            userBenefitCode,
            BigDecimal.ZERO,
            "Формулировка подтверждается наблюдаемым сигналом пользователя.",
            List.of(new EvaluatorScoreEvidence(
                SemanticContentField.TITLE,
                "Ваш полезный выбор",
                1
            ))
        );

        assertThat(outputValidator.validate(
            access(input), input, output
        ).output()).isSameAs(output);
    }

    @Test
    void acceptsGroundedUserBenefitResponseObservedInRecentAudit() {
        ConfigurableEvaluatorTaskInput input = continuousInput(
            "Своими руками",
            "Собрали муку для домашней выпечки"
        );
        ConfigurableEvaluatorScoreOutput output =
            new ConfigurableEvaluatorScoreOutput(
                OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                FAMILY,
                input.evaluatorVersion(),
                List.of(new ConfigurableEvaluatorScoreResult(
                    "evaluator:item-1",
                    HASH,
                    CODE,
                    new BigDecimal("0.75"),
                    "Товарная категория имеет коэффициент 0,5; "
                        + "сценарий имеет коэффициент 0,75; "
                        + "итоговая оценка равна 0,75.",
                    List.of(
                        new EvaluatorScoreEvidence(
                            SemanticContentField.DESCRIPTION,
                            "муку",
                            1
                        ),
                        new EvaluatorScoreEvidence(
                            SemanticContentField.DESCRIPTION,
                            "для домашней выпечки",
                            1
                        )
                    )
                ))
            );

        var grounded = groundingValidator.validate(
            outputValidator.validate(access(input), input, output)
        );

        assertThat(grounded.validated().output()).isSameAs(output);
    }

    @Test
    void acceptsGroundedUserBenefitDeliveryResponseObservedInSequentialAudit() {
        EvaluatorRuleCode userBenefitCode = EvaluatorRuleCode.of(
            "TOV_USER_BENEFIT",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = continuousInput(
            "Завтрак от Самоката",
            "Пока Вы просыпаетесь, заказ уже в пути. "
                + "Доставка от 15 минут ➡️",
            userBenefitCode
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            userBenefitCode,
            new BigDecimal("0.75"),
            "Заголовок содержит товар «Завтрак» (0,5); описание содержит "
                + "маркер доставки «Доставка от 15 минут» (0,75); "
                + "максимум 0,75.",
            List.of(
                new EvaluatorScoreEvidence(
                    SemanticContentField.TITLE,
                    "Завтрак",
                    1
                ),
                new EvaluatorScoreEvidence(
                    SemanticContentField.DESCRIPTION,
                    "Доставка от 15 минут",
                    1
                )
            )
        );

        var grounded = groundingValidator.validate(
            outputValidator.validate(access(input), input, output)
        );

        assertThat(grounded.validated().output()).isSameAs(output);
    }

    @Test
    void acceptsGroundedUserBenefitProductAndDeliveryResponseObservedInSequentialAudit() {
        EvaluatorRuleCode userBenefitCode = EvaluatorRuleCode.of(
            "TOV_USER_BENEFIT",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = continuousInput(
            "Творожок без хлопот",
            "Агуша для малыша и продукты для вас с доставкой от 15 минут 🏠",
            userBenefitCode
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            userBenefitCode,
            new BigDecimal("0.75"),
            "Заголовок содержит товар «Творожок» (0,5); описание упоминает "
                + "товар «Агуша» (0,5) и маркер доставки «с доставкой от "
                + "15 минут» (0,75). Максимальный коэффициент 0,75; "
                + "итоговая оценка 0,75.",
            List.of(
                new EvaluatorScoreEvidence(
                    SemanticContentField.TITLE,
                    "Творожок без хлопот",
                    1
                ),
                new EvaluatorScoreEvidence(
                    SemanticContentField.DESCRIPTION,
                    "Агуша для малыша",
                    1
                ),
                new EvaluatorScoreEvidence(
                    SemanticContentField.DESCRIPTION,
                    "с доставкой от 15 минут",
                    1
                )
            )
        );

        var grounded = groundingValidator.validate(
            outputValidator.validate(access(input), input, output)
        );

        assertThat(grounded.validated().output()).isSameAs(output);
    }

    @Test
    void acceptsCanonicalNoDeceptionPassObservedInSequentialAudit() {
        EvaluatorRuleCode noDeceptionCode = EvaluatorRuleCode.of(
            "TOV_NO_DECEPTION",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = continuousInput(
            "Ваш уровень комфорта",
            "Премиальные бренды с доставкой от 15 минут",
            noDeceptionCode
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            noDeceptionCode,
            BigDecimal.ONE,
            "После исключения соседних критериев обманное утверждение "
                + "не обнаружено; итоговая оценка равна 1.",
            List.of()
        );

        var grounded = groundingValidator.validate(
            outputValidator.validate(access(input), input, output)
        );

        assertThat(grounded.validated().output()).isSameAs(output);
    }

    @Test
    void acceptsGroundedPartCoherenceResponseObservedAfterPromptFix() {
        EvaluatorRuleCode coherenceCode = EvaluatorRuleCode.of(
            "TOV_PART_COHERENCE",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = continuousInput(
            "Привычка — это сила 🍫",
            "Ritter Sport уже в каталоге. Привезём от 15 минут",
            coherenceCode
        );
        ConfigurableEvaluatorScoreOutput output =
            new ConfigurableEvaluatorScoreOutput(
                OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                FAMILY,
                input.evaluatorVersion(),
                List.of(new ConfigurableEvaluatorScoreResult(
                    "evaluator:item-1",
                    HASH,
                    coherenceCode,
                    new BigDecimal("0.3333"),
                    "M=0, N=1, R=0. В описании отсутствует смысловая "
                        + "связь с заголовком, но прямого противоречия нет.",
                    List.of(new EvaluatorScoreEvidence(
                        SemanticContentField.DESCRIPTION,
                        "Ritter Sport уже в каталоге.",
                        1
                    ))
                ))
            );

        var grounded = groundingValidator.validate(
            outputValidator.validate(access(input), input, output)
        );

        assertThat(grounded.validated().output()).isSameAs(output);
    }

    @Test
    void acceptsGroundedGovernmentCorrectionObservedInV63Control() {
        EvaluatorRuleCode governmentCode = EvaluatorRuleCode.of(
            "TOV_RUSSIAN_GOVERNMENT",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = continuousInput(
            "Оплата заказа",
            "Оплатите за заказ в приложении.",
            governmentCode
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            governmentCode,
            new BigDecimal("0.6"),
            "Глагол «оплатите» требует прямого дополнения, а не предлога "
                + "«за»; необходимо «оплатите заказ».",
            List.of(new EvaluatorScoreEvidence(
                SemanticContentField.DESCRIPTION,
                "Оплатите за заказ",
                1
            ))
        );

        try {
            assertThat(outputValidator.validate(
                access(input), input, output
            ).output()).isSameAs(output);
        } catch (PushSemanticOutputValidator.ReferenceRejectedException failure) {
            throw new AssertionError(
                "Unexpected semantic diagnostic: " + failure.diagnosticCode(),
                failure
            );
        }
    }

    @Test
    void rejectsPartCoherenceScoreThatDiffersFromNamedCoefficientAverage() {
        EvaluatorRuleCode coherenceCode = EvaluatorRuleCode.of(
            "TOV_PART_COHERENCE",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = continuousInput(
            "Пельмени на ужин ❄️",
            "Привезём к вечеру — варить семь минут",
            coherenceCode
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            coherenceCode,
            BigDecimal.ZERO,
            "M=0, N=1, R=0. Между заголовком и описанием якобы нет связи.",
            List.of(new EvaluatorScoreEvidence(
                SemanticContentField.DESCRIPTION,
                "варить семь минут",
                1
            ))
        );

        assertThatThrownBy(() -> outputValidator.validate(
            access(input), input, output
        )).isInstanceOfSatisfying(
            PushSemanticOutputValidator.ReferenceRejectedException.class,
            failure -> assertThat(failure.diagnosticCode()).isEqualTo(
                "CONFIGURABLE_EVALUATOR_REASON_SCORE_MISMATCH"
            )
        );
    }

    @Test
    void acceptsCanonicalPartCoherenceCoefficientAverages() {
        EvaluatorRuleCode coherenceCode = EvaluatorRuleCode.of(
            "TOV_PART_COHERENCE",
            FAMILY
        );
        for (var fixture : List.of(
            new FormulaFixture("M=0, N=1, R=0", new BigDecimal("0.3333")),
            new FormulaFixture("M=1, N=1, R=0", new BigDecimal("0.6667")),
            new FormulaFixture("M=1, N=1, R=1", BigDecimal.ONE),
            new FormulaFixture("М=1, Н=1, Р=1", BigDecimal.ONE)
        )) {
            ConfigurableEvaluatorTaskInput input = continuousInput(
                "Пельмени на ужин",
                "Привезём к вечеру — варить семь минут",
                coherenceCode
            );
            ConfigurableEvaluatorScoreOutput output = scoreOutput(
                input,
                coherenceCode,
                fixture.score(),
                fixture.formula()
                    + ". Коэффициенты описывают наблюдаемую связь частей сообщения.",
                fixture.score().compareTo(BigDecimal.ONE) == 0
                    ? List.of()
                    : List.of(new EvaluatorScoreEvidence(
                        SemanticContentField.DESCRIPTION,
                        "варить семь минут",
                        1
                    ))
            );

            assertThat(outputValidator.validate(
                access(input), input, output
            ).output()).as(fixture.formula()).isSameAs(output);
        }
    }

    @Test
    void rejectsAmbiguousOutOfRangeOrOverprecisePartCoefficients() {
        EvaluatorRuleCode coherenceCode = EvaluatorRuleCode.of(
            "TOV_PART_COHERENCE",
            FAMILY
        );
        for (var fixture : List.of(
            new InvalidFormulaFixture(
                "M=0, M=1, N=1, R=0",
                PushPartCoherenceOutputInvariant.COEFFICIENTS_AMBIGUOUS
            ),
            new InvalidFormulaFixture(
                "M=1.1, N=1, R=0",
                PushPartCoherenceOutputInvariant.COEFFICIENT_OUT_OF_RANGE
            ),
            new InvalidFormulaFixture(
                "M=0.33333, N=1, R=0",
                PushPartCoherenceOutputInvariant
                    .COEFFICIENT_PRECISION_INVALID
            )
        )) {
            ConfigurableEvaluatorTaskInput input = continuousInput(
                "Пельмени на ужин",
                "Привезём к вечеру — варить семь минут",
                coherenceCode
            );
            ConfigurableEvaluatorScoreOutput output = scoreOutput(
                input,
                coherenceCode,
                BigDecimal.ZERO,
                fixture.formula()
                    + ". Коэффициенты описывают наблюдаемую связь частей сообщения.",
                List.of(new EvaluatorScoreEvidence(
                    SemanticContentField.DESCRIPTION,
                    "варить семь минут",
                    1
                ))
            );

            assertThatThrownBy(() -> outputValidator.validate(
                access(input), input, output
            )).as(fixture.formula()).isInstanceOfSatisfying(
                PushSemanticOutputValidator.ReferenceRejectedException.class,
                failure -> assertThat(failure.diagnosticCode()).isEqualTo(
                    fixture.diagnostic()
                )
            );
        }
    }

    @Test
    void rejectsIncompletePartCoherenceCoefficients() {
        EvaluatorRuleCode code = EvaluatorRuleCode.of(
            "TOV_PART_COHERENCE",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = continuousInput(
            "Пельмени на ужин",
            "Привезём к вечеру — варить семь минут",
            code
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            code,
            BigDecimal.ZERO,
            "M=0 и N=1 описывают только две наблюдаемые части сообщения.",
            List.of(new EvaluatorScoreEvidence(
                SemanticContentField.DESCRIPTION,
                "варить семь минут",
                1
            ))
        );

        assertThatThrownBy(() -> outputValidator.validate(
            access(input), input, output
        )).isInstanceOfSatisfying(
            PushSemanticOutputValidator.ReferenceRejectedException.class,
            failure -> assertThat(failure.diagnosticCode()).isEqualTo(
                PushPartCoherenceOutputInvariant.COEFFICIENTS_MISSING
            )
        );
    }

    @Test
    void leavesOtherRulesOutsidePartCoherenceCoefficientInvariant() {
        EvaluatorRuleCode code = EvaluatorRuleCode.of(
            "TOV_USER_BENEFIT",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = continuousInput(
            "Пельмени на ужин",
            "Привезём к вечеру — варить семь минут",
            code
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            code,
            BigDecimal.ZERO,
            "M=0 и N=1 описывают только две наблюдаемые части сообщения.",
            List.of(new EvaluatorScoreEvidence(
                SemanticContentField.DESCRIPTION,
                "варить семь минут",
                1
            ))
        );

        assertThat(outputValidator.validate(
            access(input), input, output
        ).output()).isSameAs(output);
    }

    @Test
    void rejectsSpecificityClosedTableContradictionsFromAuditedRows() {
        EvaluatorRuleCode specificityCode = EvaluatorRuleCode.of(
            "TOV_MESSAGE_SPECIFICITY",
            FAMILY
        );
        for (SpecificityFixture fixture : specificityFixtures()) {
            ConfigurableEvaluatorTaskInput input = continuousInput(
                fixture.title(),
                fixture.description(),
                specificityCode
            );
            ConfigurableEvaluatorScoreOutput output = scoreOutput(
                input,
                specificityCode,
                new BigDecimal("0.68"),
                "Названы только предмет и категория, а все признаки отсутствуют.",
                List.of(new EvaluatorScoreEvidence(
                    SemanticContentField.TITLE,
                    fixture.title(),
                    1
                ))
            );

            assertThatThrownBy(() -> outputValidator.validate(
                access(input), input, output
            )).as("row %s", fixture.row()).isInstanceOfSatisfying(
                PushSemanticOutputValidator.ReferenceRejectedException.class,
                failure -> assertThat(failure.diagnosticCode()).isEqualTo(
                    PushMessageSpecificityDecisionTableInvariant.DIAGNOSTIC
                )
            );
        }
    }

    @Test
    void acceptsSpecificityTableFloorAndDoesNotTreatForYouAsScenario() {
        EvaluatorRuleCode specificityCode = EvaluatorRuleCode.of(
            "TOV_MESSAGE_SPECIFICITY",
            FAMILY
        );
        for (var fixture : List.of(
            new SpecificityScoreFixture(
                "Овощи для ужина",
                "Подборка может относиться к разным вариантам блюда",
                new BigDecimal("0.75")
            ),
            new SpecificityScoreFixture(
                "Подборка для вас",
                "Всё интересное собрано в одном месте",
                new BigDecimal("0.5")
            )
        )) {
            ConfigurableEvaluatorTaskInput input = continuousInput(
                fixture.title(),
                fixture.description(),
                specificityCode
            );
            ConfigurableEvaluatorScoreOutput output = scoreOutput(
                input,
                specificityCode,
                fixture.score(),
                "Сообщение содержит ограниченную конкретику и заметную неоднозначность предмета.",
                List.of(new EvaluatorScoreEvidence(
                    SemanticContentField.TITLE,
                    fixture.title(),
                    1
                ))
            );

            assertThat(outputValidator.validate(
                access(input), input, output
            ).output()).as(fixture.title()).isSameAs(output);
        }
    }

    @Test
    void acceptsSpecificityReasonThatAcknowledgesProductAndScenarioButLacksAction() {
        EvaluatorRuleCode specificityCode = EvaluatorRuleCode.of(
            "TOV_MESSAGE_SPECIFICITY",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = continuousInput(
            "Сладкое к чаю",
            "Готовые торты и пирожные к чаю 🍰",
            specificityCode
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            specificityCode,
            new BigDecimal("0.68"),
            "В сообщении указаны конкретные товары – готовые торты и "
                + "пирожные, но отсутствует действие, выбор, состояние заказа "
                + "или персональный сигнал, поэтому оценка находится в "
                + "диапазоне слабого конкретного предложения.",
            List.of(new EvaluatorScoreEvidence(
                SemanticContentField.DESCRIPTION,
                "Готовые торты и пирожные к чаю 🍰",
                1
            ))
        );

        assertThat(outputValidator.validate(
            access(input), input, output
        ).output()).isSameAs(output);
    }

    @Test
    void keepsSpecificityGuardNarrowToClearThemeCueAndContradictoryReason() {
        EvaluatorRuleCode specificityCode = EvaluatorRuleCode.of(
            "TOV_MESSAGE_SPECIFICITY",
            FAMILY
        );
        for (SpecificityReasonFixture fixture : List.of(
            new SpecificityReasonFixture(
                "Напоминание",
                "Не забудьте заглянуть уже в приложение",
                "Все признаки отсутствуют: предмет или категория не названы."
            ),
            new SpecificityReasonFixture(
                "Фрукты",
                "Яблоки, груши и бананы",
                "Названы только предмет и категория, а все признаки отсутствуют."
            ),
            new SpecificityReasonFixture(
                "Фрукты к выходным",
                "Яблоки и груши для семейного меню",
                "Сценарий выходных назван, но состав предложения остаётся широким."
            )
        )) {
            ConfigurableEvaluatorTaskInput input = continuousInput(
                fixture.title(),
                fixture.description(),
                specificityCode
            );
            ConfigurableEvaluatorScoreOutput output = scoreOutput(
                input,
                specificityCode,
                new BigDecimal("0.68"),
                fixture.reason(),
                List.of(new EvaluatorScoreEvidence(
                    SemanticContentField.TITLE,
                    fixture.title(),
                    1
                ))
            );

            assertThat(outputValidator.validate(
                access(input),
                input,
                output
            ).output()).as(fixture.toString()).isSameAs(output);
        }
    }

    @Test
    void leavesSpecificityCuesOutsideOtherEvaluatorRules() {
        EvaluatorRuleCode benefitCode = EvaluatorRuleCode.of(
            "TOV_USER_BENEFIT",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = continuousInput(
            "Хрустящие овощи",
            "Для повседневного меню",
            benefitCode
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            benefitCode,
            BigDecimal.ZERO,
            "Сообщение не называет прямой полезный результат для пользователя.",
            List.of(new EvaluatorScoreEvidence(
                SemanticContentField.TITLE,
                "Хрустящие овощи",
                1
            ))
        );

        assertThat(outputValidator.validate(
            access(input), input, output
        ).output()).isSameAs(output);
    }

    @Test
    void acceptsGroundedPartIndependenceAverageObservedInSeptemberAudit() {
        EvaluatorRuleCode independenceCode = EvaluatorRuleCode.of(
            "TOV_PART_INDEPENDENCE",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = continuousInput(
            "Может, вот это?",
            "Посмотрите ассортимент и выберите подходящее",
            independenceCode
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            independenceCode,
            new BigDecimal("0.75"),
            "«Может, вот это?» содержит неопределённый указатель «это», "
                + "что делает смысл неполным без контекста, поэтому оценка "
                + "0.5. «Посмотрите ассортимент и выберите подходящее» "
                + "полностью самодостаточное и понятное, оценка 1. "
                + "Итоговое среднее 0.75.",
            List.of(
                new EvaluatorScoreEvidence(
                    SemanticContentField.TITLE,
                    "Может, вот это?",
                    1
                ),
                new EvaluatorScoreEvidence(
                    SemanticContentField.DESCRIPTION,
                    "Посмотрите ассортимент и выберите подходящее",
                    1
                )
            )
        );

        var grounded = groundingValidator.validate(
            outputValidator.validate(access(input), input, output)
        );

        assertThat(grounded.validated().output()).isSameAs(output);
    }

    @Test
    void rejectsPartIndependenceScoreThatDiffersFromItsFinalAverage() {
        EvaluatorRuleCode independenceCode = EvaluatorRuleCode.of(
            "TOV_PART_INDEPENDENCE",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = continuousInput(
            "Может, вот это?",
            "Посмотрите ассортимент и выберите подходящее",
            independenceCode
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
            input,
            independenceCode,
            new BigDecimal("0.8"),
            "Заголовок оценён на 0.5, описание оценено на 1. "
                + "Итоговая оценка — среднее 0.75.",
            List.of(new EvaluatorScoreEvidence(
                SemanticContentField.TITLE,
                "Может, вот это?",
                1
            ))
        );

        assertThatThrownBy(() -> outputValidator.validate(
            access(input),
            input,
            output
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("exact task/reference");
    }

    @Test
    void acceptsFormatFitResponseObservedAfterPromptFix() {
        EvaluatorRuleCode formatFitCode = EvaluatorRuleCode.of(
            "TOV_FORMAT_FIT",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = continuousInput(
            "Оплата в один клик",
            "Платите привязанной картой Сбера. Доставка от 15 минут ➡️",
            formatFitCode
        );
        ConfigurableEvaluatorScoreOutput output =
            new ConfigurableEvaluatorScoreOutput(
                OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                FAMILY,
                input.evaluatorVersion(),
                List.of(new ConfigurableEvaluatorScoreResult(
                    "evaluator:item-1",
                    HASH,
                    formatFitCode,
                    BigDecimal.ONE,
                    "T=1, C=1, S=1, P=1. Заголовок и описание "
                        + "соответствуют формату; итоговая оценка равна 1.",
                    List.of()
                ))
            );

        var grounded = groundingValidator.validate(
            outputValidator.validate(access(input), input, output)
        );

        assertThat(grounded.validated().output()).isSameAs(output);
    }

    @Test
    void repairsAndGroundsWrongEvidenceFieldObservedInFirstPersonAudit() {
        EvaluatorRuleCode firstPersonCode = EvaluatorRuleCode.of(
            "TOV_FIRST_PERSON_VOICE",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = continuousInput(
            "Завтрак от Самоката",
            "Пока Вы просыпаетесь, заказ уже в пути. "
                + "Доставка от 15 минут ➡️",
            firstPersonCode
        );
        ConfigurableEvaluatorScoreOutput output =
            new ConfigurableEvaluatorScoreOutput(
                OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                FAMILY,
                input.evaluatorVersion(),
                List.of(new ConfigurableEvaluatorScoreResult(
                    "evaluator:item-1",
                    HASH,
                    firstPersonCode,
                    BigDecimal.ZERO,
                    "В тексте отсутствует первое лицо бренда, а упоминание "
                        + "«от Самоката» обозначает бренд в третьем лице.",
                    List.of(new EvaluatorScoreEvidence(
                        SemanticContentField.DESCRIPTION,
                        "от Самоката",
                        1
                    ))
                ))
            );

        var grounded = groundingValidator.validate(
            outputValidator.validate(access(input), input, output)
        );

        assertThat(grounded.validated().output())
            .isInstanceOfSatisfying(
                ConfigurableEvaluatorScoreOutput.class,
                canonical -> assertThat(
                    canonical.results().getFirst().evidence()
                ).containsExactly(new EvaluatorScoreEvidence(
                    SemanticContentField.TITLE,
                    "от Самоката",
                    1
                ))
            );
    }

    @Test
    void repairsAndGroundsAddedTerminalMarkObservedInFriendlyToneAudit() {
        EvaluatorRuleCode friendlyToneCode = EvaluatorRuleCode.of(
            "TOV_FRIENDLY_TONE",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = continuousInput(
            "Тяжёлый груз — не для вас",
            "Закажите газированную воду Святой Источник — "
                + "привезём к дому 🚚",
            friendlyToneCode
        );
        ConfigurableEvaluatorScoreOutput output =
            new ConfigurableEvaluatorScoreOutput(
                OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                FAMILY,
                input.evaluatorVersion(),
                List.of(new ConfigurableEvaluatorScoreResult(
                    "evaluator:item-1",
                    HASH,
                    friendlyToneCode,
                    new BigDecimal("0.5"),
                    "Заголовок может восприниматься как недружелюбный для пользователя.",
                    List.of(new EvaluatorScoreEvidence(
                        SemanticContentField.TITLE,
                        "Тяжёлый груз — не для вас.",
                        1
                    ))
                ))
            );

        var grounded = groundingValidator.validate(
            outputValidator.validate(access(input), input, output)
        );

        assertThat(grounded.validated().output())
            .isInstanceOfSatisfying(
                ConfigurableEvaluatorScoreOutput.class,
                canonical -> assertThat(
                    canonical.results().getFirst().evidence()
                ).containsExactly(new EvaluatorScoreEvidence(
                    SemanticContentField.TITLE,
                    "Тяжёлый груз — не для вас",
                    1
                ))
            );
    }

    @Test
    void restoresAndGroundsLongFullFieldWithOneFinalInflectionDrift() {
        ConfigurableEvaluatorTaskInput input = continuousInput(
            "Всё для этих дней",
            "Привезём прокладки и косметику для вас"
        );
        ConfigurableEvaluatorScoreOutput output =
            new ConfigurableEvaluatorScoreOutput(
                OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                FAMILY,
                input.evaluatorVersion(),
                List.of(new ConfigurableEvaluatorScoreResult(
                    "evaluator:item-1",
                    HASH,
                    CODE,
                    new BigDecimal("0.67"),
                    "Есть перечень товаров и доставка.",
                    List.of(new EvaluatorScoreEvidence(
                        SemanticContentField.DESCRIPTION,
                        "привезём прокладки и косметика для вас",
                        1
                    ))
                ))
            );

        var grounded = groundingValidator.validate(
            outputValidator.validate(access(input), input, output)
        );

        assertThat(grounded.validated().output())
            .isInstanceOfSatisfying(
                ConfigurableEvaluatorScoreOutput.class,
                canonical -> assertThat(
                    canonical.results().getFirst().evidence()
                ).containsExactly(new EvaluatorScoreEvidence(
                    SemanticContentField.DESCRIPTION,
                    "Привезём прокладки и косметику для вас",
                    1
                ))
            );
    }

    @Test
    void groundsUniqueInflectedWordForWordRepetitionEvaluator() {
        EvaluatorRuleCode repetitionCode = EvaluatorRuleCode.of(
            "TOV_WORD_REPETITION",
            FAMILY
        );
        ConfigurableEvaluatorTaskInput input = continuousInput(
            "Большая вода 🚰",
            "Доставим пять литров негазированной воды",
            repetitionCode
        );
        ConfigurableEvaluatorScoreOutput output =
            new ConfigurableEvaluatorScoreOutput(
                OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                FAMILY,
                input.evaluatorVersion(),
                List.of(new ConfigurableEvaluatorScoreResult(
                    "evaluator:item-1",
                    HASH,
                    repetitionCode,
                    new BigDecimal("0.5"),
                    "Слово повторяется в разных формах между полями.",
                    List.of(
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
                    )
                ))
            );

        var grounded = groundingValidator.validate(
            outputValidator.validate(access(input), input, output)
        );

        assertThat(grounded.validated().output())
            .isInstanceOfSatisfying(
                ConfigurableEvaluatorScoreOutput.class,
                canonical -> assertThat(
                    canonical.results().getFirst().evidence()
                ).containsExactly(
                    new EvaluatorScoreEvidence(
                        SemanticContentField.TITLE,
                        "вода",
                        1
                    ),
                    new EvaluatorScoreEvidence(
                        SemanticContentField.DESCRIPTION,
                        "воды",
                        1
                    )
                )
            );
    }

    @Test
    void rejectsEmptyEvidenceForNonPerfectScoreWhenEvidenceIsRequired() {
        ConfigurableEvaluatorTaskInput input = input(true);

        assertThatThrownBy(() -> outputValidator.validate(
            access(input),
            input,
            numericOutput(new BigDecimal("0.5"), null)
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("exact task/reference");
    }

    @Test
    void rejectsCategoricalOutputForANumericRuntime() {
        ConfigurableEvaluatorTaskInput input = input();
        ConfigurableEvaluatorOutput categorical =
            new ConfigurableEvaluatorOutput(
                "configurable-evaluator-v1",
                FAMILY,
                input.evaluatorVersion(),
                List.of(new ConfigurableEvaluatorResult(
                    "evaluator:item-1",
                    HASH,
                    CODE,
                    EvaluatorOutcome.COMPLIANT,
                    EvaluatorReasonCode.RULE_COMPLIANT,
                    null,
                    null,
                    null
                ))
            );

        assertThatThrownBy(() -> outputValidator.validate(
            access(input), input, categorical
        )).isInstanceOf(IllegalArgumentException.class);
    }

    private PushSemanticBatchAccess access(
        ConfigurableEvaluatorTaskInput input
    ) {
        var contract = contracts.require(input.taskType());
        var scopedSchema = contracts.responseSchema(input);
        PushSemanticBatchVersions versions = new PushSemanticBatchVersions(
            "push-content-v1",
            contract.rubric().promptVersion(),
            "1".repeat(64),
            contract.rubric().rubricVersion(),
            contract.rubric().rubricDigest(),
            input.runtimeConfiguration().output().schemaVersion(),
            scopedSchema.schemaDigest(),
            "gpt-oss-20b-local-v1",
            "2".repeat(64),
            PushSemanticBatchSanitizer.VERSION,
            "content-only-v1",
            PushSemanticResolvedInferenceManifest.resolve(
                input.taskType(),
                ModelConfiguration.DEFAULT
            )
        );
        return new PushSemanticBatchAccess(
            PROJECT_ID,
            RUN_ID,
            EvaluationSubjectType.BATCH_RUN,
            RUN_ID,
            UUID.fromString("30000000-0000-0000-0000-000000000013"),
            UUID.fromString("40000000-0000-0000-0000-000000000014"),
            input.taskType(),
            "3".repeat(64),
            PushSemanticTaskInputFingerprint.digest(input),
            versions,
            Instant.parse("2027-01-01T00:00:00Z"),
            List.of(new ExpectedReference(
                "evaluator:item-1", HASH, null
            ))
        );
    }

    private static ConfigurableEvaluatorTaskInput input() {
        return input(false);
    }

    private static ConfigurableEvaluatorTaskInput input(
        boolean evidenceRequired
    ) {
        SemanticContentItem content = new SemanticContentItem(
            "content-1",
            HASH,
            "Bad title Bad",
            "Description",
            List.of()
        );
        return new ConfigurableEvaluatorTaskInput(
            FAMILY,
            "evaluator-version:test:score-v2",
            List.of(new ConfigurableEvaluatorItem(
                "evaluator:item-1",
                HASH,
                CODE,
                content,
                List.of(new EvidenceSpan(
                    SemanticContentField.TITLE,
                    0,
                    3,
                    "Bad"
                ))
            )),
            "b".repeat(64),
            runtime(evidenceRequired)
        );
    }

    private static ConfigurableEvaluatorTaskInput continuousInput(
        String title,
        String description
    ) {
        return continuousInput(title, description, CODE);
    }

    private static ConfigurableEvaluatorTaskInput productScenarioInput(
        String title,
        String description,
        EvaluatorRuleCode ruleCode
    ) {
        return productScenarioInput(title, description, ruleCode, 0);
    }

    private static ConfigurableEvaluatorTaskInput disputedWordInput(
        String title,
        String description,
        EvaluatorRuleCode ruleCode,
        String selectedTerm
    ) {
        ConfigurableEvaluatorTaskInput base = continuousInput(
            title,
            description,
            ruleCode
        );
        ConfigurableEvaluatorItem item = base.items().getFirst();
        return new ConfigurableEvaluatorTaskInput(
            base.evaluatorGroup(),
            base.evaluatorVersion(),
            List.of(new ConfigurableEvaluatorItem(
                item.itemRef(),
                item.contentHash(),
                item.ruleCode(),
                item.content(),
                item.evidenceWindows(),
            List.of(new EvaluatorReferenceMaterial(
                    ReferenceType.EDITORIAL_LEXICON,
                    null,
                    null,
                    EvaluatorReferenceSource.PROJECT,
                    "8032a965-8f95-434f-9bf7-571e6faba76c",
                    "d".repeat(64),
                    EvaluatorReferenceContentState.AVAILABLE,
                    1,
                    1,
                    false,
                    List.of(new DictionaryEntry(
                        UUID.fromString(
                            "02092600-0000-4000-8000-000000000001"
                        ),
                        selectedTerm,
                        "родовое пояснение",
                        null
                    ))
                ))
            )),
            base.promptSelectionDigest(),
            base.runtimeConfiguration()
        );
    }

    private static ConfigurableEvaluatorTaskInput productScenarioInput(
        String title,
        String description,
        EvaluatorRuleCode ruleCode,
        int matchedEntryCount
    ) {
        ConfigurableEvaluatorTaskInput base = continuousInput(
            title,
            description,
            ruleCode
        );
        ConfigurableEvaluatorItem item = base.items().getFirst();
        return new ConfigurableEvaluatorTaskInput(
            base.evaluatorGroup(),
            base.evaluatorVersion(),
            List.of(new ConfigurableEvaluatorItem(
                item.itemRef(),
                item.contentHash(),
                item.ruleCode(),
                item.content(),
                item.evidenceWindows(),
            List.of(new EvaluatorReferenceMaterial(
                    ReferenceType.PRODUCT_CATALOG,
                    null,
                    null,
                    EvaluatorReferenceSource.PROJECT,
                    "b5a06181-6e2f-48df-b6c4-fdd9fb233e66",
                    "c".repeat(64),
                    EvaluatorReferenceContentState.AVAILABLE,
                    matchedEntryCount,
                    matchedEntryCount,
                    matchedEntryCount > 0,
                    List.of()
                ))
            )),
            base.promptSelectionDigest(),
            base.runtimeConfiguration()
        );
    }

    private static ConfigurableEvaluatorTaskInput continuousInput(
        String title,
        String description,
        EvaluatorRuleCode ruleCode
    ) {
        SemanticContentItem content = new SemanticContentItem(
            "content-1",
            HASH,
            title,
            description,
            List.of()
        );
        ScoreScale scale = new ScoreScale(
            ScoreScale.CURRENT_VERSION,
            ScoreDirection.HIGHER_IS_BETTER,
            ScoreScaleMode.CONTINUOUS,
            List.of(),
            List.of(
                new ScoreAnchor(BigDecimal.ZERO, "Low", "Criterion is not met"),
                new ScoreAnchor(BigDecimal.ONE, "High", "Criterion is fully met")
            )
        );
        RuntimeConfiguration runtime = new RuntimeConfiguration(
            RuntimeConfiguration.NUMERIC_VERSION,
            ExecutionMechanism.LLM,
            RuntimeConfiguration.DEFAULT_LLM.inputs(),
            new OutputConfiguration(
                OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                Set.of(),
                true,
                scale
            ),
            FailureAction.MARK_FAILED,
            null,
            null
        );
        return new ConfigurableEvaluatorTaskInput(
            FAMILY,
            "evaluator-version:test:score-v2",
            List.of(new ConfigurableEvaluatorItem(
                "evaluator:item-1",
                HASH,
                ruleCode,
                content,
                List.of(new EvidenceSpan(
                    SemanticContentField.DESCRIPTION,
                    0,
                    description.codePointCount(0, description.length()),
                    description
                ))
            )),
            "b".repeat(64),
            runtime
        );
    }

    private static ConfigurableEvaluatorTaskInput continuousInsightInput(
        String title,
        String description,
        String insightTitle,
        String insightDescription,
        EvaluatorRuleCode ruleCode
    ) {
        ConfigurableEvaluatorTaskInput base = continuousInput(
            title,
            description,
            ruleCode
        );
        ConfigurableEvaluatorItem item = base.items().getFirst();
        SemanticContentItem content = new SemanticContentItem(
            item.content().itemRef(),
            item.content().contentHash(),
            item.content().title(),
            item.content().description(),
            item.content().deterministicSignals(),
            item.content().referenceEvidence(),
            item.content().campaignContext(),
            insightTitle,
            insightDescription
        );
        return new ConfigurableEvaluatorTaskInput(
            base.evaluatorGroup(),
            base.evaluatorVersion(),
            List.of(new ConfigurableEvaluatorItem(
                item.itemRef(),
                item.contentHash(),
                item.ruleCode(),
                content,
                item.evidenceWindows(),
                item.referenceMaterials()
            )),
            base.promptSelectionDigest(),
            base.runtimeConfiguration()
        );
    }

    private static List<SpecificityFixture> specificityFixtures() {
        return List.of(
            new SpecificityFixture(
                10,
                "Хрустящие овощи 🥒",
                "Для повседневного меню"
            ),
            new SpecificityFixture(
                11,
                "Мясо или птица 🍖",
                "Что чаще выбираете"
            ),
            new SpecificityFixture(
                12,
                "Слаааадко 🍬",
                "К чаю — торты и пирожные"
            ),
            new SpecificityFixture(
                20,
                "Время десерта",
                "Мороженое или сорбет к заказу 🍦"
            ),
            new SpecificityFixture(
                21,
                "Шоколадный перерыв 🍫",
                "Конфеты и батончики для сладкого перекуса"
            ),
            new SpecificityFixture(
                23,
                "Срочный глоток 💧",
                "Вода или снеки — даже если одна позиция"
            ),
            new SpecificityFixture(
                24,
                "Птица на ужин",
                "Филе, котлеты и наггетсы из индейки 🍗"
            ),
            new SpecificityFixture(
                29,
                "Сладкий перерыв 🍰",
                "Торты, пирожные и круассаны к чаю"
            ),
            new SpecificityFixture(
                35,
                "Снова к столу",
                "Продукты и напитки"
            ),
            new SpecificityFixture(
                37,
                "Только вам 🍦",
                "Порционное мороженое — чтобы не делиться ни с кем"
            ),
            new SpecificityFixture(
                40,
                "Продукты и хозтовары 🧹",
                "Не забудьте про тряпки и губки"
            ),
            new SpecificityFixture(
                41,
                "Всё для ужина 🍝",
                "Наборы ингредиентов — всё по рецепту"
            ),
            new SpecificityFixture(
                45,
                "Ужин на плите 🥘",
                "Базовые продукты для готовки дома"
            ),
            new SpecificityFixture(
                49,
                "Блюда после работы",
                "То, что чаще выбираете 🍲"
            ),
            new SpecificityFixture(
                51,
                "Вечер под кино 🎬",
                "Чипсы и газировка к заказу"
            ),
            new SpecificityFixture(
                56,
                "Снеки с пузырьками",
                "Чипсы и газировка для дневного перекуса 🥤"
            ),
            new SpecificityFixture(
                63,
                "Аромат без спешки ☕",
                "Кофе в зёрнах для идеального утра дома"
            )
        );
    }

    private static RuntimeConfiguration runtime(boolean evidenceRequired) {
        List<BigDecimal> values = List.of(
            BigDecimal.ZERO,
            new BigDecimal("0.5"),
            BigDecimal.ONE
        );
        ScoreScale scale = new ScoreScale(
            ScoreScale.LEGACY_VERSION,
            ScoreDirection.HIGHER_IS_BETTER,
            null,
            values,
            List.of(
                new ScoreAnchor(values.get(0), "Low", "Criterion is not met"),
                new ScoreAnchor(values.get(1), "Middle", "Criterion is partly met"),
                new ScoreAnchor(values.get(2), "High", "Criterion is fully met")
            )
        );
        return new RuntimeConfiguration(
            RuntimeConfiguration.NUMERIC_VERSION,
            ExecutionMechanism.LLM,
            RuntimeConfiguration.DEFAULT_LLM.inputs(),
            new OutputConfiguration(
                OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                Set.of(),
                evidenceRequired,
                scale
            ),
            FailureAction.MARK_FAILED,
            null,
            null
        );
    }

    private static ConfigurableEvaluatorScoreOutput numericOutput(
        BigDecimal score,
        EvaluatorScoreEvidence evidence
    ) {
        return new ConfigurableEvaluatorScoreOutput(
            OutputConfiguration.NUMERIC_SCHEMA_VERSION,
            FAMILY,
            "evaluator-version:test:score-v2",
            List.of(new ConfigurableEvaluatorScoreResult(
                "evaluator:item-1",
                HASH,
                CODE,
                score,
                "A bounded explanation of the numeric score.",
                evidence == null ? List.of() : List.of(evidence)
            ))
        );
    }

    private static ConfigurableEvaluatorScoreOutput scoreOutput(
        ConfigurableEvaluatorTaskInput input,
        EvaluatorRuleCode ruleCode,
        BigDecimal score,
        String reason,
        List<EvaluatorScoreEvidence> evidence
    ) {
        return new ConfigurableEvaluatorScoreOutput(
            OutputConfiguration.NUMERIC_SCHEMA_VERSION,
            FAMILY,
            input.evaluatorVersion(),
            List.of(new ConfigurableEvaluatorScoreResult(
                "evaluator:item-1",
                HASH,
                ruleCode,
                score,
                reason,
                evidence
            ))
        );
    }

    private record PersonalizationFixture(
        String insightDescription,
        BigDecimal score
    ) {
    }

    private record SpecificityReasonFixture(
        String title,
        String description,
        String reason
    ) {
    }

    private record FormulaFixture(String formula, BigDecimal score) {
    }

    private record InvalidFormulaFixture(
        String formula,
        String diagnostic
    ) {
    }

    private record SpecificityFixture(
        int row,
        String title,
        String description
    ) {
    }

    private record SpecificityScoreFixture(
        String title,
        String description,
        BigDecimal score
    ) {
    }
}
