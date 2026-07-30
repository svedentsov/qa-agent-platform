package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .EvaluationSubjectType;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .ExpectedReference;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchService
        .CreateSemanticBatchCommand;
import com.svedentsov.qa.pushquality.application.PushSemanticPlanningBudget
        .BudgetRejection;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner
        .PlanningContext;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner
        .PlanningRejection;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimType;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageDimension;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageDimensionSignal;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RationaleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ClaimVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .FindingVerifyTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .LanguageVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .RemediationTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ValidatedFindingInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .VerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushSemanticStagePlannerTest {

    private static final Instant NOW =
            Instant.parse("2026-07-29T00:00:00Z");
    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID RUN_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );
    private final PushSemanticTaskContractRegistry taskContracts =
            new PushSemanticTaskContractRegistry(
                    new PushSemanticRubricRegistry(),
                    new PushSemanticOutputSchemaRegistry()
            );
    private final PushSemanticBatchService batchService =
            mock(PushSemanticBatchService.class);
    private final PushSemanticStagePlanner planner =
            new PushSemanticStagePlanner(
                    batchService,
                    new PushSemanticPromptEnvelopeFactory(taskContracts),
                    taskContracts
            );

    @Test
    void plansInitialStagesInStrictOrderWithBoundedMicroBatches() {
        List<SemanticContentItem> items = new ArrayList<>();
        for (int index = 0; index < 9; index++) {
            items.add(item(index + 1, "Короткий текст"));
        }

        var plan = planner.planInitialStages(
                context(),
                items,
                PushSemanticPlanningBudget.startAt(NOW),
                NOW
        );

        assertThat(plan.unprocessed()).isEmpty();
        assertThat(plan.calls()).isNotEmpty();
        assertThat(plan.calls())
                .extracting(call -> call.taskType())
                .isSortedAccordingTo((left, right) ->
                        Integer.compare(
                                initialOrder(left),
                                initialOrder(right)
                        )
                );
        assertThat(plan.calls()).allSatisfy(call -> {
            assertThat(call.batchCommand().taskInput())
                    .isInstanceOf(ContentTaskInput.class);
            ContentTaskInput input =
                    (ContentTaskInput) call.batchCommand().taskInput();
            assertThat(input.items()).hasSizeBetween(
                    1,
                    PushSemanticStagePlanner.MAX_CONTENT_ITEMS_PER_CALL
            );
            assertThat(
                    call.estimatedInputTokens()
                            + call.maxOutputTokens()
            ).isLessThanOrEqualTo(
                    PushSemanticStagePlanner.MODEL_CONTEXT_TOKENS
            );
        });
        assertThat(plan.budgetSnapshot().runCalls())
                .isEqualTo(plan.calls().size());
        assertThat(plan.toString()).doesNotContain(
                "Короткий текст",
                hash(1)
        );
    }

    @Test
    void splitsLargeContentAndMarksAnOversizedSingleItemExplicitly() {
        String medium = "я".repeat(1_200);
        String oversized = "я".repeat(12_000);

        var split = planner.planInitialStages(
                context(),
                List.of(
                        item(1, medium),
                        item(2, medium),
                        item(3, medium),
                        item(4, medium)
                ),
                PushSemanticPlanningBudget.startAt(NOW),
                NOW
        );
        var rejected = planner.planInitialStages(
                context(),
                List.of(item(5, oversized)),
                PushSemanticPlanningBudget.startAt(NOW),
                NOW
        );

        assertThat(split.calls()).allSatisfy(call ->
                assertThat(
                        call.estimatedInputTokens()
                                + call.maxOutputTokens()
                ).isLessThanOrEqualTo(
                        PushSemanticStagePlanner.MODEL_CONTEXT_TOKENS
                )
        );
        assertThat(split.calls().size()).isGreaterThanOrEqualTo(3);
        assertThat(rejected.calls()).isEmpty();
        assertThat(rejected.unprocessed()).hasSize(3)
                .allSatisfy(item -> {
                    assertThat(item.itemRef()).isEqualTo("item-5");
                    assertThat(item.reason()).isEqualTo(
                            PlanningRejection.CONTEXT_LIMIT_EXCEEDED
                    );
                });
    }

    @Test
    void boundsSourceCandidatesAndVerifierCallsWithoutSilentDrop() {
        SemanticContentItem item = item(1, "20% скидка");
        List<VerificationCandidate> candidates = new ArrayList<>();
        for (int index = 1; index <= 5; index++) {
            candidates.add(claimCandidate(item, index));
        }
        candidates.add(languageCandidate(
                item,
                6,
                LanguageDimension.CLARITY,
                LanguageRuleCode.UNCLEAR_MESSAGE,
                RationaleCode.LOCAL_LANGUAGE_DEFECT
        ));
        candidates.add(languageCandidate(
                item,
                7,
                LanguageDimension.LANGUAGE_NATURALNESS,
                LanguageRuleCode.UNNATURAL_LANGUAGE,
                RationaleCode.LOCAL_LANGUAGE_DEFECT
        ));
        candidates.add(languageCandidate(
                item,
                8,
                LanguageDimension.AMBIGUITY,
                LanguageRuleCode.AMBIGUOUS_MESSAGE,
                RationaleCode.AMBIGUOUS_MEANING
        ));
        candidates.add(languageCandidate(
                item,
                9,
                LanguageDimension.TITLE_BODY_CONSISTENCY,
                LanguageRuleCode.TITLE_BODY_CONTRADICTION,
                RationaleCode.TITLE_BODY_RELATION
        ));
        candidates.add(claimCandidate(item, 10));

        var plan = planner.planVerificationStages(
                context(),
                item,
                candidates,
                PushSemanticPlanningBudget.startAt(NOW),
                NOW
        );

        assertThat(plan.calls()).hasSize(8)
                .allSatisfy(call -> {
                    assertThat(call.taskType()).isEqualTo(
                            SemanticTaskType.FINDING_VERIFY
                    );
                    assertThat(call.batchCommand().taskInput())
                            .isInstanceOf(FindingVerifyTaskInput.class);
                });
        assertThat(plan.unprocessed())
                .extracting(value -> value.reason())
                .containsExactlyInAnyOrder(
                        PlanningRejection
                                .SOURCE_CANDIDATE_LIMIT_EXCEEDED,
                        PlanningRejection.VERIFIER_LIMIT_EXCEEDED
                );
    }

    @Test
    void enforcesExactRowRunAndWallTimeBudgetsAtomically() {
        PushSemanticPlanningBudget rowBudget =
                PushSemanticPlanningBudget.startAt(NOW);
        for (int index = 0;
             index < PushSemanticPlanningBudget.MAX_VERIFIER_CALLS_PER_ROW;
             index++) {
            assertThat(rowBudget.tryReserve(
                    SemanticTaskType.FINDING_VERIFY,
                    Set.of("row-1"),
                    1,
                    1,
                    NOW
            ).accepted()).isTrue();
        }
        assertThat(rowBudget.tryReserve(
                SemanticTaskType.FINDING_VERIFY,
                Set.of("row-1"),
                1,
                1,
                NOW
        ).rejection()).isEqualTo(
                BudgetRejection.VERIFIER_CALL_BUDGET_EXHAUSTED
        );

        PushSemanticPlanningBudget runBudget =
                PushSemanticPlanningBudget.startAt(NOW);
        for (int index = 0;
             index < PushSemanticPlanningBudget.MAX_CALLS_PER_RUN;
             index++) {
            assertThat(runBudget.tryReserve(
                    SemanticTaskType.CLAIM_EXTRACT,
                    Set.of("row-" + index),
                    1,
                    1,
                    NOW
            ).accepted()).isTrue();
        }
        assertThat(runBudget.tryReserve(
                SemanticTaskType.CLAIM_EXTRACT,
                Set.of("overflow"),
                1,
                1,
                NOW
        ).rejection()).isEqualTo(
                BudgetRejection.RUN_CALL_BUDGET_EXHAUSTED
        );
        assertThat(PushSemanticPlanningBudget.startAt(NOW)
                .tryReserve(
                        SemanticTaskType.CLAIM_EXTRACT,
                        Set.of("row"),
                        1,
                        1,
                        NOW.plusSeconds(7_201)
                ).rejection()).isEqualTo(
                        BudgetRejection.WALL_TIME_EXHAUSTED
                );
    }

    @Test
    void queueUsesConcurrencyOneAndHighLowWatermarkHysteresis() {
        var plan = planner.planInitialStages(
                context(),
                List.of(item(1, "text")),
                PushSemanticPlanningBudget.startAt(NOW),
                NOW
        );
        var call = plan.calls().getFirst();
        List<PushSemanticStagePlanner.PlannedCall> requested =
                java.util.Collections.nCopies(1_001, call);
        PushSemanticExecutionQueue queue =
                new PushSemanticExecutionQueue();

        var admission = queue.submit(requested);

        assertThat(admission.acceptedCalls()).isEqualTo(1_000);
        assertThat(admission.deferredCalls()).hasSize(1);
        assertThat(admission.snapshot().admissionPaused()).isTrue();
        for (int index = 0; index < 500; index++) {
            var active = queue.startNext().orElseThrow();
            assertThat(queue.startNext()).isEmpty();
            queue.complete(active.plannedCallId());
        }
        assertThat(queue.snapshot().pendingCalls()).isEqualTo(500);
        assertThat(queue.snapshot().activeCalls()).isZero();
        assertThat(queue.snapshot().admissionPaused()).isFalse();
        assertThat(queue.submit(admission.deferredCalls())
                .acceptedCalls()).isOne();
        assertThatThrownBy(() -> queue.complete(UUID.randomUUID()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void materializesBatchesSequentiallyWithoutCallingTheAgent() {
        List<SemanticTaskType> observed = new ArrayList<>();
        when(batchService.createBatch(any()))
                .thenAnswer(invocation -> {
                    CreateSemanticBatchCommand command =
                            invocation.getArgument(0);
                    observed.add(command.taskInput().taskType());
                    return Mono.just(access(command, observed.size()));
                });
        var plan = planner.planInitialStages(
                context(),
                List.of(item(1, "text")),
                PushSemanticPlanningBudget.startAt(NOW),
                NOW
        );

        var materialized = planner.materialize(plan).block();

        assertThat(materialized).isNotNull();
        assertThat(materialized.batches())
                .hasSameSizeAs(plan.calls());
        assertThat(observed).containsExactlyElementsOf(
                plan.calls().stream()
                        .map(call -> call.taskType())
                        .toList()
        );
    }

    @Test
    void preservesManagedProfilePromptBindingsDuringPlanning() {
        List<PushSemanticBatchVersions> observed = new ArrayList<>();
        when(batchService.createBatch(any()))
                .thenAnswer(invocation -> {
                    CreateSemanticBatchCommand command =
                            invocation.getArgument(0);
                    observed.add(command.versions());
                    return Mono.just(access(
                            command,
                            observed.size()
                    ));
                });

        var plan = planner.planInitialStages(
                managedContext(),
                List.of(item(1, "text")),
                PushSemanticPlanningBudget.startAt(NOW),
                NOW
        );
        var materialized = planner.materialize(plan).block();

        assertThat(materialized).isNotNull();
        assertThat(observed).hasSize(3).allSatisfy(versions -> {
            assertThat(versions.evaluationProfileVersion())
                    .isEqualTo("profile:" + PROJECT_ID + ":v2");
            assertThat(versions.promptVersion())
                    .startsWith("profile-version:");
            assertThat(versions.promptDigest()).isEqualTo("4".repeat(64));
        });
    }

    @Test
    void rejectsManagedProfileWithAnUnboundPromptVersion() {
        PlanningContext valid = managedContext();
        EnumMap<SemanticTaskType, PushSemanticBatchVersions> versions =
                new EnumMap<>(valid.taskVersions());
        PushSemanticBatchVersions source = versions.get(
                SemanticTaskType.CLAIM_EXTRACT
        );
        versions.put(
                SemanticTaskType.CLAIM_EXTRACT,
                new PushSemanticBatchVersions(
                        source.evaluationProfileVersion(),
                        "claim-extract-prompt-v17",
                        source.promptDigest(),
                        source.rubricVersion(),
                        source.rubricDigest(),
                        source.outputSchemaVersion(),
                        source.outputSchemaDigest(),
                        source.modelCapabilityProfileVersion(),
                        source.modelFingerprint(),
                        source.calibrationProfileVersion(),
                        source.recommendationPolicyVersion(),
                        source.sanitizerVersion(),
                        source.referenceSnapshotVersion()
                )
        );
        PlanningContext invalid = new PlanningContext(
                valid.projectId(),
                valid.runId(),
                valid.evaluationSubjectType(),
                valid.evaluationSubjectId(),
                valid.configFingerprint(),
                Map.copyOf(versions),
                valid.retentionDeadline()
        );

        assertThatThrownBy(() -> planner.planInitialStages(
                invalid,
                List.of(item(1, "text")),
                PushSemanticPlanningBudget.startAt(NOW),
                NOW
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("semantic planner versions are not canonical");
    }

    private PlanningContext context() {
        EnumMap<SemanticTaskType, PushSemanticBatchVersions> versions =
                new EnumMap<>(SemanticTaskType.class);
        for (SemanticTaskType taskType : SemanticTaskType.values()) {
            var contract = taskContracts.require(taskType);
            versions.put(taskType, new PushSemanticBatchVersions(
                    "push-content-v1",
                    contract.rubric().promptVersion(),
                    "1".repeat(64),
                    contract.rubric().rubricVersion(),
                    contract.rubric().rubricDigest(),
                    contract.outputSchema().outputContractVersion(),
                    contract.outputSchema().schemaDigest(),
                    "gpt-oss-20b-local-v1",
                    "2".repeat(64),
                    "gpt-oss-20b-ru-v1",
                    "push-remediation-v1",
                    PushSemanticBatchSanitizer.VERSION,
                    "content-only-v1"
            ));
        }
        return new PlanningContext(
                PROJECT_ID,
                RUN_ID,
                EvaluationSubjectType.BATCH_RUN,
                RUN_ID,
                "3".repeat(64),
                Map.copyOf(versions),
                NOW.plusSeconds(3_600)
        );
    }

    private PlanningContext managedContext() {
        EnumMap<SemanticTaskType, PushSemanticBatchVersions> versions =
                new EnumMap<>(SemanticTaskType.class);
        for (SemanticTaskType taskType : SemanticTaskType.values()) {
            var contract = taskContracts.require(taskType);
            versions.put(taskType, new PushSemanticBatchVersions(
                    "profile:" + PROJECT_ID + ":v2",
                    "profile-version:" + RUN_ID + ":3",
                    "4".repeat(64),
                    contract.rubric().rubricVersion(),
                    contract.rubric().rubricDigest(),
                    contract.outputSchema().outputContractVersion(),
                    contract.outputSchema().schemaDigest(),
                    "gpt-oss-20b-local-v1",
                    "2".repeat(64),
                    "profile-v2-123456789abc",
                    "push-remediation-v1",
                    PushSemanticBatchSanitizer.VERSION,
                    "content-only-v1"
            ));
        }
        return new PlanningContext(
                PROJECT_ID,
                RUN_ID,
                EvaluationSubjectType.BATCH_RUN,
                RUN_ID,
                "3".repeat(64),
                Map.copyOf(versions),
                NOW.plusSeconds(3_600)
        );
    }

    private static SemanticContentItem item(
            int index,
            String description
    ) {
        return new SemanticContentItem(
                "item-" + index,
                hash(index),
                "ru-RU",
                "promo",
                "android-v1",
                "20% скидка",
                description,
                List.of("HAS_DISCOUNT_CLAIM")
        );
    }

    private static VerificationCandidate claimCandidate(
            SemanticContentItem item,
            int index
    ) {
        return new ClaimVerificationCandidate(
                candidateRef(index),
                item.itemRef(),
                item.contentHash(),
                new ClaimCandidate(
                        ClaimType.DISCOUNT,
                        evidence(),
                        "20%",
                        RationaleCode.EXPLICIT_LITERAL
                )
        );
    }

    private static VerificationCandidate languageCandidate(
            SemanticContentItem item,
            int index,
            LanguageDimension dimension,
            LanguageRuleCode ruleCode,
            RationaleCode rationaleCode
    ) {
        return new LanguageVerificationCandidate(
                candidateRef(index),
                item.itemRef(),
                item.contentHash(),
                new LanguageDimensionSignal(
                        dimension,
                        1,
                        ruleCode,
                        evidence(),
                        rationaleCode
                )
        );
    }

    private static EvidenceSpan evidence() {
        return new EvidenceSpan(
                SemanticContentField.TITLE,
                0,
                3,
                "20%"
        );
    }

    private static String candidateRef(int index) {
        return "candidate-%02d".formatted(index);
    }

    private static String hash(int index) {
        return "%064x".formatted(index);
    }

    private static int initialOrder(SemanticTaskType taskType) {
        return switch (taskType) {
            case CLAIM_EXTRACT -> 0;
            case LANGUAGE_RELATION_EVALUATE -> 1;
            case TONE_SAFETY_CLASSIFY -> 2;
            case FINDING_VERIFY -> 3;
            case REMEDIATION_PLAN -> 4;
        };
    }

    private static PushSemanticBatchAccess access(
            CreateSemanticBatchCommand command,
            int sequence
    ) {
        SemanticTaskInput input = command.taskInput();
        List<ExpectedReference> references = switch (input) {
            case ContentTaskInput content -> content.items().stream()
                    .map(item -> new ExpectedReference(
                            item.itemRef(),
                            item.contentHash(),
                            null
                    ))
                    .toList();
            case FindingVerifyTaskInput verification -> List.of(
                    new ExpectedReference(
                            verification.item().itemRef(),
                            verification.item().contentHash(),
                            verification.candidate().candidateRef()
                    )
            );
            case RemediationTaskInput remediation -> List.of(
                    new ExpectedReference(
                            remediation.item().itemRef(),
                            remediation.item().contentHash(),
                            remediation.validatedFinding().candidateRef()
                    )
            );
        };
        return new PushSemanticBatchAccess(
                command.projectId(),
                command.runId(),
                command.evaluationSubjectType(),
                command.evaluationSubjectId(),
                new UUID(10L, sequence),
                new UUID(20L, sequence),
                input.taskType(),
                command.configFingerprint(),
                PushSemanticTaskInputFingerprint.digest(input),
                command.versions(),
                command.retentionDeadline(),
                references
        );
    }
}
