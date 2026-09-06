package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorExecutionContextReader.Context;
import com.svedentsov.qa.pushquality.application.PushEvaluatorExecutionContextReader.Source;
import com.svedentsov.qa.pushquality.application.PushEvaluatorInputResolver.SourceState;
import com.svedentsov.qa.pushquality.application.PushEvaluatorMappingSourceReader.PreparedItem;
import com.svedentsov.qa.pushquality.application.PushEvaluatorMappingSourceReader.PreparedSelection;
import com.svedentsov.qa.pushquality.application.PushEvaluatorMappingSourceReader.State;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProjectReferenceResolver.ReferenceKey;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProjectReferenceResolver.ResolvedReferences;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetInputProjectionPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetInputProjectionPort.Revision;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PublishedProfile;
import com.svedentsov.qa.pushquality.domain.PushEvaluationProfileSchemaCatalog;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.*;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorContent;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.DictionaryEntry;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceContentState;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceMaterial;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceSource;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import com.svedentsov.qa.pushquality.infrastructure.ApacheCommonsPushCsvParser;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushEvaluatorMappingPreviewContracts.*;
import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class PushEvaluatorMappingPreviewServiceTest {
    private static final UUID PROJECT = UUID.randomUUID(), PROFILE = UUID.randomUUID(), FAMILY = UUID.randomUUID(),
        VERSION_ID = UUID.randomUUID(), PUBLICATION = UUID.randomUUID(), DATASET = UUID.randomUUID(),
        REVISION = UUID.randomUUID(), ITEM = UUID.randomUUID();
    private static final String CODE = "TOV_POLITE_YOU", PROMPT = "Private saved prompt, never display as input.";
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final PushEvaluatorExecutionContextReader contexts = mock(PushEvaluatorExecutionContextReader.class);
    private final PushGlobalEvaluatorPort evaluators = mock(PushGlobalEvaluatorPort.class);
    private final PushEvaluatorPromptLineageCompiler lineage = mock(PushEvaluatorPromptLineageCompiler.class);
    private final PushEvaluatorMappingSourceReader sources = mock(PushEvaluatorMappingSourceReader.class);
    private final PushEvaluatorProjectReferenceResolver references = mock(PushEvaluatorProjectReferenceResolver.class);
    private final StoredGlobalEvaluatorVersion version = mock(StoredGlobalEvaluatorVersion.class);
    private final StoredGlobalEvaluatorDefinition definition = mock(StoredGlobalEvaluatorDefinition.class);
    private final GlobalEvaluatorContent content = mock(GlobalEvaluatorContent.class);
    private final PushEvaluatorPromptCompiler compiler = new PushEvaluatorPromptCompiler(new PushEvaluatorPromptLintValidator(),
        new PushSemanticTaskContractRegistry(new PushSemanticRubricRegistry(), new PushSemanticOutputSchemaRegistry()));
    private final String promptDigest = compiler.digest(compiler.encode(PROMPT));
    private final PushEvaluatorMappingPreviewService service = new PushEvaluatorMappingPreviewService(
        contexts, evaluators, compiler, lineage, sources, references);
    private Context context;
    private PreparedItem item;

    @BeforeEach
    void setUp() {
        when(definition.evaluatorCode()).thenReturn(CODE);
        when(definition.familyCode()).thenReturn("TONE_OF_VOICE");
        when(version.definition()).thenReturn(definition);
        when(version.versionId()).thenReturn(VERSION_ID);
        when(version.version()).thenReturn(1);
        when(version.compiledPrompt()).thenReturn(PROMPT);
        when(version.promptDigest()).thenReturn(promptDigest);
        when(version.content()).thenReturn(content);
        when(version.modelConfiguration()).thenReturn(ModelConfiguration.DEFAULT);
        when(content.requiredReferenceTypes()).thenReturn(Set.of());
        when(evaluators.findVersion(CODE, VERSION_ID)).thenReturn(Mono.just(version));
        configure(RuntimeConfiguration.DEFAULT_LLM, Map.of(), Map.of());
        when(lineage.resolveEvaluator(eq(PROJECT), any(), eq(CODE))).thenReturn(Mono.just(
            new PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction(CONFIGURABLE_EVALUATOR_EXECUTE,
                "global-evaluator-version:" + VERSION_ID + ":1", PROMPT, null, promptDigest, ModelConfiguration.DEFAULT)));
        when(references.resolve(eq(PROJECT), any(), eq(CODE), any())).thenReturn(Mono.just(ResolvedReferences.empty()));
        item = ready(ITEM, "Hello 🥦", Map.of(InputSource.TITLE, SourceState.VALUE, InputSource.DESCRIPTION, SourceState.VALUE));
        selection(List.of(item));
    }

    @Test
    void exactPreviewUsesTheSameResolverAndPreservesRequestedCoordinatesWithoutRunEvidence() throws Exception {
        var result = read();
        assertThat(result.evaluatorVersionId()).isEqualTo(VERSION_ID);
        assertThat(result.context().profileVersion()).isEqualTo(41);
        assertThat(result.context().publicationId()).isEqualTo(PUBLICATION);
        assertThat(result.dataset().revisionId()).isEqualTo(REVISION);
        assertThat(result.dataset().revisionNumber()).isEqualTo(12);
        assertThat(result.rows()).singleElement().satisfies(row -> {
            assertThat(row.itemId()).isEqualTo(ITEM);
            assertThat(row.ordinal()).isEqualTo(17);
            assertThat(row.itemRevision()).isEqualTo(8L);
            assertThat(row.inputInvocationState()).isEqualTo(InputInvocationState.CALLABLE);
            var resolved = PushEvaluatorInputResolver.resolve(RuntimeConfiguration.DEFAULT_LLM, item.content(), ResolvedReferences.empty(), item.provenance());
            assertThat(row.inputs()).allSatisfy(input -> assertThat(input.valuePreview())
                .isEqualTo(resolved.canonicalUserData().get(input.name())));
        });
        assertThat(result.providerCallMade()).isFalse();
        assertThat(result.readinessEvidenceCreated()).isFalse();
        assertThat(result.inputResolutionVersion()).isEqualTo(PushEvaluatorInputResolver.VERSION);
        assertThat(mapper.writeValueAsString(result)).contains("Hello").doesNotContain(PROMPT, "oracle", "contentHash", "duplicateKey", "rawInstruction");
        assertThat(result.toString()).doesNotContain("Hello", "Private body", PROMPT);
        var order = inOrder(contexts, evaluators, lineage, sources, references);
        order.verify(contexts).read(PROJECT, PROFILE, 41);
        order.verify(evaluators).findVersion(CODE, VERSION_ID);
        order.verify(lineage).resolveEvaluator(PROJECT, context.publication(), CODE);
        order.verify(sources).read(PROJECT, DATASET, REVISION, List.of(ITEM));
        order.verify(references).resolve(PROJECT, context.publication(), CODE, item.content());
    }

    @Test
    void authorizationIsLazyAndRecheckedForEverySubscription() {
        var pending = service.preview(PROJECT, CODE, VERSION_ID, request(List.of(ITEM)));
        verifyNoInteractions(contexts, evaluators, lineage, sources, references);
        assertThat(pending.block()).isNotNull();
        clearInvocations(evaluators, lineage, sources, references);
        when(contexts.read(PROJECT, PROFILE, 41)).thenReturn(Mono.error(new AccessDeniedException("denied")));
        StepVerifier.create(pending).expectError(AccessDeniedException.class).verify();
        verifyNoInteractions(evaluators, lineage, sources, references);
        verify(contexts, times(2)).read(PROJECT, PROFILE, 41);
    }

    @Test
    void unboundOrWrongVersionCannotReadGlobalOrSourceMaterial() {
        StepVerifier.create(service.preview(PROJECT, CODE, UUID.randomUUID(), request(List.of(ITEM))))
            .expectErrorMessage("VERSION_NOT_BOUND").verify();
        verifyNoInteractions(evaluators, lineage, sources, references);
    }

    @Test
    void absentVersionCannotFallBackToCurrent() {
        when(evaluators.findVersion(CODE, VERSION_ID)).thenReturn(Mono.empty());
        StepVerifier.create(service.preview(PROJECT, CODE, VERSION_ID, request(List.of(ITEM))))
            .expectErrorMessage("PUSH_GLOBAL_EVALUATOR_VERSION_NOT_FOUND").verify();
        verifyNoInteractions(lineage, sources, references);
    }

    @Test
    void snapshotOrIncompleteLineageDoesNotMaterializeAnyInput() {
        when(contexts.read(PROJECT, PROFILE, 41)).thenReturn(Mono.just(new Context(context.source(), PROJECT, PROFILE,
            FAMILY, 41, context.profileFingerprint(), PUBLICATION, null, context.publication(), null, "LINEAGE_UNAVAILABLE")));
        StepVerifier.create(service.preview(PROJECT, CODE, VERSION_ID, request(List.of(ITEM))))
            .expectErrorMessage("EVALUATOR_MAPPING_CONTEXT_UNAVAILABLE").verify();
        verifyNoInteractions(evaluators, lineage, sources, references);
    }

    @Test
    void changedSavedRuntimeFailsBeforeSourceRead() {
        when(version.runtimeConfiguration()).thenReturn(RuntimeConfiguration.DEFAULT_DETERMINISTIC);
        StepVerifier.create(service.preview(PROJECT, CODE, VERSION_ID, request(List.of(ITEM))))
            .expectErrorMessage("EVALUATOR_MAPPING_BINDING_UNAVAILABLE").verify();
        verifyNoInteractions(lineage, sources, references);
    }

    @Test
    void changedPromptDigestFailsBeforeSourceRead() {
        when(version.promptDigest()).thenReturn("d".repeat(64));
        StepVerifier.create(service.preview(PROJECT, CODE, VERSION_ID, request(List.of(ITEM))))
            .expectErrorMessage("EVALUATOR_MAPPING_BINDING_UNAVAILABLE").verify();
        verifyNoInteractions(lineage, sources, references);
    }

    @Test
    void mismatchedExactPromptAndPrivateLineageErrorsFailClosed() {
        when(lineage.resolveEvaluator(PROJECT, context.publication(), CODE)).thenReturn(Mono.empty());
        StepVerifier.create(service.preview(PROJECT, CODE, VERSION_ID, request(List.of(ITEM))))
            .expectErrorMessage("EVALUATOR_MAPPING_BINDING_UNAVAILABLE").verify();
        when(lineage.resolveEvaluator(PROJECT, context.publication(), CODE)).thenReturn(Mono.error(new IllegalStateException("private-storage-address")));
        StepVerifier.create(service.preview(PROJECT, CODE, VERSION_ID, request(List.of(ITEM))))
            .expectErrorMessage("EVALUATOR_MAPPING_BINDING_UNAVAILABLE").verify();
        verifyNoInteractions(sources, references);
    }

    @Test
    void revokedSourcePermissionCannotReadReferences() {
        when(sources.read(PROJECT, DATASET, REVISION, List.of(ITEM))).thenReturn(Mono.error(new AccessDeniedException("revoked")));
        StepVerifier.create(service.preview(PROJECT, CODE, VERSION_ID, request(List.of(ITEM))))
            .expectError(AccessDeniedException.class).verify();
        verifyNoInteractions(references);
    }

    @ParameterizedTest
    @EnumSource(value = SourceState.class, names = {"MISSING", "NULL", "EMPTY"})
    void missingRequiredInputKeepsItsOriginalStateAndDoesNotHideOtherResolvedValues(SourceState state) {
        configure(runtime(List.of(new InputVariable("title", InputSource.TITLE, true),
            new InputVariable("insight", InputSource.INSIGHT_TITLE, true))), Map.of(), Map.of());
        item = ready(ITEM, "Allowed value", Map.of(InputSource.TITLE, SourceState.VALUE, InputSource.INSIGHT_TITLE, state));
        selection(List.of(item));
        var row = read().rows().getFirst();
        assertThat(row.inputInvocationState()).isEqualTo(InputInvocationState.BLOCKED_REQUIRED);
        assertThat(row.inputs().getFirst().valuePreview()).isEqualTo("Allowed value");
        assertThat(row.inputs().get(1).sourceState().name()).isEqualTo(state.name());
        assertThat(row.inputs().get(1).resolutionState()).isEqualTo(MappingState.BLOCKED_REQUIRED);
        assertThat(row.inputs().get(1).valuePreview()).isNull();
    }

    @ParameterizedTest
    @EnumSource(value = State.class, names = {"INVALID_SOURCE", "UNAVAILABLE"})
    void unmaterializableRowsAreNotSentToResolverOrReferences(State state) {
        item = new PreparedItem(ITEM, null, null, state, "SOURCE_REASON", Map.of(InputSource.TITLE,
            SourceState.UNAVAILABLE), null, null);
        selection(List.of(item));
        var row = read().rows().getFirst();
        assertThat(row.sourceState().name()).isEqualTo(state.name());
        assertThat(row.inputInvocationState()).isEqualTo(InputInvocationState.NOT_EVALUATED);
        assertThat(row.applicability()).isNull();
        assertThat(row.ordinal()).isNull();
        assertThat(row.inputs()).allSatisfy(input -> assertThat(input.valuePreview()).isNull());
        verifyNoInteractions(references);
    }

    @Test
    void selectedRowsAreResolvedIndividuallyAndInOrder() {
        UUID missingId = UUID.randomUUID(), lastId = UUID.randomUUID();
        var missing = new PreparedItem(missingId, null, null, State.UNAVAILABLE, "SOURCE_ITEM_UNAVAILABLE", Map.of(), null, null);
        selection(List.of(item, missing, ready(lastId, "Second value", item.provenance())));
        var result = service.preview(PROJECT, CODE, VERSION_ID, request(List.of(ITEM, missingId, lastId))).block();
        assertThat(result.rows()).extracting(PreviewRow::itemId).containsExactly(ITEM, missingId, lastId);
        assertThat(result.rows()).extracting(PreviewRow::inputInvocationState)
            .containsExactly(InputInvocationState.CALLABLE, InputInvocationState.NOT_EVALUATED, InputInvocationState.CALLABLE);
        verify(references, times(2)).resolve(eq(PROJECT), eq(context.publication()), eq(CODE), any());
    }

    @Test
    void valueTruncationIsExplicitUnicodeSafeAndDoesNotTruncateRuntimeInput() {
        item = ready(ITEM, "🚀".repeat(MAX_VALUE_CODE_POINTS + 2), item.provenance());
        selection(List.of(item));
        var input = read().rows().getFirst().inputs().getFirst();
        assertThat(input.valueVisibility()).isEqualTo(ValueVisibility.TRUNCATED);
        assertThat(input.valuePreview()).isEqualTo("🚀".repeat(MAX_VALUE_CODE_POINTS));
        assertThat(item.content().title()).isEqualTo("🚀".repeat(MAX_VALUE_CODE_POINTS + 2));
    }

    @Test
    void exactReferenceMetadataIsSeparateFromUserValuesAndNeverExposesDictionaryText() throws Exception {
        UUID dictionaryId = UUID.randomUUID(), entryId = UUID.randomUUID();
        configure(RuntimeConfiguration.DEFAULT_LLM, Map.of(ReferenceType.BRAND_DICTIONARY, dictionaryId),
            Map.of(ReferenceType.BRAND_DICTIONARY, List.of(entryId)));
        InputVariable input = context.publication().bindings().getFirst().executionConfiguration().inputs().getLast();
        var material = new EvaluatorReferenceMaterial(ReferenceType.BRAND_DICTIONARY, null, null, EvaluatorReferenceSource.PROJECT,
            dictionaryId.toString(), "b".repeat(64), EvaluatorReferenceContentState.AVAILABLE, 3, 1, false,
            List.of(new DictionaryEntry(entryId, "private-term", "private-value", "private-note")));
        when(references.resolve(PROJECT, context.publication(), CODE, item.content())).thenReturn(Mono.just(
            new ResolvedReferences(Map.of(ReferenceKey.from(input), material))));
        var result = read();
        var mapped = result.rows().getFirst().inputs().getLast();
        assertThat(mapped.valueVisibility()).isEqualTo(ValueVisibility.REFERENCE_METADATA_ONLY);
        assertThat(mapped.valuePreview()).isNull();
        assertThat(mapped.reference().versionId()).isEqualTo(dictionaryId);
        assertThat(mapped.reference().selectedEntryIds()).containsExactly(entryId);
        assertThat(mapped.reference().contentDigest()).isEqualTo("b".repeat(64));
        assertThat(mapped.reference().sourceEntryCount()).isEqualTo(3);
        assertThat(mapped.reference().selectedEntryCount()).isEqualTo(1);
        assertThat(mapper.writeValueAsString(result)).doesNotContain("private-term", "private-value", "private-note");
    }

    @Test
    void missingExactReferenceDoesNotInventAZeroDigestOrZeroCount() {
        configure(RuntimeConfiguration.DEFAULT_LLM, Map.of(ReferenceType.BRAND_DICTIONARY, UUID.randomUUID()), Map.of());
        var row = read().rows().getFirst();
        assertThat(row.inputInvocationState()).isEqualTo(InputInvocationState.BLOCKED_REQUIRED);
        var reference = row.inputs().getLast().reference();
        assertThat(reference.state()).isEqualTo(ReferenceState.UNAVAILABLE);
        assertThat(reference.contentDigest()).isNull();
        assertThat(reference.selectedEntryCount()).isNull();
    }

    @Test
    void datasetCampaignContextDoesNotInventAnOverride() {
        configure(runtime(List.of(new InputVariable("title", InputSource.TITLE, true),
            InputVariable.typedCampaignContext("facts", true, List.of("/facts")))), Map.of(), Map.of());
        item = ready(ITEM, "Allowed", Map.of(InputSource.TITLE, SourceState.VALUE, InputSource.CAMPAIGN_CONTEXT, SourceState.UNAVAILABLE));
        selection(List.of(item));
        var row = read().rows().getFirst();
        assertThat(row.inputInvocationState()).isEqualTo(InputInvocationState.UNAVAILABLE_SOURCE);
        assertThat(row.inputs().getLast().valuePreview()).isNull();
        assertThat(row.inputs().getLast().sourceState()).isEqualTo(SourceValueState.UNAVAILABLE);
    }

    @Test
    void emptyReferenceResolutionCannotSilentlyDropASelectedRow() {
        when(references.resolve(PROJECT, context.publication(), CODE, item.content())).thenReturn(Mono.empty());
        StepVerifier.create(service.preview(PROJECT, CODE, VERSION_ID, request(List.of(ITEM))))
            .expectErrorMessage("EVALUATOR_MAPPING_INPUT_UNAVAILABLE").verify();
    }

    @Test
    void deterministicMappingNeverResolvesAnLlmPrompt() {
        configure(RuntimeConfiguration.DEFAULT_DETERMINISTIC, Map.of(), Map.of());
        assertThat(read()).isNotNull();
        verifyNoInteractions(lineage);
    }

    @Test
    void actualInputOnlyReaderCsvNormalizationAndResolverProduceMultiRowPreviewWithoutOracle() throws Exception {
        configure(runtime(List.of(new InputVariable("title", InputSource.TITLE, true),
            new InputVariable("insight", InputSource.INSIGHT_TITLE, true))), Map.of(), Map.of());
        UUID missing = UUID.randomUUID();
        var projects = mock(PushProjectScopeAuthorizer.class);
        var permissions = mock(PushPermissionPort.class);
        var projection = mock(PushDatasetInputProjectionPort.class);
        var dictionaries = mock(PushProjectDictionaryPort.class);
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.just(mock(PushActor.class)));
        when(permissions.require(com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_PROFILE_READ)).thenReturn(Mono.empty());
        when(projection.findRevision(PROJECT, DATASET, REVISION)).thenReturn(Mono.just(
            new Revision(PROJECT, DATASET, REVISION, 12, DatasetPurpose.CALIBRATION, DatasetPurpose.CALIBRATION)));
        when(projection.findInputs(PROJECT, DATASET, REVISION, List.of(missing, ITEM))).thenReturn(Flux.just(
            new PushDatasetInputProjectionPort.InputSnapshot(PROJECT, DATASET, REVISION, ITEM, 17, 8,
                mapper.writeValueAsString(Map.of("title", "Cafe\u0301", "body", "Body", "insightTitle", "  Ide\u0301e  ",
                    "insightDescription", "Context", "oracle", "ORACLE_SENTINEL"))),
            new PushDatasetInputProjectionPort.InputSnapshot(PROJECT, DATASET, REVISION, missing, 6, 3,
                mapper.writeValueAsString(Map.of("title", "No insight", "body", "Body")))));
        var reader = new PushEvaluatorMappingSourceReader(projects, permissions, projection, new ApacheCommonsPushCsvParser(), mapper);
        var integrated = new PushEvaluatorMappingPreviewService(contexts, evaluators, compiler, lineage, reader,
            new PushEvaluatorProjectReferenceResolver(dictionaries));
        var result = integrated.preview(PROJECT, CODE, VERSION_ID, request(List.of(missing, ITEM))).block();
        assertThat(result.rows()).extracting(PreviewRow::ordinal).containsExactly(6, 17);
        assertThat(result.rows()).extracting(PreviewRow::inputInvocationState)
            .containsExactly(InputInvocationState.BLOCKED_REQUIRED, InputInvocationState.CALLABLE);
        assertThat(result.rows().getFirst().inputs().getLast().sourceState()).isEqualTo(SourceValueState.MISSING);
        assertThat(result.rows().getLast().inputs()).extracting(InputMapping::valuePreview).containsExactly("Cafe\u0301", "Ide\u0301e");
        assertThat(mapper.writeValueAsString(result)).doesNotContain("ORACLE_SENTINEL", "oracle");
        verifyNoInteractions(dictionaries);
    }

    @Test
    void invalidSelectionIsRejectedBeforeAnyRead() {
        for (var ids : List.of(List.<UUID>of(), List.of(ITEM, ITEM), java.util.Collections.nCopies(11, ITEM))) {
            StepVerifier.create(service.preview(PROJECT, CODE, VERSION_ID, request(ids)))
                .expectErrorMessage("EVALUATOR_MAPPING_SELECTION_INVALID").verify();
        }
        StepVerifier.create(service.preview(PROJECT, CODE, VERSION_ID, new PreviewRequest(PROFILE, 0, DATASET, REVISION, List.of(ITEM))))
            .expectErrorMessage("EVALUATOR_MAPPING_SELECTION_INVALID").verify();
        verifyNoInteractions(contexts, evaluators, lineage, sources, references);
    }

    private Preview read() {
        return service.preview(PROJECT, CODE, VERSION_ID, request(List.of(ITEM))).block();
    }

    private PreviewRequest request(List<UUID> ids) {
        return new PreviewRequest(PROFILE, 41, DATASET, REVISION, ids);
    }

    private void selection(List<PreparedItem> items) {
        var selected = new PreparedSelection(new Revision(PROJECT, DATASET, REVISION, 12, DatasetPurpose.REGRESSION, DatasetPurpose.REGRESSION), items);
        when(sources.read(PROJECT, DATASET, REVISION, items.stream().map(PreparedItem::itemId).toList())).thenReturn(Mono.just(selected));
    }

    private static PreparedItem ready(UUID id, String title, Map<InputSource, SourceState> provenance) {
        return new PreparedItem(id, 17, 8L, State.READY, null, provenance,
            new SemanticContentItem(id.toString(), "a".repeat(64), title, "Private body", List.of(), List.of()), id.toString());
    }

    private static RuntimeConfiguration runtime(List<InputVariable> inputs) {
        return new RuntimeConfiguration(RuntimeConfiguration.VERSION, ExecutionMechanism.LLM, inputs,
            RuntimeConfiguration.DEFAULT_LLM.output(), FailureAction.MARK_FAILED,
            null,
            null);
    }

    private void configure(RuntimeConfiguration global, Map<ReferenceType, UUID> refs, Map<ReferenceType, List<UUID>> entries) {
        when(version.runtimeConfiguration()).thenReturn(global);
        when(content.requiredReferenceTypes()).thenReturn(refs.keySet());
        RuntimeConfiguration bound = PushGlobalEvaluatorBindingConfiguration.bind(version, refs, entries);
        boolean llm = global.mechanism() == ExecutionMechanism.LLM;
        var binding = new EvaluatorBinding(CODE, "TONE_OF_VOICE", CONFIGURABLE_EVALUATOR_EXECUTE, VERSION_ID, 1,
            "c".repeat(64), llm ? "global-evaluator-version:" + VERSION_ID + ":1" : null, llm ? promptDigest : null, bound);
        var profile = new PublishedProfile(PROFILE, PROJECT, FAMILY, 41, "PUBLISHED", PushEvaluationProfileSchemaCatalog.CURRENT,
            "f".repeat(64), "ADVISORY", false, null);
        var runtime = PushEvaluatorProfileContracts.RuntimeConfiguration.from(profile);
        if (llm)
            runtime = runtime.withEvaluatorPromptLineage(PushEvaluatorProfileContracts.EvaluatorPromptLineage.materialized(List.of(binding), promptDigest));
        var publication = new PushEvaluatorProfilePublicationCompiler().compileBindings(PROJECT, PROFILE, 41,
            List.of(binding), runtime, Instant.parse("2026-09-06T12:00:00Z"));
        context = new Context(Source.EVALUATOR_PUBLICATION, PROJECT, PROFILE, FAMILY, 41, "f".repeat(64),
            PUBLICATION, null, publication, null, null);
        when(contexts.read(PROJECT, PROFILE, 41)).thenReturn(Mono.just(context));
    }
}
