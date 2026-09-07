package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorReleaseReadinessPolicy.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

class PushEvaluatorReleaseReadinessPolicyTest {
    private static final Instant NOW = Instant.parse("2026-09-07T10:00:00Z");
    private static final UUID PROJECT = UUID.randomUUID(), VERSION = UUID.randomUUID(), FAMILY = UUID.randomUUID(), POLICY = UUID.randomUUID();
    private static final String DIGEST = "a".repeat(64);
    private final PushEvaluatorReleaseReadinessPolicy policy = new PushEvaluatorReleaseReadinessPolicy();

    @Test void exactIndependentEvidenceIsReadyAndKeepsDraftIdentity() {
        var result = policy.evaluate(current(), evidence(null), NOW);
        assertThat(result.ready()).isTrue();
        assertThat(result.scope()).isEqualTo(current().scope());
        assertThat(result.computedAt()).isEqualTo(NOW);
        assertThatThrownBy(() -> result.reasons().add(Reason.APPROVAL_MISSING)).isInstanceOf(UnsupportedOperationException.class);
    }

    @ParameterizedTest @EnumSource(Reason.class)
    void everyBlockerPreventsRelease(Reason reason) {
        var base = current();
        var current = new Current(base.scope(), reason != Reason.GLOBAL_VERSION_INVALID,
            reason == Reason.DEPENDENCIES_UNRESOLVED ? null : DIGEST, POLICY, 120,
            reason == Reason.OPERATIONALLY_BLOCKED);
        var result = policy.evaluate(current, reason == Reason.APPROVAL_MISSING ? null : evidence(reason), NOW);
        assertThat(result.ready()).isFalse();
        assertThat(result.reasons()).contains(reason);
    }

    @Test void projectAApprovalCannotAuthorizeProjectBOrDiscloseItsEvidenceState() {
        var other = new Current(new Scope(UUID.randomUUID(), "CHECK_CODE", VERSION, FAMILY, 3), true, DIGEST, POLICY, 120, false);
        var result = policy.evaluate(other, evidence(Reason.APPROVAL_REVOKED), NOW);
        assertThat(result.reasons()).containsExactly(Reason.EVIDENCE_SCOPE_MISMATCH);
        assertThat(policy.evaluate(current(), evidence(null), NOW).ready()).isTrue();
    }

    @Test void stricterProjectThresholdAndExpiryBoundaryAreApplied() {
        var stricter = new Current(current().scope(), true, DIGEST, POLICY, 121, false);
        assertThat(policy.evaluate(stricter, evidence(null), NOW).reasons()).containsExactly(Reason.CONTROL_INSUFFICIENT);
        assertThat(policy.evaluate(current(), evidence(Reason.EVIDENCE_EXPIRED), NOW.minusNanos(1)).ready()).isTrue();
        assertThat(policy.evaluate(current(), evidence(Reason.EVIDENCE_EXPIRED), NOW).ready()).isFalse();
    }

    @Test void missingHistoricalDigestCannotBeFilledFromCurrentConfiguration() {
        assertThat(policy.evaluate(current(), evidence(Reason.EVIDENCE_DEPENDENCIES_UNKNOWN), NOW).reasons())
            .containsExactly(Reason.EVIDENCE_DEPENDENCIES_UNKNOWN);
        assertThatThrownBy(() -> new Current(current().scope(), true, DIGEST, POLICY, 20, false))
            .isInstanceOf(IllegalArgumentException.class);
    }

    private static Current current() {
        return new Current(new Scope(PROJECT, "CHECK_CODE", VERSION, FAMILY, 3), true, DIGEST, POLICY, 120, false);
    }

    private static Evidence evidence(Reason reason) {
        return new Evidence(UUID.randomUUID(), PROJECT, "CHECK_CODE",
            reason == Reason.EVIDENCE_SCOPE_MISMATCH ? UUID.randomUUID() : VERSION,
            reason == Reason.EVIDENCE_DEPENDENCIES_UNKNOWN ? null : reason == Reason.EVIDENCE_DEPENDENCIES_CHANGED ? "b".repeat(64) : DIGEST,
            reason == Reason.QUALITY_POLICY_CHANGED ? UUID.randomUUID() : POLICY,
            reason == Reason.INDEPENDENT_CONTROL_REQUIRED ? Origin.AUTHOR_SELECTED_SMOKE : Origin.INDEPENDENT_CONTROL,
            reason == Reason.APPROVAL_REVOKED, reason != Reason.CONTROL_NOT_CLEAN_HELD_OUT,
            reason == Reason.CONTROL_INSUFFICIENT ? 119 : 120, reason != Reason.EVIDENCE_NOT_RELEASE_ELIGIBLE,
            reason == Reason.EVIDENCE_NOT_YET_VALID ? NOW.plusSeconds(1) : NOW.minusSeconds(1),
            reason == Reason.EVIDENCE_EXPIRED ? NOW : null);
    }
}
