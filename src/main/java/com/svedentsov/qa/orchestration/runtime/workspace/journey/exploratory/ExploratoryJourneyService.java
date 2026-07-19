package com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory;

import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.*;

/**
 * Прикладной срез J4. Он общается только с портами и не знает, каким средством реализован браузер.
 */
public final class ExploratoryJourneyService {

    private final ExploratoryBrowserPort browser;
    private final ExploratoryBrowserReceiptVerifier browserVerifier;
    private final ExploratoryHumanReviewVerifier humanReviewVerifier;
    private final ExploratoryJourneyRepository repository;
    private final ExploratoryHashing hashing;
    private final ExploratoryIntegrity integrity;
    private final ExploratorySafetyPolicy safetyPolicy;

    public ExploratoryJourneyService(
        ExploratoryBrowserPort browser,
        ExploratoryBrowserReceiptVerifier browserVerifier,
        ExploratoryHumanReviewVerifier humanReviewVerifier,
        ExploratoryJourneyRepository repository,
        ExploratoryHashing hashing
    ) {
        this.browser = Objects.requireNonNull(browser, "browser");
        this.browserVerifier = Objects.requireNonNull(browserVerifier, "browserVerifier");
        this.humanReviewVerifier = Objects.requireNonNull(humanReviewVerifier, "humanReviewVerifier");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.hashing = Objects.requireNonNull(hashing, "hashing");
        this.integrity = new ExploratoryIntegrity(hashing);
        this.safetyPolicy = new ExploratorySafetyPolicy(hashing);
    }

    /** Browser-only composition; the human review boundary is wired separately. */
    public ExploratoryJourneyService(
        ExploratoryBrowserPort browser,
        ExploratoryBrowserReceiptVerifier browserVerifier,
        ExploratoryJourneyRepository repository,
        ExploratoryHashing hashing
    ) {
        this.browser = Objects.requireNonNull(browser, "browser");
        this.browserVerifier = Objects.requireNonNull(browserVerifier, "browserVerifier");
        this.humanReviewVerifier = null;
        this.repository = Objects.requireNonNull(repository, "repository");
        this.hashing = Objects.requireNonNull(hashing, "hashing");
        this.integrity = new ExploratoryIntegrity(hashing);
        this.safetyPolicy = new ExploratorySafetyPolicy(hashing);
    }

    public Mono<ExplorationPlan> prepare(PrepareCommand command) {
        PrepareCommand value = Objects.requireNonNull(command, "command");
        ExplorationPlan draft = new ExplorationPlan(
            value.journeyId(), value.planId(), value.scope(), value.mission(), value.environment(),
            value.startUri(), value.allowedOrigins(), value.allowedActions(), value.allowedInputData(),
            value.objectives(), value.stopConditions(), value.timebox(), value.policyVersion(),
            value.requestedAt(), ZERO_SHA256, "pending");
        String planHash = hashing.planHash(draft);
        ExplorationPlan withHash = new ExplorationPlan(
            draft.journeyId(), draft.planId(), draft.scope(), draft.mission(), draft.environment(),
            draft.startUri(), draft.allowedOrigins(), draft.allowedActions(), draft.allowedInputData(),
            draft.objectives(), draft.stopConditions(), draft.timebox(), draft.policyVersion(),
            draft.createdAt(), planHash, "pending");
        ExplorationPlan plan = new ExplorationPlan(
            withHash.journeyId(), withHash.planId(), withHash.scope(), withHash.mission(), withHash.environment(),
            withHash.startUri(), withHash.allowedOrigins(), withHash.allowedActions(), withHash.allowedInputData(),
            withHash.objectives(), withHash.stopConditions(), withHash.timebox(), withHash.policyVersion(),
            withHash.createdAt(), withHash.planHash(), ExploratoryHashing.planKey(withHash));
        safetyPolicy.requireValidPlan(plan);
        integrity.requirePlan(plan);
        return repository.appendPlan(plan)
            .switchIfEmpty(storageError("План исследования не был сохранён"))
            .map(stored -> requireSame(plan, stored, "Хранилище вернуло другой план"));
    }

    public Mono<ExplorationRun> run(RunCommand command) {
        RunCommand value = Objects.requireNonNull(command, "command");
        ExplorationPlan plan = value.plan();
        integrity.requirePlan(plan);
        safetyPolicy.requireValidPlan(plan);
        String actionPlanHash = hashing.actionPlanHash(value.actions());
        List<PolicyDecision> decisions = value.actions().stream()
            .map(action -> safetyPolicy.evaluate(plan, action))
            .toList();
        for (int index = 0; index < decisions.size(); index++) {
            PolicyDecision decision = decisions.get(index);
            if (decision.decision() != PolicyDecisionType.ALLOW) {
                ActionIntent action = value.actions().get(index);
                JourneyState state = privacyStop(decision.reason())
                    ? JourneyState.PRIVACY_STOPPED : JourneyState.POLICY_STOPPED;
                StopRecord stop = new StopRecord(
                    decision.reason(), action.actionId(), action.sequence(), decision.explanation(), value.requestedAt());
                return appendRun(buildRun(
                    value, actionPlanHash, state, null, List.of(), null, stop,
                    value.requestedAt(), value.requestedAt()));
            }
        }
        OpenSessionRequest openRequest = openRequest(value, actionPlanHash);
        return browser.open(openRequest)
            .switchIfEmpty(receiptMissing("Браузерный сервер не вернул квитанцию открытия"))
            .flatMap(claim -> browserVerifier.verifyOpen(openRequest, claim)
                .switchIfEmpty(receiptMissing("Открытие сессии не прошло серверную проверку"))
                .map(verified -> integrity.requireOpenReceipt(plan, openRequest, claim, verified))
                .onErrorResume(error -> cleanupAfterFailure(
                    value, actionPlanHash, claim.sessionId(), List.of(), claim.openedAt())
                    .then(Mono.error(error))))
            .flatMap(opened -> {
                AtomicReference<List<ActionTraceEntry>> cleanupTrace =
                    new AtomicReference<>(List.of());
                return executeNext(
                    value, actionPlanHash, decisions, opened, 0, List.of(),
                    opened.claim().openedAt(), cleanupTrace)
                    .flatMap(progress -> closeAndStore(value, actionPlanHash, opened, progress))
                    .onErrorResume(error -> cleanupAfterFailure(
                        value, actionPlanHash, opened.claim().sessionId(), cleanupTrace.get(),
                        cleanupRequestedAt(opened, cleanupTrace.get()))
                        .then(Mono.error(error)));
            });
    }

    public Mono<FindingPackage> recordFindings(FindingCommand command) {
        FindingCommand value = Objects.requireNonNull(command, "command");
        if (value.run().state() != JourneyState.COMPLETED) {
            return Mono.error(new ExploratoryJourneyException(
                ExploratoryFailureCode.FINDING_EVIDENCE_MISMATCH,
                "Находки принимаются только после полного набора очищенных доказательств"));
        }
        FindingPackage draft = new FindingPackage(
            value.packageId(), value.run().journeyId(), value.run().runId(), value.run().scope(),
            value.run().runHash(), value.run().traceHash(), JourneyState.REVIEW_REQUIRED,
            value.findings(), value.createdAt(), ZERO_SHA256, "pending");
        String packageHash = hashing.findingPackageHash(draft);
        FindingPackage withHash = new FindingPackage(
            draft.packageId(), draft.journeyId(), draft.runId(), draft.scope(), draft.runHash(),
            draft.traceHash(), draft.state(), draft.findings(), draft.createdAt(), packageHash, "pending");
        FindingPackage findings = new FindingPackage(
            withHash.packageId(), withHash.journeyId(), withHash.runId(), withHash.scope(), withHash.runHash(),
            withHash.traceHash(), withHash.state(), withHash.findings(), withHash.createdAt(),
            withHash.packageHash(), ExploratoryHashing.findingKey(withHash.packageId(), value.run()));
        integrity.requireFindings(findings, value.run());
        return repository.appendFindings(findings)
            .switchIfEmpty(storageError("Пакет находок не был сохранён"))
            .map(stored -> requireSame(findings, stored, "Хранилище вернуло другой пакет находок"));
    }

    public Mono<VerifiedHumanReview> reviewFindings(
        ExplorationRun run,
        FindingPackage findings,
        HumanReviewClaim claim
    ) {
        Objects.requireNonNull(run, "run");
        Objects.requireNonNull(findings, "findings");
        Objects.requireNonNull(claim, "claim");
        integrity.requireFindings(findings, run);
        if (humanReviewVerifier == null) {
            return Mono.error(new ExploratoryJourneyException(
                ExploratoryFailureCode.HUMAN_REVIEW_MISSING,
                "Проверяемая граница решения человека не подключена"));
        }
        return humanReviewVerifier.verify(findings, claim)
            .switchIfEmpty(Mono.error(new ExploratoryJourneyException(
                ExploratoryFailureCode.HUMAN_REVIEW_MISSING,
                "Сервер не подтвердил проверку человеком")))
            .map(verified -> {
                integrity.requireHumanReview(findings, claim, verified);
                return verified;
            })
            .flatMap(verified -> repository.appendHumanReview(verified)
                .switchIfEmpty(storageError("Проверка человека не была сохранена"))
                .map(stored -> requireSame(verified, stored, "Хранилище вернуло другую проверку")));
    }

    private Mono<Progress> executeNext(
        RunCommand command,
        String actionPlanHash,
        List<PolicyDecision> decisions,
        VerifiedSessionReceipt opened,
        int index,
        List<ActionTraceEntry> existing,
        Instant notBefore,
        AtomicReference<List<ActionTraceEntry>> cleanupTrace
    ) {
        if (index >= command.actions().size()) {
            return Mono.just(new Progress(existing, null, null));
        }
        ExplorationPlan plan = command.plan();
        ActionIntent action = command.actions().get(index);
        PolicyDecision decision = decisions.get(index);
        String previousHash = existing.isEmpty() ? ZERO_SHA256 : existing.getLast().entryHash();
        PerformActionRequest request = actionRequest(
            command, actionPlanHash, opened.claim().sessionId(), action, decision, previousHash);
        return browser.perform(request)
            .switchIfEmpty(receiptMissing("Браузерный сервер не вернул квитанцию действия"))
            .flatMap(claim -> browserVerifier.verifyAction(request, claim)
                .switchIfEmpty(receiptMissing("Действие не прошло серверную проверку"))
                .map(verified -> integrity.requireActionReceipt(plan, request, claim, verified)))
            .flatMap(receipt -> {
                if (receipt.claim().startedAt().isBefore(notBefore)
                    || !receipt.claim().startedAt().isBefore(opened.claim().expiresAt())) {
                    return Mono.error(new ExploratoryJourneyException(
                        ExploratoryFailureCode.BROWSER_RECEIPT_MISMATCH,
                        "Временная последовательность действий нарушена"));
                }
                ActionTraceEntry entry = traceEntry(action, decision, receipt, previousHash);
                List<ActionTraceEntry> trace = append(existing, entry);
                cleanupTrace.set(trace);
                boolean unsafeEvidence = receipt.claim().artifacts().stream()
                    .anyMatch(artifact -> !artifact.sanitizationStatus().safeToPersist());
                if (unsafeEvidence) {
                    StopRecord stop = new StopRecord(
                        StopCode.UNSAFE_BROWSER_EVIDENCE, action.actionId(), action.sequence(),
                        "Браузер вернул материал без доказанной очистки", receipt.claim().finishedAt());
                    return Mono.just(new Progress(trace, JourneyState.PRIVACY_STOPPED, stop));
                }
                if (receipt.claim().externalNavigationAttempted()
                    || receipt.claim().networkMutationAttempted()) {
                    StopRecord stop = new StopRecord(
                        StopCode.BROWSER_POLICY_INTERVENTION, action.actionId(), action.sequence(),
                        "Браузер заблокировал попытку выхода за безопасные границы",
                        receipt.claim().finishedAt());
                    return Mono.just(new Progress(trace, JourneyState.POLICY_STOPPED, stop));
                }
                return executeNext(
                    command, actionPlanHash, decisions, opened, index + 1, trace,
                    receipt.claim().finishedAt(), cleanupTrace);
            });
    }

    private Mono<Void> cleanupAfterFailure(
        RunCommand command,
        String actionPlanHash,
        UUID sessionId,
        List<ActionTraceEntry> trace,
        Instant requestedAt
    ) {
        List<ActionTraceEntry> knownTrace = List.copyOf(trace);
        String traceHash = hashing.traceHash(knownTrace);
        CloseSessionRequest request = closeRequest(
            command, actionPlanHash, sessionId, knownTrace, traceHash, requestedAt);
        return browser.close(request)
            .flatMap(claim -> browserVerifier.verifyClose(request, claim)
                .switchIfEmpty(receiptMissing("Аварийное закрытие сессии не прошло проверку"))
                .map(verified -> integrity.requireCloseReceipt(request, claim, verified)))
            .then()
            .onErrorResume(cleanupError -> Mono.empty());
    }

    private Instant cleanupRequestedAt(
        VerifiedSessionReceipt opened,
        List<ActionTraceEntry> trace
    ) {
        return trace.isEmpty()
            ? opened.verifiedAt() : trace.getLast().receipt().verifiedAt();
    }

    private Mono<ExplorationRun> closeAndStore(
        RunCommand command,
        String actionPlanHash,
        VerifiedSessionReceipt opened,
        Progress progress
    ) {
        String traceHash = hashing.traceHash(progress.trace());
        Instant closeRequestedAt = progress.trace().isEmpty()
            ? opened.verifiedAt() : progress.trace().getLast().receipt().verifiedAt();
        CloseSessionRequest closeRequest = closeRequest(
            command, actionPlanHash, opened.claim().sessionId(), progress.trace(), traceHash, closeRequestedAt);
        return browser.close(closeRequest)
            .switchIfEmpty(receiptMissing("Браузерный сервер не вернул квитанцию закрытия"))
            .flatMap(claim -> browserVerifier.verifyClose(closeRequest, claim)
                .switchIfEmpty(receiptMissing("Закрытие сессии не прошло серверную проверку"))
                .map(verified -> integrity.requireCloseReceipt(closeRequest, claim, verified)))
            .flatMap(closed -> {
                JourneyState state = progress.state();
                StopRecord stop = progress.stop();
                if (state == null && !integrity.hasRequiredEvidence(progress.trace())) {
                    state = JourneyState.EVIDENCE_INCOMPLETE;
                    stop = new StopRecord(
                        StopCode.REQUIRED_EVIDENCE_MISSING, null, 0,
                        "Отсутствует очищенный снимок экрана, HAR или материал консоли",
                        closed.claim().closedAt());
                } else if (state == null) {
                    state = JourneyState.COMPLETED;
                }
                ExplorationRun run = buildRun(
                    command, actionPlanHash, state, opened, progress.trace(), closed, stop,
                    opened.claim().openedAt(), closed.claim().closedAt());
                return appendRun(run);
            });
    }

    private OpenSessionRequest openRequest(RunCommand command, String actionPlanHash) {
        ExplorationPlan plan = command.plan();
        String key = ExploratoryHashing.openSessionKey(command.runId(), plan, actionPlanHash);
        OpenSessionRequest draft = new OpenSessionRequest(
            plan.scope(), plan.journeyId(), plan.planId(), command.runId(), plan.planHash(), actionPlanHash,
            plan.startUri(), plan.timebox(), command.requestedAt().plus(plan.timebox()),
            plan.allowedOrigins(), plan.allowedActions(), true, true, true, true,
            key, command.requestedAt(), ZERO_SHA256);
        return new OpenSessionRequest(
            draft.scope(), draft.journeyId(), draft.planId(), draft.runId(), draft.planHash(),
            draft.actionPlanHash(), draft.startUri(), draft.timebox(), draft.expiresAt(),
            draft.allowedOrigins(), draft.allowedActions(), draft.freshProfileRequired(),
            draft.isolatedStorageRequired(), draft.networkMutationsBlocked(), draft.downloadsBlocked(),
            draft.idempotencyKey(), draft.requestedAt(), hashing.openRequestHash(draft));
    }

    private PerformActionRequest actionRequest(
        RunCommand command,
        String actionPlanHash,
        UUID sessionId,
        ActionIntent action,
        PolicyDecision decision,
        String previousHash
    ) {
        ExplorationPlan plan = command.plan();
        String key = ExploratoryHashing.actionKey(command.runId(), action, actionPlanHash);
        PerformActionRequest draft = new PerformActionRequest(
            plan.scope(), plan.journeyId(), command.runId(), sessionId, plan.planHash(), actionPlanHash,
            action, decision.decisionHash(), previousHash, key, ZERO_SHA256);
        return new PerformActionRequest(
            draft.scope(), draft.journeyId(), draft.runId(), draft.sessionId(), draft.planHash(),
            draft.actionPlanHash(), draft.intent(), draft.policyDecisionHash(), draft.previousEntryHash(),
            draft.idempotencyKey(), hashing.actionRequestHash(draft));
    }

    private CloseSessionRequest closeRequest(
        RunCommand command,
        String actionPlanHash,
        UUID sessionId,
        List<ActionTraceEntry> trace,
        String traceHash,
        Instant requestedAt
    ) {
        ExplorationPlan plan = command.plan();
        String finalHash = trace.isEmpty() ? ZERO_SHA256 : trace.getLast().entryHash();
        String key = ExploratoryHashing.closeSessionKey(command.runId(), traceHash);
        CloseSessionRequest draft = new CloseSessionRequest(
            plan.scope(), plan.journeyId(), command.runId(), sessionId, plan.planHash(), actionPlanHash,
            trace.size(), finalHash, traceHash, key, requestedAt, ZERO_SHA256);
        return new CloseSessionRequest(
            draft.scope(), draft.journeyId(), draft.runId(), draft.sessionId(), draft.planHash(),
            draft.actionPlanHash(), draft.recordedActions(), draft.finalEntryHash(), draft.traceHash(),
            draft.idempotencyKey(), draft.requestedAt(), hashing.closeRequestHash(draft));
    }

    private ActionTraceEntry traceEntry(
        ActionIntent action,
        PolicyDecision decision,
        VerifiedActionReceipt receipt,
        String previousHash
    ) {
        ActionTraceEntry draft = new ActionTraceEntry(
            action.sequence(), action, decision, receipt, previousHash, ZERO_SHA256);
        return new ActionTraceEntry(
            draft.sequence(), draft.intent(), draft.policyDecision(), draft.receipt(),
            draft.previousEntryHash(), hashing.traceEntryHash(draft));
    }

    private ExplorationRun buildRun(
        RunCommand command,
        String actionPlanHash,
        JourneyState state,
        VerifiedSessionReceipt opened,
        List<ActionTraceEntry> trace,
        VerifiedSessionClosedReceipt closed,
        StopRecord stop,
        Instant startedAt,
        Instant finishedAt
    ) {
        ExplorationPlan plan = command.plan();
        String traceHash = hashing.traceHash(trace);
        String key = ExploratoryHashing.runKey(command.runId(), plan);
        ExplorationRun draft = new ExplorationRun(
            command.runId(), plan.journeyId(), plan.scope(), plan.planId(), plan.planHash(), actionPlanHash,
            state, opened, trace, traceHash, closed, stop, startedAt, finishedAt, ZERO_SHA256, key);
        ExplorationRun run = new ExplorationRun(
            draft.runId(), draft.journeyId(), draft.scope(), draft.planId(), draft.planHash(),
            draft.actionPlanHash(), draft.state(), draft.openedSession(), draft.trace(), draft.traceHash(),
            draft.closedSession(), draft.stop(), draft.startedAt(), draft.finishedAt(),
            hashing.runHash(draft), draft.idempotencyKey());
        integrity.requireRun(run);
        return run;
    }

    private Mono<ExplorationRun> appendRun(ExplorationRun run) {
        return repository.appendRun(run)
            .switchIfEmpty(storageError("Браузерный запуск не был сохранён"))
            .map(stored -> requireSame(run, stored, "Хранилище вернуло другой браузерный запуск"));
    }

    private boolean privacyStop(StopCode code) {
        return code == StopCode.PERSONAL_DATA_INPUT
            || code == StopCode.SECRET_INPUT
            || code == StopCode.UNKNOWN_INPUT_CLASS;
    }

    private <T> T requireSame(T expected, T stored, String message) {
        if (!Objects.equals(expected, stored)) {
            throw new ExploratoryJourneyException(ExploratoryFailureCode.STORAGE_REJECTED, message);
        }
        return stored;
    }

    private <T> Mono<T> storageError(String message) {
        return Mono.error(new ExploratoryJourneyException(ExploratoryFailureCode.STORAGE_REJECTED, message));
    }

    private <T> Mono<T> receiptMissing(String message) {
        return Mono.error(new ExploratoryJourneyException(
            ExploratoryFailureCode.BROWSER_RECEIPT_MISSING, message));
    }

    private List<ActionTraceEntry> append(List<ActionTraceEntry> existing, ActionTraceEntry next) {
        List<ActionTraceEntry> result = new ArrayList<>(existing);
        result.add(next);
        return List.copyOf(result);
    }

    private record Progress(
        List<ActionTraceEntry> trace,
        JourneyState state,
        StopRecord stop
    ) {
        private Progress {
            trace = List.copyOf(trace);
            if ((state == null) != (stop == null)) {
                throw new IllegalArgumentException("Состояние остановки и причина должны присутствовать вместе");
            }
        }
    }
}
