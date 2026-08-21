package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyPort.PublishRecommendedPolicies;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyPort.RecommendedPolicyMutation;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyPort.RecommendedPolicyPublication;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricCode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.PolicyStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.RiskMode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.TaskType;
import com.svedentsov.qa.pushquality.infrastructure.r2dbc.PushR2dbcJsonCodec;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;

@Repository
public class PostgresPushEvaluatorQualityPolicyRepository
    implements PushEvaluatorQualityPolicyPort {

    private static final String COLUMNS = """
        id, project_id, evaluator_code, version_number, status,
        task_type, risk_mode, primary_metric, policy_json, content_hash,
        author_id, created_at, published_at, retired_at
        """;
    private static final String POLICY_COLUMNS = """
        policy.id AS id, policy.project_id AS project_id,
        policy.evaluator_code AS evaluator_code,
        policy.version_number AS version_number, policy.status AS status,
        policy.task_type AS task_type, policy.risk_mode AS risk_mode,
        policy.primary_metric AS primary_metric,
        policy.policy_json AS policy_json, policy.content_hash AS content_hash,
        policy.author_id AS author_id, policy.created_at AS created_at,
        policy.published_at AS published_at, policy.retired_at AS retired_at
        """;

    private final DatabaseClient database;
    private final PushR2dbcJsonCodec json;
    private final TransactionalOperator transactions;

    @Autowired
    public PostgresPushEvaluatorQualityPolicyRepository(
        DatabaseClient database,
        ObjectMapper mapper,
        ReactiveTransactionManager transactionManager
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.json = new PushR2dbcJsonCodec(mapper);
        this.transactions = TransactionalOperator.create(
            Objects.requireNonNull(transactionManager, "transactionManager")
        );
    }

    /** Compatibility constructor retained for the focused legacy repository test. */
    public PostgresPushEvaluatorQualityPolicyRepository(
        DatabaseClient database,
        ObjectMapper mapper
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.json = new PushR2dbcJsonCodec(mapper);
        this.transactions = null;
    }

    @Override
    public Flux<StoredPolicy> list(UUID projectId, String evaluatorCode) {
        return database.sql("""
                SELECT %s
                  FROM push_evaluator_quality_policy_versions
                 WHERE project_id = :projectId
                   AND evaluator_code = :evaluatorCode
                 ORDER BY version_number DESC
                """.formatted(COLUMNS))
            .bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode)
            .map((row, metadata) -> policy(row))
            .all();
    }

    @Override
    public Mono<StoredPolicy> find(
        UUID projectId,
        String evaluatorCode,
        long version
    ) {
        return database.sql("""
                SELECT %s
                  FROM push_evaluator_quality_policy_versions
                 WHERE project_id = :projectId
                   AND evaluator_code = :evaluatorCode
                   AND version_number = :version
                """.formatted(COLUMNS))
            .bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode)
            .bind("version", version)
            .map((row, metadata) -> policy(row))
            .one();
    }

    @Override
    public Mono<StoredPolicy> findPublished(
        UUID projectId,
        String evaluatorCode
    ) {
        return database.sql("""
                SELECT %s
                  FROM push_evaluator_quality_policy_versions
                 WHERE project_id = :projectId
                   AND evaluator_code = :evaluatorCode
                   AND status = 'PUBLISHED'
                """.formatted(COLUMNS))
            .bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode)
            .map((row, metadata) -> policy(row))
            .one();
    }

    @Override
    public Mono<StoredPolicy> createDraft(CreateDraft command) {
        return database.sql("""
                WITH authority AS MATERIALIZED (
                    SELECT pg_advisory_xact_lock(hashtextextended(
                        'push-evaluator-quality-policy:'
                        || :projectId::TEXT || ':' || :evaluatorCode,
                        737
                    ))
                ), existing AS MATERIALIZED (
                    SELECT receipt.resource_id, receipt.request_hash
                      FROM push_evaluator_quality_command_receipts receipt
                      CROSS JOIN authority
                     WHERE receipt.project_id = :projectId
                       AND receipt.actor_id = :actorId
                       AND receipt.command_type = 'POLICY_CREATE_DRAFT'
                       AND receipt.idempotency_key_hash = :idempotencyKeyHash
                ), next_version AS MATERIALIZED (
                    SELECT COALESCE(MAX(policy.version_number), 0) + 1 AS value
                      FROM push_evaluator_quality_policy_versions policy
                      CROSS JOIN authority
                     WHERE policy.project_id = :projectId
                       AND policy.evaluator_code = :evaluatorCode
                    HAVING NOT EXISTS (SELECT 1 FROM existing)
                ), inserted_policy AS (
                    INSERT INTO push_evaluator_quality_policy_versions (
                        id, project_id, evaluator_code, version_number,
                        status, task_type, risk_mode, primary_metric,
                        policy_json, content_hash, author_id, created_at
                    )
                    SELECT :id, :projectId, :evaluatorCode, next_version.value,
                           'DRAFT', :taskType, :riskMode, :primaryMetric,
                           :policyJson, :contentHash, :actorId, :now
                      FROM next_version
                    RETURNING %s
                ), inserted_receipt AS (
                    INSERT INTO push_evaluator_quality_command_receipts (
                        id, project_id, actor_id, command_type,
                        idempotency_key_hash, request_hash, resource_id,
                        response_json, correlation_id, created_at
                    )
                    SELECT gen_random_uuid(), :projectId, :actorId,
                           'POLICY_CREATE_DRAFT', :idempotencyKeyHash,
                           :requestHash, inserted_policy.id,
                           jsonb_build_object(
                               'policyId', inserted_policy.id,
                               'version', inserted_policy.version_number
                           ), :correlationId, :now
                      FROM inserted_policy
                    RETURNING resource_id
                ), effective AS (
                    SELECT inserted_policy.* FROM inserted_policy
                    CROSS JOIN inserted_receipt
                    UNION ALL
                    SELECT policy.*
                      FROM existing
                      JOIN push_evaluator_quality_policy_versions policy
                        ON policy.id = existing.resource_id
                     WHERE existing.request_hash = :requestHash
                )
                SELECT %s FROM effective LIMIT 1
                """.formatted(COLUMNS, COLUMNS))
            .bind("id", command.id())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("taskType", command.taskType().name())
            .bind("riskMode", command.riskMode().name())
            .bind("primaryMetric", command.primaryMetric().name())
            .bind("policyJson", Json.of(command.policy().toString()))
            .bind("contentHash", command.contentHash())
            .bind("actorId", command.actorId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("requestHash", command.requestHash())
            .bind("correlationId", command.correlationId())
            .bind("now", command.now().atOffset(ZoneOffset.UTC))
            .map((row, metadata) -> policy(row))
            .one();
    }

    @Override
    public Mono<StoredPolicy> publish(
        UUID projectId,
        String evaluatorCode,
        long version,
        String expectedContentHash,
        String actorId,
        String idempotencyKeyHash,
        String requestHash,
        UUID correlationId,
        Instant now
    ) {
        return database.sql("""
                WITH authority AS MATERIALIZED (
                    SELECT pg_advisory_xact_lock(hashtextextended(
                        'push-evaluator-quality-policy:'
                        || :projectId::TEXT || ':' || :evaluatorCode,
                        737
                    ))
                ), existing AS MATERIALIZED (
                    SELECT receipt.resource_id, receipt.request_hash
                      FROM push_evaluator_quality_command_receipts receipt
                      CROSS JOIN authority
                     WHERE receipt.project_id = :projectId
                       AND receipt.actor_id = :actorId
                       AND receipt.command_type = 'POLICY_PUBLISH'
                       AND receipt.idempotency_key_hash = :idempotencyKeyHash
                ), target AS MATERIALIZED (
                    SELECT policy.*
                      FROM push_evaluator_quality_policy_versions policy
                      CROSS JOIN authority
                     WHERE policy.project_id = :projectId
                       AND policy.evaluator_code = :evaluatorCode
                       AND policy.version_number = :version
                       AND policy.content_hash = :expectedContentHash
                     FOR UPDATE OF policy
                ), retired AS (
                    UPDATE push_evaluator_quality_policy_versions policy
                       SET status = 'RETIRED', retired_at = :now
                      FROM target
                     WHERE policy.project_id = :projectId
                       AND policy.evaluator_code = :evaluatorCode
                       AND policy.status = 'PUBLISHED'
                       AND policy.id <> target.id
                       AND target.status = 'DRAFT'
                       AND NOT EXISTS (SELECT 1 FROM existing)
                    RETURNING policy.id
                ), published AS (
                    UPDATE push_evaluator_quality_policy_versions policy
                       SET status = 'PUBLISHED', published_at = :now
                      FROM target
                     WHERE policy.id = target.id
                       AND target.status = 'DRAFT'
                       AND NOT EXISTS (SELECT 1 FROM existing)
                       AND (SELECT COUNT(*) FROM retired) >= 0
                    RETURNING %s
                ), already_published AS (
                    SELECT %s
                      FROM target
                     WHERE target.status = 'PUBLISHED'
                       AND NOT EXISTS (SELECT 1 FROM existing)
                ), newly_effective AS (
                    SELECT * FROM published
                    UNION ALL
                    SELECT * FROM already_published
                ), inserted_receipt AS (
                    INSERT INTO push_evaluator_quality_command_receipts (
                        id, project_id, actor_id, command_type,
                        idempotency_key_hash, request_hash, resource_id,
                        response_json, correlation_id, created_at
                    )
                    SELECT gen_random_uuid(), :projectId, :actorId,
                           'POLICY_PUBLISH', :idempotencyKeyHash,
                           :requestHash, newly_effective.id,
                           jsonb_build_object(
                               'policyId', newly_effective.id,
                               'version', newly_effective.version_number,
                               'status', newly_effective.status
                           ), :correlationId, :now
                      FROM newly_effective
                    RETURNING resource_id
                ), effective AS (
                    SELECT newly_effective.* FROM newly_effective
                    CROSS JOIN inserted_receipt
                    UNION ALL
                    SELECT policy.*
                      FROM existing
                      JOIN push_evaluator_quality_policy_versions policy
                        ON policy.id = existing.resource_id
                     WHERE existing.request_hash = :requestHash
                )
                SELECT %s FROM effective LIMIT 1
                """.formatted(POLICY_COLUMNS, COLUMNS, COLUMNS))
            .bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode)
            .bind("version", version)
            .bind("expectedContentHash", expectedContentHash)
            .bind("actorId", actorId)
            .bind("idempotencyKeyHash", idempotencyKeyHash)
            .bind("requestHash", requestHash)
            .bind("correlationId", correlationId)
            .bind("now", now.atOffset(ZoneOffset.UTC))
            .map((row, metadata) -> policy(row))
            .one();
    }

    @Override
    public Mono<RecommendedPolicyPublication> publishRecommended(
        PublishRecommendedPolicies command
    ) {
        Objects.requireNonNull(command, "command");
        if (transactions == null) {
            return Mono.error(new IllegalStateException(
                "bulk policy publication requires a transaction manager"
            ));
        }
        List<RecommendedPolicyMutation> mutations = command.mutations().stream()
            .sorted(Comparator.comparing(
                RecommendedPolicyMutation::evaluatorCode
            ))
            .toList();
        Set<String> codes = new HashSet<>();
        if (mutations.stream().anyMatch(value -> value == null
            || !codes.add(value.evaluatorCode()))) {
            return Mono.error(new IllegalArgumentException(
                "recommended policy mutations must have unique evaluator codes"
            ));
        }

        Mono<RecommendedPolicyPublication> work = receipt(command)
            .flatMap(receipt -> {
                if (!receipt.requestHash().equals(command.requestHash())) {
                    return Mono.error(conflict(
                        "GOLDEN_POLICY_IDEMPOTENCY_KEY_REUSED_WITH_DIFFERENT_SET"
                    ));
                }
                return executeMutations(command, mutations, true);
            })
            .switchIfEmpty(Mono.defer(() ->
                acquireLocks(command.projectId(), mutations)
                    .then(verifyExpectedPublished(command.projectId(), mutations))
                    .then(executeMutations(command, mutations, false))
                    .flatMap(result -> insertReceipt(command, result)
                        .thenReturn(result))
            ));
        return transactions.transactional(work);
    }

    private Mono<RecommendedPolicyPublication> executeMutations(
        PublishRecommendedPolicies command,
        List<RecommendedPolicyMutation> mutations,
        boolean replay
    ) {
        return Flux.fromIterable(mutations)
            .concatMap(mutation -> createDraft(new CreateDraft(
                    mutation.id(), command.projectId(),
                    mutation.evaluatorCode(), mutation.taskType(),
                    mutation.riskMode(), mutation.primaryMetric(),
                    mutation.policy(), mutation.contentHash(),
                    command.actorId(), mutation.createIdempotencyKeyHash(),
                    mutation.contentHash(), command.correlationId(),
                    command.now()
                ))
                .switchIfEmpty(Mono.error(conflict(
                    "GOLDEN_RECOMMENDED_POLICY_DRAFT_CONFLICT"
                )))
                .flatMap(draft -> publish(
                    command.projectId(), mutation.evaluatorCode(),
                    draft.version(), mutation.contentHash(),
                    command.actorId(), mutation.publishIdempotencyKeyHash(),
                    mutation.publishRequestHash(), command.correlationId(),
                    command.now()
                ))
                .switchIfEmpty(Mono.error(conflict(
                    "GOLDEN_RECOMMENDED_POLICY_PUBLISH_CONFLICT"
                ))))
            .collectList()
            .map(values -> new RecommendedPolicyPublication(values, replay));
    }

    private Mono<Void> acquireLocks(
        UUID projectId,
        List<RecommendedPolicyMutation> mutations
    ) {
        return Flux.fromIterable(mutations)
            .concatMap(mutation -> database.sql("""
                    SELECT pg_advisory_xact_lock(hashtextextended(
                        'push-evaluator-quality-policy:'
                        || :projectId::TEXT || ':' || :evaluatorCode,
                        737
                    ))
                    """)
                .bind("projectId", projectId)
                .bind("evaluatorCode", mutation.evaluatorCode())
                .fetch().rowsUpdated())
            .then();
    }

    private Mono<Void> verifyExpectedPublished(
        UUID projectId,
        List<RecommendedPolicyMutation> mutations
    ) {
        return Flux.fromIterable(mutations)
            .concatMap(mutation -> expectedPublishedMatches(
                projectId, mutation
            ).flatMap(matches -> matches
                ? Mono.empty()
                : Mono.error(conflict(
                    "GOLDEN_RECOMMENDED_POLICY_CURRENT_VERSION_CHANGED"
                ))))
            .then();
    }

    private Mono<Boolean> expectedPublishedMatches(
        UUID projectId,
        RecommendedPolicyMutation mutation
    ) {
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
            SELECT CASE
                     WHEN :expectedPolicyId::UUID IS NULL THEN NOT EXISTS (
                         SELECT 1
                           FROM push_evaluator_quality_policy_versions policy
                          WHERE policy.project_id = :projectId
                            AND policy.evaluator_code = :evaluatorCode
                            AND policy.status = 'PUBLISHED'
                     )
                     ELSE EXISTS (
                         SELECT 1
                           FROM push_evaluator_quality_policy_versions policy
                          WHERE policy.project_id = :projectId
                            AND policy.evaluator_code = :evaluatorCode
                            AND policy.status = 'PUBLISHED'
                            AND policy.id = :expectedPolicyId
                            AND policy.content_hash = :expectedContentHash
                     )
                   END AS matches
            """)
            .bind("projectId", projectId)
            .bind("evaluatorCode", mutation.evaluatorCode());
        if (mutation.expectedPublishedPolicyId() == null) {
            statement = statement
                .bindNull("expectedPolicyId", UUID.class)
                .bindNull("expectedContentHash", String.class);
        } else {
            statement = statement
                .bind("expectedPolicyId", mutation.expectedPublishedPolicyId())
                .bind("expectedContentHash",
                    mutation.expectedPublishedContentHash());
        }
        return statement.map((row, ignored) -> Boolean.TRUE.equals(
            row.get("matches", Boolean.class)
        )).one();
    }

    private Mono<Receipt> receipt(PublishRecommendedPolicies command) {
        return database.sql("""
                SELECT request_hash
                  FROM push_evaluator_quality_command_receipts
                 WHERE project_id = :projectId
                   AND actor_id = :actorId
                   AND command_type = 'GOLDEN_POLICY_PUBLISH_RECOMMENDED'
                   AND idempotency_key_hash = :idempotencyKeyHash
                """)
            .bind("projectId", command.projectId())
            .bind("actorId", command.actorId())
            .bind("idempotencyKeyHash", command.commandIdempotencyKeyHash())
            .map((row, ignored) -> new Receipt(required(
                row, "request_hash", String.class
            )))
            .one();
    }

    private Mono<Void> insertReceipt(
        PublishRecommendedPolicies command,
        RecommendedPolicyPublication result
    ) {
        return database.sql("""
                INSERT INTO push_evaluator_quality_command_receipts (
                    id, project_id, actor_id, command_type,
                    idempotency_key_hash, request_hash, resource_id,
                    response_json, correlation_id, created_at
                ) VALUES (
                    gen_random_uuid(), :projectId, :actorId,
                    'GOLDEN_POLICY_PUBLISH_RECOMMENDED',
                    :idempotencyKeyHash, :requestHash, :resourceId,
                    jsonb_build_object(
                        'publishedPolicyCount', :publishedPolicyCount,
                        'requestHash', :requestHash
                    ), :correlationId, :now
                )
                """)
            .bind("projectId", command.projectId())
            .bind("actorId", command.actorId())
            .bind("idempotencyKeyHash", command.commandIdempotencyKeyHash())
            .bind("requestHash", command.requestHash())
            .bind("resourceId", command.receiptId())
            .bind("publishedPolicyCount", result.policies().size())
            .bind("correlationId", command.correlationId())
            .bind("now", command.now().atOffset(ZoneOffset.UTC))
            .fetch().rowsUpdated()
            .filter(count -> count == 1)
            .switchIfEmpty(Mono.error(conflict(
                "GOLDEN_POLICY_COMMAND_RECEIPT_CONFLICT"
            )))
            .then();
    }

    private static PushQualityFailure conflict(String code) {
        return new PushQualityFailure(CONFLICT, code);
    }

    private record Receipt(String requestHash) {
    }

    private StoredPolicy policy(Row row) {
        return new StoredPolicy(
            required(row, "id", UUID.class),
            required(row, "project_id", UUID.class),
            required(row, "evaluator_code", String.class),
            required(row, "version_number", Long.class),
            PolicyStatus.valueOf(required(row, "status", String.class)),
            TaskType.valueOf(required(row, "task_type", String.class)),
            RiskMode.valueOf(required(row, "risk_mode", String.class)),
            MetricCode.valueOf(required(row, "primary_metric", String.class)),
            json.read(required(row, "policy_json", Json.class), "policy_json"),
            required(row, "content_hash", String.class),
            required(row, "author_id", String.class),
            instant(row, "created_at"),
            nullableInstant(row, "published_at"),
            nullableInstant(row, "retired_at")
        );
    }

    private static Instant instant(Row row, String column) {
        return required(row, column, OffsetDateTime.class).toInstant();
    }

    private static Instant nullableInstant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        return Objects.requireNonNull(row.get(column, type), column);
    }
}
