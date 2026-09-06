package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.TransportConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceContentState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.svedentsov.qa.pushquality.application.PushEvaluatorDiagnosticFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PushEvaluatorTestDependencyResolverTest {
    @Test
    void retainedTypedInputUsesFrozenConfigurationAndExactBatchShape() throws Exception {
        var dependencies = resolver.capture(fixture.material(), fixture.version).block();
        var group = com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleGroup.valueOf("STYLE");
        var content = new com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem(
            "source", "a".repeat(64), "Title", "Body", List.of());
        var code = com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleCode.of(CODE, group);
        var evidence = List.of(new com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvidenceSpan(
            com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField.TITLE, 0, 5, "Title"));
        var first = new com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem(
            "first", content.contentHash(), code, content, evidence);
        var second = new com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem(
            "second", content.contentHash(), code, content, evidence);
        var input = new com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput(
            group, "version-1", List.of(first), null, fixture.material().bindings().getFirst().executionConfiguration());
        var restored = mapper.readValue(mapper.writeValueAsBytes(input),
            com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput.class);
        var schemas = new PushSemanticOutputSchemaRegistry();
        var fields = new java.util.HashMap<String, String>();
        for (var key : List.of("rubricVersion", "rubricDigest", "outputContractVersion", "securityPolicyDigest",
            "envelopeVersion", "evidenceCanonicalizerVersion"))
            fields.put(key, dependencies.runtimeContracts().get(key));
        fields.put("effectiveOutputSchemaDigest", schemas.responseSchema(input).schemaDigest());
        var receipt = new PushSemanticRuntimeContractReceipt(PushSemanticRuntimeContractReceipt.VERSION, fields, null);
        var access = mock(PushSemanticBatchAccess.class);
        when(access.projectId()).thenReturn(PROJECT);
        when(access.taskType()).thenReturn(restored.taskType());
        when(access.retentionDeadline()).thenReturn(java.time.Instant.now().plusSeconds(600));
        when(access.taskInputFingerprint()).thenReturn(PushSemanticTaskInputFingerprint.digest(restored));
        var port = mock(PushSemanticBatchReadPort.class);
        var retained = PrivateSemanticBatch.materialize(access, restored);
        when(port.read(access)).thenReturn(Mono.just(retained));
        var reader = new PushEvaluatorBatchRuntimeAttestation(port, schemas);
        assertThat(reader.compare(access, receipt, dependencies).block()).isEqualTo(PushSemanticLlmSettingsPort.Match.MATCH);
        var shared = new com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput(
            group, "version-1", List.of(first, second), null, input.runtimeConfiguration());
        when(access.taskInputFingerprint()).thenReturn(PushSemanticTaskInputFingerprint.digest(shared));
        var retainedShared = PrivateSemanticBatch.materialize(access, shared);
        when(port.read(access)).thenReturn(Mono.just(retainedShared));
        assertThat(reader.compare(access, receipt, dependencies).block()).isEqualTo(PushSemanticLlmSettingsPort.Match.MISMATCH);
    }

    private final PushEvaluatorDiagnosticFixture fixture = new PushEvaluatorDiagnosticFixture();
    private final PushEvaluatorProjectReferenceResolver references = mock(PushEvaluatorProjectReferenceResolver.class);
    private final PushSemanticOllamaCapabilityProbe probe = mock(PushSemanticOllamaCapabilityProbe.class);
    private final PushSemanticTransportConfigurationPort transport = mock(PushSemanticTransportConfigurationPort.class);
    private final PushEvaluatorTestDependencyResolver resolver = fixture.dependencies(references, probe, transport);
    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        when(references.resolveMaterialManifest(eq(PROJECT), any())).thenReturn(Mono.just(List.of()));
        when(probe.probe()).thenReturn(Mono.just(new PushSemanticOllamaCapabilityProbe.CapabilityDecision(
            PushSemanticOllamaCapabilityProbe.PROFILE_VERSION, true, List.of(), "b".repeat(64))));
        when(transport.current()).thenReturn(new TransportConfiguration("push-semantic-http-transport-v1", 180000, 10000, 262144));
    }

    @Test
    void roundTripsSelfValidatingSourceFreeSnapshotAndPinsVersionOwnedInference() throws Exception {
        var material = fixture.material();
        var dependencies = resolver.capture(material, fixture.version).block();
        var json = mapper.writeValueAsString(dependencies);
        var restored = mapper.readValue(json, PushEvaluatorTestDependencies.class);
        assertThat(restored).isEqualTo(dependencies);
        restored.requireMaterial(mapper.readValue(mapper.writeValueAsString(material), PushEvaluatorExecutionMaterial.class));
        assertThat(restored.inference().maxOutputTokens()).isEqualTo(12288);
        assertThat(restored.inference().modelSource()).isEqualTo("SYSTEM_DEFAULT");
        assertThat(restored.runtimeContracts()).containsKeys("inputResolutionVersion", "baseOutputSchemaDigest", "securityPolicyDigest",
            "mappingSourceVersion", "datasetInputCsvVersion", "candidateInputSchemaVersion", "runtimeConfigurationDigest");
        assertThat(restored.compareRuntimeConfiguration(material.bindings().getFirst().executionConfiguration()))
            .isEqualTo(PushSemanticLlmSettingsPort.Match.MATCH);
        assertThat(restored.compareRuntimeConfiguration(RuntimeConfiguration.DEFAULT_DETERMINISTIC))
            .isEqualTo(PushSemanticLlmSettingsPort.Match.MISMATCH);
        assertThat(json).doesNotContain(PROMPT, "rawInstruction", "profileId", "publicationId", "oracle", "endpoint", "password");
        assertThatThrownBy(() -> mapper.readValue(json.replace("180000", "190000"), PushEvaluatorTestDependencies.class))
            .hasMessageContaining("fingerprint mismatch");
    }

    @Test
    void capturesOnlyAfterSubscriptionAndNeverProbesForDeterministicRules() {
        when(fixture.version.runtimeConfiguration()).thenReturn(RuntimeConfiguration.DEFAULT_DETERMINISTIC);
        var material = fixture.material();
        var pending = resolver.capture(material, fixture.version);
        verifyNoInteractions(references, probe, transport);
        var snapshot = pending.block();
        assertThat(snapshot.inference()).isNull();
        assertThat(snapshot.transport()).isNull();
        assertThat(snapshot.capability()).isNull();
        verifyNoInteractions(probe, transport);
    }

    @Test
    void historicalDependenciesWithoutConfigurationDigestRemainUnknown() {
        var current = resolver.capture(fixture.material(), fixture.version).block();
        var historicalContracts = new java.util.HashMap<>(current.runtimeContracts());
        historicalContracts.remove("runtimeConfigurationDigest");
        var historical = new PushEvaluatorTestDependencies(current.snapshotVersion(), current.projectId(), current.evaluatorVersionId(),
            current.materialFingerprint(), current.mechanism(), current.inference(), current.transport(), current.capability(),
            current.references(), historicalContracts, null);
        assertThat(historical.compareRuntimeConfiguration(RuntimeConfiguration.DEFAULT_LLM)).isEqualTo(PushSemanticLlmSettingsPort.Match.UNKNOWN);
        assertThat(current.compareRuntimeConfiguration(null)).isEqualTo(PushSemanticLlmSettingsPort.Match.UNKNOWN);
    }

    @Test
    void modelOrTransportDriftChangesIdentityRatherThanReplacingOldSnapshot() {
        var material = fixture.material();
        var original = resolver.capture(material, fixture.version).block();
        when(transport.current()).thenReturn(new TransportConfiguration("push-semantic-http-transport-v1", 240000, 10000, 262144));
        var changedTransport = resolver.capture(material, fixture.version).block();
        assertThat(changedTransport.fingerprint()).isNotEqualTo(original.fingerprint());
        doAnswer(invocation -> Mono.just(
            new PushSemanticRuntimeCapabilityPort.RuntimeFacts(
                "fixture-runtime-v2", invocation.getArgument(0),
                "fixture-manifest-v2", "fixture-family", "fixture-size",
                "fixture-quantization", 32768, Set.of("completion")
            )
        )).when(fixture.runtimeCapabilities).inspect(anyString());
        assertThat(resolver.capture(material, fixture.version).block().fingerprint()).isNotEqualTo(changedTransport.fingerprint());
        assertThat(original.transport().responseTimeoutMillis()).isEqualTo(180000);
        assertThat(original.capability().profileVersion()).isEqualTo(
            PushSemanticResolvedInferenceManifest.RUNTIME_OBSERVATION_VERSION
        );
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(PushEvaluatorLlmSettingsResolver.Source.class)
    void selectedModelIsObservedAndFrozenForEverySettingsSource(PushEvaluatorLlmSettingsResolver.Source source) {
        var settingsResolver = mock(PushEvaluatorLlmSettingsResolver.class);
        var runtime = mock(PushSemanticRuntimeCapabilityPort.class);
        var dynamic = new PushEvaluatorTestDependencyResolver(
            references,
            probe,
            transport,
            fixture.contracts,
            settingsResolver,
            runtime
        );
        var settings = new PushEvaluatorLlmSettingsResolver.ResolvedSettings(
            PushEvaluatorLlmSettingsResolver.VERSION,
            PROJECT,
            CODE,
            source,
            6,
            0,
            new PushEvaluatorLlmSettingsPort.Values(
                com.svedentsov.qa.pushquality.domain.PushLlmProvider.OLLAMA,
                "custom:14b",
                new BigDecimal("0.28")
            ),
            "c".repeat(64)
        );
        var facts = new PushSemanticRuntimeCapabilityPort.RuntimeFacts(
            "0.18.3",
            "custom:14b",
            "sha256:" + "d".repeat(64),
            "custom",
            "14B",
            "Q4_K_M",
            65_536,
            Set.of("completion")
        );
        when(settingsResolver.resolve(
            eq(PROJECT),
            eq(CODE),
            any()
        )).thenReturn(Mono.just(settings));
        when(runtime.inspect("custom:14b")).thenReturn(Mono.just(facts));

        var captured = dynamic.capture(
            fixture.material(),
            fixture.version
        ).block();

        assertThat(captured.inference().modelName()).isEqualTo("custom:14b");
        assertThat(captured.inference().options().temperature())
            .isEqualTo(0.28d);
        assertThat(captured.inference().runtimeObservation()).isNotNull();
        assertThat(captured.capability().profileVersion())
            .isEqualTo(PushSemanticResolvedInferenceManifest
                .RUNTIME_OBSERVATION_VERSION);
        clearInvocations(settingsResolver, runtime);
        when(runtime.inspect("custom:14b")).thenReturn(Mono.just(facts));

        dynamic.verifyFrozen(
            fixture.material(),
            fixture.version,
            captured
        ).block();

        verifyNoInteractions(settingsResolver);
        verify(runtime).inspect("custom:14b");
    }

    @Test
    void incompatibleModelFailsClosed() {
        doReturn(Mono.just(
            new PushSemanticRuntimeCapabilityPort.RuntimeFacts(
                "fixture-runtime-v1", "other-model", "fixture-manifest-v1",
                "fixture-family", "fixture-size", "fixture-quantization",
                32768, Set.of("completion")
            )
        )).when(fixture.runtimeCapabilities).inspect(anyString());
        assertThatThrownBy(() -> resolver.capture(fixture.material(), fixture.version).block()).hasMessage("TEST_MODEL_INCOMPATIBLE");
    }

    @Test
    void runtimeObservationTimeoutIsBoundedAndDoesNotLeakPrivateException() {
        doReturn(Mono.never()).when(fixture.runtimeCapabilities).inspect(anyString());
        var material = fixture.material();
        StepVerifier.withVirtualTime(() -> resolver.capture(material, fixture.version)).thenAwait(Duration.ofSeconds(4))
            .expectErrorMessage("TEST_MODEL_UNAVAILABLE").verify();
        doReturn(Mono.error(new IllegalStateException("PRIVATE_SECRET"))).when(fixture.runtimeCapabilities).inspect(anyString());
        assertThatThrownBy(() -> resolver.capture(material, fixture.version).block()).hasMessage("TEST_MODEL_UNAVAILABLE").hasNoCause();
    }

    @Test
    void unavailableTransportDoesNotUsePolicyTimeoutAsAnActualSetting() {
        when(transport.current()).thenThrow(new IllegalStateException("PRIVATE_ENDPOINT"));
        assertThatThrownBy(() -> resolver.capture(fixture.material(), fixture.version).block()).hasMessage("TEST_DEPENDENCIES_UNAVAILABLE").hasNoCause();
        verifyNoInteractions(references, probe);
    }

    @Test
    void emptyReferenceResolverIsNotAnAvailableEmptyReferenceSet() {
        when(references.resolveMaterialManifest(eq(PROJECT), any())).thenReturn(Mono.empty());
        assertThatThrownBy(() -> resolver.capture(fixture.material(), fixture.version).block()).hasMessage("TEST_EXACT_REFERENCE_UNAVAILABLE");
        verifyNoInteractions(probe);
    }

    @Test
    void exactReferenceMetadataIsRequiredAndContentIsNotInSnapshot() throws Exception {
        var type = ReferenceType.values()[0];
        when(fixture.content.requiredReferenceTypes()).thenReturn(Set.of(type));
        var material = fixture.factory.freeze(PROJECT, fixture.version, Map.of(type, id(71)), Map.of(type, List.of(id(72)))).block();
        var key = new PushEvaluatorProjectReferenceResolver.ReferenceKey(type, id(71), List.of(id(72)));
        when(references.resolveMaterialManifest(PROJECT, material)).thenReturn(Mono.just(List.of(
            new PushEvaluatorProjectReferenceResolver.ReferenceDependency(key, EvaluatorReferenceContentState.AVAILABLE,
                "d".repeat(64), 100, 1, "AVAILABLE"))));
        var snapshot = resolver.capture(material, fixture.version).block();
        assertThat(snapshot.references().getFirst().selectedEntryIds()).containsExactly(id(72));
        assertThat(mapper.writeValueAsString(snapshot)).doesNotContain("entries", "referenceText", "matchResult");
        when(references.resolveMaterialManifest(PROJECT, material)).thenReturn(Mono.just(List.of(
            new PushEvaluatorProjectReferenceResolver.ReferenceDependency(key, EvaluatorReferenceContentState.UNAVAILABLE,
                null, null, null, "REFERENCE_VERSION_UNAVAILABLE"))));
        clearInvocations(probe);
        assertThatThrownBy(() -> resolver.capture(material, fixture.version).block()).hasMessage("TEST_EXACT_REFERENCE_UNAVAILABLE");
        verifyNoInteractions(probe);
    }

    @Test
    void missingRequiredReferenceAndCrossMaterialAreRejectedEvenWithWellFormedHashes() {
        var original = resolver.capture(fixture.material(), fixture.version).block();
        var other = fixture.factory.freeze(id(99), fixture.version, Map.of(), Map.of()).block();
        assertThatThrownBy(() -> original.requireMaterial(other)).isInstanceOf(IllegalArgumentException.class);
        when(fixture.content.requiredReferenceTypes()).thenReturn(Set.of(ReferenceType.values()[0]));
        var material = fixture.factory.freeze(PROJECT, fixture.version, Map.of(ReferenceType.values()[0], id(71)), Map.of()).block();
        assertThatThrownBy(() -> resolver.capture(material, fixture.version).block()).hasMessage("TEST_DEPENDENCIES_UNAVAILABLE");
    }
}
