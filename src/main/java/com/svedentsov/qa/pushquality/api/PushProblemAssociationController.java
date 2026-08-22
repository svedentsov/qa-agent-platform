package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushProblemAssociationService;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.AssociationRequest;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.AssociationResponse;
import com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.OccurrencesResponse;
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

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.BAD_REQUEST;
import static com.svedentsov.qa.pushquality.domain.PushProblemAssociationContracts.DEFAULT_WINDOW_DAYS;

/**
 * Project-level evaluator problem-association resources.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-evaluations")
@Tag(name = "Push Quality Problem Associations")
public final class PushProblemAssociationController {

    private static final int MAXIMUM_WINDOW_DAYS = 366;

    private final PushProblemAssociationService service;

    public PushProblemAssociationController(
        PushProblemAssociationService service
    ) {
        this.service = service;
    }

    @Operation(operationId = "getPushProblemAssociations")
    @GetMapping(
        value = "/problem-associations",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<AssociationResponse>> associations(
        @PathVariable UUID projectId,
        @RequestParam(required = false) Instant from,
        @RequestParam(required = false) Instant to,
        @RequestParam(required = false) Integer windowDays,
        @RequestParam(required = false) String segmentId,
        @RequestParam(required = false) UUID profileId,
        @RequestParam(required = false) String source,
        @RequestParam(required = false) List<String> runTypes,
        @RequestParam(required = false) List<String> rowVerdicts,
        @RequestParam(defaultValue = "LOW_SCORE_OR_FINDING")
        String problemMode,
        @RequestParam(defaultValue = "10") int minimumSupportRows,
        @RequestParam(defaultValue = "3") int minimumSupportRuns,
        @RequestParam(defaultValue = "true") boolean includeLowSupport,
        @RequestHeader(value = "If-None-Match", required = false)
        String ifNoneMatch
    ) {
        AssociationRequest request = request(
            from,
            to,
            windowDays,
            segmentId,
            profileId,
            source,
            runTypes,
            rowVerdicts,
            problemMode,
            minimumSupportRows,
            minimumSupportRuns,
            includeLowSupport
        );
        return service.associations(projectId, request)
            .map(response -> {
                String etag = response.snapshot().token();
                if (etagMatches(ifNoneMatch, etag)) {
                    return ResponseEntity
                        .status(HttpStatus.NOT_MODIFIED)
                        .eTag(etag)
                        .cacheControl(CacheControl.noStore())
                        .<AssociationResponse>build();
                }
                return ResponseEntity.ok()
                    .eTag(etag)
                    .cacheControl(CacheControl.noStore())
                    .body(response);
            });
    }

    @Operation(operationId = "listPushProblemAssociationOccurrences")
    @GetMapping(
        value = "/problem-associations/pairs/{leftEvaluatorCode}/"
            + "{rightEvaluatorCode}/occurrences",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<OccurrencesResponse>> occurrences(
        @PathVariable UUID projectId,
        @PathVariable String leftEvaluatorCode,
        @PathVariable String rightEvaluatorCode,
        @RequestParam String snapshotToken,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "25") int size,
        @RequestParam(defaultValue = "LATEST_DESC") String sort
    ) {
        if (!"LATEST_DESC".equals(sort)) {
            return Mono.error(invalid("Поддерживается только sort=LATEST_DESC"));
        }
        if (snapshotToken == null
            || !snapshotToken.matches("[0-9a-f]{64}")) {
            return Mono.error(invalid("Некорректный snapshotToken"));
        }
        return service.occurrences(
                projectId,
                snapshotToken,
                leftEvaluatorCode,
                rightEvaluatorCode,
                page,
                size
            )
            .map(response -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(response));
    }

    private static AssociationRequest request(
        Instant from,
        Instant to,
        Integer windowDays,
        String segmentId,
        UUID profileId,
        String source,
        List<String> runTypes,
        List<String> rowVerdicts,
        String problemMode,
        int minimumSupportRows,
        int minimumSupportRuns,
        boolean includeLowSupport
    ) {
        if (!"LOW_SCORE_OR_FINDING".equals(problemMode)) {
            throw invalid("Поддерживается только LOW_SCORE_OR_FINDING");
        }
        Instant normalizedFrom;
        Instant normalizedTo;
        if (from != null || to != null) {
            if (from == null || to == null || windowDays != null) {
                throw invalid(
                    "Передайте либо from + to, либо только windowDays"
                );
            }
            normalizedFrom = from.truncatedTo(ChronoUnit.MILLIS);
            normalizedTo = to.truncatedTo(ChronoUnit.MILLIS);
        } else {
            int days = windowDays == null ? DEFAULT_WINDOW_DAYS : windowDays;
            if (days < 1 || days > MAXIMUM_WINDOW_DAYS) {
                throw invalid("windowDays должен быть в диапазоне 1..366");
            }
            normalizedTo = Instant.now().truncatedTo(ChronoUnit.MILLIS);
            normalizedFrom = normalizedTo.minus(Duration.ofDays(days));
        }
        if (normalizedFrom.isAfter(normalizedTo)
            || Duration.between(normalizedFrom, normalizedTo)
                .compareTo(Duration.ofDays(MAXIMUM_WINDOW_DAYS)) > 0) {
            throw invalid("Период должен быть упорядочен и не больше 366 дней");
        }
        try {
            return new AssociationRequest(
                normalizedFrom,
                normalizedTo,
                segmentId,
                profileId,
                source,
                values(runTypes),
                values(rowVerdicts),
                minimumSupportRows,
                minimumSupportRuns,
                includeLowSupport
            );
        } catch (IllegalArgumentException error) {
            throw invalid(error.getMessage());
        }
    }

    private static Set<String> values(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return Set.of();
        }
        Set<String> values = new LinkedHashSet<>();
        raw.stream()
            .filter(value -> value != null && !value.isBlank())
            .flatMap(value -> Arrays.stream(value.split(",")))
            .map(String::trim)
            .filter(value -> !value.isEmpty())
            .map(value -> value.toUpperCase(Locale.ROOT))
            .forEach(values::add);
        return Set.copyOf(values);
    }

    private static boolean etagMatches(String header, String etag) {
        if (header == null || header.isBlank()) {
            return false;
        }
        return Arrays.stream(header.split(","))
            .map(String::trim)
            .map(value -> value.startsWith("W/") ? value.substring(2) : value)
            .map(value -> value.replace("\"", ""))
            .anyMatch(value -> value.equals(etag) || "*".equals(value));
    }

    private static PushQualityFailure invalid(String message) {
        return new PushQualityFailure(BAD_REQUEST, message);
    }
}
