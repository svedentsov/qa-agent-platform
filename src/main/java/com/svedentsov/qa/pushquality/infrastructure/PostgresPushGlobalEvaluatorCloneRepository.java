package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorClonePort;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorCloneContracts.CloneSource;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

@Repository
public class PostgresPushGlobalEvaluatorCloneRepository implements PushGlobalEvaluatorClonePort {
    private final DatabaseClient database;
    public PostgresPushGlobalEvaluatorCloneRepository(DatabaseClient database) { this.database = database; }

    @Override public Mono<Void> lockCommand(String actorId, String keyHash) {
        return database.sql("SELECT pg_advisory_xact_lock(hashtextextended(:lockKey, 0))")
            .bind("lockKey", "global-evaluator-clone:" + actorId + ":" + keyHash)
            .fetch().rowsUpdated().then();
    }

    @Override public Mono<StoredClone> findCommand(String actorId, String keyHash) {
        return database.sql("SELECT * FROM push_evaluator_clone_sources WHERE created_by=:actor AND idempotency_key_hash=:key")
            .bind("actor", actorId).bind("key", keyHash)
            .map((row, metadata) -> new StoredClone(source(row), row.get("request_fingerprint", String.class))).one();
    }

    @Override public Mono<CloneSource> findSource(String evaluatorCode) {
        return database.sql("SELECT * FROM push_evaluator_clone_sources WHERE evaluator_code=:code")
            .bind("code", evaluatorCode).map((row, metadata) -> source(row)).one();
    }

    @Override public Mono<CloneSource> save(CloneSource source, String keyHash, String requestFingerprint) {
        return database.sql("""
            INSERT INTO push_evaluator_clone_sources (
                evaluator_code, version_id, source_evaluator_code, source_version_id,
                source_version, source_content_digest, source_prompt_digest,
                created_by, created_at, idempotency_key_hash, request_fingerprint
            ) VALUES (:code,:versionId,:sourceCode,:sourceVersionId,:sourceVersion,
                :contentDigest,:promptDigest,:actor,:createdAt,:key,:fingerprint)
            """)
            .bind("code", source.evaluatorCode()).bind("versionId", source.versionId())
            .bind("sourceCode", source.sourceEvaluatorCode()).bind("sourceVersionId", source.sourceVersionId())
            .bind("sourceVersion", source.sourceVersion()).bind("contentDigest", source.sourceContentDigest())
            .bind("promptDigest", source.sourcePromptDigest()).bind("actor", source.createdBy())
            .bind("createdAt", source.createdAt().atOffset(ZoneOffset.UTC))
            .bind("key", keyHash).bind("fingerprint", requestFingerprint)
            .fetch().rowsUpdated().thenReturn(source);
    }

    private static CloneSource source(Row row) {
        return new CloneSource(row.get("evaluator_code", String.class), row.get("version_id", UUID.class),
            row.get("source_evaluator_code", String.class), row.get("source_version_id", UUID.class),
            row.get("source_version", Integer.class), row.get("source_content_digest", String.class),
            row.get("source_prompt_digest", String.class), row.get("created_by", String.class),
            row.get("created_at", OffsetDateTime.class).toInstant());
    }
}
