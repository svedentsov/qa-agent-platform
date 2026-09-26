package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushEvaluationMetadataPort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushEvaluationMetadataPort.UpdateMetadata;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.ContentVisibility;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.JobStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowEvaluationStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RunHistoryItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RunHistoryPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.StatusProjection;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowsSortField;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowsSortOrder;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRowStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRowStatusCount;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRerunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts
        .EvaluatorSummaryStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts
        .TriageMatrixCell;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorScoreResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleGroup;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("push-quality-postgres")
class PostgresPushEvaluationReadRepositoriesPostgresTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000001"
    );
    private static final UUID OTHER_PROJECT_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000002"
    );
    private static final UUID RUN_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000003"
    );
    private static final UUID METADATA_DRAFT_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000007"
    );
    private static final UUID EXPIRED_RUN_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000004"
    );
    private static final UUID TOMBSTONE_RUN_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000005"
    );
    private static final UUID LEGACY_RUN_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000006"
    );
    private static final UUID EXPIRED_ROW_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000014"
    );
    private static final UUID ROW_ONE_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000011"
    );
    private static final UUID ROW_TWO_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000012"
    );
    private static final UUID ROW_THREE_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000013"
    );
    private static final UUID INITIAL_EVALUATION_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000021"
    );
    private static final UUID LATEST_EVALUATION_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000022"
    );
    private static final UUID MISMATCHED_EVALUATION_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000023"
    );
    private static final UUID ACTIVE_EVALUATION_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000024"
    );
    private static final UUID ATTEMPT_ONE_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000031"
    );
    private static final UUID ATTEMPT_TWO_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000032"
    );
    private static final UUID AUDIT_RERUN_OPERATION_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000051"
    );
    private static final UUID AUDIT_RERUN_ANCHOR_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000053"
    );
    private static final UUID BATCH_ONE_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000041"
    );
    private static final UUID BATCH_TWO_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000042"
    );

    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("qa_agent_platform_push_query")
                    .withUsername("qa")
                    .withPassword("qa");

    private static PostgresPushRunReadRepository runReads;
    private static PostgresPushEvaluationMetadataRepository metadata;
    private static PostgresPushRowReadRepository rowReads;
    private static PostgresPushEvaluatorResultsReadRepository evaluatorResults;
    private static DatabaseClient database;

    @BeforeAll
    static void prepareDatabase() throws SQLException {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            createMinimalReadSchema(statement);
            seedReadModel(statement);
        }
        database = DatabaseClient.create(ConnectionFactories.get(
                        "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                                + POSTGRES.getPassword() + "@"
                                + POSTGRES.getHost() + ":"
                                + POSTGRES.getMappedPort(5432) + "/"
                                + POSTGRES.getDatabaseName()
                ));
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        runReads = new PostgresPushRunReadRepository(database, objectMapper);
        metadata = new PostgresPushEvaluationMetadataRepository(database);
        rowReads = new PostgresPushRowReadRepository(database);
        evaluatorResults = new PostgresPushEvaluatorResultsReadRepository(
                database, objectMapper, rowReads
        );
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void statusIsProjectScopedAndContainsOnlySafeOrderedDiagnostics() {
        StatusProjection status = runReads.findStatus(PROJECT_ID, RUN_ID).block();

        assertThat(status).isNotNull();
        assertThat(status.runId()).isEqualTo(RUN_ID);
        assertThat(status.projectId()).isEqualTo(PROJECT_ID);
        assertThat(status.sourceSha256()).isEqualTo("a".repeat(64));
        assertThat(status.auditName()).isEqualTo("Launch readiness audit");
        assertThat(status.auditDescription())
                .isEqualTo("Checks for launch notifications");
        assertThat(status.sourceState()).isEqualTo(SourceState.AVAILABLE);
        assertThat(status.retentionDeadline()).isNull();
        assertThat(status.partialFailureCount()).isEqualTo(1);
        assertThat(status.preflight().headers())
                .containsExactly(
                        "id",
                        "insight_title",
                        "insight_description",
                        "push_title",
                        "push_text"
                );
        assertThat(status.preflight().previewRows()).isEmpty();
        assertThat(status.job()).isNotNull();
        assertThat(status.job().status()).isEqualTo(JobStatus.QUEUED);
        assertThat(status.job().checkpointRowNumber()).isEqualTo(2);
        assertThat(status.processedRows()).isEqualTo(2);
        assertThat(status.totalScore()).isEqualTo(86.0);
        assertThat(status.job().attemptCount()).isEqualTo(2);
        assertThat(status.timeline())
                .extracting(value -> value.newStatus())
                .containsExactly(RunStatus.UPLOADED, RunStatus.VALIDATING);
        assertThat(status.timeline())
                .extracting(value -> value.sequenceNumber())
                .containsExactly(1L, 2L);
        assertThat(status.evaluatorPlan()).isNotNull();
        assertThat(status.evaluatorPlan().executionPlanDigest())
                .isEqualTo("b".repeat(64));
        assertThat(status.evaluatorPlan().publicationVersion())
                .isEqualTo("push-evaluator-profile-v1-publication-v1");
        assertThat(status.evaluatorPlan().bindings())
                .extracting(value -> value.evaluatorCode())
                .containsExactly("TOV_TITLE_LENGTH", "TOV_DESCRIPTION");

        assertThat(runReads.findStatus(OTHER_PROJECT_ID, RUN_ID).blockOptional())
                .isEmpty();
        assertThat(runReads.findStatus(PROJECT_ID, UUID.randomUUID()).blockOptional())
                .isEmpty();
        assertThat(runReads.findStatus(
                PROJECT_ID,
                TOMBSTONE_RUN_ID
        ).blockOptional()).isEmpty();
    }

    @Test
    void legacyThreeFieldRunFailsWithAnExplicitGoneResponse() {
        assertThatThrownBy(() -> runReads.findStatus(
                OTHER_PROJECT_ID,
                LEGACY_RUN_ID
        ).block())
                .isInstanceOf(PushQualityFailure.class)
                .satisfies(error -> {
                    PushQualityFailure failure = (PushQualityFailure) error;
                    assertThat(failure.kind())
                            .isEqualTo(PushQualityFailure.FailureKind.GONE);
                    assertThat(failure.getMessage())
                            .contains("устаревшем формате")
                            .contains("пятью обязательными полями");
                });
    }

    @Test
    void metadataUpdatePersistsAndCompareAndSetRejectsStaleOrExpiredDrafts() {
        PushEvaluationMetadataPort.DraftState draft = metadata
                .findDraft(METADATA_DRAFT_ID)
                .block();
        assertThat(draft).isNotNull();
        assertThat(draft.ownerId()).isEqualTo("metadata-owner");
        assertThat(draft.sourceState()).isEqualTo(SourceState.AVAILABLE);

        assertThat(metadata.updateMetadata(new UpdateMetadata(
                METADATA_DRAFT_ID,
                PROJECT_ID,
                "metadata-owner",
                draft.version(),
                "Persisted audit title",
                "Persisted audit description"
        )).block()).isTrue();

        PushEvaluationMetadataPort.DraftState updated = metadata
                .findDraft(METADATA_DRAFT_ID)
                .block();
        assertThat(updated.version()).isEqualTo(draft.version() + 1);
        String[] persisted = database.sql("""
                        SELECT audit_name, audit_description
                          FROM push_evaluation_runs
                         WHERE id = :runId
                        """)
                .bind("runId", METADATA_DRAFT_ID)
                .map((row, rowMetadata) -> new String[] {
                    row.get("audit_name", String.class),
                    row.get("audit_description", String.class)
                })
                .one()
                .block();
        assertThat(persisted).containsExactly(
                "Persisted audit title",
                "Persisted audit description"
        );

        assertThat(metadata.updateMetadata(new UpdateMetadata(
                METADATA_DRAFT_ID,
                PROJECT_ID,
                "metadata-owner",
                draft.version(),
                "Stale title",
                null
        )).block()).isFalse();

        database.sql("""
                    UPDATE push_evaluation_runs
                       SET draft_expires_at = statement_timestamp()
                     WHERE id = :runId
                    """)
                .bind("runId", METADATA_DRAFT_ID)
                .fetch()
                .rowsUpdated()
                .block();
        assertThat(metadata.findDraft(METADATA_DRAFT_ID)
                .block()
                .sourceState()).isEqualTo(SourceState.EXPIRED);
        assertThat(metadata.updateMetadata(new UpdateMetadata(
                METADATA_DRAFT_ID,
                PROJECT_ID,
                "metadata-owner",
                updated.version(),
                "Expired title",
                null
        )).block()).isFalse();
    }

    @Test
    void rowsAreProjectScopedCountedAndOrderedAcrossZeroBasedPages() {
        RowsPage first = rowReads.findRows(PROJECT_ID, RUN_ID, null, 0, 2).block();
        RowsPage second = rowReads.findRows(PROJECT_ID, RUN_ID, null, 1, 2).block();
        RowsPage beyondLast = rowReads.findRows(PROJECT_ID, RUN_ID, null, 2, 2).block();

        assertThat(first).isNotNull();
        assertThat(first.page()).isZero();
        assertThat(first.size()).isEqualTo(2);
        assertThat(first.totalItems()).isEqualTo(3);
        assertThat(first.totalPages()).isEqualTo(2);
        assertThat(first.effectiveVerdictCounts()).containsExactlyInAnyOrderEntriesOf(
                Map.of(
                        "PASS", 1L,
                        "REVIEW", 1L,
                        "WARN", 1L,
                        "BLOCK", 0L
                )
        );
        assertThat(first.severityCounts()).containsExactlyInAnyOrderEntriesOf(
                Map.of(
                        "INFO", 0L,
                        "LOW", 0L,
                        "MEDIUM", 0L,
                        "HIGH", 3L,
                        "CRITICAL", 0L
                )
        );
        assertThat(first.items()).extracting(RowItem::rowId)
                .containsExactly(ROW_ONE_ID, ROW_TWO_ID);
        assertThat(first.items()).extracting(RowItem::rowNumber)
                .containsExactly(1, 2);
        assertThat(first.items().getFirst().initialRowEvaluationId())
                .isEqualTo(INITIAL_EVALUATION_ID);
        assertThat(first.items().getFirst().latestRowEvaluationId())
                .isEqualTo(LATEST_EVALUATION_ID);
        assertThat(first.items().getFirst().latestRevisionNumber()).isEqualTo(2);
        assertThat(first.items().getFirst().latestRevisionStatus())
                .isEqualTo(RowEvaluationStatus.COMPLETED);
        assertThat(first.items().getFirst().inputTokens()).isEqualTo(200);
        assertThat(first.items().getFirst().outputTokens()).isEqualTo(142);
        assertThat(first.items().getFirst().totalTokens()).isEqualTo(342);
        assertThat(first.items().getFirst().processingDurationMillis())
                .isEqualTo(900);
        assertThat(first.items().getFirst().completedChecks()).isEqualTo(1);
        assertThat(first.items().getFirst().totalChecks()).isEqualTo(2);
        assertThat(first.items().get(1).latestRowEvaluationId())
                .isEqualTo(ACTIVE_EVALUATION_ID);
        assertThat(first.items().get(1).latestRevisionStatus())
                .isEqualTo(RowEvaluationStatus.EVALUATING);
        assertThat(first.items().get(1).completedChecks()).isEqualTo(2);
        assertThat(first.items().get(1).totalChecks()).isEqualTo(2);

        assertThat(second).isNotNull();
        assertThat(second.items()).extracting(RowItem::rowId)
                .containsExactly(ROW_THREE_ID);
        assertThat(beyondLast).isNotNull();
        assertThat(beyondLast.totalItems()).isEqualTo(3);
        assertThat(beyondLast.items()).isEmpty();

        assertThat(rowReads.findRows(OTHER_PROJECT_ID, RUN_ID, null, 0, 2).blockOptional())
                .isEmpty();
    }

    @Test
    void validatedLiveResultIsVisibleBeforeItsRowCompletes() {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        PostgresPushEvaluatorProgressProjection progress =
                new PostgresPushEvaluatorProgressProjection(database, mapper);
        EvaluatorRuleGroup family = EvaluatorRuleGroup.valueOf(
                "TONE_OF_VOICE"
        );
        ConfigurableEvaluatorScoreOutput output =
                new ConfigurableEvaluatorScoreOutput(
                        "configurable-evaluator-score-v2",
                        family,
                        "evaluator-version:30000000-0000-0000-0000-000000000002:2",
                        List.of(new ConfigurableEvaluatorScoreResult(
                                "evaluator:row-2:tov_description",
                                "d".repeat(64),
                                EvaluatorRuleCode.of(
                                        "TOV_DESCRIPTION",
                                        family
                                ),
                                new BigDecimal("0.73"),
                                "Описание частично соответствует требованию.",
                                List.of()
                        ))
                );

        progress.project(
                PROJECT_ID,
                RUN_ID,
                ACTIVE_EVALUATION_ID,
                output
        ).block();
        try {
            var evaluatorRows = evaluatorResults.findEvaluatorRows(
                    PROJECT_ID,
                    RUN_ID,
                    "TOV_DESCRIPTION",
                    0,
                    10
            ).block();
            assertThat(evaluatorRows).isNotNull();
            assertThat(evaluatorRows.results().getFirst().inputTokens())
                    .isEqualTo(200);
            assertThat(evaluatorRows.results().getFirst().outputTokens())
                    .isEqualTo(142);
            assertThat(evaluatorRows.results().getFirst()
                    .processingDurationMillis()).isEqualTo(900);
            assertThat(evaluatorRows.results().getFirst().usageAvailable())
                    .isTrue();
            assertThat(evaluatorRows.results().get(1).rowEvaluationId())
                    .isEqualTo(ACTIVE_EVALUATION_ID);
            assertThat(evaluatorRows.results().get(1).status())
                    .isEqualTo(EvaluatorRowStatus.COMPLETED);
            assertThat(evaluatorRows.results().get(1).score())
                    .isEqualByComparingTo("73.000");
            assertThat(evaluatorRows.results().get(1).reason())
                    .isEqualTo(
                            "Описание частично соответствует требованию."
                    );
            assertThat(evaluatorRows.results().get(1).inputTokens()).isZero();
            assertThat(evaluatorRows.results().get(1).outputTokens()).isZero();
            assertThat(evaluatorRows.results().get(1)
                    .processingDurationMillis()).isZero();
            assertThat(evaluatorRows.results().get(1).usageAvailable())
                    .isFalse();

            var summary = evaluatorResults.findEvaluatorSummary(
                    PROJECT_ID,
                    RUN_ID
            ).block();
            assertThat(summary).isNotNull();
            var description = summary.items().stream()
                    .filter(item -> item.evaluatorCode().equals(
                            "TOV_DESCRIPTION"
                    ))
                    .findFirst()
                    .orElseThrow();
            var titleLength = summary.items().stream()
                    .filter(item -> item.evaluatorCode().equals(
                            "TOV_TITLE_LENGTH"
                    ))
                    .findFirst()
                    .orElseThrow();
            assertThat(titleLength.executionMechanism())
                    .isEqualTo(ExecutionMechanism.DETERMINISTIC);
            assertThat(description.executionMechanism())
                    .isEqualTo(ExecutionMechanism.LLM);
            assertThat(description.observedRows()).isEqualTo(2);
            assertThat(description.scoredRows()).isEqualTo(2);
            assertThat(description.missingRows()).isEqualTo(1);
            assertThat(description.averageScore())
                    .isEqualByComparingTo("86.500");
            assertThat(description.usageAvailable()).isTrue();
            assertThat(description.inputTokens()).isEqualTo(200);
            assertThat(description.outputTokens()).isEqualTo(142);
            assertThat(description.processingDurationMillis()).isEqualTo(900);
            assertThat(description.status())
                    .isEqualTo(EvaluatorSummaryStatus.PARTIAL);
            assertThat(description.latestRerun()).isNotNull();
            assertThat(description.latestRerun().operationId())
                    .isEqualTo(AUDIT_RERUN_OPERATION_ID);
            assertThat(description.latestRerun().status())
                    .isEqualTo(EvaluatorRerunStatus.PARTIAL);
            assertThat(description.latestRerun().targetCount()).isEqualTo(3);
            assertThat(description.latestRerun().completedCount()).isEqualTo(2);
            assertThat(description.latestRerun().failedCount()).isEqualTo(1);

            var matrix = evaluatorResults.findAllEvaluatorRows(
                    PROJECT_ID,
                    RUN_ID,
                    null,
                    List.of("TOV_DESCRIPTION"),
                    List.of(),
                    List.of(),
                    null,
                    null,
                    List.of(new AllEvaluatorRowsSortOrder(
                            AllEvaluatorRowsSortField.ROW_NUMBER,
                            false
                    )),
                    Map.of(),
                    0,
                    10
            ).block();
            assertThat(matrix).isNotNull();
            assertThat(matrix.items().stream()
                    .filter(item -> item.rowNumber() == 2)
                    .findFirst()
                    .orElseThrow().score()).isEqualByComparingTo("73.000");
            var rowOneDescription = matrix.items().stream()
                    .filter(item -> item.rowId().equals(ROW_ONE_ID))
                    .findFirst()
                    .orElseThrow();
            assertThat(rowOneDescription.rowEvaluationId())
                    .isEqualTo(LATEST_EVALUATION_ID);
            assertThat(rowOneDescription.status())
                    .isEqualTo(EvaluatorRowStatus.NOT_CALCULATED);
            assertThat(rowOneDescription.score()).isNull();
            assertThat(rowOneDescription.latestRerun()).isNotNull();
            assertThat(rowOneDescription.latestRerun().operationId())
                    .isEqualTo(AUDIT_RERUN_OPERATION_ID);
            assertThat(rowOneDescription.latestRerun().result().path("score")
                    .asInt()).isEqualTo(31);
        } finally {
            database.sql("""
                    UPDATE push_evaluation_rows
                       SET display_metrics_json = display_metrics_json
                           - 'liveEvaluatorResults'
                     WHERE id = :rowId
                    """)
                    .bind("rowId", ROW_TWO_ID)
                    .fetch()
                    .rowsUpdated()
                    .block();
        }
        String metricsBeforeRerunProjection = database.sql("""
                SELECT display_metrics_json
                  FROM push_evaluation_rows
                 WHERE id = :rowId
                """)
                .bind("rowId", ROW_ONE_ID)
                .map((row, metadata) -> row.get(
                        "display_metrics_json",
                        io.r2dbc.postgresql.codec.Json.class
                ).asString())
                .one()
                .block();
        progress.project(
                PROJECT_ID,
                RUN_ID,
                AUDIT_RERUN_ANCHOR_ID,
                output
        ).block();
        String metricsAfterRerunProjection = database.sql("""
                SELECT display_metrics_json
                  FROM push_evaluation_rows
                 WHERE id = :rowId
                """)
                .bind("rowId", ROW_ONE_ID)
                .map((row, metadata) -> row.get(
                        "display_metrics_json",
                        io.r2dbc.postgresql.codec.Json.class
                ).asString())
                .one()
                .block();
        assertThat(metricsAfterRerunProjection)
                .isEqualTo(metricsBeforeRerunProjection);
    }

    @Test
    void allEvaluatorRowsCoverTheCompleteMatrixWithServerFilters() {
        AllEvaluatorRowsPage first = evaluatorResults.findAllEvaluatorRows(
                PROJECT_ID,
                RUN_ID,
                null,
                List.of(),
                List.of(),
                List.of(),
                null,
                null,
                List.of(new AllEvaluatorRowsSortOrder(
                        AllEvaluatorRowsSortField.ROW_NUMBER,
                        false
                )),
                Map.of(),
                0,
                3
        ).block();
        AllEvaluatorRowsPage second = evaluatorResults.findAllEvaluatorRows(
                PROJECT_ID,
                RUN_ID,
                null,
                List.of(),
                List.of(),
                List.of(),
                null,
                null,
                List.of(new AllEvaluatorRowsSortOrder(
                        AllEvaluatorRowsSortField.ROW_NUMBER,
                        false
                )),
                Map.of(),
                1,
                3
        ).block();

        assertThat(first).isNotNull();
        assertThat(first.totalItems()).isEqualTo(6);
        assertThat(first.totalPages()).isEqualTo(2);
        assertThat(first.statusCounts()).containsExactly(
                new EvaluatorRowStatusCount(
                        EvaluatorRowStatus.COMPLETED,
                        5
                ),
                new EvaluatorRowStatusCount(
                        EvaluatorRowStatus.ABSTAINED,
                        0
                ),
                new EvaluatorRowStatusCount(
                        EvaluatorRowStatus.SKIPPED,
                        0
                ),
                new EvaluatorRowStatusCount(
                        EvaluatorRowStatus.UNAVAILABLE,
                        0
                ),
                new EvaluatorRowStatusCount(
                        EvaluatorRowStatus.FAILED,
                        0
                ),
                new EvaluatorRowStatusCount(
                        EvaluatorRowStatus.NOT_CALCULATED,
                        1
                )
        );
        assertThat(first.items())
                .extracting(AllEvaluatorRowItem::rowNumber)
                .containsExactly(1, 1, 2);
        assertThat(first.items())
                .extracting(AllEvaluatorRowItem::evaluatorCode)
                .containsExactly(
                        "TOV_TITLE_LENGTH",
                        "TOV_DESCRIPTION",
                        "TOV_TITLE_LENGTH"
                );
        assertThat(first.items().getFirst().status())
                .isEqualTo(EvaluatorRowStatus.COMPLETED);
        assertThat(first.items().getFirst().score()).isEqualByComparingTo("88");
        assertThat(first.items().getFirst().reason())
                .isEqualTo("Заголовок соответствует лимиту");
        assertThat(first.items().getFirst().evaluatorGroupCount())
                .isEqualTo(3);
        assertThat(first.items().getFirst().evaluatorGroupAverageScore())
                .isEqualByComparingTo("30");
        assertThat(first.items().getFirst().rowGroupCount()).isEqualTo(2);
        assertThat(first.items().getFirst().rowScore())
                .isEqualByComparingTo("91.250");
        assertThat(first.items().get(1).status())
                .isEqualTo(EvaluatorRowStatus.NOT_CALCULATED);
        assertThat(first.items().get(1).evaluatorGroupCount()).isEqualTo(3);
        assertThat(first.items().get(1).evaluatorGroupAverageScore())
                .isEqualByComparingTo("99");
        assertThat(first.items().get(1).rowGroupCount()).isEqualTo(2);
        assertThat(first.items().get(1).rowScore())
                .isEqualByComparingTo("91.250");
        assertThat(second).isNotNull();
        assertThat(second.items())
                .extracting(AllEvaluatorRowItem::rowNumber)
                .containsExactly(2, 3, 3);

        AllEvaluatorRowsPage descending = evaluatorResults.findAllEvaluatorRows(
                PROJECT_ID,
                RUN_ID,
                null,
                List.of(),
                List.of(),
                List.of(),
                null,
                null,
                List.of(new AllEvaluatorRowsSortOrder(
                        AllEvaluatorRowsSortField.ROW_NUMBER,
                        true
                )),
                Map.of(),
                0,
                3
        ).block();
        assertThat(descending).isNotNull();
        assertThat(descending.items())
                .extracting(AllEvaluatorRowItem::rowNumber)
                .containsExactly(3, 3, 2);

        AllEvaluatorRowsPage bySourceTitle = evaluatorResults.findAllEvaluatorRows(
                PROJECT_ID,
                RUN_ID,
                null,
                List.of(),
                List.of(),
                List.of(),
                null,
                null,
                List.of(new AllEvaluatorRowsSortOrder(
                        AllEvaluatorRowsSortField.TITLE,
                        false
                )),
                Map.of(AllEvaluatorRowsSortField.TITLE, Map.of(
                        ROW_THREE_ID, 1L,
                        ROW_ONE_ID, 2L,
                        ROW_TWO_ID, 3L
                )),
                0,
                4
        ).block();
        assertThat(bySourceTitle).isNotNull();
        assertThat(bySourceTitle.items())
                .extracting(AllEvaluatorRowItem::rowNumber)
                .containsExactly(3, 3, 1, 1);

        AllEvaluatorRowsPage byEvaluatorName =
                evaluatorResults.findAllEvaluatorRows(
                        PROJECT_ID,
                        RUN_ID,
                        null,
                        List.of(),
                        List.of(),
                        List.of(),
                        null,
                        null,
                        List.of(new AllEvaluatorRowsSortOrder(
                                AllEvaluatorRowsSortField.EVALUATOR_NAME,
                                true
                        )),
                        Map.of(),
                        0,
                        3
                ).block();
        assertThat(byEvaluatorName).isNotNull();
        assertThat(byEvaluatorName.items())
                .extracting(AllEvaluatorRowItem::evaluatorCode)
                .containsOnly("TOV_DESCRIPTION");

        AllEvaluatorRowsPage byEvaluatorNameThenScore =
                evaluatorResults.findAllEvaluatorRows(
                        PROJECT_ID,
                        RUN_ID,
                        null,
                        List.of(),
                        List.of(),
                        List.of(),
                        null,
                        null,
                        List.of(
                                new AllEvaluatorRowsSortOrder(
                                        AllEvaluatorRowsSortField.EVALUATOR_NAME,
                                        true
                                ),
                                new AllEvaluatorRowsSortOrder(
                                        AllEvaluatorRowsSortField.SCORE,
                                        false
                                )
                        ),
                        Map.of(),
                        0,
                        10
                ).block();
        assertThat(byEvaluatorNameThenScore).isNotNull();
        assertThat(byEvaluatorNameThenScore.items())
                .extracting(AllEvaluatorRowItem::evaluatorCode)
                .containsExactly(
                        "TOV_DESCRIPTION",
                        "TOV_DESCRIPTION",
                        "TOV_DESCRIPTION",
                        "TOV_TITLE_LENGTH",
                        "TOV_TITLE_LENGTH",
                        "TOV_TITLE_LENGTH"
                );
        assertThat(byEvaluatorNameThenScore.items())
                .extracting(AllEvaluatorRowItem::score)
                .containsExactly(
                        new BigDecimal("98"),
                        new BigDecimal("100"),
                        null,
                        new BigDecimal("0"),
                        new BigDecimal("2"),
                        new BigDecimal("88")
                );

        AllEvaluatorRowsPage evaluator = evaluatorResults.findAllEvaluatorRows(
                PROJECT_ID,
                RUN_ID,
                null,
                List.of("TOV_DESCRIPTION"),
                List.of(),
                List.of(),
                null,
                null,
                List.of(new AllEvaluatorRowsSortOrder(
                        AllEvaluatorRowsSortField.ROW_NUMBER,
                        false
                )),
                Map.of(),
                0,
                10
        ).block();
        assertThat(evaluator).isNotNull();
        assertThat(evaluator.totalItems()).isEqualTo(3);
        assertThat(evaluator.items())
                .extracting(AllEvaluatorRowItem::evaluatorCode)
                .containsOnly("TOV_DESCRIPTION");
        assertThat(evaluator.items())
                .extracting(AllEvaluatorRowItem::evaluatorGroupCount)
                .containsOnly(3L);
        assertThat(evaluator.items())
                .extracting(AllEvaluatorRowItem::rowGroupCount)
                .containsOnly(1L);

        AllEvaluatorRowsPage excludedEvaluator =
                evaluatorResults.findAllEvaluatorRows(
                        PROJECT_ID,
                        RUN_ID,
                        null,
                        List.of(),
                        List.of("TOV_DESCRIPTION"),
                        List.of(),
                        null,
                        null,
                        List.of(new AllEvaluatorRowsSortOrder(
                                AllEvaluatorRowsSortField.ROW_NUMBER,
                                false
                        )),
                        Map.of(),
                        0,
                        10
                ).block();
        assertThat(excludedEvaluator).isNotNull();
        assertThat(excludedEvaluator.totalItems()).isEqualTo(3);
        assertThat(excludedEvaluator.items())
                .extracting(AllEvaluatorRowItem::evaluatorCode)
                .containsOnly("TOV_TITLE_LENGTH");

        AllEvaluatorRowsPage completed = evaluatorResults.findAllEvaluatorRows(
                PROJECT_ID,
                RUN_ID,
                "соответствует лимиту",
                List.of(),
                List.of(),
                List.of(EvaluatorRowStatus.COMPLETED),
                null,
                null,
                List.of(new AllEvaluatorRowsSortOrder(
                        AllEvaluatorRowsSortField.ROW_NUMBER,
                        false
                )),
                Map.of(),
                0,
                10
        ).block();
        assertThat(completed).isNotNull();
        assertThat(completed.totalItems()).isEqualTo(1);
        assertThat(completed.statusCounts()).isEqualTo(first.statusCounts());
        assertThat(completed.items()).hasSize(1);
        assertThat(completed.items().getFirst().evaluatorGroupCount())
                .isEqualTo(1);
        assertThat(completed.items().getFirst().rowGroupCount()).isEqualTo(1);
        assertThat(completed.items().getFirst().evaluatorGroupAverageScore())
                .isEqualByComparingTo("88");
        assertThat(completed.items().getFirst().rowScore())
                .isEqualByComparingTo("91.250");

        AllEvaluatorRowsPage scoreRange = evaluatorResults.findAllEvaluatorRows(
                PROJECT_ID,
                RUN_ID,
                null,
                List.of(),
                List.of(),
                List.of(),
                new BigDecimal("80"),
                new BigDecimal("90"),
                List.of(new AllEvaluatorRowsSortOrder(
                        AllEvaluatorRowsSortField.SCORE,
                        false
                )),
                Map.of(),
                0,
                10
        ).block();
        assertThat(scoreRange).isNotNull();
        assertThat(scoreRange.totalItems()).isEqualTo(1);
        assertThat(scoreRange.items())
                .extracting(AllEvaluatorRowItem::score)
                .containsExactly(new BigDecimal("88"));

        AllEvaluatorRowsPage byEvaluatorGroupScoreDescending =
                evaluatorResults.findAllEvaluatorRows(
                        PROJECT_ID,
                        RUN_ID,
                        null,
                        List.of(),
                        List.of(),
                        List.of(),
                        null,
                        null,
                        List.of(
                                new AllEvaluatorRowsSortOrder(
                                        AllEvaluatorRowsSortField
                                                .EVALUATOR_GROUP_SCORE,
                                        true
                                ),
                                new AllEvaluatorRowsSortOrder(
                                        AllEvaluatorRowsSortField.EVALUATOR_CODE,
                                        false
                                ),
                                new AllEvaluatorRowsSortOrder(
                                        AllEvaluatorRowsSortField.SCORE,
                                        true
                                )
                        ),
                        Map.of(),
                        0,
                        10
                ).block();
        assertThat(byEvaluatorGroupScoreDescending).isNotNull();
        assertThat(byEvaluatorGroupScoreDescending.items())
                .extracting(AllEvaluatorRowItem::evaluatorCode)
                .containsExactly(
                        "TOV_DESCRIPTION",
                        "TOV_DESCRIPTION",
                        "TOV_DESCRIPTION",
                        "TOV_TITLE_LENGTH",
                        "TOV_TITLE_LENGTH",
                        "TOV_TITLE_LENGTH"
                );
        assertThat(byEvaluatorGroupScoreDescending.items())
                .extracting(AllEvaluatorRowItem::score)
                .containsExactly(
                        new BigDecimal("100"),
                        new BigDecimal("98"),
                        null,
                        new BigDecimal("88"),
                        new BigDecimal("2"),
                        new BigDecimal("0")
                );

        AllEvaluatorRowsPage byRowScore = evaluatorResults.findAllEvaluatorRows(
                PROJECT_ID,
                RUN_ID,
                null,
                List.of(),
                List.of(),
                List.of(),
                null,
                null,
                List.of(
                        new AllEvaluatorRowsSortOrder(
                                AllEvaluatorRowsSortField.ROW_SCORE,
                                false
                        ),
                        new AllEvaluatorRowsSortOrder(
                                AllEvaluatorRowsSortField.ROW_NUMBER,
                                false
                        ),
                        new AllEvaluatorRowsSortOrder(
                                AllEvaluatorRowsSortField.SCORE,
                                false
                        )
                ),
                Map.of(),
                0,
                10
        ).block();
        assertThat(byRowScore).isNotNull();
        assertThat(byRowScore.items())
                .extracting(AllEvaluatorRowItem::rowNumber)
                .containsExactly(2, 2, 3, 3, 1, 1);
        assertThat(byRowScore.items().subList(0, 2))
                .extracting(AllEvaluatorRowItem::score)
                .containsExactly(new BigDecimal("2"), new BigDecimal("98"));
        assertThat(byRowScore.items().subList(2, 4))
                .extracting(AllEvaluatorRowItem::score)
                .containsExactly(new BigDecimal("0"), new BigDecimal("100"));
        assertThat(byRowScore.items().subList(4, 6))
                .extracting(AllEvaluatorRowItem::score)
                .containsExactly(new BigDecimal("88"), null);

        AllEvaluatorRowsPage byRowScoreDescending =
                evaluatorResults.findAllEvaluatorRows(
                        PROJECT_ID,
                        RUN_ID,
                        null,
                        List.of(),
                        List.of(),
                        List.of(),
                        null,
                        null,
                        List.of(
                                new AllEvaluatorRowsSortOrder(
                                        AllEvaluatorRowsSortField.ROW_SCORE,
                                        true
                                ),
                                new AllEvaluatorRowsSortOrder(
                                        AllEvaluatorRowsSortField.ROW_NUMBER,
                                        false
                                ),
                                new AllEvaluatorRowsSortOrder(
                                        AllEvaluatorRowsSortField.SCORE,
                                        true
                                )
                        ),
                        Map.of(),
                        0,
                        10
                ).block();
        assertThat(byRowScoreDescending).isNotNull();
        assertThat(byRowScoreDescending.items())
                .extracting(AllEvaluatorRowItem::rowNumber)
                .containsExactly(1, 1, 2, 2, 3, 3);
        assertThat(byRowScoreDescending.items().subList(0, 2))
                .extracting(AllEvaluatorRowItem::score)
                .containsExactly(new BigDecimal("88"), null);
        assertThat(byRowScoreDescending.items().subList(2, 4))
                .extracting(AllEvaluatorRowItem::score)
                .containsExactly(new BigDecimal("98"), new BigDecimal("2"));
        assertThat(byRowScoreDescending.items().subList(4, 6))
                .extracting(AllEvaluatorRowItem::score)
                .containsExactly(new BigDecimal("100"), new BigDecimal("0"));

        assertThat(evaluatorResults.findAllEvaluatorRows(
                OTHER_PROJECT_ID,
                RUN_ID,
                null,
                List.of(),
                List.of(),
                List.of(),
                null,
                null,
                List.of(new AllEvaluatorRowsSortOrder(
                        AllEvaluatorRowsSortField.ROW_NUMBER,
                        false
                )),
                Map.of(),
                0,
                10
        ).blockOptional()).isEmpty();
    }

    @Test
    void triageMatrixPagesRowsBeforeBuildingEvaluatorIntersections() {
        var first = evaluatorResults.findTriageMatrix(
                PROJECT_ID,
                RUN_ID,
                List.of(),
                0,
                2
        ).block();
        var second = evaluatorResults.findTriageMatrix(
                PROJECT_ID,
                RUN_ID,
                List.of(),
                1,
                2
        ).block();

        assertThat(first).isNotNull();
        assertThat(first.rows().totalItems()).isEqualTo(3);
        assertThat(first.rows().totalPages()).isEqualTo(2);
        assertThat(first.rows().items()).extracting(RowItem::rowNumber)
                .containsExactly(1, 2);
        assertThat(first.columns()).extracting(column -> column.evaluatorCode())
                .containsExactly("TOV_TITLE_LENGTH", "TOV_DESCRIPTION");
        assertThat(first.columns()).allSatisfy(column -> {
            assertThat(column.expectedRows()).isEqualTo(3);
            assertThat(column.observedRows() + column.missingRows())
                    .isEqualTo(column.expectedRows());
            assertThat(column.scoredRows()
                    + column.notApplicableRows()
                    + column.failedRows())
                    .isLessThanOrEqualTo(column.observedRows());
        });
        assertThat(first.items()).hasSize(2);
        assertThat(first.items()).allSatisfy(item ->
                assertThat(item.cells()).hasSize(2)
        );
        assertThat(first.items().getFirst().cells())
                .extracting(TriageMatrixCell::evaluatorCode)
                .containsExactly("TOV_TITLE_LENGTH", "TOV_DESCRIPTION");
        assertThat(first.items().getFirst().cells().getFirst().score())
                .isEqualByComparingTo("88");
        assertThat(first.items().getFirst().cells().get(1).resultPresence())
                .isEqualTo(
                        com.svedentsov.qa.pushquality.domain
                                .PushEvaluatorRunSummaryContracts
                                .TriageResultPresence.ABSENT
                );
        assertThat(first.items().getFirst().attentionCount()).isEqualTo(1);
        assertThat(first.items().getFirst().worstNumericScore())
                .isEqualByComparingTo("88");
        assertThat(first.statusCounts()).containsExactly(
                new EvaluatorRowStatusCount(
                        EvaluatorRowStatus.COMPLETED,
                        3
                ),
                new EvaluatorRowStatusCount(
                        EvaluatorRowStatus.ABSTAINED,
                        0
                ),
                new EvaluatorRowStatusCount(
                        EvaluatorRowStatus.SKIPPED,
                        0
                ),
                new EvaluatorRowStatusCount(
                        EvaluatorRowStatus.UNAVAILABLE,
                        0
                ),
                new EvaluatorRowStatusCount(
                        EvaluatorRowStatus.FAILED,
                        0
                ),
                new EvaluatorRowStatusCount(
                        EvaluatorRowStatus.NOT_CALCULATED,
                        1
                )
        );

        assertThat(second).isNotNull();
        assertThat(second.rows().items()).extracting(RowItem::rowNumber)
                .containsExactly(3);
        assertThat(second.items()).hasSize(1);
        assertThat(second.items().getFirst().cells()).hasSize(2);

        var evaluatorSlice = evaluatorResults.findTriageMatrix(
                PROJECT_ID,
                RUN_ID,
                List.of("TOV_DESCRIPTION"),
                0,
                2
        ).block();
        assertThat(evaluatorSlice).isNotNull();
        assertThat(evaluatorSlice.rows().totalItems()).isEqualTo(3);
        assertThat(evaluatorSlice.columns())
                .extracting(column -> column.evaluatorCode())
                .containsExactly("TOV_DESCRIPTION");
        assertThat(evaluatorSlice.items()).allSatisfy(item ->
                assertThat(item.cells()).hasSize(1)
        );
    }

    @Test
    void databaseDeadlineOverridesLaggingPersistedSourceAndRowVisibility() {
        StatusProjection status = runReads.findStatus(
                PROJECT_ID,
                EXPIRED_RUN_ID
        ).block();
        RowsPage rows = rowReads.findRows(
                PROJECT_ID,
                EXPIRED_RUN_ID,
                null,
                0,
                10
        ).block();

        assertThat(status).isNotNull();
        assertThat(status.sourceState()).isEqualTo(SourceState.EXPIRED);
        assertThat(status.retentionDeadline()).isBefore(status.observedAt());
        assertThat(rows).isNotNull();
        assertThat(rows.items()).hasSize(1);
        assertThat(rows.items().getFirst().sourceState())
                .isEqualTo(SourceState.EXPIRED);
        assertThat(rows.items().getFirst().contentVisibility())
                .isEqualTo(ContentVisibility.EXPIRED);
    }

    @Test
    void historyIncludesIntermediateScoreForAnActiveRun() {
        RunHistoryPage history = runReads.findHistory(
                PROJECT_ID,
                0,
                20,
                "V1"
        ).block();

        assertThat(history).isNotNull();
        RunHistoryItem active = history.items().stream()
                .filter(item -> item.runId().equals(RUN_ID))
                .findFirst()
                .orElseThrow();
        RunHistoryItem completed = history.items().stream()
                .filter(item -> item.runId().equals(EXPIRED_RUN_ID))
                .findFirst()
                .orElseThrow();

        assertThat(active.status()).isEqualTo(RunStatus.VALIDATING);
        assertThat(active.totalScore()).isEqualTo(86.0);
        assertThat(completed.status()).isEqualTo(RunStatus.COMPLETED);
        assertThat(completed.totalScore()).isEqualTo(90.0);
    }

    @Test
    void historyIncludesActualSemanticTokenUsagePerRun() {
        RunHistoryPage history = runReads.findHistory(
                PROJECT_ID,
                0,
                20,
                "V1"
        ).block();

        assertThat(history).isNotNull();
        assertThat(history.totalItems()).isEqualTo(2);
        assertThat(history.items()).hasSize(2);
        RunHistoryItem evaluated = history.items().stream()
                .filter(item -> item.runId().equals(RUN_ID))
                .findFirst()
                .orElseThrow();
        RunHistoryItem withoutSemanticCalls = history.items().stream()
                .filter(item -> item.runId().equals(EXPIRED_RUN_ID))
                .findFirst()
                .orElseThrow();

        assertThat(evaluated.sourceFilename())
                .isEqualTo("push-quality-annotated.csv");
        assertThat(evaluated.auditName())
                .isEqualTo("Launch readiness audit");
        assertThat(evaluated.auditDescription())
                .isEqualTo("Checks for launch notifications");
        assertThat(evaluated.inputTokens()).isEqualTo(1200);
        assertThat(evaluated.outputTokens()).isEqualTo(642);
        assertThat(evaluated.totalTokens()).isEqualTo(1842);
        assertThat(evaluated.processedRows()).isEqualTo(2);
        assertThat(evaluated.completedChecks()).isEqualTo(5);
        assertThat(evaluated.totalChecks()).isEqualTo(6);
        assertThat(evaluated.llmCallCount()).isEqualTo(2);
        assertThat(evaluated.llmAverageLatencyMillis()).isEqualTo(850);
        assertThat(evaluated.llmTimingCallCount()).isEqualTo(2);
        assertThat(evaluated.llmAverageInputProcessingMillis())
                .isEqualTo(300);
        assertThat(evaluated.llmAverageOutputProcessingMillis())
                .isEqualTo(1500);
        assertThat(evaluated.llmAverageInputTokensPerSecond())
                .isEqualTo(2000.0);
        assertThat(evaluated.llmAverageOutputTokensPerSecond())
                .isEqualTo(214.0);
        assertThat(evaluated.llmLifecycleTimingCallCount()).isEqualTo(2);
        assertThat(evaluated.llmAverageProviderTotalMillis())
                .isEqualTo(3_300);
        assertThat(evaluated.llmAverageProviderLoadMillis())
                .isEqualTo(600);
        assertThat(evaluated.llmMaximumProviderLoadMillis())
                .isEqualTo(1_000);
        assertThat(evaluated.llmAverageEffectiveInputMillis())
                .isEqualTo(1_800);
        assertThat(evaluated.llmAverageWarmInputMillis())
                .isEqualTo(1_200);
        assertThat(evaluated.llmEffectiveInputTokensPerSecond())
                .isBetween(333.332, 333.334);
        assertThat(evaluated.llmWarmInputTokensPerSecond())
                .isEqualTo(500.0);
        assertThat(evaluated.durationMillis()).isGreaterThan(60_000);
        assertThat(withoutSemanticCalls.totalTokens()).isZero();
        assertThat(withoutSemanticCalls.completedChecks()).isZero();
        assertThat(withoutSemanticCalls.totalChecks()).isZero();
        assertThat(withoutSemanticCalls.llmCallCount()).isZero();
        assertThat(withoutSemanticCalls.llmAverageLatencyMillis()).isZero();
        assertThat(withoutSemanticCalls.llmTimingCallCount()).isZero();
        assertThat(withoutSemanticCalls.llmAverageInputProcessingMillis())
                .isNull();
        assertThat(withoutSemanticCalls.llmAverageOutputProcessingMillis())
                .isNull();
        assertThat(withoutSemanticCalls.llmAverageInputTokensPerSecond())
                .isNull();
        assertThat(withoutSemanticCalls.llmAverageOutputTokensPerSecond())
                .isNull();
        assertThat(withoutSemanticCalls.llmLifecycleTimingCallCount())
                .isZero();
        assertThat(withoutSemanticCalls.llmAverageProviderTotalMillis())
                .isNull();
        assertThat(withoutSemanticCalls.llmAverageProviderLoadMillis())
                .isNull();
        assertThat(withoutSemanticCalls.llmMaximumProviderLoadMillis())
                .isNull();
        assertThat(withoutSemanticCalls.llmAverageEffectiveInputMillis())
                .isNull();
        assertThat(withoutSemanticCalls.llmAverageWarmInputMillis())
                .isNull();
        assertThat(withoutSemanticCalls.llmEffectiveInputTokensPerSecond())
                .isNull();
        assertThat(withoutSemanticCalls.llmWarmInputTokensPerSecond())
                .isNull();
        assertThat(withoutSemanticCalls.durationMillis()).isBetween(999L, 1_001L);
    }

    @Test
    void historyAcceptsOnlyCanonicalV1BeforeCountAndPagination() {
        RunHistoryPage v1 = runReads.findHistory(
                PROJECT_ID,
                0,
                20,
                "V1"
        ).block();

        assertThat(v1).isNotNull();
        assertThat(v1.totalItems()).isEqualTo(2);
        assertThat(v1.items()).extracting(RunHistoryItem::runId)
                .containsExactlyInAnyOrder(RUN_ID, EXPIRED_RUN_ID);
        assertThatThrownBy(() -> runReads.findHistory(
                PROJECT_ID,
                0,
                20,
                "V3"
        ).block())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Push audit API version must be V1");
    }

    private static void createMinimalReadSchema(Statement statement) throws SQLException {
        statement.execute("""
                CREATE TABLE push_evaluation_runs (
                    id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    owner_id VARCHAR(255) NOT NULL DEFAULT 'fixture-owner',
                    audit_api_version VARCHAR(2) NOT NULL DEFAULT 'V1',
                    audit_name VARCHAR(160) NOT NULL DEFAULT 'Аудит',
                    audit_description VARCHAR(1000),
                    source_artifact_uri TEXT DEFAULT 'encrypted://source',
                    source_sha256 VARCHAR(64),
                    source_state VARCHAR(24) NOT NULL,
                    retention_deadline TIMESTAMPTZ,
                    draft_expires_at TIMESTAMPTZ,
                    source_expires_at TIMESTAMPTZ,
                    metadata_expires_at TIMESTAMPTZ,
                    retention_policy_version VARCHAR(80),
                    preflight_summary_json JSONB NOT NULL,
                    input_snapshot_json JSONB,
                    status VARCHAR(24) NOT NULL,
                    progress NUMERIC(7,6) NOT NULL,
                    total_rows INTEGER NOT NULL,
                    processed_rows INTEGER NOT NULL,
                    partial_failure_count INTEGER NOT NULL,
                    total_score NUMERIC(6,3),
                    verdict VARCHAR(16),
                    decision_version BIGINT NOT NULL,
                    run_type VARCHAR(24) NOT NULL,
                    parent_run_id UUID,
                    root_run_id UUID,
                    version BIGINT NOT NULL,
                    created_at TIMESTAMPTZ NOT NULL,
                    uploaded_at TIMESTAMPTZ NOT NULL,
                    started_at TIMESTAMPTZ,
                    updated_at TIMESTAMPTZ NOT NULL,
                    completed_at TIMESTAMPTZ,
                    failure_code VARCHAR(80),
                    deleted_at TIMESTAMPTZ
                )
                """);
        statement.execute("""
                CREATE FUNCTION public.push_quality_execution_scope_v1(
                    p_project_id UUID,
                    p_run_id UUID
                ) RETURNS TEXT
                LANGUAGE sql STABLE SECURITY INVOKER
                SET search_path = pg_catalog, pg_temp
                AS $$
                    SELECT 'PRODUCTION'::text
                      FROM public.push_evaluation_runs run
                     WHERE run.project_id = p_project_id
                       AND run.id = p_run_id
                $$
                """);
        statement.execute("""
                CREATE VIEW push_quality_product_runs_v1 AS
                WITH db_time AS MATERIALIZED (
                    SELECT statement_timestamp() AS observed_at
                )
                SELECT run.*,
                       db_time.observed_at,
                       CASE
                           WHEN run.source_state <> 'AVAILABLE'
                           THEN run.source_state
                           WHEN run.source_artifact_uri IS NULL
                             OR btrim(run.source_artifact_uri) = ''
                           THEN 'EXPIRED'
                           WHEN run.started_at IS NULL
                            AND COALESCE(
                                run.draft_expires_at,
                                run.retention_deadline
                            ) <= db_time.observed_at
                           THEN 'EXPIRED'
                           WHEN run.started_at IS NOT NULL
                            AND run.status IN (
                                'COMPLETED', 'FAILED', 'CANCELLED'
                            )
                            AND (
                                run.source_expires_at IS NULL
                                OR run.source_expires_at
                                    <= db_time.observed_at
                            )
                           THEN 'EXPIRED'
                           ELSE 'AVAILABLE'
                       END::varchar(24) AS effective_source_state
                  FROM push_evaluation_runs run
                 CROSS JOIN db_time
                 WHERE run.deleted_at IS NULL
                """);
        statement.execute("""
                CREATE VIEW push_quality_product_runs_v1_api AS
                SELECT product.*
                  FROM push_quality_product_runs_v1 product
                """);
        statement.execute("""
                CREATE TABLE push_evaluation_jobs (
                    run_id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    status VARCHAR(24) NOT NULL,
                    checkpoint_row_number INTEGER NOT NULL,
                    attempt_count INTEGER NOT NULL,
                    next_attempt_at TIMESTAMPTZ NOT NULL,
                    pause_requested_at TIMESTAMPTZ,
                    failure_code VARCHAR(80)
                )
                """);
        statement.execute("""
                CREATE TABLE push_evaluation_state_events (
                    id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    run_id UUID NOT NULL,
                    sequence_number BIGINT NOT NULL,
                    previous_status VARCHAR(24),
                    new_status VARCHAR(24) NOT NULL,
                    reason_code VARCHAR(80),
                    occurred_at TIMESTAMPTZ NOT NULL
                )
                """);
        statement.execute("""
                CREATE TABLE push_row_evaluations (
                    id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    source_run_id UUID NOT NULL,
                    source_row_id UUID NOT NULL,
                    revision_number INTEGER NOT NULL,
                    status VARCHAR(24) NOT NULL,
                    execution_kind VARCHAR(40),
                    command_reason VARCHAR(120) NOT NULL DEFAULT 'SYSTEM_BATCH_EVALUATION',
                    created_at TIMESTAMPTZ NOT NULL
                )
                """);
        statement.execute("""
                CREATE TABLE push_evaluator_rerun_operations (
                    id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    source_run_id UUID NOT NULL,
                    evaluator_code VARCHAR(120) NOT NULL,
                    target_kind VARCHAR(8) NOT NULL CHECK (target_kind = 'AUDIT'),
                    row_id UUID,
                    status VARCHAR(24) NOT NULL,
                    target_count INTEGER NOT NULL,
                    completed_count INTEGER NOT NULL,
                    failed_count INTEGER NOT NULL,
                    created_at TIMESTAMPTZ NOT NULL,
                    completed_at TIMESTAMPTZ
                )
                """);
        statement.execute("""
                CREATE TABLE push_evaluator_rerun_targets (
                    id UUID PRIMARY KEY,
                    operation_id UUID NOT NULL,
                    project_id UUID NOT NULL,
                    source_run_id UUID NOT NULL,
                    source_row_id UUID NOT NULL,
                    source_row_evaluation_id UUID NOT NULL,
                    row_number INTEGER NOT NULL,
                    status VARCHAR(24) NOT NULL,
                    result_envelope_json JSONB
                )
                """);
        statement.execute("""
                CREATE TABLE push_semantic_batches (
                    id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    run_id UUID NOT NULL,
                    expected_references_json JSONB NOT NULL
                )
                """);
        statement.execute("""
                CREATE TABLE push_semantic_stage_attempts (
                    id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    run_id UUID NOT NULL,
                    row_evaluation_id UUID NOT NULL,
                    semantic_batch_id UUID NOT NULL,
                    semantic_task_type VARCHAR(80) NOT NULL,
                    status VARCHAR(32) NOT NULL,
                    input_tokens INTEGER NOT NULL,
                    output_tokens INTEGER NOT NULL,
                    latency_millis BIGINT NOT NULL
                )
                """);
        statement.execute("""
                CREATE TABLE push_evaluator_quality_attempt_members (
                    project_id UUID NOT NULL,
                    run_id UUID NOT NULL,
                    attempt_id UUID NOT NULL,
                    evaluator_version_id UUID NOT NULL,
                    allocation_method VARCHAR(80) NOT NULL,
                    allocation_fraction NUMERIC(20, 16) NOT NULL,
                    created_at TIMESTAMPTZ NOT NULL,
                    PRIMARY KEY (
                        project_id, run_id, attempt_id, evaluator_version_id
                    )
                )
                """);
        statement.execute("""
                CREATE TABLE push_semantic_llm_exchanges (
                    attempt_id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    run_id UUID NOT NULL,
                    token_usage_confirmed BOOLEAN NOT NULL,
                    input_tokens INTEGER,
                    output_tokens INTEGER,
                    input_processing_nanos BIGINT,
                    output_processing_nanos BIGINT,
                    provider_total_duration_nanos BIGINT,
                    provider_load_duration_nanos BIGINT
                )
                """);
        statement.execute("""
                CREATE TABLE push_evaluation_rows (
                    id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    run_id UUID NOT NULL,
                    row_number INTEGER NOT NULL,
                    user_id VARCHAR(512),
                    system_verdict VARCHAR(16),
                    effective_verdict VARCHAR(16),
                    quality_score NUMERIC(6,3),
                    max_severity VARCHAR(16),
                    requires_human_review BOOLEAN NOT NULL,
                    cluster_id UUID,
                    display_metrics_json JSONB NOT NULL DEFAULT '{}'::jsonb,
                    semantic_state VARCHAR(32) NOT NULL,
                    review_state VARCHAR(24) NOT NULL,
                    source_state VARCHAR(24) NOT NULL,
                    content_visibility VARCHAR(24) NOT NULL,
                    row_version BIGINT NOT NULL,
                    review_version BIGINT NOT NULL,
                    initial_row_evaluation_id UUID,
                    latest_row_evaluation_id UUID,
                    updated_at TIMESTAMPTZ NOT NULL
                )
                """);
        statement.execute("""
                CREATE TABLE push_evaluator_template_definitions (
                    evaluator_code VARCHAR(120) PRIMARY KEY,
                    label VARCHAR(200) NOT NULL,
                    description VARCHAR(2000) NOT NULL
                )
                """);
    }

    private static void seedReadModel(Statement statement) throws SQLException {
        statement.executeUpdate("""
                INSERT INTO push_evaluator_template_definitions (
                    evaluator_code, label, description
                ) VALUES
                    (
                        'TOV_TITLE_LENGTH',
                        'Длина заголовка',
                        'Проверяет длину заголовка пуша'
                    ),
                    (
                        'TOV_DESCRIPTION',
                        'Текст сообщения',
                        'Проверяет основной текст пуша'
                    )
                """);
        statement.executeUpdate("""
                INSERT INTO push_evaluation_runs (
                    id, project_id, audit_api_version,
                    source_sha256, source_state, retention_deadline,
                    preflight_summary_json, status, progress, total_rows,
                    processed_rows, partial_failure_count, total_score, verdict,
                    decision_version, run_type, version, created_at, uploaded_at,
                    started_at, updated_at, completed_at, failure_code,
                    input_snapshot_json
                ) VALUES (
                    '%s', '%s', 'V1', repeat('a', 64), 'AVAILABLE',
                    '2026-08-04T08:00:00Z',
                    $json${
                      "status":"READY",
                      "sourceFilename":"push-quality-annotated.csv",
                      "encoding":"UTF-8",
                      "delimiter":",",
                      "headers":[
                        "id","insight_title","insight_description",
                        "push_title","push_text"
                      ],
                      "totalRows":3,
                      "previewRowLimit":20,
                      "previewRows":[{
                        "id":"private-recipient",
                        "insight_title":"private segment",
                        "insight_description":"private reason",
                        "push_title":"private title",
                        "push_text":"private body"
                      }],
                      "inputSchema":{
                        "schemaVersion":"push-candidate-row-v2",
                        "requiredHeaders":["push_title","push_text"],
                        "ignoredHeaders":[],
                        "columnMapping":{
                          "id":"id",
                          "insightTitle":"insight_title",
                          "insightDescription":"insight_description",
                          "pushTitle":"push_title",
                          "pushText":"push_text"
                        }
                      },
                      "errors":[]
                    }$json$::jsonb,
                    'VALIDATING', 0.333333, 3, 1, 1, NULL, NULL,
                    0, 'INITIAL', 1,
                    '2026-07-28T08:00:00Z', '2026-07-28T08:00:00Z',
                    '2026-07-28T08:01:00Z', '2026-07-28T08:02:00Z',
                    NULL, NULL,
                    $json${
                      "profileRuntime":{
                        "profileFamilyId":"10000000-0000-0000-0000-000000000001",
                        "evaluatorPublication":{
                          "profileId":"20000000-0000-0000-0000-000000000001",
                          "profileVersion":1,
                          "publicationVersion":"push-evaluator-profile-v1-publication-v1",
                          "executionPlanDigest":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
                          "bindings":[{
                            "evaluatorCode":"TOV_TITLE_LENGTH",
                            "evaluatorVersionId":"30000000-0000-0000-0000-000000000001",
                            "evaluatorVersion":1,
                            "familyCode":"TONE_OF_VOICE",
                            "taskType":"CONFIGURABLE_EVALUATOR_EXECUTE",
                            "executionConfiguration":{
                              "mechanism":"DETERMINISTIC"
                            }
                          },{
                            "evaluatorCode":"TOV_DESCRIPTION",
                            "evaluatorVersionId":"30000000-0000-0000-0000-000000000002",
                            "evaluatorVersion":1,
                            "familyCode":"TONE_OF_VOICE",
                            "taskType":"CONFIGURABLE_EVALUATOR_EXECUTE"
                          }]
                        }
                      }
                    }$json$::jsonb
                )
                """.formatted(RUN_ID, PROJECT_ID));
        statement.executeUpdate("""
                INSERT INTO push_evaluation_runs (
                    id, project_id, owner_id, audit_api_version,
                    source_artifact_uri, source_sha256, source_state,
                    retention_deadline, draft_expires_at,
                    preflight_summary_json, status, progress, total_rows,
                    processed_rows, partial_failure_count, decision_version,
                    run_type, version, created_at, uploaded_at, updated_at
                ) VALUES (
                    '%s', '%s', 'metadata-owner', 'V3',
                    'db://metadata-source', repeat('e', 64), 'AVAILABLE',
                    statement_timestamp() + interval '1 day',
                    statement_timestamp() + interval '1 day',
                    '{}'::jsonb, 'UPLOADED', 0, 0, 0, 0, 0,
                    'INITIAL', 0, statement_timestamp(),
                    statement_timestamp(), statement_timestamp()
                )
                """.formatted(METADATA_DRAFT_ID, PROJECT_ID));
        statement.executeUpdate("""
                UPDATE push_evaluation_runs
                   SET audit_name = 'Launch readiness audit',
                       audit_description = 'Checks for launch notifications'
                 WHERE id = '%s'
                """.formatted(RUN_ID));
        statement.executeUpdate("""
                INSERT INTO push_evaluation_runs (
                    id, project_id, audit_api_version, source_sha256, source_state,
                    retention_deadline, draft_expires_at, source_expires_at,
                    metadata_expires_at, retention_policy_version,
                    preflight_summary_json, status, progress, total_rows,
                    processed_rows, partial_failure_count, total_score, verdict,
                    decision_version, run_type, version, created_at, uploaded_at,
                    started_at, updated_at, completed_at, failure_code
                )
                SELECT
                    '%s', project_id, 'V1', source_sha256, 'AVAILABLE',
                    '2099-01-01T00:00:00Z', NULL,
                    clock_timestamp() - interval '1 second',
                    clock_timestamp() + interval '365 days',
                    'push-retention-v1',
                    preflight_summary_json, 'COMPLETED', 1, 1, 1, 0,
                    90, 'PASS', 1, run_type, 2, created_at, uploaded_at,
                    clock_timestamp() - interval '2 seconds',
                    clock_timestamp() - interval '1 second',
                    clock_timestamp() - interval '1 second', NULL
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(EXPIRED_RUN_ID, RUN_ID));
        statement.executeUpdate("""
                INSERT INTO push_evaluation_runs (
                    id, project_id, audit_api_version, source_sha256,
                    source_state, retention_deadline,
                    preflight_summary_json, status, progress, total_rows,
                    processed_rows, partial_failure_count, total_score, verdict,
                    decision_version, run_type, version, created_at, uploaded_at,
                    started_at, updated_at, completed_at, failure_code
                )
                SELECT
                    '%s', '%s', 'V1', source_sha256, 'DELETED',
                    retention_deadline,
                    $json${
                      "status":"READY",
                      "encoding":"UTF-8",
                      "delimiter":",",
                      "headers":["id","short_title","short_text"],
                      "totalRows":1,
                      "previewRowLimit":20,
                      "previewRows":[],
                      "proposedColumnMapping":{
                        "userId":"id",
                        "title":"short_title",
                        "description":"short_text"
                      },
                      "errors":[]
                    }$json$::jsonb,
                    'COMPLETED', 1, 1, 1, 0, 90, 'PASS', 1,
                    run_type, 2, created_at, uploaded_at, started_at,
                    updated_at, completed_at, NULL
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(LEGACY_RUN_ID, OTHER_PROJECT_ID, RUN_ID));
        statement.executeUpdate("""
                INSERT INTO push_evaluation_runs (
                    id, project_id, source_artifact_uri, source_sha256,
                    source_state, retention_deadline, draft_expires_at,
                    source_expires_at, metadata_expires_at,
                    retention_policy_version, preflight_summary_json, status,
                    progress, total_rows, processed_rows,
                    partial_failure_count, total_score, verdict,
                    decision_version, run_type, version, created_at,
                    uploaded_at, started_at, updated_at, completed_at,
                    failure_code, deleted_at
                )
                SELECT '%s', project_id, source_artifact_uri, source_sha256,
                       source_state, retention_deadline, draft_expires_at,
                       source_expires_at, metadata_expires_at,
                       retention_policy_version, preflight_summary_json,
                       status, progress, total_rows, processed_rows,
                       partial_failure_count, total_score, verdict,
                       decision_version, run_type, version, created_at,
                       uploaded_at, started_at, updated_at, completed_at,
                       failure_code, clock_timestamp()
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(TOMBSTONE_RUN_ID, EXPIRED_RUN_ID));
        statement.executeUpdate("""
                INSERT INTO push_evaluation_jobs (
                    run_id, project_id, status, checkpoint_row_number,
                    attempt_count, next_attempt_at, failure_code
                ) VALUES (
                    '%s', '%s', 'QUEUED', 2, 2,
                    '2026-07-28T08:03:00Z', NULL
                )
                """.formatted(RUN_ID, PROJECT_ID));
        statement.executeUpdate("""
                INSERT INTO push_evaluation_state_events (
                    id, project_id, run_id, sequence_number, previous_status,
                    new_status, reason_code, occurred_at
                ) VALUES
                    (
                        gen_random_uuid(), '%s', '%s', 2, 'UPLOADED',
                        'VALIDATING', 'EXPLICIT_START', '2026-07-28T08:01:00Z'
                    ),
                    (
                        gen_random_uuid(), '%s', '%s', 1, NULL,
                        'UPLOADED', 'UPLOAD_PREFLIGHT_COMPLETED',
                        '2026-07-28T08:00:00Z'
                    )
                """.formatted(PROJECT_ID, RUN_ID, PROJECT_ID, RUN_ID));
        statement.executeUpdate("""
                INSERT INTO push_row_evaluations (
                    id, project_id, source_run_id, source_row_id,
                    revision_number, status, created_at
                ) VALUES
                (
                    '%s', '%s', '%s', '%s', 1, 'COMPLETED',
                    '2026-07-28T08:01:10Z'
                ),
                (
                    '%s', '%s', '%s', '%s', 2, 'COMPLETED',
                    '2026-07-28T08:01:20Z'
                ),
                (
                    '%s', '%s', '%s', '%s', 3, 'FAILED',
                    '2026-07-28T08:01:30Z'
                ),
                (
                    '%s', '%s', '%s', '%s', 1, 'EVALUATING',
                    '2026-07-28T08:01:40Z'
                )
                """.formatted(
                        INITIAL_EVALUATION_ID,
                        PROJECT_ID,
                        RUN_ID,
                        ROW_ONE_ID,
                        LATEST_EVALUATION_ID,
                        PROJECT_ID,
                        RUN_ID,
                        ROW_ONE_ID,
                        MISMATCHED_EVALUATION_ID,
                        PROJECT_ID,
                        UUID.randomUUID(),
                        ROW_ONE_ID,
                        ACTIVE_EVALUATION_ID,
                        PROJECT_ID,
                        RUN_ID,
                        ROW_TWO_ID
                ));
        statement.executeUpdate(rowInsert(
                RUN_ID,
                ROW_THREE_ID,
                3,
                "PASS",
                null,
                null
        ));
        statement.executeUpdate(rowInsert(
                RUN_ID,
                ROW_ONE_ID,
                1,
                "REVIEW",
                INITIAL_EVALUATION_ID,
                LATEST_EVALUATION_ID
        ));
        statement.executeUpdate(rowInsert(
                RUN_ID,
                ROW_TWO_ID,
                2,
                "WARN",
                null,
                MISMATCHED_EVALUATION_ID
        ));
        statement.executeUpdate(rowInsert(
                EXPIRED_RUN_ID,
                EXPIRED_ROW_ID,
                1,
                "PASS",
                null,
                null
        ));
        statement.executeUpdate("""
                UPDATE push_evaluation_rows
                   SET quality_score = CASE row_number
                       WHEN 1 THEN 91.250
                       WHEN 2 THEN 80.750
                       WHEN 3 THEN 80.750
                       ELSE quality_score
                   END
                 WHERE run_id = '%s'
                """.formatted(RUN_ID));
        statement.executeUpdate("""
                UPDATE push_evaluation_rows
                   SET display_metrics_json = CASE row_number
                       WHEN 2 THEN $json${
                         "evaluatorResults":[
                           {
                             "evaluatorCode":"TOV_TITLE_LENGTH",
                             "status":"COMPLETED",
                             "applicable":true,
                             "executionStatus":"COMPLETED",
                             "score":2,
                             "reason":"Низкая тестовая оценка"
                           },
                           {
                             "evaluatorCode":"TOV_DESCRIPTION",
                             "status":"COMPLETED",
                             "applicable":true,
                             "executionStatus":"COMPLETED",
                             "score":98,
                             "reason":"Высокая тестовая оценка"
                           }
                         ]
                       }$json$::jsonb
                       WHEN 3 THEN $json${
                         "evaluatorResults":[
                           {
                             "evaluatorCode":"TOV_TITLE_LENGTH",
                             "status":"COMPLETED",
                             "applicable":true,
                             "executionStatus":"COMPLETED",
                             "score":0,
                             "reason":"Минимальная тестовая оценка"
                           },
                           {
                             "evaluatorCode":"TOV_DESCRIPTION",
                             "status":"COMPLETED",
                             "applicable":true,
                             "executionStatus":"COMPLETED",
                             "score":100,
                             "reason":"Максимальная тестовая оценка"
                           }
                         ]
                       }$json$::jsonb
                       ELSE display_metrics_json
                   END
                 WHERE run_id = '%s'
                   AND row_number IN (2, 3)
                """.formatted(RUN_ID));
        statement.executeUpdate("""
                UPDATE push_evaluation_rows
                   SET display_metrics_json = $json${
                         "evaluatorResults":[{
                           "evaluatorCode":"TOV_TITLE_LENGTH",
                           "status":"COMPLETED",
                           "applicable":true,
                           "executionStatus":"COMPLETED",
                           "score":88,
                           "reason":"Заголовок соответствует лимиту"
                         }]
                       }$json$::jsonb
                 WHERE id = '%s'
                """.formatted(ROW_ONE_ID));
        statement.executeUpdate("""
                INSERT INTO push_semantic_batches (
                    id, project_id, run_id, expected_references_json
                ) VALUES
                    (
                        '%s', '%s', '%s',
                        '[{"itemRef":"evaluator:row-1:tov_title_length"}]'
                    ),
                    (
                        '%s', '%s', '%s',
                        '[{"itemRef":"evaluator:row-1:tov_description"}]'
                    )
                """.formatted(
                        BATCH_ONE_ID,
                        PROJECT_ID,
                        RUN_ID,
                        BATCH_TWO_ID,
                        PROJECT_ID,
                        RUN_ID
                ));
        statement.executeUpdate("""
                INSERT INTO push_semantic_stage_attempts (
                    id, project_id, run_id, row_evaluation_id,
                    semantic_batch_id, semantic_task_type, status,
                    input_tokens, output_tokens, latency_millis
                ) VALUES
                    (
                        '%s', '%s', '%s', '%s',
                        '%s',
                        'CONFIGURABLE_EVALUATOR_EXECUTE', 'COMPLETED',
                        1000, 500, 800
                    ),
                    (
                        '%s', '%s', '%s', '%s',
                        '%s',
                        'CONFIGURABLE_EVALUATOR_EXECUTE', 'COMPLETED',
                        200, 142, 900
                    )
                """.formatted(
                        ATTEMPT_ONE_ID,
                        PROJECT_ID,
                        RUN_ID,
                        INITIAL_EVALUATION_ID,
                        BATCH_ONE_ID,
                        ATTEMPT_TWO_ID,
                        PROJECT_ID,
                        RUN_ID,
                        LATEST_EVALUATION_ID,
                        BATCH_TWO_ID
                ));
        statement.executeUpdate("""
                INSERT INTO push_evaluator_quality_attempt_members (
                    project_id, run_id, attempt_id, evaluator_version_id,
                    allocation_method, allocation_fraction, created_at
                ) VALUES
                    (
                        '%s', '%s', '%s',
                        '30000000-0000-0000-0000-000000000001',
                        'SINGLE', 1, clock_timestamp()
                    ),
                    (
                        '%s', '%s', '%s',
                        '30000000-0000-0000-0000-000000000002',
                        'SINGLE', 1, clock_timestamp()
                    )
                """.formatted(
                        PROJECT_ID,
                        RUN_ID,
                        ATTEMPT_ONE_ID,
                        PROJECT_ID,
                        RUN_ID,
                        ATTEMPT_TWO_ID
                ));
        statement.executeUpdate("""
                INSERT INTO push_semantic_llm_exchanges (
                    attempt_id, project_id, run_id,
                    token_usage_confirmed, input_tokens, output_tokens,
                    input_processing_nanos, output_processing_nanos,
                    provider_total_duration_nanos,
                    provider_load_duration_nanos
                ) VALUES
                    (
                        '%s', '%s', '%s',
                        TRUE, 1000, 500,
                        500000000, 2000000000, 5000000000, 1000000000
                    ),
                    (
                        '%s', '%s', '%s',
                        TRUE, 200, 142,
                        100000000, 1000000000, 1600000000, 200000000
                    )
                """.formatted(
                        ATTEMPT_ONE_ID,
                        PROJECT_ID,
                        RUN_ID,
                        ATTEMPT_TWO_ID,
                        PROJECT_ID,
                        RUN_ID
                ));
        statement.executeUpdate("""
                INSERT INTO push_row_evaluations (
                    id, project_id, source_run_id, source_row_id,
                    revision_number, status, execution_kind, created_at
                ) VALUES
                    (
                        '%s', '%s', '%s', '%s', 99, 'COMPLETED',
                        'EVALUATOR_RERUN', '2026-07-28T09:02:00Z'
                    )
                """.formatted(
                        AUDIT_RERUN_ANCHOR_ID,
                        PROJECT_ID,
                        RUN_ID,
                        ROW_ONE_ID
                ));
        statement.executeUpdate("""
                INSERT INTO push_evaluator_rerun_operations (
                    id, project_id, source_run_id, evaluator_code,
                    target_kind, row_id, status, target_count,
                    completed_count, failed_count, created_at, completed_at
                ) VALUES
                    (
                        '%s', '%s', '%s', 'TOV_DESCRIPTION', 'AUDIT', NULL,
                        'PARTIAL', 3, 2, 1,
                        '2026-07-28T09:00:00Z', '2026-07-28T09:00:30Z'
                    )
                """.formatted(
                        AUDIT_RERUN_OPERATION_ID,
                        PROJECT_ID,
                        RUN_ID
                ));
        statement.executeUpdate("""
                INSERT INTO push_evaluator_rerun_targets (
                    id, operation_id, project_id, source_run_id,
                    source_row_id, source_row_evaluation_id, row_number,
                    status, result_envelope_json
                ) VALUES
                    (
                        '%s', '%s', '%s', '%s', '%s', '%s', 1,
                        'COMPLETED',
                        '{"evaluatorCode":"TOV_DESCRIPTION","status":"COMPLETED","score":31}'
                    )
                """.formatted(
                        AUDIT_RERUN_ANCHOR_ID,
                        AUDIT_RERUN_OPERATION_ID,
                        PROJECT_ID,
                        RUN_ID,
                        ROW_ONE_ID,
                        LATEST_EVALUATION_ID
                ));
    }

    private static String rowInsert(
            UUID runId,
            UUID rowId,
            int rowNumber,
            String verdict,
            UUID initialEvaluationId,
            UUID latestEvaluationId
    ) {
        return """
                INSERT INTO push_evaluation_rows (
                    id, project_id, run_id, row_number, system_verdict,
                    effective_verdict, quality_score, max_severity,
                    requires_human_review, semantic_state, review_state,
                    source_state, content_visibility, row_version, review_version,
                    initial_row_evaluation_id, latest_row_evaluation_id, updated_at
                ) VALUES (
                    '%s', '%s', '%s', %d, '%s', '%s', 75.125, 'HIGH',
                    true, 'COMPLETED', 'UNREVIEWED',
                    'AVAILABLE', 'AVAILABLE', 1, 0,
                    %s, %s, '2026-07-28T08:02:00Z'
                )
                """.formatted(
                rowId,
                PROJECT_ID,
                runId,
                rowNumber,
                verdict,
                verdict,
                sqlUuid(initialEvaluationId),
                sqlUuid(latestEvaluationId)
        );
    }

    private static String sqlUuid(UUID value) {
        return value == null ? "NULL" : "'" + value + "'";
    }
}
