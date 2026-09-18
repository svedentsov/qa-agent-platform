package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.api.PushRowApiContracts.CorrectedRunRequest;
import com.svedentsov.qa.pushquality.api.PushRowApiContracts.CorrectedRunResponse;
import com.svedentsov.qa.pushquality.api.PushRowApiContracts.RowEvaluationRequest;
import com.svedentsov.qa.pushquality.api.PushRowApiContracts.RowEvaluationResponse;
import com.svedentsov.qa.pushquality.api.PushRowApiContracts.RowReviewRequest;
import com.svedentsov.qa.pushquality.api.PushRowApiContracts.RowsResponse;
import com.svedentsov.qa.pushquality.api.PushEvaluatorResultsApiContracts.EvaluatorSummaryResponse;
import com.svedentsov.qa.pushquality.api.PushEvaluatorResultsApiContracts.EvaluatorRowsResponse;
import com.svedentsov.qa.pushquality.api.PushEvaluatorResultsApiContracts.AllEvaluatorRowsResponse;
import com.svedentsov.qa.pushquality.api.PushEvaluatorResultsApiContracts.TriageMatrixResponse;
import com.svedentsov.qa.pushquality.application.PushCorrectedRunService;
import com.svedentsov.qa.pushquality.application.PushAuditTransportVersionService;
import com.svedentsov.qa.pushquality.application.PushEvaluationLifecycleService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorResultsQueryService;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPageLimits;
import com.svedentsov.qa.pushquality.application.PushMetricQueryService;
import com.svedentsov.qa.pushquality.application.PushRowDetailService;
import com.svedentsov.qa.pushquality.application.PushRowEvaluationService;
import com.svedentsov.qa.pushquality.application.PushSourceRowSummaryService;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ReviewResult;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.RowDetail;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowsSortField;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowsSortOrder;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRowStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushAuditTransportVersionService.ApiVersion.V1;

/**
 * Row list, immutable evaluation revisions, review and correction resources.
 */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Push Quality Rows")
public final class PushRowController {

    private final PushAuditTransportVersionService versions;
    private final PushEvaluationLifecycleService lifecycle;
    private final PushMetricQueryService metricQueries;
    private final PushEvaluationFilterParser filterParser;
    private final PushRowDetailService rowDetails;
    private final PushSourceRowSummaryService rowSummaries;
    private final PushEvaluatorResultsQueryService evaluatorResults;
    private final PushRowEvaluationService rowEvaluations;
    private final PushCorrectedRunService correctedRuns;

    public PushRowController(
        PushAuditTransportVersionService versions,
        PushEvaluationLifecycleService lifecycle,
        PushMetricQueryService metricQueries,
        PushEvaluationFilterParser filterParser,
        PushRowDetailService rowDetails,
        PushSourceRowSummaryService rowSummaries,
        PushEvaluatorResultsQueryService evaluatorResults,
        PushRowEvaluationService rowEvaluations,
        PushCorrectedRunService correctedRuns
    ) {
        this.versions = Objects.requireNonNull(versions, "versions");
        this.lifecycle = Objects.requireNonNull(lifecycle, "lifecycle");
        this.metricQueries = Objects.requireNonNull(metricQueries, "metricQueries");
        this.filterParser = Objects.requireNonNull(filterParser, "filterParser");
        this.rowDetails = Objects.requireNonNull(rowDetails, "rowDetails");
        this.rowSummaries = Objects.requireNonNull(rowSummaries, "rowSummaries");
        this.evaluatorResults = Objects.requireNonNull(
            evaluatorResults,
            "evaluatorResults"
        );
        this.rowEvaluations = Objects.requireNonNull(
            rowEvaluations,
            "rowEvaluations"
        );
        this.correctedRuns = Objects.requireNonNull(
            correctedRuns,
            "correctedRuns"
        );
    }

    @Operation(operationId = "listPushEvaluationRows")
    @GetMapping(
        value = "/push-evaluations/{runId}/rows",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<RowsResponse> rows(
        @PathVariable UUID runId,
        @RequestParam(name = "page", defaultValue = "0") int page,
        @RequestParam(
            name = "size",
            defaultValue = PushEvaluationPageLimits
                .ROWS_DEFAULT_PAGE_SIZE_TEXT
        )
        int size,
        @RequestParam(name = "live", defaultValue = "false")
        boolean live,
        @RequestHeader(
            value = "X-Push-Snapshot-Token",
            required = false
        )
        String snapshotToken,
        @RequestParam MultiValueMap<String, String> parameters
    ) {
        return versions.requireRun(runId, V1).then(Mono.defer(() -> {
            String blockingEvaluatorCode =
                filterParser.optionalEvaluatorCode(parameters);
            if (live) {
                return lifecycle.rows(
                        runId,
                        blockingEvaluatorCode,
                        page,
                        size
                    )
                    .flatMap(rows -> rowSummaries.load(rows, null))
                    .map(RowsResponse::from);
            }
            return metricQueries.rows(
                    runId,
                    snapshotToken,
                    filterParser.parse(
                        parameters,
                        Set.of("page", "size", "evaluatorCode")
                    ),
                    blockingEvaluatorCode,
                    page,
                    size
                )
                .flatMap(snapshot -> rowSummaries
                    .load(snapshot.rows(), snapshot.dataWatermark())
                    .map(summaries -> RowsResponse.from(snapshot, summaries)));
        }));
    }

    @Operation(operationId = "getPushEvaluatorResultsSummary")
    @GetMapping(
        value = "/push-evaluations/{runId}/evaluator-results/summary",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<EvaluatorSummaryResponse> evaluatorSummary(
        @PathVariable UUID runId
    ) {
        return versions.requireRun(runId, V1)
            .then(lifecycle.evaluatorSummary(runId))
            .map(EvaluatorSummaryResponse::from);
    }

    @Operation(operationId = "listPushEvaluatorResultRows")
    @GetMapping(
        value = "/push-evaluations/{runId}/evaluator-results/"
            + "{evaluatorCode}/rows",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<EvaluatorRowsResponse> evaluatorRows(
        @PathVariable UUID runId,
        @PathVariable String evaluatorCode,
        @RequestParam(name = "page", defaultValue = "0") int page,
        @RequestParam(
            name = "size",
            defaultValue = PushEvaluationPageLimits
                .ROWS_DEFAULT_PAGE_SIZE_TEXT
        )
        int size
    ) {
        return versions.requireRun(runId, V1)
            .then(lifecycle.evaluatorRows(
                runId,
                evaluatorCode,
                page,
                size
            ))
            .flatMap(value -> rowSummaries
                .load(value.rows(), null)
                .map(summaries -> EvaluatorRowsResponse.from(
                    value,
                    summaries
                )));
    }

    @Operation(operationId = "getPushEvaluatorTriageMatrix")
    @GetMapping(
        value = "/push-evaluations/{runId}/evaluator-results/triage-matrix",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<TriageMatrixResponse> triageMatrix(
        @PathVariable UUID runId,
        @RequestParam(name = "evaluatorCodes", required = false)
        List<String> requestedEvaluatorCodes,
        @RequestParam(name = "page", defaultValue = "0") int page,
        @RequestParam(name = "size", defaultValue = "25") int size
    ) {
        List<String> evaluatorCodes = evaluatorCodes(requestedEvaluatorCodes);
        return versions.requireRun(runId, V1)
            .then(lifecycle.triageMatrix(
                runId,
                evaluatorCodes,
                page,
                size
            ))
            .flatMap(value -> rowSummaries
                .load(value.rows(), null)
                .map(summaries -> TriageMatrixResponse.from(
                    value,
                    summaries
                )));
    }

    @Operation(operationId = "listAllPushEvaluatorResultRows")
    @GetMapping(
        value = "/push-evaluations/{runId}/evaluator-results/rows",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<AllEvaluatorRowsResponse> allEvaluatorRows(
        @PathVariable UUID runId,
        @RequestParam(name = "query", required = false) String query,
        @RequestParam(name = "evaluatorCodes", required = false)
        List<String> requestedEvaluatorCodes,
        @RequestParam(name = "excludedEvaluatorCodes", required = false)
        List<String> requestedExcludedEvaluatorCodes,
        @RequestParam(name = "statuses", required = false)
        List<EvaluatorRowStatus> requestedStatuses,
        @RequestParam(name = "minimumScore", required = false)
        BigDecimal minimumScore,
        @RequestParam(name = "maximumScore", required = false)
        BigDecimal maximumScore,
        @RequestParam(name = "sortOrder")
        List<String> requestedSortOrders,
        @RequestParam(name = "page", defaultValue = "0") int page,
        @RequestParam(
            name = "size",
            defaultValue = PushEvaluationPageLimits
                .ROWS_DEFAULT_PAGE_SIZE_TEXT
        )
        int size
    ) {
        List<AllEvaluatorRowsSortOrder> sortOrders = parseSortOrders(
            requestedSortOrders
        );
        List<String> evaluatorCodes = evaluatorCodes(requestedEvaluatorCodes);
        List<String> excludedEvaluatorCodes = evaluatorCodes(
            requestedExcludedEvaluatorCodes
        );
        List<EvaluatorRowStatus> statuses = statuses(requestedStatuses);
        return versions.requireRun(runId, V1)
            .then(Mono.defer(() -> evaluatorResults.allEvaluatorRows(
                runId,
                query,
                evaluatorCodes,
                excludedEvaluatorCodes,
                statuses,
                minimumScore,
                maximumScore,
                sortOrders,
                page,
                size
            )))
            .map(result -> AllEvaluatorRowsResponse.from(
                result.page(),
                result.summaries()
            ));
    }

    private static List<String> evaluatorCodes(
        List<String> requestedEvaluatorCodes
    ) {
        LinkedHashSet<String> values = new LinkedHashSet<>();
        if (requestedEvaluatorCodes != null) {
            values.addAll(requestedEvaluatorCodes);
        }
        return List.copyOf(values);
    }

    private static List<EvaluatorRowStatus> statuses(
        List<EvaluatorRowStatus> requestedStatuses
    ) {
        LinkedHashSet<EvaluatorRowStatus> values = new LinkedHashSet<>();
        if (requestedStatuses != null) {
            values.addAll(requestedStatuses);
        }
        return List.copyOf(values);
    }

    private static List<AllEvaluatorRowsSortOrder> parseSortOrders(
        List<String> requestedSortOrders
    ) {
        LinkedHashMap<AllEvaluatorRowsSortField, AllEvaluatorRowsSortOrder>
            orders = new LinkedHashMap<>();
        for (String requested : requestedSortOrders) {
            String[] parts = requested == null
                ? new String[0]
                : requested.trim().split(":", -1);
            if (parts.length != 2) {
                throw new IllegalArgumentException(
                    "sortOrder must use FIELD:ASC or FIELD:DESC"
                );
            }
            AllEvaluatorRowsSortField field =
                AllEvaluatorRowsSortField.valueOf(
                    parts[0].trim().toUpperCase(java.util.Locale.ROOT)
                );
            String direction = parts[1]
                .trim()
                .toUpperCase(java.util.Locale.ROOT);
            boolean descending = switch (direction) {
                case "ASC" -> false;
                case "DESC" -> true;
                default -> throw new IllegalArgumentException(
                    "sortOrder direction must be ASC or DESC"
                );
            };
            if (orders.putIfAbsent(
                field,
                new AllEvaluatorRowsSortOrder(field, descending)
            ) != null) {
                throw new IllegalArgumentException(
                    "sortOrder fields must be unique"
                );
            }
        }
        if (orders.isEmpty()) {
            throw new IllegalArgumentException("sortOrder must not be empty");
        }
        return List.copyOf(orders.values());
    }

    @Operation(operationId = "getPushRowDetail")
    @GetMapping(
        value = "/push-evaluations/{runId}/rows/{rowId}",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<RowDetail>> rowDetail(
        @PathVariable UUID runId,
        @PathVariable UUID rowId
    ) {
        return versions.requireRun(runId, V1)
            .then(rowDetails.latest(runId, rowId))
            .map(detail -> ResponseEntity.ok()
                .eTag(detail.etag())
                .cacheControl(CacheControl.noStore())
                .body(detail));
    }

    @Operation(operationId = "getPushRowEvaluationDetail")
    @GetMapping(
        value = "/push-evaluations/{runId}/rows/{rowId}"
            + "/evaluations/{rowEvaluationId}",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<RowDetail>> rowEvaluationDetail(
        @PathVariable UUID runId,
        @PathVariable UUID rowId,
        @PathVariable UUID rowEvaluationId
    ) {
        return versions.requireRun(runId, V1)
            .then(rowDetails.revision(runId, rowId, rowEvaluationId))
            .map(detail -> ResponseEntity.ok()
                .eTag(detail.etag())
                .cacheControl(CacheControl.noStore())
                .body(detail));
    }

    @Operation(operationId = "createCorrectedPushRun")
    @PostMapping(
        value = "/push-evaluations/{runId}/rows/{rowId}"
            + "/corrected-runs",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<CorrectedRunResponse>> createCorrectedRun(
        @PathVariable UUID runId,
        @PathVariable UUID rowId,
        @RequestHeader(
            value = HttpHeaders.IF_MATCH,
            required = false
        )
        String ifMatch,
        @RequestHeader(
            value = "Idempotency-Key",
            required = false
        )
        String idempotencyKey,
        @Valid @RequestBody CorrectedRunRequest request
    ) {
        return versions.requireRun(runId, V1)
            .then(correctedRuns.create(
                runId,
                rowId,
                ifMatch,
                idempotencyKey,
                request.toDomain()
            ))
            .map(created -> {
                CorrectedRunResponse response =
                    CorrectedRunResponse.from(created);
                return ResponseEntity.status(HttpStatus.ACCEPTED)
                    .location(URI.create(response.statusUrl()))
                    .cacheControl(CacheControl.noStore())
                    .body(response);
            });
    }

    @Operation(operationId = "createPushRowEvaluation")
    @PostMapping(
        value = "/push-evaluations/{runId}/rows/{rowId}"
            + "/evaluations",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<RowEvaluationResponse>> createRowEvaluation(
        @PathVariable UUID runId,
        @PathVariable UUID rowId,
        @RequestHeader(
            value = HttpHeaders.IF_MATCH,
            required = false
        )
        String ifMatch,
        @RequestHeader(
            value = "Idempotency-Key",
            required = false
        )
        String idempotencyKey,
        @Valid @RequestBody RowEvaluationRequest request
    ) {
        return versions.requireRun(runId, V1)
            .then(rowEvaluations.create(
                runId,
                rowId,
                ifMatch,
                idempotencyKey,
                request.toDomain()
            ))
            .map(resource -> {
                RowEvaluationResponse response =
                    RowEvaluationResponse.from(resource);
                return ResponseEntity.status(HttpStatus.ACCEPTED)
                    .location(URI.create(response.statusUrl()))
                    .eTag(resource.etag())
                    .cacheControl(CacheControl.noStore())
                    .body(response);
            });
    }

    @Operation(operationId = "retryPushRowEvaluation")
    @PostMapping(
        value = "/push-evaluations/{runId}/rows/{rowId}"
            + "/evaluations/{rowEvaluationId}/retry",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<RowEvaluationResponse>> retryRowEvaluation(
        @PathVariable UUID runId,
        @PathVariable UUID rowId,
        @PathVariable UUID rowEvaluationId,
        @RequestHeader(
            value = "Idempotency-Key",
            required = false
        )
        String idempotencyKey
    ) {
        return versions.requireRun(runId, V1)
            .then(rowEvaluations.retry(
                runId,
                rowId,
                rowEvaluationId,
                idempotencyKey
            ))
            .map(resource -> {
                RowEvaluationResponse response =
                    RowEvaluationResponse.from(resource);
                return ResponseEntity.status(HttpStatus.ACCEPTED)
                    .location(URI.create(response.statusUrl()))
                    .eTag(resource.etag())
                    .cacheControl(CacheControl.noStore())
                    .body(response);
            });
    }

    @Operation(operationId = "cancelPushRowEvaluation")
    @PostMapping(
        value = "/push-evaluations/{runId}/rows/{rowId}"
            + "/evaluations/{rowEvaluationId}/cancel",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<RowEvaluationResponse>> cancelRowEvaluation(
        @PathVariable UUID runId,
        @PathVariable UUID rowId,
        @PathVariable UUID rowEvaluationId,
        @RequestHeader(
            value = "Idempotency-Key",
            required = false
        )
        String idempotencyKey
    ) {
        return versions.requireRun(runId, V1)
            .then(rowEvaluations.cancel(
                runId,
                rowId,
                rowEvaluationId,
                idempotencyKey
            ))
            .map(resource -> {
                RowEvaluationResponse response =
                    RowEvaluationResponse.from(resource);
                return ResponseEntity.status(HttpStatus.ACCEPTED)
                    .location(URI.create(response.statusUrl()))
                    .eTag(resource.etag())
                    .cacheControl(CacheControl.noStore())
                    .body(response);
            });
    }

    @Operation(operationId = "reviewPushRowEvaluation")
    @PostMapping(
        value = "/push-evaluations/{runId}/rows/{rowId}"
            + "/evaluations/{rowEvaluationId}/review",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ReviewResult>> reviewRowEvaluation(
        @PathVariable UUID runId,
        @PathVariable UUID rowId,
        @PathVariable UUID rowEvaluationId,
        @RequestHeader(
            value = HttpHeaders.IF_MATCH,
            required = false
        )
        String ifMatch,
        @Valid @RequestBody RowReviewRequest request
    ) {
        return versions.requireRun(runId, V1)
            .then(Mono.defer(() -> rowDetails.review(
                runId,
                rowId,
                rowEvaluationId,
                PushReviewVersionParser.parse(ifMatch),
                request.reviewAction(),
                request.findingId(),
                request.reason(),
                request.manualDraftHash()
            )))
            .map(result -> ResponseEntity.ok()
                .eTag(result.etag())
                .cacheControl(CacheControl.noStore())
                .body(result));
    }

}
