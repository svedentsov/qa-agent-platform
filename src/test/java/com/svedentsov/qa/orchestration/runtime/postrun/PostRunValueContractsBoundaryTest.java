package com.svedentsov.qa.orchestration.runtime.postrun;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PostRunValueContractsBoundaryTest {

    private static final Instant OBSERVED = Instant.parse("2026-07-01T00:00:00Z");
    private static final String HASH = "a".repeat(64);

    @Test
    void evidenceItemRejectsEveryInvalidIdentityAndTimeBoundary() {
        assertThatThrownBy(() -> item(null, 0, "TYPE", "ref", "v1", HASH,
                "VERIFIED", "TEST", OBSERVED, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> item(UUID.randomUUID(), -1, "TYPE", "ref", "v1", HASH,
                "VERIFIED", "TEST", OBSERVED, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> item(UUID.randomUUID(), 0, null, "ref", "v1", HASH,
                "VERIFIED", "TEST", OBSERVED, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> item(UUID.randomUUID(), 0, " ", "ref", "v1", HASH,
                "VERIFIED", "TEST", OBSERVED, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> item(UUID.randomUUID(), 0, "TYPE", null, "v1", HASH,
                "VERIFIED", "TEST", OBSERVED, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> item(UUID.randomUUID(), 0, "TYPE", "ref", null, HASH,
                "VERIFIED", "TEST", OBSERVED, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> item(UUID.randomUUID(), 0, "TYPE", "ref", "v1", "bad",
                "VERIFIED", "TEST", OBSERVED, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> item(UUID.randomUUID(), 0, "TYPE", "ref", "v1", HASH,
                null, "TEST", OBSERVED, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> item(UUID.randomUUID(), 0, "TYPE", "ref", "v1", HASH,
                "VERIFIED", null, OBSERVED, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> item(UUID.randomUUID(), 0, "TYPE", "ref", "v1", HASH,
                "VERIFIED", "TEST", null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> item(UUID.randomUUID(), 0, "TYPE", "ref", "v1", HASH,
                "VERIFIED", "TEST", OBSERVED, OBSERVED)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void evidenceItemVerificationChecksStatusClockObservationAndExpiry() {
        PostRunEvidenceItem unlimited = item(UUID.randomUUID(), 0, " TYPE ", " ref ", " v1 ", HASH,
                "VERIFIED", " TEST ", OBSERVED, null);
        assertThat(unlimited.itemType()).isEqualTo("TYPE");
        assertThat(unlimited.verifiedAt(null)).isFalse();
        assertThat(unlimited.verifiedAt(OBSERVED.minusSeconds(1))).isFalse();
        assertThat(unlimited.verifiedAt(OBSERVED)).isTrue();

        PostRunEvidenceItem invalid = item(UUID.randomUUID(), 0, "TYPE", "ref", "v1", HASH,
                "INVALID", "TEST", OBSERVED, null);
        assertThat(invalid.verifiedAt(OBSERVED)).isFalse();
        PostRunEvidenceItem expiring = item(UUID.randomUUID(), 0, "TYPE", "ref", "v1", HASH,
                "VERIFIED", "TEST", OBSERVED, OBSERVED.plusSeconds(10));
        assertThat(expiring.verifiedAt(OBSERVED.plusSeconds(9))).isTrue();
        assertThat(expiring.verifiedAt(OBSERVED.plusSeconds(10))).isFalse();
    }

    @Test
    void evidencePackageDefaultsCollectionsAndProvenanceFailClosed() {
        UUID trajectoryId = UUID.randomUUID();
        PostRunEvidencePackage defaults = new PostRunEvidencePackage(
                trajectoryId, null, null, null, false, null, 0, null, null, null,
                null, null, null, null, null);
        assertThat(defaults.traceEvents()).isEmpty();
        assertThat(defaults.artifactRefs()).isEmpty();
        assertThat(defaults.signals()).isEmpty();
        assertThat(defaults.summary()).isEmpty();
        assertThat(defaults.provenance()).isEqualTo(PostRunEvidenceProvenance.INCOMPLETE);
        assertThat(defaults.hasSignal(null)).isFalse();
        assertThat(defaults.hasSignal(PostRunReviewSignal.MEMORY_PROPOSED)).isFalse();

        PostRunEvidencePackage incomplete = new PostRunEvidencePackage(
                trajectoryId, null, "source", "COMPLETED", false, "final", 1, "AGENT",
                "TMS_WORKER", "fp", List.of("event"), List.of(),
                List.of(PostRunReviewSignal.MEMORY_PROPOSED), Map.of(),
                PostRunEvidenceProvenance.INCOMPLETE);
        assertThat(incomplete.hasSignal(PostRunReviewSignal.MEMORY_PROPOSED)).isTrue();
        assertThat(incomplete.provenance()).isEqualTo(PostRunEvidenceProvenance.INCOMPLETE);
    }

    @Test
    void frozenPackageRequiresAllBindingsAndCombinesEligibilityWithUsability() {
        PostRunEvidencePackage evidence = evidence();
        UUID packageId = UUID.randomUUID();
        UUID reviewId = UUID.randomUUID();
        UUID trajectoryId = evidence.trajectoryId();
        for (int missing = 0; missing < 3; missing++) {
            int field = missing;
            assertThatThrownBy(() -> new FrozenPostRunEvidencePackage(
                    field == 0 ? null : packageId,
                    field == 1 ? null : reviewId,
                    field == 2 ? null : trajectoryId,
                    "v1", "REAL", "VERIFIED", "COMPLETE", true, HASH, HASH,
                    OBSERVED, List.of(), evidence, true)).isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> new FrozenPostRunEvidencePackage(
                packageId, reviewId, trajectoryId, "v1", "REAL", "VERIFIED", "COMPLETE",
                true, HASH, HASH, OBSERVED, List.of(), null, true))
                .isInstanceOf(IllegalArgumentException.class);

        FrozenPostRunEvidencePackage unusable = new FrozenPostRunEvidencePackage(
                packageId, reviewId, trajectoryId, "v1", "REAL", "VERIFIED", "COMPLETE",
                true, HASH, HASH, OBSERVED, null, evidence, false);
        assertThat(unusable.items()).isEmpty();
        assertThat(unusable.allowsProductionLearning()).isFalse();
        FrozenPostRunEvidencePackage ineligible = new FrozenPostRunEvidencePackage(
                packageId, reviewId, trajectoryId, "v1", "REAL", "VERIFIED", "COMPLETE",
                false, HASH, HASH, OBSERVED, List.of(), evidence, true);
        assertThat(ineligible.allowsProductionLearning()).isFalse();
        FrozenPostRunEvidencePackage eligible = new FrozenPostRunEvidencePackage(
                packageId, reviewId, trajectoryId, "v1", "REAL", "VERIFIED", "COMPLETE",
                true, HASH, HASH, OBSERVED, List.of(), evidence, true);
        assertThat(eligible.allowsProductionLearning()).isTrue();
        assertThat(eligible.itemIds()).isEmpty();
    }

    @Test
    void replayApprovalChecksEveryRequiredInputAndNormalizesSafeValues() {
        UUID id = UUID.randomUUID();
        assertThat(command(id, false, true, "ADMIN", "actor", "reason").hasAdminApproval()).isFalse();
        assertThat(command(id, true, false, "ADMIN", "actor", "reason").hasAdminApproval()).isFalse();
        assertThat(command(id, true, true, "ADMIN", null, "reason").hasAdminApproval()).isFalse();
        assertThat(command(id, true, true, "ADMIN", " ", "reason").hasAdminApproval()).isFalse();
        assertThat(command(id, true, true, "ADMIN", "actor", null).hasAdminApproval()).isFalse();
        assertThat(command(id, true, true, null, "actor", "reason").hasAdminApproval()).isFalse();
        assertThat(command(id, true, true, "OTHER", "actor", "reason").hasAdminApproval()).isFalse();
        assertThat(command(id, true, true, " admin ", "actor", "reason").hasAdminApproval()).isTrue();
        assertThat(command(id, true, true, "post_run_review_replay", "actor", "reason")
                .hasAdminApproval()).isTrue();

        PostRunReviewReplayCommand blank = command(id, true, true, " ", " ", " ");
        assertThat(blank.safeApprovalScope()).isEqualTo("none");
        assertThat(blank.safeActor()).isEqualTo("system");
        assertThat(blank.safeReason()).isEqualTo("manual replay");
        PostRunReviewReplayCommand normalized = command(id, true, true, " admin ", " actor ", " reason ");
        assertThat(normalized.safeApprovalScope()).isEqualTo("ADMIN");
        assertThat(normalized.safeActor()).isEqualTo("actor");
        assertThat(normalized.safeReason()).isEqualTo("reason");
    }

    @Test
    void qualityGateDefaultsReasonsAndExposesEveryVerdictPredicate() {
        PostRunQualityGateResult defaulted = PostRunQualityGateResult.notEvaluated(null, null);
        assertThat(defaulted.reason()).isEqualTo("evidence was not evaluated");
        assertThat(defaulted.scorecard().findings()).containsExactly("evidence_not_evaluated");
        PostRunQualityGateResult blank = PostRunQualityGateResult.notEvaluated(" ", " ");
        assertThat(blank.reason()).isEqualTo("evidence was not evaluated");
        PostRunQualityGateResult explicit = PostRunQualityGateResult.notEvaluated(" reason ", "finding");
        assertThat(explicit.reason()).isEqualTo(" reason ");
        assertThat(explicit.scorecard().findings()).containsExactly("finding");

        for (PostRunQualityGateVerdict verdict : PostRunQualityGateVerdict.values()) {
            PostRunQualityGateResult result = new PostRunQualityGateResult(verdict, null, "reason");
            assertThat(result.allowCandidates())
                    .isEqualTo(verdict == PostRunQualityGateVerdict.ALLOW_CANDIDATE_CREATION);
            assertThat(result.blockedBySafety())
                    .isEqualTo(verdict == PostRunQualityGateVerdict.BLOCK_BY_SAFETY);
            assertThat(result.notEvaluated())
                    .isEqualTo(verdict == PostRunQualityGateVerdict.NOT_EVALUATED);
        }
    }

    @Test
    void reviewerValuesNormalizeCollectionsAndFilterBlankReferences() {
        assertThatThrownBy(() -> new PostRunReviewerDecision(
                null, null, null, null, null, null, null, 0, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        PostRunReviewerDecision decision = new PostRunReviewerDecision(
                PostRunReviewDecisionType.MEMORY_CANDIDATE, null, null, null, null,
                null, null, 0.5, List.of("e1", " "), List.of("tag", " "));
        assertThat(decision.evidenceRefs()).containsExactly("e1");
        assertThat(decision.tags()).containsExactly("tag");
        PostRunReviewerDecision empty = new PostRunReviewerDecision(
                PostRunReviewDecisionType.MEMORY_CANDIDATE, null, null, null, null,
                null, null, 0.5, null, null);
        assertThat(empty.evidenceRefs()).isEmpty();
        assertThat(empty.tags()).isEmpty();

        PostRunReviewerOutput output = new PostRunReviewerOutput(
                null, null, null, null, " ", null);
        assertThat(output.outcome()).isEqualTo(PostRunReviewOutcome.NO_OP);
        assertThat(output.decisions()).isEmpty();
        assertThat(output.reviewerVersion()).isEmpty();
        PostRunReviewerOutput normalized = new PostRunReviewerOutput(
                PostRunReviewOutcome.NO_OP, List.of(decision), "summary", "reason", " v2 ", Map.of());
        assertThat(normalized.reviewerVersion()).isEqualTo("v2");
    }

    @Test
    void candidateRefsAndRoutingCoverSuccessFailureDefaultsAndSerializationErrors() throws Exception {
        PostRunCandidateRef blank = new PostRunCandidateRef(null, " ", null, null, " ", null);
        assertThat(blank.refType()).isEmpty();
        assertThat(blank.success()).isFalse();
        PostRunCandidateRef created = new PostRunCandidateRef(
                " type ", " id ", " decision ", "target", " CREATED ", "message");
        PostRunCandidateRef duplicate = new PostRunCandidateRef(
                "type", "id", "decision", "target", "DUPLICATE", "message");
        assertThat(created.refType()).isEqualTo("type");
        assertThat(created.success()).isTrue();
        assertThat(duplicate.success()).isTrue();

        PostRunCandidateRoutingResult empty = new PostRunCandidateRoutingResult(null);
        assertThat(empty.hasCandidates()).isFalse();
        assertThat(empty.hasFailures()).isFalse();
        assertThat(empty.refsJson(null)).isEqualTo("[]");
        PostRunCandidateRoutingResult successes = new PostRunCandidateRoutingResult(List.of(created, duplicate));
        assertThat(successes.hasCandidates()).isTrue();
        assertThat(successes.hasFailures()).isFalse();
        PostRunCandidateRoutingResult mixed = new PostRunCandidateRoutingResult(List.of(blank, created));
        assertThat(mixed.hasCandidates()).isTrue();
        assertThat(mixed.hasFailures()).isTrue();

        ObjectMapper broken = mock(ObjectMapper.class);
        when(broken.writeValueAsString(any())).thenThrow(new JsonProcessingException("broken") { });
        assertThatThrownBy(() -> mixed.refsJson(broken))
                .isInstanceOf(IllegalArgumentException.class)
                .hasCauseInstanceOf(JsonProcessingException.class);
    }

    @Test
    void claimExpectationAndOutputExceptionEnforceTheirContracts() {
        UUID reviewId = UUID.randomUUID();
        UUID token = UUID.randomUUID();
        Instant expiry = OBSERVED.plusSeconds(60);
        assertThatThrownBy(() -> new PostRunReviewClaim(null, 0, token, "worker", expiry, 1))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new PostRunReviewClaim(reviewId, 0, null, "worker", expiry, 1))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new PostRunReviewClaim(reviewId, 0, token, null, expiry, 1))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new PostRunReviewClaim(reviewId, 0, token, "worker", null, 1))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new PostRunReviewClaim(reviewId, -1, token, "worker", expiry, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PostRunReviewClaim(reviewId, 0, token, "worker", expiry, 0))
                .isInstanceOf(IllegalArgumentException.class);

        PostRunEvaluationExpectation expectation = new PostRunEvaluationExpectation(
                false, false, false, false, PostRunReviewOutcome.NO_OP,
                null, null, null, null);
        assertThat(expectation.allowedDecisionTypes()).isEmpty();
        assertThat(expectation.forbiddenDecisionTypes()).isEmpty();
        assertThat(expectation.mustMention()).isEmpty();
        assertThat(expectation.mustNotMention()).isEmpty();

        Throwable cause = new IllegalStateException("cause");
        assertThat(new PostRunReviewerOutputException("message").failureType())
                .isEqualTo(PostRunReviewFailureTypes.REVIEWER_INVALID_OUTPUT);
        assertThat(new PostRunReviewerOutputException("message", cause).getCause()).isSameAs(cause);
        assertThat(new PostRunReviewerOutputException("message", null, cause).failureType())
                .isEqualTo(PostRunReviewFailureTypes.REVIEWER_INVALID_OUTPUT);
        assertThat(new PostRunReviewerOutputException("message", " ", cause).failureType())
                .isEqualTo(PostRunReviewFailureTypes.REVIEWER_INVALID_OUTPUT);
        assertThat(new PostRunReviewerOutputException("message", "CUSTOM", cause).failureType())
                .isEqualTo("CUSTOM");
    }

    private PostRunEvidenceItem item(
            UUID id,
            int ordinal,
            String type,
            String ref,
            String version,
            String contentHash,
            String integrity,
            String trust,
            Instant observed,
            Instant expires
    ) {
        return new PostRunEvidenceItem(
                id, ordinal, type, ref, version, contentHash, integrity, trust,
                observed, expires, Map.of(), HASH);
    }

    private PostRunEvidencePackage evidence() {
        return new PostRunEvidencePackage(
                UUID.randomUUID(), null, "source", "COMPLETED", false, "final", 1,
                "AGENT", "TMS_WORKER", "fp", List.of("event"), List.of(),
                List.of(PostRunReviewSignal.MEMORY_PROPOSED), Map.of(), PostRunEvidenceProvenance.REAL);
    }

    private PostRunReviewReplayCommand command(
            UUID id,
            boolean force,
            boolean approved,
            String scope,
            String actor,
            String reason
    ) {
        return new PostRunReviewReplayCommand(id, force, approved, false, scope, actor, reason);
    }
}
