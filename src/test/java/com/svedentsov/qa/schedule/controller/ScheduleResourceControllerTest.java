package com.svedentsov.qa.schedule.controller;

import com.svedentsov.qa.schedule.dto.ScheduleResourcePoolResponse;
import com.svedentsov.qa.schedule.dto.ScheduleResourceRequirementRequest;
import com.svedentsov.qa.schedule.dto.ScheduleResourceRequirementResponse;
import com.svedentsov.qa.schedule.service.ScheduleResourceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.util.List;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScheduleResourceControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private ScheduleResourceService resourceService;

    @BeforeEach
    void setUp() {
        webTestClient = WebTestClient.bindToController(new ScheduleResourceController(resourceService)).build();
    }

    @Test
    void shouldReturnResourcePools() {
        when(resourceService.listPools()).thenReturn(Mono.just(List.of(
                new ScheduleResourcePoolResponse(1L, "GPU_POOL", "Пул GPU", "GPU", 1, 75.0, 100.0, true, null, null)
        )));

        webTestClient.get()
                .uri("/api/v1/schedule/resources")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].code").isEqualTo("GPU_POOL")
                .jsonPath("$[0].capacityUnits").isEqualTo(1);
    }

    @Test
    void shouldReplaceJobResources() {
        List<ScheduleResourceRequirementRequest> request = List.of(
                new ScheduleResourceRequirementRequest("GPU_POOL", 1, "EXCLUSIVE", "critical")
        );
        when(resourceService.replaceRequirements(eq(10L), eq(request))).thenReturn(Mono.just(List.of(
                new ScheduleResourceRequirementResponse(7L, 10L, "GPU_POOL", "Пул GPU", "GPU", 1, "EXCLUSIVE", "critical")
        )));

        webTestClient.put()
                .uri("/api/v1/schedule/10/resources")
                .bodyValue(request)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].scheduledJobId").isEqualTo(10)
                .jsonPath("$[0].resourceCode").isEqualTo("GPU_POOL")
                .jsonPath("$[0].usageMode").isEqualTo("EXCLUSIVE");
    }
}
