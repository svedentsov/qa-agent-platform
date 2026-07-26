package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignal;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignalMetricLink;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalMetricLinkRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class MissingSignalService {

    private final AgentOpsRawSignalRepository rawSignalRepository;
    private final AgentOpsRawSignalMetricLinkRepository signalMetricLinkRepository;
    private final AgentOpsMetricDefinitionRepository metricDefinitionRepository;

    public Mono<List<RunInspectorResponse.MissingSignalDto>> detectMissingSignals(
            List<RunInspectorResponse.SignalValueDto> signalValues,
            List<RunInspectorResponse.MetricImpactDto> metrics
    ) {
        Set<String> presentCodes = signalValues == null ? Set.of() : signalValues.stream()
                .filter(this::hasObservedValue)
                .map(RunInspectorResponse.SignalValueDto::code)
                .filter(code -> code != null && !code.isBlank())
                .map(this::normalize)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Set<String> activeMetricCodes = metrics == null ? Set.of() : metrics.stream()
                .map(RunInspectorResponse.MetricImpactDto::metricCode)
                .filter(code -> code != null && !code.isBlank())
                .map(this::normalize)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (activeMetricCodes.isEmpty()) {
            return Mono.just(List.of());
        }
        Map<String, RunInspectorResponse.MetricImpactDto> metricImpactsByCode =
                (metrics == null ? List.<RunInspectorResponse.MetricImpactDto>of() : metrics).stream()
                        .filter(metric -> metric.metricCode() != null && !metric.metricCode().isBlank())
                        .collect(Collectors.toMap(
                                metric -> normalize(metric.metricCode()),
                                Function.identity(),
                                (left, right) -> left
                        ));

        Mono<List<AgentOpsRawSignal>> requiredSignalsMono = rawSignalRepository.findAllByOrderByCodeAsc()
                .filter(AgentOpsRawSignal::isRequired)
                .filter(signal -> !presentCodes.contains(normalize(signal.getCode())))
                .collectList();
        Mono<Map<UUID, AgentOpsMetricDefinition>> metricsByIdMono = metricDefinitionRepository.findAllByOrderByCodeAsc()
                .collectMap(AgentOpsMetricDefinition::getId, Function.identity());

        return Mono.zip(requiredSignalsMono, metricsByIdMono)
                .flatMap(tuple -> {
                    List<AgentOpsRawSignal> requiredSignals = tuple.getT1();
                    Map<UUID, AgentOpsMetricDefinition> metricsById = tuple.getT2();
                    UUID[] signalIds = requiredSignals.stream()
                            .map(AgentOpsRawSignal::getId)
                            .filter(id -> id != null)
                            .toArray(UUID[]::new);
                    if (signalIds.length == 0) {
                        return Mono.just(List.of());
                    }
                    return signalMetricLinkRepository.findBySignalIds(signalIds)
                            .collectMultimap(AgentOpsRawSignalMetricLink::getSignalId)
                            .map(linksBySignal -> requiredSignals.stream()
                                    .filter(signal -> shouldReportMissing(
                                            signal,
                                            linksBySignal.get(signal.getId()),
                                            metricsById,
                                            activeMetricCodes,
                                            metricImpactsByCode
                                    ))
                                    .map(signal -> mapMissing(
                                            signal,
                                            linksBySignal.get(signal.getId()),
                                            metricsById,
                                            activeMetricCodes,
                                            metricImpactsByCode
                                    ))
                                    .toList());
                });
    }

    private boolean hasObservedValue(RunInspectorResponse.SignalValueDto signal) {
        return signal != null && (signal.value() != null || signal.numericValue() != null);
    }

    private boolean shouldReportMissing(
            AgentOpsRawSignal signal,
            Iterable<AgentOpsRawSignalMetricLink> links,
            Map<UUID, AgentOpsMetricDefinition> metricsById,
            Set<String> activeMetricCodes,
            Map<String, RunInspectorResponse.MetricImpactDto> metricImpactsByCode
    ) {
        return firstLinkedMissingMetricCode(
                links,
                metricsById,
                activeMetricCodes,
                metricImpactsByCode
        ) != null;
    }

    private RunInspectorResponse.MissingSignalDto mapMissing(
            AgentOpsRawSignal signal,
            Iterable<AgentOpsRawSignalMetricLink> links,
            Map<UUID, AgentOpsMetricDefinition> metricsById,
            Set<String> activeMetricCodes,
            Map<String, RunInspectorResponse.MetricImpactDto> metricImpactsByCode
    ) {
        boolean delayed = isDelayed(signal);
        BigDecimal scoreImpact = linkedMetricLoss(links, metricsById, activeMetricCodes, metricImpactsByCode);
        return RunInspectorResponse.MissingSignalDto.builder()
                .signalCode(signal.getCode())
                .displayName(firstNonBlank(signal.getDisplayName(), signal.getCode()))
                .source(signal.getSourceId() == null ? null : signal.getSourceId().toString())
                .expectedFrequency(signal.getFrequency())
                .scoreImpact(scoreImpact)
                .confidenceImpact(null)
                .delayed(delayed)
                .reason(delayed
                        ? "Сигнал ожидается после завершения запуска и пока не поступил."
                        : "Обязательный сигнал отсутствует для метрики, использованной в этом запуске.")
                .recommendation(recommendation(signal, links, metricsById, activeMetricCodes))
                .build();
    }

    private BigDecimal linkedMetricLoss(
            Iterable<AgentOpsRawSignalMetricLink> links,
            Map<UUID, AgentOpsMetricDefinition> metricsById,
            Set<String> activeMetricCodes,
            Map<String, RunInspectorResponse.MetricImpactDto> metricImpactsByCode
    ) {
        BigDecimal totalLoss = BigDecimal.ZERO;
        boolean hasLoss = false;
        for (AgentOpsRawSignalMetricLink link : links == null ? List.<AgentOpsRawSignalMetricLink>of() : links) {
            AgentOpsMetricDefinition metric = metricsById.get(link.getMetricId());
            if (metric == null || metric.getCode() == null) {
                continue;
            }
            String metricCode = normalize(metric.getCode());
            if (!activeMetricCodes.isEmpty() && !activeMetricCodes.contains(metricCode)) {
                continue;
            }
            BigDecimal loss = metricContributionLoss(metricImpactsByCode.get(metricCode));
            if (loss != null) {
                totalLoss = totalLoss.add(loss);
                hasLoss = true;
            }
        }
        return hasLoss ? totalLoss : null;
    }

    private BigDecimal metricContributionLoss(RunInspectorResponse.MetricImpactDto metric) {
        if (metric == null || metric.missingDataReason() == null || metric.missingDataReason().isBlank()
                || metric.weightPercent() == null || metric.contribution() == null) {
            return null;
        }
        BigDecimal loss = metric.contribution().subtract(normalizeWeight(metric.weightPercent()));
        return loss.compareTo(BigDecimal.ZERO) < 0 ? loss.setScale(6, RoundingMode.HALF_UP) : null;
    }

    private BigDecimal normalizeWeight(BigDecimal weight) {
        if (weight.compareTo(BigDecimal.ONE) > 0) {
            return weight.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP);
        }
        return weight;
    }

    private String recommendation(
            AgentOpsRawSignal signal,
            Iterable<AgentOpsRawSignalMetricLink> links,
            Map<UUID, AgentOpsMetricDefinition> metricsById,
            Set<String> activeMetricCodes
    ) {
        String metricCode = firstLinkedMetricCode(links, metricsById, activeMetricCodes);
        if (isDelayed(signal)) {
            return "Проверьте сбор послезапускового сигнала " + signal.getCode() + ".";
        }
        if (metricCode != null) {
            return "Восстановите сбор " + signal.getCode() + " для метрики " + metricCode + ".";
        }
        return "Восстановите сбор обязательного сигнала " + signal.getCode() + ".";
    }

    private String firstLinkedMissingMetricCode(
            Iterable<AgentOpsRawSignalMetricLink> links,
            Map<UUID, AgentOpsMetricDefinition> metricsById,
            Set<String> activeMetricCodes,
            Map<String, RunInspectorResponse.MetricImpactDto> metricImpactsByCode
    ) {
        for (AgentOpsRawSignalMetricLink link : links == null ? List.<AgentOpsRawSignalMetricLink>of() : links) {
            AgentOpsMetricDefinition metric = metricsById.get(link.getMetricId());
            if (metric == null || metric.getCode() == null) {
                continue;
            }
            String metricCode = normalize(metric.getCode());
            if (!activeMetricCodes.contains(metricCode)) {
                continue;
            }
            RunInspectorResponse.MetricImpactDto impact = metricImpactsByCode.get(metricCode);
            if (isMissingMetric(impact)) {
                return metric.getCode();
            }
        }
        return null;
    }

    private boolean isMissingMetric(RunInspectorResponse.MetricImpactDto impact) {
        if (impact == null) {
            return false;
        }
        if (impact.missingDataReason() != null && !impact.missingDataReason().isBlank()) {
            return true;
        }
        String status = normalize(impact.status());
        return status.equals("no_data")
                || status.equals("not_evaluated")
                || status.equals("missing")
                || status.equals("not_available");
    }

    private String firstLinkedMetricCode(
            Iterable<AgentOpsRawSignalMetricLink> links,
            Map<UUID, AgentOpsMetricDefinition> metricsById,
            Set<String> activeMetricCodes
    ) {
        for (AgentOpsRawSignalMetricLink link : links == null ? List.<AgentOpsRawSignalMetricLink>of() : links) {
            AgentOpsMetricDefinition metric = metricsById.get(link.getMetricId());
            if (metric != null && metric.getCode() != null
                    && (activeMetricCodes.isEmpty() || activeMetricCodes.contains(normalize(metric.getCode())))) {
                return metric.getCode();
            }
        }
        return null;
    }

    private boolean isDelayed(AgentOpsRawSignal signal) {
        String frequency = normalize(signal.getFrequency());
        String description = normalize(signal.getDescription());
        return containsAny(frequency, "post", "after", "delayed", "manual", "survey", "после", "пост", "опрос", "отлож")
                || containsAny(description, "post-run", "post interaction", "after run", "delayed", "manual", "survey",
                "после запуска", "опрос", "отлож");
    }

    private boolean containsAny(String value, String... markers) {
        for (String marker : markers) {
            if (value.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
