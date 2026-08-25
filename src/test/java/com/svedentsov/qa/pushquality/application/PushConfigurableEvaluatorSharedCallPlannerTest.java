package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
    .PushConfigurableEvaluatorExecutionContext.EvaluationCommand;
import com.svedentsov.qa.pushquality.application
    .PushConfigurableEvaluatorSharedCallPlanner.SharedCallPlan;
import com.svedentsov.qa.pushquality.application
    .PushEvaluatorPromptLineageCompiler.ResolvedEvaluatorMaterial;
import com.svedentsov.qa.pushquality.application
    .PushEvaluatorPromptLineageCompiler.SharedPromptMaterial;
import com.svedentsov.qa.pushquality.application
    .PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
    .EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
    .Publication;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .ConfigurableEvaluatorOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .ConfigurableEvaluatorResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .EvaluatorOutcome;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .EvaluatorReasonCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .EvidenceSpan;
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
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushConfigurableEvaluatorSharedCallPlannerTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "10000000-0000-4000-8000-000000000001"
    );
    private static final EvaluatorRuleGroup GROUP =
        EvaluatorRuleGroup.valueOf("STYLE");
    private static final String SET_DIGEST = "9".repeat(64);

    @Test
    void flagOffKeepsTwoIndependentCallsWithoutResolvingPrompts() {
        PushEvaluatorPromptLineageCompiler compiler = mock(
            PushEvaluatorPromptLineageCompiler.class
        );
        List<ConfigurableEvaluatorTaskInput> calls = calls();
        var planner = new PushConfigurableEvaluatorSharedCallPlanner(
            compiler,
            false
        );

        SharedCallPlan result = planner.plan(
            mock(EvaluationCommand.class),
            calls
        ).block();

        assertThat(result).isNotNull();
        assertThat(result.calls()).containsExactlyElementsOf(calls);
        verify(compiler, never()).resolveEvaluatorMaterials(
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.anyList()
        );
    }

    @Test
    void compatibleFlagOnBuildsOneDeterministicEvaluatorSetCall() {
        PushEvaluatorPromptLineageCompiler compiler = mock(
            PushEvaluatorPromptLineageCompiler.class
        );
        List<ConfigurableEvaluatorTaskInput> calls = calls();
        List<ResolvedEvaluatorMaterial> materials = List.of(
            material(calls.get(1), "Оцени обе проверки"),
            material(calls.get(0), "Оцени обе проверки")
        );
        EvaluationCommand command = command();
        Publication publication = command.evaluatorPublication();
        when(compiler.resolveEvaluatorMaterials(
            eq(PROJECT_ID),
            eq(publication),
            eq(calls)
        )).thenReturn(Mono.just(materials));
        when(compiler.sharedPrompt(anyList())).thenReturn(
            new SharedPromptMaterial(
                SET_DIGEST,
                instruction("Оцени обе проверки", SET_DIGEST)
            )
        );
        var planner = new PushConfigurableEvaluatorSharedCallPlanner(
            compiler,
            true
        );

        SharedCallPlan result = planner.plan(command, calls).block();

        assertThat(result).isNotNull();
        assertThat(result.calls()).singleElement().satisfies(shared -> {
            assertThat(shared.items()).hasSize(2);
            assertThat(shared.items()).extracting(item ->
                item.ruleCode().name()).containsExactly(
                    "CHECK_CLARITY",
                    "CHECK_POLITENESS"
                );
            assertThat(shared.evaluatorVersion()).isEqualTo(
                "evaluator-set:" + SET_DIGEST
            );
            assertThat(shared.promptSelectionDigest()).isEqualTo(SET_DIGEST);
        });
    }

    @Test
    void incompatibleRawPromptsRemainTwoCalls() {
        PushEvaluatorPromptLineageCompiler compiler = mock(
            PushEvaluatorPromptLineageCompiler.class
        );
        List<ConfigurableEvaluatorTaskInput> calls = calls();
        EvaluationCommand command = command();
        Publication publication = command.evaluatorPublication();
        when(compiler.resolveEvaluatorMaterials(
            eq(PROJECT_ID),
            eq(publication),
            eq(calls)
        )).thenReturn(Mono.just(List.of(
            material(calls.get(0), "Проверка понятности"),
            material(calls.get(1), "Проверка вежливости")
        )));
        var planner = new PushConfigurableEvaluatorSharedCallPlanner(
            compiler,
            true
        );

        SharedCallPlan result = planner.plan(command, calls).block();

        assertThat(result).isNotNull();
        assertThat(result.calls()).hasSize(2)
            .allSatisfy(call -> assertThat(call.items()).hasSize(1));
        verify(compiler, never()).sharedPrompt(anyList());
    }

    @Test
    void sharedOutputSplitsIntoExactOriginalEvaluatorVersions() {
        List<ConfigurableEvaluatorTaskInput> source = calls();
        ConfigurableEvaluatorTaskInput shared = new ConfigurableEvaluatorTaskInput(
            GROUP,
            "evaluator-set:" + SET_DIGEST,
            source.stream().map(call -> call.items().getFirst()).toList(),
            SET_DIGEST,
            RuntimeConfiguration.DEFAULT_LLM
        );
        SharedCallPlan plan = new SharedCallPlan(
            List.of(shared),
            source
        );
        ConfigurableEvaluatorOutput output = new ConfigurableEvaluatorOutput(
            "configurable-evaluator-v1",
            GROUP,
            shared.evaluatorVersion(),
            source.stream().map(call -> result(
                call.items().getFirst()
            )).toList()
        );

        var split = plan.split(shared, output);

        assertThat(split).hasSize(2);
        assertThat(split.get(rule("CHECK_CLARITY"))
            .evaluatorVersion()).isEqualTo(source.get(0).evaluatorVersion());
        assertThat(split.get(rule("CHECK_POLITENESS"))
            .evaluatorVersion()).isEqualTo(source.get(1).evaluatorVersion());
        assertThat(split.values()).allSatisfy(single ->
            assertThat(single.resultRuleCodes()).hasSize(1));
    }

    private static EvaluationCommand command() {
        EvaluationCommand command = mock(EvaluationCommand.class);
        Publication publication = mock(Publication.class);
        PushEvaluatorExecutionPlan executionPlan = mock(
            PushEvaluatorExecutionPlan.class
        );
        when(command.projectId()).thenReturn(PROJECT_ID);
        when(command.evaluatorPublication()).thenReturn(publication);
        when(command.executionPlan()).thenReturn(executionPlan);
        when(publication.projectId()).thenReturn(PROJECT_ID);
        when(publication.executionPlanDigest()).thenReturn("8".repeat(64));
        when(executionPlan.digest()).thenReturn("8".repeat(64));
        return command;
    }

    private static List<ConfigurableEvaluatorTaskInput> calls() {
        SemanticContentItem content = new SemanticContentItem(
            "row-1",
            "1".repeat(64),
            "Заголовок",
            "Описание",
            List.of(),
            List.of()
        );
        return List.of(
            input(content, "CHECK_CLARITY", 1),
            input(content, "CHECK_POLITENESS", 2)
        );
    }

    private static ConfigurableEvaluatorTaskInput input(
        SemanticContentItem content,
        String code,
        int version
    ) {
        UUID versionId = UUID.nameUUIDFromBytes(
            code.getBytes(java.nio.charset.StandardCharsets.UTF_8)
        );
        return new ConfigurableEvaluatorTaskInput(
            GROUP,
            "evaluator-version:" + versionId + ":" + version,
            List.of(new ConfigurableEvaluatorItem(
                "evaluator:" + code.toLowerCase(),
                content.contentHash(),
                rule(code),
                content,
                List.of(new EvidenceSpan(
                    SemanticContentField.TITLE,
                    0,
                    content.title().codePointCount(
                        0,
                        content.title().length()
                    ),
                    content.title()
                ))
            )),
            null,
            RuntimeConfiguration.DEFAULT_LLM
        );
    }

    private static ResolvedEvaluatorMaterial material(
        ConfigurableEvaluatorTaskInput input,
        String rawPrompt
    ) {
        String code = input.items().getFirst().ruleCode().name();
        String[] version = input.evaluatorVersion().split(":");
        EvaluatorBinding binding = new EvaluatorBinding(
            code,
            GROUP.name(),
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            UUID.fromString(version[1]),
            Integer.parseInt(version[2]),
            "3".repeat(64),
            "global-evaluator-version:" + version[1] + ":" + version[2],
            PushSemanticPromptEnvelopeFactory.rawSha256(rawPrompt),
            RuntimeConfiguration.DEFAULT_LLM
        );
        return new ResolvedEvaluatorMaterial(
            input,
            binding,
            instruction(rawPrompt, null)
        );
    }

    private static ProfileTaskInstruction instruction(
        String rawPrompt,
        String setDigest
    ) {
        String digest = PushSemanticPromptEnvelopeFactory.rawSha256(rawPrompt);
        return new ProfileTaskInstruction(
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            setDigest == null
                ? "global-evaluator-version:"
                    + UUID.nameUUIDFromBytes(rawPrompt.getBytes(
                        java.nio.charset.StandardCharsets.UTF_8
                    )) + ":1"
                : "evaluator-set:" + setDigest,
            rawPrompt,
            null,
            digest
        );
    }

    private static ConfigurableEvaluatorResult result(
        ConfigurableEvaluatorItem item
    ) {
        return new ConfigurableEvaluatorResult(
            item.itemRef(),
            item.contentHash(),
            item.ruleCode(),
            EvaluatorOutcome.COMPLIANT,
            EvaluatorReasonCode.RULE_COMPLIANT,
            null,
            null,
            null
        );
    }

    private static EvaluatorRuleCode rule(String code) {
        return EvaluatorRuleCode.of(code, GROUP);
    }
}
