package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushQualityInvestigationService;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.AffectedRowsResponse;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.AffectedRowsSort;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.BaselineMode;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.Hierarchy;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.InvestigationRequest;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.InvestigationResponse;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.Metric;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.RunScope;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.BAD_REQUEST;

/**
 * Project-scoped quality investigation snapshot and its lazy affected rows.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-evaluations")
@Tag(name = "Push Quality Investigation")
public final class PushQualityInvestigationController {

    private final PushQualityInvestigationService service;

    public PushQualityInvestigationController(
        PushQualityInvestigationService service
    ) {
        this.service = service;
    }

    @Operation(operationId = "getPushQualityInvestigation")
    @GetMapping(
        value = "/investigation",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<InvestigationResponse>> investigation(
        @PathVariable UUID projectId,
        @RequestParam(defaultValue = "90") int windowDays,
        @RequestParam(defaultValue = "batch") String runScope,
        @RequestParam(required = false) UUID candidateRunId,
        @RequestParam(defaultValue = "previous-compatible")
        String baselineMode,
        @RequestParam(required = false) UUID baselineRunId,
        @RequestParam(defaultValue = "macro") String hierarchy,
        @RequestParam(defaultValue = "delta") String metric,
        @RequestHeader(value = "If-None-Match", required = false)
        String ifNoneMatch
    ) {
        InvestigationRequest request;
        try {
            request = new InvestigationRequest(
                windowDays,
                value(runScope, RunScope.class, "runScope"),
                candidateRunId,
                dashedValue(
                    baselineMode,
                    BaselineMode.class,
                    "baselineMode"
                ),
                baselineRunId,
                value(hierarchy, Hierarchy.class, "hierarchy"),
                value(metric, Metric.class, "metric")
            );
        } catch (IllegalArgumentException invalid) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST,
                invalid.getMessage()
            ));
        }
        return service.investigate(projectId, request)
            .map(response -> {
                String etag = response.snapshot().token();
                if (etagMatches(ifNoneMatch, etag)) {
                    return ResponseEntity
                        .status(HttpStatus.NOT_MODIFIED)
                        .eTag(etag)
                        .cacheControl(CacheControl.noStore())
                        .<InvestigationResponse>build();
                }
                return ResponseEntity.ok()
                    .eTag(etag)
                    .cacheControl(CacheControl.noStore())
                    .body(response);
            });
    }

    @Operation(operationId = "listPushQualityInvestigationAffectedRows")
    @GetMapping(
        value = "/investigation/selections/{selectionId}/rows",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<AffectedRowsResponse>> affectedRows(
        @PathVariable UUID projectId,
        @PathVariable String selectionId,
        @RequestParam String snapshotToken,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "25") int size,
        @RequestParam(defaultValue = "attention-first") String sort
    ) {
        if (!opaqueId(selectionId)) {
            return Mono.error(invalid("Некорректный selectionId"));
        }
        if (!opaqueId(snapshotToken)) {
            return Mono.error(invalid("Некорректный snapshotToken"));
        }
        AffectedRowsSort parsedSort;
        try {
            parsedSort = dashedValue(
                sort,
                AffectedRowsSort.class,
                "sort"
            );
        } catch (IllegalArgumentException invalid) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST,
                invalid.getMessage()
            ));
        }
        return service.affectedRows(
                projectId,
                snapshotToken,
                selectionId,
                page,
                size,
                parsedSort
            )
            .map(response -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(response));
    }

    private static <T extends Enum<T>> T value(
        String raw,
        Class<T> type,
        String field
    ) {
        try {
            return Enum.valueOf(
                type,
                raw.trim().toUpperCase(Locale.ROOT)
            );
        } catch (RuntimeException invalid) {
            throw new IllegalArgumentException(
                "Некорректный параметр " + field,
                invalid
            );
        }
    }

    private static <T extends Enum<T>> T dashedValue(
        String raw,
        Class<T> type,
        String field
    ) {
        return value(raw.replace('-', '_'), type, field);
    }

    private static boolean opaqueId(String value) {
        return value != null && value.matches("[0-9a-f]{64}");
    }

    private static boolean etagMatches(String header, String etag) {
        if (header == null || header.isBlank()) {
            return false;
        }
        return Arrays.stream(header.split(","))
            .map(String::trim)
            .map(value -> value.startsWith("W/")
                ? value.substring(2)
                : value)
            .map(value -> value.replace("\"", ""))
            .anyMatch(value -> value.equals(etag) || "*".equals(value));
    }

    private static PushQualityFailure invalid(String message) {
        return new PushQualityFailure(BAD_REQUEST, message);
    }
}
