package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorExecutionContextReader.Context;
import com.svedentsov.qa.pushquality.application.PushEvaluatorExecutionContextReader.Source;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PublishedProfile;
import com.svedentsov.qa.pushquality.domain.PushEvaluationProfileSchemaCatalog;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.*;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.Publication;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.*;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorContent;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceContentState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PushEvaluatorExecutionContractServiceTest {
    private static final UUID PROJECT = UUID.randomUUID();
    private static final UUID PROFILE = UUID.randomUUID();
    private static final UUID FAMILY = UUID.randomUUID();
    private static final UUID VERSION_ID = UUID.randomUUID();
    private static final UUID PUBLICATION_ID = UUID.randomUUID();
    private static final String CODE = "TOV_POLITE_YOU";
    private static final String PROMPT = "Оцени текст по сохранённому критерию.";
    private static final Instant NOW = Instant.parse("2026-09-06T12:00:00Z");

    private final PushEvaluatorExecutionContextReader contexts = mock(PushEvaluatorExecutionContextReader.class);
    private final PushGlobalEvaluatorPort evaluators = mock(PushGlobalEvaluatorPort.class);
    private final PushEvaluatorPromptLineageCompiler lineage = mock(PushEvaluatorPromptLineageCompiler.class);
    private final PushEvaluatorProjectReferenceResolver references = mock(PushEvaluatorProjectReferenceResolver.class);
    private final PushSemanticOllamaCapabilityProbe probe = mock(PushSemanticOllamaCapabilityProbe.class);
    private final PushSemanticTransportConfigurationPort transport = mock(PushSemanticTransportConfigurationPort.class);
    private final PushSemanticTaskContractRegistry contracts = new PushSemanticTaskContractRegistry(
        new PushSemanticRubricRegistry(), new PushSemanticOutputSchemaRegistry());
    private final PushEvaluatorPromptCompiler compiler = new PushEvaluatorPromptCompiler(new PushEvaluatorPromptLintValidator(), contracts);
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final StoredGlobalEvaluatorVersion version = mock(StoredGlobalEvaluatorVersion.class);
    private final StoredGlobalEvaluatorDefinition definition = mock(StoredGlobalEvaluatorDefinition.class);
    private final GlobalEvaluatorContent content = mock(GlobalEvaluatorContent.class);
    private final String promptDigest = compiler.digest(compiler.encode(PROMPT));
    private PushEvaluatorExecutionContractService service;
    private Context context;

    @BeforeEach
    void setUp() {
        when(definition.evaluatorCode()).thenReturn(CODE);
        when(definition.familyCode()).thenReturn("TONE_OF_VOICE");
        when(version.definition()).thenReturn(definition);
        when(version.versionId()).thenReturn(VERSION_ID);
        when(version.version()).thenReturn(1);
        when(version.compiledPrompt()).thenReturn(PROMPT);
        when(version.promptDigest()).thenReturn(promptDigest);
        when(version.contentDigest()).thenReturn("a".repeat(64));
        when(version.runtimeConfiguration()).thenReturn(RuntimeConfiguration.DEFAULT_LLM);
        when(version.modelConfiguration()).thenReturn(ModelConfiguration.DEFAULT);
        when(version.content()).thenReturn(content);
        when(content.requiredReferenceTypes()).thenReturn(Set.of());
        when(evaluators.findVersion(CODE, VERSION_ID)).thenReturn(Mono.just(version));
        when(references.resolveManifest(eq(PROJECT), any(), eq(CODE))).thenReturn(Mono.just(List.of()));
        when(probe.probe()).thenReturn(Mono.just(new PushSemanticOllamaCapabilityProbe.CapabilityDecision(
            PushSemanticOllamaCapabilityProbe.PROFILE_VERSION, true, List.of(), "b".repeat(64))));
        when(transport.current()).thenReturn(new TransportConfiguration("push-semantic-http-transport-v1", 180_000, 10_000, 262_144));
        context = context(RuntimeConfiguration.DEFAULT_LLM, null);
        when(contexts.read(PROJECT, PROFILE, 41)).thenReturn(Mono.just(context));
        instruction(ModelConfiguration.DEFAULT);
        service = service(Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void exactContextReturnsCurrentActualPolicyAndTransportWithoutSourceOrApproval() throws Exception {
        var result = read();
        assertThat(result.status()).isEqualTo(ResolutionStatus.RESOLVED);
        assertThat(result.kind()).isEqualTo(ContractKind.CURRENT_DEPENDENCY_PREVIEW);
        assertThat(result.context().profileVersion()).isEqualTo(41);
        assertThat(result.evaluatorVersion()).isEqualTo(1);
        assertThat(result.context().publicationId()).isEqualTo(PUBLICATION_ID);
        assertThat(result.dependenciesFingerprint()).hasSize(64);
        assertThat(result.resolvedInference().manifestDigest()).isEqualTo(
            PushSemanticResolvedInferenceManifest.resolve(CONFIGURABLE_EVALUATOR_EXECUTE, ModelConfiguration.DEFAULT).manifestDigest());
        assertThat(result.resolvedInference().modelSource()).isEqualTo("PINNED_RUNTIME_POLICY");
        assertThat(result.resolvedInference().projectDefaultModelRevision()).isNull();
        assertThat(result.saved().configuredModelBinding().mode()).isEqualTo(ModelBindingMode.PROJECT_DEFAULT);
        assertThat(result.resolvedInference().providerTimeoutPolicyMillis()).isEqualTo(PushSemanticTaskRuntimePolicy.PROVIDER_TIMEOUT_MILLIS);
        assertThat(result.currentTransport().responseTimeoutMillis()).isEqualTo(180_000);
        assertThat(result.runtimeContracts()).containsKeys("envelopeVersion", "inputResolutionVersion", "batchSanitizerVersion",
            "evidenceCanonicalizerVersion", "campaignContextVersion", "baseOutputSchemaDigest", "securityPolicyDigest");
        assertThat(result.providerCallMade()).isFalse();
        assertThat(result.readinessEvidenceCreated()).isFalse();
        assertThat(mapper.writeValueAsString(result)).doesNotContain(PROMPT, "rawInstruction", "oracle", "messages", "baseUrl");
    }

    @Test
    void authorizationIsLazyAndPrecedesGlobalOrProviderReads() {
        when(contexts.read(PROJECT, PROFILE, 41)).thenReturn(Mono.error(new SecurityException("denied")));
        var pending = service.read(PROJECT, CODE, VERSION_ID, PROFILE, 41);
        verifyNoInteractions(contexts, evaluators, references, probe, transport);
        StepVerifier.create(pending).expectError(SecurityException.class).verify();
        verifyNoInteractions(evaluators, references, probe, transport);
    }

    @Test
    void unboundVersionNeverReadsGlobalMaterial() {
        StepVerifier.create(service.read(PROJECT, CODE, UUID.randomUUID(), PROFILE, 41))
            .expectErrorMessage("VERSION_NOT_BOUND").verify();
        verifyNoInteractions(evaluators, references, probe, transport);
    }

    @Test
    void absentVersionNeverSubstitutesCurrent() {
        when(evaluators.findVersion(CODE, VERSION_ID)).thenReturn(Mono.empty());
        StepVerifier.create(service.read(PROJECT, CODE, VERSION_ID, PROFILE, 41))
            .expectErrorMessage("PUSH_GLOBAL_EVALUATOR_VERSION_NOT_FOUND").verify();
        verifyNoInteractions(references, probe, lineage, transport);
    }

    @Test
    void incompletePublicationRemainsPartialWithoutReconstructionOrProbe() {
        context = context(RuntimeConfiguration.DEFAULT_LLM, "EVALUATOR_PUBLICATION_PROMPT_LINEAGE_UNAVAILABLE");
        when(contexts.read(PROJECT, PROFILE, 41)).thenReturn(Mono.just(context));
        var result = read();
        assertThat(result.status()).isEqualTo(ResolutionStatus.PARTIAL);
        assertThat(result.dependenciesFingerprint()).isNull();
        assertThat(result.resolvedInference()).isNull();
        assertThat(result.blockers()).containsExactly("EVALUATOR_PUBLICATION_PROMPT_LINEAGE_UNAVAILABLE");
        verifyNoInteractions(lineage, probe, references, transport);
    }

    @Test
    void savedRuntimeMismatchCannotReceiveResolvedFingerprint() {
        when(version.runtimeConfiguration()).thenReturn(RuntimeConfiguration.DEFAULT_DETERMINISTIC);
        assertThat(read().blockers()).containsExactly("EVALUATOR_BINDING_MATERIAL_MISMATCH");
        verifyNoInteractions(lineage, probe, references, transport);
    }

    @Test
    void invalidSavedPromptCannotReceiveResolvedFingerprint() {
        when(version.promptDigest()).thenReturn("d".repeat(64));
        assertThat(read().blockers()).containsExactly("EVALUATOR_BINDING_MATERIAL_MISMATCH");
        verifyNoInteractions(lineage, probe, references, transport);
    }

    @Test
    void badPromptLineageFailsClosedAndRedactsError() throws Exception {
        when(lineage.resolveEvaluator(PROJECT, context.publication(), CODE))
            .thenReturn(Mono.error(new IllegalStateException("private-storage-address")));
        var result = read();
        assertThat(result.dependenciesFingerprint()).isNull();
        assertThat(result.blockers()).containsExactly("EVALUATOR_PROMPT_LINEAGE_MISMATCH");
        assertThat(mapper.writeValueAsString(result)).doesNotContain("private-storage-address");
        verifyNoInteractions(probe, references, transport);
    }

    @Test
    void deterministicExecutionDoesNotResolveOrProbeAnyModel() {
        when(version.runtimeConfiguration()).thenReturn(RuntimeConfiguration.DEFAULT_DETERMINISTIC);
        context = context(RuntimeConfiguration.DEFAULT_DETERMINISTIC, null);
        when(contexts.read(PROJECT, PROFILE, 41)).thenReturn(Mono.just(context));
        var result = read();
        assertThat(result.status()).isEqualTo(ResolutionStatus.RESOLVED);
        assertThat(result.modelObservation().state()).isEqualTo(ObservationState.NOT_USED);
        assertThat(result.resolvedInference()).isNull();
        assertThat(result.currentTransport()).isNull();
        verifyNoInteractions(lineage, probe, transport);
    }

    @Test
    void unavailableProbeReturnsPartialWithoutZeroDigest() {
        when(probe.probe()).thenReturn(Mono.error(new IllegalStateException("private-endpoint")));
        var result = read();
        assertThat(result.modelObservation().runtimeFingerprint()).isNull();
        assertThat(result.modelObservation().state()).isEqualTo(ObservationState.UNAVAILABLE);
        assertThat(result.dependenciesFingerprint()).isNull();
        assertThat(result.blockers()).containsExactly("MODEL_OBSERVATION_UNAVAILABLE");
    }

    @Test
    void incompatibleModelRetainsObservedFactsButDoesNotClaimResolved() {
        when(probe.probe()).thenReturn(Mono.just(new PushSemanticOllamaCapabilityProbe.CapabilityDecision(
            "profile", false, List.of(PushSemanticOllamaCapabilityProbe.ProbeMismatch.MANIFEST_MISMATCH), "e".repeat(64))));
        var result = read();
        assertThat(result.modelObservation().runtimeFingerprint()).isEqualTo("e".repeat(64));
        assertThat(result.modelObservation().state()).isEqualTo(ObservationState.INCOMPATIBLE);
        assertThat(result.dependenciesFingerprint()).isNull();
        assertThat(result.blockers()).containsExactly("MODEL_RUNTIME_INCOMPATIBLE");
    }

    @Test
    void capabilityProbeIsBoundedWithoutWaitingForProviderTimeout() {
        when(probe.probe()).thenReturn(Mono.never());
        StepVerifier.withVirtualTime(() -> service.read(PROJECT, CODE, VERSION_ID, PROFILE, 41))
            .thenAwait(Duration.ofSeconds(3)).assertNext(result ->
                assertThat(result.blockers()).containsExactly("MODEL_OBSERVATION_UNAVAILABLE")).verifyComplete();
    }

    @Test
    void missingExactReferenceNeverInventsEmptyValidDictionary() {
        var dependency = new PushEvaluatorProjectReferenceResolver.ReferenceDependency(
            new PushEvaluatorProjectReferenceResolver.ReferenceKey(ReferenceType.BRAND_DICTIONARY, UUID.randomUUID()),
            EvaluatorReferenceContentState.UNAVAILABLE, null, null, null, "REFERENCE_VERSION_UNAVAILABLE");
        when(references.resolveManifest(PROJECT, context.publication(), CODE)).thenReturn(Mono.just(List.of(dependency)));
        var result = read();
        assertThat(result.references()).singleElement().satisfies(value -> {
            assertThat(value.contentDigest()).isNull();
            assertThat(value.sourceEntryCount()).isNull();
            assertThat(value.selectedEntryCount()).isNull();
        });
        assertThat(result.dependenciesFingerprint()).isNull();
    }

    @Test
    void mutableDefinitionMetadataAndObservationTimeDoNotRewriteFingerprint() {
        String first = read().dependenciesFingerprint();
        when(definition.label()).thenReturn("Renamed now");
        when(definition.definitionRevision()).thenReturn(900L);
        service = service(Clock.fixed(NOW.plusSeconds(400), ZoneOffset.UTC));
        var next = read();
        assertThat(next.observedAt()).isEqualTo(NOW.plusSeconds(400));
        assertThat(next.dependenciesFingerprint()).isEqualTo(first);
        verify(definition, never()).label();
        verify(definition, never()).definitionRevision();
    }

    @Test
    void actualOptionsAndTransportChangesChangeDependencyIdentity() {
        String original = read().dependenciesFingerprint();
        var model = new ModelConfiguration(new BigDecimal("0.5"), 2048);
        when(version.modelConfiguration()).thenReturn(model);
        instruction(model);
        String changedOptions = read().dependenciesFingerprint();
        assertThat(changedOptions).isNotNull().isNotEqualTo(original);
        when(transport.current()).thenReturn(new TransportConfiguration("push-semantic-http-transport-v1", 240_000, 10_000, 262_144));
        assertThat(read().dependenciesFingerprint()).isNotNull().isNotEqualTo(changedOptions);
    }

    @Test
    void unavailableTransportCannotBeReplacedByPolicyDefault() {
        when(transport.current()).thenThrow(new IllegalStateException("private-setting"));
        var result = read();
        assertThat(result.currentTransport()).isNull();
        assertThat(result.dependenciesFingerprint()).isNull();
        assertThat(result.blockers()).containsExactly("TRANSPORT_CONFIGURATION_UNAVAILABLE");
    }

    private ExecutionContract read() {
        return service.read(PROJECT, CODE, VERSION_ID, PROFILE, 41).block();
    }

    private PushEvaluatorExecutionContractService service(Clock clock) {
        return new PushEvaluatorExecutionContractService(contexts, evaluators, compiler, lineage, references,
            probe, contracts, transport, mapper, clock);
    }

    private void instruction(ModelConfiguration model) {
        var instruction = new PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction(CONFIGURABLE_EVALUATOR_EXECUTE,
            "global-evaluator-version:" + VERSION_ID + ":1", PROMPT, null, promptDigest, model);
        when(lineage.resolveEvaluator(eq(PROJECT), any(), eq(CODE))).thenReturn(Mono.just(instruction));
    }

    private Context context(RuntimeConfiguration configuration, String reason) {
        boolean llm = configuration.mechanism() == ExecutionMechanism.LLM;
        var binding = new EvaluatorBinding(CODE, "TONE_OF_VOICE", CONFIGURABLE_EVALUATOR_EXECUTE,
            VERSION_ID, 1, "c".repeat(64), llm ? "global-evaluator-version:" + VERSION_ID + ":1" : null,
            llm ? promptDigest : null, configuration);
        List<EvaluatorBinding> bindings = List.of(binding);
        var profile = new PublishedProfile(PROFILE, PROJECT, FAMILY, 41, "PUBLISHED",
            PushEvaluationProfileSchemaCatalog.CURRENT, "f".repeat(64), "ADVISORY", false, null);
        var runtime = PushEvaluatorProfileContracts.RuntimeConfiguration.from(profile);
        if (llm && reason == null) runtime = runtime.withEvaluatorPromptLineage(
            PushEvaluatorProfileContracts.EvaluatorPromptLineage.materialized(bindings, promptDigest));
        Publication publication = new PushEvaluatorProfilePublicationCompiler().compileBindings(
            PROJECT, PROFILE, 41, bindings, runtime, NOW);
        return new Context(Source.EVALUATOR_PUBLICATION, PROJECT, PROFILE, FAMILY, 41, "f".repeat(64),
            PUBLICATION_ID, null, publication, null, reason);
    }
}
