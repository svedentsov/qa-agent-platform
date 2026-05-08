package com.svedentsov.qa.schedule.controller;

import com.svedentsov.qa.schedule.dto.ScheduleMappingDetail;
import com.svedentsov.qa.schedule.dto.ScheduleMappingRow;
import com.svedentsov.qa.schedule.dto.ScheduleMappingValidationResponse;
import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.ScheduleMappingLevel;
import com.svedentsov.qa.schedule.model.ScheduleTargetType;
import com.svedentsov.qa.schedule.model.ScheduleValidationStatus;
import com.svedentsov.qa.schedule.service.ScheduleMappingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScheduleMappingControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private ScheduleMappingService mappingService;

    @BeforeEach
    void setUp() {
        webTestClient = WebTestClient.bindToController(new ScheduleMappingController(mappingService)).build();
    }

    @Test
    void shouldReturnMappings() {
        when(mappingService.listMappings(any())).thenReturn(Flux.just(row()));

        webTestClient.get()
                .uri("/api/v1/schedule/mappings?targetType=AGENT&status=PENDING&validationStatus=SUCCESS")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].jobId").isEqualTo(10)
                .jsonPath("$[0].targetType").isEqualTo("AGENT")
                .jsonPath("$[0].lastValidationStatus").isEqualTo("SUCCESS");

        ArgumentCaptor<com.svedentsov.qa.schedule.dto.ScheduleMappingFilter> filterCaptor =
                ArgumentCaptor.forClass(com.svedentsov.qa.schedule.dto.ScheduleMappingFilter.class);
        verify(mappingService).listMappings(filterCaptor.capture());
        org.junit.jupiter.api.Assertions.assertEquals(JobStatus.PENDING, filterCaptor.getValue().status());
    }

    @Test
    void shouldReturnMappingDetail() {
        when(mappingService.getMapping(10L)).thenReturn(Mono.just(new ScheduleMappingDetail(
                row(),
                null,
                null,
                null,
                List.of("projectId"),
                List.of(),
                List.of(),
                List.of()
        )));

        webTestClient.get()
                .uri("/api/v1/schedule/mappings/10")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.mapping.jobId").isEqualTo(10)
                .jsonPath("$.requiredInputs[0]").isEqualTo("projectId");
    }

    @Test
    void shouldValidateMapping() {
        when(mappingService.validateMapping(10L)).thenReturn(Mono.just(new ScheduleMappingValidationResponse(
                10L,
                ScheduleValidationStatus.SUCCESS,
                "ok",
                Instant.parse("2026-05-08T10:00:00Z"),
                List.of()
        )));

        webTestClient.post()
                .uri("/api/v1/schedule/mappings/10/validate")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("SUCCESS")
                .jsonPath("$.message").isEqualTo("ok");
    }

    private ScheduleMappingRow row() {
        return new ScheduleMappingRow(
                10L,
                "metrics",
                "Collect metrics",
                "example.Handler",
                ScheduleTargetType.AGENT,
                "test-agent",
                "Test agent",
                ScheduleMappingLevel.INFO,
                "metrics_v1",
                1,
                Instant.parse("2026-05-08T10:00:00Z"),
                ScheduleValidationStatus.SUCCESS,
                "ok",
                "platform",
                true,
                JobStatus.PENDING
        );
    }
}
