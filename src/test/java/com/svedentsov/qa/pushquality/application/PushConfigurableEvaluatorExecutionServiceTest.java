package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushConfigurableEvaluatorExecutionContext
        .EvaluationCommand;
import com.svedentsov.qa.pushquality.application.PushSemanticStageReceipt
        .Status;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner
        .MaterializedStagePlan;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner
        .PlannedCall;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner
        .StagePlan;
import com.svedentsov.qa.pushquality.application.PushConfigurableEvaluatorSelector
        .FamilyExpectation;
import com.svedentsov.qa.pushquality.application.PushConfigurableEvaluatorSelector
        .Selection;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts
        .EvaluationApplicability;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts
        .SemanticFamilyStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .FailureAction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .SemanticCachePolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushConfigurableEvaluatorExecutionServiceTest {

    private final PushSemanticStagePlanner planner =
            mock(PushSemanticStagePlanner.class);
    private final PushSemanticStageAttemptExecutor attempts =
            mock(PushSemanticStageAttemptExecutor.class);
    private final PushSemanticStageResultReadPort results =
            mock(PushSemanticStageResultReadPort.class);
    private final PushEvaluatorProgressProjectionPort progress =
            mock(PushEvaluatorProgressProjectionPort.class);
    private final PushConfigurableEvaluatorSharedCallPlanner shared =
            mock(PushConfigurableEvaluatorSharedCallPlanner.class);
    private final PushConfigurableEvaluatorExecutionService service =
            new PushConfigurableEvaluatorExecutionService(
                    planner,
                    attempts,
                    results,
                    mock(PushSemanticOutputValidator.class),
                    mock(PushEvidenceGroundingValidator.class),
                    new PushConfigurableEvaluatorDeterministicEngine(),
                    shared,
                    progress
            );

    private EvaluationCommand command;
    private Selection selection;
    private ConfigurableEvaluatorTaskInput input;

    @BeforeEach
    void setUp() {
        when(progress.project(any(), any(), any(), any()))
                .thenReturn(Mono.empty());
        when(shared.plan(any(), any())).thenAnswer(invocation ->
                Mono.just(sharedPlan(invocation.getArgument(1)))
        );
        SemanticContentItem content = new SemanticContentItem(
                "row-1",
                "1".repeat(64),
                "Скидка",
                "Проверьте выгодное предложение",
                List.of(),
                List.of()
        );
        EvaluatorRuleGroup group = EvaluatorRuleGroup.valueOf("STYLE");
        EvaluatorRuleCode rule = EvaluatorRuleCode.of(
                "CHECK_SIMPLE_LANGUAGE",
                group
        );
        input = new ConfigurableEvaluatorTaskInput(
                group,
                "configured-evaluator-v1",
                List.of(new ConfigurableEvaluatorItem(
                        "check-simple-language",
                        content.contentHash(),
                        rule,
                        content,
                        List.of(new EvidenceSpan(
                                SemanticContentField.TITLE,
                                0,
                                6,
                                "Скидка"
                        ))
                )),
                null,
                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
        );
        selection = new Selection(
                EvaluationApplicability.APPLICABLE,
                java.util.Set.of(rule.name()),
                List.of(new FamilyExpectation(
                        group,
                        List.of(rule),
                        true
                )),
                List.of(input)
        );
        command = command(content, List.of(rule.name()));
    }

    @Test
    void budgetRejectionIsExplicitNotCalledAndNeverReadsOutput() {
        StagePlan rejected = new StagePlan(
                PushSemanticStagePlanner.VERSION,
                List.of(),
                List.of(),
                new PushSemanticPlanningBudget.BudgetSnapshot(
                        27,
                        97_536,
                        1,
                        8
                )
        );
        when(planner.planConfigurableEvaluatorStages(
                any(),
                any(),
                any(),
                any(),
                any()
        )).thenReturn(rejected);

        var evaluation = service.evaluate(
                command,
                selection,
                PushSemanticPlanningBudget.startAt(Instant.now())
        ).block();

        assertThat(evaluation).isNotNull();
        assertThat(evaluation.semantic().families()).singleElement()
                .satisfies(family -> {
                    assertThat(family.status())
                            .isEqualTo(SemanticFamilyStatus.NOT_CALLED);
                    assertThat(family.ruleStatuses().values())
                            .containsOnly(
                                    SemanticFamilyStatus.NOT_CALLED
                            );
                });
        verify(planner, never()).materialize(any());
        verify(results, never()).read(any(), any(), any(), any(), any());
    }

    @Test
    void deterministicCheckBypassesPlannerMaterializationAndProvider() {
        ConfigurableEvaluatorTaskInput deterministicInput =
                new ConfigurableEvaluatorTaskInput(
                        input.evaluatorGroup(),
                        input.evaluatorVersion(),
                        input.items(),
                        null,
                        RuntimeConfiguration.DEFAULT_DETERMINISTIC
                );
        Selection deterministicSelection = new Selection(
                selection.applicability(),
                selection.enabledRuleCodes(),
                selection.expectations(),
                List.of(deterministicInput)
        );
        StagePlan empty = new StagePlan(
                PushSemanticStagePlanner.VERSION,
                List.of(),
                List.of(),
                new PushSemanticPlanningBudget.BudgetSnapshot(0, 0, 0, 0)
        );
        when(planner.planConfigurableEvaluatorStages(
                any(),
                any(),
                argThat(List::isEmpty),
                any(),
                any()
        )).thenReturn(empty);

        var evaluation = service.evaluate(
                command,
                deterministicSelection,
                PushSemanticPlanningBudget.startAt(Instant.now())
        ).block();

        assertThat(evaluation).isNotNull();
        assertThat(evaluation.semantic().families()).singleElement()
                .satisfies(family -> {
                    assertThat(family.status())
                            .isEqualTo(SemanticFamilyStatus.COMPLETED);
                    assertThat(family.outputs()).singleElement()
                            .isInstanceOfSatisfying(
                                    ConfigurableEvaluatorScoreOutput.class,
                                    output -> assertThat(
                                            output.results().getFirst()
                                                    .score()
                                    ).isEqualByComparingTo("1")
                            );
                });
        verify(planner, never()).materialize(any());
        verify(attempts, never()).execute(any(), any(), any());
        verify(results, never()).read(any(), any(), any(), any(), any());
        verify(progress).project(
                eq(command.projectId()),
                eq(command.runId()),
                eq(command.rowEvaluationId()),
                any(ConfigurableEvaluatorScoreOutput.class)
        );
    }

    @Test
    void preservesMoreThanEightIndependentResultsInOneFamily() {
        EvaluatorRuleGroup group = EvaluatorRuleGroup.valueOf("STYLE");
        SemanticContentItem content = input.items().getFirst().content();
        List<EvidenceSpan> windows = input.items().getFirst()
                .evidenceWindows();
        List<EvaluatorRuleCode> rules = java.util.stream.IntStream
                .rangeClosed(1, 9)
                .mapToObj(index -> EvaluatorRuleCode.of(
                        "CHECK_STYLE_%02d".formatted(index),
                        group
                ))
                .toList();
        List<ConfigurableEvaluatorTaskInput> calls = rules.stream()
                .map(rule -> new ConfigurableEvaluatorTaskInput(
                        group,
                        "configured-evaluator-v" + rule.name(),
                        List.of(new ConfigurableEvaluatorItem(
                                "item-" + rule.name().toLowerCase(),
                                content.contentHash(),
                                rule,
                                content,
                                windows
                        )),
                        null,
                        RuntimeConfiguration.DEFAULT_DETERMINISTIC
                ))
                .toList();
        Selection manyChecks = new Selection(
                EvaluationApplicability.APPLICABLE,
                rules.stream().map(EvaluatorRuleCode::name)
                        .collect(java.util.stream.Collectors.toSet()),
                List.of(new FamilyExpectation(group, rules, true)),
                calls
        );
        StagePlan empty = new StagePlan(
                PushSemanticStagePlanner.VERSION,
                List.of(),
                List.of(),
                new PushSemanticPlanningBudget.BudgetSnapshot(0, 0, 0, 0)
        );
        when(planner.planConfigurableEvaluatorStages(
                any(),
                any(),
                argThat(List::isEmpty),
                any(),
                any()
        )).thenReturn(empty);

        var evaluation = service.evaluate(
                command(
                        content,
                        rules.stream().map(EvaluatorRuleCode::name).toList()
                ),
                manyChecks,
                PushSemanticPlanningBudget.startAt(Instant.now())
        ).block();

        assertThat(evaluation).isNotNull();
        assertThat(evaluation.semantic().families()).singleElement()
                .satisfies(family -> {
                    assertThat(family.status())
                            .isEqualTo(SemanticFamilyStatus.COMPLETED);
                    assertThat(family.outputs()).hasSize(9);
                    assertThat(family.outputs()).allSatisfy(output ->
                            assertThat(output.resultRuleCodes())
                                    .hasSize(1));
                    assertThat(family.outputs().stream()
                            .flatMap(output -> output.resultRuleCodes().stream()))
                            .containsExactlyElementsOf(rules);
                });
        verify(planner, never()).materialize(any());
        verify(attempts, never()).execute(any(), any(), any());
        verify(results, never()).read(any(), any(), any(), any(), any());
    }

    @Test
    void timeoutReceiptStaysTimedOutAndCannotBecomeACompletedFamily() {
        PlannedCall call = mock(PlannedCall.class);
        PushSemanticBatchService.CreateSemanticBatchCommand batchCommand =
                mock(PushSemanticBatchService
                        .CreateSemanticBatchCommand.class);
        when(call.batchCommand()).thenReturn(batchCommand);
        when(batchCommand.taskInput()).thenReturn(input);
        StagePlan plan = mock(StagePlan.class);
        when(plan.calls()).thenReturn(List.of(call));
        PushSemanticBatchAccess access = mock(PushSemanticBatchAccess.class);
        MaterializedStagePlan materialized = mock(
                MaterializedStagePlan.class
        );
        when(materialized.stagePlan()).thenReturn(plan);
        when(materialized.batches()).thenReturn(List.of(access));
        when(planner.planConfigurableEvaluatorStages(
                any(),
                any(),
                any(),
                any(),
                any()
        )).thenReturn(plan);
        when(planner.materialize(plan)).thenReturn(Mono.just(materialized));
        PushSemanticStageReceipt receipt = mock(
                PushSemanticStageReceipt.class
        );
        when(receipt.status()).thenReturn(Status.FAILED);
        when(receipt.failureCode()).thenReturn("PROVIDER_TIMEOUT");
        when(attempts.execute(command, call, access))
                .thenReturn(Mono.just(receipt));

        var evaluation = service.evaluate(
                command,
                selection,
                PushSemanticPlanningBudget.startAt(Instant.now())
        ).block();

        assertThat(evaluation).isNotNull();
        assertThat(evaluation.semantic().families()).singleElement()
                .satisfies(family -> {
                    assertThat(family.status())
                            .isEqualTo(SemanticFamilyStatus.TIMED_OUT);
                    assertThat(family.ruleStatuses().values())
                            .containsOnly(
                                    SemanticFamilyStatus.TIMED_OUT
                            );
                });
        verify(results, never()).read(any(), any(), any(), any(), any());
    }

    @Test
    void propagatesBatchMaterializationFailureForWholeRowRetry() {
        PlannedCall call = plannedCall(input);
        StagePlan plan = mock(StagePlan.class);
        when(plan.calls()).thenReturn(List.of(call));
        when(planner.planConfigurableEvaluatorStages(
                any(), any(), any(), any(), any()
        )).thenReturn(plan);
        IllegalStateException failure = new IllegalStateException(
            "transient semantic batch persistence failure"
        );
        when(planner.materialize(plan)).thenReturn(Mono.error(failure));

        StepVerifier.create(service.evaluate(
                command,
                selection,
                PushSemanticPlanningBudget.startAt(Instant.now())
            ))
            .expectErrorSatisfies(error -> assertThat(error).isSameAs(failure))
            .verify();

        verify(attempts, never()).execute(any(), any(), any());
        verify(results, never()).read(any(), any(), any(), any(), any());
    }

    @Test
    void appliesSavedReviewActionWhenEvaluatorCannotRun() {
        RuntimeConfiguration defaults = RuntimeConfiguration.DEFAULT_LLM;
        ConfigurableEvaluatorTaskInput reviewInput =
                new ConfigurableEvaluatorTaskInput(
                        input.evaluatorGroup(),
                        input.evaluatorVersion(),
                        input.items(),
                        null,
                        new RuntimeConfiguration(
                                RuntimeConfiguration.VERSION,
                                defaults.mechanism(),
                                defaults.inputs(),
                                defaults.output(),
                                FailureAction.REVIEW,
                                null,
                                null
                        )
                );
        Selection reviewSelection = new Selection(
                selection.applicability(),
                selection.enabledRuleCodes(),
                selection.expectations(),
                List.of(reviewInput)
        );
        PlannedCall call = mock(PlannedCall.class);
        PushSemanticBatchService.CreateSemanticBatchCommand batchCommand =
                mock(PushSemanticBatchService
                        .CreateSemanticBatchCommand.class);
        when(call.batchCommand()).thenReturn(batchCommand);
        when(batchCommand.taskInput()).thenReturn(reviewInput);
        StagePlan plan = mock(StagePlan.class);
        when(plan.calls()).thenReturn(List.of(call));
        PushSemanticBatchAccess access = mock(PushSemanticBatchAccess.class);
        MaterializedStagePlan materialized = mock(MaterializedStagePlan.class);
        when(materialized.stagePlan()).thenReturn(plan);
        when(materialized.batches()).thenReturn(List.of(access));
        when(planner.planConfigurableEvaluatorStages(
                any(), any(), any(), any(), any()
        )).thenReturn(plan);
        when(planner.materialize(plan)).thenReturn(Mono.just(materialized));
        PushSemanticStageReceipt receipt = mock(
                PushSemanticStageReceipt.class
        );
        when(receipt.status()).thenReturn(Status.FAILED);
        when(receipt.failureCode()).thenReturn("PROVIDER_TIMEOUT");
        when(attempts.execute(command, call, access))
                .thenReturn(Mono.just(receipt));

        var evaluation = service.evaluate(
                command,
                reviewSelection,
                PushSemanticPlanningBudget.startAt(Instant.now())
        ).block();

        assertThat(evaluation).isNotNull();
        assertThat(evaluation.semantic().families()).singleElement()
                .satisfies(family -> {
                    assertThat(family.status())
                            .isEqualTo(SemanticFamilyStatus.COMPLETED);
                    assertThat(family.outputs()).singleElement()
                        .isInstanceOfSatisfying(
                            ConfigurableEvaluatorOutput.class,
                            output -> assertThat(output.results())
                                .singleElement()
                                .satisfies(result -> assertThat(
                                    result.outcome().name()
                                ).isEqualTo("REVIEW"))
                        );
                });
        verify(results, never()).read(any(), any(), any(), any(), any());
    }

    @Test
    void executesDifferentChecksStrictlyOneAfterAnother() {
        EvaluatorRuleGroup group = EvaluatorRuleGroup.valueOf(
                "BRAND_LANGUAGE"
        );
        EvaluatorRuleCode firstCode = EvaluatorRuleCode.of(
                "CHECK_LANGUAGE_CLARITY",
                group
        );
        EvaluatorRuleCode secondCode = EvaluatorRuleCode.of(
                "CHECK_LANGUAGE_POLITENESS",
                group
        );
        SemanticContentItem content = input.items().getFirst().content();
        List<EvidenceSpan> windows = input.items().getFirst()
                .evidenceWindows();
        ConfigurableEvaluatorTaskInput firstInput = evaluatorInput(
                group,
                firstCode,
                "check-language-clarity",
                content,
                windows
        );
        ConfigurableEvaluatorTaskInput secondInput = evaluatorInput(
                group,
                secondCode,
                "check-language-politeness",
                content,
                windows
        );
        Selection sequentialSelection = new Selection(
                EvaluationApplicability.APPLICABLE,
                java.util.Set.of(firstCode.name(), secondCode.name()),
                List.of(new FamilyExpectation(
                        group,
                        List.of(firstCode, secondCode),
                        true
                )),
                List.of(firstInput, secondInput)
        );
        EvaluationCommand sequentialCommand = command(
                content,
                List.of(firstCode.name(), secondCode.name())
        );

        PlannedCall firstCall = plannedCall(firstInput);
        PlannedCall secondCall = plannedCall(secondInput);
        StagePlan plan = mock(StagePlan.class);
        when(plan.calls()).thenReturn(List.of(firstCall, secondCall));
        PushSemanticBatchAccess firstAccess = mock(
                PushSemanticBatchAccess.class
        );
        PushSemanticBatchAccess secondAccess = mock(
                PushSemanticBatchAccess.class
        );
        MaterializedStagePlan materialized = mock(
                MaterializedStagePlan.class
        );
        when(materialized.stagePlan()).thenReturn(plan);
        when(materialized.batches()).thenReturn(List.of(
                firstAccess,
                secondAccess
        ));
        when(planner.planConfigurableEvaluatorStages(
                any(), any(), any(), any(), any()
        )).thenReturn(plan);
        when(planner.materialize(plan)).thenReturn(Mono.just(materialized));

        PushSemanticStageReceipt firstReceipt = failedReceipt(
                "PROVIDER_TIMEOUT"
        );
        PushSemanticStageReceipt secondReceipt = failedReceipt(
                "PROVIDER_TIMEOUT"
        );
        List<String> events = new ArrayList<>();
        Sinks.One<PushSemanticStageReceipt> firstCompletion = Sinks.one();
        when(attempts.execute(
                sequentialCommand,
                firstCall,
                firstAccess
        )).thenReturn(
                Mono.defer(() -> {
                    events.add("first-started");
                    return firstCompletion.asMono()
                            .doOnSuccess(ignored ->
                                    events.add("first-finished"));
                })
        );
        when(attempts.execute(
                sequentialCommand,
                secondCall,
                secondAccess
        )).thenReturn(
                Mono.defer(() -> {
                    events.add("second-started");
                    return Mono.just(secondReceipt);
                })
        );

        StepVerifier.create(service.evaluate(
                        sequentialCommand,
                        sequentialSelection,
                        PushSemanticPlanningBudget.startAt(Instant.now())
                ))
                .then(() -> assertThat(events)
                        .containsExactly("first-started"))
                .then(() -> firstCompletion.tryEmitValue(firstReceipt))
                .assertNext(result -> assertThat(
                        result.semantic().families()
                ).singleElement())
                .verifyComplete();

        assertThat(events).containsExactly(
                "first-started",
                "first-finished",
                "second-started"
        );
        verify(results, never()).read(any(), any(), any(), any(), any());
    }

    @Test
    void carriesTheResolvedExactCallManifestIntoTheStagePlanner() {
        var shared = mock(PushConfigurableEvaluatorSharedCallPlanner.class);
        var inference = PushSemanticResolvedInferenceManifest.resolve(input.taskType(),
                new com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
                        .ModelConfiguration(java.math.BigDecimal.ZERO, 12288));
        var manifests = Map.of(input.evaluatorVersion(), inference);
        var sharedPlan = new PushConfigurableEvaluatorSharedCallPlanner.SharedCallPlan(
                List.of(input), List.of(input), manifests);
        when(shared.plan(command, List.of(input))).thenReturn(Mono.just(sharedPlan));
        var scoped = new PushConfigurableEvaluatorExecutionService(planner, attempts, results,
                mock(PushSemanticOutputValidator.class), mock(PushEvidenceGroundingValidator.class),
                new PushConfigurableEvaluatorDeterministicEngine(), shared, progress);
        var now = Instant.now();
        var budget = PushSemanticPlanningBudget.startAt(now);
        var emptyPlan = new StagePlan(PushSemanticStagePlanner.VERSION, List.of(), List.of(),
                budget.snapshot());
        var context = org.mockito.ArgumentCaptor.forClass(PushSemanticStagePlanner.PlanningContext.class);
        when(planner.planConfigurableEvaluatorStages(context.capture(), any(), any(), any(), any()))
                .thenReturn(emptyPlan);

        assertThat(scoped.evaluate(command, selection, budget).block()).isNotNull();

        assertThat(context.getValue().resolvedInference()).isEqualTo(manifests);
        assertThat(context.getValue().projectId()).isEqualTo(command.projectId());
        assertThat(context.getValue().evaluatorPlan()).isEqualTo(command.executionPlan());
        verify(planner, never()).materialize(any());
        verify(attempts, never()).execute(any(), any(), any());
    }

    private static PushConfigurableEvaluatorSharedCallPlanner.SharedCallPlan
    sharedPlan(List<ConfigurableEvaluatorTaskInput> calls) {
        Map<String, PushSemanticResolvedInferenceManifest.Manifest> manifests =
                new LinkedHashMap<>();
        for (ConfigurableEvaluatorTaskInput call : calls) {
            manifests.put(
                    call.evaluatorVersion(),
                    PushSemanticResolvedInferenceManifest.resolve(
                            call.taskType(),
                            com.svedentsov.qa.pushquality.domain
                                    .PushEvaluatorPromptContracts
                                    .ModelConfiguration.DEFAULT
                    )
            );
        }
        return new PushConfigurableEvaluatorSharedCallPlanner.SharedCallPlan(
                calls,
                calls,
                manifests
        );
    }

    private static ConfigurableEvaluatorTaskInput evaluatorInput(
            EvaluatorRuleGroup group,
            EvaluatorRuleCode code,
            String itemRef,
            SemanticContentItem content,
            List<EvidenceSpan> windows
    ) {
        return new ConfigurableEvaluatorTaskInput(
                group,
                "configured-evaluator-v1",
                List.of(new ConfigurableEvaluatorItem(
                        itemRef,
                        content.contentHash(),
                        code,
                        content,
                        windows
                )),
                null,
                RuntimeConfiguration.DEFAULT_LLM
        );
    }

    private static PlannedCall plannedCall(
            ConfigurableEvaluatorTaskInput taskInput
    ) {
        PlannedCall call = mock(PlannedCall.class);
        PushSemanticBatchService.CreateSemanticBatchCommand batchCommand =
                mock(PushSemanticBatchService
                        .CreateSemanticBatchCommand.class);
        when(call.batchCommand()).thenReturn(batchCommand);
        when(batchCommand.taskInput()).thenReturn(taskInput);
        return call;
    }

    private static PushSemanticStageReceipt failedReceipt(
            String failureCode
    ) {
        PushSemanticStageReceipt receipt = mock(
                PushSemanticStageReceipt.class
        );
        when(receipt.status()).thenReturn(Status.FAILED);
        when(receipt.failureCode()).thenReturn(failureCode);
        return receipt;
    }

    private static EvaluationCommand command(
            SemanticContentItem item,
            List<String> evaluatorCodes
    ) {
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        List<EvaluatorBinding> bindings = evaluatorCodes.stream()
                .map(PushConfigurableEvaluatorExecutionServiceTest::binding)
                .toList();
        PushEvaluatorExecutionPlan plan = PushEvaluatorExecutionPlan
                .compileBindings(bindings);
        return new EvaluationCommand(
                projectId,
                runId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                "2".repeat(64),
                item,
                Map.of(
                        SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                        mock(PushSemanticBatchVersions.class)
                ),
                Instant.now().plusSeconds(3_600),
                SemanticCachePolicy.ALLOW_REUSE,
                PushSemanticBatchAccess.EvaluationSubjectType.BATCH_RUN,
                runId,
                plan,
                null,
                null,
                Map.of()
        );
    }

    private static EvaluatorBinding binding(String evaluatorCode) {
        return new EvaluatorBinding(
                evaluatorCode,
                "CUSTOM",
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                UUID.nameUUIDFromBytes(evaluatorCode.getBytes(
                        java.nio.charset.StandardCharsets.UTF_8
                )),
                1,
                "a".repeat(64)
        );
    }
}
