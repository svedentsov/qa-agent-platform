package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application
        .PushProfilePreviewArtifactPort.PreviewArtifactCoordinate;
import com.svedentsov.qa.pushquality.application
        .PushProfilePreviewArtifactPort.StoredPreviewArtifact;
import com.svedentsov.qa.pushquality.application.PushProfilePreviewPort;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.PushQualityFailure
        .FailureKind;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .PreviewMode;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .ProfilePreview;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;

/** PostgreSQL lifecycle, idempotency and rate-limit owner for previews. */
@Repository
public class PostgresPushProfilePreviewRepository
        implements PushProfilePreviewPort {

    private static final int PRIVATE_REQUESTS_PER_HOUR = 20;
    private static final int SYNTHETIC_REQUESTS_PER_HOUR = 120;
    private static final String COLUMNS = """
            preview.id, preview.project_id, preview.draft_id,
            preview.draft_revision, preview.profile_family_id,
            preview.preview_mode, preview.status, preview.catalog_version,
            preview.synthetic_example_id, preview.artifact_id,
            preview.artifact_locator, preview.input_sha256,
            preview.input_bytes, preview.expires_at,
            preview.input_deleted_at, preview.result_json,
            preview.failure_code, preview.idempotency_key_hash,
            preview.request_fingerprint, preview.requested_by,
            preview.requested_at, preview.completed_at
            """;

    private final DatabaseClient database;
    private final ObjectMapper objectMapper;
    private final TransactionalOperator transactions;

    public PostgresPushProfilePreviewRepository(
            DatabaseClient database,
            ObjectMapper objectMapper,
            ReactiveTransactionManager transactionManager
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.objectMapper = Objects.requireNonNull(
                objectMapper,
                "objectMapper"
        );
        this.transactions = TransactionalOperator.create(
                Objects.requireNonNull(
                        transactionManager,
                        "transactionManager"
                )
        );
    }

    @Override
    public Mono<PreviewReservation> reserve(StartPreviewCommand command) {
        Mono<PreviewReservation> operation = findByIdempotency(command)
                .flatMap(existing -> sameRequest(existing, command))
                .switchIfEmpty(Mono.defer(() -> lockRateScope(command)
                        .then(findByIdempotency(command)
                                .flatMap(existing -> sameRequest(
                                        existing,
                                        command
                                )))
                        .switchIfEmpty(lockDraft(command)
                                .switchIfEmpty(Mono.error(
                                        new PushQualityFailure(
                                                FailureKind
                                                        .PRECONDITION_FAILED,
                                                "DRAFT_VERSION_CONFLICT"
                                        )
                                ))
                                .then(enforceRateLimit(command))
                                .then(insert(command))
                                .flatMap(inserted -> inserted == 1
                                        ? Mono.just(new PreviewReservation(
                                        command.previewId(),
                                        true,
                                        LifecycleStatus.PROCESSING,
                                        null
                                ))
                                        : findByIdempotency(command)
                                        .flatMap(existing -> sameRequest(
                                                existing,
                                                command
                                        ))))));
        return transactions.transactional(operation);
    }

    @Override
    public Mono<ProfilePreview> complete(
            CompletePreviewCommand command
    ) {
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                        UPDATE push_profile_preview_requests
                           SET status = 'COMPLETED',
                               result_json = :result,
                               input_deleted_at = :inputDeletedAt,
                               completed_at = :completedAt
                         WHERE id = :previewId
                           AND project_id = :projectId
                           AND status = 'PROCESSING'
                        """)
                .bind("result", json(command.result()))
                .bind("completedAt", timestamp(command.completedAt()))
                .bind("previewId", command.previewId())
                .bind("projectId", command.projectId());
        statement = bindNullable(
                statement,
                "inputDeletedAt",
                command.inputDeletedAt() == null
                        ? null
                        : timestamp(command.inputDeletedAt()),
                OffsetDateTime.class
        );
        return statement.fetch()
                .rowsUpdated()
                .filter(updated -> updated == 1)
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                        FailureKind.CONFLICT,
                        "PREVIEW_LIFECYCLE_CONFLICT"
                )))
                .thenReturn(command.result());
    }

    @Override
    public Mono<Void> fail(FailPreviewCommand command) {
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                        UPDATE push_profile_preview_requests
                           SET status = 'FAILED',
                               failure_code = :failureCode,
                               input_deleted_at = :inputDeletedAt,
                               completed_at = :failedAt
                         WHERE id = :previewId
                           AND project_id = :projectId
                           AND status = 'PROCESSING'
                        """)
                .bind("failureCode", command.failureCode())
                .bind("failedAt", timestamp(command.failedAt()))
                .bind("previewId", command.previewId())
                .bind("projectId", command.projectId());
        statement = bindNullable(
                statement,
                "inputDeletedAt",
                command.inputDeletedAt() == null
                        ? null
                        : timestamp(command.inputDeletedAt()),
                OffsetDateTime.class
        );
        return statement.fetch().rowsUpdated().then();
    }

    @Override
    public Flux<ExpiredPreviewArtifact> findExpired(
            Instant now,
            int limit
    ) {
        if (limit < 1 || limit > 500) {
            return Flux.error(new IllegalArgumentException(
                    "Preview cleanup limit must be within [1, 500]"
            ));
        }
        return database.sql("""
                        SELECT %s
                          FROM push_profile_preview_requests preview
                         WHERE preview.preview_mode = 'PRIVATE'
                           AND preview.input_deleted_at IS NULL
                           AND preview.expires_at <= :now
                         ORDER BY preview.expires_at, preview.id
                         LIMIT :limit
                        """.formatted(COLUMNS))
                .bind("now", timestamp(now))
                .bind("limit", limit)
                .map((row, metadata) -> expired(row))
                .all();
    }

    @Override
    public Mono<Void> markExpired(
            UUID previewId,
            Instant deletedAt
    ) {
        return database.sql("""
                        UPDATE push_profile_preview_requests
                           SET status = 'EXPIRED',
                               failure_code = 'PRIVATE_INPUT_EXPIRED',
                               input_deleted_at = :deletedAt,
                               completed_at = COALESCE(
                                   completed_at,
                                   :deletedAt
                               )
                         WHERE id = :previewId
                           AND preview_mode = 'PRIVATE'
                           AND input_deleted_at IS NULL
                        """)
                .bind("deletedAt", timestamp(deletedAt))
                .bind("previewId", previewId)
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<PreviewRow> findByIdempotency(
            StartPreviewCommand command
    ) {
        return database.sql("""
                        SELECT %s
                          FROM push_profile_preview_requests preview
                         WHERE preview.project_id = :projectId
                           AND preview.idempotency_key_hash = :keyHash
                        """.formatted(COLUMNS))
                .bind("projectId", command.projectId())
                .bind("keyHash", command.idempotencyKeyHash())
                .map((row, metadata) -> previewRow(row))
                .one();
    }

    private Mono<PreviewReservation> sameRequest(
            PreviewRow existing,
            StartPreviewCommand command
    ) {
        if (!existing.requestFingerprint().equals(
                command.requestFingerprint()
        )) {
            return Mono.error(new PushQualityFailure(
                    FailureKind.CONFLICT,
                    "IDEMPOTENCY_KEY_REUSED_WITH_DIFFERENT_PAYLOAD"
            ));
        }
        if (existing.status() == LifecycleStatus.COMPLETED) {
            return Mono.just(new PreviewReservation(
                    existing.id(),
                    false,
                    existing.status(),
                    requiredResult(existing)
            ));
        }
        String reason = existing.status() == LifecycleStatus.PROCESSING
                ? "PREVIEW_REQUEST_IN_PROGRESS"
                : "PREVIEW_REQUEST_ALREADY_TERMINATED";
        return Mono.error(new PushQualityFailure(
                FailureKind.CONFLICT,
                reason
        ));
    }

    private Mono<Void> lockRateScope(StartPreviewCommand command) {
        String key = command.projectId() + "|" + command.actorId()
                + "|" + command.mode();
        return database.sql("""
                        SELECT pg_advisory_xact_lock(
                            hashtextextended(:lockKey, 0)
                        ) AS locked
                        """)
                .bind("lockKey", key)
                .map((row, metadata) -> Boolean.TRUE)
                .one()
                .then();
    }

    private Mono<Long> lockDraft(StartPreviewCommand command) {
        return database.sql("""
                        SELECT revision
                          FROM push_evaluation_profile_drafts
                         WHERE project_id = :projectId
                           AND id = :draftId
                           AND profile_family_id = :profileFamilyId
                           AND status = 'DRAFT'
                           AND revision = :draftRevision
                         FOR UPDATE
                        """)
                .bind("projectId", command.projectId())
                .bind("draftId", command.draftId())
                .bind("profileFamilyId", command.profileFamilyId())
                .bind("draftRevision", command.draftRevision())
                .map((row, metadata) -> requiredLong(row, "revision"))
                .one();
    }

    private Mono<Void> enforceRateLimit(StartPreviewCommand command) {
        int maximum = command.mode() == PreviewMode.PRIVATE
                ? PRIVATE_REQUESTS_PER_HOUR
                : SYNTHETIC_REQUESTS_PER_HOUR;
        return database.sql("""
                        SELECT count(*) AS value
                          FROM push_profile_preview_requests
                         WHERE project_id = :projectId
                           AND requested_by = :actorId
                           AND preview_mode = :mode
                           AND requested_at >= :windowStart
                        """)
                .bind("projectId", command.projectId())
                .bind("actorId", command.actorId())
                .bind("mode", command.mode().name())
                .bind(
                        "windowStart",
                        timestamp(command.requestedAt().minusSeconds(3_600))
                )
                .map((row, metadata) -> requiredLong(row, "value"))
                .one()
                .flatMap(count -> count >= maximum
                        ? Mono.error(new PushQualityFailure(
                        FailureKind.TOO_MANY_REQUESTS,
                        "PROFILE_PREVIEW_RATE_LIMITED"
                ))
                        : Mono.empty());
    }

    private Mono<Long> insert(StartPreviewCommand command) {
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                        INSERT INTO push_profile_preview_requests (
                            id, project_id, draft_id, draft_revision,
                            profile_family_id, preview_mode, status,
                            catalog_version, synthetic_example_id,
                            artifact_id, artifact_locator, input_sha256,
                            input_bytes, expires_at, idempotency_key_hash,
                            request_fingerprint, requested_by, requested_at
                        ) VALUES (
                            :id, :projectId, :draftId, :draftRevision,
                            :profileFamilyId, :mode, 'PROCESSING',
                            :catalogVersion, :syntheticExampleId,
                            :artifactId, :artifactLocator, :inputSha256,
                            :inputBytes, :expiresAt, :keyHash,
                            :requestFingerprint, :actorId, :requestedAt
                        )
                        ON CONFLICT (project_id, idempotency_key_hash)
                        DO NOTHING
                        """)
                .bind("id", command.previewId())
                .bind("projectId", command.projectId())
                .bind("draftId", command.draftId())
                .bind("draftRevision", command.draftRevision())
                .bind("profileFamilyId", command.profileFamilyId())
                .bind("mode", command.mode().name())
                .bind("catalogVersion", command.catalogVersion())
                .bind("keyHash", command.idempotencyKeyHash())
                .bind("requestFingerprint", command.requestFingerprint())
                .bind("actorId", command.actorId())
                .bind("requestedAt", timestamp(command.requestedAt()));
        statement = bindNullable(
                statement,
                "syntheticExampleId",
                command.syntheticExampleId(),
                String.class
        );
        statement = bindNullable(
                statement,
                "artifactId",
                command.artifactCoordinate() == null
                        ? null
                        : command.artifactCoordinate().artifactId(),
                UUID.class
        );
        statement = bindNullable(
                statement,
                "artifactLocator",
                command.artifact() == null
                        ? null
                        : command.artifact().locator(),
                String.class
        );
        statement = bindNullable(
                statement,
                "inputSha256",
                command.artifact() == null
                        ? null
                        : command.artifact().plaintextSha256(),
                String.class
        );
        statement = bindNullable(
                statement,
                "inputBytes",
                command.artifact() == null
                        ? null
                        : command.artifact().plaintextBytes(),
                Integer.class
        );
        statement = bindNullable(
                statement,
                "expiresAt",
                command.expiresAt() == null
                        ? null
                        : timestamp(command.expiresAt()),
                OffsetDateTime.class
        );
        return statement.fetch().rowsUpdated();
    }

    private ProfilePreview requiredResult(PreviewRow row) {
        if (row.resultJson() == null) {
            throw new IllegalStateException(
                    "Completed preview result is unavailable"
            );
        }
        try {
            return objectMapper.readValue(
                    row.resultJson(),
                    ProfilePreview.class
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Stored preview result is invalid",
                    error
            );
        }
    }

    private PreviewRow previewRow(Row row) {
        Json result = row.get("result_json", Json.class);
        return new PreviewRow(
                requiredUuid(row, "id"),
                LifecycleStatus.valueOf(requiredText(row, "status")),
                requiredText(row, "request_fingerprint"),
                result == null ? null : result.asString()
        );
    }

    private ExpiredPreviewArtifact expired(Row row) {
        UUID previewId = requiredUuid(row, "id");
        UUID projectId = requiredUuid(row, "project_id");
        UUID draftId = requiredUuid(row, "draft_id");
        UUID artifactId = requiredUuid(row, "artifact_id");
        PreviewArtifactCoordinate coordinate =
                new PreviewArtifactCoordinate(
                        projectId,
                        draftId,
                        previewId,
                        artifactId
                );
        return new ExpiredPreviewArtifact(
                previewId,
                coordinate,
                new StoredPreviewArtifact(
                        requiredText(row, "artifact_locator"),
                        requiredText(row, "input_sha256"),
                        requiredInt(row, "input_bytes")
                ),
                requiredInstant(row, "expires_at")
        );
    }

    private Json json(Object value) {
        try {
            return Json.of(objectMapper.writeValueAsString(value));
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Cannot serialize safe profile preview result",
                    error
            );
        }
    }

    private static DatabaseClient.GenericExecuteSpec bindNullable(
            DatabaseClient.GenericExecuteSpec statement,
            String name,
            Object value,
            Class<?> type
    ) {
        return value == null
                ? statement.bindNull(name, type)
                : statement.bind(name, value);
    }

    private static UUID requiredUuid(Row row, String name) {
        return Objects.requireNonNull(row.get(name, UUID.class), name);
    }

    private static String requiredText(Row row, String name) {
        return Objects.requireNonNull(row.get(name, String.class), name);
    }

    private static long requiredLong(Row row, String name) {
        Number value = Objects.requireNonNull(row.get(name, Number.class), name);
        return value.longValue();
    }

    private static int requiredInt(Row row, String name) {
        Number value = Objects.requireNonNull(row.get(name, Number.class), name);
        return value.intValue();
    }

    private static Instant requiredInstant(Row row, String name) {
        OffsetDateTime value = Objects.requireNonNull(
                row.get(name, OffsetDateTime.class),
                name
        );
        return value.toInstant();
    }

    private static OffsetDateTime timestamp(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }

    private record PreviewRow(
            UUID id,
            LifecycleStatus status,
            String requestFingerprint,
            String resultJson
    ) {
    }
}
