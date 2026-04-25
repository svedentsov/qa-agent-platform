package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricSourceLinkRepository;
import com.svedentsov.qa.agentops.domain.sourcehealth.entity.AgentOpsSourceHealthSnapshot;
import com.svedentsov.qa.agentops.domain.sourcehealth.repository.AgentOpsSourceHealthSnapshotRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Component
@Order(30)
@RequiredArgsConstructor
public class SourceHealthMetricValueCollector implements MetricValueCollector {

    private final AgentOpsMetricSourceLinkRepository sourceLinkRepository;
    private final AgentOpsSourceHealthSnapshotRepository snapshotRepository;

    @Override
    public String collectorType() {
        return "source_health";
    }

    @Override
    public boolean supports(AgentOpsMetricDefinition metric) {
        String sourceType = metric.getSourceType() == null ? "" : metric.getSourceType().toLowerCase(Locale.ROOT);
        String signalSource = metric.getSignalSource() == null ? "" : metric.getSignalSource().toLowerCase(Locale.ROOT);
        return sourceType.contains("source_health") || signalSource.contains("source health");
    }

    @Override
    public Mono<CollectedMetricValue> collect(AgentOpsMetricDefinition metric, MetricCollectionContext context) {
        return sourceLinkRepository.findByMetricId(metric.getId())
                .map(link -> link.getSourceId())
                .filter(sourceId -> sourceId != null)
                .collectList()
                .flatMap(sourceIds -> collectFromSources(metric, sourceIds));
    }

    private Mono<CollectedMetricValue> collectFromSources(AgentOpsMetricDefinition metric, List<UUID> sourceIds) {
        if (sourceIds.isEmpty()) {
            return Mono.just(CollectedMetricValue.missing(
                    metric.getCode(),
                    collectorType(),
                    "No signal source links for source-health metric",
                    Map.of("metricId", metric.getId().toString())
            ));
        }
        return snapshotRepository.findLatestForSources(sourceIds.toArray(UUID[]::new))
                .collectList()
                .map(snapshots -> {
                    BigDecimal value = resolveValue(metric.getCode(), snapshots);
                    if (value == null) {
                        return CollectedMetricValue.missing(
                                metric.getCode(),
                                collectorType(),
                                "No source health snapshots or unsupported source-health metric",
                                Map.of("sourceIds", sourceIds)
                        );
                    }
                    return new CollectedMetricValue(
                            metric.getCode(),
                            value,
                            collectorType(),
                            averageConfidence(snapshots),
                            null,
                            Map.of("sourceIds", sourceIds, "snapshots", snapshots.size())
                    );
                });
    }

    private BigDecimal resolveValue(String metricCode, List<AgentOpsSourceHealthSnapshot> snapshots) {
        if (snapshots == null || snapshots.isEmpty()) {
            return null;
        }
        String code = metricCode == null ? "" : metricCode.toLowerCase(Locale.ROOT);
        if (code.contains("freshness")) {
            return average(snapshots.stream().map(AgentOpsSourceHealthSnapshot::getFreshnessP95Seconds).toList());
        }
        if (code.contains("schema_error")) {
            return average(snapshots.stream().map(AgentOpsSourceHealthSnapshot::getErrorRatePercent).toList())
                    .divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP);
        }
        if (code.contains("completeness")) {
            return average(snapshots.stream().map(AgentOpsSourceHealthSnapshot::getCompletenessPercent).toList())
                    .divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP);
        }
        if (code.contains("health")) {
            return average(snapshots.stream().map(AgentOpsSourceHealthSnapshot::getHealthScore).toList())
                    .divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP);
        }
        return null;
    }

    private BigDecimal averageConfidence(List<AgentOpsSourceHealthSnapshot> snapshots) {
        BigDecimal health = average(snapshots.stream().map(AgentOpsSourceHealthSnapshot::getHealthScore).toList());
        return health == null ? null : health.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP);
    }

    private BigDecimal average(List<BigDecimal> values) {
        List<BigDecimal> present = values.stream().filter(value -> value != null).toList();
        if (present.isEmpty()) {
            return null;
        }
        BigDecimal sum = present.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(present.size()), 6, RoundingMode.HALF_UP);
    }
}
