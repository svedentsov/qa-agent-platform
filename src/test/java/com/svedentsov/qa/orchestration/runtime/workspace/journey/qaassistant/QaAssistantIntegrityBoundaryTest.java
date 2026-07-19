package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.*;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class QaAssistantIntegrityBoundaryTest {

    private static final String OTHER_HASH = "f".repeat(64);

    @Test
    void planRejectsEveryContextTemplateQuestionAndBindingMutation() {
        AssistantSessionSnapshot ready = ready(QaIntent.J1_REQUIREMENTS_TO_TESTS);
        AssistantPlan plan = ready.latestPlan().orElseThrow();
        AssistantScope scope = ready.scope();
        assertThatCode(() -> QaAssistantIntegrity.requirePlan(scope, ready.intent(), plan))
                .doesNotThrowAnyException();

        rejectedPlan(scope, ready.intent(), plan(plan, OTHER_HASH, plan.intent(), plan.intentTitle(),
                plan.objective(), plan.objectiveHash(), plan.status(), plan.risk(), plan.context(),
                plan.questions(), plan.steps(), true));
        rejectedPlan(scope, ready.intent(), plan(plan, plan.scopeHash(), QaIntent.J5_API_ACCESS_SECURITY,
                plan.intentTitle(), plan.objective(), plan.objectiveHash(), plan.status(), plan.risk(),
                plan.context(), plan.questions(), plan.steps(), true));
        rejectedPlan(scope, ready.intent(), plan(plan, plan.scopeHash(), plan.intent(), "wrong title",
                plan.objective(), plan.objectiveHash(), plan.status(), plan.risk(), plan.context(),
                plan.questions(), plan.steps(), true));
        rejectedPlan(scope, ready.intent(), plan(plan, plan.scopeHash(), plan.intent(), plan.intentTitle(),
                plan.objective(), OTHER_HASH, plan.status(), plan.risk(), plan.context(),
                plan.questions(), plan.steps(), true));
        rejectedPlan(scope, ready.intent(), plan(plan, plan.scopeHash(), plan.intent(), plan.intentTitle(),
                plan.objective(), plan.objectiveHash(), plan.status(), ActionRisk.DANGEROUS,
                plan.context(), plan.questions(), plan.steps(), true));
        rejectedPlan(scope, ready.intent(), plan(plan, plan.scopeHash(), plan.intent(), plan.intentTitle(),
                plan.objective(), plan.objectiveHash(), plan.status(), plan.risk(), plan.context(),
                plan.questions(), plan.steps(), false));

        VerifiedContext firstContext = plan.context().getFirst();
        for (EvidenceRef evidence : List.of(
                evidence(firstContext.evidence(), firstContext.evidence().scopeHash(),
                        firstContext.evidence().kind(), firstContext.evidence().contentHash(),
                        EvidenceIntegrity.UNVERIFIED, firstContext.evidence().observedAt()),
                evidence(firstContext.evidence(), firstContext.evidence().scopeHash(),
                        EvidenceKind.RUN_EVENT, firstContext.evidence().contentHash(),
                        firstContext.evidence().integrity(), firstContext.evidence().observedAt()),
                evidence(firstContext.evidence(), OTHER_HASH, firstContext.evidence().kind(),
                        firstContext.evidence().contentHash(), firstContext.evidence().integrity(),
                        firstContext.evidence().observedAt()),
                evidence(firstContext.evidence(), firstContext.evidence().scopeHash(),
                        firstContext.evidence().kind(), OTHER_HASH, firstContext.evidence().integrity(),
                        firstContext.evidence().observedAt()),
                evidence(firstContext.evidence(), firstContext.evidence().scopeHash(),
                        firstContext.evidence().kind(), firstContext.evidence().contentHash(),
                        firstContext.evidence().integrity(), plan.createdAt().plusSeconds(1)))) {
            List<VerifiedContext> contexts = replaceContext(plan.context(), new VerifiedContext(
                    firstContext.kind(), firstContext.artifactRef(), firstContext.artifactType(),
                    firstContext.schemaVersion(), firstContext.artifactHash(), evidence));
            rejectedPlan(scope, ready.intent(), plan(plan, plan.scopeHash(), plan.intent(),
                    plan.intentTitle(), plan.objective(), plan.objectiveHash(), plan.status(), plan.risk(),
                    contexts, plan.questions(), plan.steps(), true));
        }

        PlanStep firstStep = plan.steps().getFirst();
        for (PlanStep changed : List.of(
                step(firstStep, "unknown-step", firstStep.title(), firstStep.description(),
                        firstStep.effect(), firstStep.requiresApproval(), firstStep.requiredContext(), true),
                step(firstStep, firstStep.stepCode(), "wrong title", firstStep.description(),
                        firstStep.effect(), firstStep.requiresApproval(), firstStep.requiredContext(), true),
                step(firstStep, firstStep.stepCode(), firstStep.title(), "wrong description",
                        firstStep.effect(), firstStep.requiresApproval(), firstStep.requiredContext(), true),
                step(firstStep, firstStep.stepCode(), firstStep.title(), firstStep.description(),
                        StepEffect.CREATES_ARTIFACT, firstStep.requiresApproval(),
                        firstStep.requiredContext(), true),
                step(firstStep, firstStep.stepCode(), firstStep.title(), firstStep.description(),
                        firstStep.effect(), !firstStep.requiresApproval(), firstStep.requiredContext(), true),
                step(firstStep, firstStep.stepCode(), firstStep.title(), firstStep.description(),
                        firstStep.effect(), firstStep.requiresApproval(), List.of(), true),
                step(firstStep, firstStep.stepCode(), firstStep.title(), firstStep.description(),
                        firstStep.effect(), firstStep.requiresApproval(), firstStep.requiredContext(), false))) {
            List<PlanStep> steps = replaceStep(plan.steps(), changed);
            rejectedPlan(scope, ready.intent(), plan(plan, plan.scopeHash(), plan.intent(),
                    plan.intentTitle(), plan.objective(), plan.objectiveHash(), plan.status(), plan.risk(),
                    plan.context(), plan.questions(), steps, true));
        }

        AssistantSessionSnapshot awaiting = awaitingClarification();
        AssistantPlan incomplete = awaiting.latestPlan().orElseThrow();
        ClarificationQuestion question = incomplete.questions().getFirst();
        List<ClarificationQuestion> wrongQuestions = new ArrayList<>(incomplete.questions());
        wrongQuestions.set(0, new ClarificationQuestion("wrong-question", question.contextKind(),
                question.prompt(), true));
        rejectedPlan(awaiting.scope(), awaiting.intent(), plan(incomplete, incomplete.scopeHash(),
                incomplete.intent(), incomplete.intentTitle(), incomplete.objective(),
                incomplete.objectiveHash(), incomplete.status(), incomplete.risk(), incomplete.context(),
                wrongQuestions, incomplete.steps(), true));
    }

    @Test
    void runRejectsBindingApprovalEventAndFinishedEvidenceMutations() {
        AssistantSessionSnapshot runningSnapshot = running(QaIntent.J1_REQUIREMENTS_TO_TESTS, false);
        AssistantPlan plan = runningSnapshot.latestPlan().orElseThrow();
        AssistantRun run = runningSnapshot.activeRun().orElseThrow();
        AssistantScope scope = runningSnapshot.scope();
        assertThatCode(() -> QaAssistantIntegrity.requireRun(scope, plan, run))
                .doesNotThrowAnyException();

        RunBinding binding = run.binding();
        for (RunBinding changed : List.of(
                binding(binding, OTHER_HASH, binding.intent(), binding.planHash(), binding.approvalHash(),
                        binding.stepSetHash(), true),
                binding(binding, binding.scopeHash(), QaIntent.J5_API_ACCESS_SECURITY, binding.planHash(),
                        binding.approvalHash(), binding.stepSetHash(), true),
                binding(binding, binding.scopeHash(), binding.intent(), OTHER_HASH,
                        binding.approvalHash(), binding.stepSetHash(), true),
                binding(binding, binding.scopeHash(), binding.intent(), binding.planHash(),
                        binding.approvalHash(), OTHER_HASH, true),
                binding(binding, binding.scopeHash(), binding.intent(), binding.planHash(),
                        binding.approvalHash(), binding.stepSetHash(), false))) {
            rejectedRun(scope, plan, run(run, changed, run.handle(), run.approval(), run.events(),
                    run.status(), run.outcome(), run.resultDigest(), run.resultEvidence(), run.startedAt(),
                    run.updatedAt(), true), "QA_ASSISTANT_RUN_INVALID");
        }

        OfficialRunHandle handle = run.handle();
        for (OfficialRunHandle changed : List.of(
                new OfficialRunHandle(handle.provider(), handle.externalRunId(), OTHER_HASH,
                        handle.acceptedEvidence(), handle.acceptedAt()),
                new OfficialRunHandle(handle.provider(), handle.externalRunId(), handle.bindingHash(),
                        evidence(handle.acceptedEvidence(), handle.acceptedEvidence().scopeHash(),
                                EvidenceKind.CONTEXT, handle.acceptedEvidence().contentHash(),
                                handle.acceptedEvidence().integrity(), handle.acceptedEvidence().observedAt()),
                        handle.acceptedAt()),
                new OfficialRunHandle(handle.provider(), handle.externalRunId(), handle.bindingHash(),
                        handle.acceptedEvidence(), run.startedAt().plusSeconds(1)))) {
            rejectedRun(scope, plan, run(run, run.binding(), changed, run.approval(), run.events(),
                    run.status(), run.outcome(), run.resultDigest(), run.resultEvidence(), run.startedAt(),
                    run.updatedAt().plusSeconds(2), true), "QA_ASSISTANT_RUN_INVALID");
        }

        AssistantSessionSnapshot eventSnapshot = finished(false);
        AssistantRun eventRun = eventSnapshot.activeRun().orElseThrow();
        AssistantPlan eventPlan = eventSnapshot.latestPlan().orElseThrow();
        ProgressEvent event = eventRun.events().getFirst();
        for (ProgressEvent changed : List.of(
                event(event, 99, event.stepCode(), event.eventArtifactHash(), event.evidence(),
                        event.occurredAt(), true),
                event(event, event.sequence(), "unknown-step", event.eventArtifactHash(), event.evidence(),
                        event.occurredAt(), true),
                event(event, event.sequence(), event.stepCode(), event.eventArtifactHash(),
                        evidence(event.evidence(), event.evidence().scopeHash(), EvidenceKind.CONTEXT,
                                event.evidence().contentHash(), event.evidence().integrity(),
                                event.evidence().observedAt()), event.occurredAt(), true),
                event(event, event.sequence(), event.stepCode(), event.eventArtifactHash(),
                        event.evidence(), event.occurredAt(), false))) {
            List<ProgressEvent> events = new ArrayList<>(eventRun.events());
            events.set(0, changed);
            rejectedRun(scope, eventPlan, run(eventRun, eventRun.binding(), eventRun.handle(),
                    eventRun.approval(), events, eventRun.status(), eventRun.outcome(),
                    eventRun.resultDigest(), eventRun.resultEvidence(), eventRun.startedAt(),
                    eventRun.updatedAt(), true), "QA_ASSISTANT_RUN_EVENT_INVALID");
        }

        AssistantSessionSnapshot finishedSnapshot = finished(false);
        AssistantRun finished = finishedSnapshot.activeRun().orElseThrow();
        AssistantPlan finishedPlan = finishedSnapshot.latestPlan().orElseThrow();
        assertThatCode(() -> QaAssistantIntegrity.requireRun(scope, finishedPlan, finished))
                .doesNotThrowAnyException();
        rejectedRun(scope, finishedPlan, run(finished, finished.binding(), finished.handle(),
                finished.approval(), finished.events(), finished.status(), Optional.of(RunOutcome.FAILED),
                finished.resultDigest(), finished.resultEvidence(), finished.startedAt(),
                finished.updatedAt(), true), "QA_ASSISTANT_FALSE_RUN_OUTCOME");
        rejectedRun(scope, finishedPlan, run(finished, finished.binding(), finished.handle(),
                finished.approval(), finished.events(), finished.status(), finished.outcome(),
                finished.resultDigest(), List.of(evidence(finished.resultEvidence().getFirst(),
                        finished.resultEvidence().getFirst().scopeHash(), EvidenceKind.CONTEXT,
                        finished.resultEvidence().getFirst().contentHash(),
                        finished.resultEvidence().getFirst().integrity(),
                        finished.resultEvidence().getFirst().observedAt())),
                finished.startedAt(), finished.updatedAt(), true),
                "QA_ASSISTANT_FALSE_RUN_OUTCOME");

        AssistantSessionSnapshot dangerous = running(QaIntent.J5_API_ACCESS_SECURITY, true);
        AssistantPlan dangerousPlan = dangerous.latestPlan().orElseThrow();
        AssistantRun dangerousRun = dangerous.activeRun().orElseThrow();
        assertThatCode(() -> QaAssistantIntegrity.requireRun(dangerous.scope(), dangerousPlan,
                dangerousRun)).doesNotThrowAnyException();
        rejectedRun(dangerous.scope(), dangerousPlan, run(dangerousRun, dangerousRun.binding(),
                dangerousRun.handle(), Optional.empty(), dangerousRun.events(), dangerousRun.status(),
                dangerousRun.outcome(), dangerousRun.resultDigest(), dangerousRun.resultEvidence(),
                dangerousRun.startedAt(), dangerousRun.updatedAt(), true),
                "QA_ASSISTANT_RUN_APPROVAL_SHAPE_INVALID");
    }

    @Test
    void snapshotRejectsChainShapeTimeAndHashMutations() {
        AssistantSessionSnapshot ready = ready(QaIntent.J1_REQUIREMENTS_TO_TESTS);
        AssistantSessionSnapshot running = running(QaIntent.J1_REQUIREMENTS_TO_TESTS, false);
        AssistantSessionSnapshot finished = finished(false);
        assertThatCode(() -> QaAssistantIntegrity.requireSnapshot(ready)).doesNotThrowAnyException();
        assertThatCode(() -> QaAssistantIntegrity.requireSnapshot(running)).doesNotThrowAnyException();
        assertThatCode(() -> QaAssistantIntegrity.requireSnapshot(finished)).doesNotThrowAnyException();
        rejectedSnapshot(null, "snapshot");

        AssistantSessionSnapshot initial = created();
        rejectedSnapshot(snapshot(initial, initial.sequence(), initial.state(), initial.eventType(),
                OTHER_HASH, initial.latestPlan(), initial.activeRun(), initial.createdAt(), true),
                "QA_ASSISTANT_INITIAL_PREDECESSOR_INVALID");
        rejectedSnapshot(snapshot(ready, ready.sequence(), ready.state(), ready.eventType(), NO_HASH,
                ready.latestPlan(), ready.activeRun(), ready.createdAt(), true),
                "QA_ASSISTANT_PREDECESSOR_MISSING");
        rejectedSnapshot(snapshot(ready, ready.sequence(), SessionState.PLANNING, ready.eventType(),
                ready.previousSnapshotHash(), ready.latestPlan(), ready.activeRun(), ready.createdAt(), true),
                "QA_ASSISTANT_STATE_SHAPE_INVALID");
        rejectedSnapshot(snapshot(ready, ready.sequence(), ready.state(), ready.eventType(),
                ready.previousSnapshotHash(), ready.latestPlan(), ready.activeRun(),
                ready.latestPlan().orElseThrow().createdAt().minusSeconds(1), true),
                "QA_ASSISTANT_SNAPSHOT_TIME_INVALID");
        rejectedSnapshot(snapshot(running, running.sequence(), running.state(), running.eventType(),
                running.previousSnapshotHash(), running.latestPlan(), running.activeRun(),
                running.activeRun().orElseThrow().updatedAt().minusSeconds(1), true),
                "QA_ASSISTANT_RUN_SNAPSHOT_TIME_INVALID");
        rejectedSnapshot(snapshot(ready, ready.sequence(), ready.state(), ready.eventType(),
                ready.previousSnapshotHash(), ready.latestPlan(), ready.activeRun(), ready.createdAt(), false),
                "QA_ASSISTANT_SNAPSHOT_HASH_INVALID");
    }

    private AssistantSessionSnapshot created() {
        QaAssistantTestFixtures.InMemoryRepository repository = new QaAssistantTestFixtures.InMemoryRepository();
        return QaAssistantTestFixtures.service(repository, new QaAssistantTestFixtures.FakeLauncher())
                .createSession(QaAssistantTestFixtures.createCommand(QaIntent.J1_REQUIREMENTS_TO_TESTS)).block();
    }

    private AssistantSessionSnapshot awaitingClarification() {
        QaAssistantTestFixtures.InMemoryRepository repository = new QaAssistantTestFixtures.InMemoryRepository();
        QaAssistantService service = QaAssistantTestFixtures.service(repository,
                new QaAssistantTestFixtures.FakeLauncher());
        service.createSession(QaAssistantTestFixtures.createCommand(QaIntent.J5_API_ACCESS_SECURITY)).block();
        return service.showPlan(QaAssistantTestFixtures.planCommand(
                QaIntent.J5_API_ACCESS_SECURITY, List.of())).block();
    }

    private AssistantSessionSnapshot ready(QaIntent intent) {
        QaAssistantTestFixtures.InMemoryRepository repository = new QaAssistantTestFixtures.InMemoryRepository();
        return QaAssistantTestFixtures.ready(QaAssistantTestFixtures.service(repository,
                new QaAssistantTestFixtures.FakeLauncher()), intent);
    }

    private AssistantSessionSnapshot running(QaIntent intent, boolean approval) {
        QaAssistantTestFixtures.InMemoryRepository repository = new QaAssistantTestFixtures.InMemoryRepository();
        QaAssistantTestFixtures.FakeLauncher launcher = new QaAssistantTestFixtures.FakeLauncher();
        QaAssistantService service = QaAssistantTestFixtures.service(repository, launcher);
        AssistantSessionSnapshot ready = QaAssistantTestFixtures.ready(service, intent);
        return service.startRun(QaAssistantTestFixtures.startCommand(ready, true, approval)).block();
    }

    private AssistantSessionSnapshot finished(boolean failed) {
        QaAssistantTestFixtures.InMemoryRepository repository = new QaAssistantTestFixtures.InMemoryRepository();
        QaAssistantTestFixtures.FakeLauncher launcher = new QaAssistantTestFixtures.FakeLauncher();
        QaAssistantService service = QaAssistantTestFixtures.service(repository, launcher);
        AssistantSessionSnapshot ready = QaAssistantTestFixtures.ready(service,
                QaIntent.J1_REQUIREMENTS_TO_TESTS);
        AssistantSessionSnapshot running = service.startRun(
                QaAssistantTestFixtures.startCommand(ready, true, false)).block();
        launcher.finished = true;
        launcher.failed = failed;
        return service.synchronizeRun(new SynchronizeRunCommand(running.scope(),
                running.activeRun().orElseThrow().runId(), "boundary-sync",
                QaAssistantTestFixtures.NOW.plusSeconds(20))).block();
    }

    private void rejectedPlan(AssistantScope scope, QaIntent intent, AssistantPlan plan) {
        assertThatThrownBy(() -> QaAssistantIntegrity.requirePlan(scope, intent, plan))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("QA_ASSISTANT_");
    }

    private void rejectedRun(AssistantScope scope, AssistantPlan plan, AssistantRun run, String code) {
        assertThatThrownBy(() -> QaAssistantIntegrity.requireRun(scope, plan, run))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining(code);
    }

    private void rejectedSnapshot(AssistantSessionSnapshot snapshot, String code) {
        assertThatThrownBy(() -> QaAssistantIntegrity.requireSnapshot(snapshot))
                .isInstanceOf(RuntimeException.class).hasMessageContaining(code);
    }

    private EvidenceRef evidence(EvidenceRef base, String scopeHash, EvidenceKind kind,
                                 String contentHash, EvidenceIntegrity integrity, Instant observedAt) {
        return new EvidenceRef(UUID.randomUUID(), scopeHash, kind, contentHash, integrity,
                base.source(), base.subjectId(), observedAt);
    }

    private AssistantPlan plan(AssistantPlan base, String scopeHash, QaIntent intent,
                               String title, String objective, String objectiveHash, PlanStatus status,
                               ActionRisk risk, List<VerifiedContext> context,
                               List<ClarificationQuestion> questions, List<PlanStep> steps,
                               boolean validHash) {
        AssistantPlan draft = new AssistantPlan(base.planId(), scopeHash, intent, title, objective,
                objectiveHash, status, risk, context, questions, base.answers(), steps,
                base.createdAt(), NO_HASH);
        return new AssistantPlan(base.planId(), scopeHash, intent, title, objective, objectiveHash,
                status, risk, context, questions, base.answers(), steps, base.createdAt(),
                validHash ? QaAssistantHashing.planHash(draft) : OTHER_HASH);
    }

    private PlanStep step(PlanStep base, String code, String title, String description,
                          StepEffect effect, boolean approval, List<ContextKind> context,
                          boolean validHash) {
        PlanStep draft = new PlanStep(code, title, description, effect, approval, context, NO_HASH);
        return new PlanStep(code, title, description, effect, approval, context,
                validHash ? QaAssistantHashing.stepHash(draft) : OTHER_HASH);
    }

    private List<VerifiedContext> replaceContext(List<VerifiedContext> contexts,
                                                 VerifiedContext changed) {
        return contexts.stream().map(item -> item.kind() == changed.kind() ? changed : item).toList();
    }

    private List<PlanStep> replaceStep(List<PlanStep> steps, PlanStep changed) {
        List<PlanStep> result = new ArrayList<>(steps);
        result.set(0, changed);
        return result;
    }

    private RunBinding binding(RunBinding base, String scopeHash, QaIntent intent, String planHash,
                               String approvalHash, String stepHash, boolean validHash) {
        RunBinding draft = new RunBinding(scopeHash, intent, planHash, approvalHash, stepHash, NO_HASH);
        return new RunBinding(scopeHash, intent, planHash, approvalHash, stepHash,
                validHash ? QaAssistantHashing.bindingHash(draft) : OTHER_HASH);
    }

    private ProgressEvent event(ProgressEvent base, long sequence, String stepCode,
                                String artifactHash, EvidenceRef evidence, Instant occurredAt,
                                boolean validHash) {
        ProgressEvent draft = new ProgressEvent(sequence, stepCode, base.status(), base.message(),
                artifactHash, evidence, occurredAt, NO_HASH);
        return new ProgressEvent(sequence, stepCode, base.status(), base.message(), artifactHash,
                evidence, occurredAt,
                validHash ? QaAssistantHashing.progressEventHash(draft) : OTHER_HASH);
    }

    private AssistantRun run(AssistantRun base, RunBinding binding, OfficialRunHandle handle,
                             Optional<VerifiedRunApproval> approval, List<ProgressEvent> events,
                             RunStatus status, Optional<RunOutcome> outcome, String resultDigest,
                             List<EvidenceRef> evidence, Instant startedAt, Instant updatedAt,
                             boolean validHash) {
        AssistantRun draft = new AssistantRun(base.runId(), binding, handle, approval, events, status,
                outcome, resultDigest, evidence, startedAt, updatedAt, NO_HASH);
        return new AssistantRun(base.runId(), binding, handle, approval, events, status, outcome,
                resultDigest, evidence, startedAt, updatedAt,
                validHash ? QaAssistantHashing.runHash(draft) : OTHER_HASH);
    }

    private AssistantSessionSnapshot snapshot(AssistantSessionSnapshot base, long sequence,
                                              SessionState state, JournalEventType eventType,
                                              String previousHash, Optional<AssistantPlan> plan,
                                              Optional<AssistantRun> run, Instant createdAt,
                                              boolean validHash) {
        AssistantSessionSnapshot draft = new AssistantSessionSnapshot(base.scope(), sequence,
                base.intent(), state, eventType, previousHash, plan, run, base.lastIdempotencyKey(),
                base.lastCommandHash(), createdAt, NO_HASH);
        return new AssistantSessionSnapshot(base.scope(), sequence, base.intent(), state, eventType,
                previousHash, plan, run, base.lastIdempotencyKey(), base.lastCommandHash(), createdAt,
                validHash ? QaAssistantHashing.snapshotHash(draft) : OTHER_HASH);
    }
}
