package com.svedentsov.qa.orchestration.runtime.postrun;

import io.r2dbc.spi.Row;
import io.r2dbc.spi.RowMetadata;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.FetchSpec;
import org.springframework.r2dbc.core.RowsFetchSpec;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PostRunReviewWorkRepositoryUnitTest {

    @Test
    void claimsAndMutatesOnlyTheCurrentFencedReviewWithSafeDefaults() {
        Fixture fixture = new Fixture();
        PostRunReviewClaim claim = fixture.claim();

        StepVerifier.create(fixture.repository.claimNext(" ", Duration.ZERO))
                .assertNext(found -> {
                    assertThat(found.reviewId()).isEqualTo(fixture.reviewId);
                    assertThat(found.generation()).isEqualTo(4L);
                    assertThat(found.workerId()).isEqualTo("worker-a");
                })
                .verifyComplete();
        assertThat(fixture.lastBinding("leaseMillis")).isEqualTo(Duration.ofMinutes(2).toMillis());
        assertThat(fixture.lastBinding("workerId")).isEqualTo("post-run-worker");

        StepVerifier.create(fixture.repository.claim(null, "worker", Duration.ofSeconds(1))).verifyComplete();
        StepVerifier.create(fixture.repository.claim(fixture.reviewId, " worker-b ", Duration.ofSeconds(2)))
                .assertNext(found -> assertThat(found.claimToken()).isEqualTo(fixture.claimToken))
                .verifyComplete();

        StepVerifier.create(fixture.repository.heartbeat(claim, null)).expectNext(true).verifyComplete();
        StepVerifier.create(fixture.repository.saveEvidence(claim, null, null)).expectNext(true).verifyComplete();
        StepVerifier.create(fixture.repository.saveReviewerOutput(claim, null, null)).expectNext(true).verifyComplete();
        StepVerifier.create(fixture.repository.saveEvidenceGate(claim, null)).expectNext(true).verifyComplete();
        StepVerifier.create(fixture.repository.markPhase(claim, null)).expectNext(true).verifyComplete();
        StepVerifier.create(fixture.repository.complete(claim, null, null, " ")).expectNext(true).verifyComplete();
        StepVerifier.create(fixture.repository.skip(claim, null, null)).expectNext(true).verifyComplete();
        StepVerifier.create(fixture.repository.fail(claim, null, null, true, Duration.ofMillis(-1), " "))
                .expectNext(true)
                .verifyComplete();
        StepVerifier.create(fixture.repository.acknowledgeCancellation(claim)).expectNext(true).verifyComplete();

        assertThat(fixture.bindingFor("evidence_gate_verdict", "verdict")).isEqualTo("NOT_EVALUATED");
        assertThat(fixture.bindingFor("candidate_refs_json", "candidateRefsJson")).isEqualTo("[]");
        assertThat((Long) fixture.bindingFor("retryDelayMillis", "retryDelayMillis")).isZero();

        Fixture stale = new Fixture();
        stale.rowsUpdated = 0L;
        StepVerifier.create(stale.repository.heartbeat(stale.claim(), Duration.ofSeconds(5)))
                .expectNext(false)
                .verifyComplete();
        assertThatThrownBy(() -> stale.repository.heartbeat(null, Duration.ofSeconds(5)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("claim");
    }

    @Test
    void recoversQueriesCancelsAndDerivesReviewsWithBoundedInputs() {
        Fixture fixture = new Fixture();

        StepVerifier.create(fixture.repository.recoverExpiredLeases()).expectNext(1L).verifyComplete();
        StepVerifier.create(fixture.repository.recoverExpiredLeases(0)).expectNext(1L).verifyComplete();
        assertThat(fixture.bindingFor("LIMIT :limit", "limit")).isEqualTo(1);

        StepVerifier.create(fixture.repository.findUnreviewedTrajectoryIds(null, 0))
                .expectNext(fixture.reviewId)
                .verifyComplete();
        assertThat(fixture.lastBinding("lookbackMillis")).isEqualTo(Duration.ofDays(30).toMillis());

        StepVerifier.create(fixture.repository.requestCancellation(null, "actor", "reason"))
                .expectNext(false)
                .verifyComplete();
        StepVerifier.create(fixture.repository.requestCancellation(fixture.reviewId, " actor ", "x".repeat(90)))
                .expectNext(true)
                .verifyComplete();
        assertThat(fixture.bindingFor("cancel_requested_at", "requestedBy")).isEqualTo("actor");
        assertThat(((String) fixture.bindingFor("cancel_requested_at", "reasonCode")).length()).isEqualTo(80);
        assertThatThrownBy(() -> fixture.repository.requestCancellation(fixture.reviewId, " ", "reason"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("actor");

        StepVerifier.create(fixture.repository.nextGeneration()).expectNext(4L).verifyComplete();
        StepVerifier.create(fixture.repository.findDerivedReviewId(null, "MANUAL_RETRY", "key"))
                .verifyComplete();
        StepVerifier.create(fixture.repository.findDerivedReviewId(fixture.reviewId, "MANUAL_RETRY", "key"))
                .expectNext(fixture.reviewId)
                .verifyComplete();
        StepVerifier.create(fixture.repository.deriveManualRetry(
                        fixture.reviewId, UUID.randomUUID(), "manual-key", 0))
                .expectNext(fixture.reviewId)
                .verifyComplete();
        assertThat(fixture.bindingFor("MANUAL_RETRY", "maxAttempts")).isEqualTo(1);
        StepVerifier.create(fixture.repository.deriveApprovedReplay(
                        fixture.reviewId, UUID.randomUUID(), "replay-key", "replayer", "reason", "scope", 101))
                .expectNext(fixture.reviewId)
                .verifyComplete();
        assertThat(fixture.bindingFor("MANUAL_REPLAY", "maxAttempts")).isEqualTo(100);
        StepVerifier.create(fixture.repository.finalizeRetryLimit(fixture.reviewId))
                .expectNext(fixture.reviewId)
                .verifyComplete();
    }

    @Test
    void normalizesEveryLeaseWorkerQueryAndRowBoundary() {
        Fixture fixture = new Fixture();
        String longWorker = "w".repeat(200);
        StepVerifier.create(fixture.repository.claimNext(longWorker, Duration.ofSeconds(Long.MAX_VALUE)))
                .expectNextCount(1)
                .verifyComplete();
        assertThat(((String) fixture.lastBinding("workerId"))).hasSize(160);
        assertThat(fixture.lastBinding("leaseMillis")).isEqualTo(Long.MAX_VALUE / 1_000_000L);

        StepVerifier.create(fixture.repository.recoverExpiredLeases(2_000))
                .expectNext(1L)
                .verifyComplete();
        assertThat(fixture.lastBinding("limit")).isEqualTo(1_000);

        StepVerifier.create(fixture.repository.findUnreviewedTrajectoryIds(Duration.ofDays(1), 2_000))
                .expectNext(fixture.reviewId)
                .verifyComplete();
        assertThat(fixture.lastBinding("lookbackMillis")).isEqualTo(Duration.ofDays(1).toMillis());
        assertThat(fixture.lastBinding("limit")).isEqualTo(1_000);
        StepVerifier.create(fixture.repository.findUnreviewedTrajectoryIds(Duration.ofSeconds(-1), 1))
                .expectNext(fixture.reviewId)
                .verifyComplete();

        StepVerifier.create(fixture.repository.requestCancellation(fixture.reviewId, "actor", null))
                .expectNext(true)
                .verifyComplete();
        assertThat(fixture.lastBinding("reasonCode")).isEqualTo("REMOTE_CANCELLED");
        assertThatThrownBy(() -> fixture.repository.requestCancellation(
                fixture.reviewId,
                "a".repeat(161),
                "reason"
        )).isInstanceOf(IllegalArgumentException.class);

        StepVerifier.create(fixture.repository.findDerivedReviewId(fixture.reviewId, null, "key"))
                .verifyComplete();
        StepVerifier.create(fixture.repository.findDerivedReviewId(
                fixture.reviewId,
                "MANUAL_RETRY",
                null
        )).verifyComplete();

        Fixture defaults = new Fixture();
        defaults.rowValues.put("generation", null);
        defaults.rowValues.put("lease_expires_at", null);
        defaults.rowValues.put("attempt_count", null);
        StepVerifier.create(defaults.repository.claimNext("worker", Duration.ofSeconds(1)))
                .assertNext(claim -> {
                    assertThat(claim.generation()).isZero();
                    assertThat(claim.leaseExpiresAt()).isEqualTo(Instant.EPOCH);
                    assertThat(claim.attemptCount()).isEqualTo(1);
                })
                .verifyComplete();

        StepVerifier.create(fixture.repository.complete(
                        fixture.claim(),
                        PostRunReviewOutcome.CANDIDATES_CREATED,
                        "summary",
                        " [\"candidate\"] "
                ))
                .expectNext(true)
                .verifyComplete();
        assertThat(fixture.lastBinding("candidateRefsJson")).isEqualTo("[\"candidate\"]");
    }

    private static final class Fixture {

        private final Instant now = Instant.parse("2026-07-12T10:00:00Z");
        private final UUID reviewId = UUID.fromString("00000000-0000-0000-0000-000000000951");
        private final UUID claimToken = UUID.fromString("00000000-0000-0000-0000-000000000952");
        private final DatabaseClient databaseClient = mock(DatabaseClient.class);
        private final List<QueryState> queries = new ArrayList<>();
        private final Map<String, Object> rowValues = new HashMap<>();
        private long rowsUpdated = 1L;
        private final PostRunReviewWorkRepository repository;

        private Fixture() {
            rowValues.put("id", reviewId);
            rowValues.put("generation", 4L);
            rowValues.put("claim_token", claimToken);
            rowValues.put("claimed_by", "worker-a");
            rowValues.put("lease_expires_at", OffsetDateTime.ofInstant(now.plusSeconds(60), ZoneOffset.UTC));
            rowValues.put("attempt_count", 1);
            when(databaseClient.sql(anyString())).thenAnswer(this::query);
            repository = new PostRunReviewWorkRepository(databaseClient);
        }

        private PostRunReviewClaim claim() {
            return new PostRunReviewClaim(reviewId, 4L, claimToken, "worker-a", now.plusSeconds(60), 1);
        }

        private Object lastBinding(String name) {
            for (int index = queries.size() - 1; index >= 0; index--) {
                QueryState state = queries.get(index);
                if (state.bindings.containsKey(name)) {
                    return state.bindings.get(name);
                }
            }
            return null;
        }

        private Object bindingFor(String sqlFragment, String name) {
            for (int index = queries.size() - 1; index >= 0; index--) {
                QueryState state = queries.get(index);
                if (state.sql.contains(sqlFragment) && state.bindings.containsKey(name)) {
                    return state.bindings.get(name);
                }
            }
            return null;
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private Object query(InvocationOnMock invocation) {
            QueryState state = new QueryState(invocation.getArgument(0, String.class));
            queries.add(state);
            DatabaseClient.GenericExecuteSpec spec = mock(DatabaseClient.GenericExecuteSpec.class);
            when(spec.bind(anyString(), any())).thenAnswer(bind -> {
                state.bindings.put(bind.getArgument(0), bind.getArgument(1));
                return spec;
            });
            when(spec.bindNull(anyString(), any())).thenAnswer(bind -> {
                state.bindings.put(bind.getArgument(0), null);
                return spec;
            });
            when(spec.map(any(BiFunction.class))).thenAnswer(mapping -> map(mapping));
            FetchSpec<?> fetch = mock(FetchSpec.class);
            when(spec.fetch()).thenReturn((FetchSpec) fetch);
            when(fetch.rowsUpdated()).thenAnswer(ignored -> Mono.just(rowsUpdated));
            return spec;
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private Object map(InvocationOnMock invocation) {
            BiFunction<Row, RowMetadata, Object> mapper = invocation.getArgument(0);
            Object mapped = mapper.apply(row(), mock(RowMetadata.class));
            RowsFetchSpec<Object> rows = mock(RowsFetchSpec.class);
            when(rows.one()).thenReturn(Mono.just(mapped));
            when(rows.all()).thenReturn(Flux.just(mapped));
            return rows;
        }

        private Row row() {
            Row row = mock(Row.class);
            when(row.get(anyString(), any())).thenAnswer(read -> rowValues.get(read.getArgument(0)));
            return row;
        }
    }

    private record QueryState(String sql, Map<String, Object> bindings) {
        private QueryState(String sql) {
            this(sql, new LinkedHashMap<>());
        }
    }
}
