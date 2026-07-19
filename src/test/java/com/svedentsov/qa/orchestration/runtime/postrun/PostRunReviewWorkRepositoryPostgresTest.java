package com.svedentsov.qa.orchestration.runtime.postrun;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.PostgresqlConnectionConfiguration;
import io.r2dbc.postgresql.PostgresqlConnectionFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class PostRunReviewWorkRepositoryPostgresTest {

    private static final List<String> PREREQUISITE_MIGRATIONS = List.of(
            "/db/migration/V301__Create_agent_runtime_update_proposals.sql",
            "/db/migration/V303__Create_agent_runtime_trajectories.sql",
            "/db/migration/V308__Create_agent_learning_evaluation_harness.sql",
            "/db/migration/V312__Create_agent_post_run_reviews.sql"
    );
    private static final String DURABLE_MIGRATION =
            "/db/migration/V350__Make_post_run_reviews_durable_work.sql";
    private static final String DERIVATION_MIGRATION =
            "/db/migration/V356__Derive_post_run_review_generations_safely.sql";
    private static final UUID LEGACY_REVIEW_ID = UUID.fromString("00000000-0000-0000-0000-000000000350");

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    private PostRunReviewWorkRepository repository;
    private PostRunReviewCandidateReceiptStore receiptStore;

    @BeforeAll
    static void migrateLegacySchema() throws SQLException {
        try (Connection connection = jdbcConnection()) {
            execute(connection, "CREATE EXTENSION IF NOT EXISTS pgcrypto");
            for (String migration : PREREQUISITE_MIGRATIONS) {
                applyMigration(connection, migration);
            }
            execute(connection, """
                    ALTER TABLE agent_learning_candidates
                        ADD COLUMN IF NOT EXISTS integrity_status VARCHAR(80) NOT NULL DEFAULT 'VERIFIED_CURRENT_PATH',
                        ADD COLUMN IF NOT EXISTS integrity_reason VARCHAR(160),
                        ADD COLUMN IF NOT EXISTS excluded_from_learning BOOLEAN NOT NULL DEFAULT FALSE
                    """);
            execute(connection, """
                    INSERT INTO agent_post_run_reviews(
                        id, trajectory_id, reviewer_version, runtime_mode_fingerprint,
                        status, retry_count, candidate_refs_json
                    ) VALUES (
                        '%s', '%s', 'legacy-v1', '', 'RUNNING', 0, '[]'
                    )
                    """.formatted(LEGACY_REVIEW_ID, UUID.randomUUID()));
            applyMigration(connection, DURABLE_MIGRATION);
            applyMigration(connection, DERIVATION_MIGRATION);
        }
    }

    @BeforeEach
    void setUp() throws SQLException {
        try (Connection connection = jdbcConnection()) {
            execute(connection, "DELETE FROM agent_post_run_reviews WHERE derived_from_review_id IS NOT NULL");
            execute(connection, "DELETE FROM agent_post_run_reviews WHERE id <> '" + LEGACY_REVIEW_ID + "'");
            execute(connection, "DELETE FROM agent_learning_candidates");
        }
        PostgresqlConnectionConfiguration configuration = PostgresqlConnectionConfiguration.builder()
                .host(postgres.getHost())
                .port(postgres.getFirstMappedPort())
                .database(postgres.getDatabaseName())
                .username(postgres.getUsername())
                .password(postgres.getPassword())
                .build();
        DatabaseClient client = DatabaseClient.create(new PostgresqlConnectionFactory(configuration));
        repository = new PostRunReviewWorkRepository(client);
        receiptStore = new PostRunReviewCandidateReceiptStore(
                client,
                new ObjectMapper().findAndRegisterModules()
        );
    }

    @Test
    void migrationQuarantinesAmbiguousLegacyRunningReview() throws SQLException {
        assertThat(value("SELECT status FROM agent_post_run_reviews WHERE id = '" + LEGACY_REVIEW_ID + "'"))
                .isEqualTo(PostRunReviewStatus.RECOVERY_ACTION_REQUIRED.name());
        assertThat(value("SELECT phase FROM agent_post_run_reviews WHERE id = '" + LEGACY_REVIEW_ID + "'"))
                .isEqualTo(PostRunReviewPhase.RECOVERY_ACTION_REQUIRED.name());
        assertThat(count("""
                SELECT count(*) FROM agent_post_run_review_audit_events
                WHERE review_id = '%s' AND event_type = 'RECOVERY_ACTION_REQUIRED'
                """.formatted(LEGACY_REVIEW_ID))).isEqualTo(1);
    }

    @Test
    void fiftyWorkersProduceExactlyOneClaimAndStaleTokenCannotCommit() throws SQLException {
        UUID reviewId = insertQueued();

        List<PostRunReviewClaim> claims = Flux.range(0, 50)
                .flatMap(index -> repository.claimNext("worker-" + index, Duration.ofMinutes(2))
                        .subscribeOn(Schedulers.parallel()), 50)
                .collectList()
                .block();

        assertThat(claims).hasSize(1);
        PostRunReviewClaim winner = claims.get(0);
        assertThat(winner.reviewId()).isEqualTo(reviewId);
        PostRunReviewClaim stale = new PostRunReviewClaim(
                winner.reviewId(), winner.generation(), UUID.randomUUID(), winner.workerId(),
                winner.leaseExpiresAt(), winner.attemptCount()
        );
        assertThat(repository.heartbeat(stale, Duration.ofMinutes(2)).block()).isFalse();
        assertThat(repository.complete(stale, PostRunReviewOutcome.NO_OP, "stale", "[]").block()).isFalse();
        assertThat(repository.complete(winner, PostRunReviewOutcome.NO_OP, "winner", "[]").block()).isTrue();
        assertThat(count("""
                SELECT count(*) FROM agent_post_run_review_audit_events
                WHERE review_id = '%s' AND event_type = 'CLAIMED'
                """.formatted(reviewId))).isEqualTo(1);
        assertThat(count("""
                SELECT count(*) FROM agent_post_run_review_audit_events
                WHERE review_id = '%s' AND event_type = 'COMPLETED'
                """.formatted(reviewId))).isEqualTo(1);
    }

    @Test
    void expiredLeaseReplaysWithNewTokenAndKeepsOutputAndReceipts() throws Exception {
        UUID reviewId = insertQueued();
        PostRunReviewClaim first = repository.claim(reviewId, "worker-before-crash", Duration.ofMinutes(2)).block();
        assertThat(first).isNotNull();
        String outputJson = "{\"outcome\":\"CANDIDATES_CREATED\"}";
        String outputHash = sha256(outputJson);
        assertThat(repository.saveReviewerOutput(first, outputJson, outputHash).block()).isTrue();

        List<PostRunReviewerDecision> decisions = List.of(new PostRunReviewerDecision(
                PostRunReviewDecisionType.MEMORY_CANDIDATE,
                "memory:project", "title", "summary", "rationale",
                java.util.Map.of(), java.util.Map.of(), 0.9, List.of("trace:0"), List.of()
        ));
        PostRunCandidateRoutingResult routing = new PostRunCandidateRoutingResult(List.of(new PostRunCandidateRef(
                "agent_learning_candidate", UUID.randomUUID().toString(), "MEMORY_CANDIDATE",
                "memory:project", "CREATED", "created"
        )));
        assertThat(receiptStore.save(first, decisions, routing).block())
                .isEqualTo(routing);

        expire(reviewId);
        assertThat(repository.recoverExpiredLeases(10).block()).isEqualTo(1L);
        PostRunReviewClaim replay = repository.claim(reviewId, "worker-after-crash", Duration.ofMinutes(2)).block();
        assertThat(replay).isNotNull();
        assertThat(replay.claimToken()).isNotEqualTo(first.claimToken());
        assertThat(repository.heartbeat(first, Duration.ofMinutes(2)).block()).isFalse();
        assertThat(value("SELECT reviewer_output_json FROM agent_post_run_reviews WHERE id = '" + reviewId + "'"))
                .isEqualTo(outputJson);
        assertThat(value("SELECT phase FROM agent_post_run_reviews WHERE id = '" + reviewId + "'"))
                .isEqualTo(PostRunReviewPhase.OUTPUT_PERSISTED.name());
        Optional<PostRunCandidateRoutingResult> persisted = receiptStore
                .findComplete(reviewId, replay.generation(), decisions)
                .block();
        assertThat(persisted).contains(routing);
        assertThatThrownBy(() -> executeSql("""
                DELETE FROM agent_post_run_review_candidate_receipts
                WHERE review_id = '%s'
                """.formatted(reviewId)))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("candidate receipts are immutable");
        assertThat(repository.complete(replay, PostRunReviewOutcome.CANDIDATES_CREATED,
                "replayed", routing.refsJson(new ObjectMapper())).block()).isTrue();
        assertThat(count("""
                SELECT count(*) FROM agent_post_run_review_audit_events
                WHERE review_id = '%s' AND event_type = 'RECOVERED'
                """.formatted(reviewId))).isEqualTo(1);
    }

    @Test
    void recoveryIsBoundedAndUsesSafePhasesOnly() throws SQLException {
        List<PostRunReviewClaim> claims = new ArrayList<>();
        for (int index = 0; index < 3; index++) {
            UUID reviewId = insertQueued();
            claims.add(repository.claim(reviewId, "crashed-" + index, Duration.ofMinutes(2)).block());
            expire(reviewId);
        }
        assertThat(repository.recoverExpiredLeases(2).block()).isEqualTo(2L);
        assertThat(count("SELECT count(*) FROM agent_post_run_reviews WHERE status = 'QUEUED'"))
                .isEqualTo(2);
        assertThat(count("SELECT count(*) FROM agent_post_run_reviews WHERE status = 'RUNNING'"))
                .isEqualTo(1);
    }

    @Test
    void queuedCancelIsImmediateButRunningCancelRequiresCurrentOwnerAck() throws SQLException {
        UUID queuedId = insertQueued();
        assertThat(repository.requestCancellation(queuedId, "qa-admin", "USER_CANCELLED").block()).isTrue();
        assertThat(value("SELECT status FROM agent_post_run_reviews WHERE id = '" + queuedId + "'"))
                .isEqualTo(PostRunReviewStatus.CANCELLED.name());
        assertThat(value("SELECT cancel_requested_by FROM agent_post_run_reviews WHERE id = '" + queuedId + "'"))
                .isEqualTo("qa-admin");
        assertThat(value("""
                SELECT actor FROM agent_post_run_review_audit_events
                WHERE review_id = '%s' AND event_type = 'CANCEL_REQUESTED'
                """.formatted(queuedId))).isEqualTo("qa-admin");
        assertThat(value("""
                SELECT reason FROM agent_post_run_review_audit_events
                WHERE review_id = '%s' AND event_type = 'CANCEL_REQUESTED'
                """.formatted(queuedId))).isEqualTo("USER_CANCELLED");
        assertThat(repository.requestCancellation(queuedId, "spoofed-admin", "OTHER_REASON").block()).isFalse();
        assertThat(value("SELECT cancel_requested_by FROM agent_post_run_reviews WHERE id = '" + queuedId + "'"))
                .isEqualTo("qa-admin");
        assertThat(repository.claim(queuedId, "must-not-claim", Duration.ofMinutes(2)).blockOptional()).isEmpty();

        UUID runningId = insertQueued();
        PostRunReviewClaim owner = repository.claim(runningId, "owner-replica", Duration.ofMinutes(2)).block();
        assertThat(owner).isNotNull();
        assertThat(repository.requestCancellation(runningId, "qa-operator", "REMOTE_CANCELLED").block()).isTrue();
        assertThat(value("SELECT status FROM agent_post_run_reviews WHERE id = '" + runningId + "'"))
                .isEqualTo(PostRunReviewStatus.RUNNING.name());
        assertThat(value("SELECT claimed_by FROM agent_post_run_reviews WHERE id = '" + runningId + "'"))
                .isEqualTo("owner-replica");
        assertThat(value("SELECT cancel_requested_by FROM agent_post_run_reviews WHERE id = '" + runningId + "'"))
                .isEqualTo("qa-operator");
        assertThat(repository.requestCancellation(runningId, "spoofed-operator", "OTHER_REASON").block())
                .isFalse();
        assertThatThrownBy(() -> executeSql("""
                UPDATE agent_post_run_reviews
                SET cancel_requested_by = 'rewritten-actor'
                WHERE id = '%s'
                """.formatted(runningId)))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("cancellation request is immutable");
        assertThat(repository.heartbeat(owner, Duration.ofMinutes(2)).block()).isFalse();

        PostRunReviewClaim foreign = new PostRunReviewClaim(
                owner.reviewId(), owner.generation(), UUID.randomUUID(), "other-replica",
                owner.leaseExpiresAt(), owner.attemptCount()
        );
        assertThat(repository.acknowledgeCancellation(foreign).block()).isFalse();
        assertThat(repository.acknowledgeCancellation(owner).block()).isTrue();
        assertThat(value("SELECT status FROM agent_post_run_reviews WHERE id = '" + runningId + "'"))
                .isEqualTo(PostRunReviewStatus.CANCELLED.name());
        assertThat(value("SELECT claimed_by FROM agent_post_run_reviews WHERE id = '" + runningId + "'"))
                .isNull();
        assertThat(count("""
                SELECT count(*) FROM agent_post_run_review_audit_events
                WHERE review_id = '%s' AND event_type = 'CANCELLED'
                """.formatted(runningId))).isEqualTo(1);
    }

    @Test
    void concurrentGenerationAllocationNeverReturnsDuplicates() {
        List<Long> generations = Flux.range(0, 50)
                .flatMap(index -> repository.nextGeneration().subscribeOn(Schedulers.parallel()), 50)
                .collectList()
                .block();

        assertThat(generations)
                .hasSize(50)
                .doesNotHaveDuplicates()
                .allMatch(generation -> generation != null && generation > 0L);
    }

    @Test
    void concurrentManualRetryCreatesExactlyOneDerivedReviewAndRetiresSource() throws Exception {
        UUID sourceId = insertQueued();
        String outputJson = "{\"outcome\":\"CANDIDATES_CREATED\"}";
        String outputHash = sha256(outputJson);
        executeSql("""
                UPDATE agent_post_run_reviews
                SET status = 'FAILED_RETRYABLE',
                    outcome = 'FAILED',
                    failure_type = 'REVIEWER_TIMEOUT',
                    failure_message = 'timeout',
                    retry_count = 1,
                    next_retry_at = clock_timestamp() + INTERVAL '10 minutes',
                    reviewer_output_json = '%s',
                    reviewer_output_hash = '%s'
                WHERE id = '%s'
                """.formatted(outputJson.replace("'", "''"), outputHash, sourceId));
        executeSql("""
                INSERT INTO agent_post_run_review_candidate_receipts(
                    review_id, generation, decision_index, decision_key, ref_json
                ) VALUES ('%s', 0, 0, '%s', '{"status":"CREATED"}')
                """.formatted(sourceId, sha256("source-receipt")));
        String derivationKey = sha256("manual-retry|" + sourceId);

        List<UUID> derivedIds = Flux.range(0, 50)
                .flatMap(index -> repository.deriveManualRetry(
                                sourceId, UUID.randomUUID(), derivationKey, 4
                        )
                        .switchIfEmpty(repository.findDerivedReviewId(
                                sourceId, "MANUAL_RETRY", derivationKey
                        ))
                        .subscribeOn(Schedulers.parallel()), 50)
                .collectList()
                .block();

        assertThat(derivedIds).hasSize(50).containsOnly(derivedIds.get(0));
        UUID derivedId = derivedIds.get(0);
        assertThat(value("SELECT status FROM agent_post_run_reviews WHERE id = '" + sourceId + "'"))
                .isEqualTo(PostRunReviewStatus.FAILED_FINAL.name());
        assertThat(value("SELECT phase FROM agent_post_run_reviews WHERE id = '" + sourceId + "'"))
                .isEqualTo(PostRunReviewPhase.TERMINAL.name());
        assertThat(value("SELECT reviewer_output_json FROM agent_post_run_reviews WHERE id = '" + sourceId + "'"))
                .isEqualTo(outputJson);
        assertThat(value("SELECT status FROM agent_post_run_reviews WHERE id = '" + derivedId + "'"))
                .isEqualTo(PostRunReviewStatus.QUEUED.name());
        assertThat(value("SELECT phase FROM agent_post_run_reviews WHERE id = '" + derivedId + "'"))
                .isEqualTo(PostRunReviewPhase.OUTPUT_PERSISTED.name());
        assertThat(value("SELECT reviewer_output_json FROM agent_post_run_reviews WHERE id = '" + derivedId + "'"))
                .isEqualTo(outputJson);
        assertThat(count("""
                SELECT count(*) FROM agent_post_run_review_candidate_receipts
                WHERE review_id = '%s' AND generation = 0
                """.formatted(sourceId))).isEqualTo(1);
        assertThat(count("""
                SELECT count(*) FROM agent_post_run_review_candidate_receipts
                WHERE review_id = '%s'
                """.formatted(derivedId))).isZero();
        assertThat(value("SELECT retry_count FROM agent_post_run_reviews WHERE id = '" + derivedId + "'"))
                .isEqualTo("2");
        assertThat(value("SELECT derived_from_review_id FROM agent_post_run_reviews WHERE id = '" + derivedId + "'"))
                .isEqualTo(sourceId.toString());
        assertThat(value("SELECT derivation_kind FROM agent_post_run_reviews WHERE id = '" + derivedId + "'"))
                .isEqualTo("MANUAL_RETRY");
        assertThat(count("""
                SELECT count(*) FROM agent_post_run_reviews
                WHERE derived_from_review_id = '%s'
                  AND derivation_kind = 'MANUAL_RETRY'
                  AND derivation_key = '%s'
                """.formatted(sourceId, derivationKey))).isEqualTo(1);
        assertThat(count("""
                SELECT count(*) FROM agent_post_run_review_audit_events
                WHERE review_id = '%s' AND event_type = 'RETRY_SUPERSEDED'
                """.formatted(sourceId))).isEqualTo(1);
        assertThat(count("""
                SELECT count(*) FROM agent_post_run_review_audit_events
                WHERE review_id = '%s' AND event_type = 'RETRY_QUEUED'
                """.formatted(derivedId))).isEqualTo(1);
    }

    @Test
    void concurrentReplayOfCancelledReviewIsIdempotentAndDoesNotRewriteCancellation() throws Exception {
        UUID sourceId = insertQueued();
        assertThat(repository.requestCancellation(sourceId, "qa-admin", "USER_REQUESTED").block()).isTrue();
        String cancelledAt = value(
                "SELECT cancel_requested_at::text FROM agent_post_run_reviews WHERE id = '" + sourceId + "'"
        );
        String derivationKey = sha256("manual-replay|" + sourceId + "|ADMIN|qa-admin|investigate");

        List<UUID> derivedIds = Flux.range(0, 30)
                .flatMap(index -> repository.deriveApprovedReplay(
                                sourceId,
                                UUID.randomUUID(),
                                derivationKey,
                                "qa-admin",
                                "investigate",
                                "ADMIN",
                                4
                        )
                        .switchIfEmpty(repository.findDerivedReviewId(
                                sourceId, "MANUAL_REPLAY", derivationKey
                        ))
                        .subscribeOn(Schedulers.parallel()), 30)
                .collectList()
                .block();

        assertThat(derivedIds).hasSize(30).containsOnly(derivedIds.get(0));
        UUID derivedId = derivedIds.get(0);
        assertThat(value("SELECT status FROM agent_post_run_reviews WHERE id = '" + sourceId + "'"))
                .isEqualTo(PostRunReviewStatus.CANCELLED.name());
        assertThat(value("SELECT cancel_requested_at::text FROM agent_post_run_reviews WHERE id = '" + sourceId + "'"))
                .isEqualTo(cancelledAt);
        assertThat(value("SELECT cancel_requested_by FROM agent_post_run_reviews WHERE id = '" + sourceId + "'"))
                .isEqualTo("qa-admin");
        assertThat(value("SELECT cancel_reason_code FROM agent_post_run_reviews WHERE id = '" + sourceId + "'"))
                .isEqualTo("USER_REQUESTED");
        assertThat(value("SELECT status FROM agent_post_run_reviews WHERE id = '" + derivedId + "'"))
                .isEqualTo(PostRunReviewStatus.QUEUED.name());
        assertThat(value("SELECT phase FROM agent_post_run_reviews WHERE id = '" + derivedId + "'"))
                .isEqualTo(PostRunReviewPhase.PREPARING.name());
        assertThat(value("SELECT cancel_requested_at FROM agent_post_run_reviews WHERE id = '" + derivedId + "'"))
                .isNull();
        assertThat(value("SELECT reviewer_output_json FROM agent_post_run_reviews WHERE id = '" + derivedId + "'"))
                .isNull();
        assertThat(value("SELECT derived_from_review_id FROM agent_post_run_reviews WHERE id = '" + derivedId + "'"))
                .isEqualTo(sourceId.toString());
        assertThat(value("SELECT derivation_kind FROM agent_post_run_reviews WHERE id = '" + derivedId + "'"))
                .isEqualTo("MANUAL_REPLAY");
        assertThat(count("""
                SELECT count(*) FROM agent_post_run_reviews
                WHERE derived_from_review_id = '%s'
                  AND derivation_kind = 'MANUAL_REPLAY'
                  AND derivation_key = '%s'
                """.formatted(sourceId, derivationKey))).isEqualTo(1);
        assertThat(count("""
                SELECT count(*) FROM agent_post_run_review_audit_events
                WHERE review_id = '%s' AND event_type = 'REPLAY_DERIVED'
                """.formatted(sourceId))).isEqualTo(1);
        assertThat(count("""
                SELECT count(*) FROM agent_post_run_review_audit_events
                WHERE review_id = '%s' AND event_type = 'REPLAY_QUEUED'
                """.formatted(derivedId))).isEqualTo(1);

        assertThatThrownBy(() -> executeSql("""
                UPDATE agent_post_run_reviews
                SET derivation_key = '%s'
                WHERE id = '%s'
                """.formatted(sha256("different-request"), derivedId)))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("derivation identity is immutable");
    }

    @Test
    void replayDoesNotDeriveFromActiveReview() throws Exception {
        UUID sourceId = insertQueued();
        String derivationKey = sha256("manual-replay|active|" + sourceId);

        Optional<UUID> result = repository.deriveApprovedReplay(
                sourceId,
                UUID.randomUUID(),
                derivationKey,
                "qa-admin",
                "must-not-run",
                "ADMIN",
                4
        ).blockOptional();

        assertThat(result).isEmpty();
        assertThat(count("""
                SELECT count(*) FROM agent_post_run_reviews
                WHERE derived_from_review_id = '%s'
                """.formatted(sourceId))).isZero();
    }

    @Test
    void retryLimitFinalizationIsSingleAndAudited() throws SQLException {
        UUID sourceId = insertQueued();
        executeSql("""
                UPDATE agent_post_run_reviews
                SET status = 'FAILED_RETRYABLE',
                    outcome = 'FAILED',
                    failure_type = 'REVIEWER_TIMEOUT',
                    failure_message = 'timeout',
                    retry_count = 4,
                    next_retry_at = clock_timestamp() + INTERVAL '10 minutes'
                WHERE id = '%s'
                """.formatted(sourceId));

        assertThat(repository.finalizeRetryLimit(sourceId).block()).isEqualTo(sourceId);
        assertThat(repository.finalizeRetryLimit(sourceId).blockOptional()).isEmpty();
        assertThat(value("SELECT status FROM agent_post_run_reviews WHERE id = '" + sourceId + "'"))
                .isEqualTo(PostRunReviewStatus.FAILED_FINAL.name());
        assertThat(value("SELECT failure_type FROM agent_post_run_reviews WHERE id = '" + sourceId + "'"))
                .isEqualTo(PostRunReviewFailureTypes.RETRY_LIMIT_EXCEEDED);
        assertThat(count("""
                SELECT count(*) FROM agent_post_run_review_audit_events
                WHERE review_id = '%s' AND event_type = 'RETRY_LIMIT_EXCEEDED'
                """.formatted(sourceId))).isEqualTo(1);
    }

    private UUID insertQueued() throws SQLException {
        UUID id = UUID.randomUUID();
        try (Connection connection = jdbcConnection()) {
            execute(connection, """
                    INSERT INTO agent_post_run_reviews(
                        id, trajectory_id, reviewer_version, runtime_mode_fingerprint,
                        status, phase, generation, retry_count, attempt_count, max_attempts,
                        candidate_refs_json, available_at, optimistic_version
                    ) VALUES (
                        '%s', '%s', 'v-test', '%s',
                        'QUEUED', 'PREPARING', 0, 0, 0, 4,
                        '[]', clock_timestamp(), 0
                    )
                    """.formatted(id, UUID.randomUUID(), UUID.randomUUID()));
        }
        return id;
    }

    private static void executeSql(String sql) throws SQLException {
        try (Connection connection = jdbcConnection()) {
            execute(connection, sql);
        }
    }

    private void expire(UUID reviewId) throws SQLException {
        try (Connection connection = jdbcConnection()) {
            execute(connection, """
                    UPDATE agent_post_run_reviews
                    SET heartbeat_at = clock_timestamp() - INTERVAL '2 minutes',
                        lease_expires_at = clock_timestamp() - INTERVAL '1 minute'
                    WHERE id = '%s'
                    """.formatted(reviewId));
        }
    }

    private String sha256(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private String value(String sql) throws SQLException {
        try (Connection connection = jdbcConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private long count(String sql) throws SQLException {
        try (Connection connection = jdbcConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static Connection jdbcConnection() throws SQLException {
        return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private static void applyMigration(Connection connection, String resource) throws SQLException {
        for (String statement : splitStatements(resource(resource))) {
            execute(connection, statement);
        }
    }

    private static void execute(Connection connection, String statementText) throws SQLException {
        String sql = statementText == null ? "" : statementText.trim();
        if (!sql.isBlank()) {
            try (Statement statement = connection.createStatement()) {
                statement.execute(sql);
            }
        }
    }

    private static List<String> splitStatements(String sql) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean dollarQuoted = false;
        boolean singleQuoted = false;
        boolean lineComment = false;
        for (int index = 0; index < sql.length(); index++) {
            char currentChar = sql.charAt(index);
            if (lineComment) {
                current.append(currentChar);
                if (currentChar == '\n' || currentChar == '\r') {
                    lineComment = false;
                }
                continue;
            }
            if (!dollarQuoted && !singleQuoted && currentChar == '-'
                    && index + 1 < sql.length() && sql.charAt(index + 1) == '-') {
                lineComment = true;
                current.append("--");
                index++;
                continue;
            }
            if (!singleQuoted && index + 1 < sql.length()
                    && currentChar == '$' && sql.charAt(index + 1) == '$') {
                dollarQuoted = !dollarQuoted;
                current.append("$$");
                index++;
                continue;
            }
            if (!dollarQuoted && currentChar == '\'') {
                current.append(currentChar);
                if (singleQuoted && index + 1 < sql.length() && sql.charAt(index + 1) == '\'') {
                    current.append('\'');
                    index++;
                    continue;
                }
                singleQuoted = !singleQuoted;
                continue;
            }
            if (currentChar == ';' && !dollarQuoted && !singleQuoted) {
                statements.add(current.toString());
                current.setLength(0);
                continue;
            }
            current.append(currentChar);
        }
        if (!current.isEmpty()) {
            statements.add(current.toString());
        }
        return statements;
    }

    private static String resource(String path) {
        try (InputStream stream = PostRunReviewWorkRepositoryPostgresTest.class.getResourceAsStream(path)) {
            assertThat(stream).as("migration resource %s", path).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Could not read migration " + path, error);
        }
    }
}
