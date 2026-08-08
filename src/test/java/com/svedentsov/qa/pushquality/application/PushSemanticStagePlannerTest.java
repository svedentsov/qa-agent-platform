package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess.EvaluationSubjectType;
import com.svedentsov.qa.pushquality.application.PushSemanticPlanningBudget.BudgetRejection;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner.PlanningContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
                context(List.of("QUALITY_TITLE_LENGTH", "QUALITY_DESCRIPTION_LENGTH")),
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
                            .isEqualTo(versions());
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
    void reservesTheFullPromptLimitWithoutEmbeddingOrInventingAPrompt() {
        ConfigurableEvaluatorTaskInput input = evaluator(
                content(),
                "QUALITY_TITLE_LENGTH",
                "evaluator-version-7",
                "1".repeat(64)
        );

        var projection = prompts.planningProjection(input);
        var estimate = planner.tokenEstimate(
                context(List.of("QUALITY_TITLE_LENGTH")),
                input
        );

        assertThat(projection.userMessage())
                .contains(
                        "QUALITY_TITLE_LENGTH",
                        "evaluator-version-7",
                        "Short title"
                )
                .doesNotContain("systemMessage", "rawPrompt", "hidden prompt");
        assertThat(projection.toString())
                .contains("untrustedData=[REDACTED]")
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
                input
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Configurable evaluator requires an exact stored prompt");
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
                        )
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

    private PlanningContext context(List<String> evaluatorCodes) {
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
                PushEvaluatorExecutionPlan.compileBindings(bindings)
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
                "recommendation-policy-v1",
                PushSemanticBatchSanitizer.VERSION,
                "project-references-v1"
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
                "ru-RU",
                "PROMO",
                "platform-v1",
                "Short title",
                "Description",
                List.of()
        );
    }
}
