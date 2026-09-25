package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.core.scheduler.Schedulers;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PostgresPushDatasetIndependentControlIsolationConcurrencyPostgresTest {

    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>(
            DockerImageName.parse("postgres:16-alpine")
        )
            .withDatabaseName("dataset_control_receipt_race")
            .withUsername("qa")
            .withPassword("qa");

    private static DatabaseClient database;
    private static PostgresPushDatasetIndependentControlIsolationRepository
        repository;

    @BeforeAll
    static void startDatabase() {
        POSTGRES.start();
        ConnectionFactory factory = ConnectionFactories.get(
            "r2dbc:postgresql://qa:qa@" + POSTGRES.getHost()
                + ":" + POSTGRES.getMappedPort(5432)
                + "/" + POSTGRES.getDatabaseName()
        );
        database = DatabaseClient.create(factory);
        repository = new PostgresPushDatasetIndependentControlIsolationRepository(
            database,
            new ObjectMapper().findAndRegisterModules(),
            new R2dbcTransactionManager(factory)
        );
        database.sql("""
                CREATE TABLE push_quality_dataset_control_isolation_receipts_v919 (
                    id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    dataset_id UUID NOT NULL,
                    revision_id UUID NOT NULL,
                    issued_by VARCHAR(255) NOT NULL,
                    idempotency_key_hash CHAR(64) NOT NULL,
                    request_fingerprint CHAR(64) NOT NULL,
                    CONSTRAINT uq_push_quality_dataset_control_isolation_scope_v919
                        UNIQUE (project_id, dataset_id, revision_id),
                    CONSTRAINT uq_push_quality_dataset_control_isolation_key_v919
                        UNIQUE (project_id, issued_by, idempotency_key_hash)
                )
                """)
            .then()
            .block(Duration.ofSeconds(10));
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    void concurrentSameRequestRetriesWithFreshSnapshotAndReturnsReplay() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID revisionId = UUID.randomUUID();
        UUID issuerRequestA = UUID.randomUUID();
        UUID issuerRequestB = UUID.randomUUID();
        String issuedBy = "same-issuer";
        String keyHash = "a".repeat(64);
        String fingerprint = "b".repeat(64);
        AtomicInteger emptyLookups = new AtomicInteger();
        Sinks.One<Void> bothInitialLookupsDone = Sinks.one();

        Mono<String> requestA = issueOrReplay(
            projectId, datasetId, revisionId, issuerRequestA, issuedBy,
            keyHash, fingerprint, emptyLookups, bothInitialLookupsDone
        );
        Mono<String> requestB = issueOrReplay(
            projectId, datasetId, revisionId, issuerRequestB, issuedBy,
            keyHash, fingerprint, emptyLookups, bothInitialLookupsDone
        );

        var results = Mono.zip(
                requestA.subscribeOn(Schedulers.parallel()),
                requestB.subscribeOn(Schedulers.parallel())
            )
            .block(Duration.ofSeconds(20));

        assertThat(results).isNotNull();
        assertThat(java.util.List.of(results.getT1(), results.getT2()))
            .containsExactlyInAnyOrder("ISSUED", "REPLAYED");
        Long stored = database.sql("""
                SELECT count(*) AS receipt_count
                  FROM push_quality_dataset_control_isolation_receipts_v919
                 WHERE project_id = :projectId
                   AND dataset_id = :datasetId
                   AND revision_id = :revisionId
                """)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .bind("revisionId", revisionId)
            .map((row, metadata) -> row.get("receipt_count", Long.class))
            .one()
            .block(Duration.ofSeconds(10));
        assertThat(stored).isEqualTo(1L);
    }

    private Mono<String> issueOrReplay(
        UUID projectId,
        UUID datasetId,
        UUID revisionId,
        UUID receiptId,
        String issuedBy,
        String keyHash,
        String fingerprint,
        AtomicInteger emptyLookups,
        Sinks.One<Void> bothInitialLookupsDone
    ) {
        return repository.inProjectIsolationTransaction(projectId, () ->
            database.sql("""
                    SELECT id
                      FROM push_quality_dataset_control_isolation_receipts_v919
                     WHERE project_id = :projectId
                       AND issued_by = :issuedBy
                       AND idempotency_key_hash = :keyHash
                    """)
                .bind("projectId", projectId)
                .bind("issuedBy", issuedBy)
                .bind("keyHash", keyHash)
                .map((row, metadata) -> row.get("id", UUID.class))
                .one()
                .map(ignored -> "REPLAYED")
                .switchIfEmpty(Mono.defer(() -> {
                    if (emptyLookups.incrementAndGet() == 2) {
                        bothInitialLookupsDone.tryEmitEmpty();
                    }
                    return bothInitialLookupsDone.asMono()
                        .then(database.sql("""
                            INSERT INTO
                              push_quality_dataset_control_isolation_receipts_v919 (
                                id, project_id, dataset_id, revision_id,
                                issued_by, idempotency_key_hash,
                                request_fingerprint
                              ) VALUES (
                                :id, :projectId, :datasetId, :revisionId,
                                :issuedBy, :keyHash, :fingerprint
                              )
                            """)
                            .bind("id", receiptId)
                            .bind("projectId", projectId)
                            .bind("datasetId", datasetId)
                            .bind("revisionId", revisionId)
                            .bind("issuedBy", issuedBy)
                            .bind("keyHash", keyHash)
                            .bind("fingerprint", fingerprint)
                            .fetch()
                            .rowsUpdated())
                        .thenReturn("ISSUED");
                }))
        );
    }
}
