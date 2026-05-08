package com.svedentsov.qa.schedule.controller;

import com.svedentsov.qa.schedule.dto.ScheduleFailureActionResponse;
import com.svedentsov.qa.schedule.dto.ScheduleFailureDashboardResponse;
import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.RetryState;
import com.svedentsov.qa.schedule.service.ScheduleFailureDashboardService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScheduleFailureDashboardControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private ScheduleFailureDashboardService failureDashboardService;

    @BeforeEach
    void setUp() {
        webTestClient = WebTestClient
                .bindToController(new ScheduleFailureDashboardController(failureDashboardService))
                .build();
    }

    @Test
    void shouldReturnFailureDashboard() {
        ScheduleFailureDashboardResponse response = new ScheduleFailureDashboardResponse(
                Instant.parse("2026-05-06T00:00:00Z"),
                Instant.parse("2026-05-07T00:00:00Z"),
                Instant.parse("2026-05-07T00:00:00Z"),
                List.of(new ScheduleFailureDashboardResponse.FailureKpi(
                        "failuresToday", "Сбои", 1.0, "шт.", 1.0, "degraded", "critical", "ok", "Сбойные запуски"
                )),
                List.of(row()),
                null,
                new ScheduleFailureDashboardResponse.PageMeta(1, 25, 0)
        );

        when(failureDashboardService.getDashboard(eq("24h"), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), eq(25), eq(0)))
                .thenReturn(Mono.just(response));

        webTestClient.get()
                .uri("/api/v1/schedule/failures?window=24h")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.kpis[0].id").isEqualTo("failuresToday")
                .jsonPath("$.rows[0].jobName").isEqualTo("sync-accounts-job")
                .jsonPath("$.page.totalRows").isEqualTo(1);
    }

    @Test
    void shouldRetryFailure() {
        when(failureDashboardService.retryNow(20L))
                .thenReturn(Mono.just(new ScheduleFailureActionResponse(
                        "retry_now", "accepted", "Повтор запущен", 20L, 10L, Instant.parse("2026-05-07T00:00:00Z")
                )));

        webTestClient.post()
                .uri("/api/v1/schedule/failures/20/retry-now")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.action").isEqualTo("retry_now")
                .jsonPath("$.status").isEqualTo("accepted");
    }

    @Test
    void shouldReturnBadRequestForInvalidAction() {
        when(failureDashboardService.updateTimeout(10L, -1L))
                .thenReturn(Mono.error(new IllegalArgumentException("timeoutMs должен быть положительным")));

        webTestClient.patch()
                .uri("/api/v1/schedule/jobs/10/timeout")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"timeoutMs\":-1}")
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.code").isEqualTo("invalid_schedule_failure_request");
    }

    private ScheduleFailureDashboardResponse.FailedScheduledJobRow row() {
        return new ScheduleFailureDashboardResponse.FailedScheduledJobRow(
                20L,
                10L,
                "sync-accounts-job",
                "billing.SyncAccountsHandler",
                JobStatus.FAILED,
                "TIMEOUT",
                "connect ETIMEDOUT",
                6L,
                5L,
                true,
                RetryState.EXHAUSTED,
                30_000L,
                null,
                null,
                "billing-team",
                "cluster-abcdef12",
                "critical",
                List.of()
        );
    }
}
