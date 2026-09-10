package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushEvaluatorLlmSettingsPort;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.domain.PushLlmProvider;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.PRECONDITION_FAILED;

/**
 * PostgreSQL append-only implementation with serialized optimistic revisions.
 */
@Repository
public class PostgresPushEvaluatorLlmSettingsRepository
    implements PushEvaluatorLlmSettingsPort {

    private final DatabaseClient database;
    private final TransactionalOperator transactions;

    public PostgresPushEvaluatorLlmSettingsRepository(
        DatabaseClient database,
        ReactiveTransactionManager transactionManager
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.transactions = TransactionalOperator.create(
            Objects.requireNonNull(transactionManager, "transactionManager")
        );
    }

    @Override
    public Mono<SavedSettings> findProject(UUID projectId) {
        return database.sql("""
                SELECT project_id, NULL::varchar AS evaluator_code, revision,
                       TRUE AS active, provider, model_name, temperature,
                       created_by, created_at
                  FROM push_project_llm_setting_versions
                 WHERE project_id = :projectId
                 ORDER BY revision DESC
                 LIMIT 1
                """)
            .bind("projectId", Objects.requireNonNull(projectId, "projectId"))
            .map((row, metadata) -> saved(row))
            .one();
    }

    @Override
    public Mono<SavedSettings> findEvaluator(
        UUID projectId,
        String evaluatorCode
    ) {
        return database.sql("""
                SELECT project_id, evaluator_code, revision, active,
                       provider, model_name, temperature, created_by, created_at
                  FROM push_evaluator_llm_setting_versions
                 WHERE project_id = :projectId
                   AND evaluator_code = :evaluatorCode
                 ORDER BY revision DESC
                 LIMIT 1
                """)
            .bind("projectId", Objects.requireNonNull(projectId, "projectId"))
            .bind("evaluatorCode", required(evaluatorCode, "evaluatorCode", 120))
            .map((row, metadata) -> saved(row))
            .one();
    }

    @Override
    public Mono<SavedSettings> appendProject(
        UUID projectId,
        long expectedRevision,
        Values values,
        String actorId
    ) {
        UUID project = Objects.requireNonNull(projectId, "projectId");
        Values requested = Objects.requireNonNull(values, "values");
        String actor = required(actorId, "actorId", 255);
        return Mono.defer(() -> lockProject(project)
                .then(currentProjectRevision(project))
                .flatMap(current -> {
                    requireRevision(
                        current,
                        expectedRevision,
                        "PUSH_LLM_PROJECT_SETTINGS_REVISION_CONFLICT"
                    );
                    return database.sql("""
                            INSERT INTO push_project_llm_setting_versions(
                                project_id, revision, provider, model_name,
                                temperature, created_by)
                            VALUES(:projectId, :revision, :provider, :modelName,
                                :temperature, :actorId)
                            """)
                        .bind("projectId", project)
                        .bind("revision", Math.addExact(current, 1))
                        .bind("provider", requested.provider().name())
                        .bind("modelName", requested.modelName())
                        .bind("temperature", requested.temperature())
                        .bind("actorId", actor)
                        .fetch().rowsUpdated()
                        .flatMap(rows -> rows == 1
                            ? findProject(project)
                            : Mono.error(new IllegalStateException(
                            "Project LLM settings were not appended")));
                }))
            .as(transactions::transactional);
    }

    @Override
    public Mono<SavedSettings> appendEvaluator(
        UUID projectId,
        String evaluatorCode,
        long expectedRevision,
        Values values,
        boolean active,
        String actorId
    ) {
        UUID project = Objects.requireNonNull(projectId, "projectId");
        String evaluator = required(evaluatorCode, "evaluatorCode", 120);
        if (active != (values != null)) {
            return Mono.error(new IllegalArgumentException(
                "Evaluator LLM setting state is invalid"));
        }
        String actor = required(actorId, "actorId", 255);
        return Mono.defer(() -> lockEvaluator(project, evaluator)
                .then(currentEvaluatorRevision(project, evaluator))
                .flatMap(current -> {
                    requireRevision(
                        current,
                        expectedRevision,
                        "PUSH_LLM_EVALUATOR_SETTINGS_REVISION_CONFLICT"
                    );
                    DatabaseClient.GenericExecuteSpec insert = database.sql("""
                            INSERT INTO push_evaluator_llm_setting_versions(
                                project_id, evaluator_code, revision, active,
                                provider, model_name, temperature, created_by)
                            VALUES(:projectId, :evaluatorCode, :revision, :active,
                                :provider, :modelName, :temperature, :actorId)
                            """)
                        .bind("projectId", project)
                        .bind("evaluatorCode", evaluator)
                        .bind("revision", Math.addExact(current, 1))
                        .bind("active", active)
                        .bind("actorId", actor);
                    insert = active
                        ? insert.bind("provider", values.provider().name())
                        .bind("modelName", values.modelName())
                        .bind("temperature", values.temperature())
                        : insert.bindNull("provider", String.class)
                        .bindNull("modelName", String.class)
                        .bindNull("temperature", BigDecimal.class);
                    return insert.fetch().rowsUpdated()
                        .flatMap(rows -> rows == 1
                            ? findEvaluator(project, evaluator)
                            : Mono.error(new IllegalStateException(
                            "Evaluator LLM settings were not appended")));
                }))
            .as(transactions::transactional);
    }

    private Mono<Long> lockProject(UUID projectId) {
        return database.sql("""
                SELECT pg_advisory_xact_lock(hashtextextended(
                    'push-project-llm-setting:' || CAST(:projectId AS text), 812))
                """)
            .bind("projectId", projectId).map((row, metadata) -> 1L).one();
    }

    private Mono<Long> lockEvaluator(UUID projectId, String evaluatorCode) {
        return database.sql("""
                SELECT pg_advisory_xact_lock(hashtextextended(
                    'push-evaluator-llm-setting:' || CAST(:projectId AS text)
                        || ':' || :evaluatorCode, 812))
                """)
            .bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode)
            .map((row, metadata) -> 1L).one();
    }

    private Mono<Long> currentProjectRevision(UUID projectId) {
        return database.sql("""
                SELECT COALESCE(MAX(revision), 0) AS revision
                  FROM push_project_llm_setting_versions
                 WHERE project_id = :projectId
                """)
            .bind("projectId", projectId)
            .map((row, metadata) -> number(row, "revision"))
            .one();
    }

    private Mono<Long> currentEvaluatorRevision(
        UUID projectId,
        String evaluatorCode
    ) {
        return database.sql("""
                SELECT COALESCE(MAX(revision), 0) AS revision
                  FROM push_evaluator_llm_setting_versions
                 WHERE project_id = :projectId
                   AND evaluator_code = :evaluatorCode
                """)
            .bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode)
            .map((row, metadata) -> number(row, "revision"))
            .one();
    }

    private static SavedSettings saved(Row row) {
        boolean active = Boolean.TRUE.equals(row.get("active", Boolean.class));
        String provider = row.get("provider", String.class);
        Values values = active ? new Values(
            PushLlmProvider.valueOf(Objects.requireNonNull(provider, "provider")),
            Objects.requireNonNull(row.get("model_name", String.class)),
            Objects.requireNonNull(row.get("temperature", BigDecimal.class))
        ) : null;
        return new SavedSettings(
            Objects.requireNonNull(row.get("project_id", UUID.class)),
            row.get("evaluator_code", String.class),
            number(row, "revision"),
            active,
            values,
            Objects.requireNonNull(row.get("created_by", String.class)),
            Objects.requireNonNull(row.get("created_at", OffsetDateTime.class))
                .toInstant()
        );
    }

    private static long number(Row row, String name) {
        return new BigDecimal(Objects.requireNonNull(row.get(name)).toString())
            .longValueExact();
    }

    private static void requireRevision(
        long current,
        long expected,
        String code
    ) {
        if (expected < 0 || current != expected) {
            throw new PushQualityFailure(PRECONDITION_FAILED, code);
        }
    }

    private static String required(
        String value,
        String field,
        int maximum
    ) {
        if (value == null || value.isBlank()
            || value.trim().length() > maximum) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return value.trim();
    }
}
