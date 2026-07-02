package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.svedentsov.qa.agentops.api.dto.response.GeneratedScenarioCardResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScenarioGenerationPresetResponse;
import com.svedentsov.qa.agentops.domain.scenariogenerator.entity.AgentOpsGeneratedScenario;
import com.svedentsov.qa.agentops.domain.scenariogenerator.entity.AgentOpsScenarioGenerationPreset;
import com.svedentsov.qa.agentops.domain.scenariogenerator.entity.AgentOpsScenarioSimilarityLink;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Component
@RequiredArgsConstructor
public class AgentOpsScenarioGeneratorMapper {

    private static final String QUALITY_STATUS_NOT_REVIEWED = "not_reviewed";

    private static final TypeReference<List<Map<String, Object>>> LIST_OF_MAPS = new TypeReference<>() {
    };
    private static final TypeReference<List<String>> LIST_OF_STRINGS = new TypeReference<>() {
    };

    private final AgentOpsJsonService jsonService;

    public GeneratedScenarioCardResponse toCard(
            AgentOpsGeneratedScenario scenario,
            List<AgentOpsScenarioSimilarityLink> similarityLinks
    ) {
        List<Map<String, Object>> metricMaps = jsonService.read(scenario.getCheckedMetrics(), LIST_OF_MAPS, List.of());
        List<Map<String, Object>> criteriaMaps = jsonService.read(scenario.getPassCriteria(), LIST_OF_MAPS, List.of());
        List<Map<String, Object>> sourceMaps = jsonService.read(scenario.getSourceRefs(), LIST_OF_MAPS, List.of());
        Map<String, Object> inputPayload = jsonService.toMap(scenario.getInputPayload());
        Map<String, Object> expectedOutcome = jsonService.toMap(scenario.getExpectedOutcome());
        return GeneratedScenarioCardResponse.builder()
                .id(scenario.getId())
                .generationRunId(scenario.getGenerationRunId())
                .packageScenarioId(scenario.getPackageScenarioId())
                .agentId(scenario.getAgentId())
                .agentName(scenario.getAgentName())
                .agentLevel(scenario.getAgentLevel())
                .title(scenario.getTitle())
                .description(scenario.getDescription())
                .scenarioType(scenario.getScenarioType())
                .priority(scenario.getPriority())
                .lifecycleStatus(scenario.getLifecycleStatus())
                .confidenceScore(scenario.getConfidenceScore())
                .confidenceLabel(confidenceLabel(scenario.getConfidenceScore()))
                .duplicateScore(scenario.getDuplicateScore())
                .duplicateCount(scenario.getDuplicateCount())
                .coverageDeltaPercent(scenario.getCoverageDeltaPercent())
                .estimatedCostUsd(scenario.getEstimatedCostUsd())
                .estimatedDurationSeconds(scenario.getEstimatedDurationSeconds())
                .requiresHumanApproval(scenario.isRequiresHumanApproval())
                .manualApprovalStatus(scenario.getManualApprovalStatus())
                .inputPayload(inputPayload)
                .expectedOutcome(expectedOutcome)
                .checkedMetrics(metricMaps.stream().map(this::metric).toList())
                .passCriteria(criteriaMaps.stream().map(this::criterion).toList())
                .negativeVariantsCount(scenario.getNegativeVariantsCount())
                .edgeCasesCount(scenario.getEdgeCasesCount())
                .tags(jsonService.read(scenario.getTags(), LIST_OF_STRINGS, List.of()))
                .riskTags(jsonService.read(scenario.getRiskTags(), LIST_OF_STRINGS, List.of()))
                .sourceRefs(sourceMaps.stream().map(this::sourceRef).toList())
                .similarities(safeList(similarityLinks).stream().map(this::similarity).toList())
                .review(review(scenario, expectedOutcome))
                .generationTrace(generationTrace(inputPayload, expectedOutcome, sourceMaps))
                .sortScore(scenario.getSortScore())
                .createdAt(scenario.getCreatedAt())
                .updatedAt(scenario.getUpdatedAt())
                .build();
    }

    public ScenarioGenerationPresetResponse toPreset(AgentOpsScenarioGenerationPreset preset) {
        return ScenarioGenerationPresetResponse.builder()
                .id(preset.getId())
                .projectId(preset.getProjectId())
                .name(preset.getName())
                .description(preset.getDescription())
                .settings(jsonService.toMap(preset.getSettings()))
                .defaultPreset(preset.isDefaultPreset())
                .createdBy(preset.getCreatedBy())
                .createdAt(preset.getCreatedAt())
                .updatedAt(preset.getUpdatedAt())
                .build();
    }

    private GeneratedScenarioCardResponse.MetricDto metric(Map<String, Object> source) {
        return GeneratedScenarioCardResponse.MetricDto.builder()
                .code(text(source, "code", "metricCode"))
                .label(text(source, "label", "name"))
                .description(text(source, "description"))
                .build();
    }

    private GeneratedScenarioCardResponse.CriterionDto criterion(Map<String, Object> source) {
        return GeneratedScenarioCardResponse.CriterionDto.builder()
                .label(text(source, "label", "name", "title"))
                .threshold(decimal(source, "threshold", "target"))
                .required(bool(source, "required"))
                .unit(text(source, "unit"))
                .build();
    }

    private GeneratedScenarioCardResponse.SourceRefDto sourceRef(Map<String, Object> source) {
        return GeneratedScenarioCardResponse.SourceRefDto.builder()
                .type(text(source, "type"))
                .id(text(source, "id"))
                .label(text(source, "label", "title", "name"))
                .build();
    }

    private GeneratedScenarioCardResponse.SimilarityDto similarity(AgentOpsScenarioSimilarityLink link) {
        return GeneratedScenarioCardResponse.SimilarityDto.builder()
                .scenarioId(link.getSimilarScenarioId())
                .packageScenarioId(link.getSimilarPackageScenarioId())
                .score(link.getSimilarityScore())
                .reason(link.getReason())
                .build();
    }

    private GeneratedScenarioCardResponse.ReviewDto review(
            AgentOpsGeneratedScenario scenario,
            Map<String, Object> expectedOutcome
    ) {
        Map<String, Object> qualityGate = nestedMap(expectedOutcome, "qualityGate");
        BigDecimal qualityScore = decimal(qualityGate, "score");
        String qualityStatus = text(qualityGate, "status");
        List<String> warnings = stringList(qualityGate.get("warnings"));
        List<String> blockingIssues = stringList(qualityGate.get("blockingIssues"));
        List<String> recommendations = stringList(qualityGate.get("recommendations"));
        boolean readyToPublish = bool(qualityGate, "readyToPublish") != null
                ? Boolean.TRUE.equals(bool(qualityGate, "readyToPublish"))
                : scenario.getDuplicateCount() <= 0 && !scenario.isRequiresHumanApproval();
        return GeneratedScenarioCardResponse.ReviewDto.builder()
                .qualityScore(qualityScore == null ? scenario.getConfidenceScore() : qualityScore)
                .qualityStatus(qualityStatus == null ? QUALITY_STATUS_NOT_REVIEWED : qualityStatus)
                .warnings(warnings)
                .blockingIssues(blockingIssues)
                .recommendations(recommendations)
                .readyToPublish(readyToPublish)
                .history(reviewHistory(expectedOutcome))
                .build();
    }

    @SuppressWarnings("unchecked")
    private List<GeneratedScenarioCardResponse.ReviewEventDto> reviewHistory(Map<String, Object> expectedOutcome) {
        Object value = expectedOutcome == null ? null : expectedOutcome.get("reviewHistory");
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        return list.stream()
                .filter(Map.class::isInstance)
                .map(item -> (Map<String, Object>) item)
                .map(item -> GeneratedScenarioCardResponse.ReviewEventDto.builder()
                        .status(text(item, "status"))
                        .manualApprovalStatus(text(item, "manualApprovalStatus"))
                        .comment(text(item, "comment"))
                        .reviewerId(text(item, "reviewerId"))
                        .reviewedAt(text(item, "reviewedAt"))
                        .build())
                .toList();
    }

    private GeneratedScenarioCardResponse.GenerationTraceDto generationTrace(
            Map<String, Object> inputPayload,
            Map<String, Object> expectedOutcome,
            List<Map<String, Object>> sourceMaps
    ) {
        Map<String, Object> inputTrace = nestedMap(inputPayload, "generationTrace");
        Map<String, Object> outcomeTrace = nestedMap(expectedOutcome, "generationTrace");
        return GeneratedScenarioCardResponse.GenerationTraceDto.builder()
                .promptTemplateVersion(firstNonBlank(
                        text(inputTrace, "promptTemplateVersion"),
                        text(outcomeTrace, "promptTemplateVersion"),
                        sourceId(sourceMaps, "prompt_template")
                ))
                .generationConfigVersion(firstNonBlank(
                        text(inputTrace, "generationConfigVersion"),
                        text(outcomeTrace, "generationConfigVersion"),
                        sourceId(sourceMaps, "generation_config")
                ))
                .feedback(text(outcomeTrace, "feedback"))
                .qualityGateMode(firstNonBlank(text(inputTrace, "qualityGateMode"), text(outcomeTrace, "qualityGateMode")))
                .evidenceLabels(sourceMaps.stream()
                        .map(map -> firstNonBlank(text(map, "label"), text(map, "id")))
                        .filter(value -> value != null && !value.isBlank())
                        .toList())
                .build();
    }

    private String confidenceLabel(BigDecimal value) {
        if (value == null) {
            return "Нет данных";
        }
        if (value.compareTo(new BigDecimal("0.85")) >= 0) {
            return "Высокая";
        }
        if (value.compareTo(new BigDecimal("0.70")) >= 0) {
            return "Средняя";
        }
        return "Низкая";
    }

    private String text(Map<String, Object> source, String... keys) {
        Object value = first(source, keys);
        return value == null || value.toString().isBlank() ? null : value.toString();
    }

    private BigDecimal decimal(Map<String, Object> source, String... keys) {
        Object value = first(source, keys);
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return new BigDecimal(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private Boolean bool(Map<String, Object> source, String... keys) {
        Object value = first(source, keys);
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof String text && !text.isBlank()) {
            return Boolean.parseBoolean(text.trim());
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> nestedMap(Map<String, Object> source, String key) {
        if (source == null) {
            return Map.of();
        }
        Object value = source.get(key);
        if (value instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        return Map.of();
    }

    private List<String> stringList(Object value) {
        if (value instanceof List<?> list) {
            return list.stream()
                    .filter(Objects::nonNull)
                    .map(Object::toString)
                    .filter(text -> !text.isBlank())
                    .toList();
        }
        if (value instanceof String text && !text.isBlank()) {
            return List.of(text);
        }
        return List.of();
    }

    private String sourceId(List<Map<String, Object>> sourceMaps, String type) {
        return safeList(sourceMaps).stream()
                .filter(map -> type.equals(text(map, "type")))
                .map(map -> text(map, "id"))
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    private Object first(Map<String, Object> source, String... keys) {
        if (source == null || keys == null) {
            return null;
        }
        for (String key : keys) {
            Object value = source.get(key);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    private <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : values.stream().filter(Objects::nonNull).toList();
    }
}
