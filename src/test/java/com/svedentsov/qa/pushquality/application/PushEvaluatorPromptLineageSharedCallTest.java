package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
    .PushGlobalEvaluatorPromptMaterialResolver.ResolvedEvaluatorPrompt;
import com.svedentsov.qa.pushquality.application
    .PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
    .EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
    .EvaluatorPromptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
    .Publication;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .InputVariable;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .ModelBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .ModelBindingMode;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts
    .ExampleKind;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts
    .GlobalEvaluatorExample;
import com.svedentsov.qa.pushquality.domain.PushEvaluationProfileSchemaCatalog;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
    .ReferenceType;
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
import reactor.test.StepVerifier;

import java.time.Instant;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushEvaluatorPromptLineageSharedCallTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "10000000-0000-4000-8000-000000000001"
    );
    private static final EvaluatorRuleGroup GROUP =
        EvaluatorRuleGroup.valueOf("STYLE");

    @Test
    void resolvesExactSharedInstructionAndRejectsTamperedSetIdentity() {
        String rawPrompt = "Оцени каждое правило из входного массива.";
        String promptDigest = PushSemanticPromptEnvelopeFactory.rawSha256(
            rawPrompt
        );
        List<EvaluatorBinding> bindings = List.of(
            binding("CHECK_CLARITY", 1, promptDigest),
            binding("CHECK_POLITENESS", 2, promptDigest)
        );
        PushGlobalEvaluatorPromptMaterialResolver prompts = mock(
            PushGlobalEvaluatorPromptMaterialResolver.class
        );
        for (EvaluatorBinding binding : bindings) {
            when(prompts.resolve(
                binding.evaluatorCode(),
                binding.evaluatorVersionId()
            )).thenReturn(Mono.just(resolved(
                binding,
                rawPrompt,
                promptDigest
            )));
        }
        PushEvaluatorPromptLineageCompiler compiler =
            new PushEvaluatorPromptLineageCompiler(prompts);
        EvaluatorPromptLineage lineage = compiler.capture(
            PROJECT_ID,
            bindings
        ).block();
        assertThat(lineage).isNotNull();
        Publication publication = publication(bindings, lineage);
        List<ConfigurableEvaluatorTaskInput> singles = inputs(bindings);
        var materials = compiler.resolveEvaluatorMaterials(
            PROJECT_ID,
            publication,
            singles
        ).block();
        assertThat(materials).isNotNull();
        assertThat(materials).allSatisfy(material ->
            assertThat(material.input().items().getFirst()
                .exactDecisionBoundaries())
                .containsExactly(exactBoundary())
        );
        var shared = compiler.sharedPrompt(materials);
        ConfigurableEvaluatorTaskInput sharedInput =
            new ConfigurableEvaluatorTaskInput(
                GROUP,
                shared.instruction().versionBinding(),
                singles.stream().map(call ->
                    call.items().getFirst()).toList(),
                shared.setDigest(),
                RuntimeConfiguration.DEFAULT_LLM
            );

        ProfileTaskInstruction resolved = compiler.resolveEvaluatorSet(
            PROJECT_ID,
            publication,
            sharedInput
        ).block();

        assertThat(resolved).isEqualTo(shared.instruction());
        assertThat(resolved.versionBinding()).matches(
            "evaluator-set:[0-9a-f]{64}"
        );
        assertThat(resolved.rawInstruction()).isEqualTo(rawPrompt);
        for (EvaluatorBinding binding : bindings) {
            // capture + first cached publication compile; set replay reuses it.
            verify(prompts, times(2)).resolve(
                binding.evaluatorCode(),
                binding.evaluatorVersionId()
            );
        }

        String tampered = "8".repeat(64);
        ConfigurableEvaluatorTaskInput tamperedInput =
            new ConfigurableEvaluatorTaskInput(
                GROUP,
                "evaluator-set:" + tampered,
                sharedInput.items(),
                tampered,
                RuntimeConfiguration.DEFAULT_LLM
            );
        StepVerifier.create(compiler.resolveEvaluatorSet(
                PROJECT_ID,
                publication,
                tamperedInput
            ))
            .expectErrorSatisfies(error -> assertThat(error)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Shared evaluator prompt identity changed"))
            .verify();
    }

    @Test
    void preservesExactBoundariesForReferenceBoundPublicationRuntime() {
        String rawPrompt = "Проверь текст по редакционному справочнику.";
        String promptDigest = PushSemanticPromptEnvelopeFactory.rawSha256(
            rawPrompt
        );
        RuntimeConfiguration globalRuntime = RuntimeConfiguration.DEFAULT_LLM;
        UUID referenceVersionId = UUID.fromString(
            "40000000-0000-4000-8000-000000000001"
        );
        var boundInputs = new java.util.ArrayList<>(
            globalRuntime.inputs()
        );
        boundInputs.add(InputVariable.selectedProjectReference(
            "reference_editorial_lexicon",
            true,
            ReferenceType.EDITORIAL_LEXICON,
            referenceVersionId,
            List.of()
        ));
        RuntimeConfiguration publicationRuntime = new RuntimeConfiguration(
            globalRuntime.configurationVersion(),
            globalRuntime.mechanism(),
            boundInputs,
            globalRuntime.output(),
            globalRuntime.failureAction(),
            globalRuntime.applicabilityPolicy(),
            globalRuntime.deterministicConfiguration()
        );
        assertThat(PushGlobalEvaluatorBindingConfiguration
            .matchesPublishedBinding(globalRuntime, publicationRuntime))
            .isTrue();
        assertThat(PushGlobalEvaluatorBindingConfiguration
            .matchesPublishedBinding(publicationRuntime, globalRuntime))
            .isFalse();
        EvaluatorBinding binding = new EvaluatorBinding(
            "CHECK_REFERENCE_BOUNDARY",
            GROUP.name(),
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            UUID.fromString("40000000-0000-4000-8000-000000000002"),
            1,
            "4".repeat(64),
            "global-evaluator-version:"
                + "40000000-0000-4000-8000-000000000002:1",
            promptDigest,
            publicationRuntime
        );
        PushGlobalEvaluatorPromptMaterialResolver prompts = mock(
            PushGlobalEvaluatorPromptMaterialResolver.class
        );
        when(prompts.resolve(
            binding.evaluatorCode(),
            binding.evaluatorVersionId()
        )).thenReturn(Mono.just(new ResolvedEvaluatorPrompt(
            binding.evaluatorCode(),
            binding.evaluatorVersionId(),
            binding.evaluatorVersion(),
            promptDigest,
            new ModelBinding(
                ModelBindingMode.PROJECT_DEFAULT,
                null,
                "push-semantic-model-binding-v1"
            ),
            ModelConfiguration.DEFAULT,
            globalRuntime,
            List.of(exactBoundary()),
            new ProfileTaskInstruction(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                binding.promptVersion(),
                rawPrompt,
                null,
                promptDigest,
                ModelConfiguration.DEFAULT
            )
        )));
        PushEvaluatorPromptLineageCompiler compiler =
            new PushEvaluatorPromptLineageCompiler(prompts);
        EvaluatorPromptLineage lineage = compiler.capture(
            PROJECT_ID,
            List.of(binding)
        ).block();
        assertThat(lineage).isNotNull();
        Publication publication = publication(List.of(binding), lineage);
        ConfigurableEvaluatorTaskInput input = input(
            binding,
            publicationRuntime
        );

        var materials = compiler.resolveEvaluatorMaterials(
            PROJECT_ID,
            publication,
            List.of(input)
        ).block();

        assertThat(materials).singleElement().satisfies(material -> {
            assertThat(material.input().runtimeConfiguration())
                .isEqualTo(publicationRuntime);
            assertThat(material.input().items().getFirst()
                .exactDecisionBoundaries())
                .containsExactly(exactBoundary());
        });
    }

    private static EvaluatorBinding binding(
        String code,
        int suffix,
        String promptDigest
    ) {
        UUID versionId = UUID.nameUUIDFromBytes(
            code.getBytes(java.nio.charset.StandardCharsets.UTF_8)
        );
        return new EvaluatorBinding(
            code,
            GROUP.name(),
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            versionId,
            suffix,
            Integer.toString(suffix).repeat(64),
            "global-evaluator-version:" + versionId + ":" + suffix,
            promptDigest,
            RuntimeConfiguration.DEFAULT_LLM
        );
    }

    private static ResolvedEvaluatorPrompt resolved(
        EvaluatorBinding binding,
        String rawPrompt,
        String promptDigest
    ) {
        ProfileTaskInstruction instruction = new ProfileTaskInstruction(
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            binding.promptVersion(),
            rawPrompt,
            null,
            promptDigest,
            ModelConfiguration.DEFAULT
        );
        return new ResolvedEvaluatorPrompt(
            binding.evaluatorCode(),
            binding.evaluatorVersionId(),
            binding.evaluatorVersion(),
            promptDigest,
            new ModelBinding(
                ModelBindingMode.PROJECT_DEFAULT,
                null,
                "push-semantic-model-binding-v1"
            ),
            ModelConfiguration.DEFAULT,
            RuntimeConfiguration.DEFAULT_LLM,
            List.of(exactBoundary()),
            instruction
        );
    }

    private static GlobalEvaluatorExample exactBoundary() {
        return new GlobalEvaluatorExample(
            ExampleKind.BOUNDARY,
            "Заголовок",
            "Описание",
            Map.of(),
            null,
            List.of(),
            List.of(),
            BigDecimal.ONE,
            "Сообщение соответствует точной границе.",
            true
        );
    }

    private static Publication publication(
        List<EvaluatorBinding> bindings,
        EvaluatorPromptLineage lineage
    ) {
        PushEvaluatorExecutionPlan plan = PushEvaluatorExecutionPlan
            .compileBindings(bindings);
        return new Publication(
            com.svedentsov.qa.pushquality.domain
                .PushEvaluatorProfileContracts.PUBLICATION_VERSION,
            PROJECT_ID,
            UUID.fromString("20000000-0000-4000-8000-000000000001"),
            1,
            bindings,
            plan.digest(),
            Instant.parse("2026-08-30T14:00:00Z"),
            new com.svedentsov.qa.pushquality.domain
                .PushEvaluatorProfileContracts.RuntimeConfiguration(
                com.svedentsov.qa.pushquality.domain
                    .PushEvaluatorProfileContracts
                    .RUNTIME_CONFIGURATION_VERSION,
                UUID.fromString("30000000-0000-4000-8000-000000000001"),
                PushEvaluationProfileSchemaCatalog.CURRENT,
                "f".repeat(64),
                "ADVISORY",
                null,
                lineage
            )
        );
    }

    private static List<ConfigurableEvaluatorTaskInput> inputs(
        List<EvaluatorBinding> bindings
    ) {
        SemanticContentItem content = new SemanticContentItem(
            "row-1",
            "1".repeat(64),
            "Заголовок",
            "Описание",
            List.of(),
            List.of()
        );
        EvidenceSpan evidence = new EvidenceSpan(
            SemanticContentField.TITLE,
            0,
            content.title().codePointCount(0, content.title().length()),
            content.title()
        );
        return bindings.stream().map(binding -> input(
            binding,
            binding.executionConfiguration(),
            content,
            evidence
        )).toList();
    }

    private static ConfigurableEvaluatorTaskInput input(
        EvaluatorBinding binding,
        RuntimeConfiguration runtime
    ) {
        SemanticContentItem content = new SemanticContentItem(
            "row-1",
            "1".repeat(64),
            "Заголовок",
            "Описание",
            List.of(),
            List.of()
        );
        EvidenceSpan evidence = new EvidenceSpan(
            SemanticContentField.TITLE,
            0,
            content.title().codePointCount(0, content.title().length()),
            content.title()
        );
        return input(binding, runtime, content, evidence);
    }

    private static ConfigurableEvaluatorTaskInput input(
        EvaluatorBinding binding,
        RuntimeConfiguration runtime,
        SemanticContentItem content,
        EvidenceSpan evidence
    ) {
        return new ConfigurableEvaluatorTaskInput(
            GROUP,
            "evaluator-version:" + binding.evaluatorVersionId()
                + ":" + binding.evaluatorVersion(),
            List.of(new ConfigurableEvaluatorItem(
                "evaluator:" + binding.evaluatorCode().toLowerCase(),
                content.contentHash(),
                EvaluatorRuleCode.of(binding.evaluatorCode(), GROUP),
                content,
                List.of(evidence)
            )),
            null,
            runtime
        );
    }
}
