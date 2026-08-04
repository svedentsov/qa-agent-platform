package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application
        .PushAuditTransportVersionService;
import com.svedentsov.qa.pushquality.application.PushMetricQueryService;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.CompareResponse;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts
        .DashboardResponse;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.TrendResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application
        .PushAuditTransportVersionService.ApiVersion.V1;

/** Snapshot dashboard, trends and cross-run comparison resources. */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Push Quality Metrics")
public final class PushMetricsController {

    private final PushAuditTransportVersionService versions;
    private final PushMetricQueryService metricQueries;
    private final PushEvaluationFilterParser filterParser;

    public PushMetricsController(
            PushAuditTransportVersionService versions,
            PushMetricQueryService metricQueries,
            PushEvaluationFilterParser filterParser
    ) {
        this.versions = Objects.requireNonNull(versions, "versions");
        this.metricQueries = Objects.requireNonNull(
                metricQueries,
                "metricQueries"
        );
        this.filterParser = Objects.requireNonNull(
                filterParser,
                "filterParser"
        );
    }

    @Operation(operationId = "getPushEvaluationDashboard")
    @GetMapping(
            value = "/push-evaluations/{runId}/dashboard",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<DashboardResponse>> dashboard(
            @PathVariable UUID runId,
            @RequestHeader(
                    value = "X-Push-Snapshot-Token",
                    required = false
            )
            String snapshotAnchorToken,
            @RequestParam MultiValueMap<String, String> parameters
    ) {
        return versions.requireRun(runId, V1)
                .then(metricQueries.dashboard(
                        runId,
                        snapshotAnchorToken,
                        filterParser.parse(parameters, Set.of())
                ))
                .map(response -> ResponseEntity.ok()
                        .eTag(response.etag())
                        .cacheControl(CacheControl.noStore())
                        .body(response));
    }

    @Operation(operationId = "getPushEvaluationTrends")
    @GetMapping(
            value = "/projects/{projectId}/push-evaluations/trends",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<TrendResponse> trends(
            @PathVariable UUID projectId,
            @RequestParam String metricKey,
            @RequestParam(required = false) String profileId,
            @RequestParam Instant from,
            @RequestParam Instant to
    ) {
        return metricQueries.trends(
                projectId,
                metricKey,
                profileId,
                from,
                to,
                V1
        );
    }

    @Operation(operationId = "comparePushEvaluations")
    @GetMapping(
            value = "/projects/{projectId}/push-evaluations/compare",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<CompareResponse> compare(
            @PathVariable UUID projectId,
            @RequestParam UUID baselineRunId,
            @RequestParam UUID candidateRunId
    ) {
        return versions.requireRun(baselineRunId, V1)
                .then(Mono.defer(() -> versions.requireRun(
                        candidateRunId,
                        V1
                )))
                .then(Mono.defer(() -> metricQueries.compare(
                        projectId,
                        baselineRunId,
                        candidateRunId
                )));
    }
}
