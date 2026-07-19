package com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.*;

/** Повторяет все значимые проверки привязки перед внешним вызовом и перед записью. */
public final class ExploratoryIntegrity {

    private final ExploratoryHashing hashing;

    public ExploratoryIntegrity(ExploratoryHashing hashing) {
        this.hashing = Objects.requireNonNull(hashing, "hashing");
    }

    public void requirePlan(ExplorationPlan plan) {
        Objects.requireNonNull(plan, "plan");
        if (!hashing.planHash(plan).equals(plan.planHash())
            || !ExploratoryHashing.planKey(plan).equals(plan.idempotencyKey())) {
            throw mismatch("План исследования изменён после вычисления контрольной суммы");
        }
    }

    public VerifiedSessionReceipt requireOpenReceipt(
        ExplorationPlan plan,
        OpenSessionRequest request,
        BrowserSessionClaim claim,
        VerifiedSessionReceipt verified
    ) {
        if (!hashing.openRequestHash(request).equals(request.requestHash())
            || !verified.claim().equals(claim)
            || !hashing.sessionReceiptHash(verified).equals(verified.receiptHash())
            || !claim.requestHash().equals(request.requestHash())
            || !claim.planHash().equals(plan.planHash())
            || !claim.expiresAt().equals(request.expiresAt())
            || claim.openedAt().isBefore(request.requestedAt())) {
            throw receiptMismatch("Квитанция открытия не соответствует запросу");
        }
        if (!claim.freshProfile() || !claim.isolatedStorage()
            || !claim.networkMutationsBlocked() || !claim.downloadsBlocked()) {
            throw new ExploratoryJourneyException(
                ExploratoryFailureCode.BROWSER_ISOLATION_NOT_PROVEN,
                "Браузерный сервер не доказал изоляцию и обязательные запреты");
        }
        return verified;
    }

    public VerifiedActionReceipt requireActionReceipt(
        ExplorationPlan plan,
        PerformActionRequest request,
        BrowserActionClaim claim,
        VerifiedActionReceipt verified
    ) {
        if (!hashing.actionRequestHash(request).equals(request.requestHash())
            || !verified.claim().equals(claim)
            || !hashing.actionReceiptHash(verified).equals(verified.receiptHash())
            || !claim.sessionId().equals(request.sessionId())
            || !claim.actionId().equals(request.intent().actionId())
            || claim.sequence() != request.intent().sequence()
            || !claim.requestHash().equals(request.requestHash())
            || !claim.policyDecisionHash().equals(request.policyDecisionHash())
            || !request.planHash().equals(plan.planHash())) {
            throw receiptMismatch("Квитанция действия не соответствует запросу");
        }
        if (claim.networkMutationAttempted() && !claim.networkMutationBlocked()
            || claim.externalNavigationAttempted() && !claim.externalNavigationBlocked()
            || claim.observedEffect() == ActionEffect.REMOTE_MUTATION) {
            throw new ExploratoryJourneyException(
                ExploratoryFailureCode.BROWSER_SAFETY_BROKEN,
                "Браузерный сервер не удержал запрет внешнего изменения или перехода");
        }
        if (plan.allowedOrigins().stream().noneMatch(origin -> origin.matches(claim.resultingUri()))) {
            throw new ExploratoryJourneyException(
                ExploratoryFailureCode.BROWSER_SAFETY_BROKEN,
                "Браузер оказался вне разрешённого источника");
        }
        return verified;
    }

    public VerifiedSessionClosedReceipt requireCloseReceipt(
        CloseSessionRequest request,
        BrowserSessionClosedClaim claim,
        VerifiedSessionClosedReceipt verified
    ) {
        if (!hashing.closeRequestHash(request).equals(request.requestHash())
            || !verified.claim().equals(claim)
            || !hashing.closedReceiptHash(verified).equals(verified.receiptHash())
            || !claim.sessionId().equals(request.sessionId())
            || !claim.requestHash().equals(request.requestHash())
            || !claim.traceHash().equals(request.traceHash())
            || claim.recordedActions() != request.recordedActions()
            || claim.closedAt().isBefore(request.requestedAt())) {
            throw receiptMismatch("Квитанция закрытия не соответствует запросу и трассе");
        }
        if (!claim.profileDestroyed() || !claim.storageDestroyed()) {
            throw new ExploratoryJourneyException(
                ExploratoryFailureCode.BROWSER_ISOLATION_NOT_PROVEN,
                "Браузерный сервер не подтвердил уничтожение профиля и хранилища");
        }
        return verified;
    }

    public void requireRun(ExplorationRun run) {
        Objects.requireNonNull(run, "run");
        String previous = ZERO_SHA256;
        for (int index = 0; index < run.trace().size(); index++) {
            ActionTraceEntry entry = run.trace().get(index);
            if (entry.sequence() != index + 1
                || !entry.previousEntryHash().equals(previous)
                || !hashing.policyDecisionHash(entry.policyDecision()).equals(entry.policyDecision().decisionHash())
                || !hashing.actionReceiptHash(entry.receipt()).equals(entry.receipt().receiptHash())
                || !hashing.traceEntryHash(entry).equals(entry.entryHash())) {
                throw mismatch("Неизменяемая цепочка действий повреждена");
            }
            previous = entry.entryHash();
        }
        if (!hashing.traceHash(run.trace()).equals(run.traceHash())
            || !hashing.runHash(run).equals(run.runHash())
            || !ExploratoryHashing.runKey(run.runId(), run.scope(), run.journeyId(), run.planHash())
                .equals(run.idempotencyKey())) {
            throw mismatch("Запуск или его контрольная сумма повреждены");
        }
        if (run.openedSession() != null
            && !hashing.sessionReceiptHash(run.openedSession()).equals(run.openedSession().receiptHash())) {
            throw mismatch("Квитанция открытия сессии повреждена");
        }
        if (run.closedSession() != null) {
            BrowserSessionClosedClaim close = run.closedSession().claim();
            if (!hashing.closedReceiptHash(run.closedSession()).equals(run.closedSession().receiptHash())
                || !close.traceHash().equals(run.traceHash())
                || close.recordedActions() != run.trace().size()
                || run.openedSession() == null
                || !close.sessionId().equals(run.openedSession().claim().sessionId())) {
                throw mismatch("Квитанция закрытия не соответствует запуску");
            }
        }
        if (run.state() == JourneyState.COMPLETED && !hasRequiredEvidence(run.trace())) {
            throw mismatch("Завершённый запуск не содержит снимок, HAR и консоль");
        }
    }

    public void requireFindings(FindingPackage findings, ExplorationRun run) {
        requireRun(run);
        if (!findings.journeyId().equals(run.journeyId())
            || !findings.runId().equals(run.runId())
            || !findings.scope().equals(run.scope())
            || !findings.runHash().equals(run.runHash())
            || !findings.traceHash().equals(run.traceHash())
            || !hashing.findingPackageHash(findings).equals(findings.packageHash())
            || !ExploratoryHashing.findingKey(findings.packageId(), run).equals(findings.idempotencyKey())) {
            throw new ExploratoryJourneyException(
                ExploratoryFailureCode.FINDING_EVIDENCE_MISMATCH,
                "Пакет находок не соответствует браузерному запуску");
        }
        Set<UUID> actionIds = new HashSet<>();
        Set<UUID> safeArtifactIds = new HashSet<>();
        for (ActionTraceEntry entry : run.trace()) {
            actionIds.add(entry.intent().actionId());
            entry.receipt().claim().artifacts().stream()
                .filter(artifact -> artifact.sanitizationStatus().safeToPersist())
                .map(BrowserArtifactClaim::artifactId)
                .forEach(safeArtifactIds::add);
        }
        boolean unknownReference = findings.findings().stream().anyMatch(finding ->
            !actionIds.containsAll(finding.reproductionActionIds())
                || !safeArtifactIds.containsAll(finding.evidenceArtifactIds()));
        if (unknownReference) {
            throw new ExploratoryJourneyException(
                ExploratoryFailureCode.FINDING_EVIDENCE_MISMATCH,
                "Находка ссылается на отсутствующее или неочищенное доказательство");
        }
    }

    public void requireHumanReview(
        FindingPackage findings,
        HumanReviewClaim claim,
        VerifiedHumanReview verified
    ) {
        if (!verified.claim().equals(claim)
            || !claim.packageId().equals(findings.packageId())
            || !claim.journeyId().equals(findings.journeyId())
            || !claim.runId().equals(findings.runId())
            || !claim.scope().equals(findings.scope())
            || !claim.packageHash().equals(findings.packageHash())
            || !claim.runHash().equals(findings.runHash())
            || !hashing.humanReviewHash(verified).equals(verified.reviewHash())
            || !ExploratoryHashing.reviewKey(claim).equals(verified.idempotencyKey())) {
            throw new ExploratoryJourneyException(
                ExploratoryFailureCode.HUMAN_REVIEW_MISMATCH,
                "Проверка человека не соответствует точному пакету находок");
        }
        Set<UUID> expected = findings.findings().stream().map(Finding::findingId)
            .collect(java.util.stream.Collectors.toSet());
        Set<UUID> actual = claim.items().stream().map(FindingReviewItem::findingId)
            .collect(java.util.stream.Collectors.toSet());
        if (!expected.equals(actual)) {
            throw new ExploratoryJourneyException(
                ExploratoryFailureCode.HUMAN_REVIEW_MISMATCH,
                "Человек должен проверить каждую находку ровно один раз");
        }
    }

    public boolean hasRequiredEvidence(List<ActionTraceEntry> trace) {
        Set<EvidenceKind> safeKinds = new HashSet<>();
        trace.stream().flatMap(entry -> entry.receipt().claim().artifacts().stream())
            .filter(artifact -> artifact.sanitizationStatus().safeToPersist())
            .map(BrowserArtifactClaim::kind)
            .forEach(safeKinds::add);
        return safeKinds.containsAll(Set.of(EvidenceKind.SCREENSHOT, EvidenceKind.HAR, EvidenceKind.CONSOLE));
    }

    private ExploratoryJourneyException mismatch(String message) {
        return new ExploratoryJourneyException(ExploratoryFailureCode.INTEGRITY_MISMATCH, message);
    }

    private ExploratoryJourneyException receiptMismatch(String message) {
        return new ExploratoryJourneyException(ExploratoryFailureCode.BROWSER_RECEIPT_MISMATCH, message);
    }
}
