package com.svedentsov.qa.schedule.controller;

import com.svedentsov.qa.schedule.dto.ScheduleReliabilityLoadDashboardResponse;
import com.svedentsov.qa.schedule.service.ScheduleReliabilityLoadService;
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
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScheduleReliabilityLoadControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private ScheduleReliabilityLoadService reliabilityLoadService;

    @BeforeEach
    void setUp() {
        webTestClient = WebTestClient
                .bindToController(new ScheduleReliabilityLoadController(reliabilityLoadService))
                .build();
    }

    @Test
    void shouldReturnReliabilityLoadDashboard() {
        ScheduleReliabilityLoadDashboardResponse response = new ScheduleReliabilityLoadDashboardResponse(
                Instant.parse("2026-05-06T00:00:00Z"),
                Instant.parse("2026-05-07T00:00:00Z"),
                Instant.parse("2026-05-07T00:00:00Z"),
                List.of(new ScheduleReliabilityLoadDashboardResponse.DashboardKpi(
                        "successRate", "Успешность", 98.0, "%", 1.0, "improved", "success", "ok",
                        "Доля успешных запусков", 98.0, 95.0
                )),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of()
        );

        when(reliabilityLoadService.getDashboard(eq("24h"), isNull(), isNull(), eq(5)))
                .thenReturn(Mono.just(response));

        webTestClient.get()
                .uri("/api/v1/schedule/reliability-load?window=24h&limit=5")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.windowStart").isEqualTo("2026-05-06T00:00:00Z")
                .jsonPath("$.kpis[0].id").isEqualTo("successRate")
                .jsonPath("$.kpis[0].value").isEqualTo(98.0);
    }

    @Test
    void shouldReturnBadRequestForInvalidWindow() {
        when(reliabilityLoadService.getDashboard(eq("bad"), isNull(), isNull(), eq(5)))
                .thenReturn(Mono.error(new IllegalArgumentException("window должен использовать суффикс h или d")));

        webTestClient.get()
                .uri("/api/v1/schedule/reliability-load?window=bad&limit=5")
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.code").isEqualTo("invalid_schedule_dashboard_request")
                .jsonPath("$.message").isEqualTo("window должен использовать суффикс h или d");
    }
}
