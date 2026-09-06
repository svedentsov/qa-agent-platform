package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.*;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.security.MessageDigest;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.*;

/** Internal DB-only payload store; never opens, probes or reconstructs files. */
final class PushDatasetRunDatabaseArtifacts {
    static final int MAX_BYTES = 67_108_864;
    record Value(byte[] bytes, String sha256, String binding, boolean created) {
        Value { bytes = bytes.clone(); }
        @Override public byte[] bytes() { return bytes.clone(); }
    }
    record Head(UUID projectId, UUID runId, String key, Instant createdAt) { }
    private final DatabaseClient database;
    private final TransactionalOperator transactions;

    PushDatasetRunDatabaseArtifacts(DatabaseClient database) {
        this.database = Objects.requireNonNull(database);
        this.transactions = TransactionalOperator.create(new R2dbcTransactionManager(database.getConnectionFactory()));
    }

    Mono<Boolean> owns(UUID project, UUID run) {
        return database.sql("SELECT project_id FROM push_quality_dataset_run_artifact_scopes WHERE run_id=:run")
            .bind("run", Objects.requireNonNull(run))
            .map((row, ignored) -> row.get("project_id", UUID.class)).one()
            .map(owner -> {
                if (!owner.equals(project)) throw new IllegalArgumentException("DATASET_RUN_ARTIFACT_PROJECT_MISMATCH");
                return true;
            }).defaultIfEmpty(false);
    }

    Mono<Value> exactSource(UUID project, UUID run, byte[] bytes) {
        if (bytes == null || bytes.length == 0 || bytes.length > PushQualityStorageProperties.MAX_UPLOAD_BYTES)
            return Mono.error(new IllegalArgumentException("Immutable source size is invalid"));
        return transactions.transactional(registerScope(project,run)
            .then(put(project,run,"source",bytes,binding(project,run,"source"))));
    }

    /**
     * Replaces the committed source inside the caller's transaction. The caller
     * must hold the owning run row lock and commit the corresponding run snapshot
     * update in the same transaction. Deleting and inserting the immutable
     * artifact key is safe only as one PostgreSQL transaction.
     */
    Mono<Value> replaceSourceInCurrentTransaction(
        UUID project,
        UUID run,
        String expectedCurrentSha256,
        byte[] bytes
    ) {
        Objects.requireNonNull(expectedCurrentSha256, "expectedCurrentSha256");
        if (bytes == null || bytes.length == 0 || bytes.length > PushQualityStorageProperties.MAX_UPLOAD_BYTES) {
            return Mono.error(new IllegalArgumentException("Immutable source size is invalid"));
        }
        byte[] snapshot = bytes.clone();
        return read(project, run, "source")
            .flatMap(current -> {
                if (!expectedCurrentSha256.equals(current.sha256())) {
                    return Mono.error(new IllegalStateException(
                        "DATASET_RUN_SOURCE_IDENTITY_CONFLICT"
                    ));
                }
                return delete(project, run, "source")
                    .then(put(
                        project,
                        run,
                        "source",
                        snapshot,
                        binding(project, run, "source")
                    ));
            });
    }

    Mono<Void> registerScope(UUID project, UUID run) {
        // Both run_id and (project_id,run_id) are unique. Handle either index
        // winning a concurrent insert, then verify the immutable project owner.
        return database.sql("""
                INSERT INTO push_quality_dataset_run_artifact_scopes(project_id,run_id)
                VALUES (:project,:run) ON CONFLICT DO NOTHING
                """).bind("project", project).bind("run", run).fetch().rowsUpdated()
            .then(requireScope(project,run));
    }

    Mono<Value> put(UUID project, UUID run, String key, byte[] bytes, String binding) {
        requireKey(key);
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_BYTES)
            return Mono.error(new IllegalArgumentException("DATASET_RUN_ARTIFACT_SIZE_INVALID"));
        byte[] snapshot = bytes.clone();
        String digest = hash(snapshot);
        return requireScope(project, run).then(database.sql("""
                INSERT INTO push_quality_dataset_run_artifacts(project_id,run_id,artifact_key,payload,content_sha256,binding_sha256)
                VALUES (:project,:run,:key,:payload,:hash,:binding)
                ON CONFLICT (project_id,run_id,artifact_key) DO NOTHING
                """).bind("project",project).bind("run",run).bind("key",key).bind("payload",snapshot)
            .bind("hash",digest).bind("binding",binding).fetch().rowsUpdated())
            .flatMap(inserted -> read(project,run,key).map(value -> {
                if (!digest.equals(value.sha256()) || !binding.equals(value.binding())
                    || !MessageDigest.isEqual(snapshot,value.bytes()))
                    throw new IllegalStateException("DATASET_RUN_ARTIFACT_IDENTITY_CONFLICT");
                return new Value(value.bytes(), value.sha256(), value.binding(), inserted == 1L);
            }));
    }

    Mono<Value> read(UUID project, UUID run, String key) {
        return readIfPresent(project,run,key)
            .switchIfEmpty(Mono.error(new IllegalStateException("DATASET_RUN_ARTIFACT_MISSING_FROM_DATABASE")));
    }

    Mono<Value> readIfPresent(UUID project, UUID run, String key) {
        requireKey(key);
        return requireScope(project, run).then(database.sql("""
                SELECT payload,content_sha256,binding_sha256 FROM push_quality_dataset_run_artifacts
                 WHERE project_id=:project AND run_id=:run AND artifact_key=:key
                """).bind("project",project).bind("run",run).bind("key",key)
            .map((row,ignored) -> new Value(Objects.requireNonNull(row.get("payload",byte[].class)),
                row.get("content_sha256",String.class),row.get("binding_sha256",String.class),false)).one())
            .map(value -> {
                if (!hash(value.bytes()).equals(value.sha256())) throw new IllegalStateException("DATASET_RUN_ARTIFACT_HASH_DRIFT");
                if (!key.startsWith("semantic/") && !binding(project,run,key).equals(value.binding()))
                    throw new IllegalStateException("DATASET_RUN_ARTIFACT_BINDING_DRIFT");
                return value;
            });
    }

    Mono<Void> delete(UUID project, UUID run, String key) {
        requireKey(key);
        return requireScope(project,run).then(database.sql("""
                DELETE FROM push_quality_dataset_run_artifacts WHERE project_id=:project AND run_id=:run AND artifact_key=:key
                """).bind("project",project).bind("run",run).bind("key",key).fetch().rowsUpdated()).then();
    }

    Mono<Set<UUID>> promote(UUID project, UUID run, UUID lease, List<UUID> rows) {
        return transactions.transactional(Flux.fromIterable(rows).concatMap(row -> {
            String staged = "staging/" + lease + "/" + row;
            String target = "normalized/" + row;
            return read(project,run,staged).flatMap(value -> put(project,run,target,value.bytes(),binding(project,run,target)))
                .flatMap(written -> delete(project,run,staged).thenReturn(Map.entry(row,written.created())));
        }).filter(Map.Entry::getValue).map(Map.Entry::getKey).collectList().map(Set::copyOf));
    }

    Mono<ArtifactCleanupPage> deletePage(UUID project, UUID run, String prefix, int limit, DatabaseCleanupConfirmation proof) {
        Objects.requireNonNull(proof);
        if (limit < 1 || limit > 500) return Mono.error(new IllegalArgumentException("Invalid cleanup page size"));
        return requireScope(project,run).thenMany(database.sql("""
                SELECT artifact_key FROM push_quality_dataset_run_artifacts
                 WHERE project_id=:project AND run_id=:run AND starts_with(artifact_key,:prefix)
                 ORDER BY artifact_key LIMIT :limit
                """).bind("project",project).bind("run",run).bind("prefix",prefix).bind("limit",limit+1)
            .map((row,ignored) -> row.get("artifact_key",String.class)).all()).collectList()
            .flatMap(keys -> Flux.fromIterable(keys.subList(0,Math.min(limit,keys.size())))
                .concatMap(key -> delete(project,run,key)).then(Mono.just(new ArtifactCleanupPage(Math.min(limit,keys.size()),keys.size()<=limit))));
    }

    Mono<Boolean> empty(UUID project, UUID run) {
        return requireScope(project,run).then(database.sql("""
                SELECT NOT EXISTS (SELECT 1 FROM push_quality_dataset_run_artifacts WHERE project_id=:project AND run_id=:run) AS empty
                """).bind("project",project).bind("run",run).map((row,ignored)->row.get("empty",Boolean.class)).one());
    }

    Flux<Head> aged(String prefix, Instant before, int limit) {
        return database.sql("""
                SELECT project_id,run_id,artifact_key,created_at FROM push_quality_dataset_run_artifacts
                 WHERE starts_with(artifact_key,:prefix) AND created_at<=:before
                 ORDER BY project_id::text,run_id::text,artifact_key LIMIT :limit
                """).bind("prefix",prefix).bind("before",before.atOffset(java.time.ZoneOffset.UTC)).bind("limit",limit)
            .map((row,ignored)->new Head(row.get("project_id",UUID.class),row.get("run_id",UUID.class),
                row.get("artifact_key",String.class),Objects.requireNonNull(row.get("created_at",OffsetDateTime.class)).toInstant())).all();
    }

    Mono<Integer> deleteEphemeral(Instant before, int limit) {
        if (limit < 1 || limit > 500) return Mono.error(new IllegalArgumentException("Invalid export cleanup limit"));
        return aged("ephemeral/",before,limit).concatMap(head -> delete(head.projectId(),head.runId(),head.key()).thenReturn(1))
            .reduce(0,Integer::sum);
    }

    Flux<Head> orphans(boolean semantic, Instant before, String after, int limit) {
        // One row per staging lease, aged by its newest item; never expose a
        // partially active lease as an orphan. Both scans use SQL keyset limits.
        String rows = semantic ? """
            SELECT project_id,run_id,artifact_key,created_at,
                CASE WHEN starts_with(artifact_key,'semantic/batches/') THEN '3/' ELSE '4/' END
                    || split_part(artifact_key,'/',3) AS suffix
            FROM push_quality_dataset_run_artifacts WHERE starts_with(artifact_key,'semantic/')
            """ : """
            SELECT project_id,run_id,artifact_key,created_at,'0' AS suffix
            FROM push_quality_dataset_run_artifacts WHERE artifact_key='source'
            UNION ALL
            SELECT project_id,run_id,'staging/' || split_part(artifact_key,'/',2),max(created_at),
                '2/' || split_part(artifact_key,'/',2)
            FROM push_quality_dataset_run_artifacts WHERE starts_with(artifact_key,'staging/')
            GROUP BY project_id,run_id,split_part(artifact_key,'/',2)
            """;
        return database.sql("WITH candidates AS (" + rows + """
            ) SELECT project_id,run_id,artifact_key,created_at FROM candidates
            WHERE created_at<=:before AND (project_id::text || '/' || run_id::text || '/' || suffix) COLLATE "C" > :after
            ORDER BY (project_id::text || '/' || run_id::text || '/' || suffix) COLLATE "C" LIMIT :limit
            """).bind("before",before.atOffset(java.time.ZoneOffset.UTC)).bind("after",after == null ? "" : after).bind("limit",limit)
            .map((row,ignored)->new Head(row.get("project_id",UUID.class),row.get("run_id",UUID.class),
                row.get("artifact_key",String.class),Objects.requireNonNull(row.get("created_at",OffsetDateTime.class)).toInstant())).all();
    }

    private Mono<Void> requireScope(UUID project, UUID run) {
        return owns(project,run).filter(Boolean.TRUE::equals)
            .switchIfEmpty(Mono.error(new IllegalStateException("DATASET_RUN_DATABASE_SCOPE_REQUIRED"))).then();
    }
    static String binding(UUID project, UUID run, String key) {
        return hash((project + "/" + run + "/" + key).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    static String hash(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
    private static void requireKey(String key) {
        if (key == null || !key.matches("(?:source|normalized/[0-9a-f-]{36}|staging/[0-9a-f-]{36}/[0-9a-f-]{36}|(?:exports|ephemeral)/[0-9a-f-]{36}|semantic/(?:batches|results)/[0-9a-f-]{36})"))
            throw new IllegalArgumentException("DATASET_RUN_ARTIFACT_KEY_INVALID");
    }
}
