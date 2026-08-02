package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.api.PushEvaluationApi
        .CorrectedRunRequest;
import com.svedentsov.qa.pushquality.api.PushEvaluationApi
        .CorrectedRunResponse;
import com.svedentsov.qa.pushquality.api.PushEvaluationApi
        .RowEvaluationRequest;
import com.svedentsov.qa.pushquality.api.PushEvaluationApi
        .RowEvaluationResponse;
import com.svedentsov.qa.pushquality.api.PushEvaluationApi.RowReviewRequest;
import com.svedentsov.qa.pushquality.api.PushEvaluationApi.RowsResponse;
import com.svedentsov.qa.pushquality.application.PushCorrectedRunService;
import com.svedentsov.qa.pushquality.application.PushEvaluationLifecycleService;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPageLimits;
import com.svedentsov.qa.pushquality.application.PushMetricQueryService;
import com.svedentsov.qa.pushquality.application.PushRowDetailService;
import com.svedentsov.qa.pushquality.application.PushRowEvaluationService;
import com.svedentsov.qa.pushquality.application.PushSourceRowSummaryService;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .ReviewResult;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.RowDetail;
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
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Row list, immutable evaluation revisions, review and correction resources. */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Push Quality Rows")
public final class PushRowController {

    private final PushEvaluationLifecycleService lifecycle;
    private final PushMetricQueryService metricQueries;
    private final PushEvaluationFilterParser filterParser;
    private final PushRowDetailService rowDetails;
    private final PushSourceRowSummaryService rowSummaries;
    private final PushRowEvaluationService rowEvaluations;
    private final PushCorrectedRunService correctedRuns;

    public PushRowController(
            PushEvaluationLifecycleService lifecycle,
            PushMetricQueryService metricQueries,
            PushEvaluationFilterParser filterParser,
            PushRowDetailService rowDetails,
            PushSourceRowSummaryService rowSummaries,
            PushRowEvaluationService rowEvaluations,
            PushCorrectedRunService correctedRuns
    ) {
        this.lifecycle = Objects.requireNonNull(lifecycle, "lifecycle");
        this.metricQueries = Objects.requireNonNull(metricQueries, "metricQueries");
        this.filterParser = Objects.requireNonNull(filterParser, "filterParser");
        this.rowDetails = Objects.requireNonNull(rowDetails, "rowDetails");
        this.rowSummaries = Objects.requireNonNull(rowSummaries, "rowSummaries");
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
        if (live) {
            return lifecycle.rows(runId, page, size)
                    .flatMap(rows -> rowSummaries.load(rows, null))
                    .map(RowsResponse::from);
        }
        return metricQueries.rows(
                        runId,
                        snapshotToken,
                        filterParser.parse(
                                parameters,
                                Set.of("page", "size")
                        ),
                        page,
                        size
                )
                .flatMap(snapshot -> rowSummaries
                        .load(snapshot.rows(), snapshot.dataWatermark())
                        .map(summaries -> RowsResponse.from(snapshot, summaries)));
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
        return rowDetails.latest(runId, rowId)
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
        return rowDetails.revision(runId, rowId, rowEvaluationId)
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
        return correctedRuns.create(
                        runId,
                        rowId,
                        ifMatch,
                        idempotencyKey,
                        request.toDomain()
                )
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
        return rowEvaluations.create(
                        runId,
                        rowId,
                        ifMatch,
                        idempotencyKey,
                        request.toDomain()
                )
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
        return rowEvaluations.retry(
                        runId,
                        rowId,
                        rowEvaluationId,
                        idempotencyKey
                )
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
        return rowDetails.review(
                        runId,
                        rowId,
                        rowEvaluationId,
                        reviewVersion(ifMatch),
                        request.reviewAction(),
                        request.findingId(),
                        request.reason(),
                        request.manualDraftHash()
                )
                .map(result -> ResponseEntity.ok()
                        .eTag(result.etag())
                        .cacheControl(CacheControl.noStore())
                        .body(result));
    }

    private static long reviewVersion(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.PRECONDITION_REQUIRED,
                    "If-Match review version is required"
            );
        }
        String normalized = ifMatch.trim();
        if (normalized.startsWith("W/")) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Weak review ETag is not supported"
            );
        }
        if (normalized.length() >= 2
                && normalized.startsWith("\"")
                && normalized.endsWith("\"")) {
            normalized = normalized.substring(
                    1,
                    normalized.length() - 1
            );
        }
        if (normalized.startsWith("push-review-")) {
            normalized = normalized.substring("push-review-".length());
        }
        try {
            long version = Long.parseLong(normalized);
            if (version < 0) {
                throw new NumberFormatException("negative");
            }
            return version;
        } catch (NumberFormatException error) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "If-Match review version is invalid"
            );
        }
    }
}
