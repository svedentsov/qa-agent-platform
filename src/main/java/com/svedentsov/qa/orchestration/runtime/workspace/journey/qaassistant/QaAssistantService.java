package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.*;

@Service
public final class QaAssistantService implements QaAssistantUseCases {

    private static final class UnitTestTransactionBoundary
        implements QaAssistantTransactionBoundary {

        @Override
        public <T> Mono<T> execute(Mono<T> operation) {
            return operation;
        }
    }

    private final QaAssistantRepository repository;
    private final QaAssistantWorkspaceScopeVerifier scopeVerifier;
    private final QaAssistantContextVerifier contextVerifier;
    private final QaAssistantApprovalVerifier approvalVerifier;
    private final QaJourneyLauncherPort launcher;
    private final QaAssistantPlanner planner;
    private final QaAssistantRunVerifier runVerifier;
    private final QaAssistantTransactionBoundary startRunTransactions;

    @Autowired
    public QaAssistantService(
        QaAssistantRepository repository,
        QaAssistantWorkspaceScopeVerifier scopeVerifier,
        QaAssistantContextVerifier contextVerifier,
        QaAssistantApprovalVerifier approvalVerifier,
        QaJourneyLauncherPort launcher,
        QaAssistantPlanner planner,
        QaAssistantRunVerifier runVerifier,
        QaAssistantTransactionBoundary startRunTransactions
    ) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.scopeVerifier = Objects.requireNonNull(scopeVerifier, "scopeVerifier");
        this.contextVerifier = Objects.requireNonNull(contextVerifier, "contextVerifier");
        this.approvalVerifier = Objects.requireNonNull(approvalVerifier, "approvalVerifier");
        this.launcher = Objects.requireNonNull(launcher, "launcher");
        this.planner = Objects.requireNonNull(planner, "planner");
        this.runVerifier = Objects.requireNonNull(runVerifier, "runVerifier");
        this.startRunTransactions = Objects.requireNonNull(
            startRunTransactions, "startRunTransactions");
    }

    /**
     * Constructor for deterministic unit tests that use only in-memory ports.
     * Production composition must use the transaction-boundary constructor above.
     */
    QaAssistantService(
        QaAssistantRepository repository,
        QaAssistantWorkspaceScopeVerifier scopeVerifier,
        QaAssistantContextVerifier contextVerifier,
        QaAssistantApprovalVerifier approvalVerifier,
        QaJourneyLauncherPort launcher,
        QaAssistantPlanner planner,
        QaAssistantRunVerifier runVerifier
    ) {
        this(
            repository, scopeVerifier, contextVerifier, approvalVerifier, launcher,
            planner, runVerifier, new UnitTestTransactionBoundary()
        );
    }

    @Override
    public Mono<AssistantSessionSnapshot> createSession(CreateSessionCommand command) {
        CreateSessionCommand value = Objects.requireNonNull(command, "command");
        String commandHash = QaAssistantHashing.createCommandHash(value);
        return scopeVerifier.verify(value.scope())
            .then(replay(value.scope(), value.idempotencyKey(), commandHash)
                .switchIfEmpty(Mono.defer(() -> repository.latest(value.scope().sessionId())
                    .flatMap(existing -> Mono.<AssistantSessionSnapshot>error(
                        existing.scope().equals(value.scope())
                            ? new IllegalStateException("QA_ASSISTANT_SESSION_ALREADY_EXISTS")
                            : new SecurityException("QA_ASSISTANT_SCOPE_CHANGE_DENIED")
                    ))
                    .switchIfEmpty(Mono.defer(() -> {
                        AssistantSessionSnapshot draft = new AssistantSessionSnapshot(
                            value.scope(), 1, value.intent(), SessionState.PLANNING,
                            JournalEventType.SESSION_CREATED, NO_HASH,
                            Optional.empty(), Optional.empty(), value.idempotencyKey(),
                            commandHash, value.requestedAt(), NO_HASH
                        );
                        return appendExact(withHash(draft));
                    })))));
    }

    @Override
    public Mono<AssistantSessionSnapshot> showPlan(ShowPlanCommand command) {
        ShowPlanCommand value = Objects.requireNonNull(command, "command");
        String commandHash = QaAssistantHashing.showPlanCommandHash(value);
        return scopeVerifier.verify(value.scope())
            .then(replay(value.scope(), value.idempotencyKey(), commandHash)
                .switchIfEmpty(Mono.defer(() -> current(value.scope())
                    .flatMap(current -> {
                        if (current.intent() != value.intent()) {
                            return Mono.error(new SecurityException(
                                "QA_ASSISTANT_INTENT_CHANGE_DENIED"
                            ));
                        }
                        if (current.state() == SessionState.RUNNING
                            || current.state() == SessionState.FINISHED) {
                            return Mono.error(new IllegalStateException(
                                "QA_ASSISTANT_PLAN_AFTER_RUN_DENIED"
                            ));
                        }
                        return contextVerifier.verify(value.scope(), value.contextClaims())
                            .switchIfEmpty(Mono.error(new IllegalStateException(
                                "QA_ASSISTANT_CONTEXT_VERIFICATION_MISSING"
                            )))
                            .map(context -> planner.plan(
                                value.planId(), value.scope(), value.intent(), value.objective(),
                                context, List.of(), value.requestedAt()
                            ))
                            .map(plan -> next(
                                current, state(plan), JournalEventType.PLAN_SHOWN,
                                Optional.of(plan), Optional.empty(), value.idempotencyKey(),
                                commandHash, value.requestedAt()
                            ));
                    })
                    .flatMap(this::appendExact))));
    }

    @Override
    public Mono<AssistantSessionSnapshot> answerClarifications(
        AnswerClarificationsCommand command
    ) {
        AnswerClarificationsCommand value = Objects.requireNonNull(command, "command");
        String commandHash = QaAssistantHashing.answerCommandHash(value);
        return scopeVerifier.verify(value.scope())
            .then(replay(value.scope(), value.idempotencyKey(), commandHash)
                .switchIfEmpty(Mono.defer(() -> current(value.scope())
                    .flatMap(current -> {
                        if (current.state() != SessionState.AWAITING_CLARIFICATION) {
                            return Mono.error(new IllegalStateException(
                                "QA_ASSISTANT_CLARIFICATION_NOT_EXPECTED"
                            ));
                        }
                        AssistantPlan previous = current.latestPlan().orElseThrow();
                        if (!previous.planHash().equals(value.currentPlanHash())) {
                            return Mono.error(new IllegalStateException(
                                "QA_ASSISTANT_STALE_PLAN"
                            ));
                        }
                        requireAnswersBelongToQuestions(previous, value.answers());
                        return contextVerifier.verify(
                                value.scope(), value.additionalContextClaims()
                            )
                            .switchIfEmpty(Mono.error(new IllegalStateException(
                                "QA_ASSISTANT_CONTEXT_VERIFICATION_MISSING"
                            )))
                            .map(additional -> planner.plan(
                                value.planId(), value.scope(), current.intent(),
                                previous.objective(), mergeContext(previous.context(), additional),
                                mergeAnswers(previous.answers(), value.answers()),
                                value.requestedAt()
                            ))
                            .map(plan -> next(
                                current, state(plan), JournalEventType.CLARIFICATION_ANSWERED,
                                Optional.of(plan), Optional.empty(), value.idempotencyKey(),
                                commandHash, value.requestedAt()
                            ));
                    })
                    .flatMap(this::appendExact))));
    }

    @Override
    public Mono<AssistantSessionSnapshot> startRun(StartRunCommand command) {
        StartRunCommand value = Objects.requireNonNull(command, "command");
        String commandHash = QaAssistantHashing.startCommandHash(value);
        Mono<AssistantSessionSnapshot> operation = scopeVerifier.verify(value.scope())
            .then(replay(value.scope(), value.idempotencyKey(), commandHash)
                .switchIfEmpty(Mono.defer(() -> current(value.scope())
                    .flatMap(current -> {
                        if (current.state() != SessionState.READY_TO_RUN) {
                            return Mono.error(new IllegalStateException(
                                "QA_ASSISTANT_PLAN_NOT_READY"
                            ));
                        }
                        if (!value.executionConfirmed()) {
                            return Mono.error(new SecurityException(
                                "QA_ASSISTANT_EXPLICIT_RUN_CONFIRMATION_REQUIRED"
                            ));
                        }
                        AssistantPlan plan = current.latestPlan().orElseThrow();
                        if (!plan.planHash().equals(value.planHash())) {
                            return Mono.error(new IllegalStateException(
                                "QA_ASSISTANT_STALE_PLAN"
                            ));
                        }
                        return verifiedApproval(value, plan)
                            .flatMap(approval -> {
                                StartRunRequest request = request(value, plan, approval);
                                return launcher.start(request)
                                .switchIfEmpty(Mono.error(new IllegalStateException(
                                    "QA_ASSISTANT_REAL_RUN_NOT_ACCEPTED"
                                )))
                                .map(handle -> runVerifier.accepted(
                                    value.scope(), plan, request, handle, approval
                                ));
                            })
                            .map(run -> next(
                                current, SessionState.RUNNING, JournalEventType.RUN_STARTED,
                                current.latestPlan(), Optional.of(run), value.idempotencyKey(),
                                commandHash, run.updatedAt()
                            ));
                    })
                    .flatMap(this::appendExact))));
        return startRunTransactions.execute(operation);
    }

    @Override
    public Mono<AssistantSessionSnapshot> synchronizeRun(
        SynchronizeRunCommand command
    ) {
        SynchronizeRunCommand value = Objects.requireNonNull(command, "command");
        String commandHash = QaAssistantHashing.synchronizeCommandHash(value);
        return scopeVerifier.verify(value.scope())
            .then(replay(value.scope(), value.idempotencyKey(), commandHash)
                .switchIfEmpty(Mono.defer(() -> current(value.scope())
                    .flatMap(current -> {
                        if (current.state() != SessionState.RUNNING) {
                            return Mono.error(new IllegalStateException(
                                "QA_ASSISTANT_RUN_NOT_ACTIVE"
                            ));
                        }
                        AssistantRun active = current.activeRun().orElseThrow();
                        if (!active.runId().equals(value.runId())) {
                            return Mono.error(new SecurityException(
                                "QA_ASSISTANT_RUN_SCOPE_MISMATCH"
                            ));
                        }
                        AssistantPlan plan = current.latestPlan().orElseThrow();
                        return launcher.fetchOfficialProgress(active.handle())
                            .switchIfEmpty(Mono.error(new IllegalStateException(
                                "QA_ASSISTANT_OFFICIAL_PROGRESS_MISSING"
                            )))
                            .map(claim -> runVerifier.verifyProgress(
                                value.scope(), plan, active, claim
                            ))
                            .map(run -> next(
                                current,
                                run.status() == RunStatus.FINISHED
                                    ? SessionState.FINISHED
                                    : SessionState.RUNNING,
                                JournalEventType.RUN_SYNCHRONIZED,
                                current.latestPlan(), Optional.of(run),
                                value.idempotencyKey(), commandHash, run.updatedAt()
                            ));
                    })
                    .flatMap(this::appendExact))));
    }

    @Override
    public Mono<AssistantSessionSnapshot> reconnect(AssistantScope scope) {
        AssistantScope value = Objects.requireNonNull(scope, "scope");
        return scopeVerifier.verify(value).then(current(value));
    }

    private Mono<Optional<VerifiedRunApproval>> verifiedApproval(
        StartRunCommand command,
        AssistantPlan plan
    ) {
        if (plan.risk() != ActionRisk.DANGEROUS) {
            if (command.dangerousApproval().isPresent()) {
                return Mono.error(new IllegalArgumentException(
                    "QA_ASSISTANT_UNEXPECTED_DANGEROUS_APPROVAL"
                ));
            }
            return Mono.just(Optional.empty());
        }
        DangerousRunApprovalClaim claim = command.dangerousApproval()
            .orElseThrow(() -> new SecurityException(
                "QA_ASSISTANT_DANGEROUS_APPROVAL_REQUIRED"
            ));
        return approvalVerifier.verify(command.scope(), plan, claim)
            .switchIfEmpty(Mono.error(new SecurityException(
                "QA_ASSISTANT_DANGEROUS_APPROVAL_MISSING"
            )))
            .map(approval -> {
                boolean valid = approval.approvalId().equals(claim.approvalId())
                    && approval.scopeHash().equals(command.scope().scopeHash())
                    && approval.planHash().equals(plan.planHash())
                    && approval.evidence().verified()
                    && approval.evidence().kind() == EvidenceKind.APPROVAL
                    && approval.evidence().scopeHash().equals(command.scope().scopeHash())
                    && approval.evidence().contentHash().equals(plan.planHash())
                    && approval.evidence().observedAt().equals(approval.approvedAt())
                    && QaAssistantHashing.approvalHash(approval)
                        .equals(approval.approvalHash());
                if (!valid) {
                    throw new SecurityException("QA_ASSISTANT_DANGEROUS_APPROVAL_INVALID");
                }
                return Optional.of(approval);
            });
    }

    private StartRunRequest request(
        StartRunCommand command,
        AssistantPlan plan,
        Optional<VerifiedRunApproval> approval
    ) {
        List<String> steps = plan.steps().stream().map(PlanStep::stepCode).toList();
        RunBinding draft = new RunBinding(
            command.scope().scopeHash(), plan.intent(), plan.planHash(),
            approval.map(VerifiedRunApproval::approvalHash).orElse(NO_HASH),
            QaAssistantHashing.stepSetHash(steps), NO_HASH
        );
        RunBinding binding = new RunBinding(
            draft.scopeHash(), draft.intent(), draft.planHash(), draft.approvalHash(),
            draft.stepSetHash(), QaAssistantHashing.bindingHash(draft)
        );
        return new StartRunRequest(
            command.runId(), command.idempotencyKey(), command.scope(), binding,
            steps, plan.context(), command.requestedAt()
        );
    }

    private Mono<AssistantSessionSnapshot> current(AssistantScope scope) {
        return repository.latest(scope.sessionId())
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "QA_ASSISTANT_SESSION_NOT_FOUND"
            )))
            .flatMap(snapshot -> snapshot.scope().equals(scope)
                ? Mono.just(snapshot)
                : Mono.error(new SecurityException("QA_ASSISTANT_SCOPE_CHANGE_DENIED")));
    }

    private Mono<AssistantSessionSnapshot> replay(
        AssistantScope scope,
        String idempotencyKey,
        String commandHash
    ) {
        return repository.findByIdempotencyKey(scope.sessionId(), idempotencyKey)
            .flatMap(snapshot -> {
                if (!snapshot.scope().equals(scope)) {
                    return Mono.error(new SecurityException(
                        "QA_ASSISTANT_SCOPE_CHANGE_DENIED"
                    ));
                }
                if (!snapshot.lastCommandHash().equals(commandHash)) {
                    return Mono.error(new IllegalStateException(
                        "QA_ASSISTANT_IDEMPOTENCY_CONFLICT"
                    ));
                }
                return Mono.just(snapshot);
            });
    }

    private void requireAnswersBelongToQuestions(
        AssistantPlan previous,
        List<ClarificationAnswer> answers
    ) {
        Set<String> questions = new java.util.HashSet<>(previous.questions().stream()
            .map(ClarificationQuestion::questionId).toList());
        if (answers.stream().anyMatch(answer -> !questions.contains(answer.questionId()))) {
            throw new IllegalArgumentException("QA_ASSISTANT_UNKNOWN_CLARIFICATION");
        }
    }

    private List<VerifiedContext> mergeContext(
        List<VerifiedContext> existing,
        List<VerifiedContext> additional
    ) {
        Map<ContextKind, VerifiedContext> result = new LinkedHashMap<>();
        existing.forEach(item -> result.put(item.kind(), item));
        additional.forEach(item -> result.put(item.kind(), item));
        return result.values().stream()
            .sorted(Comparator.comparing(item -> item.kind().name()))
            .toList();
    }

    private List<AnswerDigest> mergeAnswers(
        List<AnswerDigest> existing,
        List<ClarificationAnswer> additional
    ) {
        Map<String, AnswerDigest> result = new LinkedHashMap<>();
        existing.forEach(item -> result.put(item.questionId(), item));
        additional.forEach(item -> result.put(
            item.questionId(),
            new AnswerDigest(item.questionId(), QaAssistantHashing.answerHash(item.answer()))
        ));
        return new ArrayList<>(result.values()).stream()
            .sorted(Comparator.comparing(AnswerDigest::questionId))
            .toList();
    }

    private SessionState state(AssistantPlan plan) {
        return plan.status() == PlanStatus.READY
            ? SessionState.READY_TO_RUN
            : SessionState.AWAITING_CLARIFICATION;
    }

    private AssistantSessionSnapshot next(
        AssistantSessionSnapshot current,
        SessionState state,
        JournalEventType event,
        Optional<AssistantPlan> plan,
        Optional<AssistantRun> run,
        String idempotencyKey,
        String commandHash,
        java.time.Instant createdAt
    ) {
        AssistantSessionSnapshot draft = new AssistantSessionSnapshot(
            current.scope(), current.sequence() + 1, current.intent(), state, event,
            current.snapshotHash(), plan, run, idempotencyKey, commandHash,
            createdAt, NO_HASH
        );
        return withHash(draft);
    }

    private AssistantSessionSnapshot withHash(AssistantSessionSnapshot value) {
        AssistantSessionSnapshot result = new AssistantSessionSnapshot(
            value.scope(), value.sequence(), value.intent(), value.state(), value.eventType(),
            value.previousSnapshotHash(), value.latestPlan(), value.activeRun(),
            value.lastIdempotencyKey(), value.lastCommandHash(), value.createdAt(),
            QaAssistantHashing.snapshotHash(value)
        );
        QaAssistantIntegrity.requireSnapshot(result);
        return result;
    }

    private Mono<AssistantSessionSnapshot> appendExact(AssistantSessionSnapshot expected) {
        QaAssistantIntegrity.requireSnapshot(expected);
        return repository.append(expected)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "QA_ASSISTANT_SNAPSHOT_NOT_STORED"
            )))
            .flatMap(stored -> expected.equals(stored)
                ? Mono.just(stored)
                : Mono.error(new IllegalStateException(
                    "QA_ASSISTANT_SNAPSHOT_STORAGE_MISMATCH"
                )));
    }
}
