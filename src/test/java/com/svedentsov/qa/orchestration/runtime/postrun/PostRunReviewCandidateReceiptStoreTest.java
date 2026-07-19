package com.svedentsov.qa.orchestration.runtime.postrun;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PostRunReviewCandidateReceiptStoreTest {

    @Test
    void returnsAnEmptyCompleteResultWithoutTouchingTheDatabaseForNoDecisions() {
        Fixture fixture = new Fixture();

        StepVerifier.create(fixture.store.findComplete(UUID.randomUUID(), 4L, List.of()))
                .assertNext(result -> assertThat(result)
                        .contains(new PostRunCandidateRoutingResult(List.of())))
                .verifyComplete();

        verify(fixture.databaseClient, never()).sql(anyString());
    }

    @Test
    void restoresOnlyReceiptsThatExactlyMatchTheSavedDecisions() {
        Fixture fixture = new Fixture();
        UUID reviewId = UUID.randomUUID();
        PostRunReviewerDecision first = decision(PostRunReviewDecisionType.MEMORY_CANDIDATE, "memory:login");
        PostRunReviewerDecision second = decision(PostRunReviewDecisionType.TEST_GAP, "test:checkout");
        PostRunCandidateRef firstRef = ref("memory", "candidate-1", "CREATED");
        PostRunCandidateRef secondRef = ref("test", "candidate-2", "DUPLICATE");
        fixture.receipts.add(receipt(0, first, firstRef, fixture.mapper));
        fixture.receipts.add(receipt(1, second, secondRef, fixture.mapper));

        StepVerifier.create(fixture.store.findComplete(reviewId, 7L, List.of(first, second)))
                .assertNext(result -> assertThat(result)
                        .contains(new PostRunCandidateRoutingResult(List.of(firstRef, secondRef))))
                .verifyComplete();

        fixture.receipts.set(1, receipt(1, decision(PostRunReviewDecisionType.DOC_GAP, "doc:checkout"), secondRef, fixture.mapper));
        StepVerifier.create(fixture.store.findComplete(reviewId, 7L, List.of(first, second)))
                .expectNext(Optional.empty())
                .verifyComplete();
    }

    @Test
    void persistsOneReceiptPerDecisionAndRestoresTheExactSavedResult() {
        Fixture fixture = new Fixture();
        UUID reviewId = UUID.randomUUID();
        PostRunReviewerDecision first = decision(PostRunReviewDecisionType.MEMORY_CANDIDATE, "memory:login");
        PostRunReviewerDecision second = decision(PostRunReviewDecisionType.TEST_GAP, "test:checkout");
        PostRunCandidateRef firstRef = ref("memory", "candidate-1", "CREATED");
        PostRunCandidateRef secondRef = ref("test", "candidate-2", "DUPLICATE");
        fixture.receipts.add(receipt(0, first, firstRef, fixture.mapper));
        fixture.receipts.add(receipt(1, second, secondRef, fixture.mapper));
        PostRunCandidateRoutingResult routing = new PostRunCandidateRoutingResult(List.of(firstRef, secondRef));

        StepVerifier.create(fixture.store.save(reviewId, 3L, List.of(first, second), routing))
                .expectNext(routing)
                .verifyComplete();

        verify(fixture.insert, times(2)).bind("reviewId", reviewId);
        verify(fixture.insert).bind("decisionIndex", 0);
        verify(fixture.insert).bind("decisionIndex", 1);
    }

    @Test
    void rejectsMismatchedResultsAndNeverAcceptsAStaleClaim() {
        Fixture fixture = new Fixture();
        UUID reviewId = UUID.randomUUID();
        PostRunReviewerDecision decision = decision(PostRunReviewDecisionType.TEST_GAP, "test:checkout");
        PostRunCandidateRoutingResult empty = new PostRunCandidateRoutingResult(List.of());

        StepVerifier.create(fixture.store.save(reviewId, 1L, List.of(decision), empty))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("exactly one ref"))
                .verify();
        StepVerifier.create(fixture.store.save((PostRunReviewClaim) null, List.of(decision), empty))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("claim is required"))
                .verify();

        PostRunCandidateRef candidate = ref("test", "candidate-2", "CREATED");
        fixture.currentClaim = false;
        PostRunReviewClaim staleClaim = claim(reviewId);
        StepVerifier.create(fixture.store.save(staleClaim, List.of(decision), new PostRunCandidateRoutingResult(List.of(candidate))))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(PostRunReviewLeaseLostException.class)
                        .hasMessageContaining(reviewId.toString()))
                .verify();
    }

    @Test
    void failsClosedForMissingOrMalformedPersistedReceipts() {
        Fixture fixture = new Fixture();
        UUID reviewId = UUID.randomUUID();
        PostRunReviewerDecision decision = decision(PostRunReviewDecisionType.TEST_GAP, "test:checkout");
        PostRunCandidateRef candidate = ref("test", "candidate-2", "CREATED");
        PostRunReviewClaim claim = claim(reviewId);

        StepVerifier.create(fixture.store.save(claim, List.of(decision), new PostRunCandidateRoutingResult(List.of(candidate))))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("incomplete or conflict"))
                .verify();

        fixture.receipts.add(new PersistedReceipt(0, key(0, decision), "not-json"));
        assertThatThrownBy(() -> fixture.store.findComplete(reviewId, claim.generation(), List.of(decision)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("receipt is invalid");
    }

    @Test
    void coversNullInputsWrongOrdinalsMissingClaimRowsAndSuccessfulFencedSave() {
        Fixture fixture = new Fixture();
        UUID reviewId = UUID.randomUUID();
        PostRunReviewerDecision decision = decision(
                PostRunReviewDecisionType.TEST_GAP,
                "test:checkout"
        );
        PostRunCandidateRef candidate = ref("test", "candidate-2", "CREATED");

        StepVerifier.create(fixture.store.findComplete(reviewId, 1L, null))
                .expectNext(Optional.of(new PostRunCandidateRoutingResult(List.of())))
                .verifyComplete();
        StepVerifier.create(fixture.store.findComplete(null, 1L, List.of(decision)))
                .expectNext(Optional.empty())
                .verifyComplete();
        StepVerifier.create(fixture.store.save(reviewId, 1L, null, null))
                .expectNext(new PostRunCandidateRoutingResult(List.of()))
                .verifyComplete();
        StepVerifier.create(fixture.store.save(reviewId, 1L, List.of(decision), null))
                .expectError(IllegalStateException.class)
                .verify();

        fixture.receipts.add(receipt(1, decision, candidate, fixture.mapper));
        StepVerifier.create(fixture.store.findComplete(reviewId, 1L, List.of(decision)))
                .expectNext(Optional.empty())
                .verifyComplete();
        fixture.receipts.clear();
        fixture.receipts.add(receipt(0, decision, candidate, fixture.mapper));
        PostRunReviewClaim claim = claim(reviewId);
        PostRunCandidateRoutingResult routing = new PostRunCandidateRoutingResult(List.of(candidate));
        StepVerifier.create(fixture.store.save(claim, List.of(decision), routing))
                .expectNext(routing)
                .verifyComplete();

        Fixture missingClaimRow = new Fixture();
        missingClaimRow.claimRowPresent = false;
        StepVerifier.create(missingClaimRow.store.save(claim, List.of(decision), routing))
                .expectError(PostRunReviewLeaseLostException.class)
                .verify();
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void serializationFailureCannotCreateAReceipt() throws JsonProcessingException {
        DatabaseClient databaseClient = mock(DatabaseClient.class);
        DatabaseClient.GenericExecuteSpec spec = mock(
                DatabaseClient.GenericExecuteSpec.class,
                RETURNS_SELF
        );
        RowsFetchSpec<Object> rows = mock(RowsFetchSpec.class);
        when(databaseClient.sql(anyString())).thenReturn(spec);
        when(spec.map(any(BiFunction.class))).thenReturn((RowsFetchSpec) rows);
        when(rows.all()).thenReturn(Flux.empty());
        ObjectMapper mapper = mock(ObjectMapper.class);
        PostRunReviewCandidateReceiptStore store =
                new PostRunReviewCandidateReceiptStore(databaseClient, mapper);
        PostRunReviewerDecision decision = decision(
                PostRunReviewDecisionType.TEST_GAP,
                "test:checkout"
        );
        PostRunCandidateRef candidate = ref("test", "candidate-2", "CREATED");
        when(mapper.writeValueAsString(candidate))
                .thenThrow(new JsonProcessingException("cannot serialize") {
                });

        StepVerifier.create(store.save(
                        UUID.randomUUID(),
                        1L,
                        List.of(decision),
                        new PostRunCandidateRoutingResult(List.of(candidate))
                ))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("serialize"))
                .verify();
    }

    private static PostRunReviewerDecision decision(PostRunReviewDecisionType type, String targetRef) {
        return new PostRunReviewerDecision(type, targetRef, "Title", "Summary", "Reason", Map.of(), Map.of(),
                0.9d, List.of("evidence-1"), List.of("quality"));
    }

    private static PostRunCandidateRef ref(String type, String id, String status) {
        return new PostRunCandidateRef(type, id, type.toUpperCase(), type + ":target", status, "saved");
    }

    private static PostRunReviewClaim claim(UUID reviewId) {
        return new PostRunReviewClaim(
                reviewId,
                3L,
                UUID.randomUUID(),
                "worker-a",
                Instant.parse("2026-07-12T12:00:00Z"),
                1
        );
    }

    private static PersistedReceipt receipt(
            int index,
            PostRunReviewerDecision decision,
            PostRunCandidateRef ref,
            ObjectMapper mapper
    ) {
        try {
            return new PersistedReceipt(index, key(index, decision), mapper.writeValueAsString(ref));
        } catch (JsonProcessingException error) {
            throw new AssertionError(error);
        }
    }

    private static String key(int index, PostRunReviewerDecision decision) {
        String input = index + "|" + decision.type().name() + "|" + decision.targetRef();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new AssertionError(error);
        }
    }

    private record PersistedReceipt(int index, String key, String json) {
    }

    private static final class Fixture {

        private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        private final DatabaseClient databaseClient = mock(DatabaseClient.class);
        private final DatabaseClient.GenericExecuteSpec insert = mock(DatabaseClient.GenericExecuteSpec.class, RETURNS_SELF);
        private final DatabaseClient.GenericExecuteSpec receiptQuery = mock(DatabaseClient.GenericExecuteSpec.class, RETURNS_SELF);
        private final DatabaseClient.GenericExecuteSpec claimQuery = mock(DatabaseClient.GenericExecuteSpec.class, RETURNS_SELF);
        private final FetchSpec<?> updatedRows = mock(FetchSpec.class);
        private final List<PersistedReceipt> receipts = new ArrayList<>();
        private boolean currentClaim = true;
        private boolean claimRowPresent = true;
        private final PostRunReviewCandidateReceiptStore store;

        @SuppressWarnings({"unchecked", "rawtypes"})
        private Fixture() {
            when(databaseClient.sql(anyString())).thenAnswer(this::sql);
            when(insert.fetch()).thenReturn((FetchSpec) updatedRows);
            when(updatedRows.rowsUpdated()).thenReturn(Mono.just(1L));
            when(receiptQuery.map(any(BiFunction.class))).thenAnswer(this::mapReceipts);
            when(claimQuery.map(any(BiFunction.class))).thenAnswer(this::mapCurrentClaim);
            store = new PostRunReviewCandidateReceiptStore(databaseClient, mapper);
        }

        private Object sql(InvocationOnMock invocation) {
            String query = invocation.getArgument(0, String.class);
            if (query.contains("SELECT decision_index")) {
                return receiptQuery;
            }
            if (query.contains("SELECT EXISTS")) {
                return claimQuery;
            }
            if (query.contains("INSERT INTO agent_post_run_review_candidate_receipts")) {
                return insert;
            }
            throw new AssertionError("Unexpected SQL: " + query);
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private Object mapReceipts(InvocationOnMock invocation) {
            BiFunction<Row, RowMetadata, Object> mapper = invocation.getArgument(0);
            List<Object> mapped = receipts.stream()
                    .map(receipt -> mapper.apply(row(Map.of(
                            "decision_index", receipt.index(),
                            "decision_key", receipt.key(),
                            "ref_json", receipt.json()
                    )), mock(RowMetadata.class)))
                    .toList();
            RowsFetchSpec<Object> rows = mock(RowsFetchSpec.class);
            when(rows.all()).thenReturn(Flux.fromIterable(mapped));
            return rows;
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private Object mapCurrentClaim(InvocationOnMock invocation) {
            BiFunction<Row, RowMetadata, Object> mapper = invocation.getArgument(0);
            RowsFetchSpec<Object> rows = mock(RowsFetchSpec.class);
            if (claimRowPresent) {
                Object mapped = mapper.apply(
                        row(Map.of("current_claim", currentClaim)), mock(RowMetadata.class)
                );
                when(rows.one()).thenReturn(Mono.just(mapped));
            } else {
                when(rows.one()).thenReturn(Mono.empty());
            }
            return rows;
        }

        private Row row(Map<String, Object> values) {
            Row row = mock(Row.class);
            when(row.get(anyString(), any())).thenAnswer(invocation -> values.get(invocation.getArgument(0)));
            return row;
        }
    }
}
