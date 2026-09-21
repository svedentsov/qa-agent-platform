package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPromptMaterialResolver
    .ResolvedEvaluatorPrompt;
import com.svedentsov.qa.pushquality.application.PushSemanticPromptEnvelopeFactory
        .ProfileTaskInstruction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelBindingMode;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushEvaluatorPromptLineageCompilerTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID VERSION_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000002"
    );

    @Test
    void capturesSemanticPromptOnlyFromThePinnedEvaluatorVersion() {
        PushGlobalEvaluatorPromptMaterialResolver prompts = mock(
                PushGlobalEvaluatorPromptMaterialResolver.class
        );
        PushEvaluatorPromptLineageCompiler compiler =
                new PushEvaluatorPromptLineageCompiler(prompts);
        EvaluatorBinding binding = binding("QUALITY_FRIENDLY_TONE", VERSION_ID);
        ProfileTaskInstruction instruction = instruction();
        when(prompts.resolve(
                binding.evaluatorCode(),
                binding.evaluatorVersionId()
        )).thenReturn(Mono.just(new ResolvedEvaluatorPrompt(
                binding.evaluatorCode(),
                binding.evaluatorVersionId(),
                binding.evaluatorVersion(),
                instruction.promptDigest(),
                new ModelBinding(
                        ModelBindingMode.PROJECT_DEFAULT,
                        null,
                        "model-binding-v1"
                ),
                instruction
        )));

        var lineage = compiler.capture(PROJECT_ID, List.of(binding)).block();

        assertThat(lineage).isNotNull();
        assertThat(lineage.semanticMaterialRequired()).isTrue();
        assertThat(lineage.promptDigest()).isEqualTo(
                instruction.promptDigest()
        );
        assertThat(lineage.matchesBindings(List.of(binding))).isTrue();
        verify(prompts).resolve(
                binding.evaluatorCode(),
                binding.evaluatorVersionId()
        );
    }

    @Test
    void emitsOnlyANonExecutableMarkerForANonLlmEvaluator() {
        PushGlobalEvaluatorPromptMaterialResolver prompts = mock(
                PushGlobalEvaluatorPromptMaterialResolver.class
        );
        PushEvaluatorPromptLineageCompiler compiler =
                new PushEvaluatorPromptLineageCompiler(prompts);
        EvaluatorBinding binding = binding(
                "QUALITY_TITLE_LENGTH",
                VERSION_ID
        );
        when(prompts.resolve(
                binding.evaluatorCode(),
                binding.evaluatorVersionId()
        )).thenReturn(Mono.just(resolved(
                binding,
                instruction(),
                ExecutionMechanism.DETERMINISTIC
        )));

        var lineage = compiler.capture(PROJECT_ID, List.of(binding)).block();

        assertThat(lineage).isNotNull();
        assertThat(lineage.semanticMaterialRequired()).isFalse();
        assertThat(lineage.matchesBindings(List.of(binding))).isTrue();
        verify(prompts).resolve(
                binding.evaluatorCode(),
                binding.evaluatorVersionId()
        );
    }

    @Test
    void emitsNonExecutableMarkerForAnotherNonLlmEvaluator() {
        PushGlobalEvaluatorPromptMaterialResolver prompts = mock(
                PushGlobalEvaluatorPromptMaterialResolver.class
        );
        PushEvaluatorPromptLineageCompiler compiler =
                new PushEvaluatorPromptLineageCompiler(prompts);
        EvaluatorBinding binding = binding(
                "QUALITY_FACT_GROUNDING",
                VERSION_ID
        );
        when(prompts.resolve(
                binding.evaluatorCode(),
                binding.evaluatorVersionId()
        )).thenReturn(Mono.just(resolved(
                binding,
                instruction(),
                ExecutionMechanism.DETERMINISTIC
        )));

        var lineage = compiler.capture(PROJECT_ID, List.of(binding)).block();

        assertThat(lineage).isNotNull();
        assertThat(lineage.semanticMaterialRequired()).isFalse();
        verify(prompts).resolve(
                binding.evaluatorCode(),
                binding.evaluatorVersionId()
        );
    }

    @Test
    void acceptsOneVisiblePromptWithoutAHiddenUserPrompt() {
        PushGlobalEvaluatorPromptMaterialResolver prompts = mock(
                PushGlobalEvaluatorPromptMaterialResolver.class
        );
        PushEvaluatorPromptLineageCompiler compiler =
                new PushEvaluatorPromptLineageCompiler(prompts);
        EvaluatorBinding binding = new EvaluatorBinding(
                "QUALITY_FRIENDLY_TONE",
                "CONTENT_QUALITY",
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                VERSION_ID,
                1,
                "a".repeat(64),
                Map.of("title", "title")
        );
        String visiblePrompt = "Оцени дружелюбность: {{title}}";
        ProfileTaskInstruction instruction = new ProfileTaskInstruction(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                "evaluator-version:" + VERSION_ID + ":1",
                visiblePrompt,
                null,
                PushSemanticPromptEnvelopeFactory.rawSha256(visiblePrompt)
        );
        String immutableSourceDigest = "b".repeat(64);
        when(prompts.resolve(
                binding.evaluatorCode(),
                binding.evaluatorVersionId()
        )).thenReturn(Mono.just(new ResolvedEvaluatorPrompt(
                binding.evaluatorCode(),
                binding.evaluatorVersionId(),
                binding.evaluatorVersion(),
                immutableSourceDigest,
                new ModelBinding(
                        ModelBindingMode.PROJECT_DEFAULT,
                        null,
                        "model-binding-v1"
                ),
                instruction
        )));

        var lineage = compiler.capture(PROJECT_ID, List.of(binding)).block();

        assertThat(lineage).isNotNull();
        assertThat(lineage.promptDigest()).isEqualTo(
                immutableSourceDigest
        );
    }

    @Test
    void capturesSeparatelyConfiguredEvaluatorsWithoutRequiringOneModelConfig() {
        PushGlobalEvaluatorPromptMaterialResolver prompts = mock(
                PushGlobalEvaluatorPromptMaterialResolver.class
        );
        PushEvaluatorPromptLineageCompiler compiler =
                new PushEvaluatorPromptLineageCompiler(prompts);
        UUID conciseVersion = UUID.fromString(
                "10000000-0000-0000-0000-000000000003"
        );
        EvaluatorBinding friendly = binding(
                "QUALITY_FRIENDLY_TONE",
                VERSION_ID
        );
        EvaluatorBinding concise = binding(
                "QUALITY_CONCISE_STYLE",
                conciseVersion
        );
        ProfileTaskInstruction friendlyInstruction = instruction(
                VERSION_ID,
                "Friendly prompt",
                new ModelConfiguration(BigDecimal.valueOf(0.15), 1_200)
        );
        ProfileTaskInstruction conciseInstruction = instruction(
                conciseVersion,
                "Concise prompt",
                ModelConfiguration.DEFAULT
        );
        ResolvedEvaluatorPrompt friendlyPrompt = resolved(
                friendly,
                friendlyInstruction
        );
        ResolvedEvaluatorPrompt concisePrompt = resolved(
                concise,
                conciseInstruction
        );
        when(prompts.resolve(friendly.evaluatorCode(), VERSION_ID))
                .thenReturn(Mono.just(friendlyPrompt));
        when(prompts.resolve(
                concise.evaluatorCode(),
                conciseVersion
        )).thenReturn(Mono.just(concisePrompt));

        var lineage = compiler.capture(
                PROJECT_ID,
                List.of(friendly, concise)
        ).block();

        assertThat(lineage).isNotNull();
        assertThat(lineage.semanticMaterialRequired()).isTrue();
        assertThat(lineage.promptDigest()).hasSize(64);
        assertThat(lineage.matchesBindings(List.of(friendly, concise)))
                .isTrue();
    }

    private static EvaluatorBinding binding(String code, UUID versionId) {
        return new EvaluatorBinding(
                code,
                "CONTENT_QUALITY",
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                versionId,
                1,
                "a".repeat(64)
        );
    }

    private static ProfileTaskInstruction instruction() {
        String prompt = "Видимая инструкция выбранной проверки";
        return new ProfileTaskInstruction(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                "evaluator-version:" + VERSION_ID + ":1",
                prompt,
                null,
                PushSemanticPromptEnvelopeFactory.rawSha256(prompt)
        );
    }

    private static ProfileTaskInstruction instruction(
            UUID versionId,
            String prompt,
            ModelConfiguration configuration
    ) {
        return new ProfileTaskInstruction(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                "evaluator-version:" + versionId + ":1",
                prompt,
                null,
                PushSemanticPromptEnvelopeFactory.rawSha256(prompt),
                configuration
        );
    }

    private static ResolvedEvaluatorPrompt resolved(
            EvaluatorBinding binding,
            ProfileTaskInstruction instruction
    ) {
        return resolved(binding, instruction, ExecutionMechanism.LLM);
    }

    private static ResolvedEvaluatorPrompt resolved(
            EvaluatorBinding binding,
            ProfileTaskInstruction instruction,
            ExecutionMechanism mechanism
    ) {
        RuntimeConfiguration defaults = RuntimeConfiguration.DEFAULT_LLM;
        return new ResolvedEvaluatorPrompt(
                binding.evaluatorCode(),
                binding.evaluatorVersionId(),
                binding.evaluatorVersion(),
                instruction.promptDigest(),
                new ModelBinding(
                        ModelBindingMode.PROJECT_DEFAULT,
                        null,
                        "model-binding-v1"
                ),
                instruction.modelConfiguration(),
                mechanism == ExecutionMechanism.DETERMINISTIC
                        ? RuntimeConfiguration.DEFAULT_DETERMINISTIC
                        : new RuntimeConfiguration(
                                RuntimeConfiguration.VERSION,
                                mechanism,
                                defaults.inputs(),
                                defaults.output(),
                                defaults.failureAction(),
                                null,
                                null
                        ),
                instruction
        );
    }
}
