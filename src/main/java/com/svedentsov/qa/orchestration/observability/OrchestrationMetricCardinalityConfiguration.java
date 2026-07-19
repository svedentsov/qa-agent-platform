package com.svedentsov.qa.orchestration.observability;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.core.instrument.config.MeterFilterReply;
import org.springframework.boot.actuate.autoconfigure.metrics.MeterRegistryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.LinkedHashSet;
import java.util.Set;

@Configuration(proxyBeanMethods = false)
public class OrchestrationMetricCardinalityConfiguration {

    static final int MAX_ORCHESTRATION_METER_SERIES = 512;

    private static final Set<String> ALLOWED_TAG_KEYS = Set.of(
            "operation", "outcome", "scope", "state", "queue", "result", "reason",
            "error", "exception",
            "application", "service", "instance", "region", "environment", "cluster",
            "namespace", "pod", "job"
    );

    @Bean
    MeterFilter orchestrationOperationCardinalityLimit() {
        return MeterFilter.maximumAllowableTags(
                "orchestration_lifecycle", "operation",
                OrchestrationTelemetry.Operation.values().length,
                MeterFilter.deny()
        );
    }

    @Bean
    MeterFilter orchestrationOutcomeCardinalityLimit() {
        return MeterFilter.maximumAllowableTags(
                "orchestration_lifecycle", "outcome",
                OrchestrationTelemetry.Outcome.values().length,
                MeterFilter.deny()
        );
    }

    @Bean
    MeterFilter orchestrationTraceScopeCardinalityLimit() {
        return MeterFilter.maximumAllowableTags(
                "orchestration_trace_coverage", "scope",
                OrchestrationTelemetry.TraceScope.values().length,
                MeterFilter.deny()
        );
    }

    @Bean
    MeterFilter orchestrationTraceStateCardinalityLimit() {
        return MeterFilter.maximumAllowableTags(
                "orchestration_trace_coverage", "state",
                OrchestrationTelemetry.TraceState.values().length,
                MeterFilter.deny()
        );
    }

    @Bean
    MeterFilter orchestrationAllowedTagKeys() {
        return new MeterFilter() {
            @Override
            public MeterFilterReply accept(Meter.Id id) {
                if (!isOrchestrationMetric(id.getName())) {
                    return MeterFilterReply.NEUTRAL;
                }
                boolean containsUnknownTag = id.getTags().stream()
                        .anyMatch(tag -> !ALLOWED_TAG_KEYS.contains(tag.getKey()));
                return containsUnknownTag ? MeterFilterReply.DENY : MeterFilterReply.NEUTRAL;
            }
        };
    }

    @Bean
    MeterRegistryCustomizer<MeterRegistry> orchestrationTotalSeriesLimit() {
        return registry -> registry.config().meterFilter(newOrchestrationTotalSeriesLimit());
    }

    private static MeterFilter newOrchestrationTotalSeriesLimit() {
        return new MeterFilter() {
            private final Set<String> acceptedSeries = new LinkedHashSet<>();

            @Override
            public synchronized MeterFilterReply accept(Meter.Id id) {
                if (!isOrchestrationMetric(id.getName())) {
                    return MeterFilterReply.NEUTRAL;
                }
                String series = id.getName() + '|' + id.getType() + '|' + id.getTags();
                if (acceptedSeries.contains(series)) {
                    return MeterFilterReply.NEUTRAL;
                }
                if (acceptedSeries.size() >= MAX_ORCHESTRATION_METER_SERIES) {
                    return MeterFilterReply.DENY;
                }
                acceptedSeries.add(series);
                return MeterFilterReply.NEUTRAL;
            }
        };
    }

    private static boolean isOrchestrationMetric(String name) {
        return name != null && (name.startsWith("orchestration_") || name.startsWith("orchestration."));
    }
}
