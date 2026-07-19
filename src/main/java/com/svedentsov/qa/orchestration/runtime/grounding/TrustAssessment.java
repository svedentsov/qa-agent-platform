package com.svedentsov.qa.orchestration.runtime.grounding;

import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/** Authorization and hash integrity are recorded separately from content authority. */
public record TrustAssessment(
        Set<TrustBasis> bases,
        TrustStatus status,
        boolean authorized,
        boolean integrityVerified
) {

    public TrustAssessment {
        bases = Set.copyOf(new LinkedHashSet<>(bases == null ? Set.of() : bases));
        if (bases.isEmpty()) {
            throw new IllegalArgumentException("trust bases must not be empty");
        }
        status = Objects.requireNonNull(status, "status");
        if (status == TrustStatus.TRUSTED && !bases.contains(TrustBasis.CONTENT_AUTHORITY)) {
            throw new IllegalArgumentException("TRUSTED requires CONTENT_AUTHORITY");
        }
        if (status == TrustStatus.POLICY_ALLOWED
                && (!(bases.contains(TrustBasis.USER_BOUND)
                || bases.contains(TrustBasis.TENANT_CONTROLLED))
                || bases.contains(TrustBasis.AUTHORIZATION_ONLY)
                || bases.contains(TrustBasis.SYNTHETIC)
                || bases.contains(TrustBasis.UNKNOWN))) {
            throw new IllegalArgumentException(
                    "POLICY_ALLOWED requires only explicit user or tenant-controlled bases"
            );
        }
        if (status == TrustStatus.SYNTHETIC && !bases.contains(TrustBasis.SYNTHETIC)) {
            throw new IllegalArgumentException("SYNTHETIC status requires SYNTHETIC basis");
        }
        if (status == TrustStatus.UNKNOWN && !bases.contains(TrustBasis.UNKNOWN)) {
            throw new IllegalArgumentException("UNKNOWN status requires UNKNOWN basis");
        }
    }

    public static TrustAssessment unknown() {
        return new TrustAssessment(Set.of(TrustBasis.UNKNOWN), TrustStatus.UNKNOWN, false, false);
    }

    public boolean acceptableForGroundedCompletion() {
        if (!authorized || !integrityVerified) {
            return false;
        }
        if (status == TrustStatus.TRUSTED) {
            return bases.contains(TrustBasis.CONTENT_AUTHORITY);
        }
        return status == TrustStatus.POLICY_ALLOWED
                && (bases.contains(TrustBasis.USER_BOUND)
                || bases.contains(TrustBasis.TENANT_CONTROLLED));
    }
}
