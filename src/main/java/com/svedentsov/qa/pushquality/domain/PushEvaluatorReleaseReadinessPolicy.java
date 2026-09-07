package com.svedentsov.qa.pushquality.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Shared pure policy for preview and transactional publication. Inputs require authorized, current storage reads. */
public final class PushEvaluatorReleaseReadinessPolicy {
    public enum Reason {
        GLOBAL_VERSION_INVALID, DEPENDENCIES_UNRESOLVED, OPERATIONALLY_BLOCKED,
        APPROVAL_MISSING, EVIDENCE_SCOPE_MISMATCH, EVIDENCE_DEPENDENCIES_UNKNOWN,
        EVIDENCE_DEPENDENCIES_CHANGED, QUALITY_POLICY_CHANGED, APPROVAL_REVOKED,
        INDEPENDENT_CONTROL_REQUIRED, CONTROL_NOT_CLEAN_HELD_OUT,
        CONTROL_INSUFFICIENT, EVIDENCE_NOT_RELEASE_ELIGIBLE, EVIDENCE_NOT_YET_VALID,
        EVIDENCE_EXPIRED
    }
    public enum Origin { INDEPENDENT_CONTROL, AUTHOR_SELECTED_SMOKE }

    public record Scope(UUID projectId, String evaluatorCode, UUID evaluatorVersionId,
                        UUID profileFamilyId, long profileRevision) {
        public Scope {
            Objects.requireNonNull(projectId);
            Objects.requireNonNull(evaluatorVersionId);
            Objects.requireNonNull(profileFamilyId);
            if (evaluatorCode == null || !evaluatorCode.matches("[A-Z][A-Z0-9_]{2,159}") || profileRevision < 0) {
                throw new IllegalArgumentException("Invalid release scope");
            }
        }
    }

    /** Never supplied by a release request: resolve these facts from the project policy and exact draft. */
    public record Current(Scope scope, boolean globallyValid, String dependenciesFingerprint,
                          UUID policyVersionId, int requiredControlItems, boolean operationallyBlocked) {
        public Current {
            Objects.requireNonNull(scope);
            Objects.requireNonNull(policyVersionId);
            optionalDigest(dependenciesFingerprint);
            if (requiredControlItems < 120) throw new IllegalArgumentException("Independent control floor is 120");
        }
    }

    /** Safe evidence metadata only; no oracle, prompt or raw source. Null expiry means policy has no age limit. */
    public record Evidence(UUID decisionId, UUID projectId, String evaluatorCode, UUID evaluatorVersionId,
                           String dependenciesFingerprint, UUID policyVersionId, Origin origin,
                           boolean revoked, boolean cleanHeldOut, int controlItems,
                           boolean releaseEligible, Instant approvedAt, Instant expiresAt) {
        public Evidence {
            Objects.requireNonNull(decisionId);
            Objects.requireNonNull(projectId);
            Objects.requireNonNull(evaluatorCode);
            Objects.requireNonNull(evaluatorVersionId);
            Objects.requireNonNull(policyVersionId);
            Objects.requireNonNull(origin);
            Objects.requireNonNull(approvedAt);
            optionalDigest(dependenciesFingerprint);
            if (controlItems < 0 || expiresAt != null && !expiresAt.isAfter(approvedAt)) {
                throw new IllegalArgumentException("Invalid release evidence metadata");
            }
        }
    }

    public record Result(Scope scope, Instant computedAt, List<Reason> reasons) {
        public Result {
            Objects.requireNonNull(scope);
            Objects.requireNonNull(computedAt);
            reasons = List.copyOf(reasons);
        }
        public boolean ready() { return reasons.isEmpty(); }
    }

    public Result evaluate(Current current, Evidence evidence, Instant now) {
        Objects.requireNonNull(current);
        Objects.requireNonNull(now);
        var reasons = new ArrayList<Reason>();
        if (!current.globallyValid()) reasons.add(Reason.GLOBAL_VERSION_INVALID);
        if (current.dependenciesFingerprint() == null) reasons.add(Reason.DEPENDENCIES_UNRESOLVED);
        if (current.operationallyBlocked()) reasons.add(Reason.OPERATIONALLY_BLOCKED);
        if (evidence == null) {
            reasons.add(Reason.APPROVAL_MISSING);
            return new Result(current.scope(), now, reasons);
        }
        var scope = current.scope();
        if (!scope.projectId().equals(evidence.projectId())
            || !scope.evaluatorCode().equals(evidence.evaluatorCode())
            || !scope.evaluatorVersionId().equals(evidence.evaluatorVersionId())) {
            // Do not disclose another scope's revocation/control/policy state.
            reasons.add(Reason.EVIDENCE_SCOPE_MISMATCH);
            return new Result(scope, now, reasons);
        }
        if (evidence.dependenciesFingerprint() == null) reasons.add(Reason.EVIDENCE_DEPENDENCIES_UNKNOWN);
        else if (current.dependenciesFingerprint() != null
            && !current.dependenciesFingerprint().equals(evidence.dependenciesFingerprint())) {
            reasons.add(Reason.EVIDENCE_DEPENDENCIES_CHANGED);
        }
        if (!current.policyVersionId().equals(evidence.policyVersionId())) reasons.add(Reason.QUALITY_POLICY_CHANGED);
        if (evidence.revoked()) reasons.add(Reason.APPROVAL_REVOKED);
        if (evidence.origin() != Origin.INDEPENDENT_CONTROL) reasons.add(Reason.INDEPENDENT_CONTROL_REQUIRED);
        if (!evidence.cleanHeldOut()) reasons.add(Reason.CONTROL_NOT_CLEAN_HELD_OUT);
        if (evidence.controlItems() < current.requiredControlItems()) reasons.add(Reason.CONTROL_INSUFFICIENT);
        if (!evidence.releaseEligible()) reasons.add(Reason.EVIDENCE_NOT_RELEASE_ELIGIBLE);
        if (now.isBefore(evidence.approvedAt())) reasons.add(Reason.EVIDENCE_NOT_YET_VALID);
        if (evidence.expiresAt() != null && !now.isBefore(evidence.expiresAt())) reasons.add(Reason.EVIDENCE_EXPIRED);
        return new Result(scope, now, reasons);
    }

    private static void optionalDigest(String value) {
        if (value != null && !value.matches("[a-f0-9]{64}")) throw new IllegalArgumentException("Invalid dependency digest");
    }
}
