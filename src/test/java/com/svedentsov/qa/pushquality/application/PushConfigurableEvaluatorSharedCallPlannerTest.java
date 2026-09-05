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
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.*;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
    .ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
    .ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
    .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
    .SemanticTaskType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class PushConfigurableEvaluatorSharedCallPlannerTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "10000000-0000-4000-8000-000000000001"
    );
    private static final EvaluatorRuleGroup GROUP =
        EvaluatorRuleGroup.valueOf("STYLE");
    private static final String SET_DIGEST = "9".repeat(64);

    @Test
    void flagOffKeepsResolvedMaterialsAsIndependentCalls() {
        PushEvaluatorPromptLineageCompiler compiler = mock(
            PushEvaluatorPromptLineageCompiler.class
        );
        List<ConfigurableEvaluatorTaskInput> calls = calls();
        EvaluationCommand command = command();
        Publication publication = command.evaluatorPublication();
        List<ResolvedEvaluatorMaterial> materials = List.of(
            material(calls.get(0), "Проверка понятности"),
            material(calls.get(1), "Проверка вежливости")
        );
        when(compiler.resolveEvaluatorMaterials(
            eq(PROJECT_ID),
            eq(publication),
            eq(calls)
        )).thenReturn(Mono.just(materials));
        when(command.frozenInferenceManifests()).thenReturn(frozen(materials));
        var planner = new PushConfigurableEvaluatorSharedCallPlanner(
            compiler,
            false
        );

        SharedCallPlan result = planner.plan(
            command,
            calls
        ).block();

        assertThat(result).isNotNull();
        assertThat(result.calls()).containsExactlyElementsOf(calls);
        assertThat(result.resolvedInference()).hasSize(2);
        assertThat(result.resolvedInference().get(calls.getFirst().evaluatorVersion()))
            .isEqualTo(PushSemanticResolvedInferenceManifest.resolve(
                calls.getFirst().taskType(), materials.getFirst().instruction().modelConfiguration()));
        verify(compiler).resolveEvaluatorMaterials(
            PROJECT_ID,
            publication,
            calls
        );
        verify(compiler, org.mockito.Mockito.never()).sharedPrompt(anyList());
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
        when(command.frozenInferenceManifests()).thenReturn(frozen(materials));
        var planner = new PushConfigurableEvaluatorSharedCallPlanner(
            compiler,
            true
        );

        SharedCallPlan result = planner.plan(command, calls).block();

        assertThat(result).isNotNull();
        assertThat(result.resolvedInference()).hasSize(1)
            .containsKey("evaluator-set:" + SET_DIGEST);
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
        List<ResolvedEvaluatorMaterial> materials = List.of(
            material(calls.get(0), "Проверка понятности"),
            material(calls.get(1), "Проверка вежливости")
        );
        when(compiler.resolveEvaluatorMaterials(
            eq(PROJECT_ID),
            eq(publication),
            eq(calls)
        )).thenReturn(Mono.just(materials));
        when(command.frozenInferenceManifests()).thenReturn(frozen(materials));
        var planner = new PushConfigurableEvaluatorSharedCallPlanner(
            compiler,
            true
        );

        SharedCallPlan result = planner.plan(command, calls).block();

        assertThat(result).isNotNull();
        assertThat(result.calls()).hasSize(2)
            .allSatisfy(call -> assertThat(call.items()).hasSize(1));
        verify(compiler, org.mockito.Mockito.never()).sharedPrompt(anyList());
    }

    @Test
    void distinctFrozenSettingsRemainIndependentEvenWithOneSharedPrompt() {
        PushEvaluatorPromptLineageCompiler compiler = mock(
            PushEvaluatorPromptLineageCompiler.class
        );
        List<ConfigurableEvaluatorTaskInput> calls = calls();
        List<ResolvedEvaluatorMaterial> materials = List.of(
            material(calls.get(0), "Оцени обе проверки"),
            material(calls.get(1), "Оцени обе проверки")
        );
        EvaluationCommand command = command();
        when(compiler.resolveEvaluatorMaterials(
            PROJECT_ID,
            command.evaluatorPublication(),
            calls
        )).thenReturn(Mono.just(materials));
        Map<String, PushSemanticResolvedInferenceManifest.Manifest> frozen =
            Map.of(
                calls.get(0).evaluatorVersion(),
                observed(materials.get(0), "0.20", 1),
                calls.get(1).evaluatorVersion(),
                observed(materials.get(1), "0.70", 2)
            );
        when(command.frozenInferenceManifests()).thenReturn(frozen);

        SharedCallPlan result = new PushConfigurableEvaluatorSharedCallPlanner(
            compiler,
            true
        ).plan(command, calls).block();

        assertThat(result).isNotNull();
        assertThat(result.calls()).containsExactlyElementsOf(calls);
        assertThat(result.resolvedInference()).isEqualTo(frozen);
        verify(compiler, org.mockito.Mockito.never()).sharedPrompt(anyList());
    }

    @Test
    void applicableSubsetUsesItsExactFrozenManifestAndRejectsMissingIdentity() {
        var compiler = mock(PushEvaluatorPromptLineageCompiler.class);
        var allCalls = calls();
        var selected = List.of(allCalls.getFirst());
        var material = material(selected.getFirst(), UUID.randomUUID().toString());
        var second = material(allCalls.get(1), UUID.randomUUID().toString());
        var command = command();
        when(compiler.resolveEvaluatorMaterials(PROJECT_ID, command.evaluatorPublication(), selected))
            .thenReturn(Mono.just(List.of(material)));
        var frozen = Map.of(selected.getFirst().evaluatorVersion(), observed(material, "0.20", 1),
            allCalls.get(1).evaluatorVersion(), observed(second, "0.70", 2));
        when(command.frozenInferenceManifests()).thenReturn(frozen);
        var planner = new PushConfigurableEvaluatorSharedCallPlanner(compiler, true);
        var result = planner.plan(command, selected).block();
        assertThat(result.calls().size()).isEqualTo(1);
        assertThat(result.resolvedInference().size()).isEqualTo(1);
        assertThat(result.resolvedInference().get(selected.getFirst().evaluatorVersion()).manifestDigest())
            .isEqualTo(frozen.get(selected.getFirst().evaluatorVersion()).manifestDigest());
        when(command.frozenInferenceManifests()).thenReturn(Map.of(allCalls.get(1).evaluatorVersion(), frozen.get(allCalls.get(1).evaluatorVersion())));
        assertThatThrownBy(() -> planner.plan(command, selected).block()).isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Frozen evaluator inference does not cover exact material");
    }

    @Test
    void promptMaterializationFailureDoesNotRunUnresolvedInputs() {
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
        )).thenReturn(Mono.error(new IllegalStateException(
            "Exact evaluator publication binding changed"
        )));
        var planner = new PushConfigurableEvaluatorSharedCallPlanner(
            compiler,
            false
        );

        assertThatThrownBy(() -> planner.plan(command, calls).block())
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("Exact evaluator publication binding changed");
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
            source,
            Map.of(
                shared.evaluatorVersion(),
                PushSemanticResolvedInferenceManifest.resolve(
                    shared.taskType(),
                    ModelConfiguration.DEFAULT
                )
            )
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

    private static PushSemanticResolvedInferenceManifest.Manifest observed(
        ResolvedEvaluatorMaterial material,
        String temperature,
        long revision
    ) {
        String code = material.input().items().getFirst().ruleCode().name();
        var settings = new PushEvaluatorLlmSettingsResolver.ResolvedSettings(
            PushEvaluatorLlmSettingsResolver.VERSION,
            PROJECT_ID,
            code,
            PushEvaluatorLlmSettingsResolver.Source.EVALUATOR_OVERRIDE,
            3,
            revision,
            new PushEvaluatorLlmSettingsPort.Values(
                com.svedentsov.qa.pushquality.domain.PushLlmProvider.OLLAMA,
                "custom:14b",
                new BigDecimal(temperature)
            ),
            (revision == 1 ? "a" : "b").repeat(64)
        );
        var runtime = new PushSemanticRuntimeCapabilityPort.RuntimeFacts(
            "0.18.2",
            "custom:14b",
            "sha256:" + "c".repeat(64),
            "custom",
            "14B",
            "Q4_K_M",
            131_072,
            Set.of("completion")
        );
        return PushSemanticResolvedInferenceManifest.resolve(
            material.input().taskType(),
            material.instruction().modelConfiguration(),
            settings,
            runtime
        );
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void exactModelLimitsSurviveIndependentAndSharedCallPlanning(boolean enabled) {
        var compiler = mock(PushEvaluatorPromptLineageCompiler.class);
        var calls = calls();
        var command = command();
        var model = new ModelConfiguration(new BigDecimal("0.2"), 12288);
        var materials = calls.stream().map(input -> {
            var original = material(input, "Оцени обе проверки");
            var prompt = original.instruction();
            return new ResolvedEvaluatorMaterial(original.input(), original.binding(),
                new ProfileTaskInstruction(prompt.taskType(), prompt.versionBinding(),
                    prompt.rawInstruction(), prompt.rawUserInstruction(), prompt.promptDigest(), model));
        }).toList();
        when(compiler.resolveEvaluatorMaterials(PROJECT_ID, command.evaluatorPublication(), calls))
            .thenReturn(Mono.just(materials));
        when(command.frozenInferenceManifests()).thenReturn(frozen(materials));
        if (enabled) {
            var original = instruction("Оцени обе проверки", SET_DIGEST);
            when(compiler.sharedPrompt(anyList())).thenReturn(new SharedPromptMaterial(SET_DIGEST,
                new ProfileTaskInstruction(original.taskType(), original.versionBinding(),
                    original.rawInstruction(), original.rawUserInstruction(), original.promptDigest(), model)));
        }

        var result = new PushConfigurableEvaluatorSharedCallPlanner(compiler, enabled)
            .plan(command, calls).block();

        assertThat(result).isNotNull();
        assertThat(result.calls()).hasSize(enabled ? 1 : 2);
        assertThat(result.resolvedInference()).hasSize(enabled ? 1 : 2);
        assertThat(result.resolvedInference().values()).allSatisfy(inference -> {
            assertThat(inference.maxOutputTokens()).isEqualTo(12288);
            assertThat(inference.options().temperature()).isEqualTo(0.2d);
        });
    }

    @Test
    void rejectsPartialOrMismatchedInferenceMappings() {
        var calls = calls();
        var inference = PushSemanticResolvedInferenceManifest.resolve(
            calls.getFirst().taskType(), ModelConfiguration.DEFAULT);
        assertThatThrownBy(() -> new SharedCallPlan(calls, calls,
            Map.of(calls.getFirst().evaluatorVersion(), inference)))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Resolved inference must cover the exact planned calls");
        assertThatThrownBy(() -> new SharedCallPlan(calls, calls, Map.of()))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Resolved inference must cover the exact planned calls");
    }

    @Test
    void missingFrozenInferenceFailsBeforePlanningAnyProviderCall() {
        var compiler = mock(PushEvaluatorPromptLineageCompiler.class);
        var calls = calls();
        var command = command();
        var materials = List.of(
            material(calls.get(0), "Проверка понятности"),
            material(calls.get(1), "Проверка вежливости")
        );
        when(compiler.resolveEvaluatorMaterials(
            PROJECT_ID,
            command.evaluatorPublication(),
            calls
        )).thenReturn(Mono.just(materials));
        when(command.frozenInferenceManifests()).thenReturn(Map.of());

        assertThatThrownBy(() -> new PushConfigurableEvaluatorSharedCallPlanner(
            compiler,
            true
        ).plan(command, calls).block())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Frozen evaluator inference does not cover exact material");
        verify(compiler, org.mockito.Mockito.never()).sharedPrompt(anyList());
    }

    private static Map<String, PushSemanticResolvedInferenceManifest.Manifest> frozen(
        List<ResolvedEvaluatorMaterial> materials
    ) {
        Map<String, PushSemanticResolvedInferenceManifest.Manifest> frozen =
            new LinkedHashMap<>();
        for (ResolvedEvaluatorMaterial material : materials) {
            frozen.put(
                material.input().evaluatorVersion(),
                PushSemanticResolvedInferenceManifest.resolve(
                    material.input().taskType(),
                    material.instruction().modelConfiguration()
                )
            );
        }
        return Map.copyOf(frozen);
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
