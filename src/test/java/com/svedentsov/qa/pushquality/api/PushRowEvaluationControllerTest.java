package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushCorrectedRunService;
import com.svedentsov.qa.pushquality.application
        .PushAuditTransportVersionService;
import com.svedentsov.qa.pushquality.application.PushEvaluationLifecycleService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorResultsQueryService;
import com.svedentsov.qa.pushquality.application.PushMetricQueryService;
import com.svedentsov.qa.pushquality.application.PushRowDetailService;
import com.svedentsov.qa.pushquality.application.PushRowEvaluationService;
import com.svedentsov.qa.pushquality.application
        .PushSourceRowSummaryService;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .RowEvaluationStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .EvaluationMode;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .Request;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushRowEvaluationControllerTest {

    private static final UUID RUN_ID = UUID.fromString(
            "72000000-0000-0000-0000-000000000001"
    );
    private static final UUID ROW_ID = UUID.fromString(
            "72000000-0000-0000-0000-000000000002"
    );
    private static final UUID EVALUATION_ID = UUID.fromString(
            "72000000-0000-0000-0000-000000000003"
    );
    private static final UUID PARENT_ID = UUID.fromString(
            "72000000-0000-0000-0000-000000000004"
    );

    private PushRowEvaluationService rowEvaluations;
    private WebTestClient client;

    @BeforeEach
    void setUp() {
        rowEvaluations = mock(PushRowEvaluationService.class);
        PushAuditTransportVersionService versions =
                mock(PushAuditTransportVersionService.class);
        when(versions.requireRun(any(), any())).thenReturn(Mono.empty());
        client = WebTestClient.bindToController(
                new PushRowController(
                        versions,
                        mock(PushEvaluationLifecycleService.class),
                        mock(PushMetricQueryService.class),
                        new PushEvaluationFilterParser(),
                        mock(PushRowDetailService.class),
                        mock(PushSourceRowSummaryService.class),
                        mock(PushEvaluatorResultsQueryService.class),
                        rowEvaluations,
                        mock(PushCorrectedRunService.class)
                )
        ).build();
    }

    @Test
    void createRequiresBothConcurrencyHeaders() {
        when(rowEvaluations.create(
                eq(RUN_ID),
                eq(ROW_ID),
                isNull(),
                eq("command-key"),
                any()
        )).thenReturn(precondition("If-Match row version is required"));
        when(rowEvaluations.create(
                eq(RUN_ID),
                eq(ROW_ID),
                eq("\"push-row-4\""),
                isNull(),
                any()
        )).thenReturn(precondition("Idempotency-Key is required"));

        client.post()
                .uri(createPath())
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", "command-key")
                .bodyValue(sameRequestJson())
                .exchange()
                .expectStatus().isEqualTo(
                        HttpStatus.PRECONDITION_REQUIRED
                );

        client.post()
                .uri(createPath())
                .contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.IF_MATCH, "\"push-row-4\"")
                .bodyValue(sameRequestJson())
                .exchange()
                .expectStatus().isEqualTo(
                        HttpStatus.PRECONDITION_REQUIRED
                );
    }

    @Test
    void createReturnsAcceptedResourceHeadersBodyAndCanonicalStatusPath() {
        Resource resource = resource(RowEvaluationStatus.QUEUED, 0);
        when(rowEvaluations.create(
                eq(RUN_ID),
                eq(ROW_ID),
                eq("\"push-row-4\""),
                eq("command-key"),
                any()
        )).thenReturn(Mono.just(resource));

        client.post()
                .uri(createPath())
                .contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.IF_MATCH, "\"push-row-4\"")
                .header("Idempotency-Key", "command-key")
                .bodyValue(sameRequestJson())
                .exchange()
                .expectStatus().isAccepted()
                .expectHeader().valueEquals(
                        HttpHeaders.LOCATION,
                        statusPath()
                )
                .expectHeader().valueEquals(
                        HttpHeaders.ETAG,
                        "\"push-row-5\""
                )
                .expectHeader().valueMatches(
                        HttpHeaders.CACHE_CONTROL,
                        ".*no-store.*"
                )
                .expectBody()
                .jsonPath("$.rowEvaluationId")
                .isEqualTo(EVALUATION_ID.toString())
                .jsonPath("$.sourceRunId")
                .isEqualTo(RUN_ID.toString())
                .jsonPath("$.sourceRowId")
                .isEqualTo(ROW_ID.toString())
                .jsonPath("$.parentRowEvaluationId")
                .isEqualTo(PARENT_ID.toString())
                .jsonPath("$.revisionNumber").isEqualTo(2)
                .jsonPath("$.status").isEqualTo("QUEUED")
                .jsonPath("$.contributesToBatchVerdict")
                .isEqualTo(false)
                .jsonPath("$.semanticCachePolicy")
                .isEqualTo("ALLOW_REUSE")
                .jsonPath("$.cacheStatus").isEqualTo("MISS")
                .jsonPath("$.statusUrl").isEqualTo(statusPath())
                .jsonPath("$.etag").isEqualTo("\"push-row-5\"");

        ArgumentCaptor<Request> request =
                ArgumentCaptor.forClass(Request.class);
        verify(rowEvaluations).create(
                eq(RUN_ID),
                eq(ROW_ID),
                eq("\"push-row-4\""),
                eq("command-key"),
                request.capture()
        );
        assertThat(request.getValue().mode())
                .isEqualTo(EvaluationMode.SAME_CONTENT);
        assertThat(request.getValue().semanticCachePolicy())
                .isEqualTo(SemanticCachePolicy.ALLOW_REUSE);
        assertThat(request.getValue().title()).isNull();
        assertThat(request.getValue().description()).isNull();
        assertThat(request.getValue().reason())
                .isEqualTo("Repeat after rule review");
    }

    @Test
    void retryRequiresIdempotencyKeyAndReturnsSameCanonicalResourcePath() {
        when(rowEvaluations.retry(
                RUN_ID,
                ROW_ID,
                EVALUATION_ID,
                null
        )).thenReturn(precondition("Idempotency-Key is required"));

        client.post()
                .uri(retryPath())
                .exchange()
                .expectStatus().isEqualTo(
                        HttpStatus.PRECONDITION_REQUIRED
                );

        Resource resource = resource(RowEvaluationStatus.VALIDATING, 2);
        when(rowEvaluations.retry(
                RUN_ID,
                ROW_ID,
                EVALUATION_ID,
                "retry-key"
        )).thenReturn(Mono.just(resource));

        client.post()
                .uri(retryPath())
                .header("Idempotency-Key", "retry-key")
                .exchange()
                .expectStatus().isAccepted()
                .expectHeader().valueEquals(
                        HttpHeaders.LOCATION,
                        statusPath()
                )
                .expectHeader().valueEquals(
                        HttpHeaders.ETAG,
                        "\"push-row-5\""
                )
                .expectHeader().valueMatches(
                        HttpHeaders.CACHE_CONTROL,
                        ".*no-store.*"
                )
                .expectBody()
                .jsonPath("$.rowEvaluationId")
                .isEqualTo(EVALUATION_ID.toString())
                .jsonPath("$.status").isEqualTo("VALIDATING")
                .jsonPath("$.statusUrl").isEqualTo(statusPath());
    }

    @Test
    void cancelRequiresIdempotencyKeyAndReturnsCancelledResource() {
        when(rowEvaluations.cancel(
                RUN_ID,
                ROW_ID,
                EVALUATION_ID,
                null
        )).thenReturn(precondition("Idempotency-Key is required"));

        client.post()
                .uri(cancelPath())
                .exchange()
                .expectStatus().isEqualTo(
                        HttpStatus.PRECONDITION_REQUIRED
                );

        Resource resource = resource(RowEvaluationStatus.CANCELLED, 1);
        when(rowEvaluations.cancel(
                RUN_ID,
                ROW_ID,
                EVALUATION_ID,
                "cancel-key"
        )).thenReturn(Mono.just(resource));

        client.post()
                .uri(cancelPath())
                .header("Idempotency-Key", "cancel-key")
                .exchange()
                .expectStatus().isAccepted()
                .expectHeader().valueEquals(
                        HttpHeaders.LOCATION,
                        statusPath()
                )
                .expectHeader().valueEquals(
                        HttpHeaders.ETAG,
                        "\"push-row-5\""
                )
                .expectBody()
                .jsonPath("$.rowEvaluationId")
                .isEqualTo(EVALUATION_ID.toString())
                .jsonPath("$.status").isEqualTo("CANCELLED")
                .jsonPath("$.statusUrl").isEqualTo(statusPath());
    }

    private static <T> Mono<T> precondition(String reason) {
        return Mono.error(new ResponseStatusException(
                HttpStatus.PRECONDITION_REQUIRED,
                reason
        ));
    }

    private static Resource resource(
            RowEvaluationStatus status,
            int attempts
    ) {
        return new Resource(
                EVALUATION_ID,
                RUN_ID,
                ROW_ID,
                ROW_ID,
                PARENT_ID,
                2,
                status,
                false,
                SemanticCachePolicy.ALLOW_REUSE,
                CacheStatus.MISS,
                5,
                1,
                attempts
        );
    }

    private static String createPath() {
        return "/api/v1/push-evaluations/" + RUN_ID
                + "/rows/" + ROW_ID + "/evaluations";
    }

    private static String retryPath() {
        return statusPath() + "/retry";
    }

    private static String cancelPath() {
        return statusPath() + "/cancel";
    }

    private static String statusPath() {
        return createPath() + "/" + EVALUATION_ID;
    }

    private static String sameRequestJson() {
        return """
                {
                  "mode": "SAME_CONTENT",
                  "semanticCachePolicy": "ALLOW_REUSE",
                  "reason": "Repeat after rule review"
                }
                """;
    }
}
