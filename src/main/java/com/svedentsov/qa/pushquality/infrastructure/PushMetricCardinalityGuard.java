package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.domain.PushOperationalMetricCatalog;
import com.svedentsov.qa.pushquality.domain.PushOperationalMetricCatalog.InstrumentDefinition;
import com.svedentsov.qa.pushquality.domain.PushOperationalMetricCatalog.InstrumentType;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.core.instrument.config.MeterFilterReply;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Normalizes documented taxonomies and enforces both per-instrument and global
 * series budgets before a meter can reach a registry.
 */
public final class PushMetricCardinalityGuard implements MeterFilter {

    private static final Set<String> COMMON_INFRASTRUCTURE_TAG_KEYS = Set.of(
            "application", "service", "instance", "region", "environment",
            "cluster", "namespace", "pod", "job"
    );

    private final Map<String, Set<String>> instrumentSeries =
            new java.util.LinkedHashMap<>();
    private final Set<String> globalSeries = new LinkedHashSet<>();
    private final Map<RejectionReason, Counter> diagnostics =
            new EnumMap<>(RejectionReason.class);

    public synchronized void bindTo(MeterRegistry registry) {
        if (registry == null || !diagnostics.isEmpty()) {
            return;
        }
        for (RejectionReason reason : RejectionReason.values()) {
            diagnostics.put(
                    reason,
                    Counter.builder(
                                    PushOperationalMetricCatalog
                                            .SERIES_REJECTIONS_TOTAL
                            )
                            .tag("reason", reason.name())
                            .description(
                                    "Rejected or normalized Push Quality "
                                            + "operational metric series "
                                            + "(unit: rejections)"
                            )
                            .register(registry)
            );
        }
    }

    @Override
    public Meter.Id map(Meter.Id id) {
        if (!PushOperationalMetricCatalog.isPushOperationalName(id.getName())) {
            return id;
        }
        InstrumentDefinition definition =
                PushOperationalMetricCatalog.definitions().get(id.getName());
        if (definition == null) {
            return id;
        }
        List<Tag> normalized = new ArrayList<>(id.getTags().size());
        for (Tag tag : id.getTags()) {
            Set<String> allowed = definition.tagValues().get(tag.getKey());
            if (allowed == null) {
                normalized.add(tag);
                continue;
            }
            String value = normalize(tag.getValue());
            if (!allowed.contains(value)) {
                value = allowed.contains("OTHER") ? "OTHER" : "UNKNOWN";
                diagnostic(RejectionReason.TAG_VALUE_MAPPED);
            }
            normalized.add(Tag.of(tag.getKey(), value));
        }
        return id.replaceTags(Tags.of(normalized));
    }

    @Override
    public synchronized MeterFilterReply accept(Meter.Id id) {
        if (!PushOperationalMetricCatalog.isPushOperationalName(id.getName())) {
            return MeterFilterReply.NEUTRAL;
        }
        InstrumentDefinition definition =
                PushOperationalMetricCatalog.definitions().get(id.getName());
        if (definition == null) {
            diagnostic(RejectionReason.UNKNOWN_INSTRUMENT);
            return MeterFilterReply.DENY;
        }
        if (!matchesType(definition.type(), id.getType())) {
            diagnostic(RejectionReason.INSTRUMENT_TYPE);
            return MeterFilterReply.DENY;
        }
        Set<String> actualContractTags = new LinkedHashSet<>();
        for (Tag tag : id.getTags()) {
            if (COMMON_INFRASTRUCTURE_TAG_KEYS.contains(tag.getKey())) {
                continue;
            }
            if (!definition.tagKeys().contains(tag.getKey())) {
                diagnostic(RejectionReason.UNKNOWN_TAG);
                return MeterFilterReply.DENY;
            }
            actualContractTags.add(tag.getKey());
        }
        if (!actualContractTags.equals(definition.tagKeys())) {
            diagnostic(RejectionReason.UNKNOWN_TAG);
            return MeterFilterReply.DENY;
        }

        String signature = signature(id);
        Set<String> perInstrument = instrumentSeries.computeIfAbsent(
                id.getName(),
                ignored -> new LinkedHashSet<>()
        );
        if (perInstrument.contains(signature)) {
            return MeterFilterReply.NEUTRAL;
        }
        if (perInstrument.size() >= definition.seriesBudget()) {
            diagnostic(RejectionReason.INSTRUMENT_BUDGET);
            return MeterFilterReply.DENY;
        }
        if (globalSeries.size()
                >= PushOperationalMetricCatalog.GLOBAL_SERIES_BUDGET) {
            diagnostic(RejectionReason.GLOBAL_BUDGET);
            return MeterFilterReply.DENY;
        }
        perInstrument.add(signature);
        globalSeries.add(signature);
        return MeterFilterReply.NEUTRAL;
    }

    synchronized int acceptedSeries() {
        return globalSeries.size();
    }

    synchronized int acceptedSeries(String instrument) {
        return instrumentSeries.getOrDefault(instrument, Set.of()).size();
    }

    private void diagnostic(RejectionReason reason) {
        Counter counter = diagnostics.get(reason);
        if (counter != null) {
            counter.increment();
        }
    }

    private static boolean matchesType(
            InstrumentType expected,
            Meter.Type actual
    ) {
        return switch (expected) {
            case COUNTER -> actual == Meter.Type.COUNTER;
            case TIMER -> actual == Meter.Type.TIMER;
            case GAUGE -> actual == Meter.Type.GAUGE;
        };
    }

    private static String signature(Meter.Id id) {
        return id.getName() + '|' + id.getType() + '|' + id.getTags();
    }

    private static String normalize(String value) {
        if (value == null || value.isBlank()) {
            return "UNKNOWN";
        }
        return value.trim()
                .toUpperCase(Locale.ROOT)
                .replace('-', '_')
                .replace(' ', '_');
    }

    enum RejectionReason {
        UNKNOWN_INSTRUMENT,
        UNKNOWN_TAG,
        INSTRUMENT_TYPE,
        TAG_VALUE_MAPPED,
        INSTRUMENT_BUDGET,
        GLOBAL_BUDGET,
        UNKNOWN
    }
}
