package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RunHistoryItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RunHistoryPage;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.MetricGrain;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.MetricResult;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.MetricValueType;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.TrendPoint;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.TrendResponse;
import com.svedentsov.qa.pushquality.domain.PushQualityCalendarContracts.CalendarMetric;
import com.svedentsov.qa.pushquality.domain.PushQualityCalendarContracts.CalendarRequest;
import com.svedentsov.qa.pushquality.domain.PushQualityCalendarContracts.RunScope;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus.COMPLETED;
import static com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType.INITIAL;
import static com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.Verdict.PASS;
import static com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.Verdict.REVIEW;
import static com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState.AVAILABLE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushQualityCalendarServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "92000000-0000-0000-0000-000000000001"
    );
    private static final UUID FIRST_RUN = UUID.fromString(
        "93000000-0000-0000-0000-000000000001"
    );
    private static final UUID SECOND_RUN = UUID.fromString(
        "93000000-0000-0000-0000-000000000002"
    );
    private static final Instant NOW = Instant.parse(
        "2026-08-29T12:00:00Z"
    );

    private PushProjectScopeAuthorizer authorizer;
    private PushEvaluationQueryPort evaluations;
    private PushMetricQueryService metrics;
    private PushQualityCalendarService service;

    @BeforeEach
    void setUp() {
        authorizer = mock(PushProjectScopeAuthorizer.class);
        evaluations = mock(PushEvaluationQueryPort.class);
        metrics = mock(PushMetricQueryService.class);
        service = new PushQualityCalendarService(
            authorizer,
            evaluations,
            metrics,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
        when(authorizer.requireProjectAccess(PROJECT_ID))
            .thenReturn(Mono.just(mock(RequestIdentity.class)));
    }

    @Test
    void buildsDailyRhythmAndComparableRegressionFromOneSnapshot() {
        RunHistoryItem latest = history(
            SECOND_RUN,
            "latest.csv",
            Instant.parse("2026-08-28T10:00:00Z"),
            95,
            REVIEW
        );
        RunHistoryItem baseline = history(
            FIRST_RUN,
            "baseline.csv",
            Instant.parse("2026-08-27T10:00:00Z"),
            98,
            PASS
        );
        when(evaluations.findHistory(PROJECT_ID, 0, 200, "V1"))
            .thenReturn(Mono.just(new RunHistoryPage(
                PROJECT_ID,
                0,
                200,
                2,
                1,
                List.of(latest, baseline)
            )));
        when(metrics.trends(
            eq(PROJECT_ID),
            eq("batch_quality_score"),
            eq(null),
            any(),
            any(),
            eq(PushAuditTransportVersionService.ApiVersion.V1)
        )).thenReturn(Mono.just(new TrendResponse(
            PROJECT_ID,
            "batch_quality_score",
            Instant.parse("2026-08-23T00:00:00Z"),
            NOW,
            List.of(
                point(FIRST_RUN, baseline.completedAt(), 98),
                point(SECOND_RUN, latest.completedAt(), 95)
            )
        )));

        StepVerifier.create(service.calendar(
                PROJECT_ID,
                new CalendarRequest(
                    7,
                    "Europe/Moscow",
                    RunScope.BATCH,
                    CalendarMetric.OVERALL_SCORE
                )
            ))
            .assertNext(response -> {
                assertThat(response.schemaVersion())
                    .isEqualTo("push-quality-calendar-v1");
                assertThat(response.days()).hasSize(7);
                assertThat(response.counts().runs()).isEqualTo(2);
                assertThat(response.counts().daysWithRuns()).isEqualTo(2);
                assertThat(response.counts().anomalyDays()).isEqualTo(1);
                assertThat(response.anomalies())
                    .extracting(anomaly -> anomaly.code())
                    .contains("REVIEW_REQUIRED");
                var selected = response.days().stream()
                    .filter(day -> day.date().toString()
                        .equals("2026-08-28"))
                    .findFirst()
                    .orElseThrow();
                assertThat(selected.primaryRunId()).isEqualTo(SECOND_RUN);
                assertThat(selected.metric().value())
                    .isEqualByComparingTo("95.00");
                assertThat(selected.runs().getFirst().delta())
                    .isEqualByComparingTo("-3.00");
                assertThat(selected.signals())
                    .extracting(signal -> signal.code())
                    .contains("REVIEW_REQUIRED", "METRIC_REGRESSION");
            })
            .verifyComplete();
    }

    private static RunHistoryItem history(
        UUID runId,
        String filename,
        Instant occurredAt,
        double score,
        com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.Verdict
            verdict
    ) {
        return new RunHistoryItem(
            runId,
            null,
            filename,
            AVAILABLE,
            COMPLETED,
            1,
            10,
            10,
            20,
            20,
            0,
            0,
            0,
            0,
            0,
            null,
            null,
            null,
            null,
            0,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            1_000,
            score,
            verdict,
            INITIAL,
            occurredAt.minusSeconds(60),
            occurredAt.minusSeconds(30),
            occurredAt,
            occurredAt
        );
    }

    private static TrendPoint point(
        UUID runId,
        Instant occurredAt,
        double score
    ) {
        String config = "a".repeat(64);
        String population = "b".repeat(64);
        return new TrendPoint(
            runId,
            occurredAt,
            "calendar-comparability",
            config,
            population,
            "segment-calendar",
            new MetricResult(
                "push-metric-v1",
                "batch_quality_score",
                "push-metric-definition-v1",
                MetricValueType.SCALAR,
                MetricGrain.ROW,
                "SCORE",
                "AVAILABLE",
                10,
                10,
                10,
                null,
                "HALF_UP",
                2,
                Map.of(),
                null,
                config,
                population,
                Map.of("value", BigDecimal.valueOf(score))
            )
        );
    }
}
