package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess.EvaluationSubjectType;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess.ExpectedReference;
import com.svedentsov.qa.pushquality.application.PushSemanticLlmRequestSecurityGuard.SecuredRequest;
import com.svedentsov.qa.pushquality.application.PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.*;
import com.svedentsov.qa.pushquality.domain.PushLlmProvider;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.*;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticFormatFitOutputContractTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final UUID PROJECT_ID = UUID.fromString(
        "10000000-0000-0000-0000-000000000031"
    );
    private static final UUID RUN_ID = UUID.fromString(
        "20000000-0000-0000-0000-000000000032"
    );
    private static final UUID ATTEMPT_ID = UUID.fromString(
        "30000000-0000-0000-0000-000000000033"
    );
    private static final String HASH = "a".repeat(64);
    private static final EvaluatorRuleGroup FAMILY =
        EvaluatorRuleGroup.valueOf("FORMAT");
    private static final EvaluatorRuleCode RULE = EvaluatorRuleCode.of(
        "TOV_FORMAT_FIT",
        FAMILY
    );

    private final PushSemanticTaskContractRegistry contracts =
        new PushSemanticTaskContractRegistry(
            new PushSemanticRubricRegistry(),
            new PushSemanticOutputSchemaRegistry()
        );
    private final PushSemanticPromptEnvelopeFactory promptFactory =
        new PushSemanticPromptEnvelopeFactory(contracts);
    private final PushSemanticLlmRequestSecurityGuard requestGuard =
        new PushSemanticLlmRequestSecurityGuard(contracts, promptFactory);
    private final PushSemanticProviderResponseGuard responseGuard =
        new PushSemanticProviderResponseGuard();
    private final PushSemanticTaskOutputDecoder decoder =
        new PushSemanticTaskOutputDecoder(contracts);
    private final PushSemanticOutputValidator validator =
        new PushSemanticOutputValidator();
    private final PushEvidenceGroundingValidator groundingValidator =
        new PushEvidenceGroundingValidator();

    @Test
    void decodesAndValidatesExactV730GoodExample() {
        ConfigurableEvaluatorTaskInput input = input(
            "Заказ готов",
            "Заберите его в удобное время"
        );

        ConfigurableEvaluatorScoreOutput output = decodeValidateAndGround(
            input,
            """
                {"results":[{
                  "reason":"Оценка формата: связность — 1, условия — 1, понятность — 1, пригодность — 1, итоговая оценка — 1. Сообщение образует один понятный сценарий и подходит для краткого уведомления.",
                  "evidence":[],
                  "score":1
                }]}
                """
        );

        assertThat(output.results()).singleElement().satisfies(result -> {
            assertThat(result.score()).isEqualByComparingTo("1");
            assertThat(result.evidence()).isEmpty();
        });
    }

    @Test
    void decodesAndValidatesExactV730BoundaryExample() {
        ConfigurableEvaluatorTaskInput input = input(
            "Скидка на кофе",
            "До воскресенья в трёх городах при заказе от тысячи рублей"
        );

        ConfigurableEvaluatorScoreOutput output = decodeValidateAndGround(
            input,
            """
                {"results":[{
                  "reason":"Оценка формата: связность — 1, условия — 0, понятность — 1, пригодность — 1, итоговая оценка — 0,75. Несколько независимых условий перегружают краткое сообщение.",
                  "evidence":[{"field":"description","quote":"До воскресенья в трёх городах при заказе от тысячи рублей","occurrence":1}],
                  "score":0.75
                }]}
                """
        );

        assertThat(output.results()).singleElement().satisfies(result -> {
            assertThat(result.score()).isEqualByComparingTo("0.75");
            assertThat(result.evidence()).singleElement().satisfies(evidence ->
                assertThat(evidence.field()).isEqualTo(
                    SemanticContentField.DESCRIPTION
                )
            );
        });
    }

    @Test
    void groundsFormulaOnlyResponseObservedForChooseSmallAuditRow() {
        ConfigurableEvaluatorTaskInput input = input(
            "Выбор за малым",
            "Осталось решить, что добавить в корзину"
        );

        ConfigurableEvaluatorScoreOutput output = decodeValidateAndGround(
            input,
            """
                {"results":[{"reason":"Оценка формата: связность — 1, условия — 1, понятность — 1, пригодность — 0,5, итоговая оценка — 0,8750","evidence":[],"score":0.8750}]}
                """
        );

        assertThat(output.results()).singleElement().satisfies(result -> {
            assertThat(result.score()).isEqualByComparingTo("0.875");
            assertThat(result.reason()).contains(
                "Снижены свойства сообщения: пригодность деталей — 0,5."
            );
            assertThat(result.evidence()).containsExactly(
                new EvaluatorScoreEvidence(
                    SemanticContentField.TITLE,
                    "Выбор за малым",
                    1
                ),
                new EvaluatorScoreEvidence(
                    SemanticContentField.DESCRIPTION,
                    "Осталось решить, что добавить в корзину",
                    1
                )
            );
        });
    }

    @Test
    void groundsFormulaOnlyResponseObservedForLookFirstAuditRow() {
        ConfigurableEvaluatorTaskInput input = input(
            "Сначала посмотреть",
            "А потом решить, что отправится в корзину"
        );

        ConfigurableEvaluatorScoreOutput output = decodeValidateAndGround(
            input,
            """
                {"results":[{"reason":"Оценка формата: связность — 0.5, условия — 1, понятность — 0.5, пригодность — 0.5, итоговая оценка — 0.6250","evidence":[],"score":0.6250}]}
                """
        );

        assertThat(output.results()).singleElement().satisfies(result -> {
            assertThat(result.score()).isEqualByComparingTo("0.625");
            assertThat(result.reason())
                .contains("связность одной темы — 0,5")
                .contains("понятность при быстром просмотре — 0,5")
                .contains("пригодность деталей — 0,5");
            assertThat(result.evidence()).extracting(
                evidence -> evidence.field()
            ).containsExactly(
                SemanticContentField.TITLE,
                SemanticContentField.DESCRIPTION
            );
        });
    }

    @Test
    void groundsFormulaOnlyResponseForEitherValidSingleMessageField() {
        for (SingleFieldFixture fixture : List.of(
            new SingleFieldFixture(
                "Только заголовок",
                "",
                SemanticContentField.TITLE,
                "Только заголовок"
            ),
            new SingleFieldFixture(
                "",
                "Только описание сообщения",
                SemanticContentField.DESCRIPTION,
                "Только описание сообщения"
            )
        )) {
            ConfigurableEvaluatorTaskInput input = input(
                fixture.title(),
                fixture.description()
            );

            ConfigurableEvaluatorItem item = input.items().getFirst();
            ConfigurableEvaluatorScoreOutput authored =
                new ConfigurableEvaluatorScoreOutput(
                    OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                    FAMILY,
                    input.evaluatorVersion(),
                    List.of(new ConfigurableEvaluatorScoreResult(
                        item.itemRef(),
                        item.contentHash(),
                        item.ruleCode(),
                        new BigDecimal("0.875"),
                        "Оценка формата: связность — 1, условия — 1, "
                            + "понятность — 1, пригодность — 0,5, "
                            + "итоговая оценка — 0,875",
                        List.of()
                    ))
                );
            var receipt = new PushSemanticFormatFitFormulaProjector().project(
                input,
                authored
            );
            ConfigurableEvaluatorScoreOutput output =
                (ConfigurableEvaluatorScoreOutput) receipt.output();

            assertThat(output.results()).singleElement().satisfies(result ->
                assertThat(result.evidence()).containsExactly(
                    new EvaluatorScoreEvidence(
                        fixture.field(),
                        fixture.quote(),
                        1
                    )
                )
            );
        }
    }

    @Test
    void rejectsFormulaOnlyResponseWhenWholeMessageEvidenceIsNotBounded() {
        ConfigurableEvaluatorTaskInput input = input(
            "Короткий заголовок",
            "д".repeat(1_025)
        );

        assertThatThrownBy(() -> decodeValidateAndGround(input, """
            {"results":[{"reason":"Оценка формата: связность — 1, условия — 1, понятность — 1, пригодность — 0.5, итоговая оценка — 0.875","evidence":[],"score":0.875}]}
            """))
            .isInstanceOfSatisfying(
                PushSemanticTaskOutputDecoder.DecodeRejectedException.class,
                failure -> assertThat(failure.violation()).isEqualTo(
                    PushSemanticTaskOutputDecoder.DecodeViolation
                        .EVALUATOR_EVIDENCE_SCORE_CONTRACT_REJECTED
                )
            );
    }

    @Test
    void acceptsApproximateSeparatorWhenAllFourCoefficientsRemainNumeric() {
        ConfigurableEvaluatorTaskInput input = input(
            "Скидка на кофе",
            "До воскресенья в трёх городах"
        );

        ConfigurableEvaluatorScoreOutput output = decodeValidateAndGround(
            input,
            """
                {"results":[{
                  "reason":"Коэффициенты формата: T=0, C=1, S≈0,5, P=1; итоговая оценка — 0,625. Связность нарушена, а понятность соблюдена частично.",
                  "evidence":[{"field":"title","quote":"Скидка на кофе","occurrence":1}],
                  "score":0.625
                }]}
                """
        );

        assertThat(output.results()).singleElement().satisfies(result -> {
            assertThat(result.score()).isEqualByComparingTo("0.625");
            assertThat(result.evidence()).hasSize(1);
        });
    }

    @Test
    void decodesAndValidatesExactV730BadExample() {
        ConfigurableEvaluatorTaskInput input = input(
            "Корм для кошек",
            "Моторное масло со скидкой при оформлении кредита и подписки"
        );

        ConfigurableEvaluatorScoreOutput output = decodeValidateAndGround(
            input,
            """
                {"results":[{
                  "reason":"Оценка формата: связность — 0, условия — 0, понятность — 0, пригодность — 0, итоговая оценка — 0. Темы противоречат друг другу, а несколько условий перегружают сообщение.",
                  "evidence":[{"field":"title","quote":"Корм для кошек","occurrence":1},{"field":"description","quote":"Моторное масло со скидкой при оформлении кредита и подписки","occurrence":1}],
                  "score":0
                }]}
                """
        );

        assertThat(output.results()).singleElement().satisfies(result -> {
            assertThat(result.score()).isEqualByComparingTo("0");
            assertThat(result.evidence()).hasSize(2);
        });
    }

    @Test
    void canonicalizesNamedDimensionAverageAndPreservesDecodedExchange() {
        ConfigurableEvaluatorTaskInput input = input(
            "Скидка на кофе",
            "До воскресенья в трёх городах при заказе от тысячи рублей"
        );
        ConfigurableEvaluatorScoreOutput decoded = decode(input, """
            {"results":[{
              "reason":"Оценка формата: связность — 0, условия — 1, понятность — 1, пригодность — 1, итоговая оценка — 0. Несколько независимых условий перегружают краткое сообщение.",
              "evidence":[{"field":"description","quote":"До воскресенья в трёх городах при заказе от тысячи рублей","occurrence":1}],
              "score":0
            }]}
            """);

        assertThat(decoded.results()).singleElement().satisfies(result -> {
            assertThat(result.score()).isEqualByComparingTo("0");
            assertThat(result.reason()).contains("итоговая оценка — 0.");
        });
        var projectionReceipt =
            new PushSemanticFormatFitFormulaProjector().project(input, decoded);
        assertThat(projectionReceipt.projectorVersion()).isEqualTo(
            PushSemanticFormatFitFormulaProjector.VERSION
        );
        assertThat(projectionReceipt.projectedResults()).isEqualTo(1);
        assertThat(projectionReceipt.diagnosticCode()).isNull();
        ConfigurableEvaluatorScoreOutput canonical =
            (ConfigurableEvaluatorScoreOutput) groundingValidator.validate(
                validator.validate(access(input), input, decoded)
            ).output();
        assertThat(canonical.results()).singleElement().satisfies(result -> {
            assertThat(result.score()).isEqualByComparingTo("0.75");
            assertThat(result.reason()).contains(
                "итоговая оценка — 0,75."
            );
            assertThat(result.evidence()).hasSize(1);
        });
        assertThat(decoded.results().getFirst().score())
            .as("immutable decoded/raw exchange remains provider-authored")
            .isEqualByComparingTo("0");
    }

    @Test
    void canonicalizesQuarterProviderTotalToExactThreeQuarterMean() {
        ConfigurableEvaluatorTaskInput input = input(
            "Скидка на кофе",
            "До воскресенья в трёх городах при заказе от тысячи рублей"
        );

        ConfigurableEvaluatorScoreOutput canonical = decodeValidateAndGround(
            input,
            """
                {"results":[{
                  "reason":"Оценка формата: связность — 0, условия — 1, понятность — 1, пригодность — 1, итоговая оценка — 0,25. Несколько независимых условий перегружают краткое сообщение.",
                  "evidence":[{"field":"description","quote":"До воскресенья в трёх городах при заказе от тысячи рублей","occurrence":1}],
                  "score":0.25
                }]}
                """
        );

        assertThat(canonical.results()).singleElement().satisfies(result -> {
            assertThat(result.score()).isEqualByComparingTo("0.75");
            assertThat(result.reason()).contains(
                "итоговая оценка — 0,75."
            );
        });
    }

    @Test
    void leavesAlreadyCorrectNamedFormulaObjectUnchanged() {
        ConfigurableEvaluatorTaskInput input = input(
            "Скидка на кофе",
            "До воскресенья в трёх городах при заказе от тысячи рублей"
        );
        ConfigurableEvaluatorScoreOutput decoded = decode(input, """
            {"results":[{
              "reason":"Оценка формата: связность — 1, условия — 1, понятность — 0,5, пригодность — 0,5, итоговая оценка — 0,75. Сообщение связно, но лишь частично понятно и пригодно.",
              "evidence":[{"field":"description","quote":"До воскресенья в трёх городах при заказе от тысячи рублей","occurrence":1}],
              "score":0.75
            }]}
            """);

        assertThat(validator.validate(access(input), input, decoded).output())
            .isSameAs(decoded);
        assertThat(PushSemanticOutputValidator.fingerprintVersion(
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        )).contains(PushSemanticFormatFitFormulaProjector.VERSION);
    }

    @Test
    void roundsExactArbitraryDecimalMeanHalfUpToFourFractionalDigits() {
        ConfigurableEvaluatorTaskInput input = input(
            "Скидка на кофе",
            "До воскресенья в трёх городах"
        );

        ConfigurableEvaluatorScoreOutput canonical = decodeValidateAndGround(
            input,
            """
                {"results":[{
                  "reason":"Оценка формата: связность — 0,0003, условия — 0, понятность — 0, пригодность — 0, итоговая оценка — 0. Сообщение почти не соответствует требованиям формата.",
                  "evidence":[{"field":"title","quote":"Скидка на кофе","occurrence":1}],
                  "score":0
                }]}
                """
        );

        assertThat(canonical.results()).singleElement().satisfies(result -> {
            assertThat(result.score()).isEqualByComparingTo("0.0001");
            assertThat(result.reason()).contains(
                "итоговая оценка — 0,0001."
            );
        });
    }

    @Test
    void rejectsMissingRussianFormatDimensionAndTypedInvalidSentenceForm() {
        ConfigurableEvaluatorTaskInput input = input(
            "Заказ готов",
            "Заберите его в удобное время"
        );
        ConfigurableEvaluatorScoreOutput missingDimension = decode(input, """
            {"results":[{
              "reason":"Оценка формата: связность — 1, условия — 1, понятность — 1, итоговая оценка — 1. Сообщение подходит для краткого уведомления.",
              "evidence":[],
              "score":1
            }]}
            """);
        assertThatThrownBy(() -> validator.validate(
            access(input), input, missingDimension
        )).isInstanceOfSatisfying(
            PushSemanticOutputValidator.ReferenceRejectedException.class,
            failure -> assertThat(failure.diagnosticCode()).isEqualTo(
                "EVALUATOR_REASON_COEFFICIENTS_MISSING"
            )
        );

        ConfigurableEvaluatorScoreResult valid = missingDimension.results()
            .getFirst();
        ConfigurableEvaluatorScoreOutput invalidSentence =
            new ConfigurableEvaluatorScoreOutput(
                missingDimension.schemaVersion(),
                missingDimension.evaluatorGroup(),
                missingDimension.evaluatorVersion(),
                List.of(new ConfigurableEvaluatorScoreResult(
                    valid.itemRef(),
                    valid.contentHash(),
                    valid.ruleCode(),
                    valid.score(),
                    "оценка формата изложена без прописной буквы в начале.",
                    valid.evidence()
                ))
            );
        assertThatThrownBy(() -> validator.validate(
            access(input), input, invalidSentence
        )).isInstanceOfSatisfying(
            PushSemanticOutputValidator.ReferenceRejectedException.class,
            failure -> assertThat(failure.diagnosticCode()).isEqualTo(
                "CONFIGURABLE_EVALUATOR_REASON_SENTENCE_FORM_INVALID"
            )
        );

        ConfigurableEvaluatorScoreOutput missingTerminal =
            new ConfigurableEvaluatorScoreOutput(
                missingDimension.schemaVersion(),
                missingDimension.evaluatorGroup(),
                missingDimension.evaluatorVersion(),
                List.of(new ConfigurableEvaluatorScoreResult(
                    valid.itemRef(),
                    valid.contentHash(),
                    valid.ruleCode(),
                    valid.score(),
                    "Оценка формата изложена без конечного знака предложения",
                    valid.evidence()
                ))
            );
        assertThatThrownBy(() -> validator.validate(
            access(input), input, missingTerminal
        )).isInstanceOfSatisfying(
            PushSemanticOutputValidator.ReferenceRejectedException.class,
            failure -> assertThat(failure.diagnosticCode()).isEqualTo(
                "CONFIGURABLE_EVALUATOR_REASON_SENTENCE_FORM_INVALID"
            )
        );
    }

    @Test
    void rejectsOutOfRangeNamedFormatCoefficient() {
        ConfigurableEvaluatorTaskInput input = input(
            "Скидка на кофе",
            "До воскресенья в трёх городах"
        );
        ConfigurableEvaluatorScoreOutput invalid = decode(input, """
            {"results":[{
              "reason":"Оценка формата: связность — 1,5, условия — 1, понятность — 1, пригодность — 0, итоговая оценка — 0,875. Сообщение частично связно и понятно.",
              "evidence":[{"field":"title","quote":"Скидка на кофе","occurrence":1}],
              "score":0.875
            }]}
            """);

        assertThatThrownBy(() -> validator.validate(
            access(input), input, invalid
        )).isInstanceOfSatisfying(
            PushSemanticOutputValidator.ReferenceRejectedException.class,
            failure -> assertThat(failure.diagnosticCode()).isEqualTo(
                PushSemanticFormatFitFormulaProjector
                    .COEFFICIENT_VALUE_OUT_OF_RANGE
            )
        );
    }

    @Test
    void rejectsAmbiguousNamedFormatCoefficient() {
        ConfigurableEvaluatorTaskInput input = input(
            "Скидка на кофе",
            "До воскресенья в трёх городах"
        );
        ConfigurableEvaluatorScoreOutput invalid = decode(input, """
            {"results":[{
              "reason":"Оценка формата: связность — 1, связность — 0,5, условия — 1, понятность — 0,5, пригодность — 0,5, итоговая оценка — 0,625. Сообщение частично связно и понятно.",
              "evidence":[{"field":"title","quote":"Скидка на кофе","occurrence":1}],
              "score":0.625
            }]}
            """);

        assertThatThrownBy(() -> validator.validate(
            access(input), input, invalid
        )).isInstanceOfSatisfying(
            PushSemanticOutputValidator.ReferenceRejectedException.class,
            failure -> assertThat(failure.diagnosticCode()).isEqualTo(
                PushSemanticFormatFitFormulaProjector.COEFFICIENTS_AMBIGUOUS
            )
        );
    }

    @Test
    void rejectsOverPreciseCoefficientAndKeepsFailureCodeBounded() {
        ConfigurableEvaluatorTaskInput input = input(
            "Скидка на кофе",
            "До воскресенья в трёх городах"
        );
        ConfigurableEvaluatorScoreOutput invalid = decode(input, """
            {"results":[{
              "reason":"Оценка формата: связность — 0,12345, условия — 1, понятность — 1, пригодность — 1, итоговая оценка — 0,7809. Коэффициент содержит избыточную точность.",
              "evidence":[{"field":"title","quote":"Скидка на кофе","occurrence":1}],
              "score":0.7809
            }]}
            """);

        assertThatThrownBy(() -> validator.validate(
            access(input), input, invalid
        )).isInstanceOfSatisfying(
            PushSemanticOutputValidator.ReferenceRejectedException.class,
            failure -> assertThat(failure.diagnosticCode()).isEqualTo(
                PushSemanticFormatFitFormulaProjector
                    .COEFFICIENT_PRECISION_INVALID
            )
        );

        assertThat(List.of(
            PushSemanticFormatFitFormulaProjector.COEFFICIENTS_MISSING,
            PushSemanticFormatFitFormulaProjector.COEFFICIENTS_AMBIGUOUS,
            PushSemanticFormatFitFormulaProjector
                .COEFFICIENT_VALUE_OUT_OF_RANGE,
            PushSemanticFormatFitFormulaProjector
                .COEFFICIENT_PRECISION_INVALID,
            PushSemanticFormatFitFormulaProjector.TOTAL_MISSING,
            PushSemanticFormatFitFormulaProjector.TOTAL_AMBIGUOUS,
            PushSemanticFormatFitFormulaProjector.FORMULA_SCORE_NOT_ALLOWED,
            PushSemanticFormatFitFormulaProjector
                .EVIDENCE_SOURCE_UNAVAILABLE
        )).allSatisfy(diagnostic -> assertThat(
            PushSemanticFailureCodes.reference(diagnostic)
        ).hasSizeLessThanOrEqualTo(PushSemanticFailureCodes.MAX_LENGTH));
    }

    @Test
    void rejectsMissingAndDuplicatedFormulaTotal() {
        ConfigurableEvaluatorTaskInput input = input(
            "Скидка на кофе",
            "До воскресенья в трёх городах"
        );
        ConfigurableEvaluatorScoreOutput missing = decode(input, """
            {"results":[{
              "reason":"Оценка формата: связность — 1, условия — 1, понятность — 1, пригодность — 1. Итог не записан в обязательной форме.",
              "evidence":[],
              "score":1
            }]}
            """);
        assertThatThrownBy(() -> validator.validate(
            access(input), input, missing
        )).isInstanceOfSatisfying(
            PushSemanticOutputValidator.ReferenceRejectedException.class,
            failure -> assertThat(failure.diagnosticCode()).isEqualTo(
                PushSemanticFormatFitFormulaProjector.TOTAL_MISSING
            )
        );

        ConfigurableEvaluatorScoreOutput duplicated = decode(input, """
            {"results":[{
              "reason":"Оценка формата: связность — 1, условия — 1, понятность — 1, пригодность — 1, итоговая оценка — 1; итоговая оценка — 1. Итог ошибочно повторён.",
              "evidence":[],
              "score":1
            }]}
            """);
        assertThatThrownBy(() -> validator.validate(
            access(input), input, duplicated
        )).isInstanceOfSatisfying(
            PushSemanticOutputValidator.ReferenceRejectedException.class,
            failure -> assertThat(failure.diagnosticCode()).isEqualTo(
                PushSemanticFormatFitFormulaProjector.TOTAL_AMBIGUOUS
            )
        );
    }

    @Test
    void rejectsCanonicalMeanOutsideDiscreteScoreAllowlist() {
        ScoreScale binary = new ScoreScale(
            ScoreScale.CURRENT_VERSION,
            ScoreDirection.HIGHER_IS_BETTER,
            ScoreScaleMode.BINARY,
            List.of(BigDecimal.ZERO, BigDecimal.ONE),
            List.of(
                new ScoreAnchor(BigDecimal.ZERO, "Low", "Not met"),
                new ScoreAnchor(BigDecimal.ONE, "High", "Met")
            )
        );
        ConfigurableEvaluatorTaskInput input = input(
            "Скидка на кофе",
            "До воскресенья в трёх городах",
            binary
        );
        ConfigurableEvaluatorScoreOutput invalid = decode(input, """
            {"results":[{
              "reason":"Оценка формата: связность — 0, условия — 0, понятность — 1, пригодность — 1, итоговая оценка — 1. Два свойства соблюдены частично.",
              "evidence":[{"field":"title","quote":"Скидка на кофе","occurrence":1}],
              "score":1
            }]}
            """);

        assertThatThrownBy(() -> validator.validate(
            access(input), input, invalid
        )).isInstanceOfSatisfying(
            PushSemanticOutputValidator.ReferenceRejectedException.class,
            failure -> assertThat(failure.diagnosticCode()).isEqualTo(
                PushSemanticFormatFitFormulaProjector
                    .FORMULA_SCORE_NOT_ALLOWED
            )
        );
    }

    private ConfigurableEvaluatorScoreOutput decodeValidateAndGround(
        ConfigurableEvaluatorTaskInput input,
        String rawOutput
    ) {
        ConfigurableEvaluatorScoreOutput decoded = decode(input, rawOutput);
        return (ConfigurableEvaluatorScoreOutput) groundingValidator.validate(
            validator.validate(access(input), input, decoded)
        ).output();
    }

    private ConfigurableEvaluatorScoreOutput decode(
        ConfigurableEvaluatorTaskInput input,
        String rawOutput
    ) {
        ProfileTaskInstruction instruction = instruction();
        var envelope = promptFactory.create(ATTEMPT_ID, input, instruction);
        SecuredRequest request = requestGuard.validate(
            envelope,
            new PushSemanticLlmRequestOptions(
                PushLlmProvider.OLLAMA,
                "gpt-oss:20b",
                true,
                false,
                PushSemanticTaskRuntimePolicy.outputTokens(
                    input.taskType(), instruction.modelConfiguration()
                ),
                envelope.responseFormat(),
                List.of(), null, List.of(), null, false,
                PushSemanticTaskRuntimePolicy.runtimeOptions(
                    input.taskType(), instruction.modelConfiguration()
                )
            ),
            PushSemanticResolvedInferenceManifest.resolve(
                input.taskType(),
                instruction.modelConfiguration()
            )
        );
        return (ConfigurableEvaluatorScoreOutput) decoder.decodeGuarded(
            responseGuard.inspectPinnedOllama(
                request,
                rawEnvelope(rawOutput)
            ),
            input
        );
    }

    private PushSemanticBatchAccess access(
        ConfigurableEvaluatorTaskInput input
    ) {
        var contract = contracts.require(input.taskType());
        var schema = contracts.responseSchema(input);
        PushSemanticBatchVersions versions = new PushSemanticBatchVersions(
            "push-content-v1",
            contract.rubric().promptVersion(),
            "1".repeat(64),
            contract.rubric().rubricVersion(),
            contract.rubric().rubricDigest(),
            input.runtimeConfiguration().output().schemaVersion(),
            schema.schemaDigest(),
            "gpt-oss-20b-local-v1",
            "2".repeat(64),
            PushSemanticBatchSanitizer.VERSION,
            "content-only-v1",
            PushSemanticResolvedInferenceManifest.resolve(
                input.taskType(),
                instruction().modelConfiguration()
            )
        );
        return new PushSemanticBatchAccess(
            PROJECT_ID,
            RUN_ID,
            EvaluationSubjectType.BATCH_RUN,
            RUN_ID,
            UUID.fromString("40000000-0000-0000-0000-000000000034"),
            UUID.fromString("50000000-0000-0000-0000-000000000035"),
            input.taskType(),
            "3".repeat(64),
            PushSemanticTaskInputFingerprint.digest(input),
            versions,
            Instant.parse("2027-01-01T00:00:00Z"),
            List.of(new ExpectedReference("evaluator:item-1", HASH, null))
        );
    }

    private static ConfigurableEvaluatorTaskInput input(
        String title,
        String description
    ) {
        ScoreScale scale = new ScoreScale(
            ScoreScale.CURRENT_VERSION,
            ScoreDirection.HIGHER_IS_BETTER,
            ScoreScaleMode.CONTINUOUS,
            List.of(),
            List.of(
                new ScoreAnchor(
                    BigDecimal.ZERO,
                    "Low",
                    "Criterion is not met"
                ),
                new ScoreAnchor(
                    BigDecimal.ONE,
                    "High",
                    "Criterion is fully met"
                )
            )
        );
        return input(title, description, scale);
    }

    private static ConfigurableEvaluatorTaskInput input(
        String title,
        String description,
        ScoreScale scale
    ) {
        SemanticContentItem content = new SemanticContentItem(
            "content-1",
            HASH,
            title,
            description,
            List.of()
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
            "evaluator-version:v730-format-fit:19",
            List.of(new ConfigurableEvaluatorItem(
                "evaluator:item-1",
                HASH,
                RULE,
                content,
                PushSemanticEvidenceIndex.configurableEvaluatorWindows(content)
            )),
            "b".repeat(64),
            runtime
        );
    }

    private static ProfileTaskInstruction instruction() {
        String prompt = "Выполни только TOV_FORMAT_FIT по правилам V730.";
        return new ProfileTaskInstruction(
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            "global-evaluator-version:TOV_FORMAT_FIT:19",
            prompt,
            PushSemanticPromptEnvelopeFactory.rawSha256(prompt)
        );
    }

    private static String rawEnvelope(String output) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", "assistant");
        message.put("content", output);
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("model", "gpt-oss:20b");
        root.put("created_at", "2026-08-29T17:00:00Z");
        root.put("message", message);
        root.put("done_reason", "stop");
        root.put("done", true);
        try {
            return MAPPER.writeValueAsString(root);
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private record SingleFieldFixture(
        String title,
        String description,
        SemanticContentField field,
        String quote
    ) {
    }
}
