package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushConfigurableEvaluatorExecutionService.EvaluationResult;
import com.svedentsov.qa.pushquality.application
        .PushConfigurableEvaluatorSelector.FamilyExpectation;
import com.svedentsov.qa.pushquality.application
        .PushConfigurableEvaluatorSelector.Selection;
import com.svedentsov.qa.pushquality.application
        .PushSemanticBatchService.CreateSemanticBatchCommand;
import com.svedentsov.qa.pushquality.application
        .PushSemanticStagePlanner.PlannedCall;
import com.svedentsov.qa.pushquality.application
        .PushSemanticStagePlanner.StagePlan;
import com.svedentsov.qa.pushquality.application
        .PushSemanticPlanningBudget.BudgetSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .Publication;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts
        .EvaluationApplicability;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts
        .SemanticAuthority;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts
        .SemanticEvaluation;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts
        .SemanticFamilyObservation;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
        .EvaluatorResultEnvelope;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
        .EvaluatorApplicability;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
        .EvaluatorExecutionStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
        .EvaluatorResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorScoreResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorScoreEvidence;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .FailureAction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .OutputConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ScoreAnchor;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ScoreDirection;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ScoreScale;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorOutcome;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorReasonCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushEvaluatorResultEnvelopeProjectorTest {

    private static final String CONTENT_HASH = "c".repeat(64);
    private static final SemanticContentItem CONTENT = new SemanticContentItem(
            "row-1",
            CONTENT_HASH,
            "Sale",
            "Open the offer",
            List.of()
    );

    @Test
    void projectsExactPinnedEvaluatorIdentityAndCompletedOutcome() {
        EvaluatorBinding binding = binding(
                "CHECK_TITLE_LENGTH",
                "CONTENT_LENGTH"
        );
        Publication publication = publication(List.of(binding));
        EvaluatorRuleCode rule = rule(binding);

        List<EvaluatorResultEnvelope> result =
                PushEvaluatorResultEnvelopeProjector.project(
                        profile(publication),
                        selection(List.of(rule)),
                        execution(
                                List.of(rule),
                                List.of(completed(rule, EvaluatorOutcome.COMPLIANT))
                        )
                );

        assertThat(result).singleElement().satisfies(envelope -> {
            assertThat(envelope.evaluatorCode())
                    .isEqualTo(binding.evaluatorCode());
            assertThat(envelope.evaluatorVersionId())
                    .isEqualTo(binding.evaluatorVersionId());
            assertThat(envelope.definitionDigest())
                    .isEqualTo(binding.definitionDigest());
            assertThat(envelope.status())
                    .isEqualTo(EvaluatorResultStatus.COMPLETED);
            assertThat(envelope.score()).isEqualByComparingTo("100.000");
            assertThat(envelope.scoreContribution())
                    .isEqualByComparingTo("100.000");
            assertThat(envelope.penaltyContribution())
                    .isEqualByComparingTo("0.000");
            assertThat(envelope.safeSummaryCode())
                    .isEqualTo("RULE_COMPLIANT");
            assertThat(envelope.decisionAuthority())
                    .isEqualTo("DECISION_ELIGIBLE");
        });
    }

    @Test
    void neverAttributesOneEvaluatorResultToAnotherConfiguredEvaluator() {
        EvaluatorBinding first = binding(
                "CHECK_TITLE_LENGTH",
                "CONTENT_LENGTH"
        );
        EvaluatorBinding second = binding(
                "CHECK_SUBTITLE_LENGTH",
                "CONTENT_LENGTH"
        );
        Publication publication = publication(List.of(first, second));
        List<EvaluatorRuleCode> rules = List.of(rule(first), rule(second));

        List<EvaluatorResultEnvelope> result =
                PushEvaluatorResultEnvelopeProjector.project(
                        profile(publication),
                        selection(rules),
                        execution(
                                rules,
                                List.of(completed(
                                        rules.getFirst(),
                                        EvaluatorOutcome.COMPLIANT
                                ))
                        )
                );

        assertThat(result).extracting(EvaluatorResultEnvelope::evaluatorCode)
                .containsExactly(
                        "CHECK_TITLE_LENGTH",
                        "CHECK_SUBTITLE_LENGTH"
                );
        assertThat(result.getFirst().status())
                .isEqualTo(EvaluatorResultStatus.COMPLETED);
        assertThat(result.getFirst().score())
                .isEqualByComparingTo("100.000");
        assertThat(result.get(1).status())
                .isEqualTo(EvaluatorResultStatus.UNAVAILABLE);
        assertThat(result.get(1).safeSummaryCode())
                .isEqualTo("EVALUATOR_NOT_CALLED");
        assertThat(result.get(1).applicability())
                .isEqualTo(EvaluatorApplicability.APPLICABLE);
        assertThat(result.get(1).executionStatus())
                .isEqualTo(EvaluatorExecutionStatus.NOT_CALLED);
        assertThat(result.get(1).score()).isNull();
        assertThat(result.get(1).scoreContribution()).isNull();
    }

    @Test
    void persistsPerEvaluatorNotApplicableWithoutMaterializedModelResult() {
        EvaluatorBinding applicable = binding(
                "CHECK_PROMO",
                "GENERAL"
        );
        EvaluatorBinding notApplicable = binding(
                "CHECK_SERVICE",
                "GENERAL"
        );
        Publication publication = publication(List.of(
                applicable,
                notApplicable
        ));
        EvaluatorRuleCode applicableRule = rule(applicable);
        ConfigurableEvaluatorTaskInput call = new
                ConfigurableEvaluatorTaskInput(
                applicableRule.family(),
                "evaluator-version-1",
                List.of(item(applicableRule)),
                null,
                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
        );
        Selection mixed = new Selection(
                EvaluationApplicability.APPLICABLE,
                Set.of(
                        applicable.evaluatorCode(),
                        notApplicable.evaluatorCode()
                ),
                List.of(new FamilyExpectation(
                        applicableRule.family(),
                        List.of(applicableRule),
                        true
                )),
                List.of(call),
                Map.of(
                        applicable.evaluatorCode(),
                        EvaluationApplicability.APPLICABLE,
                        notApplicable.evaluatorCode(),
                        EvaluationApplicability.NOT_APPLICABLE
                )
        );

        List<EvaluatorResultEnvelope> result =
                PushEvaluatorResultEnvelopeProjector.project(
                        profile(publication),
                        mixed,
                        execution(
                                List.of(applicableRule),
                                List.of(completed(
                                        applicableRule,
                                        EvaluatorOutcome.COMPLIANT
                                ))
                        )
                );

        assertThat(result).hasSize(2);
        assertThat(result.getFirst().status())
                .isEqualTo(EvaluatorResultStatus.COMPLETED);
        assertThat(result.get(1).status())
                .isEqualTo(EvaluatorResultStatus.SKIPPED);
        assertThat(result.get(1).applicability())
                .isEqualTo(EvaluatorApplicability.NOT_APPLICABLE);
        assertThat(result.get(1).executionStatus())
                .isEqualTo(EvaluatorExecutionStatus.NOT_CALLED);
        assertThat(result.get(1).safeSummaryCode())
                .isEqualTo("EVALUATOR_NOT_APPLICABLE");
        assertThat(result.get(1).rawScore()).isNull();
    }

    @Test
    void appliesEqualContributionsAcrossIndependentCompletedEvaluators() {
        EvaluatorBinding first = binding(
                "CHECK_FRIENDLY_LANGUAGE",
                "BRAND_LANGUAGE"
        );
        EvaluatorBinding second = binding(
                "CHECK_CONCISE_LANGUAGE",
                "BRAND_LANGUAGE"
        );
        Publication publication = publication(List.of(first, second));
        List<EvaluatorRuleCode> rules = List.of(rule(first), rule(second));

        List<EvaluatorResultEnvelope> result =
                PushEvaluatorResultEnvelopeProjector.project(
                        profile(publication),
                        selection(rules),
                        execution(
                                rules,
                                List.of(
                                        completed(
                                                rules.getFirst(),
                                                EvaluatorOutcome.COMPLIANT
                                        ),
                                        completed(
                                                rules.get(1),
                                                EvaluatorOutcome.MINOR_DEVIATION
                                        )
                                )
                        )
                );

        assertThat(result).extracting(EvaluatorResultEnvelope::score)
                .containsExactly(
                        new BigDecimal("100.000"),
                        new BigDecimal("75.000")
                );
        assertThat(result).extracting(
                        EvaluatorResultEnvelope::scoreContribution
                )
                .containsExactly(
                        new BigDecimal("50.000"),
                        new BigDecimal("37.500")
                );
        assertThat(result).extracting(
                        EvaluatorResultEnvelope::penaltyContribution
                )
                .containsExactly(
                        new BigDecimal("0.000"),
                        new BigDecimal("12.500")
                );
    }

    @Test
    void projectsNumericScoreReasonAndEvidenceWithoutModelAuthoredStatus() {
        EvaluatorBinding binding = numericBinding(
            "CHECK_FRIENDLY_LANGUAGE",
            "BRAND_LANGUAGE"
        );
        EvaluatorRuleCode rule = rule(binding);
        ConfigurableEvaluatorScoreResult scoreResult =
            new ConfigurableEvaluatorScoreResult(
                item(rule).itemRef(),
                CONTENT_HASH,
                rule,
                new BigDecimal("0.5"),
                "The criterion is met only partially.",
                List.of(new EvaluatorScoreEvidence(
                    SemanticContentField.TITLE,
                    "Sale",
                    1
                ))
            );

        List<EvaluatorResultEnvelope> result =
            PushEvaluatorResultEnvelopeProjector.project(
                profile(publication(List.of(binding))),
                selection(List.of(rule)),
                numericExecution(List.of(rule), List.of(scoreResult))
            );

        assertThat(result).singleElement().satisfies(envelope -> {
            assertThat(envelope.resultSchemaVersion()).isEqualTo(
                EvaluatorResultEnvelope.NUMERIC_RESULT_SCHEMA_VERSION
            );
            assertThat(envelope.status())
                .isEqualTo(EvaluatorResultStatus.COMPLETED);
            assertThat(envelope.outcomeCode()).isNull();
            assertThat(envelope.rawScore()).isEqualByComparingTo("0.5");
            assertThat(envelope.score()).isEqualByComparingTo("50.000");
            assertThat(envelope.reason())
                .isEqualTo("The criterion is met only partially.");
            assertThat(envelope.evidence()).containsExactly(
                scoreResult.evidence().getFirst()
            );
            assertThat(envelope.scoreScaleVersion())
                .isEqualTo(ScoreScale.LEGACY_VERSION);
            assertThat(envelope.scoreContribution()).isNull();
            assertThat(envelope.penaltyContribution()).isNull();
            assertThat(envelope.applicability())
                .isEqualTo(EvaluatorApplicability.APPLICABLE);
            assertThat(envelope.executionStatus())
                .isEqualTo(EvaluatorExecutionStatus.COMPLETED);
        });
    }

    @Test
    void preservesTimeoutAndInvalidResponseAsDistinctTechnicalStates() {
        EvaluatorBinding binding = numericBinding(
            "CHECK_FRIENDLY_LANGUAGE",
            "BRAND_LANGUAGE"
        );
        EvaluatorRuleCode rule = rule(binding);

        var timedOut = PushEvaluatorResultEnvelopeProjector.project(
            profile(publication(List.of(binding))),
            selection(List.of(rule)),
            incompleteExecution(rule, com.svedentsov.qa.pushquality.domain
                .PushEvaluatorScoringContracts.SemanticFamilyStatus.TIMED_OUT)
        ).getFirst();
        var invalid = PushEvaluatorResultEnvelopeProjector.project(
            profile(publication(List.of(binding))),
            selection(List.of(rule)),
            incompleteExecution(rule, com.svedentsov.qa.pushquality.domain
                .PushEvaluatorScoringContracts.SemanticFamilyStatus.INVALID_OUTPUT)
        ).getFirst();

        assertThat(timedOut.score()).isNull();
        assertThat(timedOut.rawScore()).isNull();
        assertThat(timedOut.executionStatus())
            .isEqualTo(EvaluatorExecutionStatus.TIMED_OUT);
        assertThat(invalid.score()).isNull();
        assertThat(invalid.executionStatus())
            .isEqualTo(EvaluatorExecutionStatus.INVALID_RESPONSE);
        assertThat(timedOut.safeSummaryCode())
                .isEqualTo("EVALUATOR_EXECUTION_TIMED_OUT");
        assertThat(invalid.safeSummaryCode())
                .isEqualTo("EVALUATOR_OUTPUT_INVALID");
    }

    @Test
    void preservesExactFailureCodeForEveryMemberOfASharedCall() {
        EvaluatorBinding first = binding(
                "CHECK_SHARED_TITLE",
                "GENERAL"
        );
        EvaluatorBinding second = binding(
                "CHECK_SHARED_DESCRIPTION",
                "GENERAL"
        );
        List<EvaluatorRuleCode> rules = List.of(rule(first), rule(second));
        String failureCode = "SEMANTIC_REF_EVALUATOR_REASON_COEFFICIENTS_MISSING";

        List<EvaluatorResultEnvelope> result =
                PushEvaluatorResultEnvelopeProjector.project(
                        profile(publication(List.of(first, second))),
                        selection(rules),
                        failedExecution(rules, failureCode)
                );

        assertThat(result).hasSize(2);
        assertThat(result).extracting(
                        EvaluatorResultEnvelope::status
                ).containsExactly(
                        EvaluatorResultStatus.FAILED,
                        EvaluatorResultStatus.FAILED
                );
        assertThat(result).extracting(
                        EvaluatorResultEnvelope::safeSummaryCode
                ).containsExactly(failureCode, failureCode);
        assertThat(result).extracting(
                        EvaluatorResultEnvelope::executionStatus
                ).containsExactly(
                        EvaluatorExecutionStatus.INVALID_RESPONSE,
                        EvaluatorExecutionStatus.INVALID_RESPONSE
                );
    }

    @Test
    void preservesExactFailureCodeWhenReceiptUsesSecondAttemptIdentity() {
        EvaluatorBinding first = binding(
                "CHECK_RETRY_TITLE",
                "GENERAL"
        );
        EvaluatorBinding second = binding(
                "CHECK_RETRY_DESCRIPTION",
                "GENERAL"
        );
        List<EvaluatorRuleCode> rules = List.of(rule(first), rule(second));
        String failureCode = "SEMANTIC_REF_EVALUATOR_REASON_SENTENCE_FORM_REJECTED";

        List<EvaluatorResultEnvelope> result =
                PushEvaluatorResultEnvelopeProjector.project(
                        profile(publication(List.of(first, second))),
                        selection(rules),
                        failedExecution(
                                rules,
                                failureCode,
                                ReceiptIdentity.SECOND_ATTEMPT
                        )
                );

        assertThat(result).extracting(
                        EvaluatorResultEnvelope::safeSummaryCode
                ).containsExactly(failureCode, failureCode);
    }

    @Test
    void leavesGenericFailureCodeWhenReceiptHasForeignExecutionIdentity() {
        EvaluatorBinding first = binding(
                "CHECK_FOREIGN_TITLE",
                "GENERAL"
        );
        EvaluatorBinding second = binding(
                "CHECK_FOREIGN_DESCRIPTION",
                "GENERAL"
        );
        List<EvaluatorRuleCode> rules = List.of(rule(first), rule(second));
        String failureCode = "SEMANTIC_REF_EVALUATOR_REASON_SENTENCE_FORM_REJECTED";

        List<EvaluatorResultEnvelope> result =
                PushEvaluatorResultEnvelopeProjector.project(
                        profile(publication(List.of(first, second))),
                        selection(rules),
                        failedExecution(
                                rules,
                                failureCode,
                                ReceiptIdentity.FOREIGN
                        )
                );

        assertThat(result).extracting(
                        EvaluatorResultEnvelope::safeSummaryCode
                ).containsExactly(
                        "EVALUATOR_OUTPUT_INVALID",
                        "EVALUATOR_OUTPUT_INVALID"
                );
    }

    @Test
    void reusesAnExactSavedEvaluatorResultWithoutChangingItsScore() {
        EvaluatorBinding binding = binding(
            "CHECK_TITLE_LENGTH",
            "CONTENT_LENGTH"
        );
        EvaluatorRuleCode rule = rule(binding);
        EvaluatorResultEnvelope saved =
            PushEvaluatorResultEnvelopeProjector.project(
                profile(publication(List.of(binding))),
                selection(List.of(rule)),
                execution(
                    List.of(rule),
                    List.of(completed(rule, EvaluatorOutcome.COMPLIANT))
                )
            ).getFirst();

        List<EvaluatorResultEnvelope> reused =
            PushEvaluatorResultEnvelopeProjector.projectReused(
                profile(publication(List.of(binding))),
                selection(List.of(rule)),
                List.of(saved),
                "ADVISORY"
            );

        assertThat(reused).singleElement().satisfies(result -> {
            assertThat(result.status())
                .isEqualTo(EvaluatorResultStatus.COMPLETED);
            assertThat(result.score()).isEqualByComparingTo("100.000");
            assertThat(result.decisionAuthority()).isEqualTo("ADVISORY");
            assertThat(result.executionStatus())
                .isEqualTo(EvaluatorExecutionStatus.COMPLETED);
        });
    }

    @Test
    void neverCallsForAConfiguredEvaluatorThatHasNoSavedExactResult() {
        EvaluatorBinding first = binding(
            "CHECK_TITLE_LENGTH",
            "CONTENT_LENGTH"
        );
        EvaluatorBinding second = binding(
            "CHECK_SUBTITLE_LENGTH",
            "CONTENT_LENGTH"
        );
        List<EvaluatorRuleCode> rules = List.of(rule(first), rule(second));
        List<EvaluatorResultEnvelope> saved =
            PushEvaluatorResultEnvelopeProjector.project(
                profile(publication(List.of(first))),
                selection(List.of(rules.getFirst())),
                execution(
                    List.of(rules.getFirst()),
                    List.of(completed(
                        rules.getFirst(),
                        EvaluatorOutcome.COMPLIANT
                    ))
                )
            );

        List<EvaluatorResultEnvelope> reused =
            PushEvaluatorResultEnvelopeProjector.projectReused(
                profile(publication(List.of(first, second))),
                selection(rules),
                saved,
                "DECISION_ELIGIBLE"
            );

        assertThat(reused).extracting(EvaluatorResultEnvelope::status)
            .containsExactly(
                EvaluatorResultStatus.COMPLETED,
                EvaluatorResultStatus.UNAVAILABLE
            );
        assertThat(reused.get(1).safeSummaryCode())
            .isEqualTo("EVALUATOR_RESULT_NOT_AVAILABLE_FOR_PROFILE");
        assertThat(reused.get(1).executionStatus())
            .isEqualTo(EvaluatorExecutionStatus.NOT_CALLED);
    }

    private static EvaluatorBinding binding(String code, String family) {
        return new EvaluatorBinding(
                code,
                family,
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                UUID.nameUUIDFromBytes(code.getBytes(StandardCharsets.UTF_8)),
                1,
                "d".repeat(64),
                "evaluator-version-1",
                "e".repeat(64),
                com.svedentsov.qa.pushquality.domain
                        .PushEvaluatorPromptContracts.RuntimeConfiguration
                        .DEFAULT_LLM
        );
    }

    private static EvaluatorBinding numericBinding(
        String code,
        String family
    ) {
        return new EvaluatorBinding(
            code,
            family,
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            UUID.nameUUIDFromBytes(code.getBytes(StandardCharsets.UTF_8)),
            2,
            "d".repeat(64),
            "evaluator-version-2",
            "e".repeat(64),
            numericRuntime()
        );
    }

    private static RuntimeConfiguration numericRuntime() {
        List<BigDecimal> values = List.of(
            BigDecimal.ZERO,
            new BigDecimal("0.5"),
            BigDecimal.ONE
        );
        return new RuntimeConfiguration(
            RuntimeConfiguration.NUMERIC_VERSION,
            ExecutionMechanism.LLM,
            RuntimeConfiguration.DEFAULT_LLM.inputs(),
            new OutputConfiguration(
                OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                Set.of(),
                false,
                new ScoreScale(
                    ScoreScale.LEGACY_VERSION,
                    ScoreDirection.HIGHER_IS_BETTER,
                    null,
                    values,
                    List.of(
                        new ScoreAnchor(values.get(0), "Low", "Criterion is not met"),
                        new ScoreAnchor(values.get(1), "Middle", "Criterion is partly met"),
                        new ScoreAnchor(values.get(2), "High", "Criterion is fully met")
                    )
                )
            ),
            FailureAction.MARK_FAILED,
            null,
            null
        );
    }

    private static Publication publication(List<EvaluatorBinding> bindings) {
        Publication publication = mock(Publication.class);
        when(publication.bindings()).thenReturn(bindings);
        return publication;
    }

    private static ProfileRuntimeSnapshot profile(Publication publication) {
        ProfileRuntimeSnapshot profile = mock(ProfileRuntimeSnapshot.class);
        when(profile.evaluatorPublication()).thenReturn(publication);
        return profile;
    }

    private static EvaluatorRuleCode rule(EvaluatorBinding binding) {
        return EvaluatorRuleCode.of(
                binding.evaluatorCode(),
                EvaluatorRuleGroup.valueOf(binding.familyCode())
        );
    }

    private static Selection selection(List<EvaluatorRuleCode> rules) {
        EvaluatorRuleGroup family = rules.getFirst().family();
        List<ConfigurableEvaluatorTaskInput> calls = rules.stream()
                .map(rule -> new ConfigurableEvaluatorTaskInput(
                        family,
                        "evaluator-version-1",
                        List.of(item(rule)),
                        null,
                        com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                ))
                .toList();
        return new Selection(
                EvaluationApplicability.APPLICABLE,
                rules.stream().map(EvaluatorRuleCode::name)
                        .collect(java.util.stream.Collectors.toSet()),
                List.of(new FamilyExpectation(family, rules, true)),
                calls
        );
    }

    private static ConfigurableEvaluatorItem item(EvaluatorRuleCode rule) {
        return new ConfigurableEvaluatorItem(
                "evaluator-" + rule.name().toLowerCase(
                        java.util.Locale.ROOT
                ),
                CONTENT_HASH,
                rule,
                CONTENT,
                List.of(new EvidenceSpan(
                        SemanticContentField.TITLE,
                        0,
                        4,
                        "Sale"
                ))
        );
    }

    private static ConfigurableEvaluatorResult completed(
            EvaluatorRuleCode rule,
            EvaluatorOutcome outcome
    ) {
        EvaluatorReasonCode reason = switch (outcome) {
            case COMPLIANT -> EvaluatorReasonCode.RULE_COMPLIANT;
            case MINOR_DEVIATION ->
                    EvaluatorReasonCode.MINOR_DEVIATION_OBSERVED;
            default -> throw new IllegalArgumentException(
                    "unsupported test outcome"
            );
        };
        return new ConfigurableEvaluatorResult(
                item(rule).itemRef(),
                CONTENT_HASH,
                rule,
                outcome,
                reason,
                null,
                null,
                null
        );
    }

    private static EvaluationResult execution(
            List<EvaluatorRuleCode> expected,
            List<ConfigurableEvaluatorResult> results
    ) {
        EvaluatorRuleGroup family = expected.getFirst().family();
        ConfigurableEvaluatorOutput output = new ConfigurableEvaluatorOutput(
                "configurable-evaluator-v1",
                family,
                "evaluator-version-1",
                results
        );
        return new EvaluationResult(
                new SemanticEvaluation(
                        SemanticAuthority.DECISION_ELIGIBLE,
                        List.of(SemanticFamilyObservation.completed(
                                expected,
                                output
                        ))
                ),
                null,
                List.of()
        );
    }

    private static EvaluationResult numericExecution(
        List<EvaluatorRuleCode> expected,
        List<ConfigurableEvaluatorScoreResult> results
    ) {
        EvaluatorRuleGroup family = expected.getFirst().family();
        ConfigurableEvaluatorScoreOutput output =
            new ConfigurableEvaluatorScoreOutput(
                OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                family,
                "evaluator-version-2",
                results
            );
        return new EvaluationResult(
            new SemanticEvaluation(
                SemanticAuthority.DECISION_ELIGIBLE,
                List.of(SemanticFamilyObservation.completed(expected, output))
            ),
            null,
            List.of()
        );
    }

    private static EvaluationResult incompleteExecution(
        EvaluatorRuleCode rule,
        com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts
            .SemanticFamilyStatus status
    ) {
        return new EvaluationResult(
            new SemanticEvaluation(
                SemanticAuthority.DECISION_ELIGIBLE,
                List.of(new SemanticFamilyObservation(
                    rule.family(),
                    List.of(rule),
                    status,
                    null
                ))
            ),
            null,
            List.of()
        );
    }

    private static EvaluationResult failedExecution(
            List<EvaluatorRuleCode> rules,
            String failureCode
    ) {
        return failedExecution(
                rules,
                failureCode,
                ReceiptIdentity.ORIGINAL
        );
    }

    private static EvaluationResult failedExecution(
            List<EvaluatorRuleCode> rules,
            String failureCode,
            ReceiptIdentity receiptIdentity
    ) {
        ConfigurableEvaluatorTaskInput input =
                new ConfigurableEvaluatorTaskInput(
                        EvaluatorRuleGroup.GENERAL,
                        "evaluator-set:" + "a".repeat(64),
                        rules.stream().map(
                                PushEvaluatorResultEnvelopeProjectorTest::item
                        ).toList(),
                        null,
                        com.svedentsov.qa.pushquality.domain
                                .PushEvaluatorPromptContracts
                                .RuntimeConfiguration.DEFAULT_LLM
                );
        UUID executionId = UUID.randomUUID();
        CreateSemanticBatchCommand command = mock(
                CreateSemanticBatchCommand.class
        );
        when(command.taskInput()).thenReturn(input);
        PlannedCall call = mock(PlannedCall.class);
        when(call.plannedCallId()).thenReturn(executionId);
        when(call.sequence()).thenReturn(1);
        when(call.taskType()).thenReturn(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        );
        when(call.batchCommand()).thenReturn(command);
        StagePlan plan = new StagePlan(
                PushSemanticStagePlanner.VERSION,
                List.of(call),
                List.of(),
                new BudgetSnapshot(1, 1, 1, 1)
        );
        PushSemanticBatchAccess access = mock(PushSemanticBatchAccess.class);
        when(access.semanticBatchId()).thenReturn(UUID.randomUUID());
        when(access.taskType()).thenReturn(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        );
        UUID receiptExecutionId = switch (receiptIdentity) {
            case ORIGINAL -> executionId;
            case SECOND_ATTEMPT -> PushStableIds.forFact(
                    executionId,
                    PushSemanticRetryPolicy.VERSION,
                    "2"
            );
            case FOREIGN -> UUID.randomUUID();
        };
        PushSemanticStageReceipt receipt = new PushSemanticStageReceipt(
                receiptExecutionId,
                access.semanticBatchId(),
                call.taskType(),
                access,
                PushSemanticStageReceipt.Status.FAILED,
                null,
                null,
                null,
                null,
                null,
                0,
                false,
                false,
                0,
                0,
                null,
                null,
                null,
                null,
                failureCode,
                false
        );
        SemanticFamilyObservation failed = new SemanticFamilyObservation(
                EvaluatorRuleGroup.GENERAL,
                rules,
                com.svedentsov.qa.pushquality.domain
                        .PushEvaluatorScoringContracts
                        .SemanticFamilyStatus.INVALID_OUTPUT,
                null
        );
        return new EvaluationResult(
                new SemanticEvaluation(
                        SemanticAuthority.DECISION_ELIGIBLE,
                        List.of(failed)
                ),
                plan,
                List.of(receipt)
        );
    }

    private enum ReceiptIdentity {
        ORIGINAL,
        SECOND_ATTEMPT,
        FOREIGN
    }
}
