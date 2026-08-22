package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.api.PushEvaluationApi.CorrectedRunRequest;
import com.svedentsov.qa.pushquality.api.PushEvaluationApi.CorrectedRunResponse;
import com.svedentsov.qa.pushquality.api.PushEvaluationApi.RowEvaluationRequest;
import com.svedentsov.qa.pushquality.api.PushEvaluationApi.RowEvaluationResponse;
import com.svedentsov.qa.pushquality.api.PushEvaluationApi.RowReviewRequest;
import com.svedentsov.qa.pushquality.api.PushEvaluationApi.RowsResponse;
import com.svedentsov.qa.pushquality.api.PushEvaluationApi.EvaluatorSummaryResponse;
import com.svedentsov.qa.pushquality.api.PushEvaluationApi.EvaluatorRowsResponse;
import com.svedentsov.qa.pushquality.api.PushEvaluationApi.AllEvaluatorRowsResponse;
import com.svedentsov.qa.pushquality.api.PushEvaluationApi.TriageMatrixResponse;
import com.svedentsov.qa.pushquality.application.PushCorrectedRunService;
import com.svedentsov.qa.pushquality.application.PushAuditTransportVersionService;
import com.svedentsov.qa.pushquality.application.PushEvaluationLifecycleService;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPageLimits;
import com.svedentsov.qa.pushquality.application.PushMetricQueryService;
import com.svedentsov.qa.pushquality.application.PushRowDetailService;
import com.svedentsov.qa.pushquality.application.PushRowEvaluationService;
import com.svedentsov.qa.pushquality.application.PushSourceRowSummaryService;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ReviewResult;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.RowDetail;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ContentProjection;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowsSortField;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowsSortOrder;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRowStatus;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts.PushSourceRowSummaryPage;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts.RowSelection;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts.SourceRowSummary;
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
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.net.URI;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import static com.svedentsov.qa.pushquality.application.PushAuditTransportVersionService.ApiVersion.V1;

/**
 * Row list, immutable evaluation revisions, review and correction resources.
 */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Push Quality Rows")
public final class PushRowController {

    private static final int SOURCE_SORT_PAGE_SIZE =
        PushEvaluationPageLimits.ROWS_MAX_PAGE_SIZE;

    private final PushAuditTransportVersionService versions;
    private final PushEvaluationLifecycleService lifecycle;
    private final PushMetricQueryService metricQueries;
    private final PushEvaluationFilterParser filterParser;
    private final PushRowDetailService rowDetails;
    private final PushSourceRowSummaryService rowSummaries;
    private final PushRowEvaluationService rowEvaluations;
    private final PushCorrectedRunService correctedRuns;

    public PushRowController(
        PushAuditTransportVersionService versions,
        PushEvaluationLifecycleService lifecycle,
        PushMetricQueryService metricQueries,
        PushEvaluationFilterParser filterParser,
        PushRowDetailService rowDetails,
        PushSourceRowSummaryService rowSummaries,
        PushRowEvaluationService rowEvaluations,
        PushCorrectedRunService correctedRuns
    ) {
        this.versions = Objects.requireNonNull(versions, "versions");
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
        return versions.requireRun(runId, V1).then(Mono.defer(() -> {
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
        List<String> evaluatorCodes = mergeEvaluatorCodes(
            null,
            requestedEvaluatorCodes
        );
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
        @RequestParam(name = "evaluatorCode", required = false)
        String evaluatorCode,
        @RequestParam(name = "status", required = false)
        EvaluatorRowStatus status,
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
        @RequestParam(name = "sort", defaultValue = "ROW_NUMBER")
        AllEvaluatorRowsSortField sort,
        @RequestParam(name = "descending", defaultValue = "false")
        boolean descending,
        @RequestParam(name = "sortOrder", required = false)
        List<String> requestedSortOrders,
        @RequestParam(name = "page", defaultValue = "0") int page,
        @RequestParam(
            name = "size",
            defaultValue = PushEvaluationPageLimits
                .ROWS_DEFAULT_PAGE_SIZE_TEXT
        )
        int size
    ) {
        boolean usesListFilters = requestedEvaluatorCodes != null
            && !requestedEvaluatorCodes.isEmpty()
            || requestedExcludedEvaluatorCodes != null
                && !requestedExcludedEvaluatorCodes.isEmpty()
            || requestedStatuses != null && !requestedStatuses.isEmpty();
        if (usesListFilters
            || requestedSortOrders != null && !requestedSortOrders.isEmpty()) {
            List<AllEvaluatorRowsSortOrder> sortOrders =
                requestedSortOrders == null || requestedSortOrders.isEmpty()
                    ? List.of(new AllEvaluatorRowsSortOrder(
                        sort,
                        descending
                    ))
                    : parseSortOrders(requestedSortOrders);
            List<String> evaluatorCodes = mergeEvaluatorCodes(
                evaluatorCode,
                requestedEvaluatorCodes
            );
            List<String> excludedEvaluatorCodes = mergeEvaluatorCodes(
                null,
                requestedExcludedEvaluatorCodes
            );
            List<EvaluatorRowStatus> statuses = mergeStatuses(
                status,
                requestedStatuses
            );
            return versions.requireRun(runId, V1)
                .then(sourceSortRanks(runId, sortOrders))
                .flatMap(ranks -> lifecycle.allEvaluatorRows(
                    runId,
                    query,
                    evaluatorCodes,
                    excludedEvaluatorCodes,
                    statuses,
                    minimumScore,
                    maximumScore,
                    sortOrders,
                    ranks,
                    page,
                    size
                ))
                .flatMap(value -> rowSummaries
                    .loadSelections(
                        runId,
                        sourceSelections(value),
                        null
                    )
                    .map(summaries -> AllEvaluatorRowsResponse.from(
                        value,
                        summaries
                    )));
        }
        Mono<List<UUID>> sourceRowOrder = sort.requiresSourceContent()
            ? sourceRowOrder(runId, sort, descending)
            : Mono.just(List.of());
        return versions.requireRun(runId, V1)
            .then(sourceRowOrder)
            .flatMap(order -> lifecycle.allEvaluatorRows(
                runId,
                query,
                evaluatorCode,
                status,
                minimumScore,
                maximumScore,
                sort,
                descending,
                order,
                page,
                size
            ))
            .flatMap(value -> rowSummaries
                .loadSelections(
                    runId,
                    sourceSelections(value),
                    null
                )
                .map(summaries -> AllEvaluatorRowsResponse.from(
                    value,
                    summaries
                )));
    }

    public Mono<AllEvaluatorRowsResponse> allEvaluatorRows(
        UUID runId,
        String query,
        String evaluatorCode,
        EvaluatorRowStatus status,
        BigDecimal minimumScore,
        BigDecimal maximumScore,
        AllEvaluatorRowsSortField sort,
        boolean descending,
        int page,
        int size
    ) {
        return allEvaluatorRows(
            runId,
            query,
            evaluatorCode,
            status,
            null,
            null,
            null,
            minimumScore,
            maximumScore,
            sort,
            descending,
            List.of(),
            page,
            size
        );
    }

    private static List<String> mergeEvaluatorCodes(
        String evaluatorCode,
        List<String> requestedEvaluatorCodes
    ) {
        LinkedHashSet<String> values = new LinkedHashSet<>();
        if (evaluatorCode != null) {
            values.add(evaluatorCode);
        }
        if (requestedEvaluatorCodes != null) {
            values.addAll(requestedEvaluatorCodes);
        }
        return List.copyOf(values);
    }

    private static List<EvaluatorRowStatus> mergeStatuses(
        EvaluatorRowStatus status,
        List<EvaluatorRowStatus> requestedStatuses
    ) {
        LinkedHashSet<EvaluatorRowStatus> values = new LinkedHashSet<>();
        if (status != null) {
            values.add(status);
        }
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

    private Mono<Map<AllEvaluatorRowsSortField, Map<UUID, Long>>>
    sourceSortRanks(
        UUID runId,
        List<AllEvaluatorRowsSortOrder> sortOrders
    ) {
        List<AllEvaluatorRowsSortOrder> sourceOrders = sortOrders.stream()
            .filter(order -> order.field().requiresSourceContent())
            .toList();
        if (sourceOrders.isEmpty()) {
            return Mono.just(Map.of());
        }
        return lifecycle.rows(runId, 0, SOURCE_SORT_PAGE_SIZE)
            .flatMap(firstPage -> {
                int totalPages = Math.toIntExact(firstPage.totalPages());
                if (totalPages == 0) {
                    return Mono.just(Map.of());
                }
                return Flux.range(0, totalPages)
                    .concatMap(index -> index == 0
                        ? Mono.just(firstPage)
                        : lifecycle.rows(
                            runId,
                            index,
                            SOURCE_SORT_PAGE_SIZE
                        ))
                    .flatMapSequential(
                        rows -> rowSummaries.load(rows, null),
                        2,
                        1
                    )
                    .concatMapIterable(PushRowController::sourceSortRows)
                    .collectList()
                    .map(rows -> buildSourceSortRanks(rows, sourceOrders));
            });
    }

    private static Map<AllEvaluatorRowsSortField, Map<UUID, Long>>
    buildSourceSortRanks(
        List<SourceSortRow> rows,
        List<AllEvaluatorRowsSortOrder> sourceOrders
    ) {
        LinkedHashMap<AllEvaluatorRowsSortField, Map<UUID, Long>> result =
            new LinkedHashMap<>();
        for (AllEvaluatorRowsSortOrder order : sourceOrders) {
            Comparator<String> textOrder = order.descending()
                ? String.CASE_INSENSITIVE_ORDER.reversed()
                : String.CASE_INSENSITIVE_ORDER;
            Comparator<SourceSortRow> rowOrder = Comparator
                .<SourceSortRow, String>comparing(
                    row -> sourceSortValue(row.summary(), order.field()),
                    Comparator.nullsLast(textOrder)
                )
                .thenComparingInt(SourceSortRow::rowNumber)
                .thenComparing(SourceSortRow::rowId);
            List<SourceSortRow> sortedRows = rows.stream()
                .sorted(rowOrder)
                .toList();
            LinkedHashMap<UUID, Long> ranks = new LinkedHashMap<>();
            String previousValue = null;
            boolean hasPrevious = false;
            long rank = 0;
            for (SourceSortRow row : sortedRows) {
                String value = sourceSortValue(row.summary(), order.field());
                if (!hasPrevious || !sameSourceSortValue(
                    previousValue,
                    value
                )) {
                    rank++;
                    previousValue = value;
                    hasPrevious = true;
                }
                ranks.put(row.rowId(), rank);
            }
            result.put(order.field(), Map.copyOf(ranks));
        }
        return Map.copyOf(result);
    }

    private static boolean sameSourceSortValue(
        String left,
        String right
    ) {
        if (left == null || right == null) return left == right;
        return String.CASE_INSENSITIVE_ORDER.compare(left, right) == 0;
    }

    private Mono<List<UUID>> sourceRowOrder(
        UUID runId,
        AllEvaluatorRowsSortField sort,
        boolean descending
    ) {
        return lifecycle.rows(runId, 0, SOURCE_SORT_PAGE_SIZE)
            .flatMap(firstPage -> {
                int totalPages = Math.toIntExact(firstPage.totalPages());
                if (totalPages == 0) {
                    return Mono.just(List.<UUID>of());
                }
                Comparator<String> textOrder = descending
                    ? String.CASE_INSENSITIVE_ORDER.reversed()
                    : String.CASE_INSENSITIVE_ORDER;
                Comparator<SourceSortRow> rowOrder = Comparator
                    .<SourceSortRow, String>comparing(
                        row -> sourceSortValue(row.summary(), sort),
                        Comparator.nullsLast(textOrder)
                    )
                    .thenComparingInt(SourceSortRow::rowNumber)
                    .thenComparing(SourceSortRow::rowId);
                return Flux.range(0, totalPages)
                    .concatMap(index -> index == 0
                        ? Mono.just(firstPage)
                        : lifecycle.rows(
                            runId,
                            index,
                            SOURCE_SORT_PAGE_SIZE
                        ))
                    .flatMapSequential(
                        rows -> rowSummaries.load(rows, null),
                        2,
                        1
                    )
                    .concatMapIterable(PushRowController::sourceSortRows)
                    .collectSortedList(rowOrder)
                    .map(rows -> rows.stream()
                        .map(SourceSortRow::rowId)
                        .toList());
            });
    }

    private static List<SourceSortRow> sourceSortRows(
        PushSourceRowSummaryPage page
    ) {
        return IntStream.range(0, page.summaries().size())
            .mapToObj(index -> new SourceSortRow(
                page.rows().items().get(index).rowId(),
                page.rows().items().get(index).rowNumber(),
                page.summaries().get(index)
            ))
            .toList();
    }

    private static String sourceSortValue(
        SourceRowSummary summary,
        AllEvaluatorRowsSortField sort
    ) {
        ContentProjection content = summary.content();
        if (content == null) {
            return null;
        }
        return switch (sort) {
            case TITLE -> content.title();
            case DESCRIPTION -> content.description();
            case INSIGHT_TITLE -> content.insightTitle();
            case INSIGHT_DESCRIPTION -> content.insightDescription();
            default -> throw new IllegalArgumentException(
                "source content is not required for " + sort
            );
        };
    }

    private record SourceSortRow(
        UUID rowId,
        int rowNumber,
        SourceRowSummary summary
    ) {
    }

    private static List<RowSelection> sourceSelections(
        AllEvaluatorRowsPage value
    ) {
        LinkedHashMap<UUID, UUID> uniqueRows = new LinkedHashMap<>();
        value.items().forEach(item -> {
            if (uniqueRows.containsKey(item.rowId())) {
                if (!Objects.equals(
                    uniqueRows.get(item.rowId()),
                    item.rowEvaluationId()
                )) {
                    throw new IllegalArgumentException(
                        "all-evaluator row revisions are inconsistent"
                    );
                }
            } else {
                uniqueRows.put(item.rowId(), item.rowEvaluationId());
            }
        });
        List<java.util.Map.Entry<UUID, UUID>> entries = List.copyOf(
            uniqueRows.entrySet()
        );
        return IntStream.range(0, entries.size())
            .mapToObj(index -> new RowSelection(
                index,
                entries.get(index).getKey(),
                entries.get(index).getValue()
            ))
            .toList();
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
