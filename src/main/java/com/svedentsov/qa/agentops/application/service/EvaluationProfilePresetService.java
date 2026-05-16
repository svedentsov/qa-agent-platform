package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.EvaluationProfileEditorWorkspaceResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationProfilePreset;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationProfilePresetRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class EvaluationProfilePresetService {

    private final AgentOpsEvaluationProfilePresetRepository presetRepository;
    private final AgentOpsJsonService jsonService;

    public Flux<EvaluationProfileEditorWorkspaceResponse.ProfilePresetDto> getPresets() {
        return presetRepository.findByActiveTrueOrderBySortOrderAsc()
                .map(this::toDto);
    }

    public Mono<AgentOpsEvaluationProfilePreset> resolvePreset(String code) {
        String normalized = normalizePresetCode(code);
        return presetRepository.findByCodeAndActiveTrue(normalized)
                .switchIfEmpty(presetRepository.findByCodeAndActiveTrue("universal"));
    }

    EvaluationProfileEditorWorkspaceResponse.ProfilePresetDto toDto(AgentOpsEvaluationProfilePreset preset) {
        return EvaluationProfileEditorWorkspaceResponse.ProfilePresetDto.builder()
                .id(preset.getId())
                .code(preset.getCode())
                .name(preset.getName())
                .subtitle(preset.getSubtitle())
                .agentClass(preset.getAgentClass())
                .domainCode(preset.getDomainCode())
                .description(preset.getDescription())
                .icon(preset.getIcon())
                .color(preset.getColor())
                .metricProfile(preset.getMetricProfile())
                .recommendedMetricCodes(metricCodes(preset))
                .requiredMetricCodes(requiredMetricCodes(preset))
                .scenarioPackageCodes(scenarioPackageCodes(preset))
                .defaultPolicySettings(policySettings(preset))
                .sortOrder(preset.getSortOrder())
                .build();
    }

    List<String> metricCodes(AgentOpsEvaluationProfilePreset preset) {
        return jsonService.toStringList(preset.getRecommendedMetricCodes());
    }

    List<String> requiredMetricCodes(AgentOpsEvaluationProfilePreset preset) {
        return jsonService.toStringList(preset.getRequiredMetricCodes());
    }

    List<String> scenarioPackageCodes(AgentOpsEvaluationProfilePreset preset) {
        return jsonService.toStringList(preset.getScenarioPackageCodes());
    }

    Map<String, Object> policySettings(AgentOpsEvaluationProfilePreset preset) {
        Map<String, Object> settings = new LinkedHashMap<>(jsonService.toMap(preset.getDefaultPolicySettings()));
        settings.remove("maxCostPerRunUsd");
        return settings;
    }

    private String normalizePresetCode(String code) {
        if (code == null || code.isBlank()) {
            return "universal";
        }
        return code.trim().toLowerCase(Locale.ROOT);
    }
}
