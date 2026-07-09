package com.svedentsov.qa.schedule.controller;

import com.svedentsov.qa.schedule.dto.ExecutionAttemptTimelineItem;
import com.svedentsov.qa.schedule.dto.JobActionAvailability;
import com.svedentsov.qa.schedule.dto.JobExecutionArtifactResponse;
import com.svedentsov.qa.schedule.dto.JobExecutionDetailResponse;
import com.svedentsov.qa.schedule.dto.JobExecutionHistoryResponse;
import com.svedentsov.qa.schedule.dto.JobExecutionHistoryRow;
import com.svedentsov.qa.schedule.dto.JobScheduleOverview;
import com.svedentsov.qa.schedule.dto.LastExecutionView;
import com.svedentsov.qa.schedule.dto.NextExecutionView;
import com.svedentsov.qa.schedule.dto.PageMeta;
import com.svedentsov.qa.schedule.dto.RetryPolicyView;
import com.svedentsov.qa.schedule.dto.ScheduleParameterCopyResponse;
import com.svedentsov.qa.schedule.dto.ScheduledJobSummaryResponse;
import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.RetryState;
import com.svedentsov.qa.schedule.model.RetryStrategy;
import com.svedentsov.qa.schedule.service.ScheduleSummaryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScheduleSummaryControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private ScheduleSummaryService summaryService;

    @BeforeEach
    void setUp() {
        webTestClient = WebTestClient.bindToController(new ScheduleSummaryController(summaryService)).build();
    }

    @Test
    void shouldReturnSummary() {
        when(summaryService.getSummary(10L)).thenReturn(Mono.just(summary()));

        webTestClient.get()
                .uri("/api/v1/schedule/10/summary")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.job.name").isEqualTo("DailySalesReportJob")
                .jsonPath("$.lastExecution.status").isEqualTo("WARNING")
                .jsonPath("$.retryPolicy.delaySequenceMs[2]").isEqualTo(120000)
                .jsonPath("$.actions.canCopyParameters").isEqualTo(true);
    }

    @Test
    void shouldReturnFilteredHistory() {
        Instant from = Instant.parse("2026-05-12T00:00:00Z");
        Instant to = Instant.parse("2026-05-19T00:00:00Z");
        when(summaryService.getHistory(eq(10L), eq(from), eq(to), eq("WARNING"), eq(0), eq(10), eq("startedAt,desc")))
                .thenReturn(Mono.just(history(from, to)));

        webTestClient.get()
                .uri("/api/v1/schedule/10/executions/history?from=2026-05-12T00:00:00Z&to=2026-05-19T00:00:00Z&status=WARNING&page=0&size=10&sort=startedAt,desc")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.scheduledJobId").isEqualTo(10)
                .jsonPath("$.status").isEqualTo("WARNING")
                .jsonPath("$.items[0].executionId").isEqualTo(501)
                .jsonPath("$.page.total").isEqualTo(1);
    }

    @Test
    void shouldReturnExecutionDetail() {
        when(summaryService.getExecutionDetail(501L)).thenReturn(Mono.just(detail()));

        webTestClient.get()
                .uri("/api/v1/schedule/executions/501")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.executionId").isEqualTo(501)
                .jsonPath("$.attempts[0].status").isEqualTo("WARNING")
                .jsonPath("$.artifacts[0].fileName").isEqualTo("sales_report_2026-05-19.xlsx");
    }

    @Test
    void shouldCopyParameters() {
        when(summaryService.copyParameters(10L)).thenReturn(Mono.just(new ScheduleParameterCopyResponse(
                10L,
                "{\"department\":\"sales\"}",
                Instant.parse("2026-05-19T03:00:12Z")
        )));

        webTestClient.post()
                .uri("/api/v1/schedule/10/parameters/copy")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.scheduledJobId").isEqualTo(10)
                .jsonPath("$.parameters").isEqualTo("{\"department\":\"sales\"}");
    }

    @Test
    void shouldReturnNotFoundForMissingSummaryResource() {
        when(summaryService.getSummary(404L))
                .thenReturn(Mono.error(new ScheduleSummaryService.SummaryNotFoundException("Запланированная задача не найдена: 404")));

        webTestClient.get()
                .uri("/api/v1/schedule/404/summary")
                .exchange()
                .expectStatus().isNotFound()
                .expectBody()
                .jsonPath("$.code").isEqualTo("schedule_summary_not_found")
                .jsonPath("$.message").isEqualTo("Запланированная задача не найдена: 404");
    }

    @Test
    void shouldReturnBadRequestForInvalidSummaryRequest() {
        when(summaryService.getHistory(eq(10L), eq(null), eq(null), eq("BROKEN"), eq(0), eq(20), eq("startedAt,desc")))
                .thenReturn(Mono.error(new ScheduleSummaryService.SummaryRequestException("Неподдерживаемый статус запуска: BROKEN")));

        webTestClient.get()
                .uri("/api/v1/schedule/10/executions/history?status=BROKEN")
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.code").isEqualTo("invalid_schedule_summary_request")
                .jsonPath("$.message").isEqualTo("Неподдерживаемый статус запуска: BROKEN");
    }

    private ScheduledJobSummaryResponse summary() {
        return new ScheduledJobSummaryResponse(
                overview(),
                new RetryPolicyView(3L, 4L, RetryStrategy.CUSTOM, 10_000L, 2.0D, 120_000L,
                        List.of(10_000L, 30_000L, 120_000L), "3 повторных попыток, стратегия: заданная вручную, задержки: 10 с, 30 с, 120 с"),
                new LastExecutionView(501L, JobStatus.WARNING, Instant.parse("2026-05-19T03:00:02Z"),
                        Instant.parse("2026-05-19T03:00:12Z"), 10_000L, 1L, RetryState.NONE,
                        "SCHEDULED", null, null, "предупреждения: Некоторые данные отсутствуют",
                        "prod", "1.14.3", "a1b2c3d", 1L),
                new NextExecutionView(Instant.parse("2026-05-20T03:00:00Z"), "2026-05-20T06:00:00",
                        "Europe/Moscow", 86_400_000L),
                new JobActionAvailability(true, false, true, true),
                Instant.parse("2026-05-19T04:00:00Z")
        );
    }

    private JobExecutionHistoryResponse history(Instant from, Instant to) {
        return new JobExecutionHistoryResponse(
                10L,
                from,
                to,
                "WARNING",
                List.of(new JobExecutionHistoryRow(
                        501L,
                        10L,
                        JobStatus.WARNING,
                        Instant.parse("2026-05-19T03:00:02Z"),
                        Instant.parse("2026-05-19T03:00:12Z"),
                        10_000L,
                        1L,
                        RetryState.NONE,
                        "SCHEDULED",
                        "предупреждения: Некоторые данные отсутствуют",
                        null,
                        null,
                        false,
                        1L
                )),
                new PageMeta(1L, 0, 10, 0)
        );
    }

    private JobExecutionDetailResponse detail() {
        return new JobExecutionDetailResponse(
                501L,
                10L,
                "DailySalesReportJob",
                "com.company.agents.jobs.sales.DailySalesReportJob",
                JobStatus.WARNING,
                Instant.parse("2026-05-19T03:00:00Z"),
                Instant.parse("2026-05-19T03:00:02Z"),
                Instant.parse("2026-05-19T03:00:12Z"),
                10_000L,
                2_000L,
                1L,
                RetryState.NONE,
                false,
                "SCHEDULED",
                null,
                null,
                "предупреждения: Некоторые данные отсутствуют",
                null,
                null,
                null,
                "sales-team",
                null,
                null,
                null,
                null,
                "prod",
                "1.14.3",
                "a1b2c3d",
                List.of(new ExecutionAttemptTimelineItem(1L, true, JobStatus.WARNING,
                        Instant.parse("2026-05-19T03:00:02Z"), Instant.parse("2026-05-19T03:00:12Z"),
                        10_000L, null, null, false)),
                List.of(new JobExecutionArtifactResponse(900L, 501L, "sales_report_2026-05-19.xlsx",
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                        1_240_000L, "s3://reports/sales_report_2026-05-19.xlsx", "sha256:abc",
                        Instant.parse("2026-05-19T03:00:12Z")))
        );
    }

    private JobScheduleOverview overview() {
        return new JobScheduleOverview(
                10L,
                "DailySalesReportJob",
                "Daily sales report",
                JobTriggerType.CRON,
                "0 6 * * *",
                "Каждый день в 06:00 Europe/Moscow",
                null,
                null,
                "Europe/Moscow",
                "com.company.agents.jobs.sales.DailySalesReportJob",
                "{\"department\":\"sales\"}",
                null,
                null,
                null,
                null,
                null,
                JobStatus.WARNING,
                true,
                Instant.parse("2026-05-01T00:00:00Z"),
                Instant.parse("2026-05-02T00:00:00Z"),
                Instant.parse("2026-05-19T03:00:12Z"),
                Instant.parse("2026-05-20T03:00:00Z"),
                600_000L,
                null,
                null
        );
    }
}
