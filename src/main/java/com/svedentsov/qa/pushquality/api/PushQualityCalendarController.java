package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushQualityCalendarService;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.domain.PushQualityCalendarContracts.CalendarMetric;
import com.svedentsov.qa.pushquality.domain.PushQualityCalendarContracts.CalendarRequest;
import com.svedentsov.qa.pushquality.domain.PushQualityCalendarContracts.CalendarResponse;
import com.svedentsov.qa.pushquality.domain.PushQualityCalendarContracts.RunScope;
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
 * Project-level quality and audit cadence calendar.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-evaluations")
@Tag(name = "Push Quality Calendar")
public final class PushQualityCalendarController {

    private final PushQualityCalendarService service;

    public PushQualityCalendarController(
        PushQualityCalendarService service
    ) {
        this.service = service;
    }

    @Operation(operationId = "getPushQualityCalendar")
    @GetMapping(
        value = "/calendar",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<CalendarResponse>> calendar(
        @PathVariable UUID projectId,
        @RequestParam(defaultValue = "90") int windowDays,
        @RequestParam(defaultValue = "Europe/Moscow") String timeZone,
        @RequestParam(defaultValue = "batch") String runScope,
        @RequestParam(defaultValue = "overall-score") String metric,
        @RequestHeader(value = "If-None-Match", required = false)
        String ifNoneMatch
    ) {
        CalendarRequest request;
        try {
            request = new CalendarRequest(
                windowDays,
                timeZone,
                runScope(runScope),
                CalendarMetric.fromId(metric)
            );
        } catch (IllegalArgumentException invalid) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST,
                invalid.getMessage()
            ));
        }
        return service.calendar(projectId, request)
            .map(response -> {
                String etag = response.snapshotToken();
                if (etagMatches(ifNoneMatch, etag)) {
                    return ResponseEntity
                        .status(HttpStatus.NOT_MODIFIED)
                        .eTag(etag)
                        .cacheControl(CacheControl.noStore())
                        .<CalendarResponse>build();
                }
                return ResponseEntity.ok()
                    .eTag(etag)
                    .cacheControl(CacheControl.noStore())
                    .body(response);
            });
    }

    private static RunScope runScope(String value) {
        if (value == null) {
            return RunScope.BATCH;
        }
        try {
            return RunScope.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException(
                "runScope должен быть batch, all или corrections",
                invalid
            );
        }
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
}
