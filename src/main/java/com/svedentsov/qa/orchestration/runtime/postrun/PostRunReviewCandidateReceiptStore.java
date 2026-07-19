package com.svedentsov.qa.orchestration.runtime.postrun;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Immutable per-decision receipts for idempotent candidate routing recovery. */
@Repository
class PostRunReviewCandidateReceiptStore {

    private final DatabaseClient databaseClient;
    private final ObjectMapper objectMapper;

    public PostRunReviewCandidateReceiptStore(DatabaseClient databaseClient, ObjectMapper objectMapper) {
        this.databaseClient = databaseClient;
        this.objectMapper = objectMapper;
    }

    public Mono<Optional<PostRunCandidateRoutingResult>> findComplete(
            UUID reviewId,
            long generation,
            List<PostRunReviewerDecision> decisions
    ) {
        List<PostRunReviewerDecision> expected = decisions == null ? List.of() : List.copyOf(decisions);
        if (expected.isEmpty()) {
            return Mono.just(Optional.of(new PostRunCandidateRoutingResult(List.of())));
        }
        return load(reviewId, generation)
                .collectList()
                .map(receipts -> {
                    if (receipts.size() != expected.size()) {
                        return Optional.empty();
                    }
                    for (int index = 0; index < expected.size(); index++) {
                        Receipt receipt = receipts.get(index);
                        if (receipt.decisionIndex() != index
                                || !receipt.decisionKey().equals(decisionKey(index, expected.get(index)))) {
                            return Optional.empty();
                        }
                    }
                    return Optional.of(new PostRunCandidateRoutingResult(
                            receipts.stream().map(Receipt::ref).toList()
                    ));
                });
    }

    public Mono<PostRunCandidateRoutingResult> save(
            UUID reviewId,
            long generation,
            List<PostRunReviewerDecision> decisions,
            PostRunCandidateRoutingResult routing
    ) {
        List<PostRunReviewerDecision> expected = decisions == null ? List.of() : List.copyOf(decisions);
        List<PostRunCandidateRef> refs = routing == null ? List.of() : routing.refs();
        if (expected.size() != refs.size()) {
            return Mono.error(new IllegalStateException(
                    "Candidate routing result must contain exactly one ref per reviewer decision"
            ));
        }
        return Flux.range(0, expected.size())
                .concatMap(index -> insert(
                        reviewId,
                        generation,
                        index,
                        decisionKey(index, expected.get(index)),
                        refJson(refs.get(index))
                ))
                .then(findComplete(reviewId, generation, expected))
                .flatMap(saved -> saved
                        .map(Mono::just)
                        .orElseGet(() -> Mono.error(new IllegalStateException(
                                "Candidate receipts are incomplete or conflict with persisted decisions"
                        ))));
    }

    public Mono<PostRunCandidateRoutingResult> save(
            PostRunReviewClaim claim,
            List<PostRunReviewerDecision> decisions,
            PostRunCandidateRoutingResult routing
    ) {
        if (claim == null) {
            return Mono.error(new IllegalArgumentException("Post-run review claim is required"));
        }
        List<PostRunReviewerDecision> expected = decisions == null ? List.of() : List.copyOf(decisions);
        List<PostRunCandidateRef> refs = routing == null ? List.of() : routing.refs();
        if (expected.size() != refs.size()) {
            return Mono.error(new IllegalStateException(
                    "Candidate routing result must contain exactly one ref per reviewer decision"
            ));
        }
        return Flux.range(0, expected.size())
                .concatMap(index -> insertFenced(
                        claim,
                        index,
                        decisionKey(index, expected.get(index)),
                        refJson(refs.get(index))
                ))
                .then(isCurrentClaim(claim))
                .flatMap(current -> current
                        ? findComplete(claim.reviewId(), claim.generation(), expected)
                        : Mono.error(new PostRunReviewLeaseLostException(
                                "Stale post-run claim cannot persist candidate receipts for " + claim.reviewId()
                        )))
                .flatMap(saved -> saved
                        .map(Mono::just)
                        .orElseGet(() -> Mono.error(new IllegalStateException(
                                "Candidate receipts are incomplete or conflict with persisted decisions"
                        ))));
    }

    private Flux<Receipt> load(UUID reviewId, long generation) {
        if (reviewId == null) {
            return Flux.empty();
        }
        return databaseClient.sql("""
                        SELECT decision_index, decision_key, ref_json
                        FROM agent_post_run_review_candidate_receipts
                        WHERE review_id = :reviewId
                          AND generation = :generation
                        ORDER BY decision_index
                        """)
                .bind("reviewId", reviewId)
                .bind("generation", generation)
                .map((row, metadata) -> new Receipt(
                        row.get("decision_index", Integer.class),
                        row.get("decision_key", String.class),
                        parseRef(row.get("ref_json", String.class))
                ))
                .all();
    }

    private Mono<Long> insert(
            UUID reviewId,
            long generation,
            int decisionIndex,
            String decisionKey,
            String refJson
    ) {
        return databaseClient.sql("""
                        INSERT INTO agent_post_run_review_candidate_receipts(
                            review_id, generation, decision_index, decision_key, ref_json
                        ) VALUES (
                            :reviewId, :generation, :decisionIndex, :decisionKey, :refJson
                        )
                        ON CONFLICT (review_id, generation, decision_key) DO NOTHING
                        """)
                .bind("reviewId", reviewId)
                .bind("generation", generation)
                .bind("decisionIndex", decisionIndex)
                .bind("decisionKey", decisionKey)
                .bind("refJson", refJson)
                .fetch().rowsUpdated();
    }

    private Mono<Long> insertFenced(
            PostRunReviewClaim claim,
            int decisionIndex,
            String decisionKey,
            String refJson
    ) {
        return databaseClient.sql("""
                        INSERT INTO agent_post_run_review_candidate_receipts(
                            review_id, generation, decision_index, decision_key, ref_json
                        )
                        SELECT :reviewId, :generation, :decisionIndex, :decisionKey, :refJson
                        WHERE EXISTS (
                            SELECT 1
                            FROM agent_post_run_reviews review
                            WHERE review.id = :reviewId
                              AND review.generation = :generation
                              AND review.claim_token = :claimToken
                              AND review.claimed_by = :workerId
                              AND review.status = 'RUNNING'
                              AND review.lease_expires_at > clock_timestamp()
                              AND review.cancel_requested_at IS NULL
                        )
                        ON CONFLICT (review_id, generation, decision_key) DO NOTHING
                        """)
                .bind("reviewId", claim.reviewId())
                .bind("generation", claim.generation())
                .bind("claimToken", claim.claimToken())
                .bind("workerId", claim.workerId())
                .bind("decisionIndex", decisionIndex)
                .bind("decisionKey", decisionKey)
                .bind("refJson", refJson)
                .fetch().rowsUpdated();
    }

    private Mono<Boolean> isCurrentClaim(PostRunReviewClaim claim) {
        return databaseClient.sql("""
                        SELECT EXISTS (
                            SELECT 1
                            FROM agent_post_run_reviews review
                            WHERE review.id = :reviewId
                              AND review.generation = :generation
                              AND review.claim_token = :claimToken
                              AND review.claimed_by = :workerId
                              AND review.status = 'RUNNING'
                              AND review.lease_expires_at > clock_timestamp()
                              AND review.cancel_requested_at IS NULL
                        ) AS current_claim
                        """)
                .bind("reviewId", claim.reviewId())
                .bind("generation", claim.generation())
                .bind("claimToken", claim.claimToken())
                .bind("workerId", claim.workerId())
                .map((row, metadata) -> Boolean.TRUE.equals(row.get("current_claim", Boolean.class)))
                .one()
                .defaultIfEmpty(false);
    }

    private String decisionKey(int index, PostRunReviewerDecision decision) {
        String value = index + "|"
                + (decision == null || decision.type() == null ? "UNKNOWN" : decision.type().name()) + "|"
                + (decision == null || decision.targetRef() == null ? "" : decision.targetRef());
        return sha256(value);
    }

    private String refJson(PostRunCandidateRef ref) {
        try {
            return objectMapper.writeValueAsString(ref);
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("Failed to serialize post-run candidate receipt", error);
        }
    }

    private PostRunCandidateRef parseRef(String json) {
        try {
            return objectMapper.readValue(json, PostRunCandidateRef.class);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Persisted post-run candidate receipt is invalid", error);
        }
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private record Receipt(int decisionIndex, String decisionKey, PostRunCandidateRef ref) {
    }
}
