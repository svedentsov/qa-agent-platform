package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.api.PushEvaluationApi
        .CorrectedExportRequest;
import com.svedentsov.qa.pushquality.api.PushEvaluationApi
        .ExportCreatedResponse;
import com.svedentsov.qa.pushquality.api.PushEvaluationApi
        .ExportStatusResponse;
import com.svedentsov.qa.pushquality.application
        .PushAuditTransportVersionService;
import com.svedentsov.qa.pushquality.application.PushEvaluationExportService;
import com.svedentsov.qa.pushquality.application.PushMetricQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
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

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.api.PushEvaluationHttpSupport
        .attachment;
import static com.svedentsov.qa.pushquality.api.PushEvaluationHttpSupport
        .csvMediaType;
import static com.svedentsov.qa.pushquality.domain.PushExportContracts
        .CORRECTED_CSV_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushExportContracts
        .FORMULA_ESCAPE_VERSION;
import static com.svedentsov.qa.pushquality.application
        .PushAuditTransportVersionService.ApiVersion.V1;

/** Snapshot-bound report exports and durable corrected-export resources. */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Push Quality Exports")
public final class PushExportController {

    private final PushAuditTransportVersionService versions;
    private final PushEvaluationExportService exports;
    private final PushMetricQueryService metricQueries;
    private final PushEvaluationFilterParser filterParser;

    public PushExportController(
            PushAuditTransportVersionService versions,
            PushEvaluationExportService exports,
            PushMetricQueryService metricQueries,
            PushEvaluationFilterParser filterParser
    ) {
        this.versions = Objects.requireNonNull(versions, "versions");
        this.exports = Objects.requireNonNull(exports, "exports");
        this.metricQueries = Objects.requireNonNull(
                metricQueries,
                "metricQueries"
        );
        this.filterParser = Objects.requireNonNull(
                filterParser,
                "filterParser"
        );
    }

    @Operation(operationId = "downloadPushAnnotatedExport")
    @GetMapping(
            value = "/push-evaluations/{runId}/export",
            produces = "text/csv"
    )
    public Mono<ResponseEntity<Flux<DataBuffer>>> annotatedExport(
            @PathVariable UUID runId,
            @RequestParam(name = "format", defaultValue = "annotated_csv")
            String format,
            @RequestHeader(
                    value = "X-Push-Snapshot-Token",
                    required = false
            )
            String snapshotToken,
            @RequestParam MultiValueMap<String, String> parameters
    ) {
        if (!"annotated_csv".equalsIgnoreCase(format)) {
            return Mono.error(new IllegalArgumentException(
                    "Only annotated_csv is supported by this endpoint"
            ));
        }
        return versions.requireRun(runId, V1)
                .then(metricQueries.selection(
                        runId,
                        snapshotToken,
                        filterParser.parse(parameters, Set.of("format"))
                ))
                .flatMap(selection -> exports.annotated(
                        runId,
                        selection,
                        DefaultDataBufferFactory.sharedInstance
                ))
                .map(export -> ResponseEntity.ok()
                        .contentType(csvMediaType())
                        .cacheControl(CacheControl.noStore())
                        .header(
                                HttpHeaders.CONTENT_DISPOSITION,
                                attachment(export.filename())
                        )
                        .header(
                                "X-Push-Report-Fingerprint",
                                export.reportFingerprint()
                        )
                        .header(
                                "X-CSV-Schema-Version",
                                export.csvSchemaVersion()
                        )
                        .header(
                                "X-Formula-Escape-Version",
                                export.formulaEscapeVersion()
                        )
                        .body(export.content()));
    }

    @Operation(operationId = "downloadPushStructuredRemediations")
    @GetMapping(
            value = "/push-evaluations/{runId}"
                    + "/export/structured-remediations",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<Flux<DataBuffer>>> structuredExport(
            @PathVariable UUID runId,
            @RequestHeader(
                    value = "X-Push-Snapshot-Token",
                    required = false
            )
            String snapshotToken,
            @RequestParam MultiValueMap<String, String> parameters
    ) {
        return versions.requireRun(runId, V1)
                .then(metricQueries.selection(
                        runId,
                        snapshotToken,
                        filterParser.parse(parameters, Set.of())
                ))
                .flatMap(selection -> exports.structuredJson(
                        runId,
                        selection,
                        DefaultDataBufferFactory.sharedInstance
                ))
                .map(export -> ResponseEntity.ok()
                        .contentType(MediaType.APPLICATION_JSON)
                        .cacheControl(CacheControl.noStore())
                        .header(
                                HttpHeaders.CONTENT_DISPOSITION,
                                attachment(export.filename())
                        )
                        .header(
                                "X-Push-Report-Fingerprint",
                                export.reportFingerprint()
                        )
                        .header(
                                "X-Export-Schema-Version",
                                export.csvSchemaVersion()
                        )
                        .body(export.content()));
    }

    @Operation(operationId = "downloadPushHumanSummary")
    @GetMapping(
            value = "/push-evaluations/{runId}/export/summary",
            produces = MediaType.TEXT_PLAIN_VALUE
    )
    public Mono<ResponseEntity<Flux<DataBuffer>>> summaryExport(
            @PathVariable UUID runId,
            @RequestHeader(
                    value = "X-Push-Snapshot-Token",
                    required = false
            )
            String snapshotToken,
            @RequestParam MultiValueMap<String, String> parameters
    ) {
        return versions.requireRun(runId, V1)
                .then(metricQueries.selection(
                        runId,
                        snapshotToken,
                        filterParser.parse(parameters, Set.of())
                ))
                .flatMap(selection -> exports.humanSummary(
                        runId,
                        selection,
                        DefaultDataBufferFactory.sharedInstance
                ))
                .map(export -> ResponseEntity.ok()
                        .contentType(new MediaType(
                                "text",
                                "plain",
                                StandardCharsets.UTF_8
                        ))
                        .cacheControl(CacheControl.noStore())
                        .header(
                                HttpHeaders.CONTENT_DISPOSITION,
                                attachment(export.filename())
                        )
                        .header(
                                "X-Push-Report-Fingerprint",
                                export.reportFingerprint()
                        )
                        .header(
                                "X-Export-Schema-Version",
                                export.csvSchemaVersion()
                        )
                        .body(export.content()));
    }

    @Operation(operationId = "createPushCorrectedExport")
    @PostMapping(
            value = "/push-evaluations/{runId}/exports",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ExportCreatedResponse>> createCorrectedExport(
            @PathVariable UUID runId,
            @RequestHeader(
                    value = "Idempotency-Key",
                    required = false
            )
            String idempotencyKey,
            @Valid @RequestBody CorrectedExportRequest request
    ) {
        return versions.requireRun(runId, V1)
                .then(exports.createCorrected(
                        runId,
                        idempotencyKey,
                        request.toDomain()
                ))
                .map(created -> ResponseEntity.status(HttpStatus.ACCEPTED)
                        .location(URI.create(
                                "/api/v1/push-evaluations/" + runId
                                        + "/exports/" + created.job().id()
                        ))
                        .body(ExportCreatedResponse.from(
                                created.job(),
                                created.downloadToken()
                        )));
    }

    @Operation(operationId = "getPushExportStatus")
    @GetMapping(
            value = "/push-evaluations/{runId}/exports/{exportId}",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ExportStatusResponse> exportStatus(
            @PathVariable UUID runId,
            @PathVariable UUID exportId
    ) {
        return versions.requireRun(runId, V1)
                .then(exports.status(runId, exportId))
                .map(ExportStatusResponse::from);
    }

    @Operation(operationId = "downloadPushCorrectedExport")
    @GetMapping(
            value = "/push-evaluations/{runId}"
                    + "/exports/{exportId}/download",
            produces = "text/csv"
    )
    public Mono<ResponseEntity<Flux<DataBuffer>>> downloadExport(
            @PathVariable UUID runId,
            @PathVariable UUID exportId,
            @RequestHeader(
                    value = "X-Export-Token",
                    required = false
            )
            String downloadToken
    ) {
        return versions.requireRun(runId, V1)
                .then(exports.download(
                        runId,
                        exportId,
                        downloadToken,
                        DefaultDataBufferFactory.sharedInstance
                ))
                .map(download -> ResponseEntity.ok()
                        .contentType(csvMediaType())
                        .contentLength(download.job().artifactBytes())
                        .cacheControl(CacheControl.noStore())
                        .header(
                                HttpHeaders.CONTENT_DISPOSITION,
                                attachment(download.filename())
                        )
                        .header(
                                "X-Push-Report-Fingerprint",
                                download.job().reportFingerprint()
                        )
                        .header(
                                "X-CSV-Schema-Version",
                                CORRECTED_CSV_SCHEMA_VERSION
                        )
                        .header(
                                "X-Formula-Escape-Version",
                                FORMULA_ESCAPE_VERSION
                        )
                        .body(download.content()));
    }
}
