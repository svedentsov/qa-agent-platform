package com.svedentsov.qa.agentops.api.controller;

import com.svedentsov.qa.agentops.api.dto.request.ObservabilityDashboardPresetRequest;
import com.svedentsov.qa.agentops.api.dto.response.ObservabilityDashboardPresetResponse;
import com.svedentsov.qa.agentops.application.service.ObservabilityPresetService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ObservabilityPresetControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private ObservabilityPresetService presetService;

    @BeforeEach
    void setUp() {
        ObservabilityPresetController controller = new ObservabilityPresetController(presetService);
        this.webTestClient = WebTestClient.bindToController(controller).build();
    }

    @Test
    void shouldReturnUserPresets() {
        ObservabilityDashboardPresetResponse preset = ObservabilityDashboardPresetResponse.builder()
                .id(UUID.randomUUID())
                .name("Default")
                .filterConfig(Map.of("periodPreset", "last7d"))
                .layoutConfig(Map.of("showSidebar", true))
                .isDefault(true)
                .build();

        when(presetService.getUserPresets("system")).thenReturn(Flux.just(preset));

        webTestClient.get()
                .uri("/api/v1/agentops/observability/presets")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].name").isEqualTo("Default")
                .jsonPath("$[0].isDefault").isEqualTo(true);
    }

    @Test
    void shouldCreatePreset() {
        ObservabilityDashboardPresetResponse saved = ObservabilityDashboardPresetResponse.builder()
                .id(UUID.randomUUID())
                .name("Team preset")
                .isDefault(false)
                .build();
        when(presetService.createPreset(eq("system"), any(ObservabilityDashboardPresetRequest.class))).thenReturn(Mono.just(saved));

        webTestClient.post()
                .uri("/api/v1/agentops/observability/presets")
                .bodyValue(Map.of(
                        "name", "Team preset",
                        "filterConfig", Map.of("periodPreset", "last30d"),
                        "layoutConfig", Map.of("showSidebar", true),
                        "isDefault", false
                ))
                .exchange()
                .expectStatus().isCreated()
                .expectBody()
                .jsonPath("$.name").isEqualTo("Team preset");
    }

    @Test
    void shouldReturnNotFoundOnUpdateOfUnknownPreset() {
        UUID presetId = UUID.randomUUID();
        when(presetService.updatePreset(eq(presetId), eq("system"), any(ObservabilityDashboardPresetRequest.class)))
                .thenReturn(Mono.error(new IllegalArgumentException("Preset not found")));

        webTestClient.put()
                .uri("/api/v1/agentops/observability/presets/" + presetId)
                .bodyValue(Map.of(
                        "name", "Team preset",
                        "filterConfig", Map.of(),
                        "layoutConfig", Map.of(),
                        "isDefault", false
                ))
                .exchange()
                .expectStatus().isNotFound();
    }
}
