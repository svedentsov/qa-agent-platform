package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsAbExperimentDetailsResponse;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsAbExperimentListResponse;
import com.svedentsov.qa.agentops.domain.ab.entity.AgentOpsAbExperiment;
import com.svedentsov.qa.agentops.domain.ab.entity.AgentOpsAbExperimentMetricSnapshot;
import com.svedentsov.qa.agentops.domain.ab.entity.AgentOpsAbExperimentRun;
import com.svedentsov.qa.agentops.domain.ab.entity.AgentOpsAbExperimentRunStep;
import com.svedentsov.qa.agentops.domain.ab.entity.AgentOpsAbExperimentVariant;
import com.svedentsov.qa.agentops.domain.ab.repository.AgentOpsAbExperimentMetricSnapshotRepository;
import com.svedentsov.qa.agentops.domain.ab.repository.AgentOpsAbExperimentRepository;
import com.svedentsov.qa.agentops.domain.ab.repository.AgentOpsAbExperimentRunRepository;
import com.svedentsov.qa.agentops.domain.ab.repository.AgentOpsAbExperimentRunStepRepository;
import com.svedentsov.qa.agentops.domain.ab.repository.AgentOpsAbExperimentVariantRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AgentOpsAbExperimentDetailsService {

    private static final TypeReference<List<Map<String, Object>>> LIST_OF_MAPS = new TypeReference<>() {
    };
    private static final TypeReference<List<AgentOpsAbExperimentDetailsResponse.ProblemCaseDto>> PROBLEM_CASES = new TypeReference<>() {
    };
    private static final TypeReference<List<AgentOpsAbExperimentDetailsResponse.RecommendationItemDto>> RECOMMENDATIONS = new TypeReference<>() {
    };

    private final AgentOpsAbExperimentRepository experimentRepository;
    private final AgentOpsAbExperimentVariantRepository variantRepository;
    private final AgentOpsAbExperimentMetricSnapshotRepository metricSnapshotRepository;
    private final AgentOpsAbExperimentRunRepository runRepository;
    private final AgentOpsAbExperimentRunStepRepository runStepRepository;
    private final AgentOpsJsonService jsonService;

    public Mono<AgentOpsAbExperimentListResponse> list(UUID projectId, String status, int limit) {
        int safeLimit = Math.max(1, Math.min(limit <= 0 ? 25 : limit, 100));
        return experimentRepository.findForList(projectId, blankToNull(status), safeLimit)
                .map(this::toListItem)
                .collectList()
                .map(items -> AgentOpsAbExperimentListResponse.builder()
                        .items(items)
                        .total(items.size())
                        .build());
    }

    public Mono<AgentOpsAbExperimentDetailsResponse> details(UUID experimentId) {
        if (experimentId == null) {
            return Mono.error(new IllegalArgumentException("experimentId обязателен"));
        }
        return experimentRepository.findById(experimentId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("A/B-эксперимент не найден: " + experimentId)))
                .flatMap(this::details);
    }

    public Mono<AgentOpsAbExperimentDetailsResponse> details(AgentOpsAbExperiment experiment) {
        UUID experimentId = experiment.getId();
        Mono<List<AgentOpsAbExperimentVariant>> variantsMono = variantRepository.findByExperimentIdOrdered(experimentId).collectList();
        Mono<List<AgentOpsAbExperimentMetricSnapshot>> metricsMono = metricSnapshotRepository.findByExperimentIdOrderBySortOrderAsc(experimentId).collectList();
        Mono<AgentOpsAbExperimentRun> runMono = runRepository.findLatestByExperimentId(experimentId).defaultIfEmpty(emptyRun(experimentId));

        return Mono.zip(variantsMono, metricsMono, runMono)
                .flatMap(tuple -> {
                    List<AgentOpsAbExperimentVariant> variants = tuple.getT1();
                    List<AgentOpsAbExperimentMetricSnapshot> metrics = tuple.getT2();
                    AgentOpsAbExperimentRun run = tuple.getT3();
                    Mono<List<AgentOpsAbExperimentRunStep>> stepsMono = run.getId() == null
                            ? Mono.just(List.of())
                            : runStepRepository.findByAbRunIdOrderByStepOrderAsc(run.getId()).collectList();
                    return stepsMono.map(steps -> toDetails(experiment, variants, metrics, run, steps));
                });
    }

    private AgentOpsAbExperimentListResponse.ItemDto toListItem(AgentOpsAbExperiment experiment) {
        return AgentOpsAbExperimentListResponse.ItemDto.builder()
                .id(experiment.getId())
                .projectId(experiment.getProjectId())
                .code(experiment.getCode())
                .name(experiment.getName())
                .description(experiment.getDescription())
                .experimentType(experiment.getExperimentType())
                .scenarioName(experiment.getScenarioName())
                .status(experiment.getStatus())
                .environment(experiment.getEnvironment())
                .periodStart(experiment.getPeriodStart())
                .periodEnd(experiment.getPeriodEnd())
                .ownerName(experiment.getOwnerName())
                .confidence(experiment.getConfidence())
                .currentRunId(experiment.getCurrentRunId())
                .winningVariantId(experiment.getWinningVariantId())
                .updatedAt(experiment.getUpdatedAt())
                .build();
    }

    private AgentOpsAbExperimentDetailsResponse toDetails(
            AgentOpsAbExperiment experiment,
            List<AgentOpsAbExperimentVariant> variants,
            List<AgentOpsAbExperimentMetricSnapshot> metrics,
            AgentOpsAbExperimentRun run,
            List<AgentOpsAbExperimentRunStep> steps
    ) {
        AgentOpsAbExperimentVariant baseline = findRole(variants, "BASELINE");
        AgentOpsAbExperimentVariant variant = findRole(variants, "VARIANT");
        List<AgentOpsAbExperimentDetailsResponse.MetricComparisonRowDto> metricRows = metrics.stream()
                .sorted(Comparator.comparingInt(AgentOpsAbExperimentMetricSnapshot::getSortOrder))
                .map(this::toMetricRow)
                .toList();
        return AgentOpsAbExperimentDetailsResponse.builder()
                .header(toHeader(experiment))
                .variants(toVariantPanes(variants, baseline))
                .metrics(metricRows)
                .trend(toTrend(metrics, baseline, variant))
                .problemCases(jsonService.read(experiment.getProblemCases(), PROBLEM_CASES, List.of()))
                .recommendations(toRecommendations(experiment))
                .promptDiff(toPromptDiff(baseline, variant))
                .runProgress(toRunProgress(run, steps))
                .actions(toActions(experiment, run, variant))
                .build();
    }

    private AgentOpsAbExperimentDetailsResponse.HeaderDto toHeader(AgentOpsAbExperiment experiment) {
        return AgentOpsAbExperimentDetailsResponse.HeaderDto.builder()
                .id(experiment.getId())
                .projectId(experiment.getProjectId())
                .code(experiment.getCode())
                .name(experiment.getName())
                .description(experiment.getDescription())
                .experimentType(experiment.getExperimentType())
                .scenarioName(experiment.getScenarioName())
                .status(experiment.getStatus())
                .environment(experiment.getEnvironment())
                .packageCode(experiment.getPackageCode())
                .agentName(experiment.getAgentName())
                .agentLevel(experiment.getAgentLevel())
                .language(experiment.getLanguage())
                .modelName(experiment.getModelName())
                .temperature(experiment.getTemperature())
                .periodStart(experiment.getPeriodStart())
                .periodEnd(experiment.getPeriodEnd())
                .ownerName(experiment.getOwnerName())
                .confidence(experiment.getConfidence())
                .currentRunId(experiment.getCurrentRunId())
                .winningVariantId(experiment.getWinningVariantId())
                .summary(jsonService.toMap(experiment.getSummary()))
                .createdAt(experiment.getCreatedAt())
                .updatedAt(experiment.getUpdatedAt())
                .build();
    }

    private List<AgentOpsAbExperimentDetailsResponse.VariantPaneDto> toVariantPanes(
            List<AgentOpsAbExperimentVariant> variants,
            AgentOpsAbExperimentVariant baseline
    ) {
        int baselineTokens = baseline == null ? 0 : baseline.getTokenCount();
        return variants.stream()
                .map(variant -> AgentOpsAbExperimentDetailsResponse.VariantPaneDto.builder()
                        .id(variant.getId())
                        .role(variant.getRole())
                        .label(variant.getLabel())
                        .versionLabel(variant.getVersionLabel())
                        .modelVersionId(variant.getModelVersionId())
                        .promptId(variant.getPromptId())
                        .promptVersion(variant.getPromptVersion())
                        .promptTitle(variant.getPromptTitle())
                        .promptContent(variant.getPromptContent())
                        .promptVariables(jsonService.toMap(variant.getPromptVariables()))
                        .authorName(variant.getAuthorName())
                        .tokenCount(variant.getTokenCount())
                        .tokenDeltaPercent(tokenDeltaPercent(baselineTokens, variant.getTokenCount()))
                        .primaryVariant(variant.isPrimaryVariant())
                        .build())
                .toList();
    }

    private AgentOpsAbExperimentDetailsResponse.MetricComparisonRowDto toMetricRow(AgentOpsAbExperimentMetricSnapshot metric) {
        BigDecimal delta = metric.getDeltaValue() == null
                ? delta(metric.getBaselineValue(), metric.getVariantValue())
                : metric.getDeltaValue();
        BigDecimal deltaPercent = metric.getDeltaPercent() == null
                ? deltaPercent(metric.getBaselineValue(), metric.getVariantValue())
                : metric.getDeltaPercent();
        return AgentOpsAbExperimentDetailsResponse.MetricComparisonRowDto.builder()
                .metricCode(metric.getMetricCode())
                .metricName(metric.getMetricName())
                .unit(metric.getUnit())
                .direction(metric.getDirection())
                .baselineValue(metric.getBaselineValue())
                .variantValue(metric.getVariantValue())
                .deltaValue(delta)
                .deltaPercent(deltaPercent)
                .status(metricStatus(metric.getDirection(), delta))
                .sparkline(sparkline(metric))
                .build();
    }

    private AgentOpsAbExperimentDetailsResponse.TrendPanelDto toTrend(
            List<AgentOpsAbExperimentMetricSnapshot> metrics,
            AgentOpsAbExperimentVariant baseline,
            AgentOpsAbExperimentVariant variant
    ) {
        AgentOpsAbExperimentMetricSnapshot selected = metrics.stream()
                .filter(metric -> "f1".equalsIgnoreCase(metric.getMetricCode()))
                .findFirst()
                .or(() -> metrics.stream().filter(metric -> !series(metric.getBaselineSeries()).isEmpty() || !series(metric.getVariantSeries()).isEmpty()).findFirst())
                .orElse(null);
        if (selected == null) {
            return AgentOpsAbExperimentDetailsResponse.TrendPanelDto.builder()
                    .title("Динамика ключевых метрик")
                    .metricCode("f1")
                    .baselineLabel(labelOrDefault(baseline, "Базовая версия"))
                    .variantLabel(labelOrDefault(variant, "Вариант"))
                    .points(List.of())
                    .build();
        }

        Map<String, AgentOpsAbExperimentDetailsResponse.TrendPointDto> points = new LinkedHashMap<>();
        for (Map<String, Object> point : series(selected.getBaselineSeries())) {
            String label = stringValue(point.get("label"));
            points.put(label, AgentOpsAbExperimentDetailsResponse.TrendPointDto.builder()
                    .label(label)
                    .baseline(bigDecimal(point.get("value")))
                    .variant(null)
                    .build());
        }
        for (Map<String, Object> point : series(selected.getVariantSeries())) {
            String label = stringValue(point.get("label"));
            AgentOpsAbExperimentDetailsResponse.TrendPointDto existing = points.get(label);
            points.put(label, AgentOpsAbExperimentDetailsResponse.TrendPointDto.builder()
                    .label(label)
                    .baseline(existing == null ? null : existing.baseline())
                    .variant(bigDecimal(point.get("value")))
                    .build());
        }
        return AgentOpsAbExperimentDetailsResponse.TrendPanelDto.builder()
                .title("Динамика ключевых метрик")
                .metricCode(selected.getMetricCode())
                .baselineLabel(labelOrDefault(baseline, "Базовая версия"))
                .variantLabel(labelOrDefault(variant, "Вариант"))
                .points(new ArrayList<>(points.values()))
                .build();
    }

    private AgentOpsAbExperimentDetailsResponse.RecommendationPanelDto toRecommendations(AgentOpsAbExperiment experiment) {
        Map<String, Object> summary = jsonService.toMap(experiment.getSummary());
        String verdict = stringValue(summary.getOrDefault("decision", "continue_analysis"));
        return AgentOpsAbExperimentDetailsResponse.RecommendationPanelDto.builder()
                .verdict(verdict)
                .confidence(experiment.getConfidence())
                .items(jsonService.read(experiment.getRecommendations(), RECOMMENDATIONS, List.of()))
                .build();
    }

    private AgentOpsAbExperimentDetailsResponse.PromptDiffDto toPromptDiff(
            AgentOpsAbExperimentVariant baseline,
            AgentOpsAbExperimentVariant variant
    ) {
        List<AgentOpsAbExperimentDetailsResponse.PromptDiffLineDto> lines = new ArrayList<>();
        List<String> baselineLines = splitLines(baseline == null ? "" : baseline.getPromptContent());
        List<String> variantLines = splitLines(variant == null ? "" : variant.getPromptContent());
        int max = Math.max(baselineLines.size(), variantLines.size());
        for (int index = 0; index < max; index++) {
            String left = index < baselineLines.size() ? baselineLines.get(index) : null;
            String right = index < variantLines.size() ? variantLines.get(index) : null;
            if (Objects.equals(left, right)) {
                lines.add(diffLine(index + 1, index + 1, "UNCHANGED", left));
            } else {
                if (left != null) {
                    lines.add(diffLine(index + 1, 0, "REMOVED", left));
                }
                if (right != null) {
                    lines.add(diffLine(0, index + 1, "ADDED", right));
                }
            }
        }
        return AgentOpsAbExperimentDetailsResponse.PromptDiffDto.builder()
                .baselineVariantId(baseline == null ? null : baseline.getId())
                .variantVariantId(variant == null ? null : variant.getId())
                .lines(lines)
                .build();
    }

    private AgentOpsAbExperimentDetailsResponse.PromptDiffLineDto diffLine(
            int baselineLine,
            int variantLine,
            String type,
            String content
    ) {
        return AgentOpsAbExperimentDetailsResponse.PromptDiffLineDto.builder()
                .baselineLine(baselineLine)
                .variantLine(variantLine)
                .type(type)
                .content(content)
                .build();
    }

    private AgentOpsAbExperimentDetailsResponse.RunProgressDto toRunProgress(
            AgentOpsAbExperimentRun run,
            List<AgentOpsAbExperimentRunStep> steps
    ) {
        if (run.getId() == null) {
            return AgentOpsAbExperimentDetailsResponse.RunProgressDto.builder()
                    .status("NO_RUN")
                    .progressPercent(BigDecimal.ZERO)
                    .steps(List.of())
                    .build();
        }
        return AgentOpsAbExperimentDetailsResponse.RunProgressDto.builder()
                .runId(run.getId())
                .status(run.getStatus())
                .progressPercent(run.getProgressPercent())
                .startedAt(run.getStartedAt())
                .completedAt(run.getCompletedAt())
                .errorMessage(run.getErrorMessage())
                .steps(steps.stream().map(this::toStep).toList())
                .build();
    }

    private AgentOpsAbExperimentDetailsResponse.RunProgressStepDto toStep(AgentOpsAbExperimentRunStep step) {
        return AgentOpsAbExperimentDetailsResponse.RunProgressStepDto.builder()
                .stepKey(step.getStepKey())
                .order(step.getStepOrder())
                .title(step.getTitle())
                .description(step.getDescription())
                .status(step.getStatus())
                .progressPercent(step.getProgressPercent())
                .startedAt(step.getStartedAt())
                .finishedAt(step.getFinishedAt())
                .build();
    }

    private AgentOpsAbExperimentDetailsResponse.ActionStateDto toActions(
            AgentOpsAbExperiment experiment,
            AgentOpsAbExperimentRun run,
            AgentOpsAbExperimentVariant variant
    ) {
        boolean running = run.getId() != null && "RUNNING".equalsIgnoreCase(run.getStatus());
        boolean alreadyPromoted = variant != null && variant.getId().equals(experiment.getWinningVariantId());
        String reason = alreadyPromoted
                ? "Вариант уже назначен основной версией."
                : running
                ? "Дождитесь завершения текущего A/B-запуска."
                : null;
        return AgentOpsAbExperimentDetailsResponse.ActionStateDto.builder()
                .canLaunchRun(!running)
                .canPromoteVariant(variant != null && !running && !alreadyPromoted)
                .canCancelRun(running)
                .promoteDisabledReason(reason)
                .build();
    }

    private AgentOpsAbExperimentVariant findRole(List<AgentOpsAbExperimentVariant> variants, String role) {
        return variants.stream()
                .filter(variant -> role.equalsIgnoreCase(variant.getRole()))
                .findFirst()
                .orElse(null);
    }

    private String metricStatus(String direction, BigDecimal delta) {
        if (delta == null || delta.compareTo(BigDecimal.ZERO) == 0) {
            return "neutral";
        }
        boolean lowerIsBetter = "LOWER_IS_BETTER".equalsIgnoreCase(direction);
        boolean positive = lowerIsBetter ? delta.compareTo(BigDecimal.ZERO) < 0 : delta.compareTo(BigDecimal.ZERO) > 0;
        return positive ? "positive" : "negative";
    }

    private List<BigDecimal> sparkline(AgentOpsAbExperimentMetricSnapshot metric) {
        List<Map<String, Object>> source = series(metric.getVariantSeries()).isEmpty()
                ? series(metric.getBaselineSeries())
                : series(metric.getVariantSeries());
        if (!source.isEmpty()) {
            return source.stream()
                    .map(point -> bigDecimal(point.get("value")))
                    .filter(Objects::nonNull)
                    .toList();
        }
        List<BigDecimal> fallback = new ArrayList<>();
        if (metric.getBaselineValue() != null) {
            fallback.add(metric.getBaselineValue());
        }
        if (metric.getVariantValue() != null) {
            fallback.add(metric.getVariantValue());
        }
        return fallback;
    }

    private List<Map<String, Object>> series(io.r2dbc.postgresql.codec.Json json) {
        return jsonService.read(json, LIST_OF_MAPS, List.of());
    }

    private BigDecimal tokenDeltaPercent(int baselineTokens, int currentTokens) {
        if (baselineTokens <= 0 || currentTokens == baselineTokens) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf(currentTokens - baselineTokens)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(baselineTokens), 2, RoundingMode.HALF_UP);
    }

    private BigDecimal delta(BigDecimal baseline, BigDecimal variant) {
        if (baseline == null || variant == null) {
            return null;
        }
        return variant.subtract(baseline);
    }

    private BigDecimal deltaPercent(BigDecimal baseline, BigDecimal variant) {
        if (baseline == null || variant == null || baseline.compareTo(BigDecimal.ZERO) == 0) {
            return null;
        }
        return variant.subtract(baseline)
                .multiply(BigDecimal.valueOf(100))
                .divide(baseline.abs(), 4, RoundingMode.HALF_UP);
    }

    private BigDecimal bigDecimal(Object value) {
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

    private List<String> splitLines(String content) {
        if (content == null || content.isEmpty()) {
            return List.of();
        }
        return content.lines().toList();
    }

    private AgentOpsAbExperimentRun emptyRun(UUID experimentId) {
        return AgentOpsAbExperimentRun.builder()
                .experimentId(experimentId)
                .status("NO_RUN")
                .progressPercent(BigDecimal.ZERO)
                .build();
    }

    private String labelOrDefault(AgentOpsAbExperimentVariant variant, String fallback) {
        return variant == null || isBlank(variant.getLabel()) ? fallback : variant.getLabel();
    }

    private String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private String blankToNull(String value) {
        return isBlank(value) ? null : value.trim();
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
