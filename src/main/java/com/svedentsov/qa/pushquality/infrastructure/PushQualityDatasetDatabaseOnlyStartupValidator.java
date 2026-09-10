package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.port.artifact
    .PushArtifactStorePort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Objects;

/**
 * Prevents production from serving a partially migrated dataset corpus.
 */
@Component
@Profile("production")
@Order(Ordered.HIGHEST_PRECEDENCE + 40)
public final class PushQualityDatasetDatabaseOnlyStartupValidator
    implements ApplicationRunner {

    private static final Logger LOGGER = LoggerFactory.getLogger(
        PushQualityDatasetDatabaseOnlyStartupValidator.class
    );
    private static final Duration VALIDATION_TIMEOUT = Duration.ofSeconds(30);
    private static final String COVERAGE_SQL = """
        WITH historical AS (
            SELECT count(*) FILTER (
                       WHERE fact_sha256 <> public.push_quality_golden_historical_source_fact_hash_v893(
                               source_item_id,
                               source_program_id,
                               project_id,
                               source_created_at,
                               source_recorded_at,
                               content_sha256,
                               normalized_sha256
                           )
                   ) AS invalid_count,
                   count(*) AS expected_count
              FROM push_quality_golden_historical_source_facts
        ), expected(
            artifact_kind,
            project_id,
            scope_id,
            artifact_id,
            expected_reference_sha256,
            expected_length
        ) AS (
            SELECT 'GOLDEN_DATASET_IMPORT', project_id,
                   golden_dataset_id, id, artifact_sha256,
                   artifact_size_bytes
              FROM push_quality_golden_dataset_imports
            UNION ALL
            SELECT 'GOLDEN_DATASET_SOURCE', project_id,
                   golden_dataset_id, id, content_sha256, NULL::BIGINT
              FROM push_quality_golden_dataset_source_items
            UNION ALL
            SELECT 'GOLDEN_EXECUTION_CANDIDATE', project_id,
                   golden_dataset_id, id, artifact_hash, NULL::BIGINT
              FROM push_quality_golden_execution_candidates
        ), artifact_coverage AS (
            SELECT count(*) FILTER (WHERE stored.artifact_id IS NULL
                                 OR stored.reference_sha256
                                    <> expected.expected_reference_sha256
                                 OR stored.content_sha256
                                    <> encode(digest(
                                        stored.payload, 'sha256'
                                    ), 'hex')
                                 OR (expected.expected_length IS NOT NULL
                                     AND stored.content_length
                                         <> expected.expected_length))
                       AS invalid_count,
                   count(*) AS expected_count
              FROM expected
              LEFT JOIN push_quality_dataset_artifacts stored
                ON stored.project_id = expected.project_id
               AND stored.artifact_kind = expected.artifact_kind
               AND stored.scope_id = expected.scope_id
               AND stored.artifact_id = expected.artifact_id
        )
        SELECT historical.invalid_count + artifact_coverage.invalid_count
                   AS invalid_count,
               historical.expected_count + artifact_coverage.expected_count
                   AS expected_count
          FROM historical
          CROSS JOIN artifact_coverage
        """;

    private record Coverage(long invalidCount, long expectedCount) {
    }

    private final DatabaseClient database;
    private final PushArtifactStorePort artifactStore;

    public PushQualityDatasetDatabaseOnlyStartupValidator(
        DatabaseClient database,
        PushArtifactStorePort artifactStore
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.artifactStore = Objects.requireNonNull(
            artifactStore, "artifactStore"
        );
    }

    @Override
    public void run(ApplicationArguments arguments) {
        if (!(artifactStore
            instanceof PostgresPushQualityDatasetArtifactStore)) {
            throw new IllegalStateException(
                "Production dataset artifacts must use PostgreSQL"
            );
        }
        Coverage coverage = database.sql(COVERAGE_SQL)
            .map((row, ignored) -> new Coverage(
                Objects.requireNonNull(
                    row.get("invalid_count", Long.class)
                ),
                Objects.requireNonNull(
                    row.get("expected_count", Long.class)
                )
            ))
            .one()
            .block(VALIDATION_TIMEOUT);
        if (coverage == null || coverage.invalidCount() != 0) {
            long invalid = coverage == null ? -1 : coverage.invalidCount();
            throw new IllegalStateException(
                "Golden dataset PostgreSQL coverage is incomplete: "
                    + invalid
            );
        }
        LOGGER.info(
            "Dataset database-only storage verified: Golden artifacts={}",
            coverage.expectedCount()
        );
    }
}
