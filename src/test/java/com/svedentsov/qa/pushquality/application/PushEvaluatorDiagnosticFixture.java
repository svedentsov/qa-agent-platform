package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorContent;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.LifecycleState;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.mockito.Mockito.*;

/** Real exact prompt/material compilers; synthetic catalog material and no provider. */
final class PushEvaluatorDiagnosticFixture {
    static final UUID PROJECT = id(1), VERSION = id(2), DATASET = id(3), REVISION = id(4), ITEM = id(17);
    static final String CODE = "CHECK_CLARITY", PROMPT = "Приватная инструкция проверки PRIVATE_PROMPT_SENTINEL";
    final PushGlobalEvaluatorPort catalog = mock(PushGlobalEvaluatorPort.class);
    final StoredGlobalEvaluatorDefinition definition = mock(StoredGlobalEvaluatorDefinition.class);
    final StoredGlobalEvaluatorVersion version = mock(StoredGlobalEvaluatorVersion.class);
    final GlobalEvaluatorContent content = mock(GlobalEvaluatorContent.class);
    final PushSemanticTaskContractRegistry contracts = new PushSemanticTaskContractRegistry(
        new PushSemanticRubricRegistry(), new PushSemanticOutputSchemaRegistry());
    final PushEvaluatorPromptCompiler compiler = new PushEvaluatorPromptCompiler(new PushEvaluatorPromptLintValidator(), contracts);
    final PushEvaluatorPromptLineageCompiler lineage = new PushEvaluatorPromptLineageCompiler(
        new PushGlobalEvaluatorPromptMaterialResolver(catalog, compiler));
    final PushEvaluatorSavedVersionMaterialFactory factory = new PushEvaluatorSavedVersionMaterialFactory(compiler, lineage);
    final PushEvaluatorLlmSettingsPort llmSettingsStore = mock(PushEvaluatorLlmSettingsPort.class);
    final PushEvaluatorLlmSettingsResolver llmSettings = new PushEvaluatorLlmSettingsResolver(
        llmSettingsStore, new ObjectMapper());
    final PushSemanticRuntimeCapabilityPort runtimeCapabilities = mock(
        PushSemanticRuntimeCapabilityPort.class
    );

    PushEvaluatorDiagnosticFixture() {
        when(definition.evaluatorCode()).thenReturn(CODE);
        when(definition.familyCode()).thenReturn("STYLE");
        when(definition.lifecycleState()).thenReturn(LifecycleState.DRAFT);
        when(version.definition()).thenReturn(definition);
        when(version.versionId()).thenReturn(VERSION);
        when(version.version()).thenReturn(1);
        when(version.compiledPrompt()).thenReturn(PROMPT);
        when(version.promptDigest()).thenReturn(compiler.digest(compiler.encode(PROMPT)));
        when(version.contentDigest()).thenReturn("a".repeat(64));
        when(version.modelConfiguration()).thenReturn(new ModelConfiguration(new BigDecimal("0.2"), 12288));
        when(version.runtimeConfiguration()).thenReturn(RuntimeConfiguration.DEFAULT_LLM);
        when(version.content()).thenReturn(content);
        when(version.lintIssues()).thenReturn(List.of());
        when(content.requiredReferenceTypes()).thenReturn(Set.of());
        when(content.examples()).thenReturn(List.of());
        when(catalog.findVersion(CODE, VERSION)).thenReturn(Mono.just(version));
        when(llmSettingsStore.findProject(any())).thenReturn(Mono.empty());
        when(llmSettingsStore.findEvaluator(any(), anyString())).thenReturn(Mono.empty());
        when(runtimeCapabilities.inspect(anyString())).thenAnswer(invocation ->
            Mono.just(new PushSemanticRuntimeCapabilityPort.RuntimeFacts(
                "fixture-runtime-v1", invocation.getArgument(0),
                "fixture-manifest-v1", "fixture-family", "fixture-size",
                "fixture-quantization", 32768, Set.of("completion")
            ))
        );
    }

    PushEvaluatorExecutionMaterial material() { return factory.freeze(PROJECT, version, Map.of(), Map.of()).block(); }
    PushEvaluatorTestDependencyResolver dependencies(
        PushEvaluatorProjectReferenceResolver references,
        PushSemanticOllamaCapabilityProbe probe,
        PushSemanticTransportConfigurationPort transport
    ) {
        return new PushEvaluatorTestDependencyResolver(
            references, probe, transport, contracts, llmSettings,
            runtimeCapabilities
        );
    }
    static UUID id(int suffix) { return UUID.fromString("71000000-0000-4000-8000-%012d".formatted(suffix)); }
}
