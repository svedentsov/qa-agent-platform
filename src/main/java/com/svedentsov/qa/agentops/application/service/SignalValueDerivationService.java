package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.WhatIfSimulationResponse;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignal;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignalMetricLink;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalMetricLinkRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalRepository;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class SignalValueDerivationService {

    private static final int MAX_DERIVATION_PASSES = 25;

    private final AgentOpsRawSignalRepository rawSignalRepository;
    private final AgentOpsRawSignalMetricLinkRepository signalMetricLinkRepository;
    private final AgentOpsMetricDefinitionRepository metricDefinitionRepository;
    private final MetricFormulaEvaluator formulaEvaluator;
    private final AgentOpsJsonService jsonService;

    public Mono<DerivationResult> derive(
            Map<String, BigDecimal> baselineSignalValues,
            Map<String, BigDecimal> signalOverrides,
            Map<String, BigDecimal> metricOverrides,
            List<ScoringMetricRule> rules,
            Map<String, BigDecimal> baselineMetricValues
    ) {
        Mono<List<AgentOpsRawSignal>> signalsMono = rawSignalRepository.findAllByOrderByCodeAsc().collectList();
        Mono<List<AgentOpsRawSignalMetricLink>> linksMono = signalMetricLinkRepository.findAll().collectList();
        Mono<List<AgentOpsMetricDefinition>> metricsMono = metricDefinitionRepository.findAllByOrderByCodeAsc().collectList();

        return Mono.zip(signalsMono, linksMono, metricsMono)
                .map(tuple -> derive(
                        tuple.getT1(),
                        tuple.getT2(),
                        tuple.getT3(),
                        baselineSignalValues,
                        signalOverrides,
                        metricOverrides,
                        rules,
                        baselineMetricValues
                ));
    }

    private DerivationResult derive(
            List<AgentOpsRawSignal> signals,
            List<AgentOpsRawSignalMetricLink> links,
            List<AgentOpsMetricDefinition> metrics,
            Map<String, BigDecimal> baselineSignalValues,
            Map<String, BigDecimal> signalOverrides,
            Map<String, BigDecimal> metricOverrides,
            List<ScoringMetricRule> rules,
            Map<String, BigDecimal> baselineMetricValues
    ) {
        Map<String, AgentOpsRawSignal> signalsByCode = signals.stream()
                .filter(signal -> signal.getCode() != null)
                .collect(Collectors.toMap(signal -> normalize(signal.getCode()), Function.identity(), (left, right) -> left, LinkedHashMap::new));
        Map<UUID, AgentOpsRawSignal> signalsById = signals.stream()
                .filter(signal -> signal.getId() != null)
                .collect(Collectors.toMap(AgentOpsRawSignal::getId, Function.identity(), (left, right) -> left, LinkedHashMap::new));
        Map<UUID, AgentOpsMetricDefinition> metricsById = metrics.stream()
                .filter(metric -> metric.getId() != null)
                .collect(Collectors.toMap(AgentOpsMetricDefinition::getId, Function.identity(), (left, right) -> left, LinkedHashMap::new));
        Map<String, AgentOpsMetricDefinition> metricsByCode = metrics.stream()
                .filter(metric -> metric.getCode() != null)
                .collect(Collectors.toMap(metric -> normalize(metric.getCode()), Function.identity(), (left, right) -> left, LinkedHashMap::new));
        Map<UUID, List<AgentOpsRawSignalMetricLink>> linksByMetricId = links.stream()
                .filter(link -> link.getMetricId() != null)
                .collect(Collectors.groupingBy(AgentOpsRawSignalMetricLink::getMetricId, LinkedHashMap::new, Collectors.toList()));

        Map<String, BigDecimal> values = new LinkedHashMap<>();
        putAllNormalized(values, baselineSignalValues);
        putAllNormalized(values, signalOverrides);
        Set<String> overrideCodes = normalizedKeys(signalOverrides);

        List<WhatIfSimulationResponse.DerivedSignalDto> derivedSignals = deriveSignals(signals, values, overrideCodes);
        Map<String, BigDecimal> metricValues = new LinkedHashMap<>();
        putAllNormalized(metricValues, metricOverrides);

        List<WhatIfSimulationResponse.MetricMappingDto> mappings = metricMappings(
                rules,
                metricsById,
                metricsByCode,
                signalsById,
                linksByMetricId,
                values,
                metricValues,
                baselineMetricValues
        );
        List<WhatIfSimulationResponse.SignalValueDto> signalDtos = signalDtos(
                signalsByCode,
                values,
                baselineSignalValues,
                signalOverrides,
                derivedSignals,
                mappings
        );
        return new DerivationResult(values, metricValues, signalDtos, derivedSignals, mappings);
    }

    private List<WhatIfSimulationResponse.DerivedSignalDto> deriveSignals(
            List<AgentOpsRawSignal> signals,
            Map<String, BigDecimal> values,
            Set<String> overrideCodes
    ) {
        List<AgentOpsRawSignal> derivedCandidates = signals.stream()
                .filter(this::isDerived)
                .sorted(Comparator.comparing(AgentOpsRawSignal::getCode, Comparator.nullsLast(String::compareToIgnoreCase)))
                .toList();
        Map<String, WhatIfSimulationResponse.DerivedSignalDto> results = new LinkedHashMap<>();
        Set<String> calculated = new LinkedHashSet<>();

        for (int pass = 0; pass < MAX_DERIVATION_PASSES; pass++) {
            boolean changed = false;
            for (AgentOpsRawSignal signal : derivedCandidates) {
                String code = normalize(signal.getCode());
                if (code.isBlank() || overrideCodes.contains(code) || calculated.contains(code)) {
                    continue;
                }
                MetricFormulaEvaluator.FormulaEvaluationResult evaluation = evaluateSignal(signal, values);
                if (!evaluation.hasValue()) {
                    continue;
                }
                putValue(values, signal.getCode(), evaluation.value());
                calculated.add(code);
                results.put(code, derivedDto(signal, evaluation.value(), "calculated", null));
                changed = true;
            }
            if (!changed) {
                break;
            }
        }

        for (AgentOpsRawSignal signal : derivedCandidates) {
            String code = normalize(signal.getCode());
            if (code.isBlank() || results.containsKey(code)) {
                continue;
            }
            BigDecimal overridden = values.get(code);
            if (overridden != null) {
                results.put(code, derivedDto(signal, overridden, "provided", null));
                continue;
            }
            String missingReason = hasSelfDependency(signal)
                    ? "Derived signal cycle detected"
                    : "Formula variables are missing or expression is unsupported";
            results.put(code, derivedDto(signal, null, "missing", missingReason));
        }
        return List.copyOf(results.values());
    }

    private MetricFormulaEvaluator.FormulaEvaluationResult evaluateSignal(
            AgentOpsRawSignal signal,
            Map<String, BigDecimal> values
    ) {
        Map<String, Object> config = jsonService.toMap(signal.getFormulaConfig());
        return formulaEvaluator.evaluateConfigured(signal.getFormula(), config, values);
    }

    private List<WhatIfSimulationResponse.MetricMappingDto> metricMappings(
            List<ScoringMetricRule> rules,
            Map<UUID, AgentOpsMetricDefinition> metricsById,
            Map<String, AgentOpsMetricDefinition> metricsByCode,
            Map<UUID, AgentOpsRawSignal> signalsById,
            Map<UUID, List<AgentOpsRawSignalMetricLink>> linksByMetricId,
            Map<String, BigDecimal> signalValues,
            Map<String, BigDecimal> metricValues,
            Map<String, BigDecimal> baselineMetricValues
    ) {
        List<WhatIfSimulationResponse.MetricMappingDto> result = new ArrayList<>();
        for (ScoringMetricRule rule : safeList(rules)) {
            String metricCode = rule.metricCode();
            if (metricCode == null || metricCode.isBlank()) {
                continue;
            }
            AgentOpsMetricDefinition metric = rule.metricId() == null ? null : metricsById.get(rule.metricId());
            if (metric == null) {
                metric = metricsByCode.get(normalize(metricCode));
            }
            BigDecimal explicitMetric = metricValues.get(normalize(metricCode));
            if (explicitMetric != null) {
                putValue(metricValues, metricCode, explicitMetric);
                result.add(mappingDto(rule, metric, null, null, explicitMetric, baselineMetricValues, "provided", null, "request.metricValues"));
                continue;
            }

            MetricValueCandidate formulaCandidate = metric == null ? MetricValueCandidate.missing() : metricFormulaCandidate(metric, signalValues);
            if (formulaCandidate.value() != null) {
                putValue(metricValues, metricCode, formulaCandidate.value());
                result.add(mappingDto(rule, metric, null, null, formulaCandidate.value(), baselineMetricValues, "calculated", null, formulaCandidate.source()));
                continue;
            }

            // A formula is the metric contract. If one of its operands is absent or
            // the evaluator is unavailable, substituting an arbitrary linked input
            // would fabricate a value (for example total_tokens as token_waste_rate).
            if (hasFormula(metric)) {
                result.add(mappingDto(
                        rule,
                        metric,
                        null,
                        null,
                        null,
                        baselineMetricValues,
                        "missing",
                        "Metric formula operands are missing or the expression is unsupported",
                        null
                ));
                continue;
            }

            MetricValueCandidate linkCandidate = linkedSignalCandidate(metric, signalsById, linksByMetricId, signalValues);
            if (linkCandidate.value() != null) {
                putValue(metricValues, metricCode, linkCandidate.value());
                result.add(mappingDto(rule, metric, linkCandidate.signal(), linkCandidate.role(), linkCandidate.value(), baselineMetricValues, "calculated", null, linkCandidate.source()));
                continue;
            }

            BigDecimal sameCode = signalValues.get(normalize(metricCode));
            if (sameCode != null) {
                putValue(metricValues, metricCode, sameCode);
                result.add(mappingDto(rule, metric, null, null, sameCode, baselineMetricValues, "calculated", null, "signal code matches metric code"));
                continue;
            }

            result.add(mappingDto(rule, metric, null, null, null, baselineMetricValues, "missing", "Metric value could not be derived from provided signals", null));
        }
        return List.copyOf(result);
    }

    private boolean hasFormula(AgentOpsMetricDefinition metric) {
        if (metric == null) {
            return false;
        }
        if (metric.getFormula() != null && !metric.getFormula().isBlank()) {
            return true;
        }
        Map<String, Object> config = jsonService.toMap(metric.getFormulaConfig());
        Object expression = config.get("expression");
        return expression != null && !expression.toString().isBlank();
    }

    private MetricValueCandidate metricFormulaCandidate(
            AgentOpsMetricDefinition metric,
            Map<String, BigDecimal> signalValues
    ) {
        Map<String, Object> config = jsonService.toMap(metric.getFormulaConfig());
        MetricFormulaEvaluator.FormulaEvaluationResult evaluation =
                formulaEvaluator.evaluateConfigured(metric.getFormula(), config, signalValues);
        if (!evaluation.hasValue()) {
            return MetricValueCandidate.missing();
        }
        return new MetricValueCandidate(evaluation.value(), null, null, "metric formula");
    }

    private MetricValueCandidate linkedSignalCandidate(
            AgentOpsMetricDefinition metric,
            Map<UUID, AgentOpsRawSignal> signalsById,
            Map<UUID, List<AgentOpsRawSignalMetricLink>> linksByMetricId,
            Map<String, BigDecimal> signalValues
    ) {
        if (metric == null || metric.getId() == null) {
            return MetricValueCandidate.missing();
        }
        return linksByMetricId.getOrDefault(metric.getId(), List.of()).stream()
                .sorted(Comparator
                        .comparing((AgentOpsRawSignalMetricLink link) -> roleRank(link.getRole()))
                        .thenComparing(link -> link.getConfidence() == null ? BigDecimal.ZERO : link.getConfidence(), Comparator.reverseOrder()))
                .map(link -> {
                    AgentOpsRawSignal signal = signalsById.get(link.getSignalId());
                    BigDecimal value = signal == null ? null : signalValues.get(normalize(signal.getCode()));
                    return value == null
                            ? MetricValueCandidate.missing()
                            : new MetricValueCandidate(value, signal, link.getRole(), "signal metric link");
                })
                .filter(candidate -> candidate.value() != null)
                .findFirst()
                .orElseGet(MetricValueCandidate::missing);
    }

    private WhatIfSimulationResponse.MetricMappingDto mappingDto(
            ScoringMetricRule rule,
            AgentOpsMetricDefinition metric,
            AgentOpsRawSignal signal,
            String role,
            BigDecimal value,
            Map<String, BigDecimal> baselineMetricValues,
            String status,
            String missingReason,
            String source
    ) {
        String metricCode = rule.metricCode();
        BigDecimal baselineValue = baselineMetricValues == null ? null : baselineMetricValues.get(normalize(metricCode));
        BigDecimal rawDelta = value == null || baselineValue == null ? null : value.subtract(baselineValue).setScale(6, RoundingMode.HALF_UP);
        Map<String, Object> formulaConfig = metric == null ? Map.of() : jsonService.toMap(metric.getFormulaConfig());
        List<String> sourceSignalCodes = sourceSignalCodes(metric, signal, formulaConfig);
        Map<String, Object> provenance = new LinkedHashMap<>();
        putObject(provenance, "source", source);
        putObject(provenance, "metricId", rule.metricId());
        putObject(provenance, "signalId", signal == null ? null : signal.getId());
        return WhatIfSimulationResponse.MetricMappingDto.builder()
                .metricCode(metricCode)
                .metricName(firstNonBlank(rule.metricName(), metric == null ? null : metric.getName(), metricCode))
                .signalCode(signal == null ? sourceSignalCodes.stream().findFirst().orElse(null) : signal.getCode())
                .signalRole(role)
                .signalValue(value)
                .metricValue(value)
                .baselineMetricValue(baselineValue)
                .rawDelta(rawDelta)
                .formula(metric == null ? null : metric.getFormula())
                .formulaDescription(stringValue(formulaConfig.get("description")))
                .sourceSignalCodes(sourceSignalCodes)
                .status(status)
                .missingReason(missingReason)
                .provenance(provenance)
                .build();
    }

    private List<WhatIfSimulationResponse.SignalValueDto> signalDtos(
            Map<String, AgentOpsRawSignal> signalsByCode,
            Map<String, BigDecimal> values,
            Map<String, BigDecimal> baselineValues,
            Map<String, BigDecimal> overrides,
            List<WhatIfSimulationResponse.DerivedSignalDto> derivedSignals,
            List<WhatIfSimulationResponse.MetricMappingDto> mappings
    ) {
        Set<String> relevantCodes = new LinkedHashSet<>();
        relevantCodes.addAll(normalizedKeys(baselineValues));
        relevantCodes.addAll(normalizedKeys(overrides));
        derivedSignals.stream()
                .flatMap(signal -> signal.sourceSignalCodes() == null ? java.util.stream.Stream.empty() : signal.sourceSignalCodes().stream())
                .map(this::normalize)
                .forEach(relevantCodes::add);
        mappings.stream()
                .map(WhatIfSimulationResponse.MetricMappingDto::signalCode)
                .filter(Objects::nonNull)
                .map(this::normalize)
                .forEach(relevantCodes::add);

        return relevantCodes.stream()
                .filter(code -> !code.isBlank())
                .sorted()
                .map(code -> signalDto(signalsByCode.get(code), code, values.get(code), baselineValues, overrides))
                .toList();
    }

    private WhatIfSimulationResponse.SignalValueDto signalDto(
            AgentOpsRawSignal signal,
            String code,
            BigDecimal simulated,
            Map<String, BigDecimal> baselineValues,
            Map<String, BigDecimal> overrides
    ) {
        BigDecimal current = baselineValues == null ? null : baselineValues.get(code);
        BigDecimal delta = current == null || simulated == null ? null : simulated.subtract(current).setScale(6, RoundingMode.HALF_UP);
        boolean editable = signal == null || !isDerived(signal);
        Map<String, Object> qualityConfig = signal == null ? Map.of() : jsonService.toMap(signal.getQualityThresholds());
        Map<String, Object> uiConfig = uiConfig(qualityConfig, signal);
        Map<String, Object> provenance = new LinkedHashMap<>();
        putObject(provenance, "source", normalizedKeys(overrides).contains(code) ? "request.signalValues" : "baseline");
        return WhatIfSimulationResponse.SignalValueDto.builder()
                .signalCode(signal == null ? code : signal.getCode())
                .displayName(signal == null ? code : signal.getDisplayName())
                .signalType(signal == null ? "raw" : signalType(signal))
                .currentValue(current)
                .simulatedValue(simulated)
                .delta(delta)
                .unit(signal == null ? null : signal.getUnit())
                .minValue(decimalValue(uiConfig.get("min"), BigDecimal.ZERO))
                .maxValue(decimalValue(uiConfig.get("max"), defaultMaxValue(signal, code)))
                .step(decimalValue(uiConfig.get("step"), defaultStep(signal)))
                .precision(integerValue(uiConfig.get("precision"), defaultPrecision(signal)))
                .inputType(firstNonBlank(stringValue(uiConfig.get("inputType")), defaultInputType(signal)))
                .options(options(uiConfig, signal))
                .description(signal == null ? null : signal.getDescription())
                .editable(editable)
                .source(signal == null ? null : String.valueOf(signal.getSourceId()))
                .status(simulated == null ? "missing" : "available")
                .missingReason(simulated == null ? "Signal value is not available" : null)
                .provenance(provenance)
                .build();
    }

    private WhatIfSimulationResponse.DerivedSignalDto derivedDto(
            AgentOpsRawSignal signal,
            BigDecimal value,
            String status,
            String missingReason
    ) {
        Map<String, Object> provenance = new LinkedHashMap<>();
        putObject(provenance, "source", "formula_config");
        return WhatIfSimulationResponse.DerivedSignalDto.builder()
                .signalCode(signal.getCode())
                .displayName(signal.getDisplayName())
                .value(value)
                .unit(signal.getUnit())
                .formula(signal.getFormula())
                .sourceSignalCodes(jsonService.toStringList(signal.getSourceSignalCodes()))
                .status(status)
                .missingReason(missingReason)
                .provenance(provenance)
                .build();
    }

    private List<String> sourceSignalCodes(
            AgentOpsMetricDefinition metric,
            AgentOpsRawSignal signal,
            Map<String, Object> formulaConfig
    ) {
        LinkedHashSet<String> codes = new LinkedHashSet<>();
        if (formulaConfig != null) {
            stringList(formulaConfig.get("sourceSignalCodes")).stream()
                    .map(String::trim)
                    .filter(item -> !item.isBlank())
                    .forEach(codes::add);
        }
        if (signal != null && signal.getCode() != null) {
            codes.add(signal.getCode());
        }
        if (metric != null && codes.isEmpty()) {
            jsonService.toStringList(metric.getTags()).stream()
                    .filter(tag -> tag != null && tag.startsWith("signal:"))
                    .map(tag -> tag.substring("signal:".length()))
                    .filter(item -> !item.isBlank())
                    .forEach(codes::add);
        }
        return List.copyOf(codes);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> uiConfig(Map<String, Object> qualityConfig, AgentOpsRawSignal signal) {
        Object raw = qualityConfig == null ? null : qualityConfig.get("ui");
        if (raw instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            map.forEach((key, value) -> {
                if (key != null) {
                    result.put(key.toString(), value);
                }
            });
            return result;
        }
        return Map.of();
    }

    private BigDecimal defaultMaxValue(AgentOpsRawSignal signal, String code) {
        String normalized = normalize(code);
        if (isBooleanSignal(signal, normalized)) {
            return BigDecimal.ONE;
        }
        if (normalized.contains("latency")) {
            return BigDecimal.valueOf(20000);
        }
        if (normalized.contains("token")) {
            return BigDecimal.valueOf(10000);
        }
        if (normalized.contains("citation") || normalized.contains("requirement")) {
            return BigDecimal.valueOf(20);
        }
        if (normalized.contains("count")) {
            return BigDecimal.TEN;
        }
        if (normalized.contains("variance") || normalized.contains("score") || normalized.contains("rate")) {
            return BigDecimal.ONE;
        }
        return null;
    }

    private BigDecimal defaultStep(AgentOpsRawSignal signal) {
        if (isBooleanSignal(signal, normalize(signal == null ? null : signal.getCode()))) {
            return BigDecimal.ONE;
        }
        String dataType = signal == null ? null : signal.getDataType();
        if (dataType != null && dataType.toLowerCase(Locale.ROOT).contains("integer")) {
            return BigDecimal.ONE;
        }
        return new BigDecimal("0.01");
    }

    private int defaultPrecision(AgentOpsRawSignal signal) {
        if (isBooleanSignal(signal, normalize(signal == null ? null : signal.getCode()))) {
            return 0;
        }
        String dataType = signal == null ? null : signal.getDataType();
        if (dataType != null && dataType.toLowerCase(Locale.ROOT).contains("integer")) {
            return 0;
        }
        return 2;
    }

    private String defaultInputType(AgentOpsRawSignal signal) {
        String code = normalize(signal == null ? null : signal.getCode());
        if (isBooleanSignal(signal, code)) {
            return "segmented";
        }
        return "slider";
    }

    private List<WhatIfSimulationResponse.OptionDto> options(Map<String, Object> uiConfig, AgentOpsRawSignal signal) {
        List<WhatIfSimulationResponse.OptionDto> configured = optionList(uiConfig == null ? null : uiConfig.get("options"));
        if (!configured.isEmpty()) {
            return configured;
        }
        if (isBooleanSignal(signal, normalize(signal == null ? null : signal.getCode()))) {
            return List.of(
                    new WhatIfSimulationResponse.OptionDto("0", "Нет"),
                    new WhatIfSimulationResponse.OptionDto("1", "Да")
            );
        }
        return List.of();
    }

    private List<WhatIfSimulationResponse.OptionDto> optionList(Object raw) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        return list.stream()
                .map(this::option)
                .filter(Objects::nonNull)
                .toList();
    }

    private WhatIfSimulationResponse.OptionDto option(Object raw) {
        if (raw instanceof Map<?, ?> map) {
            Object value = map.get("value");
            Object label = map.get("label");
            if (value != null) {
                return new WhatIfSimulationResponse.OptionDto(value.toString(), label == null ? value.toString() : label.toString());
            }
        }
        if (raw != null) {
            return new WhatIfSimulationResponse.OptionDto(raw.toString(), raw.toString());
        }
        return null;
    }

    private boolean isBooleanSignal(AgentOpsRawSignal signal, String code) {
        String dataType = signal == null ? null : signal.getDataType();
        return (dataType != null && dataType.toLowerCase(Locale.ROOT).contains("boolean"))
                || (code != null && code.endsWith("_flag"));
    }

    private BigDecimal decimalValue(Object value, BigDecimal fallback) {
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
                return fallback;
            }
        }
        return fallback;
    }

    private Integer integerValue(Object value, Integer fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Integer.parseInt(text.trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private String stringValue(Object value) {
        return value == null ? null : value.toString();
    }

    private List<String> stringList(Object value) {
        if (value instanceof List<?> list) {
            return list.stream()
                    .filter(Objects::nonNull)
                    .map(Object::toString)
                    .filter(item -> !item.isBlank())
                    .toList();
        }
        if (value instanceof String text && !text.isBlank()) {
            return List.of(text);
        }
        return List.of();
    }

    private boolean isDerived(AgentOpsRawSignal signal) {
        return signal != null
                && ("derived".equalsIgnoreCase(signalType(signal)) || !jsonService.toStringList(signal.getSourceSignalCodes()).isEmpty());
    }

    private boolean hasSelfDependency(AgentOpsRawSignal signal) {
        String code = normalize(signal.getCode());
        return jsonService.toStringList(signal.getSourceSignalCodes()).stream()
                .map(this::normalize)
                .anyMatch(code::equals);
    }

    private String signalType(AgentOpsRawSignal signal) {
        return signal.getSignalType() == null || signal.getSignalType().isBlank() ? "raw" : signal.getSignalType().toLowerCase(Locale.ROOT);
    }

    private int roleRank(String role) {
        if ("primary".equalsIgnoreCase(role)) {
            return 0;
        }
        if ("supporting".equalsIgnoreCase(role)) {
            return 1;
        }
        return 2;
    }

    private void putAllNormalized(Map<String, BigDecimal> target, Map<String, BigDecimal> source) {
        if (source == null) {
            return;
        }
        source.forEach((key, value) -> putValue(target, key, value));
    }

    private void putValue(Map<String, BigDecimal> target, String key, BigDecimal value) {
        if (key == null || key.isBlank() || value == null) {
            return;
        }
        target.put(key, value);
        target.putIfAbsent(normalize(key), value);
    }

    private Set<String> normalizedKeys(Map<String, BigDecimal> values) {
        if (values == null) {
            return Set.of();
        }
        return values.keySet().stream()
                .filter(Objects::nonNull)
                .map(this::normalize)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : values;
    }

    private void putObject(Map<String, Object> target, String key, Object value) {
        if (key != null && value != null) {
            target.put(key, value);
        }
    }

    public record DerivationResult(
            Map<String, BigDecimal> signalValues,
            Map<String, BigDecimal> metricValues,
            List<WhatIfSimulationResponse.SignalValueDto> signals,
            List<WhatIfSimulationResponse.DerivedSignalDto> derivedSignals,
            List<WhatIfSimulationResponse.MetricMappingDto> metricMappings
    ) {
    }

    private record MetricValueCandidate(
            BigDecimal value,
            AgentOpsRawSignal signal,
            String role,
            String source
    ) {

        private static MetricValueCandidate missing() {
            return new MetricValueCandidate(null, null, null, null);
        }
    }
}
