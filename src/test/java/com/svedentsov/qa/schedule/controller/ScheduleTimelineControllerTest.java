package com.svedentsov.qa.schedule.controller;

import com.svedentsov.qa.schedule.dto.ScheduleTimelineFilterOptions;
import com.svedentsov.qa.schedule.dto.ScheduleTimelineResponse;
import com.svedentsov.qa.schedule.dto.ScheduleTimelineSummary;
import com.svedentsov.qa.schedule.service.ScheduleTimelineService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScheduleTimelineControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private ScheduleTimelineService timelineService;

    @BeforeEach
    void setUp() {
        webTestClient = WebTestClient.bindToController(new ScheduleTimelineController(timelineService)).build();
    }

    @Test
    void shouldReturnTimeline() {
        ScheduleTimelineResponse response = new ScheduleTimelineResponse(
                Instant.parse("2026-05-13T00:00:00Z"),
                Instant.parse("2026-05-14T00:00:00Z"),
                Instant.parse("2026-05-13T10:00:00Z"),
                Instant.parse("2026-05-13T10:00:00Z"),
                "Europe/Moscow",
                60,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                new ScheduleTimelineFilterOptions(List.of(), List.of(), List.of(), List.of(), List.of()),
                new ScheduleTimelineSummary(2, 2, 3, 1, 0, 0)
        );

        when(timelineService.getTimeline(
                eq(Instant.parse("2026-05-13T00:00:00Z")),
                eq(Instant.parse("2026-05-14T00:00:00Z")),
                eq("Europe/Moscow"),
                eq(60),
                any(),
                isNull(),
                any(),
                eq(true),
                isNull(),
                any(),
                isNull()
        )).thenReturn(Mono.just(response));

        webTestClient.get()
                .uri("/api/v1/schedule/timeline?from=2026-05-13T00:00:00Z&to=2026-05-14T00:00:00Z&timeZone=Europe/Moscow&bucketMinutes=60&enabled=true")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.timeZone").isEqualTo("Europe/Moscow")
                .jsonPath("$.bucketMinutes").isEqualTo(60)
                .jsonPath("$.summary.totalJobs").isEqualTo(2)
                .jsonPath("$.summary.conflictCount").isEqualTo(1);
    }

    @Test
    void shouldReturnBadRequestForInvalidRange() {
        when(timelineService.getTimeline(any(), any(), isNull(), isNull(), any(), isNull(), any(), isNull(), isNull(), any(), isNull()))
                .thenReturn(Mono.error(new IllegalArgumentException("from must be before to")));

        webTestClient.get()
                .uri("/api/v1/schedule/timeline?from=2026-05-14T00:00:00Z&to=2026-05-13T00:00:00Z")
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.code").isEqualTo("invalid_schedule_timeline_request")
                .jsonPath("$.message").isEqualTo("from must be before to");
    }
}
