package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Scope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.AuthoritativeRun;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.JourneySnapshot;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.JourneyStage;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.ReproductionReceipt;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.ReproductionStatus;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.RunBinding;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.RunExecutionSpec;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.RunPurpose;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.RunStartRequest;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3JourneyPauseContracts.CreatePause;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3JourneyPauseContracts.DecisionCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3JourneyPauseContracts.DecisionState;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3JourneyPauseContracts.PauseView;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3JourneyPauseContracts.Phase;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3JourneyPauseContracts.RegisterCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3JourneyPauseContracts.SelectedRunHandle;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3JourneyPauseContracts.StoreDecision;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3JourneyPauseContracts.StoredDecision;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3JourneyPauseContracts.StoredPause;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3JourneyPauseContracts.UserDecision;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3OfficialRunSource;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3JourneyPauseCoordinator;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3RunContextContracts.CompletedRun;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3RunContextContracts.OfficialRunOption;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3RunContextContracts.RunStatus;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.PostgresJ3JourneyPauseRepository;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyTestFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class J3JourneyPauseCoordinatorTest {

    private static final UUID STEP_ID = uuid("j3-step");
    private static final UUID REQUEST_ID = uuid("j3-request");
    private static final UUID APPROVAL_ID = uuid("j3-approval");
    private static final UUID TASK_ID = uuid("j3-task");
    private static final UUID PROJECT_ID = uuid("j3-project");
    private static final UUID SESSION_ID = uuid("j3-session");
    private static final UUID SOURCE_RUN_ID = uuid("j3-source-run");
    private static final Scope ASSISTANT_SCOPE =
        new Scope("tenant-qa", PROJECT_ID, SESSION_ID);
    private static final Instant REQUESTED_AT = NOW.plusSeconds(15);
    private static final Instant DECIDED_AT = NOW.plusSeconds(40);

    @Test
    void completesReproductionSelectionDecisionAndOfficialHandleLifecycle() {
        PostgresJ3JourneyPauseRepository repository = mock(PostgresJ3JourneyPauseRepository.class);
        J3OfficialRunSource runSource = mock(J3OfficialRunSource.class);
        SecurityContextAccessor identities = mock(SecurityContextAccessor.class);
        AtomicReference<StoredPause> state = new AtomicReference<>();
        AtomicReference<SelectedRunHandle> selectedHandle = new AtomicReference<>();

        JourneySnapshot snapshot = analyzedSnapshot();
        RegisterCommand registration = new RegisterCommand(
            WORKSPACE_ID, JOURNEY_ID, STEP_ID, REQUEST_ID, APPROVAL_ID,
            ASSISTANT_SCOPE, Phase.REPRODUCTION, snapshot);
        RunStartRequest request = reproductionRequest(snapshot);
        CompletedRun completed = completed(request, SOURCE_RUN_ID, "selected-run");
        OfficialRunOption incomplete = new OfficialRunOption(
            "tms:" + uuid("incomplete"), "still running", "platform", RunStatus.INCOMPLETE,
            "ci", "main", NOW.plusSeconds(18), null, 1, 0, 0, false, "running");
        OfficialRunOption unreadable = option(uuid("unreadable"), "unreadable", request);

        when(repository.register(any())).thenAnswer(invocation -> {
            CreatePause create = invocation.getArgument(0);
            StoredPause stored = pending(create);
            state.set(stored);
            return Mono.just(stored);
        });
        when(repository.find(any())).thenAnswer(ignored -> Mono.justOrEmpty(state.get()));
        when(repository.findByRequest(REQUEST_ID, Phase.REPRODUCTION))
            .thenAnswer(ignored -> Mono.justOrEmpty(state.get()));
        when(repository.findByAssistantRun(any(), any(), any(), any(), any()))
            .thenAnswer(ignored -> Mono.justOrEmpty(state.get()));
        when(repository.belongsToScope(any(), any(), any(), any(), any())).thenReturn(Mono.just(true));
        when(runSource.list(any())).thenReturn(Flux.just(incomplete, unreadable, completed.option()));
        when(runSource.readCompleted(any(), any())).thenAnswer(invocation -> {
            UUID sourceId = invocation.getArgument(1);
            return sourceId.equals(SOURCE_RUN_ID)
                ? Mono.just(completed)
                : Mono.error(new IllegalStateException("source unavailable"));
        });
        when(identities.getCurrentTrustedIdentity()).thenReturn(Mono.just(
            new RequestIdentity("approver", "user-42", List.of(), List.of())));
        when(repository.decide(any())).thenAnswer(invocation -> {
            StoreDecision command = invocation.getArgument(0);
            StoredPause decided = decided(state.get(), command, DECIDED_AT);
            state.set(decided);
            return Mono.just(decided);
        });
        when(repository.createSelectedHandle(any(), any(), any(), any(), any()))
            .thenAnswer(invocation -> {
                StoredDecision decision = state.get().decision().orElseThrow();
                SelectedRunHandle handle = new SelectedRunHandle(
                    invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2),
                    decision.selectedSourceRunId().orElseThrow(),
                    decision.selectedSourceDigest().orElseThrow(), invocation.getArgument(3),
                    DECIDED_AT.plusSeconds(1));
                selectedHandle.set(handle);
                return Mono.just(handle);
            });
        when(repository.findSelectedHandle(any()))
            .thenAnswer(ignored -> Mono.justOrEmpty(selectedHandle.get()));

        J3JourneyPauseCoordinator coordinator = new J3JourneyPauseCoordinator(
            repository, runSource, identities, new ObjectMapper());

        StoredPause stored = coordinator.register(registration).block();
        assertThat(stored).isNotNull();
        assertThat(coordinator.find(stored.view().pauseId()).block()).isEqualTo(stored.view());
        assertThat(coordinator.findByAssistantRun(
            uuid("assistant-run"), WORKSPACE_ID, "tenant-qa", PROJECT_ID, SESSION_ID).block())
            .isEqualTo(stored.view());
        assertThat(coordinator.belongsToScope(
            stored.view().pauseId(), WORKSPACE_ID, "tenant-qa", PROJECT_ID, SESSION_ID).block())
            .isTrue();
        assertThat(coordinator.candidates(stored.view().pauseId()).collectList().block())
            .singleElement()
            .satisfies(candidate -> assertThat(candidate.runRef()).isEqualTo(completed.option().runRef()));

        PauseView approved = coordinator.decide(new DecisionCommand(
            stored.view().pauseId(), APPROVAL_ID, UserDecision.APPROVED,
            completed.option().runRef(), "verified reproduction", "approve-reproduction")).block();
        assertThat(approved).isNotNull();
        assertThat(approved.decisionState()).isEqualTo(DecisionState.APPROVED);

        var verified = coordinator.verifiedDecision(registration).block();
        assertThat(verified).isNotNull();
        assertThat(verified.actorId()).isEqualTo("user-42");
        assertThat(verified.selectedRun()).contains(completed);

        SelectedRunHandle handle = coordinator.createSelectedHandle(request, Phase.REPRODUCTION).block();
        assertThat(handle).isNotNull();
        AuthoritativeRun official = coordinator.officialSelected(handle.handleId()).block();
        assertThat(official).isNotNull();
        assertThat(official.locator().provider()).isEqualTo("platform-tms-completed-selection");
        assertThat(official.resultDigest()).isEqualTo(completed.authoritativeRun().resultDigest());
    }

    @Test
    void createsProtectedDraftAndEnforcesDraftAndRejectionDecisionRules() {
        PostgresJ3JourneyPauseRepository repository = mock(PostgresJ3JourneyPauseRepository.class);
        J3OfficialRunSource runSource = mock(J3OfficialRunSource.class);
        SecurityContextAccessor identities = mock(SecurityContextAccessor.class);
        AtomicReference<StoredPause> state = new AtomicReference<>();
        AtomicReference<StoredPause> initial = new AtomicReference<>();
        JourneySnapshot snapshot = reproducedSnapshot();
        RegisterCommand registration = new RegisterCommand(
            WORKSPACE_ID, JOURNEY_ID, uuid("draft-step"), uuid("draft-request"),
            uuid("draft-approval"), ASSISTANT_SCOPE, Phase.DEFECT_DRAFT, snapshot);

        when(repository.register(any())).thenAnswer(invocation -> {
            StoredPause stored = pending(invocation.getArgument(0));
            state.set(stored);
            initial.set(stored);
            return Mono.just(stored);
        });
        when(repository.find(any())).thenAnswer(ignored -> Mono.justOrEmpty(state.get()));
        when(identities.getCurrentTrustedIdentity()).thenReturn(Mono.just(
            new RequestIdentity("draft-reviewer", "draft-reviewer", List.of(), List.of())));
        when(repository.decide(any())).thenAnswer(invocation -> {
            StoreDecision command = invocation.getArgument(0);
            StoredPause decided = decided(state.get(), command, DECIDED_AT);
            state.set(decided);
            return Mono.just(decided);
        });

        J3JourneyPauseCoordinator coordinator = new J3JourneyPauseCoordinator(
            repository, runSource, identities, new ObjectMapper());
        StoredPause stored = coordinator.register(registration).block();

        assertThat(stored).isNotNull();
        assertThat(stored.draft()).isPresent();
        assertThat(stored.title()).hasValueSatisfying(title -> assertThat(title).isNotBlank());
        assertThat(stored.description()).hasValueSatisfying(description ->
            assertThat(description).contains(snapshot.originalRun().locator().externalRunId()));

        assertThatThrownBy(() -> coordinator.decide(new DecisionCommand(
            stored.view().pauseId(), registration.approvalId(), UserDecision.APPROVED,
            "tms:" + SOURCE_RUN_ID, "must not select a run", "bad-draft-selection")).block())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("J3_DEFECT_DRAFT_DECISION_INVALID");
        assertThatThrownBy(() -> coordinator.decide(new DecisionCommand(
            stored.view().pauseId(), uuid("stale-approval"), UserDecision.APPROVED,
            "", "stale approval", "stale-approval")).block())
            .isInstanceOf(SecurityException.class)
            .hasMessage("J3_APPROVAL_IS_NOT_CURRENT");

        PauseView approved = coordinator.decide(new DecisionCommand(
            stored.view().pauseId(), registration.approvalId(), UserDecision.APPROVED,
            "", "draft is correct", "approve-draft")).block();
        assertThat(approved.decisionState()).isEqualTo(DecisionState.APPROVED);
        assertThat(coordinator.verifiedDecision(registration).block())
            .satisfies(verified -> {
                assertThat(verified.draft()).isPresent();
                assertThat(verified.selectedRun()).isEmpty();
            });
        assertThatThrownBy(() -> coordinator.decide(new DecisionCommand(
            stored.view().pauseId(), registration.approvalId(), UserDecision.REJECTED,
            "", "changed decision", "change-draft-decision")).block())
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("J3_PAUSE_ALREADY_DECIDED");

        state.set(initial.get());
        assertThatThrownBy(() -> coordinator.decide(new DecisionCommand(
            stored.view().pauseId(), registration.approvalId(), UserDecision.REJECTED,
            "tms:" + SOURCE_RUN_ID, "reject with run", "bad-rejection")).block())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("J3_REJECT_DECISION_HAS_RUN");
        PauseView rejected = coordinator.decide(new DecisionCommand(
            stored.view().pauseId(), registration.approvalId(), UserDecision.REJECTED,
            "", "draft needs changes", "reject-draft")).block();
        assertThat(rejected.decisionState()).isEqualTo(DecisionState.REJECTED);
        assertThat(coordinator.verifiedDecision(registration).block().decision())
            .isEqualTo(UserDecision.REJECTED);
    }

    private static StoredPause pending(CreatePause create) {
        RegisterCommand command = create.command();
        PauseView view = new PauseView(
            create.pauseId(), command.workspaceId(), command.runId(), command.stepId(), TASK_ID,
            command.requestId(), command.approvalId(), command.phase(),
            command.snapshot().snapshotHash(), create.targetHash(), "requester", REQUESTED_AT,
            "WAITING_APPROVAL", DecisionState.PENDING, Optional.empty(), Optional.empty(),
            Optional.empty(), Optional.empty(), REQUESTED_AT.plusSeconds(1));
        return new StoredPause(view, command.scope(), command.snapshot(), create.draft(),
            create.title(), create.description(), Optional.empty());
    }

    private static StoredPause decided(
        StoredPause stored,
        StoreDecision command,
        Instant decidedAt
    ) {
        Optional<CompletedRun> selected = command.selectedRun();
        StoredDecision decision = new StoredDecision(
            command.decisionId(), command.command().pauseId(), command.command().approvalId(),
            command.command().decision(), command.decidedBy(), command.evidenceHash(),
            selected.map(CompletedRun::sourceRunId), selected.map(CompletedRun::sourceDigest),
            selected, decidedAt, sha("stored-decision"));
        PauseView old = stored.view();
        DecisionState decisionState = command.command().decision() == UserDecision.APPROVED
            ? DecisionState.APPROVED : DecisionState.REJECTED;
        PauseView view = new PauseView(
            old.pauseId(), old.workspaceId(), old.runId(), old.stepId(), old.taskId(),
            old.requestId(), old.approvalId(), old.phase(), old.snapshotHash(), old.targetHash(),
            old.requestedBy(), old.requestedAt(), "READY", decisionState,
            Optional.of(command.decidedBy()), Optional.of(decidedAt), old.draft(),
            Optional.empty(), decidedAt.plusSeconds(1));
        return new StoredPause(view, stored.scope(), stored.snapshot(), stored.draft(),
            stored.title(), stored.description(), Optional.of(decision));
    }

    private static RunStartRequest reproductionRequest(JourneySnapshot snapshot) {
        var recipe = snapshot.analysis().recipe().orElseThrow();
        RunBinding binding = new DefectRunReceiptVerifier().binding(
            SCOPE, RunPurpose.REPRODUCTION, ORIGINAL_COMMIT, recipe.targetTestIds(),
            sha("selected-configuration"), sha("selected-code"));
        return new RunStartRequest(
            REQUEST_ID, "selected-reproduction", binding, recipe.targetTestIds(),
            new RunExecutionSpec(
                recipe.runnerProfile(), recipe.environmentHash(), recipe.inputBundleHash()),
            NOW.plusSeconds(35));
    }

    private static JourneySnapshot reproducedSnapshot() {
        JourneySnapshot analyzed = analyzedSnapshot();
        RunStartRequest request = reproductionRequest(analyzed);
        AuthoritativeRun official = officialForRequest(request, locator("reproduction"),
            NOW.plusSeconds(20));
        var runReceipt = new DefectRunReceiptVerifier().verifyExisting(
            uuid("reproduction-receipt"), SCOPE, official.locator(), request.binding(),
            request.orderedTestIds(), REQUESTED_AT, official);
        ReproductionReceipt unhashed = new ReproductionReceipt(
            runReceipt,
            analyzed.analysis().clusters().stream().map(
                DefectJourneyContracts.FailureCluster::clusterHash).toList(),
            ReproductionStatus.REPRODUCED, NOW.plusSeconds(28),
            DefectJourneyContracts.NO_HASH);
        ReproductionReceipt reproduction = new ReproductionReceipt(
            unhashed.runReceipt(), unhashed.matchedClusterHashes(), unhashed.status(),
            unhashed.createdAt(), DefectJourneyHashing.reproductionReceiptHash(unhashed));
        return withSnapshotHash(new JourneySnapshot(
            analyzed.journeyId(), analyzed.scope(), analyzed.sequence() + 1,
            JourneyStage.REPRODUCED, analyzed.snapshotHash(), analyzed.originalRun(),
            analyzed.analysis(), Optional.of(reproduction), Optional.empty(), Optional.empty(),
            Optional.empty(), Optional.empty(), "reproduced-fixture", sha("reproduced-command"),
            NOW.plusSeconds(29), DefectJourneyContracts.NO_HASH));
    }

    private static CompletedRun completed(
        RunStartRequest request,
        UUID sourceRunId,
        String seed
    ) {
        AuthoritativeRun run = officialForRequest(
            request, locator(seed), NOW.plusSeconds(20));
        return new CompletedRun(option(sourceRunId, seed, request), sourceRunId,
            sha("source-digest:" + seed), run);
    }

    private static OfficialRunOption option(
        UUID sourceRunId,
        String seed,
        RunStartRequest request
    ) {
        return new OfficialRunOption(
            "tms:" + sourceRunId, seed, "platform", RunStatus.FAILED,
            "ci", "main", NOW.plusSeconds(20), NOW.plusSeconds(26),
            request.orderedTestIds().size(), 0, request.orderedTestIds().size(), true, "");
    }

    private static UUID uuid(String seed) {
        return UUID.nameUUIDFromBytes(seed.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
