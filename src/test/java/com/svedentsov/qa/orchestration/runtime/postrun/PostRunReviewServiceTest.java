package com.svedentsov.qa.orchestration.runtime.postrun;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PostRunReviewServiceTest {

    @Mock
    private PostRunReviewRepository repository;
    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private R2dbcEntityTemplate entityTemplate;
    @Mock
    private PostRunReviewWorkRepository workRepository;

    private final Clock clock = Clock.fixed(Instant.parse("2026-07-04T00:43:00Z"), ZoneOffset.UTC);
    private PostRunReviewProperties properties;
    private PostRunReviewService service;

    @BeforeEach
    void setUp() {
        properties = new PostRunReviewProperties();
        properties.setReviewerVersion("v-test");
        properties.setRetryLimit(2);
        properties.setRetryDelay(Duration.ofMinutes(10));
        service = new PostRunReviewService(repository, entityTemplate, properties, workRepository, clock);
        lenient().when(entityTemplate.insert(PostRunReviewRecord.class).using(any(PostRunReviewRecord.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        lenient().when(repository.save(any(PostRunReviewRecord.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        lenient().when(workRepository.findDerivedReviewId(any(UUID.class), anyString(), anyString()))
                .thenReturn(Mono.empty());
        clearInvocations(entityTemplate);
    }

    @Test
    void queuesNewReviewWithNormalizedIdempotencyKey() {
        UUID trajectoryId = UUID.randomUUID();
        when(repository.findFirstByTrajectoryIdAndReviewerVersionAndRuntimeModeFingerprintOrderByGenerationDescCreatedAtDesc(
                trajectoryId, "v-test", "mode_123"))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.queue(request(trajectoryId, " mode_123 ", false)))
                .assertNext(record -> {
                    assertThat(record.getId()).isNotNull();
                    assertThat(record.getTrajectoryId()).isEqualTo(trajectoryId);
                    assertThat(record.getReviewerVersion()).isEqualTo("v-test");
                    assertThat(record.getRuntimeModeFingerprint()).isEqualTo("mode_123");
                    assertThat(record.getStatus()).isEqualTo(PostRunReviewStatus.QUEUED.name());
                    assertThat(record.getCandidateRefsJson()).isEqualTo("[]");
                    assertThat(record.getRetryCount()).isZero();
                    assertThat(record.getGeneration()).isZero();
                    assertThat(record.getPhase()).isEqualTo(PostRunReviewPhase.PREPARING.name());
                    assertThat(record.getAvailableAt()).isEqualTo(Instant.parse("2026-07-04T00:43:00Z"));
                    assertThat(record.getAttemptCount()).isZero();
                    assertThat(record.getMaxAttempts()).isEqualTo(3);
                    assertThat(record.getCreatedAt()).isEqualTo(Instant.parse("2026-07-04T00:43:00Z"));
                })
                .verifyComplete();
    }

    @Test
    void returnsExistingReviewWhenQueuedAgainWithoutForce() {
        UUID trajectoryId = UUID.randomUUID();
        PostRunReviewRecord existing = record(UUID.randomUUID(), PostRunReviewStatus.COMPLETED);
        when(repository.findFirstByTrajectoryIdAndReviewerVersionAndRuntimeModeFingerprintOrderByGenerationDescCreatedAtDesc(
                trajectoryId, "v-test", ""))
                .thenReturn(Mono.just(existing));

        StepVerifier.create(service.queue(request(trajectoryId, null, false)))
                .expectNext(existing)
                .verifyComplete();

        verify(entityTemplate, never()).insert(PostRunReviewRecord.class);
    }

    @Test
    void forceQueueUsesDatabaseAllocatedGeneration() {
        UUID trajectoryId = UUID.randomUUID();
        when(workRepository.nextGeneration()).thenReturn(Mono.just(5L));

        StepVerifier.create(service.queue(request(trajectoryId, null, true)))
                .assertNext(record -> {
                    assertThat(record.getTrajectoryId()).isEqualTo(trajectoryId);
                    assertThat(record.getRuntimeModeFingerprint()).isEqualTo("");
                    assertThat(record.getGeneration()).isEqualTo(5L);
                })
                .verifyComplete();

        verify(workRepository).nextGeneration();
        verify(repository, never())
                .findFirstByTrajectoryIdAndReviewerVersionAndRuntimeModeFingerprintOrderByGenerationDescCreatedAtDesc(
                        any(), anyString(), anyString());
    }

    @Test
    void completesReviewWithOutcomeAndCandidateRefs() {
        UUID reviewId = UUID.randomUUID();
        PostRunReviewRecord queued = record(reviewId, PostRunReviewStatus.RUNNING);
        when(repository.findById(reviewId)).thenReturn(Mono.just(queued));

        StepVerifier.create(service.complete(
                        reviewId,
                        PostRunReviewOutcome.CANDIDATES_CREATED,
                        "Evidence summary",
                        "[{\"kind\":\"SKILL_PROPOSAL\"}]"
                ))
                .assertNext(record -> {
                    assertThat(record.getStatus()).isEqualTo(PostRunReviewStatus.COMPLETED.name());
                    assertThat(record.getOutcome()).isEqualTo(PostRunReviewOutcome.CANDIDATES_CREATED.name());
                    assertThat(record.getEvidenceSummary()).isEqualTo("Evidence summary");
                    assertThat(record.getCandidateRefsJson()).contains("SKILL_PROPOSAL");
                    assertThat(record.getCompletedAt()).isEqualTo(Instant.parse("2026-07-04T00:43:00Z"));
                    assertThat(record.getFailureType()).isNull();
                })
                .verifyComplete();
    }

    @Test
    void marksFailureRetryableUntilRetryLimit() {
        UUID reviewId = UUID.randomUUID();
        PostRunReviewRecord running = record(reviewId, PostRunReviewStatus.RUNNING);
        running.setRetryCount(1);
        when(repository.findById(reviewId)).thenReturn(Mono.just(running));

        StepVerifier.create(service.fail(reviewId, PostRunReviewFailureTypes.REVIEWER_TIMEOUT, "timeout", true))
                .assertNext(record -> {
                    assertThat(record.getStatus()).isEqualTo(PostRunReviewStatus.FAILED_RETRYABLE.name());
                    assertThat(record.getOutcome()).isEqualTo(PostRunReviewOutcome.FAILED.name());
                    assertThat(record.getFailureType()).isEqualTo(PostRunReviewFailureTypes.REVIEWER_TIMEOUT);
                    assertThat(record.getNextRetryAt()).isEqualTo(Instant.parse("2026-07-04T00:53:00Z"));
                })
                .verifyComplete();
    }

    @Test
    void marksFailureFinalWhenRetryLimitIsReached() {
        UUID reviewId = UUID.randomUUID();
        PostRunReviewRecord running = record(reviewId, PostRunReviewStatus.RUNNING);
        running.setRetryCount(2);
        when(repository.findById(reviewId)).thenReturn(Mono.just(running));

        StepVerifier.create(service.fail(reviewId, PostRunReviewFailureTypes.REVIEWER_TIMEOUT, "timeout", true))
                .assertNext(record -> {
                    assertThat(record.getStatus()).isEqualTo(PostRunReviewStatus.FAILED_FINAL.name());
                    assertThat(record.getNextRetryAt()).isNull();
                })
                .verifyComplete();
    }

    @Test
    void validatesQueueAndReturnsConcurrentInsertWinner() {
        StepVerifier.create(service.queue(null))
                .expectError(IllegalArgumentException.class)
                .verify();
        StepVerifier.create(service.queue(new PostRunReviewRequest(
                        null, null, null, null, null, null, null, null, null, false)))
                .expectError(IllegalArgumentException.class)
                .verify();

        UUID trajectoryId = UUID.randomUUID();
        PostRunReviewRecord winner = record(UUID.randomUUID(), PostRunReviewStatus.QUEUED);
        AtomicInteger subscriptions = new AtomicInteger();
        when(repository.findFirstByTrajectoryIdAndReviewerVersionAndRuntimeModeFingerprintOrderByGenerationDescCreatedAtDesc(
                trajectoryId, "v-test", ""))
                .thenReturn(Mono.defer(() -> subscriptions.incrementAndGet() == 1
                        ? Mono.empty()
                        : Mono.just(winner)));
        when(entityTemplate.insert(PostRunReviewRecord.class).using(any(PostRunReviewRecord.class)))
                .thenReturn(Mono.error(new DataIntegrityViolationException("insert race")));

        StepVerifier.create(service.queue(request(trajectoryId, " ", false)))
                .expectNext(winner)
                .verifyComplete();
        assertThat(subscriptions).hasValue(2);
    }

    @Test
    void markRunningInitializesLeaseAndRejectsExhaustedAttemptBudget() {
        UUID reviewId = UUID.randomUUID();
        PostRunReviewRecord queued = record(reviewId, PostRunReviewStatus.QUEUED);
        queued.setAttemptCount(null);
        queued.setMaxAttempts(null);
        queued.setGeneration(-2L);
        properties.setLeaseTtl(Duration.ZERO);
        when(repository.findById(reviewId)).thenReturn(Mono.just(queued));

        StepVerifier.create(service.markRunning(reviewId))
                .assertNext(saved -> {
                    assertThat(saved.getStatus()).isEqualTo(PostRunReviewStatus.RUNNING.name());
                    assertThat(saved.getPhase()).isEqualTo(PostRunReviewPhase.PREPARING.name());
                    assertThat(saved.getAttemptCount()).isEqualTo(1);
                    assertThat(saved.getMaxAttempts()).isEqualTo(3);
                    assertThat(saved.getGeneration()).isZero();
                    assertThat(saved.getClaimedBy()).isEqualTo("legacy-post-run-service");
                    assertThat(saved.getClaimToken()).isNotNull();
                    assertThat(saved.getLeaseExpiresAt()).isEqualTo(clock.instant().plus(Duration.ofMinutes(2)));
                    assertThat(saved.getStartedAt()).isEqualTo(clock.instant());
                })
                .verifyComplete();

        PostRunReviewRecord exhausted = record(UUID.randomUUID(), PostRunReviewStatus.QUEUED);
        exhausted.setAttemptCount(3);
        exhausted.setMaxAttempts(3);
        when(repository.findById(exhausted.getId())).thenReturn(Mono.just(exhausted));
        StepVerifier.create(service.markRunning(exhausted.getId()))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("exhausted"))
                .verify();
    }

    @Test
    void attachesBlankEvidenceSkipsAndCompletesWithSafeDefaults() {
        UUID evidenceId = UUID.randomUUID();
        PostRunReviewRecord running = record(evidenceId, PostRunReviewStatus.RUNNING);
        when(repository.findById(evidenceId)).thenReturn(Mono.just(running));
        StepVerifier.create(service.attachEvidence(evidenceId, "  "))
                .assertNext(saved -> assertThat(saved.getEvidenceSummary()).isNull())
                .verifyComplete();

        UUID skippedId = UUID.randomUUID();
        PostRunReviewRecord toSkip = record(skippedId, PostRunReviewStatus.RUNNING);
        toSkip.setClaimedBy("worker");
        toSkip.setClaimToken(UUID.randomUUID());
        when(repository.findById(skippedId)).thenReturn(Mono.just(toSkip));
        StepVerifier.create(service.skip(skippedId, " policy "))
                .assertNext(saved -> {
                    assertThat(saved.getStatus()).isEqualTo(PostRunReviewStatus.SKIPPED.name());
                    assertThat(saved.getOutcome()).isEqualTo(PostRunReviewOutcome.SKIPPED_BY_POLICY.name());
                    assertThat(saved.getFailureType()).isEqualTo(PostRunReviewFailureTypes.SKIPPED_BY_POLICY);
                    assertThat(saved.getFailureMessage()).isEqualTo("policy");
                    assertThat(saved.getPhase()).isEqualTo(PostRunReviewPhase.TERMINAL.name());
                    assertThat(saved.getClaimedBy()).isNull();
                    assertThat(saved.getClaimToken()).isNull();
                })
                .verifyComplete();

        UUID completedId = UUID.randomUUID();
        PostRunReviewRecord toComplete = record(completedId, PostRunReviewStatus.RUNNING);
        when(repository.findById(completedId)).thenReturn(Mono.just(toComplete));
        StepVerifier.create(service.complete(completedId, null, " ", " "))
                .assertNext(saved -> {
                    assertThat(saved.getOutcome()).isEqualTo(PostRunReviewOutcome.NO_OP.name());
                    assertThat(saved.getEvidenceSummary()).isNull();
                    assertThat(saved.getCandidateRefsJson()).isEqualTo("[]");
                })
                .verifyComplete();
    }

    @Test
    void failUsesSafeDefaultsAndPreservesPersistedOutputPhase() {
        UUID reviewId = UUID.randomUUID();
        PostRunReviewRecord running = record(reviewId, PostRunReviewStatus.RUNNING);
        running.setRetryCount(null);
        running.setReviewerOutputJson("{}");
        running.setClaimedBy("worker");
        when(repository.findById(reviewId)).thenReturn(Mono.just(running));

        StepVerifier.create(service.fail(reviewId, " ", " ", true, " [1] "))
                .assertNext(saved -> {
                    assertThat(saved.getStatus()).isEqualTo(PostRunReviewStatus.FAILED_RETRYABLE.name());
                    assertThat(saved.getFailureType()).isEqualTo(PostRunReviewFailureTypes.STORAGE_UNAVAILABLE);
                    assertThat(saved.getFailureMessage()).isNull();
                    assertThat(saved.getCandidateRefsJson()).isEqualTo("[1]");
                    assertThat(saved.getPhase()).isEqualTo(PostRunReviewPhase.OUTPUT_PERSISTED.name());
                    assertThat(saved.getClaimedBy()).isNull();
                })
                .verifyComplete();

        UUID finalId = UUID.randomUUID();
        PostRunReviewRecord finalFailure = record(finalId, PostRunReviewStatus.RUNNING);
        when(repository.findById(finalId)).thenReturn(Mono.just(finalFailure));
        StepVerifier.create(service.fail(finalId, "CUSTOM", "boom", false, null))
                .assertNext(saved -> {
                    assertThat(saved.getStatus()).isEqualTo(PostRunReviewStatus.FAILED_FINAL.name());
                    assertThat(saved.getPhase()).isEqualTo(PostRunReviewPhase.TERMINAL.name());
                    assertThat(saved.getCandidateRefsJson()).isEqualTo("[]");
                })
                .verifyComplete();
    }

    @Test
    void retryCreatesNewGenerationAndLeavesFailedSourceUntouched() {
        UUID reviewId = UUID.randomUUID();
        UUID derivedId = UUID.randomUUID();
        PostRunReviewRecord failed = record(reviewId, PostRunReviewStatus.FAILED_RETRYABLE);
        failed.setOutcome(PostRunReviewOutcome.FAILED.name());
        failed.setFailureType(PostRunReviewFailureTypes.REVIEWER_TIMEOUT);
        failed.setFailureMessage("timeout");
        failed.setRetryCount(1);
        failed.setGeneration(7L);
        failed.setNextRetryAt(Instant.parse("2026-07-04T00:50:00Z"));
        PostRunReviewRecord derived = record(derivedId, PostRunReviewStatus.QUEUED);
        derived.setTrajectoryId(failed.getTrajectoryId());
        derived.setRetryCount(2);
        derived.setGeneration(8L);
        derived.setPhase(PostRunReviewPhase.PREPARING.name());
        derived.setAttemptCount(0);
        when(repository.findById(reviewId)).thenReturn(Mono.just(failed));
        when(repository.findById(derivedId)).thenReturn(Mono.just(derived));
        when(workRepository.deriveManualRetry(eq(reviewId), any(UUID.class), anyString(), eq(3)))
                .thenReturn(Mono.just(derivedId));

        StepVerifier.create(service.retry(reviewId))
                .assertNext(created -> {
                    assertThat(created).isSameAs(derived);
                    assertThat(created.getStatus()).isEqualTo(PostRunReviewStatus.QUEUED.name());
                    assertThat(created.getRetryCount()).isEqualTo(2);
                    assertThat(created.getGeneration()).isEqualTo(8L);
                })
                .verifyComplete();

        assertThat(failed.getStatus()).isEqualTo(PostRunReviewStatus.FAILED_RETRYABLE.name());
        assertThat(failed.getOutcome()).isEqualTo(PostRunReviewOutcome.FAILED.name());
        assertThat(failed.getFailureType()).isEqualTo(PostRunReviewFailureTypes.REVIEWER_TIMEOUT);
        assertThat(failed.getFailureMessage()).isEqualTo("timeout");
        assertThat(failed.getRetryCount()).isEqualTo(1);
        assertThat(failed.getGeneration()).isEqualTo(7L);
        assertThat(failed.getNextRetryAt()).isEqualTo(Instant.parse("2026-07-04T00:50:00Z"));
        verify(repository, never()).save(failed);
    }

    @Test
    void approvedReplayCreatesCleanGenerationAndKeepsCompletedSourceUntouched() {
        UUID reviewId = UUID.randomUUID();
        UUID derivedId = UUID.randomUUID();
        PostRunReviewRecord completed = record(reviewId, PostRunReviewStatus.COMPLETED);
        completed.setGeneration(7L);
        completed.setReviewerOutputJson("{\"outcome\":\"NO_OP\"}");
        completed.setReviewerOutputHash("a".repeat(64));
        PostRunReviewRecord derived = record(derivedId, PostRunReviewStatus.QUEUED);
        derived.setTrajectoryId(completed.getTrajectoryId());
        derived.setGeneration(8L);
        derived.setPhase(PostRunReviewPhase.PREPARING.name());
        derived.setAvailableAt(Instant.parse("2026-07-04T00:43:00Z"));
        when(repository.findById(reviewId)).thenReturn(Mono.just(completed));
        when(repository.findById(derivedId)).thenReturn(Mono.just(derived));
        when(workRepository.deriveApprovedReplay(
                eq(reviewId), any(UUID.class), anyString(), eq("qa-admin"), eq("re-evaluate"), eq("ADMIN"), eq(3)
        )).thenReturn(Mono.just(derivedId));

        StepVerifier.create(service.replay(new PostRunReviewReplayCommand(
                        reviewId, true, true, false, "ADMIN", "qa-admin", "re-evaluate"
                )))
                .assertNext(created -> {
                    assertThat(created).isSameAs(derived);
                    assertThat(created.getStatus()).isEqualTo(PostRunReviewStatus.QUEUED.name());
                    assertThat(created.getGeneration()).isEqualTo(8L);
                    assertThat(created.getReviewerOutputJson()).isNull();
                    assertThat(created.getReviewerOutputHash()).isNull();
                    assertThat(created.getPhase()).isEqualTo(PostRunReviewPhase.PREPARING.name());
                    assertThat(created.getAvailableAt()).isEqualTo(Instant.parse("2026-07-04T00:43:00Z"));
                })
                .verifyComplete();

        assertThat(completed.getStatus()).isEqualTo(PostRunReviewStatus.COMPLETED.name());
        assertThat(completed.getGeneration()).isEqualTo(7L);
        assertThat(completed.getReviewerOutputJson()).isEqualTo("{\"outcome\":\"NO_OP\"}");
        assertThat(completed.getReviewerOutputHash()).isEqualTo("a".repeat(64));
        verify(repository, never()).save(completed);
    }

    @Test
    void repeatedRetryReturnsExistingDerivedReviewWithoutCreatingAnother() {
        UUID reviewId = UUID.randomUUID();
        UUID derivedId = UUID.randomUUID();
        PostRunReviewRecord derived = record(derivedId, PostRunReviewStatus.QUEUED);
        when(workRepository.findDerivedReviewId(eq(reviewId), eq("MANUAL_RETRY"), anyString()))
                .thenReturn(Mono.just(derivedId));
        when(repository.findById(derivedId)).thenReturn(Mono.just(derived));

        StepVerifier.create(Flux.concat(service.retry(reviewId), service.retry(reviewId)))
                .expectNext(derived, derived)
                .verifyComplete();

        verify(workRepository, times(2))
                .findDerivedReviewId(eq(reviewId), eq("MANUAL_RETRY"), anyString());
        verify(workRepository, never()).deriveManualRetry(any(), any(), anyString(), anyInt());
        verify(repository, never()).findById(reviewId);
    }

    @Test
    void replayOfCancelledReviewLeavesCancellationHistoryUntouched() {
        UUID reviewId = UUID.randomUUID();
        UUID derivedId = UUID.randomUUID();
        Instant cancelledAt = Instant.parse("2026-07-04T00:42:00Z");
        PostRunReviewRecord cancelled = record(reviewId, PostRunReviewStatus.CANCELLED);
        cancelled.setGeneration(11L);
        cancelled.setCancelRequestedAt(cancelledAt);
        cancelled.setCancelRequestedBy("qa-admin");
        cancelled.setCancelReasonCode("USER_REQUESTED");
        PostRunReviewRecord derived = record(derivedId, PostRunReviewStatus.QUEUED);
        derived.setTrajectoryId(cancelled.getTrajectoryId());
        derived.setGeneration(12L);
        derived.setPhase(PostRunReviewPhase.PREPARING.name());
        when(repository.findById(reviewId)).thenReturn(Mono.just(cancelled));
        when(repository.findById(derivedId)).thenReturn(Mono.just(derived));
        when(workRepository.deriveApprovedReplay(
                eq(reviewId), any(UUID.class), anyString(), eq("qa-admin"), eq("investigate"), eq("ADMIN"), eq(3)
        )).thenReturn(Mono.just(derivedId));

        StepVerifier.create(service.replay(new PostRunReviewReplayCommand(
                        reviewId, true, true, false, "ADMIN", "qa-admin", "investigate"
                )))
                .expectNext(derived)
                .verifyComplete();

        assertThat(cancelled.getStatus()).isEqualTo(PostRunReviewStatus.CANCELLED.name());
        assertThat(cancelled.getGeneration()).isEqualTo(11L);
        assertThat(cancelled.getCancelRequestedAt()).isEqualTo(cancelledAt);
        assertThat(cancelled.getCancelRequestedBy()).isEqualTo("qa-admin");
        assertThat(cancelled.getCancelReasonCode()).isEqualTo("USER_REQUESTED");
        assertThat(derived.getCancelRequestedAt()).isNull();
        assertThat(derived.getCancelRequestedBy()).isNull();
        assertThat(derived.getCancelReasonCode()).isNull();
        verify(repository, never()).save(cancelled);
    }

    @Test
    void repeatedReplayReturnsExistingDerivedReviewWithoutCreatingAnother() {
        UUID reviewId = UUID.randomUUID();
        UUID derivedId = UUID.randomUUID();
        PostRunReviewRecord completed = record(reviewId, PostRunReviewStatus.COMPLETED);
        PostRunReviewRecord derived = record(derivedId, PostRunReviewStatus.QUEUED);
        PostRunReviewReplayCommand command = new PostRunReviewReplayCommand(
                reviewId, true, true, false, "ADMIN", "qa-admin", "re-evaluate"
        );
        when(repository.findById(reviewId)).thenReturn(Mono.just(completed));
        when(repository.findById(derivedId)).thenReturn(Mono.just(derived));
        when(workRepository.findDerivedReviewId(eq(reviewId), eq("MANUAL_REPLAY"), anyString()))
                .thenReturn(Mono.just(derivedId));

        StepVerifier.create(Flux.concat(service.replay(command), service.replay(command)))
                .expectNext(derived, derived)
                .verifyComplete();

        verify(workRepository, times(2))
                .findDerivedReviewId(eq(reviewId), eq("MANUAL_REPLAY"), anyString());
        verify(workRepository, never()).deriveApprovedReplay(
                any(), any(), anyString(), anyString(), anyString(), anyString(), anyInt());
    }

    @Test
    void retryAtLimitFinalizesSourceWithoutCreatingDerivedGeneration() {
        UUID reviewId = UUID.randomUUID();
        PostRunReviewRecord retryable = record(reviewId, PostRunReviewStatus.FAILED_RETRYABLE);
        retryable.setRetryCount(2);
        PostRunReviewRecord finalized = record(reviewId, PostRunReviewStatus.FAILED_FINAL);
        finalized.setRetryCount(2);
        finalized.setFailureType(PostRunReviewFailureTypes.RETRY_LIMIT_EXCEEDED);
        when(repository.findById(reviewId)).thenReturn(Mono.just(retryable), Mono.just(finalized));
        when(workRepository.finalizeRetryLimit(reviewId)).thenReturn(Mono.just(reviewId));

        StepVerifier.create(service.retry(reviewId))
                .expectNext(finalized)
                .verifyComplete();

        verify(workRepository).finalizeRetryLimit(reviewId);
        verify(workRepository, never()).deriveManualRetry(any(), any(), anyString(), anyInt());
    }

    @Test
    void retryRejectsFinalReview() {
        UUID reviewId = UUID.randomUUID();
        when(repository.findById(reviewId)).thenReturn(Mono.just(record(reviewId, PostRunReviewStatus.FAILED_FINAL)));

        StepVerifier.create(service.retry(reviewId))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("FAILED_RETRYABLE"))
                .verify();
    }

    @Test
    void retryValidatesIdAndTreatsAlreadyFinalizedLimitAsIdempotent() {
        StepVerifier.create(service.retry(null))
                .expectError(IllegalArgumentException.class)
                .verify();

        UUID reviewId = UUID.randomUUID();
        PostRunReviewRecord finalized = record(reviewId, PostRunReviewStatus.FAILED_FINAL);
        finalized.setFailureType(PostRunReviewFailureTypes.RETRY_LIMIT_EXCEEDED);
        when(repository.findById(reviewId)).thenReturn(Mono.just(finalized));

        StepVerifier.create(service.retry(reviewId))
                .expectNext(finalized)
                .verifyComplete();
        verify(workRepository, never()).deriveManualRetry(any(), any(), anyString(), anyInt());
    }

    @Test
    void retryFailsClosedWhenDurableDerivationChangesOrDisappears() {
        UUID changedId = UUID.randomUUID();
        PostRunReviewRecord changed = record(changedId, PostRunReviewStatus.FAILED_RETRYABLE);
        when(repository.findById(changedId)).thenReturn(Mono.just(changed));
        when(workRepository.deriveManualRetry(eq(changedId), any(), anyString(), eq(3)))
                .thenReturn(Mono.empty());
        when(workRepository.findDerivedReviewId(eq(changedId), eq("MANUAL_RETRY"), anyString()))
                .thenReturn(Mono.empty());
        StepVerifier.create(service.retry(changedId))
                .expectErrorSatisfies(error -> assertThat(error).hasMessageContaining("changed"))
                .verify();

        UUID missingId = UUID.randomUUID();
        UUID derivedId = UUID.randomUUID();
        PostRunReviewRecord source = record(missingId, PostRunReviewStatus.FAILED_RETRYABLE);
        when(repository.findById(missingId)).thenReturn(Mono.just(source));
        when(workRepository.deriveManualRetry(eq(missingId), any(), anyString(), eq(3)))
                .thenReturn(Mono.just(derivedId));
        when(repository.findById(derivedId)).thenReturn(Mono.empty());
        StepVerifier.create(service.retry(missingId))
                .expectErrorSatisfies(error -> assertThat(error).hasMessageContaining("disappeared"))
                .verify();
    }

    @Test
    void replayValidatesApprovalSupportsDryRunAndRejectsNonTerminalSource() {
        StepVerifier.create(service.replay(null))
                .expectError(IllegalArgumentException.class)
                .verify();
        StepVerifier.create(service.replay(new PostRunReviewReplayCommand(
                        null, true, true, false, "ADMIN", "admin", "reason")))
                .expectError(IllegalArgumentException.class)
                .verify();
        StepVerifier.create(service.replay(new PostRunReviewReplayCommand(
                        UUID.randomUUID(), false, true, false, "ADMIN", "admin", "reason")))
                .expectErrorSatisfies(error -> assertThat(error).hasMessageContaining("approval"))
                .verify();

        UUID dryRunId = UUID.randomUUID();
        PostRunReviewRecord running = record(dryRunId, PostRunReviewStatus.RUNNING);
        when(repository.findById(dryRunId)).thenReturn(Mono.just(running));
        StepVerifier.create(service.replay(new PostRunReviewReplayCommand(
                        dryRunId, true, true, true, " post_run_review_replay ", " admin ", " inspect ")))
                .expectNext(running)
                .verifyComplete();

        UUID nonTerminalId = UUID.randomUUID();
        when(repository.findById(nonTerminalId))
                .thenReturn(Mono.just(record(nonTerminalId, PostRunReviewStatus.QUEUED)));
        StepVerifier.create(service.replay(new PostRunReviewReplayCommand(
                        nonTerminalId, true, true, false, "ADMIN", "admin", "inspect")))
                .expectErrorSatisfies(error -> assertThat(error).hasMessageContaining("terminal"))
                .verify();
    }

    @Test
    void cancelRequestsDurableCancellationAndReturnsFreshState() {
        UUID reviewId = UUID.randomUUID();
        PostRunReviewRecord running = record(reviewId, PostRunReviewStatus.RUNNING);
        PostRunReviewRecord cancelled = record(reviewId, PostRunReviewStatus.CANCELLED);
        when(repository.findById(reviewId)).thenReturn(Mono.just(running), Mono.just(cancelled));
        when(workRepository.requestCancellation(reviewId, "qa-admin", "USER_REQUESTED"))
                .thenReturn(Mono.just(true));

        StepVerifier.create(service.cancel(reviewId, " qa-admin ", " USER_REQUESTED "))
                .expectNext(cancelled)
                .verifyComplete();

        verify(workRepository).requestCancellation(reviewId, "qa-admin", "USER_REQUESTED");
    }

    @Test
    void repeatedMatchingCancellationIsIdempotentWithoutRewritingActor() {
        UUID reviewId = UUID.randomUUID();
        PostRunReviewRecord cancelled = record(reviewId, PostRunReviewStatus.CANCELLED);
        cancelled.setCancelRequestedAt(Instant.parse("2026-07-04T00:42:00Z"));
        cancelled.setCancelRequestedBy("qa-admin");
        cancelled.setCancelReasonCode("USER_REQUESTED");
        when(repository.findById(reviewId)).thenReturn(Mono.just(cancelled));

        StepVerifier.create(service.cancel(reviewId, "qa-admin", "USER_REQUESTED"))
                .expectNext(cancelled)
                .verifyComplete();

        verify(workRepository, never()).requestCancellation(any(), any(), any());
    }

    @Test
    void concurrentMatchingCancellationReturnsPersistedWinner() {
        UUID reviewId = UUID.randomUUID();
        PostRunReviewRecord running = record(reviewId, PostRunReviewStatus.RUNNING);
        PostRunReviewRecord persisted = record(reviewId, PostRunReviewStatus.RUNNING);
        persisted.setCancelRequestedAt(Instant.parse("2026-07-04T00:42:00Z"));
        persisted.setCancelRequestedBy("qa-admin");
        persisted.setCancelReasonCode("USER_REQUESTED");
        when(repository.findById(reviewId)).thenReturn(Mono.just(running), Mono.just(persisted));
        when(workRepository.requestCancellation(reviewId, "qa-admin", "USER_REQUESTED"))
                .thenReturn(Mono.just(false));

        StepVerifier.create(service.cancel(reviewId, "qa-admin", "USER_REQUESTED"))
                .expectNext(persisted)
                .verifyComplete();
    }

    @Test
    void terminalReviewWithoutCancellationDoesNotReportFalseSuccess() {
        UUID reviewId = UUID.randomUUID();
        when(repository.findById(reviewId))
                .thenReturn(Mono.just(record(reviewId, PostRunReviewStatus.COMPLETED)));

        StepVerifier.create(service.cancel(reviewId, "qa-admin", "USER_REQUESTED"))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("not cancellable"))
                .verify();

        verify(workRepository, never()).requestCancellation(any(), any(), any());
    }

    @Test
    void cancelRejectsReasonLongerThanDatabaseContract() {
        StepVerifier.create(service.cancel(UUID.randomUUID(), "qa-admin", "x".repeat(81)))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("80"))
                .verify();

        verify(workRepository, never()).requestCancellation(any(), any(), any());
    }

    @Test
    void cancelValidatesDurableRepositoryActorAndReviewId() {
        PostRunReviewService withoutWork = new PostRunReviewService(repository, entityTemplate, properties, clock);
        StepVerifier.create(withoutWork.cancel(UUID.randomUUID(), "admin", "reason"))
                .expectErrorSatisfies(error -> assertThat(error).hasMessageContaining("Durable"))
                .verify();

        for (String actor : new String[]{null, " ", "x".repeat(161)}) {
            StepVerifier.create(service.cancel(UUID.randomUUID(), actor, "reason"))
                    .expectError(IllegalArgumentException.class)
                    .verify();
        }
        StepVerifier.create(service.cancel(null, "admin", null))
                .expectError(IllegalArgumentException.class)
                .verify();
    }

    @Test
    void cancelSupportsEveryCancellableStateAndDetectsConcurrentConflict() {
        UUID queuedId = UUID.randomUUID();
        PostRunReviewRecord queued = record(queuedId, PostRunReviewStatus.QUEUED);
        PostRunReviewRecord queuedCancelled = record(queuedId, PostRunReviewStatus.CANCELLED);
        when(repository.findById(queuedId)).thenReturn(Mono.just(queued), Mono.just(queuedCancelled));
        when(workRepository.requestCancellation(queuedId, "admin", "USER_REQUESTED"))
                .thenReturn(Mono.just(true));
        StepVerifier.create(service.cancel(queuedId, "admin", null))
                .expectNext(queuedCancelled)
                .verifyComplete();

        UUID retryableId = UUID.randomUUID();
        PostRunReviewRecord retryable = record(retryableId, PostRunReviewStatus.FAILED_RETRYABLE);
        PostRunReviewRecord retryableCancelled = record(retryableId, PostRunReviewStatus.CANCELLED);
        when(repository.findById(retryableId))
                .thenReturn(Mono.just(retryable), Mono.just(retryableCancelled));
        when(workRepository.requestCancellation(retryableId, "admin", "USER_REQUESTED"))
                .thenReturn(Mono.just(true));
        StepVerifier.create(service.cancel(retryableId, "admin", "USER_REQUESTED"))
                .expectNext(retryableCancelled)
                .verifyComplete();

        UUID conflictId = UUID.randomUUID();
        PostRunReviewRecord running = record(conflictId, PostRunReviewStatus.RUNNING);
        PostRunReviewRecord conflicting = record(conflictId, PostRunReviewStatus.RUNNING);
        conflicting.setCancelRequestedAt(clock.instant());
        conflicting.setCancelRequestedBy("someone-else");
        conflicting.setCancelReasonCode("OTHER");
        when(repository.findById(conflictId)).thenReturn(Mono.just(running), Mono.just(conflicting));
        when(workRepository.requestCancellation(conflictId, "admin", "USER_REQUESTED"))
                .thenReturn(Mono.empty());
        StepVerifier.create(service.cancel(conflictId, "admin", "USER_REQUESTED"))
                .expectErrorSatisfies(error -> assertThat(error).hasMessageContaining("not cancellable"))
                .verify();
    }

    @Test
    void repeatedDifferentCancellationConflictsWithoutDurableWrite() {
        UUID reviewId = UUID.randomUUID();
        PostRunReviewRecord cancelled = record(reviewId, PostRunReviewStatus.CANCELLED);
        cancelled.setCancelRequestedAt(clock.instant());
        cancelled.setCancelRequestedBy("first-admin");
        cancelled.setCancelReasonCode("FIRST_REASON");
        when(repository.findById(reviewId)).thenReturn(Mono.just(cancelled));

        StepVerifier.create(service.cancel(reviewId, "second-admin", "SECOND_REASON"))
                .expectError(IllegalStateException.class)
                .verify();
        verify(workRepository, never()).requestCancellation(any(), any(), any());
    }

    @Test
    void listAppliesStatusOutcomeSourceAndRuntimeModeFilters() {
        PostRunReviewRecord matching = record(UUID.randomUUID(), PostRunReviewStatus.COMPLETED);
        matching.setOutcome(PostRunReviewOutcome.CANDIDATES_CREATED.name());
        matching.setSource("agent_task_board");
        matching.setRuntimeModeId("TMS_WORKER");

        PostRunReviewRecord skipped = record(UUID.randomUUID(), PostRunReviewStatus.SKIPPED);
        skipped.setOutcome(PostRunReviewOutcome.SKIPPED_BY_POLICY.name());
        skipped.setSource("scheduled_agent");
        skipped.setRuntimeModeId("POST_RUN_REVIEWER");

        when(repository.findAllByOrderByCreatedAtDesc()).thenReturn(Flux.just(skipped, matching));

        StepVerifier.create(service.list(new PostRunReviewQuery(
                        "completed",
                        "candidates_created",
                        "AGENT_TASK_BOARD",
                        "tms_worker",
                        10
                )))
                .expectNext(matching)
                .verifyComplete();
    }

    @Test
    void listWithNullQueryAcceptsRecordsWhileEveryFilterCanReject() {
        PostRunReviewRecord matching = record(UUID.randomUUID(), PostRunReviewStatus.COMPLETED);
        matching.setOutcome(PostRunReviewOutcome.NO_OP.name());
        matching.setSource("runtime");
        matching.setRuntimeModeId("TMS_WORKER");
        when(repository.findAllByOrderByCreatedAtDesc()).thenReturn(Flux.just(matching));
        StepVerifier.create(service.list(null)).expectNext(matching).verifyComplete();

        PostRunReviewRecord badStatus = record(UUID.randomUUID(), PostRunReviewStatus.SKIPPED);
        PostRunReviewRecord badOutcome = record(UUID.randomUUID(), PostRunReviewStatus.COMPLETED);
        badOutcome.setOutcome(PostRunReviewOutcome.FAILED.name());
        PostRunReviewRecord badSource = record(UUID.randomUUID(), PostRunReviewStatus.COMPLETED);
        badSource.setOutcome(PostRunReviewOutcome.NO_OP.name());
        badSource.setSource("other");
        PostRunReviewRecord badMode = record(UUID.randomUUID(), PostRunReviewStatus.COMPLETED);
        badMode.setOutcome(PostRunReviewOutcome.NO_OP.name());
        badMode.setSource("runtime");
        badMode.setRuntimeModeId(null);
        when(repository.findAllByOrderByCreatedAtDesc())
                .thenReturn(Flux.just(badStatus, badOutcome, badSource, badMode, matching));
        StepVerifier.create(service.list(new PostRunReviewQuery(
                        "COMPLETED", "NO_OP", "runtime", "TMS_WORKER", 100)))
                .expectNext(matching)
                .verifyComplete();
    }

    @Test
    void getValidatesIdAndMissingRecord() {
        StepVerifier.create(service.get(null))
                .expectError(IllegalArgumentException.class)
                .verify();
        UUID missing = UUID.randomUUID();
        when(repository.findById(missing)).thenReturn(Mono.empty());
        StepVerifier.create(service.get(missing))
                .expectErrorSatisfies(error -> assertThat(error).hasMessageContaining(missing.toString()))
                .verify();
    }

    @Test
    void constructorsAcceptFrameworkDefaults() {
        assertThat(new PostRunReviewService(
                repository, entityTemplate, null, (PostRunReviewAuditService) null, null)).isNotNull();
        assertThat(new PostRunReviewService(
                repository, entityTemplate, null, null, null, workRepository)).isNotNull();
        assertThat(new PostRunReviewService(
                repository, entityTemplate, null, null, null, workRepository, null)).isNotNull();
    }

    private PostRunReviewRequest request(UUID trajectoryId, String fingerprint, boolean force) {
        return new PostRunReviewRequest(
                trajectoryId,
                UUID.randomUUID(),
                "tenant-a",
                UUID.randomUUID().toString(),
                "workspace-a",
                UUID.randomUUID().toString(),
                "TMS_WORKER",
                fingerprint,
                "agent_runtime",
                force
        );
    }

    private PostRunReviewRecord record(UUID reviewId, PostRunReviewStatus status) {
        PostRunReviewRecord record = new PostRunReviewRecord();
        record.setId(reviewId);
        record.setTrajectoryId(UUID.randomUUID());
        record.setRuntimeModeFingerprint("");
        record.setReviewerVersion("v-test");
        record.setStatus(status.name());
        record.setRetryCount(0);
        record.setGeneration(0L);
        record.setOptimisticVersion(0L);
        record.setCandidateRefsJson("[]");
        record.setCreatedAt(Instant.parse("2026-07-04T00:40:00Z"));
        record.setUpdatedAt(Instant.parse("2026-07-04T00:40:00Z"));
        return record;
    }
}
