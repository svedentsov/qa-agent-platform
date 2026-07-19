package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.*;

/** Независимая повторная проверка каждого документа перед записью. */
public final class ReleaseIntegrity {

    private final ReleaseHashing hashing;

    public ReleaseIntegrity(ReleaseHashing hashing) {
        this.hashing = Objects.requireNonNull(hashing, "hashing");
    }

    public void requireQuery(EvidenceQuery query) {
        if (!hashing.queryHash(query).equals(query.queryHash())) {
            throw snapshotMismatch("Запрос доказательств изменён после вычисления суммы");
        }
    }

    public void requireSnapshot(ReleaseEvidenceSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        Set<JourneySource> sources = EnumSet.noneOf(JourneySource.class);
        String bindingHash = hashing.scopeBindingHash(snapshot.scope());
        for (EvidenceReadResult read : snapshot.reads()) {
            sources.add(read.source());
            if (read.status() != ReadStatus.PRESENT) {
                continue;
            }
            JourneyEvidenceBundle bundle = read.bundle();
            if ((bundle.source() != read.source() || !bundle.releaseBindingHash().equals(bindingHash))
                && !hasIssue(snapshot, ReasonCode.SOURCE_BINDING_MISMATCH, read.source(), null)) {
                throw snapshotMismatch("Несовпадение области пакета не отражено в снимке");
            }
            if (!hashing.bundleHash(bundle).equals(bundle.bundleHash())
                && !hasIssue(snapshot, ReasonCode.BUNDLE_HASH_INVALID, read.source(), null)) {
                throw snapshotMismatch("Повреждение пакета не отражено в снимке");
            }
            for (EvidenceArtifact artifact : bundle.artifacts()) {
                if (!hashing.versionHash(artifact.version()).equals(artifact.version().versionHash())
                    && !hasIssue(
                    snapshot, ReasonCode.VERSION_HASH_INVALID, read.source(), artifact.artifactId())) {
                    throw snapshotMismatch("Повреждение версии не отражено в снимке");
                }
            }
        }
        if (!sources.equals(EnumSet.allOf(JourneySource.class))
            || !hashing.snapshotHash(snapshot).equals(snapshot.snapshotHash())
            || !ReleaseHashing.snapshotKey(snapshot).equals(snapshot.idempotencyKey())) {
            throw snapshotMismatch("Снимок неполон или его контрольная сумма неверна");
        }
    }

    public void requireDecision(ReleaseEvidenceSnapshot snapshot, ReleaseGateDecision decision) {
        requireSnapshot(snapshot);
        if (!decision.snapshotId().equals(snapshot.snapshotId())
            || !decision.snapshotHash().equals(snapshot.snapshotHash())
            || !decision.scope().equals(snapshot.scope())
            || !decision.policyVersion().equals(snapshot.policyVersion())
            || !decision.decidedAt().equals(snapshot.asOf())
            || !hashing.decisionHash(decision).equals(decision.decisionHash())
            || !ReleaseHashing.decisionKey(decision.decisionId(), snapshot).equals(decision.idempotencyKey())) {
            throw decisionMismatch("Решение не связано с точным снимком или повреждено");
        }
        boolean trustGap = !snapshot.issues().isEmpty() || !snapshot.contradictions().isEmpty();
        boolean hasConcern = decision.reasons().stream()
            .anyMatch(reason -> reason.code() == ReasonCode.NON_BLOCKING_CONCERN);
        boolean hasPassed = decision.reasons().stream()
            .anyMatch(reason -> reason.code() == ReasonCode.ALL_GATES_PASSED);
        switch (decision.outcome()) {
            case GO -> {
                boolean completeDimensions = decision.dimensions().size() == QualityDimension.values().length
                    && decision.dimensions().stream().allMatch(value ->
                    value.warned() == 0 && value.failed() == 0 && value.unknown() == 0);
                if (trustGap || !decision.blockingSignalIds().isEmpty() || !completeDimensions || !hasPassed) {
                    throw decisionMismatch("GO требует полного согласованного набора без замечаний");
                }
            }
            case NO_GO -> {
                if (decision.blockingSignalIds().isEmpty() || hasPassed) {
                    throw decisionMismatch("NO_GO требует известного блокирующего сигнала");
                }
            }
            case CONDITIONAL -> {
                if (trustGap || !decision.blockingSignalIds().isEmpty() || !hasConcern || hasPassed) {
                    throw decisionMismatch("CONDITIONAL допускает только известные неблокирующие замечания");
                }
            }
            case NOT_EVALUATED -> {
                if (!trustGap || !decision.blockingSignalIds().isEmpty() || hasPassed) {
                    throw decisionMismatch("NOT_EVALUATED требует неизвестности или противоречия без известного блокера");
                }
            }
        }
    }

    public void requireAssessment(ReleaseGateAssessment assessment) {
        Objects.requireNonNull(assessment, "assessment");
        requireDecision(assessment.snapshot(), assessment.decision());
    }

    public void requireReview(
        ReleaseGateDecision decision,
        DecisionReviewClaim claim,
        VerifiedDecisionReview verified
    ) {
        if (!verified.claim().equals(claim)
            || !claim.decisionId().equals(decision.decisionId())
            || !claim.decisionHash().equals(decision.decisionHash())
            || !claim.snapshotHash().equals(decision.snapshotHash())
            || !claim.scope().equals(decision.scope())
            || claim.reviewedOutcome() != decision.outcome()
            || !hashing.reviewHash(verified).equals(verified.reviewHash())
            || !ReleaseHashing.reviewKey(claim).equals(verified.idempotencyKey())) {
            throw new ReleaseGateException(
                ReleaseFailureCode.REVIEW_MISMATCH,
                "Обзор не соответствует неизменяемому базовому решению");
        }
    }

    public void requireException(
        ReleaseEvidenceSnapshot snapshot,
        ReleaseGateDecision decision,
        ReleaseExceptionClaim claim,
        VerifiedReleaseException verified
    ) {
        ReleaseExceptionRequest request = claim.request();
        if (!verified.claim().equals(claim)
            || verified.disposition() != ExceptionDisposition.CONDITIONALLY_AUTHORIZED
            || !request.decisionId().equals(decision.decisionId())
            || !request.snapshotId().equals(snapshot.snapshotId())
            || !request.decisionHash().equals(decision.decisionHash())
            || !request.snapshotHash().equals(snapshot.snapshotHash())
            || !request.scope().equals(snapshot.scope())
            || request.originalOutcome() != decision.outcome()
            || !hashing.exceptionPayloadHash(request).equals(request.payloadHash())
            || !hashing.exceptionVerificationHash(verified).equals(verified.verificationHash())
            || !ReleaseHashing.exceptionKey(request).equals(verified.idempotencyKey())) {
            throw new ReleaseGateException(
                ReleaseFailureCode.EXCEPTION_MISMATCH,
                "Проверенное разрешение не соответствует исходному решению и снимку");
        }
        Set<AuthorityRole> roles = claim.signatures().stream().map(ApprovalSignature::role)
            .collect(java.util.stream.Collectors.toSet());
        Set<String> payloads = claim.signatures().stream().map(ApprovalSignature::payloadHash)
            .collect(java.util.stream.Collectors.toSet());
        if (!roles.equals(Set.of(AuthorityRole.QA_LEAD, AuthorityRole.RISK_OWNER))
            || !payloads.equals(Set.of(request.payloadHash()))) {
            throw new ReleaseGateException(
                ReleaseFailureCode.EXCEPTION_SIGNATURE_MISSING,
                "Не подтверждены обе обязательные серверные подписи");
        }
    }

    private ReleaseGateException snapshotMismatch(String message) {
        return new ReleaseGateException(ReleaseFailureCode.SNAPSHOT_INTEGRITY_MISMATCH, message);
    }

    private boolean hasIssue(
        ReleaseEvidenceSnapshot snapshot,
        ReasonCode code,
        JourneySource source,
        java.util.UUID artifactId
    ) {
        return snapshot.issues().stream().anyMatch(issue ->
            issue.code() == code && issue.source() == source && Objects.equals(issue.artifactId(), artifactId));
    }

    private ReleaseGateException decisionMismatch(String message) {
        return new ReleaseGateException(ReleaseFailureCode.DECISION_INTEGRITY_MISMATCH, message);
    }
}
