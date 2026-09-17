package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess.EvaluationSubjectType;
import com.svedentsov.qa.pushquality.application.PushSemanticPlanningBudget.BudgetRejection;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner.PlanningContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.*;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceContentState;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceMaterial;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceSource;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class PushSemanticStagePlannerTest {

    private static final Instant NOW = Instant.parse("2026-08-09T00:00:00Z");
    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-4000-8000-000000000001"
    );
    private static final UUID RUN_ID = UUID.fromString(
            "20000000-0000-4000-8000-000000000001"
    );
    private static final EvaluatorRuleGroup FAMILY =
            EvaluatorRuleGroup.valueOf("CONTENT_SHAPE");
    private final PushSemanticTaskContractRegistry contracts =
            new PushSemanticTaskContractRegistry(
                    new PushSemanticRubricRegistry(),
                    new PushSemanticOutputSchemaRegistry()
            );
    private final PushSemanticPromptEnvelopeFactory prompts =
            new PushSemanticPromptEnvelopeFactory(contracts);
    private final PushSemanticStagePlanner planner =
            new PushSemanticStagePlanner(
                    mock(PushSemanticBatchService.class),
                    prompts,
                    contracts
            );

    @Test
    void plansEveryConfiguredEvaluatorAsItsOwnOrderedRequest() {
        SemanticContentItem content = content();
        ConfigurableEvaluatorTaskInput title = evaluator(
                content,
                "QUALITY_TITLE_LENGTH",
                "evaluator-version-7",
                "1".repeat(64)
        );
        ConfigurableEvaluatorTaskInput description = evaluator(
                content,
                "QUALITY_DESCRIPTION_LENGTH",
                "evaluator-version-11",
                "2".repeat(64)
        );

        var plan = planner.planConfigurableEvaluatorStages(
                context(List.of("QUALITY_TITLE_LENGTH", "QUALITY_DESCRIPTION_LENGTH"), title, description),
                content,
                List.of(description, title),
                PushSemanticPlanningBudget.startAt(NOW),
                NOW
        );

        assertThat(plan.unprocessed()).isEmpty();
        assertThat(plan.calls()).hasSize(2)
                .allSatisfy(call -> {
                    assertThat(call.taskType()).isEqualTo(
                            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
                    );
                    assertThat(call.dependency()).isEqualTo(
                            PushSemanticStagePlanner.StageDependency
                                    .CONFIGURABLE_EVALUATOR_CHECK
                    );
                    ConfigurableEvaluatorTaskInput input =
                            (ConfigurableEvaluatorTaskInput)
                                    call.batchCommand().taskInput();
                    assertThat(input.items()).hasSize(1);
                    assertThat(call.batchCommand().versions())
                            .satisfies(value -> {
                                assertThat(value.withoutResolvedInferenceManifest())
                                    .isEqualTo(versions());
                                assertThat(value.resolvedInferenceManifest())
                                    .isNotNull();
                            });
                });
        assertThat(plan.calls()).extracting(call ->
                        ((ConfigurableEvaluatorTaskInput)
                                call.batchCommand().taskInput())
                                .items().getFirst().ruleCode().name())
                .containsExactly(
                        "QUALITY_DESCRIPTION_LENGTH",
                        "QUALITY_TITLE_LENGTH"
                );
        assertThat(plan.calls()).extracting(call ->
                        ((ConfigurableEvaluatorTaskInput)
                                call.batchCommand().taskInput())
                                .evaluatorVersion())
                .containsExactly("evaluator-version-11", "evaluator-version-7");
        assertThat(plan.budgetSnapshot().configurableEvaluatorCalls())
                .isEqualTo(2);
    }

    @Test
    void plansNumericEvaluatorWithCampaignContextAndExactReference() {
        UUID referenceVersionId = UUID.fromString(
                "c9a5dcbb-fbfd-4a53-ab08-afdd740cc814"
        );
        SemanticContentItem content = new SemanticContentItem(
                "row-1",
                "a".repeat(64),
                "Да пребудет с вами вкус",
                "Новая пицца уже в приложении.",
                List.of(),
                List.of(),
                "{\"contextVersion\":\"pcqg-e11-rc-v1\","
                        + "\"publishedCountLast7d\":1,"
                        + "\"proposedTotalInSevenDays\":2}"
        );
        RuntimeConfiguration runtime = new RuntimeConfiguration(
                RuntimeConfiguration.NUMERIC_VERSION,
                ExecutionMechanism.LLM,
                List.of(
                        new InputVariable("title", InputSource.TITLE, true),
                        new InputVariable(
                                "description", InputSource.DESCRIPTION, true
                        ),
                        new InputVariable(
                                "campaign_context",
                                InputSource.CAMPAIGN_CONTEXT,
                                true
                        ),
                        new InputVariable(
                                "reference_editorial_lexicon",
                                InputSource.PROJECT_REFERENCE,
                                true,
                                ReferenceType.EDITORIAL_LEXICON,
                                referenceVersionId
                        )
                ),
                new OutputConfiguration(
                        OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                        Set.of(),
                        true,
                        new ScoreScale(
                                ScoreScale.CURRENT_VERSION,
                                ScoreDirection.HIGHER_IS_BETTER,
                                ScoreScaleMode.CONTINUOUS,
                                List.of(),
                                List.of(
                                        new ScoreAnchor(
                                                BigDecimal.ZERO,
                                                "Не соответствует",
                                                "Четыре и более культурных пуша за семь дней."
                                        ),
                                        new ScoreAnchor(
                                                new BigDecimal("0.5"),
                                                "Частично соответствует",
                                                "Три культурных пуша за семь дней."
                                        ),
                                        new ScoreAnchor(
                                                BigDecimal.ONE,
                                                "Полностью соответствует",
                                                "Один или два культурных пуша за семь дней."
                                        )
                                )
                        )
                ),
                FailureAction.MARK_FAILED,
                null,
                null
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                content.itemRef(),
                content.contentHash(),
                EvaluatorRuleCode.of(
                        "TOV_CULTURAL_REFERENCE_FREQUENCY", FAMILY
                ),
                content,
                List.of(new EvidenceSpan(
                        SemanticContentField.TITLE,
                        0,
                        content.title().codePointCount(0, content.title().length()),
                        content.title()
                )),
                List.of(new EvaluatorReferenceMaterial(
                        ReferenceType.EDITORIAL_LEXICON,
                        null,
                        null,
                        EvaluatorReferenceSource.PROJECT,
                        referenceVersionId.toString(),
                        "e".repeat(64),
                        EvaluatorReferenceContentState.AVAILABLE,
                        0,
                        0,
                        false,
                        List.of()
                ))
        );
        ConfigurableEvaluatorTaskInput input =
                new ConfigurableEvaluatorTaskInput(
                        FAMILY,
                        "evaluator-version:fa2c9f3b-7ec7-449e-a2ef-57603a83eefa:14",
                        List.of(item),
                        "4".repeat(64),
                        runtime
                );

        var plan = planner.planConfigurableEvaluatorStages(
                context(List.of("TOV_CULTURAL_REFERENCE_FREQUENCY"), input),
                content,
                List.of(input),
                PushSemanticPlanningBudget.startAt(NOW),
                NOW
        );

        assertThat(plan.calls()).hasSize(1);
        assertThat(plan.unprocessed()).isEmpty();
        assertThat(prompts.planningProjection(input).userMessage())
                .contains("pcqg-e11-rc-v1", "proposedTotalInSevenDays");
    }

    @Test
    void reservesTheFullPromptLimitWithoutEmbeddingOrInventingAPrompt() {
        ConfigurableEvaluatorTaskInput input = evaluator(
                content(),
                "QUALITY_TITLE_LENGTH",
                "evaluator-version-7",
                "1".repeat(64)
        );

        var projection = prompts.planningProjection(input);
        var estimate = planner.tokenEstimate(
                context(List.of("QUALITY_TITLE_LENGTH"), input),
                input
        );

        assertThat(projection.userMessage())
                .contains(
                        "Short title",
                        "Description"
                )
                .doesNotContain(
                        "QUALITY_TITLE_LENGTH",
                        "evaluator-version-7",
                        "evidenceIndex",
                        "serverContract",
                        "untrustedData",
                        "systemMessage",
                        "rawPrompt",
                        "hidden prompt"
                );
        assertThat(projection.toString())
                .contains("userMessage=[REDACTED]")
                .doesNotContain("Short title");
        assertThat(estimate.systemTokens()).isZero();
        assertThat(estimate.profilePromptTokens()).isEqualTo(
                PushSemanticStagePlanner
                        .CONFIGURABLE_EVALUATOR_PROMPT_TOKEN_RESERVE
        );
        assertThat(estimate.inputTokens()).isEqualTo(
                estimate.chatTemplateTokens()
                        + estimate.userTokens()
                        + estimate.responseSchemaTokens()
                        + estimate.profilePromptTokens()
        );
        assertThat(estimate.totalTokens()).isLessThanOrEqualTo(
                PushSemanticStagePlanner.CONFIGURABLE_EVALUATOR_CONTEXT_TOKENS
        );
        assertThatThrownBy(() -> prompts.create(
                UUID.fromString("30000000-0000-4000-8000-000000000001"),
                input,
                null
        )).isInstanceOf(NullPointerException.class)
                .hasMessage("profileInstruction");
    }

    @Test
    void rejectsSeveralEvaluatorRulesInsideOneModelRequest() {
        SemanticContentItem content = content();
        ConfigurableEvaluatorTaskInput grouped =
                new ConfigurableEvaluatorTaskInput(
                        FAMILY,
                        "evaluator-set-version",
                        List.of(
                                evaluatorItem(
                                        content,
                                        "row-title",
                                        "QUALITY_TITLE_LENGTH"
                                ),
                                evaluatorItem(
                                        content,
                                        "row-description",
                                        "QUALITY_DESCRIPTION_LENGTH"
                                )
                        ),
                        null,
                        com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
                );

        assertThatThrownBy(() -> planner.planConfigurableEvaluatorStages(
                context(List.of("QUALITY_TITLE_LENGTH", "QUALITY_DESCRIPTION_LENGTH")),
                content,
                List.of(grouped),
                PushSemanticPlanningBudget.startAt(NOW),
                NOW
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("One evaluator call must contain exactly one rule");
    }

    @Test
    void acceptsExactSharedEvaluatorSetWithDeterministicRuleOrder() {
        SemanticContentItem content = content();
        String setDigest = "7".repeat(64);
        ConfigurableEvaluatorTaskInput grouped =
                new ConfigurableEvaluatorTaskInput(
                        FAMILY,
                        "evaluator-set:" + setDigest,
                        List.of(
                                evaluatorItem(
                                        content,
                                        "row-title",
                                        "QUALITY_TITLE_LENGTH"
                                ),
                                evaluatorItem(
                                        content,
                                        "row-description",
                                        "QUALITY_DESCRIPTION_LENGTH"
                                )
                        ),
                        setDigest,
                        RuntimeConfiguration.DEFAULT_LLM
                );

        var plan = planner.planConfigurableEvaluatorStages(
                context(List.of(
                        "QUALITY_TITLE_LENGTH",
                        "QUALITY_DESCRIPTION_LENGTH"
                ), grouped),
                content,
                List.of(grouped),
                PushSemanticPlanningBudget.startAt(NOW),
                NOW
        );

        assertThat(plan.calls()).singleElement().satisfies(call -> {
            ConfigurableEvaluatorTaskInput planned =
                    (ConfigurableEvaluatorTaskInput)
                            call.batchCommand().taskInput();
            assertThat(planned.evaluatorVersion()).isEqualTo(
                    "evaluator-set:" + setDigest
            );
            assertThat(call.maxOutputTokens()).isEqualTo(ModelConfiguration.DEFAULT.maxOutputTokens());
            assertThat(plan.budgetSnapshot().runTokens()).isEqualTo(call.reservedTokens());
            assertThat(plan.budgetSnapshot().runCalls()).isEqualTo(1);
            assertThat(planned.items()).extracting(item ->
                    item.ruleCode().name()).containsExactly(
                    "QUALITY_DESCRIPTION_LENGTH",
                    "QUALITY_TITLE_LENGTH"
            );
        });
    }

    @Test
    void enforcesConfigurableCallAndWallTimeBudgetsAtomically() {
        PushSemanticPlanningBudget budget =
                PushSemanticPlanningBudget.startAt(NOW);
        for (int index = 0;
             index < PushSemanticPlanningBudget
                     .MAX_CONFIGURABLE_EVALUATOR_CALLS_PER_ROW;
             index++) {
            assertThat(budget.tryReserve(
                    SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                    Set.of("row-1"),
                    1,
                    1,
                    NOW
            ).accepted()).isTrue();
        }
        assertThat(budget.tryReserve(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                Set.of("row-1"),
                1,
                1,
                NOW
        ).rejection()).isEqualTo(
                BudgetRejection.CONFIGURABLE_EVALUATOR_CALL_BUDGET_EXHAUSTED
        );
        assertThat(budget.snapshot().configurableEvaluatorCalls()).isEqualTo(
                PushSemanticPlanningBudget
                        .MAX_CONFIGURABLE_EVALUATOR_CALLS_PER_ROW
        );

        assertThat(PushSemanticPlanningBudget.startAt(NOW).tryReserve(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                Set.of("row-1"),
                1,
                1,
                NOW.plus(PushSemanticPlanningBudget.MAX_WALL_TIME)
                        .plus(1, ChronoUnit.MILLIS)
        ).rejection()).isEqualTo(BudgetRejection.WALL_TIME_EXHAUSTED);
    }

    @ParameterizedTest
    @ValueSource(ints = {1024, 12288, 16384})
    void reservesTheSameVersionOwnedLimitAsTheProviderRequest(int limit) {
        var input = evaluator(content(), "QUALITY_TITLE_LENGTH",
                "evaluator-version-7", "1".repeat(64));
        var model = new ModelConfiguration(new BigDecimal("0.3"), limit);
        var inference = PushSemanticResolvedInferenceManifest.resolve(input.taskType(), model);
        var context = context(List.of("QUALITY_TITLE_LENGTH"), input)
                .withResolvedInference(Map.of(input.evaluatorVersion(), inference));

        var plan = planner.planConfigurableEvaluatorStages(context, content(),
                List.of(input), PushSemanticPlanningBudget.startAt(NOW), NOW);

        assertThat(plan.unprocessed()).isEmpty();
        assertThat(planner.tokenEstimate(context, input).outputTokens()).isEqualTo(limit);
        assertThat(plan.calls()).singleElement().satisfies(call -> {
            assertThat(call.maxOutputTokens()).isEqualTo(inference.maxOutputTokens());
            assertThat(call.reservedTokens()).isEqualTo((long) call.estimatedInputTokens() + limit);
            assertThat(plan.budgetSnapshot().runTokens()).isEqualTo(call.reservedTokens());
        });
    }

    @Test
    void rejectsAReservationThatWouldFitOnlyWithTheOldDefaultOutputLimit() {
        var input = evaluator(content(), "QUALITY_TITLE_LENGTH",
                "evaluator-version-7", "1".repeat(64));
        var inference = PushSemanticResolvedInferenceManifest.resolve(input.taskType(),
                new ModelConfiguration(BigDecimal.ZERO, 12288));
        var context = context(List.of("QUALITY_TITLE_LENGTH"), input)
                .withResolvedInference(Map.of(input.evaluatorVersion(), inference));
        var budget = PushSemanticPlanningBudget.forProfileRun(NOW, 1, 1);
        long remaining = (long) planner.tokenEstimate(context, input).inputTokens()
                + PushSemanticTaskRuntimePolicy.outputTokens(input.taskType());
        int alreadySpent = Math.toIntExact(
                PushSemanticPlanningBudget.runLimits(1, 1).tokens() - remaining);
        assertThat(budget.tryReserve(input.taskType(), Set.of(content().itemRef()),
                alreadySpent - 1, 1, NOW).accepted()).isTrue();
        var before = budget.snapshot();

        var plan = planner.planConfigurableEvaluatorStages(context, content(),
                List.of(input), budget, NOW);

        assertThat(plan.calls()).isEmpty();
        assertThat(plan.unprocessed()).singleElement().satisfies(item ->
                assertThat(item.reason()).isEqualTo(
                        PushSemanticStagePlanner.PlanningRejection.RUN_TOKEN_BUDGET_EXHAUSTED));
        assertThat(budget.snapshot()).isEqualTo(before);
    }

    @Test
    void rejectsContextOverflowUsingTheVersionLimitBeforeReservingAnything() {
        var content = new SemanticContentItem("row-1", "a".repeat(64),
                "Short " + "word ".repeat(6400).trim(), "word ".repeat(5000).trim(), List.of());
        var input = evaluator(content, "QUALITY_TITLE_LENGTH",
                "evaluator-version-7", "1".repeat(64));
        var inference = PushSemanticResolvedInferenceManifest.resolve(input.taskType(),
                new ModelConfiguration(BigDecimal.ZERO, 16384));
        var context = context(List.of("QUALITY_TITLE_LENGTH"), input)
                .withResolvedInference(Map.of(input.evaluatorVersion(), inference));
        var estimate = planner.tokenEstimate(context, input);
        int window = inference.options().numContextTokens();
        assertThat(estimate.inputTokens() + PushSemanticTaskRuntimePolicy.outputTokens(input.taskType()))
                .isLessThanOrEqualTo(window);
        assertThat(estimate.totalTokens()).isGreaterThan(window);
        var budget = PushSemanticPlanningBudget.startAt(NOW);
        var before = budget.snapshot();

        var plan = planner.planConfigurableEvaluatorStages(context, content,
                List.of(input), budget, NOW);

        assertThat(plan.calls()).isEmpty();
        assertThat(plan.unprocessed()).singleElement().satisfies(item ->
                assertThat(item.reason()).isEqualTo(
                        PushSemanticStagePlanner.PlanningRejection.CONTEXT_LIMIT_EXCEEDED));
        assertThat(budget.snapshot()).isEqualTo(before);
    }

    @Test
    void missingWrongVersionOrWrongTaskManifestNeverFallsBackToDefaults() {
        var input = evaluator(content(), "QUALITY_TITLE_LENGTH",
                "evaluator-version-7", "1".repeat(64));
        var exact = PushSemanticResolvedInferenceManifest.resolve(input.taskType(), ModelConfiguration.DEFAULT);
        var wrongTask = PushSemanticResolvedInferenceManifest.resolve(
                SemanticTaskType.CLAIM_EXTRACT, ModelConfiguration.DEFAULT);
        for (Map<String, PushSemanticResolvedInferenceManifest.Manifest> inference : List.of(
                Map.<String, PushSemanticResolvedInferenceManifest.Manifest>of(),
                Map.of("evaluator-version-8", exact),
                Map.of(input.evaluatorVersion(), wrongTask))) {
            var context = context(List.of("QUALITY_TITLE_LENGTH"), input)
                    .withResolvedInference(inference);
            var budget = PushSemanticPlanningBudget.startAt(NOW);
            var before = budget.snapshot();
            assertThatThrownBy(() -> planner.planConfigurableEvaluatorStages(context,
                    content(), List.of(input), budget, NOW))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("Exact evaluator inference is unavailable for planning");
            assertThat(budget.snapshot()).isEqualTo(before);
        }
    }

    @Test
    void plannedCallIdentityIncludesTheResolvedInferenceManifest() {
        var input = evaluator(content(), "QUALITY_TITLE_LENGTH",
                "evaluator-version-7", "1".repeat(64));
        var low = context(List.of("QUALITY_TITLE_LENGTH"), input);
        var high = low.withResolvedInference(Map.of(input.evaluatorVersion(),
                PushSemanticResolvedInferenceManifest.resolve(input.taskType(),
                        new ModelConfiguration(BigDecimal.ZERO, 12288))));
        var baseline = planner.planConfigurableEvaluatorStages(low, content(),
                List.of(input), PushSemanticPlanningBudget.startAt(NOW), NOW);
        var changed = planner.planConfigurableEvaluatorStages(high, content(),
                List.of(input), PushSemanticPlanningBudget.startAt(NOW), NOW);
        var repeated = planner.planConfigurableEvaluatorStages(high, content(),
                List.of(input), PushSemanticPlanningBudget.startAt(NOW), NOW);
        assertThat(changed.calls().getFirst().plannedCallId())
                .isNotEqualTo(baseline.calls().getFirst().plannedCallId())
                .isEqualTo(repeated.calls().getFirst().plannedCallId());
    }

    @Test
    void observedProfilePlansAnApplicableSubsetWithoutChangingFrozenModelPins() {
        var input = evaluator(content(), "QUALITY_TITLE_LENGTH", "evaluator-version-7", "1".repeat(64));
        var exact = observed(ModelConfiguration.DEFAULT);
        var other = observed(new ModelConfiguration(new BigDecimal("0.4"), 12288));
        var frozen = Map.of(input.evaluatorVersion(), exact, "evaluator-version-11", other);
        var context = observedContext(input, frozen, Map.of(input.evaluatorVersion(), exact),
            PushProfileSemanticVersionPins.fingerprint(frozen));
        var plan = planner.planConfigurableEvaluatorStages(context, content(), List.of(input),
            PushSemanticPlanningBudget.startAt(NOW), NOW);
        assertThat(plan.calls().size()).isEqualTo(1);
        var pins = plan.calls().getFirst().batchCommand().versions();
        assertThat(pins.resolvedInferenceManifest().manifestDigest()).isEqualTo(exact.manifestDigest());
        assertThat(pins.modelCapabilityProfileVersion()).isEqualTo(exact.runtimeObservation().observationVersion());
        assertThat(pins.modelFingerprint()).isEqualTo(exact.runtimeObservation().fingerprint());
        assertThat(pins.resolvedFrom(context.taskVersions().get(input.taskType()))).isTrue();
        assertThat(context.taskVersions().get(input.taskType()).modelFingerprint())
            .isEqualTo(PushProfileSemanticVersionPins.fingerprint(frozen));
    }

    @Test
    void observedProfileRejectsMissingChangedOrUnobservedFrozenModelsBeforeBudgetReservation() {
        var input = evaluator(content(), "QUALITY_TITLE_LENGTH", "evaluator-version-7", "1".repeat(64));
        var exact = observed(ModelConfiguration.DEFAULT);
        var frozen = Map.of(input.evaluatorVersion(), exact);
        var hash = PushProfileSemanticVersionPins.fingerprint(frozen);
        var different = observed(new ModelConfiguration(new BigDecimal("0.5"), 12288));
        var unobserved = Map.of(input.evaluatorVersion(), PushSemanticResolvedInferenceManifest.resolve(input.taskType(), ModelConfiguration.DEFAULT));
        var contexts = List.of(
            observedContext(input, Map.of(), frozen, hash),
            observedContext(input, frozen, frozen, "0".repeat(64)),
            observedContext(input, frozen, Map.of(input.evaluatorVersion(), different), hash),
            observedContext(input, unobserved, unobserved, PushProfileSemanticVersionPins.fingerprint(unobserved)));
        for (var context : contexts) {
            var budget = PushSemanticPlanningBudget.startAt(NOW);
            var before = budget.snapshot();
            assertThatThrownBy(() -> planner.planConfigurableEvaluatorStages(context, content(), List.of(input), budget, NOW))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("semantic planner versions are not canonical");
            assertThat(budget.snapshot()).isEqualTo(before);
        }
    }

    private PlanningContext observedContext(ConfigurableEvaluatorTaskInput input,
        Map<String, PushSemanticResolvedInferenceManifest.Manifest> frozen,
        Map<String, PushSemanticResolvedInferenceManifest.Manifest> selected, String fingerprint) {
        var base = context(List.of("QUALITY_TITLE_LENGTH", "QUALITY_DESCRIPTION_LENGTH"), input);
        var version = versions();
        var observed = new PushSemanticBatchVersions(version.evaluationProfileVersion(), version.promptVersion(),
            version.promptDigest(), version.rubricVersion(), version.rubricDigest(), version.outputSchemaVersion(),
            version.outputSchemaDigest(), PushProfileSemanticVersionPins.PROFILE_VERSION, fingerprint,
            version.sanitizerVersion(), version.referenceSnapshotVersion(), null);
        return new PlanningContext(base.projectId(), base.runId(), base.evaluationSubjectType(), base.evaluationSubjectId(),
            base.configFingerprint(), Map.of(input.taskType(), observed), base.retentionDeadline(), base.evaluatorPlan(),
            selected, null, frozen);
    }

    private static PushSemanticResolvedInferenceManifest.Manifest observed(ModelConfiguration configuration) {
        var configured = PushSemanticResolvedInferenceManifest.resolve(SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE, configuration);
        var observation = new PushSemanticResolvedInferenceManifest.RuntimeObservation(
            PushSemanticResolvedInferenceManifest.RUNTIME_OBSERVATION_VERSION, "test-runtime-v1", configured.modelName(),
            "d".repeat(64), "test-family", "20b", "Q4", 131072, Set.of("completion"), null);
        return new PushSemanticResolvedInferenceManifest.Manifest(PushSemanticResolvedInferenceManifest.OBSERVED_VERSION,
            configured.runtimePolicyVersion(), configured.taskType(), configured.provider(), configured.modelName(),
            configured.modelSource(), configured.projectDefaultModelRevision(), configured.projectDefaultModelRevisionStatus(),
            configured.maxOutputTokens(), configured.options(), configured.providerTimeoutPolicyMillis(),
            configured.structuredOutputMode(), configured.toolsEnabled(), configured.streamEnabled(), observation, null);
    }

    private PlanningContext context(
            List<String> evaluatorCodes,
            ConfigurableEvaluatorTaskInput... inputs
    ) {
        List<EvaluatorBinding> bindings = evaluatorCodes.stream()
                .map(this::binding)
                .toList();
        return new PlanningContext(
                PROJECT_ID,
                RUN_ID,
                EvaluationSubjectType.BATCH_RUN,
                RUN_ID,
                "c".repeat(64),
                Map.of(
                        SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                        versions()
                ),
                NOW.plus(1, ChronoUnit.DAYS),
                PushEvaluatorExecutionPlan.compileBindings(bindings),
                java.util.Arrays.stream(inputs).collect(java.util.stream.Collectors.toMap(
                        ConfigurableEvaluatorTaskInput::evaluatorVersion,
                        value -> PushSemanticResolvedInferenceManifest.resolve(
                                value.taskType(), ModelConfiguration.DEFAULT
                        )
                )),
                null,
                Map.of()
        );
    }

    private EvaluatorBinding binding(String evaluatorCode) {
        return new EvaluatorBinding(
                evaluatorCode,
                FAMILY.name(),
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                UUID.nameUUIDFromBytes(evaluatorCode.getBytes(
                        java.nio.charset.StandardCharsets.UTF_8
                )),
                1,
                "d".repeat(64),
                "prompt-v1",
                "e".repeat(64),
                RuntimeConfiguration.DEFAULT_LLM
        );
    }

    private PushSemanticBatchVersions versions() {
        var contract = contracts.require(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        );
        return new PushSemanticBatchVersions(
                "profile:40000000-0000-4000-8000-000000000001:v1",
                "evaluator-set:" + "f".repeat(64),
                "e".repeat(64),
                contract.rubric().rubricVersion(),
                contract.rubric().rubricDigest(),
                contract.outputSchema().outputContractVersion(),
                contract.outputSchema().schemaDigest(),
                "gpt-oss-20b-local-v1",
                "9".repeat(64),
                PushSemanticBatchSanitizer.VERSION,
                "project-references-v1",
                null
        );
    }

    private static ConfigurableEvaluatorTaskInput evaluator(
            SemanticContentItem content,
            String evaluatorCode,
            String evaluatorVersion,
            String promptDigest
    ) {
        return new ConfigurableEvaluatorTaskInput(
                FAMILY,
                evaluatorVersion,
                List.of(evaluatorItem(content, content.itemRef(), evaluatorCode)),
                promptDigest,
                RuntimeConfiguration.DEFAULT_LLM
        );
    }

    private static ConfigurableEvaluatorItem evaluatorItem(
            SemanticContentItem content,
            String itemRef,
            String evaluatorCode
    ) {
        return new ConfigurableEvaluatorItem(
                itemRef,
                content.contentHash(),
                EvaluatorRuleCode.of(evaluatorCode, FAMILY),
                content,
                List.of(new EvidenceSpan(
                        SemanticContentField.TITLE,
                        0,
                        5,
                        "Short"
                ))
        );
    }

    private static SemanticContentItem content() {
        return new SemanticContentItem(
                "row-1",
                "a".repeat(64),
                "Short title",
                "Description",
                List.of()
        );
    }
}
