package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.*;

/** Детерминированная закрытая политика: только полный согласованный снимок способен дать GO. */
public final class ReleaseGatePolicy {

    public static final String POLICY_VERSION = "j7-release-v1";

    private static final Map<JourneySource, Set<EvidenceKind>> REQUIRED_KINDS = requiredKinds();
    private static final Set<QualityDimension> REQUIRED_DIMENSIONS = EnumSet.allOf(QualityDimension.class);

    private final ReleaseHashing hashing;

    public ReleaseGatePolicy(ReleaseHashing hashing) {
        this.hashing = Objects.requireNonNull(hashing, "hashing");
    }

    public ReleaseEvidenceSnapshot snapshot(AssessCommand command, List<EvidenceReadResult> suppliedReads) {
        Objects.requireNonNull(command, "command");
        Map<JourneySource, EvidenceReadResult> bySource = new EnumMap<>(JourneySource.class);
        for (EvidenceReadResult read : suppliedReads == null ? List.<EvidenceReadResult>of() : suppliedReads) {
            if (read != null) {
                bySource.putIfAbsent(read.source(), read);
            }
        }
        List<EvidenceReadResult> reads = new ArrayList<>();
        for (JourneySource source : JourneySource.values()) {
            reads.add(bySource.getOrDefault(source, EvidenceReadResult.missing(source, command.asOf())));
        }

        List<SnapshotIssue> issues = new ArrayList<>();
        if (!POLICY_VERSION.equals(command.policyVersion())) {
            issues.add(new SnapshotIssue(ReasonCode.POLICY_UNKNOWN, null, null, command.policyVersion()));
        }
        String bindingHash = hashing.scopeBindingHash(command.scope());
        List<ArtifactSignal> signals = new ArrayList<>();
        for (EvidenceReadResult read : reads) {
            inspectRead(command, read, bindingHash, issues, signals);
        }
        Set<QualityDimension> presentDimensions = EnumSet.noneOf(QualityDimension.class);
        signals.stream().map(value -> value.signal().dimension()).forEach(presentDimensions::add);
        for (QualityDimension dimension : REQUIRED_DIMENSIONS) {
            if (!presentDimensions.contains(dimension)) {
                issues.add(new SnapshotIssue(
                    ReasonCode.REQUIRED_DIMENSION_MISSING, null, null, dimension.name()));
            }
        }
        ContradictionResult contradictionResult = contradictions(signals);
        issues.addAll(contradictionResult.internalIssues());

        ReleaseEvidenceSnapshot draft = new ReleaseEvidenceSnapshot(
            command.snapshotId(), command.scope(), command.policyVersion(), command.asOf(), reads,
            issues, contradictionResult.contradictions(), ZERO_SHA256, "pending");
        String snapshotHash = hashing.snapshotHash(draft);
        ReleaseEvidenceSnapshot withHash = new ReleaseEvidenceSnapshot(
            draft.snapshotId(), draft.scope(), draft.policyVersion(), draft.asOf(), draft.reads(),
            draft.issues(), draft.contradictions(), snapshotHash, "pending");
        return new ReleaseEvidenceSnapshot(
            withHash.snapshotId(), withHash.scope(), withHash.policyVersion(), withHash.asOf(),
            withHash.reads(), withHash.issues(), withHash.contradictions(), withHash.snapshotHash(),
            ReleaseHashing.snapshotKey(withHash));
    }

    public ReleaseGateDecision decide(UUID decisionId, ReleaseEvidenceSnapshot snapshot) {
        Objects.requireNonNull(decisionId, "decisionId");
        Objects.requireNonNull(snapshot, "snapshot");
        List<ArtifactSignal> signals = artifactSignals(snapshot);
        List<ArtifactSignal> hard = signals.stream()
            .filter(value -> value.signal().state() == SignalState.FAIL
                && value.signal().severity().rank() >= SignalSeverity.HIGH.rank())
            .toList();
        List<ArtifactSignal> soft = signals.stream()
            .filter(value -> value.signal().state() == SignalState.WARN
                || value.signal().state() == SignalState.FAIL
                && value.signal().severity().rank() < SignalSeverity.HIGH.rank())
            .toList();
        boolean trustGap = !snapshot.issues().isEmpty() || !snapshot.contradictions().isEmpty();
        ReleaseOutcome outcome;
        if (!hard.isEmpty()) {
            outcome = ReleaseOutcome.NO_GO;
        } else if (trustGap) {
            outcome = ReleaseOutcome.NOT_EVALUATED;
        } else if (!soft.isEmpty()) {
            outcome = ReleaseOutcome.CONDITIONAL;
        } else {
            outcome = ReleaseOutcome.GO;
        }

        List<DecisionReason> reasons = new ArrayList<>();
        for (ArtifactSignal value : hard) {
            reasons.add(new DecisionReason(
                ReasonCode.BLOCKING_FAILURE, value.source(), value.artifactId(), value.signal().signalId()));
        }
        for (SnapshotIssue issue : snapshot.issues()) {
            reasons.add(new DecisionReason(issue.code(), issue.source(), issue.artifactId(), issue.signalId()));
        }
        for (EvidenceContradiction contradiction : snapshot.contradictions()) {
            reasons.add(new DecisionReason(
                ReasonCode.CONTRADICTION, null, contradiction.leftArtifactId(), contradiction.factKey()));
        }
        for (ArtifactSignal value : soft) {
            reasons.add(new DecisionReason(
                ReasonCode.NON_BLOCKING_CONCERN,
                value.source(), value.artifactId(), value.signal().signalId()));
        }
        if (outcome == ReleaseOutcome.GO) {
            reasons.add(new DecisionReason(ReasonCode.ALL_GATES_PASSED, null, null, null));
        }

        List<String> blockingIds = hard.stream().map(value -> value.signal().signalId()).toList();
        List<String> waivableIds = hard.stream()
            .filter(value -> waivable(value.signal()))
            .map(value -> value.signal().signalId())
            .toList();
        List<DimensionSummary> dimensions = dimensionSummaries(signals);
        ReleaseGateDecision draft = new ReleaseGateDecision(
            decisionId, snapshot.snapshotId(), snapshot.snapshotHash(), snapshot.scope(),
            snapshot.policyVersion(), outcome, reasons, dimensions, blockingIds, waivableIds,
            snapshot.asOf(), ZERO_SHA256, "pending");
        String decisionHash = hashing.decisionHash(draft);
        ReleaseGateDecision withHash = new ReleaseGateDecision(
            draft.decisionId(), draft.snapshotId(), draft.snapshotHash(), draft.scope(), draft.policyVersion(),
            draft.outcome(), draft.reasons(), draft.dimensions(), draft.blockingSignalIds(),
            draft.waivableBlockingSignalIds(), draft.decidedAt(), decisionHash, "pending");
        return new ReleaseGateDecision(
            withHash.decisionId(), withHash.snapshotId(), withHash.snapshotHash(), withHash.scope(),
            withHash.policyVersion(), withHash.outcome(), withHash.reasons(), withHash.dimensions(),
            withHash.blockingSignalIds(), withHash.waivableBlockingSignalIds(), withHash.decidedAt(),
            withHash.decisionHash(), ReleaseHashing.decisionKey(withHash.decisionId(), snapshot));
    }

    public void requireExceptionAllowed(
        ReleaseEvidenceSnapshot snapshot,
        ReleaseGateDecision decision,
        ReleaseExceptionRequest request
    ) {
        if (decision.outcome() != ReleaseOutcome.NO_GO
            || !snapshot.issues().isEmpty() || !snapshot.contradictions().isEmpty()
            || !request.decisionId().equals(decision.decisionId())
            || !request.snapshotId().equals(snapshot.snapshotId())
            || !request.decisionHash().equals(decision.decisionHash())
            || !request.snapshotHash().equals(snapshot.snapshotHash())
            || !request.scope().equals(snapshot.scope())
            || request.originalOutcome() != decision.outcome()
            || !new HashSet<>(request.targetedSignalIds()).equals(new HashSet<>(decision.blockingSignalIds()))
            || !decision.waivableBlockingSignalIds().containsAll(decision.blockingSignalIds())
            || request.validFrom().isBefore(decision.decidedAt())
            || !hashing.exceptionPayloadHash(request).equals(request.payloadHash())) {
            throw new ReleaseGateException(
                ReleaseFailureCode.EXCEPTION_NOT_ALLOWED,
                "Временное разрешение не может скрыть неизвестность, противоречие или неразрешаемый блокер");
        }
    }

    private void inspectRead(
        AssessCommand command,
        EvidenceReadResult read,
        String bindingHash,
        List<SnapshotIssue> issues,
        List<ArtifactSignal> signals
    ) {
        if (read.status() == ReadStatus.MISSING) {
            issues.add(new SnapshotIssue(ReasonCode.SOURCE_MISSING, read.source(), null, null));
            return;
        }
        if (read.status() == ReadStatus.UNAVAILABLE) {
            issues.add(new SnapshotIssue(ReasonCode.SOURCE_UNAVAILABLE, read.source(), null, null));
            return;
        }
        if (read.observedAt().isAfter(command.asOf())) {
            issues.add(new SnapshotIssue(ReasonCode.EVIDENCE_FROM_FUTURE, read.source(), null, null));
        }
        JourneyEvidenceBundle bundle = read.bundle();
        if (!bundle.releaseBindingHash().equals(bindingHash) || bundle.source() != read.source()) {
            issues.add(new SnapshotIssue(ReasonCode.SOURCE_BINDING_MISMATCH, read.source(), null, null));
        }
        if (!hashing.bundleHash(bundle).equals(bundle.bundleHash())) {
            issues.add(new SnapshotIssue(ReasonCode.BUNDLE_HASH_INVALID, read.source(), null, null));
        }
        Set<EvidenceKind> actualKinds = EnumSet.noneOf(EvidenceKind.class);
        for (EvidenceArtifact artifact : bundle.artifacts()) {
            actualKinds.add(artifact.kind());
            if (!hashing.versionHash(artifact.version()).equals(artifact.version().versionHash())) {
                issues.add(new SnapshotIssue(
                    ReasonCode.VERSION_HASH_INVALID, read.source(), artifact.artifactId(), null));
            }
            if (artifact.integrity() == EvidenceIntegrity.UNKNOWN) {
                issues.add(new SnapshotIssue(
                    ReasonCode.EVIDENCE_INTEGRITY_UNKNOWN, read.source(), artifact.artifactId(), null));
            } else if (artifact.integrity() == EvidenceIntegrity.INVALID) {
                issues.add(new SnapshotIssue(
                    ReasonCode.EVIDENCE_INTEGRITY_INVALID, read.source(), artifact.artifactId(), null));
            }
            if (artifact.capturedAt().isAfter(command.asOf()) || bundle.capturedAt().isAfter(command.asOf())) {
                issues.add(new SnapshotIssue(
                    ReasonCode.EVIDENCE_FROM_FUTURE, read.source(), artifact.artifactId(), null));
            }
            if (!artifact.validUntil().isAfter(command.asOf())) {
                issues.add(new SnapshotIssue(
                    ReasonCode.EVIDENCE_STALE, read.source(), artifact.artifactId(), null));
            }
            boolean hasFail = artifact.signals().stream().anyMatch(signal -> signal.state() == SignalState.FAIL);
            boolean hasUnknown = artifact.signals().stream().anyMatch(signal -> signal.state() == SignalState.UNKNOWN);
            if (artifact.evaluation() == EvidenceEvaluation.FAILED && !hasFail
                || artifact.evaluation() == EvidenceEvaluation.PASSED && (hasFail || hasUnknown)) {
                issues.add(new SnapshotIssue(
                    ReasonCode.CONTRADICTION, read.source(), artifact.artifactId(), null));
            }
            for (QualitySignal signal : artifact.signals()) {
                signals.add(new ArtifactSignal(read.source(), artifact.artifactId(), signal));
                if (signal.state() == SignalState.UNKNOWN) {
                    issues.add(new SnapshotIssue(
                        ReasonCode.SIGNAL_UNKNOWN, read.source(), artifact.artifactId(), signal.signalId()));
                } else if (signal.denominator() <= 0) {
                    issues.add(new SnapshotIssue(
                        ReasonCode.DENOMINATOR_MISSING, read.source(), artifact.artifactId(), signal.signalId()));
                }
            }
        }
        for (EvidenceKind required : REQUIRED_KINDS.get(read.source())) {
            if (!actualKinds.contains(required)) {
                issues.add(new SnapshotIssue(
                    ReasonCode.REQUIRED_ARTIFACT_MISSING, read.source(), null, required.name()));
            }
        }
    }

    private ContradictionResult contradictions(List<ArtifactSignal> values) {
        Map<String, List<ArtifactSignal>> byFact = new HashMap<>();
        for (ArtifactSignal value : values) {
            byFact.computeIfAbsent(value.signal().factKey(), ignored -> new ArrayList<>()).add(value);
        }
        List<EvidenceContradiction> contradictions = new ArrayList<>();
        List<SnapshotIssue> internalIssues = new ArrayList<>();
        for (Map.Entry<String, List<ArtifactSignal>> entry : byFact.entrySet()) {
            List<ArtifactSignal> facts = entry.getValue();
            for (int left = 0; left < facts.size(); left++) {
                for (int right = left + 1; right < facts.size(); right++) {
                    ArtifactSignal first = facts.get(left);
                    ArtifactSignal second = facts.get(right);
                    if (first.signal().observedValueHash().equals(second.signal().observedValueHash())) {
                        continue;
                    }
                    if (first.artifactId().equals(second.artifactId())) {
                        internalIssues.add(new SnapshotIssue(
                            ReasonCode.CONTRADICTION, first.source(), first.artifactId(), entry.getKey()));
                    } else {
                        ArtifactSignal orderedFirst = first.artifactId().compareTo(second.artifactId()) <= 0
                            ? first : second;
                        ArtifactSignal orderedSecond = orderedFirst == first ? second : first;
                        contradictions.add(new EvidenceContradiction(
                            entry.getKey(), orderedFirst.artifactId(), orderedSecond.artifactId(),
                            orderedFirst.signal().observedValueHash(),
                            orderedSecond.signal().observedValueHash()));
                    }
                }
            }
        }
        return new ContradictionResult(contradictions, internalIssues);
    }

    private List<ArtifactSignal> artifactSignals(ReleaseEvidenceSnapshot snapshot) {
        List<ArtifactSignal> result = new ArrayList<>();
        for (EvidenceReadResult read : snapshot.reads()) {
            if (read.status() != ReadStatus.PRESENT) {
                continue;
            }
            for (EvidenceArtifact artifact : read.bundle().artifacts()) {
                for (QualitySignal signal : artifact.signals()) {
                    result.add(new ArtifactSignal(read.source(), artifact.artifactId(), signal));
                }
            }
        }
        return result;
    }

    private List<DimensionSummary> dimensionSummaries(List<ArtifactSignal> signals) {
        List<DimensionSummary> result = new ArrayList<>();
        for (QualityDimension dimension : QualityDimension.values()) {
            List<QualitySignal> values = signals.stream().map(ArtifactSignal::signal)
                .filter(signal -> signal.dimension() == dimension).toList();
            if (values.isEmpty()) {
                continue;
            }
            result.add(new DimensionSummary(
                dimension,
                count(values, SignalState.PASS), count(values, SignalState.WARN),
                count(values, SignalState.FAIL), count(values, SignalState.UNKNOWN)));
        }
        return result;
    }

    private int count(List<QualitySignal> signals, SignalState state) {
        return Math.toIntExact(signals.stream().filter(signal -> signal.state() == state).count());
    }

    private boolean waivable(QualitySignal signal) {
        return signal.severity() == SignalSeverity.HIGH
            && signal.dimension() != QualityDimension.SECURITY
            && signal.dimension() != QualityDimension.PRIVACY;
    }

    private static Map<JourneySource, Set<EvidenceKind>> requiredKinds() {
        Map<JourneySource, Set<EvidenceKind>> result = new EnumMap<>(JourneySource.class);
        for (JourneySource source : JourneySource.values()) {
            result.put(source, EnumSet.noneOf(EvidenceKind.class));
        }
        for (EvidenceKind kind : EvidenceKind.values()) {
            result.get(kind.source()).add(kind);
        }
        return Map.copyOf(result);
    }

    private record ArtifactSignal(JourneySource source, UUID artifactId, QualitySignal signal) {
    }

    private record ContradictionResult(
        List<EvidenceContradiction> contradictions,
        List<SnapshotIssue> internalIssues
    ) {
    }
}
