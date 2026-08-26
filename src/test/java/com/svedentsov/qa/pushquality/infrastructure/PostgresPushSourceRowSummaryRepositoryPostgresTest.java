package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .ContentVisibility;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts
        .ContentField;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts
        .RowSelection;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts
        .StoredSourceRowSummary;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PostgresPushSourceRowSummaryRepositoryPostgresTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "68000000-0000-0000-0000-000000000001"
    );
    private static final UUID OTHER_PROJECT_ID = UUID.fromString(
            "68000000-0000-0000-0000-000000000002"
    );
    private static final UUID RUN_ID = UUID.fromString(
            "68000000-0000-0000-0000-000000000003"
    );
    private static final UUID CHILD_RUN_ID = UUID.fromString(
            "68000000-0000-0000-0000-000000000004"
    );
    private static final UUID ROW_ONE_ID = UUID.fromString(
            "68000000-0000-0000-0000-000000000011"
    );
    private static final UUID ROW_TWO_ID = UUID.fromString(
            "68000000-0000-0000-0000-000000000012"
    );
    private static final UUID ROW_THREE_ID = UUID.fromString(
            "68000000-0000-0000-0000-000000000013"
    );
    private static final UUID CHILD_ROW_ID = UUID.fromString(
            "68000000-0000-0000-0000-000000000014"
    );
    private static final UUID ORIGIN_ONE_ID = UUID.fromString(
            "68000000-0000-0000-0000-000000000021"
    );
    private static final UUID ORIGIN_TWO_ID = UUID.fromString(
            "68000000-0000-0000-0000-000000000022"
    );
    private static final UUID ORIGIN_THREE_ID = UUID.fromString(
            "68000000-0000-0000-0000-000000000023"
    );
    private static final UUID CHILD_ORIGIN_ID = UUID.fromString(
            "68000000-0000-0000-0000-000000000024"
    );
    private static final UUID EVALUATION_ONE_ID = UUID.fromString(
            "68000000-0000-0000-0000-000000000031"
    );
    private static final UUID EVALUATION_THREE_ID = UUID.fromString(
            "68000000-0000-0000-0000-000000000033"
    );
    private static final UUID CHILD_EVALUATION_ID = UUID.fromString(
            "68000000-0000-0000-0000-000000000034"
    );
    private static final UUID CONTENT_ONE_ID = UUID.fromString(
            "68000000-0000-0000-0000-000000000041"
    );
    private static final UUID CONTENT_TWO_ID = UUID.fromString(
            "68000000-0000-0000-0000-000000000042"
    );
    private static final UUID CONTENT_THREE_ID = UUID.fromString(
            "68000000-0000-0000-0000-000000000043"
    );
    private static final UUID CHILD_CONTENT_ID = UUID.fromString(
            "68000000-0000-0000-0000-000000000044"
    );
    private static final UUID ARTIFACT_ONE_ID = UUID.fromString(
            "68000000-0000-0000-0000-000000000051"
    );
    private static final UUID ARTIFACT_TWO_ID = UUID.fromString(
            "68000000-0000-0000-0000-000000000052"
    );
    private static final UUID ARTIFACT_THREE_ID = UUID.fromString(
            "68000000-0000-0000-0000-000000000053"
    );
    private static final Instant BEFORE_FINDING =
            Instant.parse("2026-08-02T00:05:00Z");
    private static final Instant AFTER_FINDING =
            Instant.parse("2026-08-02T00:15:00Z");

    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("qa_push_source_row_summary")
                    .withUsername("qa")
                    .withPassword("qa");

    private static PostgresPushSourceRowSummaryRepository repository;

    @BeforeAll
    static void prepareDatabase() throws SQLException {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            createSchema(statement);
            seed(statement);
        }
        repository = new PostgresPushSourceRowSummaryRepository(
                DatabaseClient.create(ConnectionFactories.get(
                        "r2dbc:postgresql://" + POSTGRES.getUsername()
                                + ":" + POSTGRES.getPassword() + "@"
                                + POSTGRES.getHost() + ":"
                                + POSTGRES.getMappedPort(5432) + "/"
                                + POSTGRES.getDatabaseName()
                )),
                new ObjectMapper().findAndRegisterModules()
        );
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void returnsExactOrderedRevisionAndUnprocessedRowInOneBulkRead() {
        List<StoredSourceRowSummary> result = repository.find(
                PROJECT_ID,
                RUN_ID,
                List.of(
                        new RowSelection(0, ROW_TWO_ID, null),
                        new RowSelection(
                                1,
                                ROW_ONE_ID,
                                EVALUATION_ONE_ID
                        )
                ),
                null
        ).block();

        assertThat(result).isNotNull();
        assertThat(result).extracting(StoredSourceRowSummary::rowId)
                .containsExactly(ROW_TWO_ID, ROW_ONE_ID);
        assertThat(result.getFirst().rowEvaluationId()).isNull();
        assertThat(result.getFirst().contentArtifactRunId()).isEqualTo(RUN_ID);
        assertThat(result.getFirst().contentArtifactId())
                .isEqualTo(ORIGIN_TWO_ID);
        assertThat(result.getFirst().contentHash()).isEqualTo("b".repeat(64));
        assertThat(result.getFirst().userId()).isEqualTo("user-2");
        StoredSourceRowSummary evaluated = result.get(1);
        assertThat(evaluated.rowEvaluationId())
                .isEqualTo(EVALUATION_ONE_ID);
        assertThat(evaluated.contentArtifactRunId()).isEqualTo(RUN_ID);
        assertThat(evaluated.contentArtifactId())
                .isEqualTo(ARTIFACT_ONE_ID);
        assertThat(evaluated.userId()).isEqualTo("user-1");
        assertThat(evaluated.hasSensitiveFinding()).isTrue();
        assertThat(evaluated.sensitiveFields())
                .containsExactly(ContentField.TITLE);
        assertThat(evaluated.toString())
                .doesNotContain("1".repeat(64));
    }

    @Test
    void bindsSensitiveFindingMetadataToSnapshotWatermarkAndExactScope() {
        StoredSourceRowSummary before = repository.find(
                PROJECT_ID,
                RUN_ID,
                List.of(new RowSelection(
                        0,
                        ROW_ONE_ID,
                        EVALUATION_ONE_ID
                )),
                BEFORE_FINDING
        ).block().getFirst();

        assertThat(before.hasSensitiveFinding()).isFalse();
        assertThat(before.sensitiveFields()).isEmpty();
        assertThat(repository.find(
                OTHER_PROJECT_ID,
                RUN_ID,
                List.of(new RowSelection(
                        0,
                        ROW_ONE_ID,
                        EVALUATION_ONE_ID
                )),
                AFTER_FINDING
        ).block()).isEmpty();

        StoredSourceRowSummary mismatched = repository.find(
                PROJECT_ID,
                RUN_ID,
                List.of(new RowSelection(
                        0,
                        ROW_ONE_ID,
                        EVALUATION_THREE_ID
                )),
                AFTER_FINDING
        ).block().getFirst();
        assertThat(mismatched.rowEvaluationId()).isNull();
    }

    @Test
    void expiresContentFromDatabaseTimeWithoutLosingSafeMetadata() {
        StoredSourceRowSummary expired = repository.find(
                PROJECT_ID,
                RUN_ID,
                List.of(new RowSelection(
                        0,
                        ROW_THREE_ID,
                        EVALUATION_THREE_ID
                )),
                AFTER_FINDING
        ).block().getFirst();

        assertThat(expired.contentVisibility())
                .isEqualTo(ContentVisibility.EXPIRED);
        assertThat(expired.contentArtifactId())
                .isEqualTo(ARTIFACT_THREE_ID);
        assertThat(expired.userId()).isEqualTo("user-3");
        assertThat(expired.userIdHmac()).isEqualTo("3".repeat(64));
    }

    @Test
    void readsBatchContentFromTheChildRunAfterCanonicalParentExpiry() {
        StoredSourceRowSummary child = repository.find(
                PROJECT_ID,
                CHILD_RUN_ID,
                List.of(new RowSelection(
                        0,
                        CHILD_ROW_ID,
                        CHILD_EVALUATION_ID
                )),
                AFTER_FINDING
        ).block().getFirst();

        assertThat(child.contentVisibility())
                .isEqualTo(ContentVisibility.AVAILABLE);
        assertThat(child.contentArtifactRunId()).isEqualTo(CHILD_RUN_ID);
        assertThat(child.contentArtifactId()).isEqualTo(CHILD_ORIGIN_ID);
        assertThat(child.contentHash()).isEqualTo("d".repeat(64));
    }

    private static void createSchema(Statement statement)
            throws SQLException {
        statement.execute("""
                CREATE TABLE push_evaluation_runs (
                    id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    root_run_id UUID,
                    source_state VARCHAR(24) NOT NULL,
                    source_artifact_uri TEXT,
                    status VARCHAR(24) NOT NULL,
                    started_at TIMESTAMPTZ,
                    source_expires_at TIMESTAMPTZ,
                    deleted_at TIMESTAMPTZ
                )
                """);
        statement.execute("""
                CREATE VIEW push_quality_product_runs_v1 AS
                SELECT run.*,
                       CASE
                           WHEN run.source_state <> 'AVAILABLE'
                           THEN run.source_state
                           WHEN run.source_artifact_uri IS NULL
                             OR btrim(run.source_artifact_uri) = ''
                           THEN 'EXPIRED'
                           WHEN run.started_at IS NOT NULL
                            AND run.status IN (
                                'COMPLETED', 'FAILED', 'CANCELLED'
                            )
                            AND (
                                run.source_expires_at IS NULL
                                OR run.source_expires_at
                                    <= statement_timestamp()
                            )
                           THEN 'EXPIRED'
                           ELSE 'AVAILABLE'
                       END::varchar(24) AS effective_source_state
                  FROM push_evaluation_runs run
                 WHERE run.deleted_at IS NULL
                """);
        statement.execute("""
                CREATE TABLE push_evaluation_rows (
                    id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    run_id UUID NOT NULL,
                    origin_row_id UUID NOT NULL,
                    user_id TEXT,
                    user_id_hmac VARCHAR(64) NOT NULL,
                    content_hash VARCHAR(64) NOT NULL,
                    source_state VARCHAR(24) NOT NULL,
                    content_visibility VARCHAR(24) NOT NULL
                )
                """);
        statement.execute("""
                CREATE TABLE push_content_revisions (
                    id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    origin_row_id UUID NOT NULL,
                    content_hash VARCHAR(64) NOT NULL,
                    encrypted_artifact_locator TEXT NOT NULL,
                    content_visibility VARCHAR(24) NOT NULL,
                    retention_deadline TIMESTAMPTZ NOT NULL
                )
                """);
        statement.execute("""
                CREATE TABLE push_row_evaluations (
                    id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    source_run_id UUID NOT NULL,
                    root_run_id UUID NOT NULL,
                    source_row_id UUID NOT NULL,
                    origin_row_id UUID NOT NULL,
                    content_revision_id UUID NOT NULL,
                    contributes_to_batch_verdict BOOLEAN NOT NULL
                )
                """);
        statement.execute("""
                CREATE TABLE push_evaluation_findings (
                    id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    row_evaluation_id UUID NOT NULL,
                    rule_code VARCHAR(80) NOT NULL,
                    evidence JSONB NOT NULL,
                    created_at TIMESTAMPTZ NOT NULL
                )
                """);
    }

    private static void seed(Statement statement) throws SQLException {
        statement.executeUpdate("""
                INSERT INTO push_evaluation_runs (
                    id, project_id, root_run_id, source_state,
                    source_artifact_uri, status, started_at,
                    source_expires_at
                ) VALUES (
                    '%s', '%s', NULL, 'AVAILABLE',
                    'pushquality://source', 'EVALUATING',
                    statement_timestamp() - interval '1 minute',
                    statement_timestamp() + interval '1 day'
                )
                """.formatted(RUN_ID, PROJECT_ID));
        statement.executeUpdate("""
                INSERT INTO push_evaluation_runs (
                    id, project_id, root_run_id, source_state,
                    source_artifact_uri, status, started_at,
                    source_expires_at
                ) VALUES (
                    '%s', '%s', '%s', 'AVAILABLE',
                    'pushquality://child-source', 'COMPLETED',
                    statement_timestamp() - interval '1 minute',
                    statement_timestamp() + interval '1 day'
                )
                """.formatted(CHILD_RUN_ID, PROJECT_ID, RUN_ID));
        statement.executeUpdate(rowInsert(
                ROW_ONE_ID,
                ORIGIN_ONE_ID,
                "user-1",
                "1".repeat(64),
                "a".repeat(64)
        ));
        statement.executeUpdate(rowInsert(
                ROW_TWO_ID,
                ORIGIN_TWO_ID,
                "user-2",
                "2".repeat(64),
                "b".repeat(64)
        ));
        statement.executeUpdate(rowInsert(
                ROW_THREE_ID,
                ORIGIN_THREE_ID,
                "user-3",
                "3".repeat(64),
                "c".repeat(64)
        ));
        statement.executeUpdate(contentInsert(
                CONTENT_ONE_ID,
                ORIGIN_ONE_ID,
                ARTIFACT_ONE_ID,
                "a".repeat(64),
                "statement_timestamp() + interval '1 day'"
        ));
        statement.executeUpdate(contentInsert(
                CONTENT_TWO_ID,
                ORIGIN_TWO_ID,
                ARTIFACT_TWO_ID,
                "b".repeat(64),
                "statement_timestamp() + interval '1 day'"
        ));
        statement.executeUpdate(contentInsert(
                CONTENT_THREE_ID,
                ORIGIN_THREE_ID,
                ARTIFACT_THREE_ID,
                "c".repeat(64),
                "statement_timestamp() - interval '1 second'"
        ));
        statement.executeUpdate(evaluationInsert(
                EVALUATION_ONE_ID,
                ROW_ONE_ID,
                ORIGIN_ONE_ID,
                CONTENT_ONE_ID
        ));
        statement.executeUpdate(evaluationInsert(
                EVALUATION_THREE_ID,
                ROW_THREE_ID,
                ORIGIN_THREE_ID,
                CONTENT_THREE_ID
        ));
        statement.executeUpdate("""
                INSERT INTO push_evaluation_rows (
                    id, project_id, run_id, origin_row_id,
                    user_id, user_id_hmac, content_hash,
                    source_state, content_visibility
                ) VALUES (
                    '%s', '%s', '%s', '%s', 'child-user', '%s', '%s',
                    'AVAILABLE', 'AVAILABLE'
                )
                """.formatted(
                CHILD_ROW_ID,
                PROJECT_ID,
                CHILD_RUN_ID,
                CHILD_ORIGIN_ID,
                "4".repeat(64),
                "d".repeat(64)
        ));
        statement.executeUpdate("""
                INSERT INTO push_content_revisions (
                    id, project_id, origin_row_id, content_hash,
                    encrypted_artifact_locator, content_visibility,
                    retention_deadline
                ) VALUES (
                    '%s', '%s', '%s', '%s',
                    'pushquality://projects/%s/runs/%s/normalized/%s',
                    'DELETED', statement_timestamp() - interval '1 second'
                )
                """.formatted(
                CHILD_CONTENT_ID,
                PROJECT_ID,
                CHILD_ORIGIN_ID,
                "d".repeat(64),
                PROJECT_ID,
                RUN_ID,
                CHILD_ORIGIN_ID
        ));
        statement.executeUpdate("""
                INSERT INTO push_row_evaluations (
                    id, project_id, source_run_id, root_run_id,
                    source_row_id, origin_row_id, content_revision_id,
                    contributes_to_batch_verdict
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', '%s', '%s', TRUE
                )
                """.formatted(
                CHILD_EVALUATION_ID,
                PROJECT_ID,
                CHILD_RUN_ID,
                RUN_ID,
                CHILD_ROW_ID,
                CHILD_ORIGIN_ID,
                CHILD_CONTENT_ID
        ));
        statement.executeUpdate("""
                INSERT INTO push_evaluation_findings (
                    id, project_id, row_evaluation_id, rule_code,
                    evidence, created_at
                ) VALUES (
                    '68000000-0000-0000-0000-000000000061',
                    '%s', '%s', 'PII_CONFIRMED',
                    '[{"field":"TITLE"}]'::jsonb,
                    '2026-08-02T00:10:00Z'
                )
                """.formatted(PROJECT_ID, EVALUATION_ONE_ID));
    }

    private static String rowInsert(
            UUID rowId,
            UUID originRowId,
            String userId,
            String userIdHmac,
            String contentHash
    ) {
        return """
                INSERT INTO push_evaluation_rows (
                    id, project_id, run_id, origin_row_id,
                    user_id, user_id_hmac, content_hash,
                    source_state, content_visibility
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', '%s', '%s',
                    'AVAILABLE', 'AVAILABLE'
                )
                """.formatted(
                rowId,
                PROJECT_ID,
                RUN_ID,
                originRowId,
                userId,
                userIdHmac,
                contentHash
        );
    }

    private static String contentInsert(
            UUID contentId,
            UUID originRowId,
            UUID artifactId,
            String contentHash,
            String deadlineExpression
    ) {
        return """
                INSERT INTO push_content_revisions (
                    id, project_id, origin_row_id, content_hash,
                    encrypted_artifact_locator, content_visibility,
                    retention_deadline
                ) VALUES (
                    '%s', '%s', '%s', '%s',
                    'pushquality://projects/%s/runs/%s/normalized/%s',
                    'AVAILABLE', %s
                )
                """.formatted(
                contentId,
                PROJECT_ID,
                originRowId,
                contentHash,
                PROJECT_ID,
                RUN_ID,
                artifactId,
                deadlineExpression
        );
    }

    private static String evaluationInsert(
            UUID evaluationId,
            UUID rowId,
            UUID originRowId,
            UUID contentId
    ) {
        return """
                INSERT INTO push_row_evaluations (
                    id, project_id, source_run_id, root_run_id,
                    source_row_id, origin_row_id, content_revision_id,
                    contributes_to_batch_verdict
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', '%s', '%s', FALSE
                )
                """.formatted(
                evaluationId,
                PROJECT_ID,
                RUN_ID,
                RUN_ID,
                rowId,
                originRowId,
                contentId
        );
    }
}
