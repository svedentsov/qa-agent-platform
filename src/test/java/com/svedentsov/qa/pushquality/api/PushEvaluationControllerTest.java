package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.PushUploadSource;
import com.svedentsov.qa.pushquality.application
        .PushAuditTransportVersionService;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationRescoreService;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationStartService;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationUploadService;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationUploadService.SourceCsvDownload;
import com.svedentsov.qa.pushquality.api.PushRunApiContracts.RescoreEvaluationRequest;
import com.svedentsov.qa.pushquality.application.PushCorrectedRunService;
import com.svedentsov.qa.pushquality.application.PushEvaluationExportService;
import com.svedentsov.qa.pushquality.application.PushEvaluationExportService.CreatedExport;
import com.svedentsov.qa.pushquality.application.PushEvaluationExportService.DownloadExport;
import com.svedentsov.qa.pushquality.application.PushEvaluationExportService.GeneratedExport;
import com.svedentsov.qa.pushquality.application.PushEvaluationLifecycleService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorResultsQueryService;
import com.svedentsov.qa.pushquality.application.PushMetricQueryService;
import com.svedentsov.qa.pushquality.application.PushRowDetailService;
import com.svedentsov.qa.pushquality.application.PushRowEvaluationService;
import com.svedentsov.qa.pushquality.application
        .PushSourceRowSummaryService;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.CommandResult;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.CommandType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.Disposition;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts
        .CreatedRun;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.InputSchemaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Preflight;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PreflightStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .EvaluationProfileOption;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.ContentVisibility;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.JobDiagnostic;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.JobStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.ReviewState;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .RowEvaluationStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RunHistoryItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RunHistoryPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SemanticState;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.StatusProjection;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts
        .AllEvaluatorRowItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts
        .AllEvaluatorRowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts
        .AllEvaluatorRowsSortField;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts
        .AllEvaluatorRowsSortOrder;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts
        .EvaluatorRowStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts
        .EvaluatorRowStatusCount;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts
        .EvaluatorSummaryStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts
        .TriageMatrixCell;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts
        .TriageMatrixColumn;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts
        .TriageMatrixPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts
        .TriageMatrixRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts
        .TriageResultPresence;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportJob;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportStatus;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportType;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.PushEvaluationFilter;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotRowsPage;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotSelection;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.DetailReviewState;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .ContentProjection;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .DetailContentVisibility;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ReviewAction;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ReviewResult;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.RowDetail;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts
        .PushSourceRowSummaryPage;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts
        .SourceRowSummary;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application
        .PushAuditTransportVersionService.ApiVersion.V1;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushEvaluationControllerTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "70000000-0000-0000-0000-000000000001"
    );
    private static final UUID RUN_ID = UUID.fromString(
            "70000000-0000-0000-0000-000000000002"
    );
    private static final UUID PROFILE_ID = UUID.fromString(
            "70000000-0000-0000-0000-000000000003"
    );
    private static final UUID PROFILE_FAMILY_ID = UUID.fromString(
            "34000000-0000-0000-0000-000000000007"
    );
    private static final UUID PROVIDER_ID = UUID.fromString(
            "70000000-0000-0000-0000-000000000004"
    );
    private static final UUID ROW_ID = UUID.fromString(
            "70000000-0000-0000-0000-000000000005"
    );
    private static final UUID ROW_EVALUATION_ID = UUID.fromString(
            "70000000-0000-0000-0000-000000000006"
    );

    private PushEvaluationUploadService uploads;
    private PushEvaluationStartService starts;
    private PushEvaluationRescoreService rescores;
    private PushAuditTransportVersionService versions;
    private PushEvaluationLifecycleService lifecycle;
    private PushEvaluationExportService exports;
    private PushRowDetailService rowDetails;
    private PushSourceRowSummaryService rowSummaries;
    private PushRowEvaluationService rowEvaluations;
    private PushCorrectedRunService correctedRuns;
    private PushMetricQueryService metricQueries;
    private PushEvaluationFilterParser filterParser;
    private WebTestClient client;

    @BeforeEach
    void setUp() {
        uploads = mock(PushEvaluationUploadService.class);
        starts = mock(PushEvaluationStartService.class);
        rescores = mock(PushEvaluationRescoreService.class);
        versions = mock(PushAuditTransportVersionService.class);
        lifecycle = mock(PushEvaluationLifecycleService.class);
        exports = mock(PushEvaluationExportService.class);
        rowDetails = mock(PushRowDetailService.class);
        rowSummaries = mock(PushSourceRowSummaryService.class);
        rowEvaluations = mock(PushRowEvaluationService.class);
        correctedRuns = mock(PushCorrectedRunService.class);
        metricQueries = mock(PushMetricQueryService.class);
        filterParser = new PushEvaluationFilterParser();
        when(rowSummaries.load(any(), any())).thenAnswer(invocation -> {
            RowsPage rows = invocation.getArgument(0);
            return Mono.just(new PushSourceRowSummaryPage(
                    rows,
                    rows.items().stream()
                            .map(row -> new SourceRowSummary(
                                    row.rowId(),
                                    row.latestRowEvaluationId(),
                                    "customer-00000000",
                                    row.sourceState(),
                                    DetailContentVisibility.FULL,
                                    row.latestRowEvaluationId() == null
                                            ? null
                                            : new ContentProjection(
                                                    "Safe title",
                                                    "Safe description"
                                            )
                            ))
                            .toList()
            ));
        });
        when(metricQueries.selection(eq(RUN_ID), isNull(), any()))
                .thenAnswer(invocation -> Mono.just(snapshotSelection(
                        invocation.getArgument(2)
                )));
        when(metricQueries.reportableSelection(
                eq(RUN_ID),
                isNull(),
                any()
        )).thenAnswer(invocation -> Mono.just(snapshotSelection(
                invocation.getArgument(2)
        )));
        when(versions.requireStart(any(), any(), any()))
                .thenReturn(Mono.empty());
        when(versions.requireRun(any(), any())).thenReturn(Mono.empty());
        when(versions.profiles(any(), any(), any()))
                .thenAnswer(invocation -> invocation.getArgument(1));
        client = WebTestClient.bindToController(
                new PushRunController(uploads, starts, rescores, lifecycle, versions),
                new PushRowController(
                        versions,
                        lifecycle,
                        metricQueries,
                        filterParser,
                        rowDetails,
                        rowSummaries,
                        new PushEvaluatorResultsQueryService(lifecycle, rowSummaries),
                        rowEvaluations,
                        correctedRuns
                ),
                new PushExportController(
                        versions,
                        exports,
                        metricQueries,
                        filterParser
                ),
                new PushMetricsController(
                        versions,
                        metricQueries,
                        filterParser
                )
        ).build();
    }

    @Test
    void admitsCorrectedRunFromExactEditedRevision() {
        UUID childRunId = UUID.fromString(
                "70000000-0000-0000-0000-000000000007"
        );
        UUID rootRunId = UUID.fromString(
                "70000000-0000-0000-0000-000000000008"
        );
        UUID originRowId = UUID.fromString(
                "70000000-0000-0000-0000-000000000009"
        );
        when(correctedRuns.create(
                eq(RUN_ID),
                eq(ROW_ID),
                eq("\"push-decision-12\""),
                eq("corrected-key"),
                any()
        )).thenReturn(Mono.just(new CreatedRun(
                childRunId,
                RUN_ID,
                rootRunId,
                originRowId,
                RunType.ROW_CORRECTION,
                RunStatus.VALIDATING,
                false,
                Instant.parse("2026-07-29T10:00:00Z")
        )));

        client.post()
                .uri("/api/v1/push-evaluations/{runId}/rows/{rowId}"
                                + "/corrected-runs",
                        RUN_ID,
                        ROW_ID)
                .header("If-Match", "\"push-decision-12\"")
                .header("Idempotency-Key", "corrected-key")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of(
                        "rowEvaluationId",
                        ROW_EVALUATION_ID.toString(),
                        "reason",
                        "approved correction"
                ))
                .exchange()
                .expectStatus().isAccepted()
                .expectHeader().valueEquals(
                        "Location",
                        "/api/v1/push-evaluations/" + childRunId
                )
                .expectHeader().valueEquals(
                        "Cache-Control",
                        "no-store"
                )
                .expectBody()
                .jsonPath("$.runId").isEqualTo(childRunId.toString())
                .jsonPath("$.parentRunId").isEqualTo(RUN_ID.toString())
                .jsonPath("$.rootRunId").isEqualTo(rootRunId.toString())
                .jsonPath("$.runType").isEqualTo("ROW_CORRECTION")
                .jsonPath("$.evaluationScope")
                .isEqualTo("FULL_BATCH_SNAPSHOT")
                .jsonPath("$.changedOriginRowId")
                .isEqualTo(originRowId.toString())
                .jsonPath("$.status").isEqualTo("VALIDATING")
                .jsonPath("$.replayed").isEqualTo(false);

        verify(correctedRuns).create(
                eq(RUN_ID),
                eq(ROW_ID),
                eq("\"push-decision-12\""),
                eq("corrected-key"),
                org.mockito.ArgumentMatchers.argThat(request ->
                        request.rowEvaluationId().equals(ROW_EVALUATION_ID)
                                && request.reason().equals(
                                "approved correction"
                        ))
        );
    }

    @Test
    void listsOnlyProjectOptionsAlreadyAuthorizedByTheApplication() {
        when(uploads.listAccessibleProjects()).thenReturn(Flux.just(
                new PushEvaluationUploadService.ProjectOption(
                        PROJECT_ID,
                        "Mobile campaigns"
                )
        ));

        client.get()
                .uri("/api/v1/push-quality/projects")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].id")
                .isEqualTo(PROJECT_ID.toString())
                .jsonPath("$[0].name")
                .isEqualTo("Mobile campaigns");

        verify(uploads).listAccessibleProjects();
    }

    @Test
    void listsProjectScopedPublishedProfilesForTheUploadForm() {
        when(starts.listConfigurableProfiles(PROJECT_ID)).thenReturn(Flux.just(
                new EvaluationProfileOption(
                        PROFILE_ID,
                        PROFILE_FAMILY_ID,
                        "Default mobile quality",
                        3,
                        true,
                        "DECISION"
                )
        ));

        client.get()
                .uri(
                        "/api/v1/projects/{projectId}"
                                + "/push-evaluation-profiles",
                        PROJECT_ID
                )
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].id")
                .isEqualTo(PROFILE_ID.toString())
                .jsonPath("$[0].profileFamilyId")
                .isEqualTo(PROFILE_FAMILY_ID.toString())
                .jsonPath("$[0].name")
                .isEqualTo("Default mobile quality")
                .jsonPath("$[0].version")
                .isEqualTo(3)
                .jsonPath("$[0].defaultProfile")
                .isEqualTo(true)
                .jsonPath("$[0].aiMode")
                .isEqualTo("DECISION");

        verify(starts).listConfigurableProfiles(PROJECT_ID);
    }

    @Test
    void downloadsThePreviouslyUploadedSourceCsvWithoutCaching() {
        byte[] csv = "user_id,title,description\nu-1,Hello,World\n"
                .getBytes(StandardCharsets.UTF_8);
        when(uploads.downloadSource(eq(RUN_ID), any())).thenReturn(
                Mono.just(new SourceCsvDownload(
                        "push-quality-source-" + RUN_ID + ".csv",
                        Flux.just(
                                DefaultDataBufferFactory.sharedInstance
                                        .wrap(csv)
                        )
                ))
        );

        client.get()
                .uri(
                        "/api/v1/push-evaluations/{runId}/source",
                        RUN_ID
                )
                .accept(new MediaType(
                        "text",
                        "csv",
                        StandardCharsets.UTF_8
                ))
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentType(
                        new MediaType(
                                "text",
                                "csv",
                                StandardCharsets.UTF_8
                        )
                )
                .expectHeader().valueEquals(
                        "Cache-Control",
                        "no-store"
                )
                .expectHeader().valueMatches(
                        "Content-Disposition",
                        "attachment;.*push-quality-source-" + RUN_ID
                                + "\\.csv.*"
                )
                .expectBody(byte[].class)
                .isEqualTo(csv);

        verify(uploads).downloadSource(eq(RUN_ID), any());
    }

    @Test
    void listsProjectScopedEvaluationHistoryWithResultLinks() {
        Instant createdAt = Instant.parse("2026-07-29T03:00:00Z");
        when(lifecycle.history(PROJECT_ID, 0, 20))
                .thenReturn(Mono.just(new RunHistoryPage(
                        PROJECT_ID,
                        0,
                        20,
                        1,
                        1,
                        List.of(new RunHistoryItem(
                                RUN_ID,
                                "a".repeat(64),
                                "push-quality-annotated.csv",
                                SourceState.AVAILABLE,
                                RunStatus.COMPLETED,
                                1,
                                3,
                                3,
                                153,
                                153,
                                 1200,
                                 642,
                                 3,
                                 1_500,
                                 3,
                                 400L,
                                 1_100L,
                                 1_000.0,
                                 194.5,
                                 3,
                                 1_600L,
                                 100L,
                                 300L,
                                 500L,
                                 400L,
                                 800.0,
                                 1_000.0,
                                 9_000,
                                 82.25,
                                com.svedentsov.qa.pushquality.domain
                                        .PushEvaluationAggregationContracts
                                        .Verdict.REVIEW,
                                RunType.INITIAL,
                                createdAt,
                                createdAt.plusSeconds(1),
                                createdAt.plusSeconds(10),
                                createdAt.plusSeconds(10),
                                "Push quality audit",
                                "History fixture description"
                        ))
                )));

        client.get()
                .uri(
                        "/api/v1/projects/{projectId}"
                                + "/push-evaluations?page=0&size=20",
                        PROJECT_ID
                )
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.projectId")
                .isEqualTo(PROJECT_ID.toString())
                .jsonPath("$.totalItems")
                .isEqualTo(1)
                .jsonPath("$.items[0].runId")
                .isEqualTo(RUN_ID.toString())
                .jsonPath("$.items[0].sourceFilename")
                .isEqualTo("push-quality-annotated.csv")
                .jsonPath("$.items[0].status")
                .isEqualTo("COMPLETED")
                .jsonPath("$.items[0].verdict")
                .isEqualTo("REVIEW")
                .jsonPath("$.items[0].inputTokens")
                .isEqualTo(1200)
                .jsonPath("$.items[0].outputTokens")
                .isEqualTo(642)
                .jsonPath("$.items[0].totalTokens")
                .isEqualTo(1842)
                .jsonPath("$.items[0].completedChecks")
                .isEqualTo(153)
                .jsonPath("$.items[0].totalChecks")
                .isEqualTo(153)
                .jsonPath("$.items[0].llmCallCount")
                .isEqualTo(3)
                .jsonPath("$.items[0].llmAverageLatencyMillis")
                .isEqualTo(1500)
                .jsonPath("$.items[0].llmTimingCallCount")
                .isEqualTo(3)
                .jsonPath("$.items[0].llmAverageInputProcessingMillis")
                .isEqualTo(400)
                .jsonPath("$.items[0].llmAverageOutputProcessingMillis")
                .isEqualTo(1100)
                .jsonPath("$.items[0].llmAverageInputTokensPerSecond")
                .isEqualTo(1000.0)
                .jsonPath("$.items[0].llmAverageOutputTokensPerSecond")
                .isEqualTo(194.5)
                .jsonPath("$.items[0].llmLifecycleTimingCallCount")
                .isEqualTo(3)
                .jsonPath("$.items[0].llmAverageProviderTotalMillis")
                .isEqualTo(1600)
                .jsonPath("$.items[0].llmAverageProviderLoadMillis")
                .isEqualTo(100)
                .jsonPath("$.items[0].llmMaximumProviderLoadMillis")
                .isEqualTo(300)
                .jsonPath("$.items[0].llmAverageEffectiveInputMillis")
                .isEqualTo(500)
                .jsonPath("$.items[0].llmAverageWarmInputMillis")
                .isEqualTo(400)
                .jsonPath("$.items[0].llmEffectiveInputTokensPerSecond")
                .isEqualTo(800.0)
                .jsonPath("$.items[0].llmWarmInputTokensPerSecond")
                .isEqualTo(1000.0)
                .jsonPath("$.items[0].durationMillis")
                .isEqualTo(9000)
                .jsonPath("$.items[0].resultUrl")
                .isEqualTo(
                        "/ai-agent-testing/push-quality/" + RUN_ID
                );

        verify(lifecycle).history(PROJECT_ID, 0, 20);
    }

    @Test
    void rowDetailReturnsRowEtagAndNoStore() {
        UUID rowId = UUID.randomUUID();
        RowDetail detail = mock(RowDetail.class);
        when(detail.etag()).thenReturn("\"push-row-7\"");
        when(rowDetails.latest(RUN_ID, rowId))
                .thenReturn(Mono.just(detail));

        client.get()
                .uri("/api/v1/push-evaluations/{runId}/rows/{rowId}",
                        RUN_ID, rowId)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("ETag", "\"push-row-7\"")
                .expectHeader().valueMatches(
                        "Cache-Control",
                        ".*no-store.*"
                );
    }

    @Test
    void reviewParsesStrongReviewEtagAndReturnsNextVersion() {
        UUID rowId = UUID.randomUUID();
        UUID evaluationId = UUID.randomUUID();
        ReviewResult result = new ReviewResult(
                evaluationId,
                ReviewAction.BLOCK_ROW,
                null,
                com.svedentsov.qa.pushquality.domain
                        .PushEvaluationAggregationContracts.Verdict.REVIEW,
                com.svedentsov.qa.pushquality.domain
                        .PushEvaluationAggregationContracts.Verdict.BLOCK,
                DetailReviewState.OVERRIDDEN,
                3,
                Instant.parse("2026-07-28T11:30:00Z")
        );
        when(rowDetails.review(
                eq(RUN_ID),
                eq(rowId),
                eq(evaluationId),
                eq(2L),
                eq(ReviewAction.BLOCK_ROW),
                eq(null),
                eq("Release policy"),
                eq("a".repeat(64))
        )).thenReturn(Mono.just(result));

        client.post()
                .uri(
                        "/api/v1/push-evaluations/{runId}/rows/{rowId}"
                                + "/evaluations/{evaluationId}/review",
                        RUN_ID,
                        rowId,
                        evaluationId
                )
                .header("If-Match", "\"push-review-2\"")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "action": "BLOCK_ROW",
                          "reason": "Release policy",
                          "manualDraftHash": "%s"
                        }
                        """.formatted("a".repeat(64)))
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(
                        "ETag",
                        "\"push-review-3\""
                )
                .expectBody()
                .jsonPath("$.effectiveVerdict").isEqualTo("BLOCK")
                .jsonPath("$.reviewVersion").isEqualTo(3);
    }

    @Test
    void reviewRequiresIfMatch() {
        client.post()
                .uri(
                        "/api/v1/push-evaluations/{runId}/rows/{rowId}"
                                + "/evaluations/{evaluationId}/review",
                        RUN_ID,
                        UUID.randomUUID(),
                        UUID.randomUUID()
                )
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"action":"BLOCK_ROW","reason":"Policy"}
                        """)
                .exchange()
                .expectStatus().isEqualTo(428);
    }

    @Test
    void uploadReturnsCreatedDraftAndNeverClaimsEvaluationStarted() {
        Run draft = run(RunStatus.UPLOADED, null, 0, null);
        when(uploads.upload(eq(PROJECT_ID), any())).thenReturn(Mono.just(draft));
        when(lifecycle.status(RUN_ID)).thenReturn(Mono.just(
                statusProjection(RunStatus.UPLOADED, null)
        ));
        client.post()
                .uri("/api/v1/projects/{projectId}/push-evaluations", PROJECT_ID)
                .contentType(MediaType.TEXT_PLAIN)
                .header(PushRunController.FILENAME_HEADER, "pushes.csv")
                .bodyValue(
                        "user_id,title,description\nu-1,Hello,World\n"
                )
                .exchange()
                .expectStatus().isCreated()
                .expectHeader().valueEquals("ETag", "\"push-draft-0\"")
                .expectHeader().valueEquals(
                        "Location",
                        "/api/v1/push-evaluations/" + RUN_ID
                )
                .expectBody()
                .jsonPath("$.runId").isEqualTo(RUN_ID.toString())
                .jsonPath("$.status").isEqualTo("UPLOADED")
                .jsonPath("$.evaluationStarted").isEqualTo(false)
                .jsonPath("$.startedAt").doesNotExist()
                .jsonPath("$.startAllowed").isEqualTo(true)
                .jsonPath("$.allowedActions[0]").isEqualTo("START")
                .jsonPath("$.retentionDeadline")
                .isEqualTo("2026-07-29T05:20:00Z")
                .jsonPath("$.preflight.totalRows").isEqualTo(1)
                .jsonPath("$.preflight.previewRows[0].title").isEqualTo("Hello");

        ArgumentCaptor<PushUploadSource> source =
                ArgumentCaptor.forClass(PushUploadSource.class);
        verify(uploads).upload(eq(PROJECT_ID), source.capture());
        assertThat(source.getValue().filename()).isEqualTo("pushes.csv");
    }

    @Test
    void sourceReplacementReturnsSameRunWithUpdatedDraftEtag() {
        Run replacement = run(RunStatus.UPLOADED, null, 1, null);
        when(uploads.replaceSource(
                eq(RUN_ID),
                eq("\"push-draft-0\""),
                any()
        )).thenReturn(Mono.just(replacement));
        when(lifecycle.status(RUN_ID)).thenReturn(Mono.just(
                statusProjection(
                        RunStatus.UPLOADED,
                        null,
                        SourceState.AVAILABLE,
                        null,
                        1,
                        "replacement.csv"
                )
        ));

        client.put()
                .uri("/api/v1/push-evaluations/{runId}/source", RUN_ID)
                .contentType(MediaType.TEXT_PLAIN)
                .header(org.springframework.http.HttpHeaders.IF_MATCH, "\"push-draft-0\"")
                .header(PushRunController.FILENAME_HEADER, "replacement.csv")
                .bodyValue(syntheticCsv())
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("ETag", "\"push-draft-1\"")
                .expectBody()
                .jsonPath("$.runId").isEqualTo(RUN_ID.toString())
                .jsonPath("$.status").isEqualTo("UPLOADED")
                .jsonPath("$.evaluationStarted").isEqualTo(false)
                .jsonPath("$.sourceFilename").isEqualTo("replacement.csv");

        ArgumentCaptor<PushUploadSource> source =
                ArgumentCaptor.forClass(PushUploadSource.class);
        verify(uploads).replaceSource(
                eq(RUN_ID),
                eq("\"push-draft-0\""),
                source.capture()
        );
        assertThat(source.getValue().filename()).isEqualTo("replacement.csv");
    }

    @Test
    void rejectsMultipartBeforeApplicationService() {
        client.post()
                .uri("/api/v1/projects/{projectId}/push-evaluations", PROJECT_ID)
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .bodyValue("multipart is no longer accepted")
                .exchange()
                .expectStatus().isEqualTo(415);
        verify(uploads, never()).upload(eq(PROJECT_ID), any());
    }

    @Test
    void rejectsMissingOrOversizedBodyBeforeApplicationService() {
        PushRunController controller = new PushRunController(
                uploads, starts, rescores, lifecycle, versions
        );
        StepVerifier.create(controller.upload(
                        PROJECT_ID,
                        "pushes.csv",
                        Flux.empty()
                ))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(PushQualityFailure.class))
                .verify();

        byte[] oversized = new byte[PushRunController.MAX_UPLOAD_BYTES + 1];
        StepVerifier.create(controller.upload(
                        PROJECT_ID,
                        "pushes.csv",
                        Flux.just(
                                DefaultDataBufferFactory.sharedInstance
                                        .wrap(oversized)
                        )
                ))
                .expectError(com.svedentsov.qa.shared.exception
                        .PayloadTooLargeException.class)
                .verify();
        verify(uploads, never()).upload(eq(PROJECT_ID), any());
    }

    @Test
    void explicitStartReturnsAcceptedValidatingResource() {
        Instant startedAt = Instant.parse("2026-07-28T05:30:00Z");
        Run started = run(
                RunStatus.VALIDATING,
                startedAt,
                1,
                "d".repeat(64)
        );
        when(starts.startWithConfigurableProfile(
                eq(RUN_ID),
                eq("\"push-draft-0\""),
                eq("client-key"),
                any()
        )).thenReturn(Mono.just(started));
        when(lifecycle.status(RUN_ID)).thenReturn(Mono.just(
                statusProjection(RunStatus.VALIDATING, startedAt)
        ));

        client.post()
                .uri("/api/v1/push-evaluations/{runId}/start", RUN_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .header("If-Match", "\"push-draft-0\"")
                .header("Idempotency-Key", "client-key")
                .bodyValue(startRequestJson())
                .exchange()
                .expectStatus().isAccepted()
                .expectHeader().valueEquals("ETag", "\"push-draft-1\"")
                .expectBody()
                .jsonPath("$.status").isEqualTo("VALIDATING")
                .jsonPath("$.evaluationStarted").isEqualTo(true)
                .jsonPath("$.startedAt").isEqualTo(startedAt.toString())
                .jsonPath("$.startAllowed").isEqualTo(false)
                .jsonPath("$.allowedActions[0]").isEqualTo("CANCEL");
    }

    @Test
    void startReplayUsesCurrentRetryWaitProjectionInsteadOfLegacyRunDefaults() {
        Instant startedAt = Instant.parse("2026-07-28T05:25:00Z");
        Run current = run(
                RunStatus.EVALUATING,
                startedAt,
                2,
                "d".repeat(64)
        );
        JobDiagnostic retryWait = new JobDiagnostic(
                JobStatus.RETRY_WAIT,
                17,
                1,
                Instant.parse("2026-07-28T05:35:00Z"),
                "TRANSIENT_PROVIDER_FAILURE"
        );
        when(starts.startWithConfigurableProfile(
                eq(RUN_ID),
                eq("\"push-draft-0\""),
                eq("client-key"),
                any()
        )).thenReturn(Mono.just(current));
        when(lifecycle.status(RUN_ID)).thenReturn(Mono.just(
                statusProjection(
                        RunStatus.EVALUATING,
                        startedAt,
                        SourceState.AVAILABLE,
                        retryWait
                )
        ));

        client.post()
                .uri("/api/v1/push-evaluations/{runId}/start", RUN_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .header("If-Match", "\"push-draft-0\"")
                .header("Idempotency-Key", "client-key")
                .bodyValue(startRequestJson())
                .exchange()
                .expectStatus().isAccepted()
                .expectBody()
                .jsonPath("$.status").isEqualTo("EVALUATING")
                .jsonPath("$.job.status").isEqualTo("RETRY_WAIT")
                .jsonPath("$.job.checkpointRowNumber").isEqualTo(17)
                .jsonPath("$.allowedActions[0]").isEqualTo("RETRY")
                .jsonPath("$.allowedActions[1]").isEqualTo("PAUSE")
                .jsonPath("$.allowedActions[2]").isEqualTo("CANCEL");
    }

    @Test
    void startReplayDoesNotFabricateAvailableSourceAfterExpiry() {
        Instant startedAt = Instant.parse("2026-07-28T05:25:00Z");
        Run current = run(
                RunStatus.COMPLETED,
                startedAt,
                2,
                "d".repeat(64)
        );
        when(starts.startWithConfigurableProfile(
                eq(RUN_ID),
                eq("\"push-draft-0\""),
                eq("client-key"),
                any()
        )).thenReturn(Mono.just(current));
        when(lifecycle.status(RUN_ID)).thenReturn(Mono.just(
                statusProjection(
                        RunStatus.COMPLETED,
                        startedAt,
                        SourceState.EXPIRED,
                        null
                )
        ));

        client.post()
                .uri("/api/v1/push-evaluations/{runId}/start", RUN_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .header("If-Match", "\"push-draft-0\"")
                .header("Idempotency-Key", "client-key")
                .bodyValue(startRequestJson())
                .exchange()
                .expectStatus().isAccepted()
                .expectBody()
                .jsonPath("$.status").isEqualTo("COMPLETED")
                .jsonPath("$.sourceState").isEqualTo("EXPIRED")
                .jsonPath("$.allowedActions").isEmpty();
    }

    @Test
    void statusKeepsUploadedSemanticsExplicit() {
        when(lifecycle.status(RUN_ID)).thenReturn(Mono.just(
                statusProjection(RunStatus.UPLOADED, null)
        ));

        client.get()
                .uri("/api/v1/push-evaluations/{runId}", RUN_ID)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.evaluationStarted").isEqualTo(false)
                .jsonPath("$.startedAt").doesNotExist()
                .jsonPath("$.startAllowed").isEqualTo(true)
                .jsonPath("$.sourceState").isEqualTo("AVAILABLE")
                .jsonPath("$.preflightErrors").isArray()
                .jsonPath("$.statusUrl")
                .isEqualTo("/api/v1/push-evaluations/" + RUN_ID);
    }

    @Test
    void restoresTheBoundedDraftPreviewWithoutAllowingHttpCaching() {
        Preflight preflight = run(
                RunStatus.UPLOADED,
                null,
                0,
                null
        ).preflight();
        when(uploads.loadDraftPreview(RUN_ID)).thenReturn(Mono.just(preflight));

        client.get()
                .uri(
                        "/api/v1/push-evaluations/{runId}/preview",
                        RUN_ID
                )
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("Cache-Control", "no-store")
                .expectBody()
                .jsonPath("$.totalRows").isEqualTo(1)
                .jsonPath("$.previewRowLimit").isEqualTo(20)
                .jsonPath("$.previewRows[0].user_id").isEqualTo("u-1")
                .jsonPath("$.previewRows[0].title").isEqualTo("Hello")
                .jsonPath("$.previewRows[0].description").isEqualTo("World");

        verify(uploads).loadDraftPreview(RUN_ID);
    }

    @Test
    void rowsReturnsBoundedPrivacySafePage() {
        UUID rowId = UUID.fromString(
                "70000000-0000-0000-0000-000000000010"
        );
        UUID clusterId = UUID.fromString(
                "70000000-0000-0000-0000-000000000011"
        );
        RowsPage page = new RowsPage(
                RUN_ID,
                0,
                20,
                1,
                1,
                List.of(new RowItem(
                        rowId,
                        1,
                        null,
                        null,
                        null,
                        null,
                        false,
                        clusterId,
                        3,
                        true,
                        SemanticState.NOT_REQUESTED,
                        ReviewState.UNREVIEWED,
                        SourceState.AVAILABLE,
                        ContentVisibility.AVAILABLE,
                        0,
                        0,
                        ROW_EVALUATION_ID,
                        ROW_EVALUATION_ID,
                        1,
                        RowEvaluationStatus.COMPLETED,
                        1_200,
                        300,
                        65_000,
                        51,
                        51,
                        Instant.parse("2026-07-28T05:30:00Z")
                ))
        );
        SnapshotRowsPage snapshot = new SnapshotRowsPage(
                1,
                Instant.parse("2026-07-28T05:30:00Z"),
                Instant.parse("2026-07-28T05:30:00Z"),
                "a".repeat(64),
                Map.of(),
                "b".repeat(64),
                true,
                page
        );
        when(metricQueries.rows(
                 eq(RUN_ID),
                 isNull(),
                 any(),
                 eq("TOV_TITLE_LENGTH"),
                 eq(0),
                 eq(20)
        )).thenReturn(Mono.just(snapshot));

        client.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/push-evaluations/{runId}/rows")
                        .queryParam("evaluatorCode", "TOV_TITLE_LENGTH")
                        .build(RUN_ID))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.totalItems").isEqualTo(1)
                .jsonPath("$.items[0].rowId").isEqualTo(rowId.toString())
                .jsonPath("$.items[0].rowNumber").isEqualTo(1)
                .jsonPath("$.items[0].contentVisibility").isEqualTo("FULL")
                .jsonPath("$.items[0].id")
                .isEqualTo("customer-00000000")
                .jsonPath("$.items[0].content.title")
                .isEqualTo("Safe title")
                .jsonPath("$.items[0].clusterId")
                .isEqualTo(clusterId.toString())
                .jsonPath("$.items[0].clusterSize").isEqualTo(3)
                .jsonPath("$.items[0].semanticNearDuplicate")
                .isEqualTo(true)
                .jsonPath("$.items[0].inputTokens").isEqualTo(1_200)
                .jsonPath("$.items[0].outputTokens").isEqualTo(300)
                .jsonPath("$.items[0].processingDurationMillis")
                .isEqualTo(65_000)
                .jsonPath("$.items[0].completedChecks").isEqualTo(51)
                .jsonPath("$.items[0].totalChecks").isEqualTo(51)
                .jsonPath("$.items[0].userId").doesNotExist()
                .jsonPath("$.items[0].contentHash").doesNotExist()
                .jsonPath("$.items[0].detailUrl")
                .isEqualTo(
                        "/api/v1/push-evaluations/" + RUN_ID
                                + "/rows/" + rowId
                );
    }

    @Test
    void allEvaluatorRowsReturnsTheFlattenedSourceAndCheckPage() {
        AllEvaluatorRowsPage page = new AllEvaluatorRowsPage(
                RUN_ID,
                0,
                20,
                75,
                4,
                List.of(
                        new EvaluatorRowStatusCount(
                                EvaluatorRowStatus.COMPLETED,
                                64
                        ),
                        new EvaluatorRowStatusCount(
                                EvaluatorRowStatus.ABSTAINED,
                                3
                        ),
                        new EvaluatorRowStatusCount(
                                EvaluatorRowStatus.SKIPPED,
                                2
                        ),
                        new EvaluatorRowStatusCount(
                                EvaluatorRowStatus.UNAVAILABLE,
                                1
                        ),
                        new EvaluatorRowStatusCount(
                                EvaluatorRowStatus.FAILED,
                                4
                        ),
                        new EvaluatorRowStatusCount(
                                EvaluatorRowStatus.NOT_CALCULATED,
                                1
                        )
                ),
                List.of(new AllEvaluatorRowItem(
                        ROW_ID,
                        ROW_EVALUATION_ID,
                        1,
                        1,
                        "TOV_TITLE_LENGTH",
                        "Длина заголовка",
                        "Проверяет длину заголовка пуша",
                        "STYLE",
                        EvaluatorRowStatus.COMPLETED,
                        java.math.BigDecimal.valueOf(88),
                        "Заголовок соответствует лимиту",
                        72,
                        java.math.BigDecimal.valueOf(96.5),
                        81,
                        java.math.BigDecimal.valueOf(97.5),
                        null
                ))
        );
        List<AllEvaluatorRowsSortOrder> singleSortOrder = List.of(
                new AllEvaluatorRowsSortOrder(
                        AllEvaluatorRowsSortField.ROW_NUMBER,
                        false
                )
        );
        when(lifecycle.allEvaluatorRows(
                eq(RUN_ID),
                eq("заголовок"),
                eq(List.of("TOV_TITLE_LENGTH")),
                eq(List.of()),
                eq(List.of(EvaluatorRowStatus.COMPLETED)),
                eq(new java.math.BigDecimal("80")),
                eq(new java.math.BigDecimal("90")),
                eq(singleSortOrder),
                eq(Map.of()),
                eq(0),
                eq(20)
        )).thenReturn(Mono.just(page));
        when(rowSummaries.loadSelections(
                eq(RUN_ID),
                any(),
                isNull()
        )).thenReturn(Mono.just(List.of(new SourceRowSummary(
                ROW_ID,
                ROW_EVALUATION_ID,
                "customer-42",
                SourceState.AVAILABLE,
                DetailContentVisibility.FULL,
                new ContentProjection(
                        "Safe title",
                        "Safe description",
                        "Safe insight",
                        "Safe insight description"
                )
        ))));

        client.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/push-evaluations/{runId}"
                                + "/evaluator-results/rows")
                        .queryParam("query", "заголовок")
                        .queryParam("evaluatorCodes", "TOV_TITLE_LENGTH")
                        .queryParam("statuses", "COMPLETED")
                        .queryParam("minimumScore", "80")
                        .queryParam("maximumScore", "90")
                        .queryParam("sortOrder", "ROW_NUMBER:ASC")
                        .build(RUN_ID))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.totalItems").isEqualTo(75)
                .jsonPath("$.totalPages").isEqualTo(4)
                .jsonPath("$.statusCounts.length()").isEqualTo(6)
                .jsonPath("$.statusCounts[0].status")
                .isEqualTo("COMPLETED")
                .jsonPath("$.statusCounts[0].count").isEqualTo(64)
                .jsonPath("$.statusCounts[4].status").isEqualTo("FAILED")
                .jsonPath("$.statusCounts[4].count").isEqualTo(4)
                .jsonPath("$.items[0].rowNumber").isEqualTo(1)
                .jsonPath("$.items[0].id").isEqualTo("customer-42")
                .jsonPath("$.items[0].content.title")
                .isEqualTo("Safe title")
                .jsonPath("$.items[0].content.insightTitle")
                .isEqualTo("Safe insight")
                .jsonPath("$.items[0].content.insightDescription")
                .isEqualTo("Safe insight description")
                .jsonPath("$.items[0].evaluatorCode")
                .isEqualTo("TOV_TITLE_LENGTH")
                .jsonPath("$.items[0].evaluatorName")
                .isEqualTo("Длина заголовка")
                .jsonPath("$.items[0].familyCode").isEqualTo("STYLE")
                .jsonPath("$.items[0].status").isEqualTo("COMPLETED")
                .jsonPath("$.items[0].score").isEqualTo(88)
                .jsonPath("$.items[0].reason")
                .isEqualTo("Заголовок соответствует лимиту")
                .jsonPath("$.items[0].evaluatorGroupCount")
                .isEqualTo(72)
                .jsonPath("$.items[0].evaluatorGroupAverageScore")
                .isEqualTo(96.5)
                .jsonPath("$.items[0].rowGroupCount")
                .isEqualTo(81)
                .jsonPath("$.items[0].rowScore")
                .isEqualTo(97.5);

        List<AllEvaluatorRowsSortOrder> sortOrders = List.of(
                new AllEvaluatorRowsSortOrder(
                        AllEvaluatorRowsSortField.EVALUATOR_NAME,
                        false
                ),
                new AllEvaluatorRowsSortOrder(
                        AllEvaluatorRowsSortField.SCORE,
                        true
                )
        );
        when(lifecycle.allEvaluatorRows(
                eq(RUN_ID),
                isNull(),
                eq(List.of()),
                eq(List.of()),
                eq(List.of()),
                isNull(),
                isNull(),
                eq(sortOrders),
                eq(Map.of()),
                eq(0),
                eq(20)
        )).thenReturn(Mono.just(page));

        client.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/push-evaluations/{runId}"
                                + "/evaluator-results/rows")
                        .queryParam("sortOrder", "EVALUATOR_NAME:ASC")
                        .queryParam("sortOrder", "SCORE:DESC")
                        .build(RUN_ID))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.totalItems").isEqualTo(75);

        verify(lifecycle).allEvaluatorRows(
                eq(RUN_ID),
                isNull(),
                eq(List.of()),
                eq(List.of()),
                eq(List.of()),
                isNull(),
                isNull(),
                eq(sortOrders),
                eq(Map.of()),
                eq(0),
                eq(20)
        );

        List<AllEvaluatorRowsSortOrder> defaultSortOrder = List.of(
                new AllEvaluatorRowsSortOrder(
                        AllEvaluatorRowsSortField.ROW_NUMBER,
                        false
                )
        );
        List<String> evaluatorCodes = List.of(
                "TOV_TITLE_LENGTH",
                "TOV_BODY_LENGTH"
        );
        List<String> excludedEvaluatorCodes = List.of("TOV_DESCRIPTION");
        List<EvaluatorRowStatus> statuses = List.of(
                EvaluatorRowStatus.COMPLETED,
                EvaluatorRowStatus.FAILED
        );
        when(lifecycle.allEvaluatorRows(
                eq(RUN_ID),
                isNull(),
                eq(evaluatorCodes),
                eq(excludedEvaluatorCodes),
                eq(statuses),
                isNull(),
                isNull(),
                eq(defaultSortOrder),
                eq(Map.of()),
                eq(0),
                eq(20)
        )).thenReturn(Mono.just(page));

        client.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/push-evaluations/{runId}"
                                + "/evaluator-results/rows")
                        .queryParam("evaluatorCodes", "TOV_TITLE_LENGTH")
                        .queryParam("evaluatorCodes", "TOV_BODY_LENGTH")
                        .queryParam(
                                "excludedEvaluatorCodes",
                                "TOV_DESCRIPTION"
                        )
                        .queryParam("statuses", "COMPLETED")
                        .queryParam("statuses", "FAILED")
                        .queryParam("sortOrder", "ROW_NUMBER:ASC")
                        .build(RUN_ID))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.totalItems").isEqualTo(75);

        verify(lifecycle).allEvaluatorRows(
                eq(RUN_ID),
                isNull(),
                eq(evaluatorCodes),
                eq(excludedEvaluatorCodes),
                eq(statuses),
                isNull(),
                isNull(),
                eq(defaultSortOrder),
                eq(Map.of()),
                eq(0),
                eq(20)
        );
    }

    @Test
    void triageMatrixReturnsRowsBeforeEvaluatorIntersections() {
        RowItem sourceRow = new RowItem(
                ROW_ID,
                1,
                null,
                null,
                java.math.BigDecimal.valueOf(92),
                null,
                true,
                null,
                0,
                false,
                SemanticState.COMPLETED,
                ReviewState.UNREVIEWED,
                SourceState.AVAILABLE,
                ContentVisibility.AVAILABLE,
                1,
                0,
                ROW_EVALUATION_ID,
                ROW_EVALUATION_ID,
                1,
                RowEvaluationStatus.COMPLETED,
                120,
                30,
                900,
                1,
                1,
                Instant.parse("2026-08-28T08:00:00Z")
        );
        RowsPage rows = new RowsPage(
                RUN_ID,
                0,
                25,
                1,
                1,
                List.of(sourceRow)
        );
        TriageMatrixPage matrix = new TriageMatrixPage(
                rows,
                List.of(
                        new EvaluatorRowStatusCount(
                                EvaluatorRowStatus.COMPLETED,
                                1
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
                                0
                        )
                ),
                List.of(new TriageMatrixColumn(
                        1,
                        "M-01",
                        "Проверка оффера",
                        "Проверяет соответствие офферу",
                        "BRAND",
                        "marketing",
                        1,
                        1,
                        1,
                        0,
                        0,
                        0,
                        java.math.BigDecimal.valueOf(100),
                        java.math.BigDecimal.valueOf(92),
                        EvaluatorSummaryStatus.COMPLETED
                )),
                List.of(new TriageMatrixRow(
                        sourceRow,
                        1,
                        java.math.BigDecimal.valueOf(92),
                        List.of(new TriageMatrixCell(
                                1,
                                "M-01",
                                TriageResultPresence.PRESENT,
                                EvaluatorRowStatus.COMPLETED,
                                java.math.BigDecimal.valueOf(92),
                                true
                        ))
                ))
        );
        when(lifecycle.triageMatrix(
                eq(RUN_ID),
                eq(List.of("M-01")),
                eq(0),
                eq(25)
        )).thenReturn(Mono.just(matrix));

        client.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/push-evaluations/{runId}"
                                + "/evaluator-results/triage-matrix")
                        .queryParam("evaluatorCodes", "M-01")
                        .build(RUN_ID))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.totalItems").isEqualTo(1)
                .jsonPath("$.statusCountScope")
                .isEqualTo("PAGE_VISIBLE_EVALUATORS")
                .jsonPath("$.attentionPolicyVersion")
                .isEqualTo("push-triage-attention-v1")
                .jsonPath("$.attentionScoreBelow").isEqualTo(95)
                .jsonPath("$.columns[0].evaluatorCode").isEqualTo("M-01")
                .jsonPath("$.columns[0].expectedRows").isEqualTo(1)
                .jsonPath("$.columns[0].observedRows").isEqualTo(1)
                .jsonPath("$.columns[0].scoredRows").isEqualTo(1)
                .jsonPath("$.columns[0].notApplicableRows").isEqualTo(0)
                .jsonPath("$.columns[0].failedRows").isEqualTo(0)
                .jsonPath("$.columns[0].missingRows").isEqualTo(0)
                .jsonPath("$.items[0].row.rowId")
                .isEqualTo(ROW_ID.toString())
                .jsonPath("$.items[0].row.content.title")
                .isEqualTo("Safe title")
                .jsonPath("$.items[0].attentionCount").isEqualTo(1)
                .jsonPath("$.items[0].cells[0].score").isEqualTo(92)
                .jsonPath("$.items[0].cells[0].hasEvidence").isEqualTo(true);

        verify(lifecycle).triageMatrix(
                RUN_ID,
                List.of("M-01"),
                0,
                25
        );
    }

    @Test
    void liveRowsBypassTheCompletedDashboardSnapshot() {
        RowsPage page = new RowsPage(
                RUN_ID,
                0,
                25,
                0,
                0,
                List.of()
        );
        when(lifecycle.rows(RUN_ID, null, 0, 25))
                .thenReturn(Mono.just(page));
        client.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/push-evaluations/{runId}/rows")
                        .queryParam("page", 0)
                        .queryParam("size", 25)
                        .queryParam("live", true)
                        .build(RUN_ID))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.totalItems").isEqualTo(0)
                .jsonPath("$.items").isEmpty();

        verify(lifecycle).rows(RUN_ID, null, 0, 25);
    }

    @Test
    void cancelReturnsPersistedCancelledStatus() {
        StatusProjection cancelled = statusProjection(
                RunStatus.CANCELLED,
                Instant.parse("2026-07-28T05:25:00Z")
        );
        when(lifecycle.cancel(RUN_ID)).thenReturn(Mono.just(cancelled));

        client.post()
                .uri("/api/v1/push-evaluations/{runId}/cancel", RUN_ID)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("CANCELLED")
                .jsonPath("$.evaluationStarted").isEqualTo(true)
                .jsonPath("$.allowedActions[0]").isEqualTo("RESCORE")
                .jsonPath("$.rescoreUrl").isEqualTo(
                        "/api/v1/push-evaluations/" + RUN_ID + "/rescore"
                );
    }

    @Test
    void cancelReturnsCanonicalV1LifecycleLinks() {
        StatusProjection cancelled = statusProjection(
                RunStatus.CANCELLED,
                Instant.parse("2026-07-28T05:25:00Z")
        );
        when(lifecycle.cancel(RUN_ID)).thenReturn(Mono.just(cancelled));

        client.post()
                .uri("/api/v1/push-evaluations/{runId}/cancel", RUN_ID)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("CANCELLED")
                .jsonPath("$.statusUrl").isEqualTo(
                        "/api/v1/push-evaluations/" + RUN_ID
                )
                .jsonPath("$.rescoreUrl").isEqualTo(
                        "/api/v1/push-evaluations/" + RUN_ID + "/rescore"
                )
                .jsonPath("$.rowsUrl").isEqualTo(
                        "/api/v1/push-evaluations/" + RUN_ID + "/rows"
                );
    }

    @Test
    void pauseAndResumeExposeTheDurableJobCheckpoint() {
        Instant startedAt = Instant.parse("2026-07-28T05:25:00Z");
        Instant pausedAt = Instant.parse("2026-07-28T05:29:00Z");
        StatusProjection paused = statusProjection(
                RunStatus.EVALUATING,
                startedAt,
                SourceState.AVAILABLE,
                new JobDiagnostic(
                        JobStatus.PAUSED,
                        17,
                        1,
                        pausedAt,
                        pausedAt,
                        null
                )
        );
        StatusProjection resumed = statusProjection(
                RunStatus.EVALUATING,
                startedAt,
                SourceState.AVAILABLE,
                new JobDiagnostic(
                        JobStatus.CLAIMED,
                        17,
                        1,
                        pausedAt.plusSeconds(1),
                        null
                )
        );
        when(lifecycle.pause(RUN_ID)).thenReturn(Mono.just(paused));
        when(lifecycle.resume(RUN_ID)).thenReturn(Mono.just(resumed));

        client.post()
                .uri("/api/v1/push-evaluations/{runId}/pause", RUN_ID)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("EVALUATING")
                .jsonPath("$.job.status").isEqualTo("PAUSED")
                .jsonPath("$.job.checkpointRowNumber").isEqualTo(17)
                .jsonPath("$.job.pauseRequestedAt")
                .isEqualTo(pausedAt.toString())
                .jsonPath("$.allowedActions[0]").isEqualTo("RESUME")
                .jsonPath("$.allowedActions[1]").isEqualTo("CANCEL");

        client.post()
                .uri("/api/v1/push-evaluations/{runId}/resume", RUN_ID)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("EVALUATING")
                .jsonPath("$.job.status").isEqualTo("CLAIMED")
                .jsonPath("$.job.checkpointRowNumber").isEqualTo(17)
                .jsonPath("$.job.pauseRequestedAt").doesNotExist()
                .jsonPath("$.allowedActions[0]").isEqualTo("PAUSE")
                .jsonPath("$.allowedActions[1]").isEqualTo("CANCEL");

        verify(lifecycle).pause(RUN_ID);
        verify(lifecycle).resume(RUN_ID);
    }

    @Test
    void deleteRemovesRunWithoutReturningAStaleRepresentation() {
        when(lifecycle.delete(RUN_ID)).thenReturn(Mono.empty());

        client.delete()
                .uri("/api/v1/push-evaluations/{runId}", RUN_ID)
                .exchange()
                .expectStatus().isNoContent()
                .expectBody().isEmpty();

        verify(lifecycle).delete(RUN_ID);
    }

    @Test
    void rescoreReturnsAcceptedChildWithImmutableLineage() {
        UUID childRunId = UUID.fromString(
                "70000000-0000-0000-0000-000000000099"
        );
        Instant startedAt = Instant.parse("2026-07-28T05:31:00Z");
        Run child = new Run(
                childRunId,
                PROJECT_ID,
                "owner-1",
                "pushquality://projects/" + PROJECT_ID
                        + "/runs/" + childRunId + "/source",
                "a".repeat(64),
                statusProjection(
                        RunStatus.CANCELLED,
                        startedAt
                ).preflight(),
                PROFILE_ID,
                1,
                RunStatus.VALIDATING,
                0,
                1,
                0,
                null,
                null,
                0,
                startedAt,
                startedAt,
                startedAt,
                startedAt,
                null,
                null,
                RUN_ID,
                RUN_ID,
                RunType.FULL_RESCORE,
                1,
                "b".repeat(64),
                "c".repeat(64),
                null
        );
        StatusProjection projection = new StatusProjection(
                childRunId,
                PROJECT_ID,
                "a".repeat(64),
                null,
                SourceState.AVAILABLE,
                startedAt.plusSeconds(86_400),
                child.preflight(),
                RunStatus.VALIDATING,
                0,
                1,
                0,
                0,
                null,
                null,
                0,
                RunType.FULL_RESCORE,
                RUN_ID,
                RUN_ID,
                1,
                startedAt,
                startedAt,
                startedAt,
                startedAt,
                null,
                null,
                new JobDiagnostic(
                        JobStatus.QUEUED,
                        0,
                        0,
                        startedAt,
                        null
                ),
                List.of(),
                startedAt,
                null,
                "Rescore audit",
                null
        );
        when(rescores.rescore(
                RUN_ID,
                PROFILE_ID,
                3,
                "rescore-key"
        ))
                .thenReturn(Mono.just(child));
        when(lifecycle.status(childRunId))
                .thenReturn(Mono.just(projection));

        client.post()
                .uri(
                        "/api/v1/push-evaluations/{runId}/rescore",
                        RUN_ID
                )
                .header("Idempotency-Key", "rescore-key")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new RescoreEvaluationRequest(PROFILE_ID, 3))
                .exchange()
                .expectStatus().isAccepted()
                .expectHeader().location(
                        "/api/v1/push-evaluations/" + childRunId
                )
                .expectBody()
                .jsonPath("$.runId").isEqualTo(childRunId.toString())
                .jsonPath("$.runType").isEqualTo("FULL_RESCORE")
                .jsonPath("$.parentRunId").isEqualTo(RUN_ID.toString())
                .jsonPath("$.rootRunId").isEqualTo(RUN_ID.toString())
                .jsonPath("$.status").isEqualTo("VALIDATING")
                .jsonPath("$.allowedActions[0]").isEqualTo("CANCEL");

        verify(rescores).rescore(RUN_ID, PROFILE_ID, 3, "rescore-key");
        verify(lifecycle).status(childRunId);
    }

    @Test
    void technicalRetryReplayReturnsByteIdenticalPublicReceipt() {
        CommandResult applied = new CommandResult(
                PROJECT_ID,
                RUN_ID,
                CommandType.TECHNICAL_RETRY,
                RunStatus.EVALUATING,
                "QUEUED",
                42,
                "USER_TECHNICAL_RETRY",
                Instant.parse("2026-07-28T05:30:00Z"),
                Disposition.APPLIED
        );
        CommandResult replayed = new CommandResult(
                PROJECT_ID,
                RUN_ID,
                CommandType.TECHNICAL_RETRY,
                RunStatus.EVALUATING,
                "QUEUED",
                42,
                "USER_TECHNICAL_RETRY",
                Instant.parse("2026-07-28T05:30:00Z"),
                Disposition.REPLAYED
        );
        when(lifecycle.retry(RUN_ID, "retry-key"))
                .thenReturn(Mono.just(applied), Mono.just(replayed));

        byte[] first = client.post()
                .uri("/api/v1/push-evaluations/{runId}/retry", RUN_ID)
                .header("Idempotency-Key", "retry-key")
                .exchange()
                .expectStatus().isAccepted()
                .expectHeader().valueEquals(
                        "Location",
                        "/api/v1/push-evaluations/" + RUN_ID
                )
                .expectBody()
                .jsonPath("$.command").isEqualTo("TECHNICAL_RETRY")
                .jsonPath("$.checkpointRowNumber").isEqualTo(42)
                .jsonPath("$.replayed").doesNotExist()
                .returnResult()
                .getResponseBody();

        byte[] second = client.post()
                .uri("/api/v1/push-evaluations/{runId}/retry", RUN_ID)
                .header("Idempotency-Key", "retry-key")
                .exchange()
                .expectStatus().isAccepted()
                .expectHeader().valueEquals(
                        "Location",
                        "/api/v1/push-evaluations/" + RUN_ID
                )
                .expectBody()
                .jsonPath("$.replayed").doesNotExist()
                .returnResult()
                .getResponseBody();

        assertThat(second).isEqualTo(first);
    }

    @Test
    void annotatedExportStreamsCsvWithCanonicalManifestHeaders() {
        byte[] csv = "user_id,title,description\r\nu-1,Hello,World\r\n"
                .getBytes(StandardCharsets.UTF_8);
        when(exports.annotated(
                eq(RUN_ID),
                any(SnapshotSelection.class),
                any()
        )).thenReturn(Mono.just(
                new GeneratedExport(
                        "f".repeat(64),
                        "push-annotated-csv-v1",
                        "push-spreadsheet-escape-v1",
                        "push-quality-" + RUN_ID + "-annotated.csv",
                        reactor.core.publisher.Flux.just(
                                DefaultDataBufferFactory.sharedInstance.wrap(csv)
                        )
                )
        ));

        client.get()
                .uri(uri -> uri
                        .path("/api/v1/push-evaluations/{runId}/export")
                        .queryParam("format", "annotated_csv")
                        .build(RUN_ID))
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentType("text/csv;charset=UTF-8")
                .expectHeader().valueEquals(
                        "X-Push-Report-Fingerprint",
                        "f".repeat(64)
                )
                .expectHeader().valueEquals(
                        "X-CSV-Schema-Version",
                        "push-annotated-csv-v1"
                )
                .expectHeader().valueEquals("Cache-Control", "no-store")
                .expectBody(byte[].class)
                .isEqualTo(csv);
    }

    @Test
    void evaluatorResultsExportStreamsDetailedCsvWithItsOwnSchema() {
        byte[] csv = "номер_строки,код_проверки,балл_0_1\r\n"
                .concat("1,TOV_TITLE_LENGTH,1\r\n")
                .getBytes(StandardCharsets.UTF_8);
        when(exports.evaluatorResults(
                eq(RUN_ID),
                isNull(),
                any()
        )).thenReturn(Mono.just(
                new GeneratedExport(
                        "e".repeat(64),
                        "push-evaluator-results-csv-v2",
                        "push-spreadsheet-escape-v1",
                        "push-quality-" + RUN_ID
                                + "-evaluator-results.csv",
                        Flux.just(
                                DefaultDataBufferFactory.sharedInstance
                                        .wrap(csv)
                        )
                )
        ));

        client.get()
                .uri(uri -> uri
                        .path("/api/v1/push-evaluations/{runId}/export")
                        .queryParam("format", "evaluator_results_csv")
                        .build(RUN_ID))
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentType("text/csv;charset=UTF-8")
                .expectHeader().valueEquals(
                        "X-Push-Report-Fingerprint",
                        "e".repeat(64)
                )
                .expectHeader().valueEquals(
                        "X-CSV-Schema-Version",
                        "push-evaluator-results-csv-v2"
                )
                .expectHeader().valueEquals(
                        "Content-Disposition",
                        "attachment; filename=\"push-quality-" + RUN_ID
                                + "-evaluator-results.csv\""
                )
                .expectBody(byte[].class)
                .isEqualTo(csv);

        verify(metricQueries, never()).reportableSelection(
                any(),
                any(),
                any()
        );
    }

    @Test
    void humanSummaryExportUsesUtf8PlainTextContract() {
        when(exports.humanSummary(
                eq(RUN_ID),
                any(SnapshotSelection.class),
                any()
        ))
                .thenReturn(Mono.just(new GeneratedExport(
                        "b".repeat(64),
                        "push-human-summary-v1",
                        "not-applicable-v1",
                        "push-quality-" + RUN_ID + "-summary.txt",
                        Flux.just(DefaultDataBufferFactory.sharedInstance
                                .wrap("rows: 1\n".getBytes(
                                        StandardCharsets.UTF_8
                                )))
                )));

        client.get()
                .uri("/api/v1/push-evaluations/{runId}/export/summary",
                        RUN_ID)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentType(
                        new MediaType(
                                "text",
                                "plain",
                                StandardCharsets.UTF_8
                        )
                )
                .expectHeader().valueEquals(
                        "X-Export-Schema-Version",
                        "push-human-summary-v1"
                )
                .expectBody(String.class)
                .isEqualTo("rows: 1\n");
    }

    @Test
    void annotatedExportUsesTheSameNormalizedFilterAndSnapshotHeader() {
        PushEvaluationFilter expected = new PushEvaluationFilter(
                List.of(),
                List.of("REVIEW"),
                List.of("HIGH"),
                List.of(),
                List.of(),
                List.of(),
                null,
                null,
                List.of(),
                null,
                null,
                List.of(),
                List.of()
        );
        SnapshotSelection selection = new SnapshotSelection(
                PROJECT_ID,
                RUN_ID,
                3,
                Instant.parse("2026-07-28T10:00:00Z"),
                Instant.parse("2026-07-28T09:59:00Z"),
                "c".repeat(64),
                expected,
                expected.fingerprint(),
                "d".repeat(64),
                1,
                true
        );
        when(metricQueries.selection(
                eq(RUN_ID),
                eq("snapshot-secret"),
                any()
        )).thenReturn(Mono.just(selection));
        when(exports.annotated(eq(RUN_ID), eq(selection), any()))
                .thenReturn(Mono.just(new GeneratedExport(
                        "f".repeat(64),
                        "push-annotated-csv-v1",
                        "push-spreadsheet-escape-v1",
                        "filtered.csv",
                        reactor.core.publisher.Flux.just(
                                DefaultDataBufferFactory.sharedInstance.wrap(
                                        "header\r\n".getBytes(
                                                StandardCharsets.UTF_8
                                        )
                                )
                        )
                )));

        client.get()
                .uri(uri -> uri
                        .path("/api/v1/push-evaluations/{runId}/export")
                        .queryParam("format", "annotated_csv")
                        .queryParam("effectiveVerdict", "review")
                        .queryParam("severity", "HIGH")
                        .build(RUN_ID))
                .header(
                        "X-Push-Snapshot-Token",
                        "snapshot-secret"
                )
                .exchange()
                .expectStatus().isOk()
                .expectBody();

        ArgumentCaptor<PushEvaluationFilter> filter =
                ArgumentCaptor.forClass(PushEvaluationFilter.class);
        verify(metricQueries).selection(
                eq(RUN_ID),
                eq("snapshot-secret"),
                filter.capture()
        );
        assertThat(filter.getValue()).isEqualTo(expected);
        verify(exports).annotated(eq(RUN_ID), eq(selection), any());
    }

    @Test
    void correctedExportRequiresExplicitSelectionAndReturnsDurableJobToken() {
        UUID rowId = UUID.randomUUID();
        UUID rowEvaluationId = UUID.randomUUID();
        UUID exportId = UUID.randomUUID();
        ExportJob queued = exportJob(
                exportId,
                ExportStatus.QUEUED,
                null,
                0,
                null,
                null
        );
        when(exports.createCorrected(
                eq(RUN_ID),
                eq("export-key"),
                any()
        )).thenReturn(Mono.just(new CreatedExport(
                queued,
                "download-secret"
        )));

        client.post()
                .uri("/api/v1/push-evaluations/{runId}/exports", RUN_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", "export-key")
                .bodyValue("""
                        {
                          "format": "corrected_csv",
                          "selections": [{
                            "rowId": "%s",
                            "rowEvaluationId": "%s"
                          }]
                        }
                        """.formatted(rowId, rowEvaluationId))
                .exchange()
                .expectStatus().isAccepted()
                .expectHeader().valueEquals(
                        "Location",
                        "/api/v1/push-evaluations/" + RUN_ID
                                + "/exports/" + exportId
                )
                .expectBody()
                .jsonPath("$.exportId").isEqualTo(exportId.toString())
                .jsonPath("$.status").isEqualTo("QUEUED")
                .jsonPath("$.downloadToken").isEqualTo("download-secret");
    }

    @Test
    void correctedExportAdvertisesCanonicalV1StatusAndDownloadLinks() {
        UUID rowId = UUID.randomUUID();
        UUID rowEvaluationId = UUID.randomUUID();
        UUID exportId = UUID.randomUUID();
        ExportJob queued = exportJob(
                exportId,
                ExportStatus.QUEUED,
                null,
                0,
                null,
                null
        );
        when(exports.createCorrected(
                eq(RUN_ID),
                eq("v3-export-key"),
                any()
        )).thenReturn(Mono.just(new CreatedExport(
                queued,
                "v3-download-secret"
        )));

        client.post()
                .uri("/api/v1/push-evaluations/{runId}/exports", RUN_ID)
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", "v3-export-key")
                .bodyValue("""
                        {
                          "format": "corrected_csv",
                          "selections": [{
                            "rowId": "%s",
                            "rowEvaluationId": "%s"
                          }]
                        }
                        """.formatted(rowId, rowEvaluationId))
                .exchange()
                .expectStatus().isAccepted()
                .expectHeader().valueEquals(
                        "Location",
                        "/api/v1/push-evaluations/" + RUN_ID
                                + "/exports/" + exportId
                )
                .expectBody()
                .jsonPath("$.statusUrl").isEqualTo(
                        "/api/v1/push-evaluations/" + RUN_ID
                                + "/exports/" + exportId
                )
                .jsonPath("$.downloadUrl").isEqualTo(
                        "/api/v1/push-evaluations/" + RUN_ID
                                + "/exports/" + exportId + "/download"
                );
    }

    @Test
    void completedCorrectedExportDownloadsWithImmutableReportMetadata() {
        UUID exportId = UUID.randomUUID();
        byte[] csv = "user_id,title,description\r\nu-1,Fixed,Text\r\n"
                .getBytes(StandardCharsets.UTF_8);
        Instant completedAt = Instant.parse("2026-07-28T06:00:00Z");
        ExportJob completed = exportJob(
                exportId,
                ExportStatus.COMPLETED,
                "9".repeat(64),
                csv.length,
                completedAt,
                completedAt.plusSeconds(86_400)
        );
        when(exports.download(
                eq(RUN_ID),
                eq(exportId),
                eq("download-secret"),
                any()
        )).thenReturn(Mono.just(new DownloadExport(
                completed,
                "push-quality-" + RUN_ID + "-corrected.csv",
                reactor.core.publisher.Flux.just(
                        DefaultDataBufferFactory.sharedInstance.wrap(csv)
                )
        )));

        client.get()
                .uri(
                        "/api/v1/push-evaluations/{runId}/exports/{exportId}/download",
                        RUN_ID,
                        exportId
                )
                .header("X-Export-Token", "download-secret")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentLength(csv.length)
                .expectHeader().valueEquals(
                        "X-Push-Report-Fingerprint",
                        "9".repeat(64)
                )
                .expectHeader().valueEquals(
                        "X-Formula-Escape-Version",
                        "push-spreadsheet-escape-v1"
                )
                .expectBody(byte[].class)
                .isEqualTo(csv);
    }

    @Test
    void expiredExportStatusDoesNotAdvertiseDownloadUrl() {
        UUID exportId = UUID.randomUUID();
        ExportJob expired = exportJob(
                exportId,
                ExportStatus.EXPIRED,
                "9".repeat(64),
                128,
                Instant.parse("2026-07-28T06:00:00Z"),
                Instant.parse("2026-07-28T07:00:00Z")
        );
        when(exports.status(RUN_ID, exportId)).thenReturn(Mono.just(expired));

        client.get()
                .uri(
                        "/api/v1/push-evaluations/{runId}/exports/{exportId}",
                        RUN_ID,
                        exportId
                )
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("EXPIRED")
                .jsonPath("$.downloadUrl").doesNotExist();
    }

    private static SnapshotSelection snapshotSelection(
            PushEvaluationFilter filter
    ) {
        return new SnapshotSelection(
                PROJECT_ID,
                RUN_ID,
                1,
                Instant.parse("2026-07-28T05:30:00Z"),
                Instant.parse("2026-07-28T05:30:00Z"),
                "c".repeat(64),
                filter,
                "d".repeat(64),
                "e".repeat(64),
                1,
                true
        );
    }

    private static Run run(
            RunStatus status,
            Instant startedAt,
            long version,
            String configFingerprint
    ) {
        Instant uploadedAt = Instant.parse("2026-07-28T05:20:00Z");
        return new Run(
                RUN_ID,
                PROJECT_ID,
                "owner-1",
                "pushquality://projects/" + PROJECT_ID + "/runs/" + RUN_ID + "/source",
                "a".repeat(64),
                new Preflight(
                        PreflightStatus.READY,
                        "UTF-8",
                        ",",
                        List.of("user_id", "title", "description"),
                        1,
                        20,
                        List.of(Map.of(
                                "user_id", "u-1",
                                "title", "Hello",
                                "description", "World"
                        )),
                        InputSchemaSnapshot.v2(),
                        List.of()
                ),
                startedAt == null ? null : PROFILE_ID,
                startedAt == null ? null : 1,
                status,
                0,
                1,
                0,
                null,
                null,
                0,
                uploadedAt,
                uploadedAt,
                startedAt,
                startedAt == null ? uploadedAt : startedAt,
                null,
                null,
                null,
                null,
                RunType.INITIAL,
                version,
                configFingerprint,
                startedAt == null ? null : "e".repeat(64),
                null
        );
    }

    @Test
    void failedTechnicalRunOffersContinuationButExpiredSourceDoesNot() {
        var job = new JobDiagnostic(JobStatus.FAILED, 0, 5,
            Instant.parse("2026-07-28T05:30:00Z"), "DETERMINISTIC_EVALUATION_FAILED");
        when(lifecycle.status(RUN_ID)).thenReturn(Mono.just(statusProjection(
            RunStatus.FAILED, Instant.parse("2026-07-28T05:25:00Z"), SourceState.AVAILABLE, job)));
        client.get().uri("/api/v1/push-evaluations/{runId}", RUN_ID).exchange()
            .expectStatus().isOk().expectBody().jsonPath("$.allowedActions[0]").isEqualTo("RETRY");
        when(lifecycle.status(RUN_ID)).thenReturn(Mono.just(statusProjection(
            RunStatus.FAILED, Instant.parse("2026-07-28T05:25:00Z"), SourceState.EXPIRED, job)));
        client.get().uri("/api/v1/push-evaluations/{runId}", RUN_ID).exchange()
            .expectStatus().isOk().expectBody().jsonPath("$.allowedActions").isEmpty();
    }

    private static StatusProjection statusProjection(
            RunStatus status,
            Instant startedAt
    ) {
        return statusProjection(
                status,
                startedAt,
                SourceState.AVAILABLE,
                null
        );
    }

    private static StatusProjection statusProjection(
            RunStatus status,
            Instant startedAt,
            SourceState sourceState,
            JobDiagnostic job
    ) {
        return statusProjection(
                status,
                startedAt,
                sourceState,
                job,
                startedAt == null ? 0 : 1
        );
    }

    private static StatusProjection statusProjection(
            RunStatus status,
            Instant startedAt,
            SourceState sourceState,
            JobDiagnostic job,
            long version
    ) {
        return statusProjection(
                status,
                startedAt,
                sourceState,
                job,
                version,
                null
        );
    }

    private static StatusProjection statusProjection(
            RunStatus status,
            Instant startedAt,
            SourceState sourceState,
            JobDiagnostic job,
            long version,
            String sourceFilename
    ) {
        Instant uploadedAt = Instant.parse("2026-07-28T05:20:00Z");
        return new StatusProjection(
                RUN_ID,
                PROJECT_ID,
                "a".repeat(64),
                sourceFilename,
                sourceState,
                sourceState == SourceState.AVAILABLE
                        ? uploadedAt.plusSeconds(86_400)
                        : Instant.parse("2026-07-28T05:29:00Z"),
                new Preflight(
                        PreflightStatus.READY,
                        "UTF-8",
                        ",",
                        List.of("user_id", "title", "description"),
                        1,
                        20,
                        InputSchemaSnapshot.v2(),
                        List.of()
                ),
                status,
                0,
                1,
                0,
                0,
                null,
                null,
                0,
                RunType.INITIAL,
                null,
                null,
                version,
                uploadedAt,
                uploadedAt,
                startedAt,
                startedAt == null ? uploadedAt : startedAt,
                status == RunStatus.CANCELLED || status == RunStatus.FAILED
                        ? Instant.parse("2026-07-28T05:30:00Z")
                        : null,
                status == RunStatus.FAILED && job != null ? job.failureCode() : null,
                job,
                List.of(),
                Instant.parse("2026-07-28T05:30:00Z"),
                null,
                "Test audit",
                null
        );
    }

    private static String startRequestJson() {
        return """
                {
                  "columnMapping": {
                    "id": "id",
                    "insightTitle": "insight_title",
                    "insightDescription": "insight_description",
                    "pushTitle": "push_title",
                    "pushText": "push_text"
                  },
                  "evaluationProfileId": "%s",
                  "campaignType": "promo",
                  "locale": "ru-RU",
                  "platform": "android",
                  "providerProfileId": "%s",
                  "campaignContext": null
                }
                """.formatted(PROFILE_ID, PROVIDER_ID);
    }

    private static String syntheticCsv() {
        String rowId = UUID.randomUUID().toString();
        return "id,insight_title,insight_description,push_title,push_text\n"
                + String.join(",", List.of(rowId, rowId, rowId, rowId, rowId))
                + "\n";
    }

    private static ExportJob exportJob(
            UUID exportId,
            ExportStatus status,
            String reportFingerprint,
            long artifactBytes,
            Instant completedAt,
            Instant expiresAt
    ) {
        return new ExportJob(
                exportId,
                PROJECT_ID,
                RUN_ID,
                "owner-1",
                ExportType.CORRECTED_CSV,
                status,
                "8".repeat(64),
                reportFingerprint,
                status == ExportStatus.COMPLETED
                        ? "pushquality://projects/" + PROJECT_ID
                        + "/runs/" + RUN_ID + "/exports/" + UUID.randomUUID()
                        : null,
                status == ExportStatus.COMPLETED ? "7".repeat(64) : null,
                artifactBytes,
                status == ExportStatus.COMPLETED ? 1 : 0,
                "6".repeat(64),
                "5".repeat(64),
                null,
                status == ExportStatus.COMPLETED
                        ? Map.of("csvSchemaVersion", "push-corrected-csv-v1")
                        : Map.of(),
                status == ExportStatus.COMPLETED ? 1 : 0,
                null,
                null,
                null,
                Instant.parse("2026-07-28T05:55:00Z"),
                completedAt,
                expiresAt
        );
    }
}
