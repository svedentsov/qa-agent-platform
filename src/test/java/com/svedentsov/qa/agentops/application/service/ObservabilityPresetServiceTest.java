package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.request.ObservabilityDashboardPresetRequest;
import com.svedentsov.qa.agentops.api.dto.response.ObservabilityDashboardPresetResponse;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsDashboardPreset;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsDashboardPresetRepository;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ObservabilityPresetServiceTest {

    @Mock
    private AgentOpsDashboardPresetRepository repository;

    private ObservabilityPresetService service;

    @BeforeEach
    void setUp() {
        service = new ObservabilityPresetService(repository, new ObjectMapper().findAndRegisterModules());
    }

    @Test
    void shouldCreateDefaultPresetAndClearPreviousDefault() {
        String userId = "user-a";
        ObservabilityDashboardPresetRequest request = ObservabilityDashboardPresetRequest.builder()
                .name("Main preset")
                .filterConfig(Map.of("periodPreset", "last7d"))
                .layoutConfig(Map.of("showSidebar", true))
                .isDefault(true)
                .build();

        AgentOpsDashboardPreset saved = AgentOpsDashboardPreset.builder()
                .id(UUID.randomUUID())
                .userId(userId)
                .name("Main preset")
                .filterConfig(Json.of("{\"periodPreset\":\"last7d\"}"))
                .layoutConfig(Json.of("{\"showSidebar\":true}"))
                .isDefault(true)
                .build();

        when(repository.clearDefaultForUser(userId)).thenReturn(Mono.just(1));
        when(repository.save(any())).thenReturn(Mono.just(saved));

        ObservabilityDashboardPresetResponse response = service.createPreset(userId, request).block();

        assertEquals("Main preset", response.name());
        assertEquals(true, response.isDefault());
        verify(repository).clearDefaultForUser(userId);
        verify(repository).save(any());
    }

    @Test
    void shouldNotClearDefaultWhenPresetIsNotDefault() {
        String userId = "user-b";
        ObservabilityDashboardPresetRequest request = ObservabilityDashboardPresetRequest.builder()
                .name("Alt preset")
                .filterConfig(Map.of())
                .layoutConfig(Map.of())
                .isDefault(false)
                .build();

        AgentOpsDashboardPreset saved = AgentOpsDashboardPreset.builder()
                .id(UUID.randomUUID())
                .userId(userId)
                .name("Alt preset")
                .filterConfig(Json.of("{}"))
                .layoutConfig(Json.of("{}"))
                .isDefault(false)
                .build();

        when(repository.save(any())).thenReturn(Mono.just(saved));

        service.createPreset(userId, request).block();

        verify(repository, never()).clearDefaultForUser(any());
        verify(repository).save(any());
    }

    @Test
    void shouldThrowWhenUpdatingMissingPreset() {
        UUID presetId = UUID.randomUUID();
        when(repository.findByIdAndUserId(eq(presetId), eq("system"))).thenReturn(Mono.empty());

        ObservabilityDashboardPresetRequest request = ObservabilityDashboardPresetRequest.builder()
                .name("Missing")
                .filterConfig(Map.of())
                .layoutConfig(Map.of())
                .isDefault(false)
                .build();

        assertThrows(RuntimeException.class, () -> service.updatePreset(presetId, "system", request).block());
    }

    @Test
    void shouldReturnUserPresets() {
        AgentOpsDashboardPreset one = AgentOpsDashboardPreset.builder()
                .id(UUID.randomUUID())
                .name("Preset 1")
                .filterConfig(Json.of("{}"))
                .layoutConfig(Json.of("{}"))
                .build();
        AgentOpsDashboardPreset two = AgentOpsDashboardPreset.builder()
                .id(UUID.randomUUID())
                .name("Preset 2")
                .filterConfig(Json.of("{}"))
                .layoutConfig(Json.of("{}"))
                .build();

        when(repository.findByUserIdOrderByUpdatedAtDesc("system")).thenReturn(Flux.fromIterable(List.of(one, two)));

        List<ObservabilityDashboardPresetResponse> result = service.getUserPresets("system").collectList().block();

        assertEquals(2, result.size());
        assertEquals("Preset 1", result.getFirst().name());
    }
}
