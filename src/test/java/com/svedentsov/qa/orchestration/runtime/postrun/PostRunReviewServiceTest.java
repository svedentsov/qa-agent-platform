package com.svedentsov.qa.orchestration.runtime.postrun;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PostRunReviewServiceTest {

    @Mock
    private PostRunReviewRepository repository;
    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private R2dbcEntityTemplate entityTemplate;

    private final Clock clock = Clock.fixed(Instant.parse("2026-07-04T00:43:00Z"), ZoneOffset.UTC);
    private PostRunReviewProperties properties;
    private PostRunReviewService service;

    @BeforeEach
    void setUp() {
        properties = new PostRunReviewProperties();
        properties.setReviewerVersion("v-test");
        properties.setRetryLimit(2);
        properties.setRetryDelay(Duration.ofMinutes(10));
        service = new PostRunReviewService(repository, entityTemplate, properties, clock);
        lenient().when(entityTemplate.insert(PostRunReviewRecord.class).using(any(PostRunReviewRecord.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        lenient().when(repository.save(any(PostRunReviewRecord.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        clearInvocations(entityTemplate);
    }

    @Test
    void queuesNewReviewWithNormalizedIdempotencyKey() {
        UUID trajectoryId = UUID.randomUUID();
        when(repository.findByTrajectoryIdAndReviewerVersionAndRuntimeModeFingerprint(trajectoryId, "v-test", "mode_123"))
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
                    assertThat(record.getCreatedAt()).isEqualTo(Instant.parse("2026-07-04T00:43:00Z"));
                })
                .verifyComplete();
    }

    @Test
    void returnsExistingReviewWhenQueuedAgainWithoutForce() {
        UUID trajectoryId = UUID.randomUUID();
        PostRunReviewRecord existing = record(UUID.randomUUID(), PostRunReviewStatus.COMPLETED);
        when(repository.findByTrajectoryIdAndReviewerVersionAndRuntimeModeFingerprint(trajectoryId, "v-test", ""))
                .thenReturn(Mono.just(existing));

        StepVerifier.create(service.queue(request(trajectoryId, null, false)))
                .expectNext(existing)
                .verifyComplete();

        verify(entityTemplate, never()).insert(PostRunReviewRecord.class);
    }

    @Test
    void forceQueueCreatesAnotherReview() {
        UUID trajectoryId = UUID.randomUUID();

        StepVerifier.create(service.queue(request(trajectoryId, null, true)))
                .assertNext(record -> {
                    assertThat(record.getTrajectoryId()).isEqualTo(trajectoryId);
                    assertThat(record.getRuntimeModeFingerprint()).isEqualTo("");
                })
                .verifyComplete();

        verify(repository, never()).findByTrajectoryIdAndReviewerVersionAndRuntimeModeFingerprint(any(), any(), any());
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
    void retryRequeuesRetryableReviewAndIncrementsCounter() {
        UUID reviewId = UUID.randomUUID();
        PostRunReviewRecord failed = record(reviewId, PostRunReviewStatus.FAILED_RETRYABLE);
        failed.setOutcome(PostRunReviewOutcome.FAILED.name());
        failed.setFailureType(PostRunReviewFailureTypes.REVIEWER_TIMEOUT);
        failed.setFailureMessage("timeout");
        failed.setRetryCount(1);
        failed.setNextRetryAt(Instant.parse("2026-07-04T00:50:00Z"));
        when(repository.findById(reviewId)).thenReturn(Mono.just(failed));

        StepVerifier.create(service.retry(reviewId))
                .assertNext(record -> {
                    assertThat(record.getStatus()).isEqualTo(PostRunReviewStatus.QUEUED.name());
                    assertThat(record.getOutcome()).isNull();
                    assertThat(record.getFailureType()).isNull();
                    assertThat(record.getRetryCount()).isEqualTo(2);
                    assertThat(record.getNextRetryAt()).isNull();
                })
                .verifyComplete();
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
        record.setCandidateRefsJson("[]");
        record.setCreatedAt(Instant.parse("2026-07-04T00:40:00Z"));
        record.setUpdatedAt(Instant.parse("2026-07-04T00:40:00Z"));
        return record;
    }
}
