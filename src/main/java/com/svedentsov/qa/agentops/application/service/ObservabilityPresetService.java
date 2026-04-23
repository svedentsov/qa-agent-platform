package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.request.ObservabilityDashboardPresetRequest;
import com.svedentsov.qa.agentops.api.dto.response.ObservabilityDashboardPresetResponse;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsDashboardPreset;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsDashboardPresetRepository;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ObservabilityPresetService {

    private final AgentOpsDashboardPresetRepository presetRepository;
    private final ObjectMapper objectMapper;

    public Flux<ObservabilityDashboardPresetResponse> getUserPresets(String userId) {
        return presetRepository.findByUserIdOrderByUpdatedAtDesc(userId)
                .map(this::toResponse);
    }

    public Mono<ObservabilityDashboardPresetResponse> createPreset(String userId, ObservabilityDashboardPresetRequest request) {
        return maybeClearDefault(userId, request.isDefault())
                .then(Mono.fromCallable(() -> AgentOpsDashboardPreset.builder()
                        .userId(userId)
                        .name(request.name())
                        .filterConfig(toJson(request.filterConfig()))
                        .layoutConfig(toJson(request.layoutConfig()))
                        .isDefault(Boolean.TRUE.equals(request.isDefault()))
                        .build()))
                .flatMap(presetRepository::save)
                .map(this::toResponse);
    }

    public Mono<ObservabilityDashboardPresetResponse> updatePreset(
            UUID presetId,
            String userId,
            ObservabilityDashboardPresetRequest request
    ) {
        return presetRepository.findByIdAndUserId(presetId, userId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Preset not found")))
                .flatMap(existing -> maybeClearDefault(userId, request.isDefault())
                        .then(Mono.fromCallable(() -> {
                            existing.setName(request.name());
                            existing.setFilterConfig(toJson(request.filterConfig()));
                            existing.setLayoutConfig(toJson(request.layoutConfig()));
                            existing.setDefault(Boolean.TRUE.equals(request.isDefault()));
                            return existing;
                        })))
                .flatMap(presetRepository::save)
                .map(this::toResponse);
    }

    public Mono<Void> deletePreset(UUID presetId, String userId) {
        return presetRepository.deleteByIdAndUserId(presetId, userId).then();
    }

    private Mono<Void> maybeClearDefault(String userId, Boolean shouldSetDefault) {
        if (!Boolean.TRUE.equals(shouldSetDefault)) {
            return Mono.empty();
        }
        return presetRepository.clearDefaultForUser(userId).then();
    }

    private Json toJson(Map<String, Object> value) {
        try {
            return Json.of(objectMapper.writeValueAsString(value == null ? Map.of() : value));
        } catch (Exception e) {
            throw new IllegalArgumentException("Failed to serialize preset payload", e);
        }
    }

    private Map<String, Object> parseJson(Json json) {
        if (json == null) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json.asString(), new TypeReference<>() {
            });
        } catch (Exception e) {
            log.warn("Failed to parse preset json payload", e);
            return Map.of();
        }
    }

    private ObservabilityDashboardPresetResponse toResponse(AgentOpsDashboardPreset preset) {
        return ObservabilityDashboardPresetResponse.builder()
                .id(preset.getId())
                .name(preset.getName())
                .filterConfig(parseJson(preset.getFilterConfig()))
                .layoutConfig(parseJson(preset.getLayoutConfig()))
                .isDefault(preset.isDefault())
                .createdAt(preset.getCreatedAt())
                .updatedAt(preset.getUpdatedAt())
                .build();
    }
}
