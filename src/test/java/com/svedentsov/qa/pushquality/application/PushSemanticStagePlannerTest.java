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
                FailureAction.MARK_FAILED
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
                context(List.of("TOV_CULTURAL_REFERENCE_FREQUENCY")),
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
                context(List.of("QUALITY_TITLE_LENGTH")),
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
                )),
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
                "Short title",
                "Description",
                List.of()
        );
    }
}
