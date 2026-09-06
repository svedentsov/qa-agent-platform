package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestRunPort.*;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestRunService.Selection;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetInputProjectionPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetInputProjectionPort.InputSnapshot;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetInputProjectionPort.Revision;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.TransportConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.*;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.LifecycleState;
import com.svedentsov.qa.pushquality.infrastructure.ApacheCommonsPushCsvParser;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.*;
import static com.svedentsov.qa.pushquality.application.PushEvaluatorDiagnosticFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Real material, input CSV/mapping and dependency preparation; storage is verified separately on PostgreSQL.
 */
class PushEvaluatorTestRunServiceTest {
    private static final Instant NOW = Instant.parse("2026-09-07T01:00:00Z");
    private final PushEvaluatorDiagnosticFixture fixture = new PushEvaluatorDiagnosticFixture();
    private final PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
    private final PushPermissionPort permissions = mock(PushPermissionPort.class);
    private final PushProjectDictionaryPort dictionaries = mock(PushProjectDictionaryPort.class);
    private final PushDatasetInputProjectionPort inputs = mock(PushDatasetInputProjectionPort.class);
    private final PushEvaluatorTestRunPort runs = mock(PushEvaluatorTestRunPort.class);
    private final PushSemanticOllamaCapabilityProbe probe = mock(PushSemanticOllamaCapabilityProbe.class);
    private final PushSemanticTransportConfigurationPort transport = mock(PushSemanticTransportConfigurationPort.class);
    private final PushEvaluatorProjectReferenceResolver references = new PushEvaluatorProjectReferenceResolver(dictionaries);
    private final PushEvaluatorTestDependencyResolver dependencies = fixture.dependencies(references, probe, transport);
    private final PushEvaluatorMappingSourceReader sources = new PushEvaluatorMappingSourceReader(projects, permissions, inputs,
        new ApacheCommonsPushCsvParser(), new ObjectMapper());
    private final PushEvaluatorTestRunService service = new PushEvaluatorTestRunService(projects, permissions, fixture.catalog, fixture.factory,
        dependencies, sources, references, runs, new PushEvaluatorTestLaunchPolicy(true, true), Clock.fixed(NOW, ZoneOffset.UTC));
    private final com.svedentsov.qa.pushquality.application.port.identity.PushActor identity =
        new com.svedentsov.qa.pushquality.application.port.identity.PushActor("server-actor-id",
            java.util.Optional.of("actor"), com.svedentsov.qa.pushquality.application.port.identity.PushActor.TrustLevel.AUTHENTICATED);
    private final Selection selected = new Selection(DATASET, REVISION, List.of(ITEM), Map.of(), Map.of());

    @BeforeEach
    void setUp() {
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.just(identity));
        when(permissions.require(PUSH_QUALITY_PROFILE_READ)).thenReturn(Mono.empty());
        when(permissions.require(PUSH_QUALITY_PROFILE_EDIT)).thenReturn(Mono.empty());
        when(permissions.requireAdminControlPlane(PUSH_QUALITY_PROMPT_EDIT)).thenReturn(Mono.empty());
        when(inputs.findRevision(PROJECT, DATASET, REVISION)).thenReturn(Mono.just(revision(DatasetPurpose.CALIBRATION)));
        when(inputs.findInputs(PROJECT, DATASET, REVISION, List.of(ITEM))).thenReturn(Flux.just(input(ITEM, 17)));
        when(probe.probe()).thenReturn(Mono.just(new PushSemanticOllamaCapabilityProbe.CapabilityDecision(
            PushSemanticOllamaCapabilityProbe.PROFILE_VERSION, true, List.of(), "b".repeat(64))));
        when(transport.current()).thenReturn(new TransportConfiguration("push-semantic-http-transport-v1", 180000, 10000, 262144));
        when(runs.create(any())).thenAnswer(call -> Mono.just(snapshot(call.getArgument(0), Status.PREPARING, ItemStatus.QUEUED)));
    }

    @Test
    void launchAuthorizesExactSavedDraftVersionAndFreezesServerActorWithoutProfileOrOracle() {
        var result = launch();
        assertThat(result.job().executionScope()).isEqualTo("EVALUATOR_VERSION");
        assertThat(result.job().executionKind()).isEqualTo("EVALUATOR_TEST");
        assertThat(result.job().evidenceRole()).isEqualTo("DIAGNOSTIC");
        assertThat(result.job().createdBy()).isEqualTo("server-actor-id");
        assertThat(result.job().material().bindings().getFirst().evaluatorVersionId()).isEqualTo(VERSION);
        assertThat(result.job().dependencies().inference().maxOutputTokens()).isEqualTo(12288);
        verify(permissions, times(2)).requireAdminControlPlane(PUSH_QUALITY_PROMPT_EDIT);
        verify(permissions, times(2)).require(PUSH_QUALITY_PROFILE_EDIT);
        verifyNoInteractions(dictionaries);
    }

    @Test
    void twentyExplicitItemsUseTheSameSourceOnlyMaterializerAndPreserveRequestedOrder() {
        var ids = IntStream.range(30, 50).mapToObj(PushEvaluatorDiagnosticFixture::id).toList();
        when(inputs.findInputs(PROJECT, DATASET, REVISION, ids)).thenReturn(Flux.fromIterable(ids)
            .map(item -> input(item, ids.indexOf(item) + 31)));
        service.launch(PROJECT, CODE, VERSION, "select-twenty", new Selection(DATASET, REVISION, ids, Map.of(), Map.of())).block();
        var captured = ArgumentCaptor.forClass(Create.class);
        verify(runs).create(captured.capture());
        assertThat(captured.getValue().itemIds()).containsExactlyElementsOf(ids);
        assertThatThrownBy(() -> sources.read(PROJECT, DATASET, REVISION, ids).block()).hasMessage("EVALUATOR_MAPPING_SELECTION_INVALID");
    }

    @Test
    void invalidEmptyDuplicateAndOversizedRequestsNeverSelectAll() {
        for (var ids : List.of(List.<UUID>of(), List.of(ITEM, ITEM),
            IntStream.range(30, 51).mapToObj(PushEvaluatorDiagnosticFixture::id).toList())) {
            assertThatThrownBy(() -> new Selection(DATASET, REVISION, ids, Map.of(), Map.of())).hasMessage("TEST_SELECTION_INVALID");
        }
        verifyNoInteractions(projects, inputs, fixture.catalog, runs, probe);
    }

    @Test
    void launchIsColdAndReauthorizesEverySubscriptionBeforePrivateReads() {
        var pending = service.launch(PROJECT, CODE, VERSION, "once", selected);
        verifyNoInteractions(projects, permissions, fixture.catalog, inputs, runs, probe);
        pending.block();
        clearInvocations(fixture.catalog, inputs, runs, probe);
        when(permissions.require(PUSH_QUALITY_PROFILE_EDIT)).thenReturn(Mono.error(new AccessDeniedException("denied")));
        assertThatThrownBy(pending::block).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(fixture.catalog, inputs, runs, probe);
    }

    @Test
    void missingProjectIsCheckedBeforeGlobalOrPrivateReads() {
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.empty());
        assertThatThrownBy(this::launch).hasMessage("TEST_PROJECT_NOT_FOUND");
        verifyNoInteractions(permissions, fixture.catalog, inputs, runs, probe);
    }

    @Test
    void lackOfGlobalAdministrativePermissionCannotBecomeAProjectOnlyLaunch() {
        when(permissions.requireAdminControlPlane(PUSH_QUALITY_PROMPT_EDIT)).thenReturn(Mono.error(new AccessDeniedException("denied")));
        assertThatThrownBy(this::launch).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(fixture.catalog, inputs, runs, probe);
    }

    @Test
    void permissionRevokedAfterPreparationPreventsPersistence() {
        when(permissions.requireAdminControlPlane(PUSH_QUALITY_PROMPT_EDIT))
            .thenReturn(Mono.empty(), Mono.error(new AccessDeniedException("revoked")));
        assertThatThrownBy(this::launch).isInstanceOf(AccessDeniedException.class);
        verify(fixture.runtimeCapabilities).inspect(anyString());
        verifyNoInteractions(runs);
    }

    @Test
    void identityChangeDuringPreparationCannotAttributeTheJobToAnotherActor() {
        doAnswer(call -> {
            when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.just(new com.svedentsov.qa.pushquality.application.port.identity.PushActor("another", java.util.Optional.ofNullable("another"), com.svedentsov.qa.pushquality.application.port.identity.PushActor.TrustLevel.SERVER_INTERNAL)));
            return Mono.just(new PushSemanticRuntimeCapabilityPort.RuntimeFacts(
                "fixture-runtime-v1", call.getArgument(0),
                "fixture-manifest-v1", "fixture-family", "fixture-size",
                "fixture-quantization", 32768, java.util.Set.of("completion")
            ));
        }).when(fixture.runtimeCapabilities).inspect(anyString());
        assertThatThrownBy(this::launch).hasMessage("TEST_ACTOR_CHANGED");
        verifyNoInteractions(runs);
    }

    @Test
    void otherVersionAndArchivedDefinitionCannotDispatchOrReadInputs() {
        when(fixture.version.versionId()).thenReturn(id(99));
        assertThatThrownBy(this::launch).hasMessage("PUSH_GLOBAL_EVALUATOR_VERSION_NOT_FOUND");
        when(fixture.version.versionId()).thenReturn(VERSION);
        when(fixture.definition.lifecycleState()).thenReturn(LifecycleState.ARCHIVED);
        assertThatThrownBy(this::launch).hasMessage("TEST_EVALUATOR_ARCHIVED");
        verifyNoInteractions(inputs, runs, probe);
    }

    @ParameterizedTest
    @EnumSource(value = DatasetPurpose.class, names = {"HELD_OUT", "SCREENING", "PRODUCTION_MONITORING"})
    void protectedPurposeCannotBeUsedAsDiagnosticInput(DatasetPurpose purpose) {
        when(inputs.findRevision(PROJECT, DATASET, REVISION)).thenReturn(Mono.just(revision(purpose)));
        assertThatThrownBy(this::launch).hasMessage("EVALUATOR_MAPPING_SOURCE_NOT_AVAILABLE");
        verify(inputs, never()).findInputs(any(), any(), any(), any());
        verifyNoInteractions(runs, probe);
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "invalid"})
    void unavailableSelectedInputStopsBeforeModelProbeOrJobCreation(String reason) {
        var source = switch (reason) {
            case "missing" -> Flux.<InputSnapshot>empty();
            default -> Flux.just(new InputSnapshot(PROJECT, DATASET, REVISION, ITEM, 17, 1, "PRIVATE_INVALID_JSON"));
        };
        when(inputs.findInputs(PROJECT, DATASET, REVISION, List.of(ITEM))).thenReturn(source);
        assertThatThrownBy(this::launch).hasMessage("TEST_SELECTED_INPUT_UNAVAILABLE").hasNoCause();
        verifyNoInteractions(runs, probe);
    }

    @Test
    void requiredUnprovidedInputFailsBeforeJobCreation() {
        var runtime = RuntimeConfiguration.DEFAULT_LLM;
        when(fixture.version.runtimeConfiguration()).thenReturn(new RuntimeConfiguration(runtime.configurationVersion(), runtime.mechanism(),
            List.of(new InputVariable("insight", InputSource.INSIGHT_TITLE, true)), runtime.output(), runtime.failureAction(),
            null,
            null));
        assertThatThrownBy(this::launch).hasMessage("TEST_MAPPING_BLOCKED_REQUIRED");
        verifyNoInteractions(runs, probe);
    }

    @Test
    void explicitNonApplicabilityIsPreservedForDiagnosisWithoutInventingACall() {
        var runtime = RuntimeConfiguration.DEFAULT_LLM;
        when(fixture.version.runtimeConfiguration()).thenReturn(new RuntimeConfiguration(runtime.configurationVersion(), runtime.mechanism(),
            runtime.inputs(), runtime.output(), runtime.failureAction(), new ApplicabilityPolicy(ApplicabilityPolicy.VERSION,
            List.of(new ApplicabilityCondition("title", ApplicabilityOperator.EQUALS, List.of("Другой текст"))))));
        var snapshot = launch();
        var selection = sources.readForTest(PROJECT, DATASET, REVISION, List.of(ITEM)).block();
        var projected = new PushConfigurableEvaluatorSelector().selectMaterial(snapshot.job().material(), selection.items().getFirst().content(),
            references.resolveMaterial(PROJECT, snapshot.job().material(), selection.items().getFirst().content()).block());
        assertThat(projected.calls()).isEmpty();
        assertThat(projected.applicabilityFor(CODE)).isEqualTo(
            com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.EvaluationApplicability.NOT_APPLICABLE);
    }

    @Test
    void failedOnlyRetryUsesDurableParentSnapshotAndPassesNoCallerSuppliedSubset() {
        var launched = launch();
        var original = capturedCreate();
        var parent = snapshot(original, Status.FAILED, ItemStatus.FAILED);
        when(runs.find(PROJECT, parent.job().id())).thenReturn(Mono.just(parent));
        when(runs.retryFailed(eq(PROJECT), eq(parent.job().id()), anyString(), eq("server-actor-id"), eq(NOW))).thenReturn(Mono.just(parent));
        clearInvocations(inputs, probe, transport, fixture.catalog);
        var result = service.retryFailed(PROJECT, CODE, VERSION, parent.job().id(), "retry-once").block();
        assertThat(result.job().dependencies()).isEqualTo(launched.job().dependencies());
        verify(runs).retryFailed(PROJECT, parent.job().id(), PushSemanticPromptEnvelopeFactory.rawSha256("retry-once"), "server-actor-id", NOW);
        verify(runs, times(1)).create(any());
        verifyNoInteractions(inputs, probe, transport, fixture.catalog);
    }

    @Test
    void changedCurrentSettingsDoNotReplaceTheDurableParentSnapshotOnRetry() {
        launch();
        var parent = snapshot(capturedCreate(), Status.FAILED, ItemStatus.FAILED);
        when(runs.find(PROJECT, parent.job().id())).thenReturn(Mono.just(parent));
        when(runs.retryFailed(eq(PROJECT), eq(parent.job().id()), anyString(), eq("server-actor-id"), eq(NOW))).thenReturn(Mono.just(parent));
        when(transport.current()).thenReturn(new TransportConfiguration("push-semantic-http-transport-v1", 240000, 10000, 262144));
        clearInvocations(inputs, probe, transport, fixture.catalog);
        assertThat(service.retryFailed(PROJECT, CODE, VERSION, parent.job().id(), "retry").block())
            .isSameAs(parent);
        verify(runs).retryFailed(PROJECT, parent.job().id(), PushSemanticPromptEnvelopeFactory.rawSha256("retry"), "server-actor-id", NOW);
        verifyNoInteractions(inputs, probe, transport, fixture.catalog);
    }

    @Test
    void activeParentAndNoFailedItemsRefuseRetryWithoutReReadingInputs() {
        launch();
        var original = capturedCreate();
        var active = snapshot(original, Status.RUNNING, ItemStatus.RUNNING);
        when(runs.find(PROJECT, active.job().id())).thenReturn(Mono.just(active));
        clearInvocations(inputs, probe, fixture.catalog);
        assertThatThrownBy(() -> service.retryFailed(PROJECT, CODE, VERSION, active.job().id(), "retry").block()).hasMessage("TEST_PARENT_NOT_TERMINAL");
        when(runs.find(PROJECT, active.job().id())).thenReturn(Mono.just(snapshot(original, Status.COMPLETED, ItemStatus.COMPLETED)));
        assertThatThrownBy(() -> service.retryFailed(PROJECT, CODE, VERSION, active.job().id(), "retry").block()).hasMessage("TEST_NO_FAILED_ITEMS");
        verifyNoInteractions(inputs, probe, fixture.catalog);
    }

    @Test
    void readAndCancelCheckExactPathAndCancelDoesNotNeedInputsModelOrGlobalEdit() {
        var snapshot = launch();
        when(runs.find(PROJECT, snapshot.job().id())).thenReturn(Mono.just(snapshot));
        when(runs.cancel(PROJECT, snapshot.job().id(), NOW)).thenReturn(Mono.just(snapshot));
        clearInvocations(inputs, probe, transport, fixture.catalog, permissions);
        when(permissions.requireAdminControlPlane(PUSH_QUALITY_PROMPT_EDIT)).thenReturn(Mono.error(new AccessDeniedException("revoked")));
        assertThat(service.read(PROJECT, CODE, VERSION, snapshot.job().id()).block()).isEqualTo(snapshot);
        assertThatThrownBy(() -> service.cancel(PROJECT, CODE, id(99), snapshot.job().id()).block()).hasMessage("TEST_RUN_NOT_FOUND");
        verify(runs, never()).cancel(any(), any(), any());
        assertThat(service.cancel(PROJECT, CODE, VERSION, snapshot.job().id()).block()).isEqualTo(snapshot);
        verifyNoInteractions(inputs, probe, transport, fixture.catalog);
        verify(permissions, never()).requireAdminControlPlane(any());
    }

    @Test
    void missingKeyAndUnknownErrorsCannotExposePrivateInputOrInternalExceptions() {
        assertThatThrownBy(() -> service.launch(PROJECT, CODE, VERSION, " ", selected).block()).hasMessage("TEST_IDEMPOTENCY_KEY_REQUIRED");
        verifyNoInteractions(projects, fixture.catalog, inputs, runs, probe);
        doReturn(Mono.error(new IllegalStateException("PRIVATE_PAYLOAD"))).when(runs).create(any());
        assertThatThrownBy(this::launch).hasMessage("TEST_PREPARATION_UNAVAILABLE").hasNoCause();
        doReturn(Mono.error(new IllegalStateException())).when(runs).create(any());
        assertThatThrownBy(this::launch).hasMessage("TEST_PREPARATION_UNAVAILABLE").hasNoCause();
        doReturn(Mono.empty()).when(runs).create(any());
        assertThatThrownBy(this::launch).hasMessage("TEST_JOB_PERSISTENCE_UNAVAILABLE");
    }

    @Test
    void anEmptySourceReaderCannotSkipInputValidationAndCreateAJob() {
        var emptySources = mock(PushEvaluatorMappingSourceReader.class);
        when(emptySources.readForTest(PROJECT, DATASET, REVISION, List.of(ITEM))).thenReturn(Mono.empty());
        var strict = new PushEvaluatorTestRunService(projects, permissions, fixture.catalog, fixture.factory, dependencies,
            emptySources, references, runs, new PushEvaluatorTestLaunchPolicy(true, true), Clock.fixed(NOW, ZoneOffset.UTC));
        assertThatThrownBy(() -> strict.launch(PROJECT, CODE, VERSION, "once", selected).block()).hasMessage("TEST_SELECTED_INPUT_UNAVAILABLE");
        verifyNoInteractions(runs, probe);
    }

    @Test
    void cancelRechecksPermissionAfterTheExactJobRead() {
        var snapshot = launch();
        when(runs.find(PROJECT, snapshot.job().id())).thenReturn(Mono.just(snapshot));
        when(permissions.require(PUSH_QUALITY_PROFILE_EDIT)).thenReturn(Mono.empty(), Mono.error(new AccessDeniedException("revoked")));
        assertThatThrownBy(() -> service.cancel(PROJECT, CODE, VERSION, snapshot.job().id()).block()).isInstanceOf(AccessDeniedException.class);
        verify(runs, never()).cancel(any(), any(), any());
    }

    private Snapshot launch() {
        return service.launch(PROJECT, CODE, VERSION, "launch-once", selected).block();
    }

    private Create capturedCreate() {
        var captor = ArgumentCaptor.forClass(Create.class);
        verify(runs).create(captor.capture());
        return captor.getValue();
    }

    private static Revision revision(DatasetPurpose purpose) {
        return new Revision(PROJECT, DATASET, REVISION, 7, purpose, purpose);
    }

    private static InputSnapshot input(UUID id, int ordinal) {
        return new InputSnapshot(PROJECT, DATASET, REVISION, id, ordinal, 3,
            "{\"title\":\"Заголовок %d\",\"body\":\"Описание строки %d PRIVATE_INPUT_SENTINEL\"}".formatted(ordinal, ordinal));
    }

    private static Snapshot snapshot(Create command, Status status, ItemStatus itemStatus) {
        var job = new Job(command.id(), command.projectId(), command.datasetId(), command.datasetRevisionId(), command.material(), command.dependencies(),
            "c".repeat(64), "CALIBRATION", SelectionMode.SELECTED, null, 1, command.itemIds().size(), status, 1, command.actor(), NOW, NOW,
            status == Status.COMPLETED || status == Status.FAILED ? NOW : null);
        return new Snapshot(job, IntStream.range(0, command.itemIds().size()).mapToObj(index -> new SelectedItem(id(index + 501), command.itemIds().get(index),
            index + 1, index + 17, 3, itemStatus, 1, itemStatus == ItemStatus.FAILED ? "PROVIDER_TIMEOUT" : null, null, null)).toList());
    }
}
