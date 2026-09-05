package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushEvaluatorReviewFeedbackPort;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorReviewFeedbackContracts.CreateReviewFeedbackCommand;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorReviewFeedbackContracts.CreateReviewFeedbackResult;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorReviewFeedbackContracts.EvaluatorLink;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorReviewFeedbackContracts.ReviewFeedback;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorReviewFeedbackContracts.ReviewerSentiment;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** PostgreSQL adapter for append-only evaluator reviewer feedback. */
@Repository
public class PostgresPushEvaluatorReviewFeedbackRepository
    implements PushEvaluatorReviewFeedbackPort {

    private static final String COLUMNS = """
        feedback.id, feedback.project_id, feedback.sentiment,
        feedback.push_title, feedback.push_description,
        feedback.reviewer_comment, feedback.proposed_title,
        feedback.proposed_description, feedback.reviewer_id,
        feedback.reviewer_name, feedback.source_name,
        feedback.source_observed_on, feedback.source_row_number,
        feedback.source_sha256, feedback.source_original_score,
        feedback.supersedes_feedback_id, feedback.idempotency_key_hash,
        feedback.request_fingerprint, feedback.created_at,
        string_agg(
            links.evaluator_code || '|' ||
            COALESCE(links.evaluator_version_id::TEXT, ''),
            E'\\n' ORDER BY links.evaluator_code
        ) AS evaluator_links
        """;

    private final DatabaseClient database;

    public PostgresPushEvaluatorReviewFeedbackRepository(
        DatabaseClient database
    ) {
        this.database = Objects.requireNonNull(database, "database");
    }

    @Override
    public Mono<CreateReviewFeedbackResult> create(
        CreateReviewFeedbackCommand command
    ) {
        DatabaseClient.GenericExecuteSpec insert = database.sql("""
                INSERT INTO push_evaluator_review_feedback (
                    id, project_id, sentiment, push_title,
                    push_description, reviewer_comment, proposed_title,
                    proposed_description, reviewer_id, reviewer_name,
                    source_name, source_observed_on, source_row_number,
                    source_sha256, source_original_score,
                    supersedes_feedback_id, idempotency_key_hash,
                    request_fingerprint, created_at
                ) VALUES (
                    :id, :projectId, :sentiment, :pushTitle,
                    :pushDescription, :reviewerComment, :proposedTitle,
                    :proposedDescription, :reviewerId, :reviewerName,
                    :sourceName, :sourceObservedOn, :sourceRowNumber,
                    :sourceSha256, :sourceOriginalScore,
                    :supersedesFeedbackId, :idempotencyKeyHash,
                    :requestFingerprint, :createdAt
                )
                ON CONFLICT DO NOTHING
                """)
            .bind("id", command.id())
            .bind("projectId", command.projectId())
            .bind("sentiment", command.sentiment().name())
            .bind("pushTitle", command.pushTitle())
            .bind("pushDescription", command.pushDescription())
            .bind("reviewerId", command.reviewerId())
            .bind("reviewerName", command.reviewerName())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("createdAt", OffsetDateTime.ofInstant(
                command.occurredAt(),
                ZoneOffset.UTC
            ));
        insert = bindNullable(
            insert,
            "reviewerComment",
            command.reviewerComment(),
            String.class
        );
        insert = bindNullable(
            insert,
            "proposedTitle",
            command.proposedTitle(),
            String.class
        );
        insert = bindNullable(
            insert,
            "proposedDescription",
            command.proposedDescription(),
            String.class
        );
        insert = bindNullable(
            insert,
            "sourceName",
            command.sourceName(),
            String.class
        );
        insert = bindNullable(
            insert,
            "sourceObservedOn",
            command.sourceObservedOn(),
            LocalDate.class
        );
        insert = bindNullable(
            insert,
            "sourceRowNumber",
            command.sourceRowNumber(),
            Integer.class
        );
        insert = bindNullable(
            insert,
            "sourceSha256",
            command.sourceSha256(),
            String.class
        );
        insert = bindNullable(
            insert,
            "sourceOriginalScore",
            command.sourceOriginalScore(),
            BigDecimal.class
        );
        insert = bindNullable(
            insert,
            "supersedesFeedbackId",
            command.supersedesFeedbackId(),
            UUID.class
        );
        return insert.fetch().rowsUpdated()
            .flatMap(rows -> rows == 1
                ? insertLinks(command)
                    .then(findById(command.projectId(), command.id()))
                    .map(value -> new CreateReviewFeedbackResult(value, true))
                : replay(command));
    }

    @Override
    public Flux<ReviewFeedback> listActive(
        UUID projectId,
        String evaluatorCode,
        Instant beforeCreatedAt,
        UUID beforeId,
        int limit
    ) {
        String cursorPredicate = beforeCreatedAt == null
            ? ""
            : " AND (feedback.created_at, feedback.id) "
                + "< (:beforeCreatedAt, :beforeId) ";
        DatabaseClient.GenericExecuteSpec query = database.sql("""
                SELECT %s
                  FROM push_evaluator_review_feedback feedback
                  JOIN push_evaluator_review_feedback_links links
                    ON links.feedback_id = feedback.id
                 WHERE feedback.project_id = :projectId
                   AND EXISTS (
                       SELECT 1
                         FROM push_evaluator_review_feedback_links selected
                        WHERE selected.feedback_id = feedback.id
                          AND selected.evaluator_code = :evaluatorCode
                   )
                   AND NOT EXISTS (
                       SELECT 1
                         FROM push_evaluator_review_feedback successor
                        WHERE successor.supersedes_feedback_id = feedback.id
                   )
                   %s
                 GROUP BY feedback.id
                 ORDER BY feedback.created_at DESC, feedback.id DESC
                 LIMIT :limit
                """.formatted(COLUMNS, cursorPredicate))
            .bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode)
            .bind("limit", limit);
        if (beforeCreatedAt != null) {
            query = query
                .bind("beforeCreatedAt", OffsetDateTime.ofInstant(
                    beforeCreatedAt,
                    ZoneOffset.UTC
                ))
                .bind("beforeId", beforeId);
        }
        return query.map((row, metadata) -> feedback(row)).all();
    }

    @Override
    public Mono<ReviewFeedback> findActive(
        UUID projectId,
        String evaluatorCode,
        UUID feedbackId
    ) {
        return database.sql("""
                SELECT %s
                  FROM push_evaluator_review_feedback feedback
                  JOIN push_evaluator_review_feedback_links links
                    ON links.feedback_id = feedback.id
                 WHERE feedback.project_id = :projectId
                   AND feedback.id = :feedbackId
                   AND EXISTS (
                       SELECT 1
                         FROM push_evaluator_review_feedback_links selected
                        WHERE selected.feedback_id = feedback.id
                          AND selected.evaluator_code = :evaluatorCode
                   )
                   AND NOT EXISTS (
                       SELECT 1
                         FROM push_evaluator_review_feedback successor
                        WHERE successor.supersedes_feedback_id = feedback.id
                   )
                 GROUP BY feedback.id
                """.formatted(COLUMNS))
            .bind("projectId", projectId)
            .bind("feedbackId", feedbackId)
            .bind("evaluatorCode", evaluatorCode)
            .map((row, metadata) -> feedback(row))
            .one();
    }

    private Mono<Void> insertLinks(CreateReviewFeedbackCommand command) {
        return Flux.fromIterable(command.evaluatorLinks())
            .concatMap(link -> {
                DatabaseClient.GenericExecuteSpec insert = database.sql("""
                        INSERT INTO push_evaluator_review_feedback_links (
                            feedback_id, evaluator_code,
                            evaluator_version_id, created_at
                        ) VALUES (
                            :feedbackId, :evaluatorCode,
                            :evaluatorVersionId, :createdAt
                        )
                        """)
                    .bind("feedbackId", command.id())
                    .bind("evaluatorCode", link.evaluatorCode())
                    .bind("createdAt", OffsetDateTime.ofInstant(
                        command.occurredAt(),
                        ZoneOffset.UTC
                    ));
                insert = bindNullable(
                    insert,
                    "evaluatorVersionId",
                    link.evaluatorVersionId(),
                    UUID.class
                );
                return insert.fetch().rowsUpdated();
            })
            .then();
    }

    private Mono<CreateReviewFeedbackResult> replay(
        CreateReviewFeedbackCommand command
    ) {
        return findByIdempotency(command)
            .switchIfEmpty(findBySource(command))
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                FailureKind.CONFLICT,
                command.supersedesFeedbackId() == null
                    ? "PUSH_EVALUATOR_FEEDBACK_CONFLICT"
                    : "PUSH_EVALUATOR_FEEDBACK_ALREADY_SUPERSEDED"
            )))
            .flatMap(existing -> {
                if (!existing.requestFingerprint().equals(
                    command.requestFingerprint()
                )) {
                    return Mono.error(new PushQualityFailure(
                        FailureKind.CONFLICT,
                        "PUSH_EVALUATOR_FEEDBACK_IDEMPOTENCY_CONFLICT"
                    ));
                }
                return findById(command.projectId(), existing.id())
                    .map(value -> new CreateReviewFeedbackResult(
                        value,
                        false
                    ));
            });
    }

    private Mono<StoredIdentity> findByIdempotency(
        CreateReviewFeedbackCommand command
    ) {
        return database.sql("""
                SELECT id, request_fingerprint
                  FROM push_evaluator_review_feedback
                 WHERE project_id = :projectId
                   AND reviewer_id = :reviewerId
                   AND idempotency_key_hash = :idempotencyKeyHash
                """)
            .bind("projectId", command.projectId())
            .bind("reviewerId", command.reviewerId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .map((row, metadata) -> new StoredIdentity(
                required(row, "id", UUID.class),
                required(row, "request_fingerprint", String.class)
            ))
            .one();
    }

    private Mono<StoredIdentity> findBySource(
        CreateReviewFeedbackCommand command
    ) {
        if (command.sourceSha256() == null) return Mono.empty();
        DatabaseClient.GenericExecuteSpec query = database.sql("""
                SELECT id, request_fingerprint
                  FROM push_evaluator_review_feedback
                 WHERE project_id = :projectId
                   AND source_sha256 = :sourceSha256
                   AND source_row_number = :sourceRowNumber
                   AND supersedes_feedback_id IS NOT DISTINCT FROM
                       :supersedesFeedbackId
                """)
            .bind("projectId", command.projectId())
            .bind("sourceSha256", command.sourceSha256())
            .bind("sourceRowNumber", command.sourceRowNumber());
        query = bindNullable(
            query,
            "supersedesFeedbackId",
            command.supersedesFeedbackId(),
            UUID.class
        );
        return query.map((row, metadata) -> new StoredIdentity(
                required(row, "id", UUID.class),
                required(row, "request_fingerprint", String.class)
            ))
            .one();
    }

    private Mono<ReviewFeedback> findById(UUID projectId, UUID feedbackId) {
        return database.sql("""
                SELECT %s
                  FROM push_evaluator_review_feedback feedback
                  JOIN push_evaluator_review_feedback_links links
                    ON links.feedback_id = feedback.id
                 WHERE feedback.project_id = :projectId
                   AND feedback.id = :feedbackId
                 GROUP BY feedback.id
                """.formatted(COLUMNS))
            .bind("projectId", projectId)
            .bind("feedbackId", feedbackId)
            .map((row, metadata) -> feedback(row))
            .one();
    }

    private static ReviewFeedback feedback(Row row) {
        return new ReviewFeedback(
            required(row, "id", UUID.class),
            required(row, "project_id", UUID.class),
            ReviewerSentiment.valueOf(required(
                row,
                "sentiment",
                String.class
            )),
            required(row, "push_title", String.class),
            required(row, "push_description", String.class),
            row.get("reviewer_comment", String.class),
            row.get("proposed_title", String.class),
            row.get("proposed_description", String.class),
            required(row, "reviewer_id", String.class),
            required(row, "reviewer_name", String.class),
            row.get("source_name", String.class),
            row.get("source_observed_on", LocalDate.class),
            row.get("source_row_number", Integer.class),
            row.get("source_sha256", String.class),
            row.get("source_original_score", BigDecimal.class),
            row.get("supersedes_feedback_id", UUID.class),
            links(required(row, "evaluator_links", String.class)),
            required(row, "created_at", OffsetDateTime.class).toInstant()
        );
    }

    private static List<EvaluatorLink> links(String stored) {
        return stored.lines()
            .map(value -> {
                int separator = value.indexOf('|');
                String code = separator < 0
                    ? value
                    : value.substring(0, separator);
                String version = separator < 0
                    ? ""
                    : value.substring(separator + 1);
                return new EvaluatorLink(
                    code,
                    version.isBlank() ? null : UUID.fromString(version)
                );
            })
            .toList();
    }

    private static <T> DatabaseClient.GenericExecuteSpec bindNullable(
        DatabaseClient.GenericExecuteSpec query,
        String name,
        T value,
        Class<T> type
    ) {
        return value == null
            ? query.bindNull(name, type)
            : query.bind(name, value);
    }

    private static <T> T required(Row row, String name, Class<T> type) {
        return Objects.requireNonNull(row.get(name, type), name);
    }

    private record StoredIdentity(UUID id, String requestFingerprint) {
    }
}
